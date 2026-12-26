package com.installer.service

import com.installer.cli.CliApp
import com.installer.installer.InstallOutcome
import com.installer.installer.PackageInstaller
import com.installer.model.CpuArch
import com.installer.model.GitHost
import com.installer.model.PlatformOs
import com.installer.model.ReleaseAsset
import com.installer.model.ReleaseInfo
import com.installer.model.RepoEntry
import com.installer.model.SystemEnvironment
import com.installer.network.ReleaseApiClient
import com.installer.platform.currentTimeMillis
import com.installer.platform.detectSystemEnvironment
import com.installer.storage.FileOps
import com.installer.storage.StorageRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ReleaseManagerAndCliTest {

    private class FakeConsole(private val answers: ArrayDeque<String> = ArrayDeque()) : ConsoleIO {
        val output = StringBuilder()
        override fun println(message: String) {
            output.appendLine(message)
        }

        override fun print(message: String) {
            output.append(message)
        }

        override fun readLine(): String? = if (answers.isEmpty()) null else answers.removeFirst()
    }

    private class FakeReleaseClient(
        var releaseByRepoId: MutableMap<String, ReleaseInfo>,
    ) : ReleaseApiClient {
        var downloadCount = 0

        override suspend fun fetchLatestRelease(repo: RepoEntry): Result<ReleaseInfo> {
            val info = releaseByRepoId[repo.id]
                ?: return Result.failure(IllegalStateException("Not found: ${repo.id}"))
            return Result.success(info)
        }

        override suspend fun downloadAsset(
            asset: ReleaseAsset,
            destinationPath: String,
            repoHost: GitHost?,
            onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        ): Result<String> {
            downloadCount++
            FileOps.writeText(destinationPath, "fake-binary-${asset.name}")
            onProgress(100, 100)
            return Result.success(destinationPath)
        }

        override fun close() = Unit
    }

    private class FakeInstaller(private val appsRoot: String) : PackageInstaller {
        val installedNames = mutableListOf<String>()

        override fun install(
            repo: RepoEntry,
            downloadedFilePath: String,
            assetName: String,
            env: SystemEnvironment,
        ): InstallOutcome {
            installedNames.add(assetName)
            val dest = FileOps.joinPath(appsRoot, "${repo.displayName}.installed")
            FileOps.writeText(dest, assetName)
            FileOps.deleteRecursively(downloadedFilePath)
            return InstallOutcome.Success(installPath = dest, details = "Kuruldu: $dest")
        }
    }

    @Test
    fun endToEndAddInstallCheckUpdatePromptAndRemove() = runTest {
        val baseTemp = FileOps.joinPath(
            detectSystemEnvironment().tempDir,
            "release-installer-test-${currentTimeMillis()}",
        )
        val configDir = FileOps.joinPath(baseTemp, "config")
        val appsDir = FileOps.joinPath(baseTemp, "apps")
        val tempDir = FileOps.joinPath(baseTemp, "tmp")

        try {
            val env = SystemEnvironment(
                os = PlatformOs.MACOS,
                arch = CpuArch.ARM64,
                homeDir = baseTemp,
                configDir = configDir,
                tempDir = tempDir,
            )

            val releases = mutableMapOf(
                "github:acme/editor" to ReleaseInfo(
                    tagName = "v1.0.0",
                    name = "v1.0.0",
                    assets = listOf(
                        ReleaseAsset("Editor-1.0.0-arm64.dmg", "https://example.com/Editor-1.0.0-arm64.dmg", 1024),
                    ),
                ),
            )
            val fakeClient = FakeReleaseClient(releases)
            val fakeInstaller = FakeInstaller(appsDir)

            // 1. Add repo via CLI
            val io1 = FakeConsole()
            val cli = CliApp(
                env = env,
                io = io1,
                releaseClientFactory = { fakeClient },
                installer = fakeInstaller,
            )
            cli.run(arrayOf("add", "https://github.com/acme/editor"))
            val storage = StorageRepository(configDir)
            assertEquals(1, storage.loadRepos().size)

            // 2. Check -> not installed yet -> automatically downloads & installs v1.0.0
            cli.run(arrayOf("check"))
            assertEquals(1, fakeClient.downloadCount)
            assertEquals(listOf("Editor-1.0.0-arm64.dmg"), fakeInstaller.installedNames)
            val installedV1 = storage.getInstalledApp("github:acme/editor")
            assertNotNull(installedV1)
            assertEquals("v1.0.0", installedV1.version)

            // 3. Check again with same version -> up-to-date, no download
            cli.run(arrayOf("check"))
            assertEquals(1, fakeClient.downloadCount)

            // 4. New version v2.0.0 released -> user answers "h" (no) -> skipped!
            releases["github:acme/editor"] = ReleaseInfo(
                tagName = "v2.0.0",
                name = "v2.0.0",
                assets = listOf(
                    ReleaseAsset("Editor-2.0.0-arm64.dmg", "https://example.com/Editor-2.0.0-arm64.dmg", 2048),
                ),
            )
            val declineIo = FakeConsole(ArrayDeque(listOf("h")))
            val cliDecline = CliApp(
                env = env,
                io = declineIo,
                releaseClientFactory = { fakeClient },
                installer = fakeInstaller,
            )
            cliDecline.run(arrayOf("check"))
            assertEquals(1, fakeClient.downloadCount)
            assertEquals("v1.0.0", storage.getInstalledApp("github:acme/editor")?.version)
            assertTrue(declineIo.output.toString().contains("güncellensin mi?"))

            // 5. Same v2.0.0 -> user answers "e" (yes) -> downloads & updates to v2.0.0!
            val approveIo = FakeConsole(ArrayDeque(listOf("e")))
            val cliApprove = CliApp(
                env = env,
                io = approveIo,
                releaseClientFactory = { fakeClient },
                installer = fakeInstaller,
            )
            cliApprove.run(arrayOf("check"))
            assertEquals(2, fakeClient.downloadCount)
            assertEquals("v2.0.0", storage.getInstalledApp("github:acme/editor")?.version)

            // 6. Remove repo by index 1
            cli.run(arrayOf("remove", "1"))
            assertTrue(storage.loadRepos().isEmpty())
        } finally {
            FileOps.deleteRecursively(baseTemp)
        }
    }

    @Test
    fun exportAndImportRoundTripAcrossJsonTxtModesAndMenu() = runTest {
        val baseTemp = FileOps.joinPath(
            detectSystemEnvironment().tempDir,
            "release-installer-io-test-${currentTimeMillis()}",
        )
        val configDir1 = FileOps.joinPath(baseTemp, "config1")
        val configDir2 = FileOps.joinPath(baseTemp, "config2")
        val tempDir = FileOps.joinPath(baseTemp, "tmp")
        val jsonExportPath = FileOps.joinPath(baseTemp, "exports", "repos.json")
        val txtExportPath = FileOps.joinPath(baseTemp, "exports", "repos.txt")

        try {
            val env1 = SystemEnvironment(
                os = PlatformOs.MACOS,
                arch = CpuArch.ARM64,
                homeDir = baseTemp,
                configDir = configDir1,
                tempDir = tempDir,
            )
            val env2 = env1.copy(configDir = configDir2)
            val fakeClient = FakeReleaseClient(mutableMapOf())
            val fakeInstaller = FakeInstaller(FileOps.joinPath(baseTemp, "apps"))

            val io1 = FakeConsole()
            val cli1 = CliApp(env = env1, io = io1, releaseClientFactory = { fakeClient }, installer = fakeInstaller)

            // Exporting when empty reports message and does not create file
            cli1.run(arrayOf("export", jsonExportPath))
            assertTrue(io1.output.toString().contains("Kayıtlı repo yok"))
            assertTrue(!FileOps.exists(jsonExportPath))

            // Add repos with custom name and pattern
            cli1.run(arrayOf("add", "https://github.com/acme/app1", "--name", "Acme One", "--pattern", "arm64"))
            cli1.run(arrayOf("add", "https://gitlab.com/team/app2"))

            // Export as JSON and TXT
            cli1.run(arrayOf("export", jsonExportPath))
            cli1.run(arrayOf("export", txtExportPath))
            assertTrue(FileOps.exists(jsonExportPath))
            assertTrue(FileOps.exists(txtExportPath))

            // Export to stdout ('-') with explicit --format txt
            val stdoutIo = FakeConsole()
            val cliStdout = CliApp(env = env1, io = stdoutIo, releaseClientFactory = { fakeClient }, installer = fakeInstaller)
            cliStdout.run(arrayOf("export", "-", "--format", "txt"))
            assertTrue(stdoutIo.output.toString().contains("https://github.com/acme/app1 | arm64 | Acme One"))
            assertTrue(stdoutIo.output.toString().contains("https://gitlab.com/team/app2"))

            // Import JSON into fresh config2
            val io2 = FakeConsole()
            val cli2 = CliApp(env = env2, io = io2, releaseClientFactory = { fakeClient }, installer = fakeInstaller)
            cli2.run(arrayOf("import", jsonExportPath))
            val storage1 = StorageRepository(configDir1)
            val storage2 = StorageRepository(configDir2)
            assertEquals(storage1.loadRepos(), storage2.loadRepos())

            // Modify app1 in a new TXT file and test --update vs default merge
            val updatedTxtPath = FileOps.joinPath(baseTemp, "exports", "updated.txt")
            FileOps.writeText(
                updatedTxtPath,
                """
                https://github.com/acme/app1 | universal | Acme Renamed
                https://github.com/acme/app3
                """.trimIndent(),
            )
            // Default merge keeps existing app1 unchanged and adds app3
            cli2.run(arrayOf("import", updatedTxtPath))
            assertEquals(3, storage2.loadRepos().size)
            assertEquals("Acme One", storage2.loadRepos().first { it.id == "github:acme/app1" }.displayName)

            // --update updates existing app1 metadata
            cli2.run(arrayOf("import", updatedTxtPath, "--update"))
            assertEquals(3, storage2.loadRepos().size)
            val updatedApp1 = storage2.loadRepos().first { it.id == "github:acme/app1" }
            assertEquals("Acme Renamed", updatedApp1.displayName)
            assertEquals("universal", updatedApp1.assetPattern)

            // --replace replaces entire saved list with TXT export (back to 2 original entries)
            cli2.run(arrayOf("import", txtExportPath, "--replace"))
            assertEquals(storage1.loadRepos(), storage2.loadRepos())

            // Interactive menu: option 5 (export) and option 4 (import --replace)
            val menuExportPath = FileOps.joinPath(baseTemp, "exports", "menu-export.json")
            val menuIo = FakeConsole(
                ArrayDeque(
                    listOf(
                        "5",
                        menuExportPath,
                        "4",
                        updatedTxtPath,
                        "3",
                        "0",
                    ),
                ),
            )
            val menuCli = CliApp(env = env2, io = menuIo, releaseClientFactory = { fakeClient }, installer = fakeInstaller)
            menuCli.run(arrayOf("menu"))
            assertTrue(FileOps.exists(menuExportPath))
            assertEquals(2, storage2.loadRepos().size)
            assertEquals(listOf("github:acme/app1", "github:acme/app3"), storage2.loadRepos().map { it.id })
        } finally {
            FileOps.deleteRecursively(baseTemp)
        }
    }
}
