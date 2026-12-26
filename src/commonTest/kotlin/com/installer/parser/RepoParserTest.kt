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
}
