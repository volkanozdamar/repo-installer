package com.installer.network

import com.installer.parser.RepoParser
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReleaseClientTest {

    private fun mockClient(engine: MockEngine): KtorReleaseClient {
        val http = HttpClient(engine) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; isLenient = true })
            }
        }
        return KtorReleaseClient(httpClient = http, envProvider = { null })
    }

    @Test
    fun fetchesGitHubLatestRelease() = runTest {
        val engine = MockEngine { request ->
            assertEquals("https://api.github.com/repos/demo/app/releases/latest", request.url.toString())
            respond(
                content = """
                    {
                      "tag_name": "v2.3.1",
                      "name": "Release 2.3.1",
                      "html_url": "https://github.com/demo/app/releases/tag/v2.3.1",
                      "assets": [
                        {
                          "name": "Demo-2.3.1-arm64.dmg",
                          "browser_download_url": "https://github.com/demo/app/releases/download/v2.3.1/Demo-2.3.1-arm64.dmg",
                          "size": 1048576
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val client = mockClient(engine)
        val repo = RepoParser.parse("https://github.com/demo/app").getOrThrow()
        val release = client.fetchLatestRelease(repo).getOrThrow()

        assertEquals("v2.3.1", release.tagName)
        assertEquals(1, release.assets.size)
        assertEquals("Demo-2.3.1-arm64.dmg", release.assets.first().name)
        client.close()
    }

    @Test
    fun fetchesGitLabReleaseIncludingDescriptionUploadLinks() = runTest {
        val engine = MockEngine { request ->
            assertTrue(request.url.toString().contains("/api/v4/projects/team%2Fdesktop/releases"))
            respond(
                content = """
                    [
                      {
                        "tag_name": "v1.4.0",
                        "name": "v1.4.0",
                        "description": "Linux: [App-1.4.0-x86_64.AppImage](/uploads/abc123/App-1.4.0-x86_64.AppImage)",
                        "assets": {
                          "links": [
                            {
                              "name": "App-1.4.0-arm64.dmg",
                              "url": "https://gitlab.com/team/desktop/-/packages/1/App-1.4.0-arm64.dmg",
                              "direct_asset_url": "https://gitlab.com/team/desktop/releases/v1.4.0/downloads/App-1.4.0-arm64.dmg"
                            }
                          ]
                        }
                      }
                    ]
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val client = mockClient(engine)
        val repo = RepoParser.parse("https://gitlab.com/team/desktop").getOrThrow()
        val release = client.fetchLatestRelease(repo).getOrThrow()

        assertEquals("v1.4.0", release.tagName)
        assertEquals(2, release.assets.size)
        assertEquals("App-1.4.0-arm64.dmg", release.assets[0].name)
        assertEquals("App-1.4.0-x86_64.AppImage", release.assets[1].name)
        assertEquals(
            "https://gitlab.com/team/desktop/uploads/abc123/App-1.4.0-x86_64.AppImage",
            release.assets[1].downloadUrl,
        )
        client.close()
    }
}
