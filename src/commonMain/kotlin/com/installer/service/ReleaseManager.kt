package com.installer.service

import com.installer.installer.InstallOutcome
import com.installer.installer.PackageInstaller
import com.installer.matcher.AssetMatcher
import com.installer.model.InstalledApp
import com.installer.model.RepoEntry
import com.installer.model.SystemEnvironment
import com.installer.network.ReleaseApiClient
import com.installer.platform.currentTimeMillis
import com.installer.storage.FileOps
import com.installer.storage.StorageRepository
import com.installer.version.VersionComparator

interface ConsoleIO {
    fun println(message: String = "")
    fun print(message: String)
    fun readLine(): String?
}

data class SyncSummary(
    val installedCount: Int = 0,
    val updatedCount: Int = 0,
    val upToDateCount: Int = 0,
    val skippedCount: Int = 0,
    val noAssetCount: Int = 0,
    val failedCount: Int = 0,
)

class ReleaseManager(
    private val storage: StorageRepository,
    private val releaseClient: ReleaseApiClient,
    private val installer: PackageInstaller,
    private val env: SystemEnvironment,
    private val io: ConsoleIO,
) {

    suspend fun syncRepos(
        repos: List<RepoEntry>,
        dryRun: Boolean = false,
        autoApproveUpdates: Boolean = false,
    ): SyncSummary {
        if (repos.isEmpty()) {
            io.println("Liste boş. Önce 'add' komutuyla GitHub veya GitLab reposu ekleyin.")
            return SyncSummary()
        }

        io.println("Sistem: ${env.os.displayName} (${env.arch.displayName}) | Aranan paket türü: ${env.os.expectedExtension}")
        io.println("Toplam ${repos.size} repo kontrol ediliyor...")
        io.println()

        var installedCount = 0
        var updatedCount = 0
        var upToDateCount = 0
        var skippedCount = 0
        var noAssetCount = 0
        var failedCount = 0

        for ((index, repo) in repos.withIndex()) {
            io.println("[${index + 1}/${repos.size}] ${repo.displayName} (${repo.webUrl})")

            val releaseResult = releaseClient.fetchLatestRelease(repo)
            val release = releaseResult.getOrElse { error ->
                io.println("  ✗ Release bilgisi alınamadı: ${error.message}")
                failedCount++
                io.println()
                continue
            }

            val bestScored = AssetMatcher.selectBestAsset(
                assets = release.assets,
                os = env.os,
                arch = env.arch,
                customPattern = repo.assetPattern,
            )

            if (bestScored == null) {
                val available = if (release.assets.isEmpty()) {
                    "yok"
                } else {
                    release.assets.take(6).joinToString { it.name } +
                        if (release.assets.size > 6) " (+${release.assets.size - 6} daha)" else ""
                }
                io.println(
                    "  ⚠ Son sürüm (${release.tagName}) içinde ${env.os.displayName}/${env.arch.displayName} " +
                        "için uygun ${env.os.expectedExtension} dosyası bulunamadı.",
                )
                io.println("    Mevcut dosyalar: $available")
                noAssetCount++
                io.println()
                continue
            }

            val asset = bestScored.asset
            val sizeLabel = asset.sizeBytes?.let { " (${formatBytes(it)})" }.orEmpty()
            val notesLabel = bestScored.notes.takeIf { it.isNotEmpty() }
                ?.joinToString(", ", prefix = " [", postfix = "]")
                .orEmpty()

            val installed = storage.getInstalledApp(repo.id)

            if (installed != null) {
                val hasUpdate = VersionComparator.isNewer(release.tagName, installed.version)
                if (!hasUpdate) {
                    io.println("  ✓ Zaten güncel: ${installed.version} (${installed.installPath})")
                    upToDateCount++
                    io.println()
                    continue
                }

                io.println("  ⬆ Güncelleme mevcut: ${installed.version} -> ${release.tagName}")
                io.println("    Dosya: ${asset.name}$sizeLabel$notesLabel")

                if (dryRun) {
                    io.println("  [dry-run] Güncelleme sorulacak ve onaylanırsa indirilecekti.")
                    skippedCount++
                    io.println()
                    continue
                }

                val shouldUpdate = if (autoApproveUpdates) {
                    true
                } else {
                    askConfirmation(
                        "  '${repo.displayName}' güncellensin mi? (${installed.version} -> ${release.tagName}) [e/H]: ",
                    )
                }

                if (!shouldUpdate) {
                    io.println("  → Güncelleme atlandı.")
                    skippedCount++
                    io.println()
                    continue
                }

                val ok = downloadAndInstall(repo, release.tagName, asset)
                if (ok) updatedCount++ else failedCount++
                io.println()
            } else {
                io.println("  • Kurulu değil. Son sürüm: ${release.tagName}")
                io.println("    Dosya: ${asset.name}$sizeLabel$notesLabel")

                if (dryRun) {
                    io.println("  [dry-run] İndirilip kurulacaktı.")
                    skippedCount++
                    io.println()
                    continue
                }

                val ok = downloadAndInstall(repo, release.tagName, asset)
                if (ok) installedCount++ else failedCount++
                io.println()
            }
        }

        val summary = SyncSummary(
            installedCount = installedCount,
            updatedCount = updatedCount,
            upToDateCount = upToDateCount,
            skippedCount = skippedCount,
            noAssetCount = noAssetCount,
            failedCount = failedCount,
        )

        io.println("─── Özet ───")
        io.println(
            "Yeni kurulum: ${summary.installedCount} | Güncellenen: ${summary.updatedCount} | " +
                "Güncel: ${summary.upToDateCount} | Atlanan: ${summary.skippedCount} | " +
                "Uygun paket yok: ${summary.noAssetCount} | Hata: ${summary.failedCount}",
        )
        return summary
    }

    private suspend fun downloadAndInstall(
        repo: RepoEntry,
        tagName: String,
        asset: com.installer.model.ReleaseAsset,
    ): Boolean {
        val downloadsDir = FileOps.joinPath(env.tempDir, "release-installer-downloads")
        FileOps.createDirectories(downloadsDir)
        val safeAssetFile = asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val downloadPath = FileOps.joinPath(downloadsDir, "${currentTimeMillis()}-$safeAssetFile")

        io.print("  ↓ İndiriliyor: ${asset.name}...")
        var lastPercent = -1
        val dlResult = releaseClient.downloadAsset(
            asset = asset,
            destinationPath = downloadPath,
            repoHost = repo.host,
        ) { downloaded, total ->
            if (total != null && total > 0) {
                val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                if (pct / 10 != lastPercent / 10) {
                    lastPercent = pct
                    io.print("\r  ↓ İndiriliyor: ${asset.name} ($pct% - ${formatBytes(downloaded)} / ${formatBytes(total)})")
                }
            }
        }
        io.println()

        val downloadedFile = dlResult.getOrElse { err ->
            io.println("  ✗ İndirme hatası: ${err.message}")
            FileOps.deleteRecursively(downloadPath)
            return false
        }

        io.println("  ⚙ Kuruluyor...")
        return when (val outcome = installer.install(repo, downloadedFile, asset.name, env)) {
            is InstallOutcome.Success -> {
                storage.recordInstalledApp(
                    InstalledApp(
                        repoId = repo.id,
                        version = tagName,
                        assetName = asset.name,
                        installPath = outcome.installPath,
                        installedAtEpochMs = currentTimeMillis(),
                        isVirtualPath = outcome.isVirtualPath,
                    ),
                )
                io.println("  ✓ Kurulum tamamlandı: ${outcome.details ?: outcome.installPath}")
                true
            }

            is InstallOutcome.Failure -> {
                io.println("  ✗ Kurulum başarısız: ${outcome.reason}")
                FileOps.deleteRecursively(downloadedFile)
                false
            }
        }
    }

    private fun askConfirmation(prompt: String): Boolean {
        io.print(prompt)
        val answer = io.readLine()?.trim()?.lowercase().orEmpty()
        return answer == "e" || answer == "evet" || answer == "y" || answer == "yes"
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            return when {
                bytes >= 1024L * 1024 * 1024 -> {
                    val gb = (bytes * 10 / (1024L * 1024 * 1024)) / 10.0
                    "$gb GB"
                }

                bytes >= 1024L * 1024 -> {
                    val mb = (bytes * 10 / (1024L * 1024)) / 10.0
                    "$mb MB"
                }

                bytes >= 1024L -> "${bytes / 1024L} KB"
                else -> "$bytes B"
            }
        }
    }
}
