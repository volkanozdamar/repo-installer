package com.installer.storage

import com.installer.model.InstallStateStore
import com.installer.model.InstalledApp
import com.installer.model.RepoEntry
import com.installer.model.RepoListStore
import com.installer.parser.RepoParser
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

sealed interface AddRepoResult {
    data class Added(val entry: RepoEntry) : AddRepoResult
    data class AlreadyExists(val existing: RepoEntry) : AddRepoResult
    data class Updated(val entry: RepoEntry) : AddRepoResult
}

sealed interface RemoveRepoResult {
    data class Removed(val entry: RepoEntry) : RemoveRepoResult
    data class NotFound(val query: String) : RemoveRepoResult
}

class StorageRepository(
    val configDir: String,
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val reposFilePath: String = FileOps.joinPath(configDir, "repos.json")
    val stateFilePath: String = FileOps.joinPath(configDir, "state.json")

    fun loadRepos(): List<RepoEntry> {
        if (!FileOps.exists(reposFilePath)) return emptyList()
        return runCatching {
            val raw = FileOps.readText(reposFilePath)
            json.decodeFromString<RepoListStore>(raw).repos
        }.getOrElse { emptyList() }
    }

    fun saveRepos(repos: List<RepoEntry>) {
        FileOps.createDirectories(configDir)
        val encoded = json.encodeToString(RepoListStore(repos))
        FileOps.writeText(reposFilePath, encoded)
    }

    fun addRepo(entry: RepoEntry, updateIfExists: Boolean = false): AddRepoResult {
        val current = loadRepos().toMutableList()
        val existingIdx = current.indexOfFirst { it.id.equals(entry.id, ignoreCase = true) }
        if (existingIdx >= 0) {
            return if (updateIfExists) {
                current[existingIdx] = entry
                saveRepos(current)
                AddRepoResult.Updated(entry)
            } else {
                AddRepoResult.AlreadyExists(current[existingIdx])
            }
        }
        current.add(entry)
        saveRepos(current)
        return AddRepoResult.Added(entry)
    }

    /**
     * Removes a repo by:
     * - 1-based index (e.g. "1")
     * - exact repo id (e.g. "github:owner/repo")
     * - parsed URL / shorthand
     * - ownerPath or displayName (case-insensitive)
     */
    fun removeRepo(query: String): RemoveRepoResult {
        val trimmed = query.trim()
        val current = loadRepos().toMutableList()
        if (current.isEmpty()) return RemoveRepoResult.NotFound(query)

        val numericIndex = trimmed.toIntOrNull()
        if (numericIndex != null && numericIndex in 1..current.size) {
            val removed = current.removeAt(numericIndex - 1)
            saveRepos(current)
            return RemoveRepoResult.Removed(removed)
        }

        val parsedId = RepoParser.parse(trimmed).getOrNull()?.id

        val matchIdx = current.indexOfFirst { repo ->
            repo.id.equals(trimmed, ignoreCase = true) ||
                (parsedId != null && repo.id.equals(parsedId, ignoreCase = true)) ||
                repo.ownerPath.equals(trimmed, ignoreCase = true) ||
                repo.displayName.equals(trimmed, ignoreCase = true) ||
                repo.webUrl.equals(trimmed.trimEnd('/'), ignoreCase = true)
        }

        if (matchIdx < 0) {
            return RemoveRepoResult.NotFound(query)
        }

        val removed = current.removeAt(matchIdx)
        saveRepos(current)
        return RemoveRepoResult.Removed(removed)
    }

    fun clearRepos(): Int {
        val count = loadRepos().size
        saveRepos(emptyList())
        return count
    }

    fun loadState(): InstallStateStore {
        if (!FileOps.exists(stateFilePath)) return InstallStateStore()
        return runCatching {
            val raw = FileOps.readText(stateFilePath)
            json.decodeFromString<InstallStateStore>(raw)
        }.getOrElse { InstallStateStore() }
    }

    fun saveState(state: InstallStateStore) {
        FileOps.createDirectories(configDir)
        val encoded = json.encodeToString(state)
        FileOps.writeText(stateFilePath, encoded)
    }

    fun getInstalledApp(repoId: String): InstalledApp? {
        val state = loadState()
        val app = state.installed[repoId] ?: return null
        // Verify on-disk presence for non-virtual paths
        if (!app.isVirtualPath && !FileOps.exists(app.installPath)) {
            return null
        }
        return app
    }

    fun recordInstalledApp(app: InstalledApp) {
        val state = loadState()
        val updated = state.installed.toMutableMap()
        updated[app.repoId] = app
        saveState(InstallStateStore(updated))
    }

    fun removeInstalledApp(repoId: String) {
        val state = loadState()
        if (repoId in state.installed) {
            val updated = state.installed.toMutableMap()
            updated.remove(repoId)
            saveState(InstallStateStore(updated))
        }
    }
}
