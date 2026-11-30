package com.thatboringcoder.twosync.sync

import com.thatboringcoder.twosync.data.FolderConfig
import com.thatboringcoder.twosync.data.LocalNode
import com.thatboringcoder.twosync.data.RemoteFile
import com.thatboringcoder.twosync.data.StateStore
import com.thatboringcoder.twosync.data.SyncEntry
import com.thatboringcoder.twosync.data.SyncResult
import com.thatboringcoder.twosync.drive.DriveClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Three-way sync engine matching docs/protocol.md and the Linux Go implementation.
 * Syncs folders directly in-place with zero duplicate local copies.
 */
class SyncEngine(
    private val drive: DriveClient,
    private val store: StateStore,
    private val deviceName: String = "android",
    private val driveRootName: String = "2sync"
) {

    fun syncFolder(
        folder: FolderConfig,
        fs: LocalFileSystem,
        onDriveFolderIdResolved: (String) -> Unit = {}
    ): SyncResult {
        val startMs = System.currentTimeMillis()
        val res = SyncResult(folderId = folder.id)

        val driveFolderId = folder.driveFolderId.ifBlank {
            val resolved = drive.ensureFolderPath(listOf(driveRootName, folder.driveFolderName))
            onDriveFolderIdResolved(resolved)
            resolved
        }

        val ignoreMatcher = IgnoreMatcher()

        // 1. Base snapshot from SQLite
        val baseMap = store.getEntries(folder.id)

        // 2. Local scan in-place (reusing cached MD5 when size + mtime match)
        val localMap = fs.scan(baseMap, ignoreMatcher)

        // 3. Remote Google Drive tree
        val remoteMap = drive.listTree(driveFolderId)
            .filterKeys { !ignoreMatcher.shouldIgnore(it) }

        val dirIds = mutableMapOf("" to driveFolderId)
        for ((rel, rf) in remoteMap) {
            if (rf.isDir) {
                dirIds[rel] = rf.id
            }
        }

        val allPaths = (baseMap.keys + localMap.keys + remoteMap.keys)
            .sortedWith(compareBy<String> { it.count { ch -> ch == '/' } }.thenBy { it })

        val localDirsToDelete = mutableListOf<String>()
        val remoteDirsToTrash = mutableListOf<Pair<String, String>>()

        for (rel in allPaths) {
            val base = baseMap[rel]
            val loc = localMap[rel]
            val rem = remoteMap[rel]

            val inBase = base != null
            val inLocal = loc != null
            val inRemote = rem != null

            val isDir = (loc?.isDir == true) || (rem?.isDir == true) || (base?.isDir == true)
            if (isDir) {
                when {
                    inLocal && !inRemote -> {
                        if (inBase) {
                            localDirsToDelete.add(rel)
                        } else {
                            try {
                                val id = ensureRemoteDir(rel, dirIds)
                                store.upsertEntry(
                                    SyncEntry(folderId = folder.id, relPath = rel, driveId = id, isDir = true)
                                )
                            } catch (e: Exception) {
                                res.errors.add("mkdir remote $rel: ${e.message}")
                            }
                        }
                    }
                    !inLocal && inRemote -> {
                        if (inBase) {
                            remoteDirsToTrash.add(rel to rem!!.id)
                        } else {
                            try {
                                fs.ensureDir(rel)
                                store.upsertEntry(
                                    SyncEntry(folderId = folder.id, relPath = rel, driveId = rem!!.id, isDir = true)
                                )
                            } catch (e: Exception) {
                                res.errors.add("mkdir local $rel: ${e.message}")
                            }
                        }
                    }
                    inLocal && inRemote -> {
                        dirIds[rel] = rem!!.id
                        if (!inBase || base!!.driveId != rem.id) {
                            store.upsertEntry(
                                SyncEntry(folderId = folder.id, relPath = rel, driveId = rem.id, isDir = true)
                            )
                        }
                    }
                    else -> store.deleteEntry(folder.id, rel)
                }
                continue
            }

            // Regular file 3-way diff
            try {
                when {
                    !inBase && inLocal && !inRemote -> {
                        uploadFile(folder, fs, rel, loc!!, "", dirIds)
                        res.uploaded++
                        store.addEvent(folder.id, rel, "upload", "Uploaded new file")
                    }

                    !inBase && !inLocal && inRemote -> {
                        downloadFile(folder, fs, rel, rem!!)
                        res.downloaded++
                        store.addEvent(folder.id, rel, "download", "Downloaded new file")
                    }

                    !inBase && inLocal && inRemote -> {
                        if (loc!!.md5 == rem!!.md5) {
                            store.upsertEntry(
                                SyncEntry(
                                    folderId = folder.id,
                                    relPath = rel,
                                    driveId = rem.id,
                                    isDir = false,
                                    localMd5 = loc.md5,
                                    localMtime = loc.modTime,
                                    localSize = loc.size,
                                    remoteMd5 = rem.md5,
                                    remoteMtime = rem.modTime
                                )
                            )
                        } else {
                            resolveConflict(folder, fs, rel, rem, dirIds)
                            res.conflicts++
                            res.downloaded++
                            res.uploaded++
                        }
                    }

                    inBase && inLocal && inRemote -> {
                        val localChanged = loc!!.md5 != base!!.localMd5
                        val remoteChanged = rem!!.md5 != base.remoteMd5

                        when {
                            !localChanged && !remoteChanged -> Unit
                            localChanged && !remoteChanged -> {
                                uploadFile(folder, fs, rel, loc, rem.id, dirIds)
                                res.uploaded++
                                store.addEvent(folder.id, rel, "upload", "Uploaded updated file")
                            }
                            !localChanged && remoteChanged -> {
                                downloadFile(folder, fs, rel, rem)
                                res.downloaded++
                                store.addEvent(folder.id, rel, "download", "Downloaded updated file")
                            }
                            else -> {
                                if (loc.md5 == rem.md5) {
                                    store.upsertEntry(
                                        SyncEntry(
                                            folderId = folder.id,
                                            relPath = rel,
                                            driveId = rem.id,
                                            isDir = false,
                                            localMd5 = loc.md5,
                                            localMtime = loc.modTime,
                                            localSize = loc.size,
                                            remoteMd5 = rem.md5,
                                            remoteMtime = rem.modTime
                                        )
                                    )
                                } else {
                                    resolveConflict(folder, fs, rel, rem, dirIds)
                                    res.conflicts++
                                    res.downloaded++
                                    res.uploaded++
                                }
                            }
                        }
                    }

                    inBase && !inLocal && inRemote -> {
                        val remoteChanged = rem!!.md5 != base!!.remoteMd5
                        if (remoteChanged) {
                            downloadFile(folder, fs, rel, rem)
                            res.downloaded++
                            store.addEvent(folder.id, rel, "download", "Restored remotely edited file")
                        } else {
                            drive.trashFile(rem.id)
                            store.deleteEntry(folder.id, rel)
                            res.trashedRemote++
                            store.addEvent(folder.id, rel, "trash_remote", "Moved to Google Drive Trash")
                        }
                    }

                    inBase && inLocal && !inRemote -> {
                        val localChanged = loc!!.md5 != base!!.localMd5
                        if (localChanged) {
                            uploadFile(folder, fs, rel, loc, "", dirIds)
                            res.uploaded++
                            store.addEvent(folder.id, rel, "upload", "Re-uploaded locally edited file")
                        } else {
                            fs.delete(rel)
                            store.deleteEntry(folder.id, rel)
                            res.deletedLocal++
                            store.addEvent(folder.id, rel, "delete_local", "Deleted locally (removed on Drive)")
                        }
                    }

                    else -> store.deleteEntry(folder.id, rel)
                }
            } catch (e: Exception) {
                res.errors.add("$rel: ${e.message}")
            }
        }

        // Clean up deleted directories deepest-first
        for (rel in localDirsToDelete.sortedByDescending { it.count { ch -> ch == '/' } }) {
            try {
                fs.delete(rel)
                store.deleteEntry(folder.id, rel)
            } catch (_: Exception) {
            }
        }

        for ((rel, id) in remoteDirsToTrash.sortedByDescending { it.first.count { ch -> ch == '/' } }) {
            try {
                drive.trashFile(id)
                store.deleteEntry(folder.id, rel)
            } catch (_: Exception) {
            }
        }

        res.durationMs = System.currentTimeMillis() - startMs
        return res
    }

    private fun ensureRemoteDir(relDir: String, dirIds: MutableMap<String, String>): String {
        if (relDir.isEmpty() || relDir == ".") return dirIds[""]!!
        dirIds[relDir]?.let { return it }

        val slash = relDir.lastIndexOf('/')
        val parentRel = if (slash == -1) "" else relDir.substring(0, slash)
        val name = if (slash == -1) relDir else relDir.substring(slash + 1)

        val parentId = ensureRemoteDir(parentRel, dirIds)
        val created = drive.createFolder(parentId, name)
        dirIds[relDir] = created.id
        return created.id
    }

    private fun uploadFile(
        folder: FolderConfig,
        fs: LocalFileSystem,
        rel: String,
        loc: LocalNode,
        existingId: String,
        dirIds: MutableMap<String, String>
    ) {
        val slash = rel.lastIndexOf('/')
        val parentRel = if (slash == -1) "" else rel.substring(0, slash)
        val name = if (slash == -1) rel else rel.substring(slash + 1)
        val parentId = ensureRemoteDir(parentRel, dirIds)

        val rf = fs.openInput(rel).use { input ->
            drive.uploadFile(parentId, name, existingId, input, loc.modTime)
        }

        store.upsertEntry(
            SyncEntry(
                folderId = folder.id,
                relPath = rel,
                driveId = rf.id,
                isDir = false,
                localMd5 = loc.md5,
                localMtime = loc.modTime,
                localSize = loc.size,
                remoteMd5 = rf.md5.ifEmpty { loc.md5 },
                remoteMtime = rf.modTime
            )
        )
    }

    private fun downloadFile(
        folder: FolderConfig,
        fs: LocalFileSystem,
        rel: String,
        rem: RemoteFile
    ) {
        val written = fs.writeAtomic(rel, rem.modTime) { out ->
            drive.downloadFile(rem.id, out)
        }

        store.upsertEntry(
            SyncEntry(
                folderId = folder.id,
                relPath = rel,
                driveId = rem.id,
                isDir = false,
                localMd5 = written.md5,
                localMtime = written.modTime,
                localSize = written.size,
                remoteMd5 = rem.md5.ifEmpty { written.md5 },
                remoteMtime = rem.modTime
            )
        )
    }

    private fun resolveConflict(
        folder: FolderConfig,
        fs: LocalFileSystem,
        rel: String,
        rem: RemoteFile,
        dirIds: MutableMap<String, String>
    ) {
        val dot = rel.lastIndexOf('.')
        val slash = rel.lastIndexOf('/')
        val hasExt = dot > slash
        val stem = if (hasExt) rel.substring(0, dot) else rel
        val ext = if (hasExt) rel.substring(dot) else ""

        val fmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val stamp = fmt.format(Date())
        val conflictRel = "$stem.conflict-$deviceName-$stamp$ext"

        // 1. Rename local conflicting copy
        val conflictNode = fs.rename(rel, conflictRel)

        // 2. Download remote version to original path
        downloadFile(folder, fs, rel, rem)

        // 3. Upload conflict copy to Drive so both devices have both versions
        uploadFile(folder, fs, conflictRel, conflictNode, "", dirIds)

        store.addEvent(folder.id, rel, "conflict", "Saved local copy as $conflictRel")
    }
}
