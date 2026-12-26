package com.installer.matcher

import com.installer.model.CpuArch
import com.installer.model.PlatformOs
import com.installer.model.ReleaseAsset

data class ScoredAsset(
    val asset: ReleaseAsset,
    val score: Int,
    val notes: List<String>,
)

object AssetMatcher {

    private val ignoredSuffixes = listOf(
        ".sha256",
        ".sha512",
        ".sha1",
        ".md5",
        ".sig",
        ".asc",
        ".zsync",
        ".blockmap",
        ".txt",
        ".json",
    )

    private val arm64Tokens = listOf("arm64", "aarch64", "apple-silicon", "applesilicon", "apple_silicon", "m1", "m2", "m3")
    private val x64Tokens = listOf("x86_64", "x86-64", "amd64", "x64", "intel", "win64")
    private val x86LegacyTokens = listOf("i386", "i686", "ia32", "win32", "x86_32", "32bit", "32-bit")
    private val universalTokens = listOf("universal", "all", "fat")

    fun findMatchingAssets(
        assets: List<ReleaseAsset>,
        os: PlatformOs,
        arch: CpuArch,
        customPattern: String? = null,
    ): List<ScoredAsset> {
        val ext = os.expectedExtension
        if (ext.isEmpty()) return emptyList()

        val candidates = assets.filter { asset ->
            val nameLower = asset.name.lowercase()
            if (ignoredSuffixes.any { nameLower.endsWith(it) }) return@filter false
            if (!nameLower.endsWith(ext)) return@filter false
            // Exclude uninstallers on Windows
            if (os == PlatformOs.WINDOWS && (nameLower.contains("uninstall") || nameLower.contains("uninst"))) {
                return@filter false
            }
            true
        }

        return candidates.mapNotNull { asset ->
            scoreAsset(asset, os, arch, customPattern)
        }.sortedWith(
            compareByDescending<ScoredAsset> { it.score }
                .thenBy { it.asset.name.length }
                .thenBy { it.asset.name.lowercase() },
        )
    }

    fun selectBestAsset(
        assets: List<ReleaseAsset>,
        os: PlatformOs,
        arch: CpuArch,
        customPattern: String? = null,
    ): ScoredAsset? = findMatchingAssets(assets, os, arch, customPattern).firstOrNull()

    private fun scoreAsset(
        asset: ReleaseAsset,
        os: PlatformOs,
        arch: CpuArch,
        customPattern: String?,
    ): ScoredAsset? {
        val nameLower = asset.name.lowercase()
        var score = 0
        val notes = mutableListOf<String>()

        if (!customPattern.isNullOrBlank()) {
            val matched = runCatching {
                Regex(customPattern, RegexOption.IGNORE_CASE).containsMatchIn(asset.name)
            }.getOrElse {
                nameLower.contains(customPattern.lowercase())
            }
            if (matched) {
                score += 120
                notes.add("desen eşleşti")
            } else {
                score -= 20
            }
        }

        val hasArm64 = containsAnyToken(nameLower, arm64Tokens)
        val hasX64 = containsAnyToken(nameLower, x64Tokens)
        val hasX86Legacy = !hasX64 && containsAnyToken(nameLower, x86LegacyTokens)
        val hasUniversal = containsAnyToken(nameLower, universalTokens)

        when (arch) {
            CpuArch.ARM64 -> when {
                hasArm64 -> {
                    score += 60
                    notes.add("arm64")
                }

                hasUniversal -> {
                    score += 40
                    notes.add("universal")
                }

                !hasX64 && !hasX86Legacy -> {
                    score += 20
                    notes.add("mimari bağımsız")
                }

                hasX64 -> {
                    // On macOS Apple Silicon, x64 DMG can still run via Rosetta 2 as fallback
                    if (os == PlatformOs.MACOS) {
                        score -= 30
                        notes.add("x64 (Rosetta)")
                    } else {
                        return null // Incompatible architecture on Linux/Windows ARM64
                    }
                }

                else -> return null
            }

            CpuArch.X64 -> when {
                hasX64 -> {
                    score += 60
                    notes.add("x86_64")
                }

                hasUniversal -> {
                    score += 40
                    notes.add("universal")
                }

                !hasArm64 && !hasX86Legacy -> {
                    score += 20
                    notes.add("mimari bağımsız")
                }

                hasX86Legacy && os == PlatformOs.WINDOWS -> {
                    score -= 10
                    notes.add("32-bit fallback")
                }

                hasArm64 -> return null // ARM64 binary cannot run on x86_64
                else -> return null
            }

            CpuArch.UNKNOWN -> {
                if (hasUniversal) score += 20
            }
        }

        if (os == PlatformOs.WINDOWS) {
            when {
                nameLower.contains("setup") || nameLower.contains("installer") -> {
                    score += 15
                    notes.add("kurulum dosyası")
                }

                nameLower.contains("portable") -> {
                    score += 5
                    notes.add("portable")
                }
            }
        }

        return ScoredAsset(asset, score, notes)
    }

    private fun containsAnyToken(text: String, tokens: List<String>): Boolean {
        return tokens.any { token ->
            val regex = Regex("""(^|[^a-z0-9])${Regex.escape(token)}($|[^a-z0-9])""")
            regex.containsMatchIn(text)
        }
    }
}
