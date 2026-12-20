package com.thatboringcoder.twosync.sync

import com.thatboringcoder.twosync.data.FolderConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class LocalSearchTest {
    private val local = FolderConfig("a", "Notes", "local", "", enabled = false)
    private val paused = FolderConfig("b", "Other", "other", "backup", enabled = false)

    private fun item(path: String, directory: Boolean = false) =
        BrowsedItem(path.substringAfterLast('/'), path, path, "", directory, 0, 0, false)

    @Test fun searchesNestedFilesAcrossPausedAndLocalFolders() = runTest {
        val dir = item("Trip", true)
        val results = searchLocal(listOf(local, paused), "  trIP ") { _, parent ->
            when (parent) {
                null -> listOf(dir)
                else -> listOf(dir, item("Trip/Trip.md"), item("Trip/Other.md"))
            }
        }
        assertEquals(listOf("Trip", "Trip/Trip.md", "Trip", "Trip/Trip.md"),
            results.matches.map { it.item.relPath })
        assertTrue(results.matches.first().folder.localOnly)
        assertFalse(results.matches.last().folder.localOnly)
        assertFalse(results.incomplete)
    }

    @Test fun unreadableFolderDoesNotHideOtherMatches() = runTest {
        val results = searchLocal(listOf(local, paused), "txt") { folder, _ ->
            if (folder == local) throw SecurityException()
            listOf(item("notes.txt"))
        }
        assertTrue(results.incomplete)
        assertEquals(paused, results.matches.single().folder)
    }

    @Test fun skipsBlankQueriesAndBoundsResults() = runTest {
        assertTrue(searchLocal(listOf(local), " ") { _, _ -> error("Unexpected scan") }.matches.isEmpty())
        val results = searchLocal(listOf(local), "txt") { _, _ -> List(101) { item("$it.txt") } }
        assertEquals(100, results.matches.size)
        assertTrue(results.limited)
    }
}
