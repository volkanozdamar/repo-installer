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
}
