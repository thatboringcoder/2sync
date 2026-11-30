package com.thatboringcoder.twosync.sync

class IgnoreMatcher(customPatterns: List<String> = emptyList()) {
    private val defaultNames = setOf(
        ".git",
        ".2sync",
        ".DS_Store",
        "Thumbs.db",
        "desktop.ini"
    )

    private val defaultPrefixes = listOf(
        ".~lock.",
        ".2sync.tmp."
    )

    private val defaultSuffixes = listOf(
        ".tmp",
        ".part",
        ".swp",
        ".swo",
        "~"
    )

    private val customRegexes: List<Regex> = customPatterns
        .map { it.trim().removePrefix("/").removeSuffix("/") }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { globToRegex(it) }

    fun shouldIgnore(relPath: String): Boolean {
        if (relPath.isEmpty() || relPath == ".") return false
        val segments = relPath.split("/")
        for (seg in segments) {
            if (seg in defaultNames) return true
            if (defaultPrefixes.any { seg.startsWith(it) }) return true
            if (defaultSuffixes.any { seg.endsWith(it) }) return true
        }
        val base = segments.last()
        for (rx in customRegexes) {
            if (rx.matches(relPath) || rx.matches(base) || segments.any { rx.matches(it) }) {
                return true
            }
        }
        return false
    }

    private fun globToRegex(glob: String): Regex {
        val sb = StringBuilder("^")
        for (ch in glob) {
            when (ch) {
                '*' -> sb.append(".*")
                '?' -> sb.append(".")
                '.', '(', ')', '+', '|', '^', '$', '@', '%', '[', ']', '{', '}', '\\' -> {
                    sb.append('\\').append(ch)
                }
                else -> sb.append(ch)
            }
        }
        sb.append("$")
        return Regex(sb.toString())
    }
}
