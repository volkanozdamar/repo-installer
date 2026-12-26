package com.installer.model

import kotlinx.serialization.Serializable

@Serializable
enum class GitHost {
    GITHUB,
    GITLAB,
}

@Serializable
enum class PlatformOs {
    MACOS,
    WINDOWS,
    LINUX,
    UNKNOWN;

    val expectedExtension: String
        get() = when (this) {
            MACOS -> ".dmg"
            WINDOWS -> ".exe"
            LINUX -> ".appimage"
            UNKNOWN -> ""
        }

    val displayName: String
        get() = when (this) {
            MACOS -> "macOS"
            WINDOWS -> "Windows"
            LINUX -> "Linux"
            UNKNOWN -> "Bilinmeyen OS"
        }
}

@Serializable
enum class CpuArch {
    ARM64,
    X64,
    UNKNOWN;

    val displayName: String
        get() = when (this) {
            ARM64 -> "arm64"
            X64 -> "x86_64"
            UNKNOWN -> "unknown"
        }
}

@Serializable
data class SystemEnvironment(
    val os: PlatformOs,
    val arch: CpuArch,
    val homeDir: String,
    val configDir: String,
    val tempDir: String,
)

@Serializable
data class RepoEntry(
    val id: String,
    val host: GitHost,
    val baseUrl: String,
    val ownerPath: String,
    val displayName: String,
    val assetPattern: String? = null,
) {
    val webUrl: String
        get() = "${baseUrl.trimEnd('/')}/$ownerPath"
}

@Serializable
data class RepoListStore(
    val repos: List<RepoEntry> = emptyList(),
)

@Serializable
data class InstalledApp(
    val repoId: String,
    val version: String,
    val assetName: String,
    val installPath: String,
    val installedAtEpochMs: Long,
    val isVirtualPath: Boolean = false,
)

@Serializable
data class InstallStateStore(
    val installed: Map<String, InstalledApp> = emptyMap(),
)

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long? = null,
)

data class ReleaseInfo(
    val tagName: String,
    val name: String,
    val htmlUrl: String? = null,
    val publishedAt: String? = null,
    val isPrerelease: Boolean = false,
    val assets: List<ReleaseAsset> = emptyList(),
)

data class CommandResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
) {
    val isSuccess: Boolean get() = exitCode == 0
}
