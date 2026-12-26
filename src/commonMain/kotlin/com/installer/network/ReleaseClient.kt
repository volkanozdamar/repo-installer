package com.installer.network

import com.installer.model.GitHost
import com.installer.model.ReleaseAsset
import com.installer.model.ReleaseInfo
import com.installer.model.RepoEntry
import com.installer.platform.createPlatformHttpClient
import com.installer.platform.getEnv
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.http.encodeURLParameter
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.readAvailable
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val name: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
internal data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long? = null,
)

@Serializable
internal data class GitLabReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val name: String? = null,
    val description: String? = null,
    @SerialName("released_at") val releasedAt: String? = null,
    @SerialName("upcoming_release") val upcomingRelease: Boolean = false,
    val assets: GitLabAssetsDto? = null,
    @SerialName("_links") val links: GitLabMetaLinksDto? = null,
)

@Serializable
internal data class GitLabAssetsDto(
    val links: List<GitLabAssetLinkDto> = emptyList(),
)

@Serializable
internal data class GitLabAssetLinkDto(
    val name: String,
    val url: String,
    @SerialName("direct_asset_url") val directAssetUrl: String? = null,
)

@Serializable
internal data class GitLabMetaLinksDto(
    val self: String? = null,
)

interface ReleaseApiClient {
    suspend fun fetchLatestRelease(repo: RepoEntry): Result<ReleaseInfo>
    suspend fun downloadAsset(
        asset: ReleaseAsset,
        destinationPath: String,
        repoHost: GitHost? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): Result<String>

    fun close()
}

class KtorReleaseClient(
    private val httpClient: HttpClient = defaultHttpClient(),
    private val envProvider: (String) -> String? = ::getEnv,
) : ReleaseApiClient {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun fetchLatestRelease(repo: RepoEntry): Result<ReleaseInfo> {
        return when (repo.host) {
            GitHost.GITHUB -> fetchGitHubLatest(repo)
            GitHost.GITLAB -> fetchGitLabLatest(repo)
        }
    }

    private suspend fun fetchGitHubLatest(repo: RepoEntry): Result<ReleaseInfo> = runCatching {
        val token = envProvider("GITHUB_TOKEN")?.takeIf { it.isNotBlank() }
        val latestUrl = "https://api.github.com/repos/${repo.ownerPath}/releases/latest"

        val response = httpClient.get(latestUrl) {
            header(HttpHeaders.Accept, "application/vnd.github+json")
            header(HttpHeaders.UserAgent, USER_AGENT)
            header("X-GitHub-Api-Version", "2022-11-28")
            if (token != null) {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }

        val dto: GitHubReleaseDto = when (response.status) {
            HttpStatusCode.OK -> response.body()
            HttpStatusCode.NotFound -> {
                // Fallback to the most recent release (e.g. if repo only publishes prereleases)
                val listUrl = "https://api.github.com/repos/${repo.ownerPath}/releases?per_page=1"
                val fallbackResp = httpClient.get(listUrl) {
                    header(HttpHeaders.Accept, "application/vnd.github+json")
                    header(HttpHeaders.UserAgent, USER_AGENT)
                    if (token != null) {
                        header(HttpHeaders.Authorization, "Bearer $token")
                    }
                }
                if (fallbackResp.status != HttpStatusCode.OK) {
                    error("GitHub release bulunamadı (${fallbackResp.status}): ${repo.ownerPath}")
                }
                val list: List<GitHubReleaseDto> = fallbackResp.body()
                list.firstOrNull() ?: error("GitHub reposunda yayınlanmış release yok: ${repo.ownerPath}")
            }

            HttpStatusCode.Forbidden, HttpStatusCode.TooManyRequests -> {
                error(
                    "GitHub API rate limit veya yetki hatası (${response.status}). " +
                        "GITHUB_TOKEN ortam değişkenini tanımlayabilirsiniz.",
                )
            }

            else -> {
                val body = runCatching { response.bodyAsText() }.getOrDefault("")
                error("GitHub API hatası (${response.status}): ${body.take(200)}")
            }
        }

        ReleaseInfo(
            tagName = dto.tagName,
            name = dto.name?.takeIf { it.isNotBlank() } ?: dto.tagName,
            htmlUrl = dto.htmlUrl,
            publishedAt = dto.publishedAt,
            isPrerelease = dto.prerelease,
            assets = dto.assets.map {
                ReleaseAsset(
                    name = it.name,
                    downloadUrl = it.browserDownloadUrl,
                    sizeBytes = it.size,
                )
            },
        )
    }

    private suspend fun fetchGitLabLatest(repo: RepoEntry): Result<ReleaseInfo> = runCatching {
        val token = envProvider("GITLAB_TOKEN")?.takeIf { it.isNotBlank() }
        val encodedProject = repo.ownerPath.encodeURLParameter()
        val apiUrl = "${repo.baseUrl.trimEnd('/')}/api/v4/projects/$encodedProject/releases?per_page=1"

        val response = httpClient.get(apiUrl) {
            header(HttpHeaders.Accept, "application/json")
            header(HttpHeaders.UserAgent, USER_AGENT)
            if (token != null) {
                header("PRIVATE-TOKEN", token)
            }
        }

        if (response.status != HttpStatusCode.OK) {
            val body = runCatching { response.bodyAsText() }.getOrDefault("")
            error("GitLab API hatası (${response.status}) [${repo.ownerPath}]: ${body.take(200)}")
        }

        val releases: List<GitLabReleaseDto> = response.body()
        val dto = releases.firstOrNull()
            ?: error("GitLab projesinde yayınlanmış release yok: ${repo.ownerPath}")

        val assets = collectGitLabAssets(repo, dto)

        ReleaseInfo(
            tagName = dto.tagName,
            name = dto.name?.takeIf { it.isNotBlank() } ?: dto.tagName,
            htmlUrl = dto.links?.self ?: "${repo.webUrl}/-/releases/${dto.tagName}",
            publishedAt = dto.releasedAt,
            isPrerelease = dto.upcomingRelease,
            assets = assets,
        )
    }

    private fun collectGitLabAssets(repo: RepoEntry, dto: GitLabReleaseDto): List<ReleaseAsset> {
        val result = mutableListOf<ReleaseAsset>()
        val seenUrls = mutableSetOf<String>()

        dto.assets?.links.orEmpty().forEach { link ->
            val url = link.directAssetUrl?.takeIf { it.isNotBlank() } ?: link.url
            if (url.isNotBlank() && seenUrls.add(url)) {
                val fileName = resolveAssetName(link.name, url)
                result.add(ReleaseAsset(name = fileName, downloadUrl = url, sizeBytes = null))
            }
        }

        // Also scan release markdown description for uploaded package links (/uploads/... or direct URLs)
        val desc = dto.description.orEmpty()
        if (desc.isNotBlank()) {
            val mdLinkRegex = Regex("""\[([^\]]+)]\(([^)\s]+)\)""")
            for (match in mdLinkRegex.findAll(desc)) {
                val label = match.groupValues[1].trim()
                val rawLink = match.groupValues[2].trim()
                val resolvedUrl = when {
                    rawLink.startsWith("http://") || rawLink.startsWith("https://") -> rawLink
                    rawLink.startsWith("/uploads/") -> "${repo.webUrl}$rawLink"
                    rawLink.startsWith("/") -> "${repo.baseUrl.trimEnd('/')}$rawLink"
                    else -> continue
                }
                val fileName = resolveAssetName(label, resolvedUrl)
                val lower = fileName.lowercase()
                if ((lower.endsWith(".dmg") || lower.endsWith(".exe") || lower.endsWith(".appimage")) &&
                    seenUrls.add(resolvedUrl)
                ) {
                    result.add(ReleaseAsset(name = fileName, downloadUrl = resolvedUrl, sizeBytes = null))
                }
            }
        }

        return result
    }

    private fun resolveAssetName(label: String, url: String): String {
        val urlFile = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val labelLower = label.lowercase()
        val urlLower = urlFile.lowercase()
        val hasKnownExt: (String) -> Boolean = {
            it.endsWith(".dmg") || it.endsWith(".exe") || it.endsWith(".appimage")
        }
        return when {
            hasKnownExt(labelLower) -> label
            hasKnownExt(urlLower) -> urlFile
            label.isNotBlank() -> label
            else -> urlFile
        }
    }

    override suspend fun downloadAsset(
        asset: ReleaseAsset,
        destinationPath: String,
        repoHost: GitHost?,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String> = runCatching {
        val dest = Path(destinationPath)
        dest.parent?.let { SystemFileSystem.createDirectories(it, mustCreate = false) }

        val ghToken = envProvider("GITHUB_TOKEN")?.takeIf { it.isNotBlank() }
        val glToken = envProvider("GITLAB_TOKEN")?.takeIf { it.isNotBlank() }

        httpClient.prepareGet(asset.downloadUrl) {
            header(HttpHeaders.UserAgent, USER_AGENT)
            when (repoHost) {
                GitHost.GITHUB -> if (ghToken != null && asset.downloadUrl.contains("api.github.com")) {
                    header(HttpHeaders.Authorization, "Bearer $ghToken")
                }

                GitHost.GITLAB -> if (glToken != null) {
                    header("PRIVATE-TOKEN", glToken)
                }

                null -> Unit
            }
        }.execute { response ->
            if (response.status.value !in 200..299) {
                error("İndirme başarısız (${response.status}): ${asset.downloadUrl}")
            }

            val totalBytes = response.contentLength() ?: asset.sizeBytes
            val channel = response.bodyAsChannel()
            val buffer = ByteArray(64 * 1024)
            var downloaded = 0L

            SystemFileSystem.sink(dest).buffered().use { sink ->
                while (!channel.isClosedForRead) {
                    val bytesRead = channel.readAvailable(buffer, 0, buffer.size)
                    if (bytesRead < 0) break
                    if (bytesRead == 0) continue
                    sink.write(buffer, 0, bytesRead)
                    downloaded += bytesRead
                    onProgress(downloaded, totalBytes)
                }
            }
        }

        destinationPath
    }

    override fun close() {
        httpClient.close()
    }

    companion object {
        const val USER_AGENT = "release-installer-kmp/1.0"

        fun defaultHttpClient(): HttpClient = createPlatformHttpClient {
            followRedirects = true
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        isLenient = true
                    },
                )
            }
        }
    }
}
