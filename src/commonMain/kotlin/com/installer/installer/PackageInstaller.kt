package com.installer.installer

import com.installer.model.PlatformOs
import com.installer.model.RepoEntry
import com.installer.model.SystemEnvironment
import com.installer.platform.currentTimeMillis
import com.installer.platform.makeExecutable
import com.installer.platform.runCommand
import com.installer.storage.FileOps

sealed interface InstallOutcome {
    data class Success(
        val installPath: String,
        val isVirtualPath: Boolean = false,
        val details: String? = null,
    ) : InstallOutcome

    data class Failure(val reason: String) : InstallOutcome
}

interface PackageInstaller {
    fun install(
        repo: RepoEntry,
        downloadedFilePath: String,
        assetName: String,
        env: SystemEnvironment,
    ): InstallOutcome
}

class DefaultPackageInstaller(
    private val commandRunner: (List<String>) -> com.installer.model.CommandResult = ::runCommand,
    private val executableMarker: (String) -> Boolean = ::makeExecutable,
) : PackageInstaller {

    override fun install(
        repo: RepoEntry,
        downloadedFilePath: String,
        assetName: String,
        env: SystemEnvironment,
    ): InstallOutcome {
        return when (env.os) {
            PlatformOs.MACOS -> installMacOsDmg(downloadedFilePath, env)
            PlatformOs.LINUX -> installLinuxAppImage(repo, downloadedFilePath, assetName, env)
            PlatformOs.WINDOWS -> installWindowsExe(repo, downloadedFilePath, assetName, env)
            PlatformOs.UNKNOWN -> InstallOutcome.Failure("Desteklenmeyen işletim sistemi.")
        }
    }

    private fun installMacOsDmg(
        dmgPath: String,
        env: SystemEnvironment,
    ): InstallOutcome {
        val mountPoint = FileOps.joinPath(env.tempDir, "release-installer-mount-${currentTimeMillis()}")
        FileOps.createDirectories(mountPoint)

        val attach = commandRunner(
            listOf(
                "hdiutil",
                "attach",
                dmgPath,
                "-nobrowse",
                "-readonly",
                "-mountpoint",
                mountPoint,
            ),
        )

        if (!attach.isSuccess) {
            FileOps.deleteRecursively(mountPoint)
            return InstallOutcome.Failure(
                "DMG bağlanamadı (hdiutil attach): ${attach.stderr.ifBlank { attach.stdout }}",
            )
        }

        try {
            val entries = FileOps.listEntries(mountPoint)
            val appBundle = entries.firstOrNull { it.name.endsWith(".app", ignoreCase = true) }

            if (appBundle != null) {
                val targetBaseDir = resolveMacApplicationsDir(env)
                FileOps.createDirectories(targetBaseDir)
                val destAppPath = FileOps.joinPath(targetBaseDir, appBundle.name)

                if (FileOps.exists(destAppPath)) {
                    val rmResult = commandRunner(listOf("rm", "-rf", destAppPath))
                    if (!rmResult.isSuccess) {
                        return InstallOutcome.Failure(
                            "Mevcut uygulama silinemedi ($destAppPath): ${rmResult.stderr}",
                        )
                    }
                }

                val copy = commandRunner(listOf("ditto", appBundle.toString(), destAppPath))
                if (!copy.isSuccess) {
                    return InstallOutcome.Failure(
                        "Uygulama kopyalanamadı (ditto): ${copy.stderr.ifBlank { copy.stdout }}",
                    )
                }

                // Clear quarantine attribute if present so the installed app opens smoothly
                commandRunner(listOf("xattr", "-dr", "com.apple.quarantine", destAppPath))

                return InstallOutcome.Success(
                    installPath = destAppPath,
                    details = "${appBundle.name} -> $destAppPath kuruldu.",
                )
            }

            // Fallback: check if DMG contains a .pkg installer
            val pkgFile = entries.firstOrNull { it.name.endsWith(".pkg", ignoreCase = true) }
            if (pkgFile != null) {
                val openRes = commandRunner(listOf("open", "-W", pkgFile.toString()))
                if (!openRes.isSuccess) {
                    return InstallOutcome.Failure("PKG yükleyici açılamadı: ${openRes.stderr}")
                }
                return InstallOutcome.Success(
                    installPath = "macos-pkg:${pkgFile.name}",
                    isVirtualPath = true,
                    details = "PKG yükleyici çalıştırıldı: ${pkgFile.name}",
                )
            }

            return InstallOutcome.Failure(
                "DMG içinde .app veya .pkg bulunamadı. İçerik: ${entries.joinToString { it.name }}",
            )
        } finally {
            commandRunner(listOf("hdiutil", "detach", mountPoint, "-force"))
            FileOps.deleteRecursively(mountPoint)
            FileOps.deleteRecursively(dmgPath)
        }
    }

    private fun resolveMacApplicationsDir(env: SystemEnvironment): String {
        val probe = "/Applications/.release-installer-write-test-${currentTimeMillis()}"
        val writable = runCatching {
            FileOps.writeText(probe, "ok")
            FileOps.deleteRecursively(probe)
            true
        }.getOrElse { false }

        return if (writable) {
            "/Applications"
        } else {
            FileOps.joinPath(env.homeDir, "Applications")
        }
    }

    private fun installLinuxAppImage(
        repo: RepoEntry,
        downloadedFilePath: String,
        assetName: String,
        env: SystemEnvironment,
    ): InstallOutcome {
        val safeName = sanitizeFileName(repo.displayName)
        val appsDir = FileOps.joinPath(env.homeDir, "Applications")
        FileOps.createDirectories(appsDir)

        val destPath = FileOps.joinPath(appsDir, "$safeName.AppImage")
        runCatching {
            FileOps.copyFile(downloadedFilePath, destPath)
        }.onFailure { err ->
            return InstallOutcome.Failure("AppImage kopyalanamadı: ${err.message}")
        }

        if (!executableMarker(destPath)) {
            val chmod = commandRunner(listOf("chmod", "+x", destPath))
            if (!chmod.isSuccess) {
                return InstallOutcome.Failure("chmod +x başarısız: ${chmod.stderr}")
            }
        }

        // Create CLI symlink in ~/.local/bin
        val localBinDir = FileOps.joinPath(env.homeDir, ".local", "bin")
        runCatching {
            FileOps.createDirectories(localBinDir)
            val linkPath = FileOps.joinPath(localBinDir, safeName.lowercase())
            commandRunner(listOf("ln", "-sf", destPath, linkPath))
        }

        // Create .desktop entry for desktop launcher integration
        val desktopDir = FileOps.joinPath(env.homeDir, ".local", "share", "applications")
        runCatching {
            FileOps.createDirectories(desktopDir)
            val desktopFile = FileOps.joinPath(desktopDir, "release-installer-${safeName.lowercase()}.desktop")
            val content = buildString {
                appendLine("[Desktop Entry]")
                appendLine("Type=Application")
                appendLine("Name=${repo.displayName}")
                appendLine("Comment=Installed from ${repo.webUrl}")
                appendLine("Exec=\"$destPath\" %U")
                appendLine("Terminal=false")
                appendLine("Categories=Utility;")
            }
            FileOps.writeText(desktopFile, content)
        }

        FileOps.deleteRecursively(downloadedFilePath)

        return InstallOutcome.Success(
            installPath = destPath,
            details = "$assetName -> $destPath kuruldu ve çalıştırılabilir yapıldı.",
        )
    }

    private fun installWindowsExe(
        repo: RepoEntry,
        downloadedFilePath: String,
        assetName: String,
        env: SystemEnvironment,
    ): InstallOutcome {
        val lower = assetName.lowercase()
        val isPortable = lower.contains("portable") && !lower.contains("setup") && !lower.contains("install")

        if (isPortable) {
            val appsDir = FileOps.joinPath(env.configDir, "apps", sanitizeFileName(repo.displayName))
            FileOps.createDirectories(appsDir)
            val destPath = FileOps.joinPath(appsDir, assetName)
            runCatching {
                FileOps.copyFile(downloadedFilePath, destPath)
            }.onFailure { err ->
                return InstallOutcome.Failure("Portable EXE kopyalanamadı: ${err.message}")
            }
            FileOps.deleteRecursively(downloadedFilePath)
            return InstallOutcome.Success(
                installPath = destPath,
                isVirtualPath = false,
                details = "Portable uygulama $destPath konumuna yerleştirildi.",
            )
        }

        // Run Windows installer and wait until completion (handles spaces and UAC elevation cleanly)
        val psEscapedPath = downloadedFilePath.replace("'", "''")
        val psScript =
            "\$p = Start-Process -FilePath '$psEscapedPath' -Wait -PassThru; " +
                "if (\$null -eq \$p) { exit 1 } else { exit \$p.ExitCode }"
        val execResult = commandRunner(listOf("powershell", "-NoProfile", "-Command", psScript))
        if (!execResult.isSuccess) {
            return InstallOutcome.Failure(
                "Windows kurulum dosyası başarısız oldu (kod ${execResult.exitCode}): ${execResult.stderr}",
            )
        }

        FileOps.deleteRecursively(downloadedFilePath)
        return InstallOutcome.Success(
            installPath = "windows-installer:${repo.id}",
            isVirtualPath = true,
            details = "$assetName kurulum sihirbazı tamamlandı.",
        )
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("[^A-Za-z0-9._-]"), "-")
            .trim('-', '.')
        return cleaned.ifBlank { "app" }
    }
}
