package com.installer.parser

import com.installer.model.GitHost
import com.installer.model.RepoEntry
import com.installer.model.RepoListStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class RepoListFormat {
    JSON,
    TXT;

    companion object {
        fun parseOrNull(raw: String): RepoListFormat? = when (raw.trim().lowercase()) {
            "json" -> JSON
            "txt", "text", "plain" -> TXT
            else -> null
        }

        fun inferFromPath(path: String): RepoListFormat {
            val lower = path.trim().lowercase()
            return when {
                lower.endsWith(".txt") -> TXT
                lower.endsWith(".json") -> JSON
                else -> JSON
            }
        }
    }
}

object RepoParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    /**
     * Parses a repository specification into a normalized [RepoEntry].
     *
     * Supported formats:
     * - https://github.com/owner/repo
     * - https://github.com/owner/repo.git
     * - https://github.com/owner/repo/releases/latest
     * - https://gitlab.com/group/repo
     * - https://gitlab.com/group/subgroup/repo/-/releases
     * - https://gitlab.example.com/team/app (self-hosted GitLab)
     * - github:owner/repo  or  gh:owner/repo
     * - gitlab:group/repo  or  gl:group/repo
     * - gitlab:gitlab.example.com/group/repo
     * - owner/repo (defaults to GitHub)
     */
    fun parse(
        rawInput: String,
        customName: String? = null,
        assetPattern: String? = null,
    ): Result<RepoEntry> {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Repo adresi boş olamaz."))
        }

        // Prefix shorthand: github:, gh:, gitlab:, gl:
        val lower = trimmed.lowercase()
        when {
            lower.startsWith("github:") || lower.startsWith("gh:") -> {
                val remainder = trimmed.substringAfter(":").trim().trim('/')
                return buildGitHubEntry(remainder, customName, assetPattern)
            }

            lower.startsWith("gitlab:") || lower.startsWith("gl:") -> {
                val remainder = trimmed.substringAfter(":").trim().trim('/')
                return buildGitLabFromShorthand(remainder, customName, assetPattern)
            }

            lower.startsWith("http://") || lower.startsWith("https://") -> {
                return parseHttpUrl(trimmed, customName, assetPattern)
            }

            trimmed.startsWith("github.com/", ignoreCase = true) -> {
                return parseHttpUrl("https://$trimmed", customName, assetPattern)
            }

            trimmed.startsWith("gitlab.com/", ignoreCase = true) -> {
                return parseHttpUrl("https://$trimmed", customName, assetPattern)
            }

            else -> {
                // Default bare owner/repo to GitHub
                return buildGitHubEntry(trimmed.trim('/'), customName, assetPattern)
            }
        }
    }

    private fun parseHttpUrl(
        url: String,
        customName: String?,
        assetPattern: String?,
    ): Result<RepoEntry> {
        val schemeEnd = url.indexOf("://")
        val scheme = url.substring(0, schemeEnd).lowercase()
        val afterScheme = url.substring(schemeEnd + 3)
        val slashIndex = afterScheme.indexOf('/')
        if (slashIndex <= 0 || slashIndex == afterScheme.lastIndex) {
            return Result.failure(IllegalArgumentException("Geçersiz repo URL'si: $url"))
        }

        val hostName = afterScheme.substring(0, slashIndex).lowercase()
        val rawPath = afterScheme.substring(slashIndex + 1)
            .substringBefore('?')
            .substringBefore('#')
            .trim('/')

        val baseUrl = "$scheme://$hostName"

        return if (hostName == "github.com" || hostName == "www.github.com") {
            buildGitHubEntry(rawPath, customName, assetPattern)
        } else {
            // Treat gitlab.com and any self-hosted GitLab domain as GitLab
            buildGitLabEntry(baseUrl, hostName, rawPath, customName, assetPattern)
        }
    }

    private fun buildGitHubEntry(
        rawPath: String,
        customName: String?,
        assetPattern: String?,
    ): Result<RepoEntry> {
        val segments = rawPath
            .split('/')
            .filter { it.isNotBlank() }

        if (segments.size < 2) {
            return Result.failure(
                IllegalArgumentException("GitHub reposu 'owner/repo' formatında olmalıdır: $rawPath"),
            )
        }

        val owner = segments[0]
        val repo = segments[1].removeSuffix(".git")
        if (owner.isBlank() || repo.isBlank()) {
            return Result.failure(IllegalArgumentException("Geçersiz GitHub repo yolu: $rawPath"))
        }

        val ownerPath = "$owner/$repo"
        val id = "github:${ownerPath.lowercase()}"
        val displayName = customName?.takeIf { it.isNotBlank() } ?: repo

        return Result.success(
            RepoEntry(
                id = id,
                host = GitHost.GITHUB,
                baseUrl = "https://github.com",
                ownerPath = ownerPath,
                displayName = displayName,
                assetPattern = assetPattern?.takeIf { it.isNotBlank() },
            ),
        )
    }

    private fun buildGitLabFromShorthand(
        remainder: String,
        customName: String?,
        assetPattern: String?,
    ): Result<RepoEntry> {
        val segments = remainder.split('/').filter { it.isNotBlank() }
        if (segments.size < 2) {
            return Result.failure(
                IllegalArgumentException("GitLab reposu 'group/project' formatında olmalıdır: $remainder"),
            )
        }

        // Check if first segment is a custom domain (contains a dot and there are at least 3 segments)
        return if (segments.size >= 3 && segments[0].contains('.')) {
            val hostName = segments[0].lowercase()
            val path = segments.drop(1).joinToString("/")
            buildGitLabEntry("https://$hostName", hostName, path, customName, assetPattern)
        } else {
            buildGitLabEntry("https://gitlab.com", "gitlab.com", remainder, customName, assetPattern)
        }
    }

    private fun buildGitLabEntry(
        baseUrl: String,
        hostName: String,
        rawPath: String,
        customName: String?,
        assetPattern: String?,
    ): Result<RepoEntry> {
        // Strip GitLab UI sub-paths after /-/ (e.g., /-/releases, /-/tree/main)
        val beforeDash = rawPath.substringBefore("/-/").trim('/')
        val segments = beforeDash.split('/').filter { it.isNotBlank() }.toMutableList()
        if (segments.size < 2) {
            return Result.failure(
                IllegalArgumentException("GitLab proje yolu en az 'group/project' içermelidir: $rawPath"),
            )
        }

        // Also handle trailing /releases without /-/
        if (segments.size >= 3 && segments.last().equals("releases", ignoreCase = true)) {
            segments.removeAt(segments.lastIndex)
        }

        val lastSegment = segments.last().removeSuffix(".git")
        segments[segments.lastIndex] = lastSegment

        val ownerPath = segments.joinToString("/")
        val canonicalHost = if (hostName == "www.gitlab.com") "gitlab.com" else hostName
        val normalizedBase = if (canonicalHost == "gitlab.com") "https://gitlab.com" else baseUrl
        val id = if (canonicalHost == "gitlab.com") {
            "gitlab:${ownerPath.lowercase()}"
        } else {
            "gitlab:$canonicalHost/${ownerPath.lowercase()}"
        }
        val displayName = customName?.takeIf { it.isNotBlank() } ?: lastSegment

        return Result.success(
            RepoEntry(
                id = id,
                host = GitHost.GITLAB,
                baseUrl = normalizedBase,
                ownerPath = ownerPath,
                displayName = displayName,
                assetPattern = assetPattern?.takeIf { it.isNotBlank() },
            ),
        )
    }

    /**
     * Parses a repo list file which can be:
     * 1. JSON [RepoListStore] (`{ "repos": [...] }`)
     * 2. JSON array of strings (`["https://github.com/a/b", ...]`)
     * 3. JSON array of [RepoEntry]
     * 4. Plain text (one repo spec per line, `#` comments and blank lines ignored).
     *    Lines may also contain optional fields separated by `|`:
     *    `owner/repo | arm64` or `owner/repo | arm64 | Custom Name` or `owner/repo | | Custom Name`.
     */
    fun parseListContent(content: String): Pair<List<RepoEntry>, List<String>> {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return emptyList<RepoEntry>() to emptyList()

        if (trimmed.startsWith("{")) {
            val decoded = runCatching {
                json.decodeFromString<RepoListStore>(trimmed)
            }
            return decoded.fold(
                onSuccess = { it.repos to emptyList() },
                onFailure = { emptyList<RepoEntry>() to listOf("Geçersiz JSON repo listesi: ${it.message}") },
            )
        }

        if (trimmed.startsWith("[")) {
            runCatching {
                val entries = json.decodeFromString<List<RepoEntry>>(trimmed)
                return entries to emptyList()
            }
            val stringList = runCatching {
                json.decodeFromString<List<String>>(trimmed)
            }
            return stringList.fold(
                onSuccess = { strings ->
                    val parsed = mutableListOf<RepoEntry>()
                    val errors = mutableListOf<String>()
                    for (item in strings) {
                        parse(item).fold(
                            onSuccess = { parsed.add(it) },
                            onFailure = { errors.add("$item: ${it.message}") },
                        )
                    }
                    parsed to errors
                },
                onFailure = {
                    emptyList<RepoEntry>() to listOf("Geçersiz JSON repo listesi: ${it.message}")
                },
            )
        }

        val parsed = mutableListOf<RepoEntry>()
        val errors = mutableListOf<String>()

        trimmed.lines().forEachIndexed { index, rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachIndexed

            val parts = line.split('|').map { it.trim() }
            val spec = parts[0]
            val pattern = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
            val customName = parts.getOrNull(2)?.takeIf { it.isNotBlank() }

            parse(spec, customName = customName, assetPattern = pattern).fold(
                onSuccess = { parsed.add(it) },
                onFailure = { errors.add("Satır ${index + 1} ('$spec'): ${it.message}") },
            )
        }

        return parsed to errors
    }

    /**
     * Serializes a list of [RepoEntry] items into JSON or plain-text format
     * suitable for re-importing with [parseListContent].
     */
    fun formatListContent(repos: List<RepoEntry>, format: RepoListFormat): String {
        return when (format) {
            RepoListFormat.JSON -> prettyJson.encodeToString(RepoListStore(repos)) + "\n"
            RepoListFormat.TXT -> buildString {
                appendLine("# Release Installer Repo Listesi")
                appendLine("# Format: <repo-url> [| <asset-deseni> [| <ozel-ad>]]")
                for (repo in repos) {
                    val defaultName = repo.ownerPath.substringAfterLast('/')
                    val hasCustomName = repo.displayName.isNotBlank() && repo.displayName != defaultName
                    val pattern = repo.assetPattern?.takeIf { it.isNotBlank() }
                    when {
                        hasCustomName -> appendLine("${repo.webUrl} | ${pattern.orEmpty()} | ${repo.displayName}")
                        pattern != null -> appendLine("${repo.webUrl} | $pattern")
                        else -> appendLine(repo.webUrl)
                    }
                }
            }
        }
    }
}
