package com.installer.version

object VersionComparator {

    private data class ParsedVersion(
        val numbers: List<Long>,
        val prerelease: List<String>,
    ) : Comparable<ParsedVersion> {
        override fun compareTo(other: ParsedVersion): Int {
            val maxLen = maxOf(numbers.size, other.numbers.size)
            for (i in 0 until maxLen) {
                val a = numbers.getOrElse(i) { 0L }
                val b = other.numbers.getOrElse(i) { 0L }
                if (a != b) return a.compareTo(b)
            }

            // Stable release (empty prerelease) is newer than any prerelease
            if (prerelease.isEmpty() && other.prerelease.isEmpty()) return 0
            if (prerelease.isEmpty()) return 1
            if (other.prerelease.isEmpty()) return -1

            val preMax = maxOf(prerelease.size, other.prerelease.size)
            for (i in 0 until preMax) {
                if (i >= prerelease.size) return -1
                if (i >= other.prerelease.size) return 1
                val a = prerelease[i]
                val b = other.prerelease[i]
                val aNum = a.toLongOrNull()
                val bNum = b.toLongOrNull()
                val cmp = when {
                    aNum != null && bNum != null -> aNum.compareTo(bNum)
                    aNum != null -> -1
                    bNum != null -> 1
                    else -> a.compareTo(b, ignoreCase = true)
                }
                if (cmp != 0) return cmp
            }
            return 0
        }
    }

    private val versionRegex = Regex("""(\d+(?:\.\d+)*)(?:-([0-9A-Za-z.\-]+))?""")

    private fun parse(tag: String): ParsedVersion? {
        val cleaned = tag.trim()
            .substringBefore('+') // ignore build metadata per SemVer
        val match = versionRegex.find(cleaned) ?: return null
        val nums = match.groupValues[1]
            .split('.')
            .mapNotNull { it.toLongOrNull() }
        if (nums.isEmpty()) return null

        val pre = match.groupValues[2]
            .takeIf { it.isNotBlank() }
            ?.split('.', '-')
            ?.filter { it.isNotBlank() }
            ?: emptyList()

        return ParsedVersion(nums, pre)
    }

    /**
     * Compares two release tags.
     * Returns > 0 if [latest] is newer than [installed], 0 if equal, < 0 if older.
     * Falls back to exact inequality check when tags cannot be parsed as numeric versions.
     */
    fun compare(latest: String, installed: String): Int {
        val normLatest = latest.trim()
        val normInstalled = installed.trim()
        if (normLatest.equals(normInstalled, ignoreCase = true)) return 0

        val parsedLatest = parse(normLatest)
        val parsedInstalled = parse(normInstalled)

        return if (parsedLatest != null && parsedInstalled != null) {
            parsedLatest.compareTo(parsedInstalled)
        } else {
            // Non-numeric tag changed (e.g. nightly / date hash) -> treat latest as newer
            1
        }
    }

    fun isNewer(latest: String, installed: String): Boolean = compare(latest, installed) > 0
}
