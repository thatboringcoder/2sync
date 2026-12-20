package com.thatboringcoder.twosync.sync

import com.thatboringcoder.twosync.data.FolderConfig
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class LocalMatch(val folder: FolderConfig, val item: BrowsedItem)
data class SearchResults(
    val matches: List<LocalMatch> = emptyList(),
    val incomplete: Boolean = false,
    val limited: Boolean = false
)

// Traverse metadata only. Document providers may expose the same directory more than once.
suspend fun searchLocal(
    folders: List<FolderConfig>,
    query: String,
    children: (FolderConfig, BrowsedItem?) -> List<BrowsedItem>
): SearchResults {
    val term = query.trim()
    if (term.isEmpty()) return SearchResults()
    val matches = mutableListOf<LocalMatch>()
    var incomplete = false
    for (folder in folders) {
        val pending = ArrayDeque<BrowsedItem?>()
        pending.add(null)
        val seen = mutableSetOf<String>()
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val dir = pending.removeFirst()
            val items = try {
                children(folder, dir)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                incomplete = true
                continue
            }
            for (item in items) {
                currentCoroutineContext().ensureActive()
                if (!seen.add(item.uriString)) continue
                if (item.isDir) pending.add(item)
                if (item.name.contains(term, ignoreCase = true)) {
                    if (matches.size == 100) return SearchResults(matches, incomplete, limited = true)
                    matches.add(LocalMatch(folder, item))
                }
            }
        }
    }
    return SearchResults(matches, incomplete)
}
