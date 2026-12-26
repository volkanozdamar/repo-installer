package com.installer.storage

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString

object FileOps {

    fun joinPath(base: String, vararg parts: String): String {
        val separator = if (base.contains('\\') && !base.contains('/')) '\\' else '/'
        var current = base.trimEnd('/', '\\')
        for (part in parts) {
            val cleaned = part.trim('/', '\\')
            if (cleaned.isNotEmpty()) {
                current = if (current.isEmpty()) cleaned else "$current$separator$cleaned"
            }
        }
        return current
    }

    fun exists(path: String): Boolean = SystemFileSystem.exists(Path(path))

    fun isDirectory(path: String): Boolean {
        val p = Path(path)
        return SystemFileSystem.exists(p) && (SystemFileSystem.metadataOrNull(p)?.isDirectory == true)
    }

    fun createDirectories(path: String) {
        if (path.isBlank()) return
        SystemFileSystem.createDirectories(Path(path), mustCreate = false)
    }

    fun readText(path: String): String {
        val source = SystemFileSystem.source(Path(path)).buffered()
        return source.use { it.readString() }
    }

    fun writeText(path: String, content: String) {
        val target = Path(path)
        target.parent?.let { SystemFileSystem.createDirectories(it, mustCreate = false) }
        val sink = SystemFileSystem.sink(target).buffered()
        sink.use { it.writeString(content) }
    }

    fun listEntries(dirPath: String): List<Path> {
        val dir = Path(dirPath)
        if (!SystemFileSystem.exists(dir)) return emptyList()
        return SystemFileSystem.list(dir).toList()
    }

    fun copyFile(sourcePath: String, destPath: String) {
        val dest = Path(destPath)
        dest.parent?.let { SystemFileSystem.createDirectories(it, mustCreate = false) }
        val buffer = ByteArray(64 * 1024)
        SystemFileSystem.source(Path(sourcePath)).buffered().use { input ->
            SystemFileSystem.sink(dest).buffered().use { output ->
                while (true) {
                    val read = input.readAtMostTo(buffer, 0, buffer.size)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
    }

    fun deleteRecursively(path: String): Boolean {
        val target = Path(path)
        if (!SystemFileSystem.exists(target)) return true
        val meta = SystemFileSystem.metadataOrNull(target)
        if (meta?.isDirectory == true) {
            val children = runCatching { SystemFileSystem.list(target) }.getOrElse { emptyList() }
            for (child in children) {
                deleteRecursively(child.toString())
            }
        }
        return runCatching {
            SystemFileSystem.delete(target, mustExist = false)
            true
        }.getOrElse { false }
    }
}
