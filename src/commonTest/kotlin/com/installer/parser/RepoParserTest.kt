package com.installer.parser

import com.installer.model.GitHost
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RepoParserTest {

    @Test
    fun parsesGitHubUrlsAndShorthand() {
        val fromUrl = RepoParser.parse("https://github.com/obsidianmd/obsidian-releases/releases/latest").getOrThrow()
        assertEquals(GitHost.GITHUB, fromUrl.host)
        assertEquals("github:obsidianmd/obsidian-releases", fromUrl.id)
        assertEquals("obsidianmd/obsidian-releases", fromUrl.ownerPath)
        assertEquals("obsidian-releases", fromUrl.displayName)
        assertEquals("https://github.com/obsidianmd/obsidian-releases", fromUrl.webUrl)

        val fromShorthand = RepoParser.parse("gh:owner/MyApp.git").getOrThrow()
        assertEquals("github:owner/myapp", fromShorthand.id)
        assertEquals("owner/MyApp", fromShorthand.ownerPath)

        val bare = RepoParser.parse("foo/bar", customName = "BarApp", assetPattern = "arm64").getOrThrow()
        assertEquals(GitHost.GITHUB, bare.host)
        assertEquals("BarApp", bare.displayName)
        assertEquals("arm64", bare.assetPattern)
    }

    @Test
    fun parsesGitLabNestedAndSelfHostedUrls() {
        val nested = RepoParser.parse("https://gitlab.com/my-org/sub-team/desktop-app/-/releases").getOrThrow()
        assertEquals(GitHost.GITLAB, nested.host)
        assertEquals("gitlab:my-org/sub-team/desktop-app", nested.id)
        assertEquals("my-org/sub-team/desktop-app", nested.ownerPath)
        assertEquals("desktop-app", nested.displayName)
        assertEquals("https://gitlab.com", nested.baseUrl)

        val selfHosted = RepoParser.parse("https://gitlab.company.internal/tools/client.git").getOrThrow()
        assertEquals(GitHost.GITLAB, selfHosted.host)
        assertEquals("gitlab:gitlab.company.internal/tools/client", selfHosted.id)
        assertEquals("https://gitlab.company.internal", selfHosted.baseUrl)
        assertEquals("tools/client", selfHosted.ownerPath)

        val glShort = RepoParser.parse("gitlab:group/app").getOrThrow()
        assertEquals(GitHost.GITLAB, glShort.host)
        assertEquals("gitlab:group/app", glShort.id)
    }

    @Test
    fun parsesPlainTextAndJsonLists() {
        val txt = """
            # Yorum satırı
            https://github.com/owner/app1
            gitlab:team/app2 | universal
            
            bad-single-segment
        """.trimIndent()

        val (repos, errors) = RepoParser.parseListContent(txt)
        assertEquals(2, repos.size)
        assertEquals("github:owner/app1", repos[0].id)
        assertEquals("gitlab:team/app2", repos[1].id)
        assertEquals("universal", repos[1].assetPattern)
        assertEquals(1, errors.size)

        val jsonArray = """["https://github.com/a/b", "https://gitlab.com/c/d"]"""
        val (jsonRepos, jsonErrors) = RepoParser.parseListContent(jsonArray)
        assertEquals(2, jsonRepos.size)
        assertTrue(jsonErrors.isEmpty())
    }

    @Test
    fun formatsAndRoundTripsJsonAndTxtLists() {
        val original = listOf(
            RepoParser.parse("https://github.com/obsidianmd/obsidian-releases").getOrThrow(),
            RepoParser.parse("https://github.com/keepassxreboot/keepassxc", assetPattern = "arm64").getOrThrow(),
            RepoParser.parse(
                "https://gitlab.company.internal/team/sub/client",
                customName = "Company Client",
                assetPattern = "universal",
            ).getOrThrow(),
            RepoParser.parse("https://gitlab.com/group/tool", customName = "My Tool").getOrThrow(),
        )

        // JSON round-trip
        val jsonText = RepoParser.formatListContent(original, RepoListFormat.JSON)
        val (fromJson, jsonErrors) = RepoParser.parseListContent(jsonText)
        assertTrue(jsonErrors.isEmpty())
        assertEquals(original, fromJson)

        // TXT round-trip (preserves URL, assetPattern, and custom displayName)
        val txtText = RepoParser.formatListContent(original, RepoListFormat.TXT)
        val (fromTxt, txtErrors) = RepoParser.parseListContent(txtText)
        assertTrue(txtErrors.isEmpty())
        assertEquals(original, fromTxt)

        // Invalid JSON reports a clean error instead of per-line garbage
        val (badRepos, badErrors) = RepoParser.parseListContent("{ invalid json }")
        assertTrue(badRepos.isEmpty())
        assertEquals(1, badErrors.size)
    }

    @Test
    fun infersAndParsesListFormats() {
        assertEquals(RepoListFormat.JSON, RepoListFormat.inferFromPath("backup.json"))
        assertEquals(RepoListFormat.TXT, RepoListFormat.inferFromPath("repos.TXT"))
        assertEquals(RepoListFormat.JSON, RepoListFormat.inferFromPath("-"))
        assertEquals(RepoListFormat.JSON, RepoListFormat.parseOrNull("JSON"))
        assertEquals(RepoListFormat.TXT, RepoListFormat.parseOrNull("txt"))
        assertEquals(null, RepoListFormat.parseOrNull("yaml"))
    }
}
