package com.installer.cli

import com.installer.installer.DefaultPackageInstaller
import com.installer.installer.PackageInstaller
import com.installer.model.RepoEntry
import com.installer.model.SystemEnvironment
import com.installer.network.KtorReleaseClient
import com.installer.network.ReleaseApiClient
import com.installer.parser.RepoListFormat
import com.installer.parser.RepoParser
import com.installer.platform.detectSystemEnvironment
import com.installer.platform.readLineFromStdin
import com.installer.service.ConsoleIO
import com.installer.service.ReleaseManager
import com.installer.storage.AddRepoResult
import com.installer.storage.FileOps
import com.installer.storage.ImportMode
import com.installer.storage.RemoveRepoResult
import com.installer.storage.StorageRepository

object StdConsoleIO : ConsoleIO {
    override fun println(message: String) = kotlin.io.println(message)
    override fun print(message: String) = kotlin.io.print(message)
    override fun readLine(): String? = readLineFromStdin()
}

class CliApp(
    private val env: SystemEnvironment = detectSystemEnvironment(),
    private val io: ConsoleIO = StdConsoleIO,
    private val releaseClientFactory: () -> ReleaseApiClient = { KtorReleaseClient() },
    private val installer: PackageInstaller = DefaultPackageInstaller(),
) {

    suspend fun run(args: Array<String>) {
        // Check for global --config <dir> override
        val argList = args.toMutableList()
        var customConfigDir: String? = null
        val configIdx = argList.indexOf("--config")
        if (configIdx >= 0 && configIdx + 1 < argList.size) {
            customConfigDir = argList[configIdx + 1]
            argList.removeAt(configIdx + 1)
            argList.removeAt(configIdx)
        }

        val effectiveEnv = if (customConfigDir != null) {
            env.copy(configDir = customConfigDir)
        } else {
            env
        }
        val storage = StorageRepository(effectiveEnv.configDir)

        if (argList.isEmpty()) {
            runInteractiveMenu(storage, effectiveEnv)
            return
        }

        val command = argList[0].lowercase()
        val rest = argList.drop(1)

        when (command) {
            "help", "-h", "--help" -> printHelp()
            "list", "ls" -> handleList(storage)
            "add" -> handleAdd(storage, rest)
            "remove", "rm", "del", "delete" -> handleRemove(storage, rest)
            "import" -> handleImport(storage, rest)
            "export" -> handleExport(storage, rest)
            "check", "sync", "run", "install", "update" -> handleCheck(storage, effectiveEnv, rest)
            "menu", "interactive" -> runInteractiveMenu(storage, effectiveEnv)
            else -> {
                io.println("Bilinmeyen komut: '$command'")
                io.println("Yardım için: release-installer help")
            }
        }
    }

    private fun handleList(storage: StorageRepository) {
        val repos = storage.loadRepos()
        if (repos.isEmpty()) {
            io.println("Kayıtlı repo yok.")
            io.println("Eklemek için: release-installer add https://github.com/owner/repo")
            return
        }

        io.println("Kayıtlı Repolar (${repos.size}) — Konum: ${storage.reposFilePath}")
        io.println("─".repeat(76))
        repos.forEachIndexed { idx, repo ->
            val installed = storage.getInstalledApp(repo.id)
            val status = if (installed != null) {
                "Kurulu: ${installed.version} (${installed.installPath})"
            } else {
                "Kurulu değil"
            }
            val patternNote = repo.assetPattern?.let { " | Desen: $it" }.orEmpty()
            io.println("${idx + 1}. [${repo.host}] ${repo.displayName} — ${repo.webUrl}$patternNote")
            io.println("   Durum: $status")
        }
        io.println("─".repeat(76))
    }

    private fun handleAdd(storage: StorageRepository, args: List<String>) {
        if (args.isEmpty()) {
            io.println("Kullanım: release-installer add <repo-url-veya-kisa-ad> [--name <ad>] [--pattern <desen>]")
            io.println("Örnek:    release-installer add https://github.com/obsidianmd/obsidian-releases")
            io.println("Örnek:    release-installer add https://gitlab.com/group/project")
            return
        }

        var customName: String? = null
        var assetPattern: String? = null
        val positional = mutableListOf<String>()

        var i = 0
        while (i < args.size) {
            when (args[i]) {
                "--name", "-n" -> {
                    customName = args.getOrNull(i + 1)
                    i += 2
                }

                "--pattern", "-p" -> {
                    assetPattern = args.getOrNull(i + 1)
                    i += 2
                }

                else -> {
                    positional.add(args[i])
                    i++
                }
            }
        }

        if (positional.isEmpty()) {
            io.println("Hata: En az bir repo adresi belirtmelisiniz.")
            return
        }

        for (raw in positional) {
            val parsed = RepoParser.parse(
                rawInput = raw,
                customName = if (positional.size == 1) customName else null,
                assetPattern = assetPattern,
            )
            parsed.fold(
                onSuccess = { entry ->
                    when (val result = storage.addRepo(entry, updateIfExists = assetPattern != null || customName != null)) {
                        is AddRepoResult.Added ->
                            io.println("✓ Eklendi: [${entry.host}] ${entry.displayName} (${entry.webUrl})")

                        is AddRepoResult.Updated ->
                            io.println("✓ Güncellendi: [${entry.host}] ${entry.displayName} (${entry.webUrl})")

                        is AddRepoResult.AlreadyExists ->
                            io.println("• Zaten listede: ${result.existing.displayName} (${result.existing.webUrl})")
                    }
                },
                onFailure = { err ->
                    io.println("✗ Eklenemedi ('$raw'): ${err.message}")
                },
            )
        }
    }

    private fun handleRemove(storage: StorageRepository, args: List<String>) {
        if (args.isEmpty()) {
            io.println("Kullanım: release-installer remove <sira-no | id | url | ad> [--all]")
            return
        }

        if (args.contains("--all")) {
            val count = storage.clearRepos()
            io.println("✓ Listeden $count repo temizlendi.")
            return
        }

        for (query in args) {
            when (val result = storage.removeRepo(query)) {
                is RemoveRepoResult.Removed ->
                    io.println("✓ Çıkarıldı: ${result.entry.displayName} (${result.entry.webUrl})")

                is RemoveRepoResult.NotFound ->
                    io.println("✗ Listede bulunamadı: '${result.query}'")
            }
        }
    }

    private fun handleImport(storage: StorageRepository, args: List<String>) {
        var filePath: String? = null
        var replace = false
        var update = false

        var i = 0
        while (i < args.size) {
            when (args[i]) {
                "--replace", "-r" -> {
                    replace = true
                    i++
                }

                "--update", "-u" -> {
                    update = true
                    i++
                }

                else -> {
                    if (filePath == null) {
                        filePath = args[i]
                    }
                    i++
                }
            }
        }

        if (filePath.isNullOrBlank()) {
            io.println("Kullanım: release-installer import <dosya-yolu> [--update | --replace]")
            return
        }

        if (replace && update) {
            io.println("✗ Hata: --replace ve --update birlikte kullanılamaz.")
            return
        }

        if (!FileOps.exists(filePath)) {
            io.println("✗ Dosya bulunamadı: $filePath")
            return
        }

        val content = runCatching { FileOps.readText(filePath) }.getOrElse {
            io.println("✗ Dosya okunamadı: ${it.message}")
            return
        }

        val (entries, errors) = RepoParser.parseListContent(content)
        if (entries.isEmpty()) {
            io.println("⚠ Dosyada içe aktarılacak geçerli repo bulunamadı.")
            if (errors.isNotEmpty()) {
                io.println("⚠ Hatalı satırlar:")
                errors.forEach { io.println("  - $it") }
            }
            return
        }

        val mode = when {
            replace -> ImportMode.REPLACE
            update -> ImportMode.UPDATE
            else -> ImportMode.MERGE
        }
        val result = storage.importRepos(entries, mode)

        when (mode) {
            ImportMode.REPLACE ->
                io.println("✓ Liste değiştirildi: ${result.totalAfterImport} repo içe aktarıldı.")

            ImportMode.UPDATE ->
                io.println("✓ İçe aktarma tamamlandı: ${result.added} yeni eklendi, ${result.updated} güncellendi (toplam: ${result.totalAfterImport}).")

            ImportMode.MERGE ->
                io.println("✓ İçe aktarma tamamlandı: ${result.added} yeni repo eklendi, ${result.existed} zaten listedeydi (toplam: ${result.totalAfterImport}).")
        }

        if (errors.isNotEmpty()) {
            io.println("⚠ Hatalı satırlar:")
            errors.forEach { io.println("  - $it") }
        }
    }

    private fun handleExport(storage: StorageRepository, args: List<String>) {
        var filePath: String? = null
        var formatArg: String? = null

        var i = 0
        while (i < args.size) {
            when (args[i]) {
                "--format", "-f" -> {
                    formatArg = args.getOrNull(i + 1)
                    if (formatArg == null) {
                        io.println("✗ Hata: --format seçeneği bir değer gerektirir (json veya txt).")
                        return
                    }
                    i += 2
                }

                else -> {
                    if (filePath == null) {
                        filePath = args[i]
                    }
                    i++
                }
            }
        }

        if (filePath.isNullOrBlank()) {
            io.println("Kullanım: release-installer export <dosya-yolu | -> [--format json|txt]")
            io.println("Örnek:    release-installer export repos-backup.json")
            io.println("Örnek:    release-installer export repos.txt")
            io.println("Örnek:    release-installer export - --format txt")
            return
        }

        val format = if (formatArg != null) {
            RepoListFormat.parseOrNull(formatArg) ?: run {
                io.println("✗ Geçersiz format: '$formatArg'. Desteklenen formatlar: json, txt")
                return
            }
        } else {
            RepoListFormat.inferFromPath(filePath)
        }

        val repos = storage.loadRepos()
        if (repos.isEmpty()) {
            io.println("Kayıtlı repo yok. Dışa aktarılacak öğe bulunamadı.")
            return
        }

        val content = RepoParser.formatListContent(repos, format)
        if (filePath == "-") {
            io.print(content)
            return
        }

        runCatching {
            FileOps.writeText(filePath, content)
        }.fold(
            onSuccess = {
                io.println("✓ ${repos.size} repo dışa aktarıldı (${format.name.lowercase()}): $filePath")
            },
            onFailure = { err ->
                io.println("✗ Dosyaya yazılamadı ('$filePath'): ${err.message}")
            },
        )
    }

    private suspend fun handleCheck(
        storage: StorageRepository,
        effectiveEnv: SystemEnvironment,
        args: List<String>,
    ) {
        var listFile: String? = null
        var dryRun = false
        var autoYes = false

        var i = 0
        while (i < args.size) {
            when (args[i]) {
                "--list", "-l" -> {
                    listFile = args.getOrNull(i + 1)
                    i += 2
                }

                "--dry-run" -> {
                    dryRun = true
                    i++
                }

                "--yes", "-y" -> {
                    autoYes = true
                    i++
                }

                else -> i++
            }
        }

        val repos: List<RepoEntry> = if (listFile != null) {
            if (!FileOps.exists(listFile)) {
                io.println("✗ Liste dosyası bulunamadı: $listFile")
                return
            }
            val content = FileOps.readText(listFile)
            val (parsed, errors) = RepoParser.parseListContent(content)
            if (errors.isNotEmpty()) {
                io.println("⚠ Liste dosyasındaki hatalı satırlar atlandı:")
                errors.forEach { io.println("  - $it") }
            }
            parsed
        } else {
            storage.loadRepos()
        }

        val client = releaseClientFactory()
        try {
            val manager = ReleaseManager(
                storage = storage,
                releaseClient = client,
                installer = installer,
                env = effectiveEnv,
                io = io,
            )
            manager.syncRepos(
                repos = repos,
                dryRun = dryRun,
                autoApproveUpdates = autoYes,
            )
        } finally {
            client.close()
        }
    }

    private suspend fun runInteractiveMenu(
        storage: StorageRepository,
        effectiveEnv: SystemEnvironment,
    ) {
        io.println("╔═══════════════════════════════════════════════════════════╗")
        io.println("║     Release Installer (GitHub & GitLab — Kotlin KMP)     ║")
        io.println("╚═══════════════════════════════════════════════════════════╝")
        io.println("Sistem: ${effectiveEnv.os.displayName} (${effectiveEnv.arch.displayName}) | Paket: ${effectiveEnv.os.expectedExtension}")
        io.println()

        while (true) {
            io.println("Menü:")
            io.println("  1) Repo listesini görüntüle")
            io.println("  2) Listeye repo ekle (GitHub / GitLab)")
            io.println("  3) Listeden repo çıkar")
            io.println("  4) Repo listesini içe aktar (.txt / .json)")
            io.println("  5) Repo listesini dışa aktar (.txt / .json)")
            io.println("  6) Son release'leri kontrol et — Kur / Güncelle")
            io.println("  7) Deneme kontrolü yap (dry-run)")
            io.println("  0) Çıkış")
            io.print("Seçiminiz: ")

            val choice = io.readLine()?.trim() ?: break
            io.println()

            when (choice) {
                "1" -> handleList(storage)

                "2" -> {
                    io.print("Repo URL veya kısa ad (örn: https://github.com/owner/repo veya gitlab:group/app): ")
                    val raw = io.readLine()?.trim().orEmpty()
                    if (raw.isNotBlank()) {
                        io.print("İsteğe bağlı özel ad (boş bırakılabilir): ")
                        val name = io.readLine()?.trim()?.takeIf { it.isNotBlank() }
                        io.print("İsteğe bağlı dosya adı deseni / regex (boş bırakılabilir, örn: arm64): ")
                        val pattern = io.readLine()?.trim()?.takeIf { it.isNotBlank() }

                        val addArgs = buildList {
                            add(raw)
                            if (name != null) {
                                add("--name")
                                add(name)
                            }
                            if (pattern != null) {
                                add("--pattern")
                                add(pattern)
                            }
                        }
                        handleAdd(storage, addArgs)
                    }
                }

                "3" -> {
                    handleList(storage)
                    if (storage.loadRepos().isNotEmpty()) {
                        io.print("Çıkarılacak repo sıra numarası, adı veya URL'si: ")
                        val query = io.readLine()?.trim().orEmpty()
                        if (query.isNotBlank()) {
                            handleRemove(storage, listOf(query))
                        }
                    }
                }

                "4" -> {
                    io.print("İçe aktarılacak liste dosyasının yolu (.txt veya .json): ")
                    val path = io.readLine()?.trim().orEmpty()
                    if (path.isNotBlank()) {
                        io.print("Mod [1: Birleştir (varsayılan), 2: Mevcutları güncelle, 3: Listeyi değiştir]: ")
                        val modeChoice = io.readLine()?.trim().orEmpty()
                        val importArgs = buildList {
                            add(path)
                            when (modeChoice) {
                                "2" -> add("--update")
                                "3" -> add("--replace")
                            }
                        }
                        handleImport(storage, importArgs)
                    }
                }

                "5" -> {
                    io.print("Dışa aktarılacak dosya yolu (örn: repos.json, repos.txt veya '-' ile ekrana): ")
                    val path = io.readLine()?.trim().orEmpty()
                    if (path.isNotBlank()) {
                        if (path == "-") {
                            io.print("Format [json / txt] (varsayılan json): ")
                            val fmt = io.readLine()?.trim()?.takeIf { it.isNotBlank() }
                            val exportArgs = if (fmt != null) listOf(path, "--format", fmt) else listOf(path)
                            handleExport(storage, exportArgs)
                        } else {
                            handleExport(storage, listOf(path))
                        }
                    }
                }

                "6" -> handleCheck(storage, effectiveEnv, emptyList())

                "7" -> handleCheck(storage, effectiveEnv, listOf("--dry-run"))

                "0", "q", "exit", "quit" -> {
                    io.println("Çıkış yapılıyor.")
                    break
                }

                else -> io.println("Geçersiz seçim: '$choice'")
            }

            io.println()
        }
    }

    private fun printHelp() {
        io.println(
            """
            Release Installer — GitHub & GitLab Release Kurucu / Güncelleyici (Kotlin Multiplatform)

            Kullanım:
              release-installer                              Etkileşimli menüyü açar
              release-installer list                         Kayıtlı repoları ve kurulum durumlarını listeler
              release-installer add <repo> [--name N] [--pattern P]
                                                             Listeye GitHub veya GitLab reposu ekler
              release-installer remove <no|id|url|ad>        Listeden repo çıkarır (--all ile tümünü siler)
              release-installer import <dosya> [--update | --replace]
                                                             .txt veya .json dosyasından repoları içe aktarır
              release-installer export <dosya | -> [--format json|txt]
                                                             Kayıtlı repo listesini .json/.txt dosyasına veya
                                                             ekrana ('-') dışa aktarır
              release-installer check [seçenekler]           Release'leri kontrol eder, eksik olanı kurar,
                                                             kurulu olan için güncelleme sorar

            'import' Seçenekleri:
              --update, -u          Listede zaten bulunan repoların ad/desen bilgilerini günceller
              --replace, -r         Mevcut kayıtlı listeyi içe aktarılan liste ile tamamen değiştirir

            'export' Seçenekleri:
              --format, -f <tip>    Çıktı formatını belirtir: json veya txt (uzantıdan otomatik algılanır)

            'check' Seçenekleri:
              --list, -l <dosya>    Kayıtlı liste yerine verilen .txt/.json dosyasını kullanır
              --dry-run             İndirme/kurulum yapmadan sadece kontrol çıktısını gösterir
              --yes, -y             Güncelleme onaylarını sormadan otomatik kabul eder

            Genel Seçenekler:
              --config <dizin>      Veri ve ayar dizinini değiştirir (varsayılan: ~/.release-installer)

            Desteklenen Repo Formatları:
              https://github.com/owner/repo
              https://gitlab.com/group/subgroup/repo
              https://gitlab.sirket.com/ekip/uygulama
              github:owner/repo  |  gitlab:group/repo  |  owner/repo

            Ortam Değişkenleri (İsteğe Bağlı):
              GITHUB_TOKEN          GitHub API rate limit artışı ve özel repolar için
              GITLAB_TOKEN          GitLab özel repoları için Personal Access Token
            """.trimIndent(),
        )
    }
}
