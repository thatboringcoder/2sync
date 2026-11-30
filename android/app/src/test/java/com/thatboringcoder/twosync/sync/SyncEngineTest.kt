package com.thatboringcoder.twosync.sync

import com.thatboringcoder.twosync.data.FolderConfig
import com.thatboringcoder.twosync.data.InMemoryStateStore
import com.thatboringcoder.twosync.data.RemoteFile
import com.thatboringcoder.twosync.drive.DriveClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files

class MockDriveClient : DriveClient {
    private data class Node(
        val id: String,
        val name: String,
        val parentId: String,
        val isDir: Boolean,
        var data: ByteArray = ByteArray(0),
        var md5: String = "",
        var modTime: Long = 0L,
        var trashed: Boolean = false
    )

    private var nextId = 1
    private val nodes = mutableMapOf(
        "root" to Node(id = "root", name = "root", parentId = "", isDir = true)
    )

    private fun allocId(): String = "mock-${nextId++}"

    override fun ensureFolderPath(parts: List<String>): String {
        var parentId = "root"
        for (name in parts) {
            if (name.isBlank()) continue
            val existing = nodes.values.firstOrNull {
                !it.trashed && it.isDir && it.parentId == parentId && it.name == name
            }
            parentId = existing?.id ?: createFolder(parentId, name).id
        }
        return parentId
    }

    override fun listSubfolders(parentId: String): List<RemoteFile> =
        nodes.values.filter { !it.trashed && it.isDir && it.parentId == parentId }.map {
            RemoteFile(id = it.id, name = it.name, parentId = parentId, isDir = true, modTime = it.modTime)
        }

    override fun listTree(rootFolderId: String): Map<String, RemoteFile> {
        val out = mutableMapOf<String, RemoteFile>()
        walk(rootFolderId, "", out)
        return out
    }

    private fun walk(parentId: String, prefix: String, out: MutableMap<String, RemoteFile>) {
        for (n in nodes.values) {
            if (n.trashed || n.parentId != parentId) continue
            val rel = if (prefix.isEmpty()) n.name else "$prefix/${n.name}"
            out[rel] = RemoteFile(
                id = n.id,
                name = n.name,
                relPath = rel,
                parentId = parentId,
                isDir = n.isDir,
                md5 = n.md5,
                size = n.data.size.toLong(),
                modTime = n.modTime
            )
            if (n.isDir) {
                walk(n.id, rel, out)
            }
        }
    }

    override fun createFolder(parentId: String, name: String): RemoteFile {
        val id = allocId()
        val now = System.currentTimeMillis() / 1000L
        nodes[id] = Node(id = id, name = name, parentId = parentId, isDir = true, modTime = now)
        return RemoteFile(id = id, name = name, parentId = parentId, isDir = true, modTime = now)
    }

    override fun uploadFile(
        parentId: String,
        name: String,
        existingId: String,
        input: InputStream,
        modTimeSec: Long
    ): RemoteFile {
        val bytes = input.readBytes()
        val md5 = Md5Util.compute(bytes.inputStream())
        val node = if (existingId.isNotBlank() && nodes.containsKey(existingId)) {
            nodes[existingId]!!.apply {
                data = bytes
                this.md5 = md5
                modTime = modTimeSec
                trashed = false
            }
        } else {
            val id = allocId()
            Node(
                id = id,
                name = name,
                parentId = parentId,
                isDir = false,
                data = bytes,
                md5 = md5,
                modTime = modTimeSec
            ).also { nodes[id] = it }
        }
        return RemoteFile(
            id = node.id,
            name = node.name,
            parentId = node.parentId,
            isDir = false,
            md5 = node.md5,
            size = node.data.size.toLong(),
            modTime = node.modTime
        )
    }

    override fun downloadFile(fileId: String, output: OutputStream) {
        val n = nodes[fileId] ?: error("Missing file $fileId")
        output.write(n.data)
    }

    override fun trashFile(fileId: String) {
        nodes[fileId]?.trashed = true
    }
}

class SyncEngineTest {

    @Test
    fun `two-device sync lifecycle and conflict preservation`() {
        val mockDrive = MockDriveClient()

        val linuxDir = Files.createTempDirectory("2sync-linux-test").toFile()
        val androidDir = Files.createTempDirectory("2sync-android-test").toFile()
        try {
            val linuxFs = JavaFileSystem(linuxDir)
            val androidFs = JavaFileSystem(androidDir)

            val linuxEngine = SyncEngine(mockDrive, InMemoryStateStore(), "linux", "2sync")
            val androidEngine = SyncEngine(mockDrive, InMemoryStateStore(), "android", "2sync")

            val folder = FolderConfig(
                id = "notes",
                name = "Notes",
                localUri = "file://notes",
                driveFolderName = "notes"
            )

            // 1. Linux creates two files + one ignored temp file
            File(linuxDir, "hello.txt").writeText("from linux")
            File(linuxDir, "sub").mkdirs()
            File(linuxDir, "sub/todo.md").writeText("- ship android app")
            File(linuxDir, "skip.tmp").writeText("ignored")

            val r1 = linuxEngine.syncFolder(folder, linuxFs)
            assertEquals(2, r1.uploaded)
            assertTrue(r1.errors.isEmpty())

            // 2. Android pulls both files, ignoring skip.tmp
            val r2 = androidEngine.syncFolder(folder, androidFs)
            assertEquals(2, r2.downloaded)
            assertEquals("from linux", File(androidDir, "hello.txt").readText())
            assertEquals("- ship android app", File(androidDir, "sub/todo.md").readText())
            assertFalse(File(androidDir, "skip.tmp").exists())

            // 3. Both devices edit hello.txt differently -> Conflict preserves both versions!
            File(linuxDir, "hello.txt").writeText("linux edit v2")
            linuxEngine.syncFolder(folder, linuxFs)

            File(androidDir, "hello.txt").writeText("android edit v2")
            val rConflict = androidEngine.syncFolder(folder, androidFs)
            assertEquals(1, rConflict.conflicts)

            assertEquals("linux edit v2", File(androidDir, "hello.txt").readText())
            val conflictCopy = androidDir.listFiles()!!.firstOrNull {
                it.name.startsWith("hello.conflict-android-") && it.name.endsWith(".txt")
            }
            assertTrue("Expected conflict copy on Android", conflictCopy != null)
            assertEquals("android edit v2", conflictCopy!!.readText())
        } finally {
            linuxDir.deleteRecursively()
            androidDir.deleteRecursively()
        }
    }
}
