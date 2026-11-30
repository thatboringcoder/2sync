package com.thatboringcoder.twosync.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

interface StateStore {
    fun getEntries(folderId: String): Map<String, SyncEntry>
    fun upsertEntry(entry: SyncEntry)
    fun deleteEntry(folderId: String, relPath: String)
    fun deleteFolder(folderId: String)
    fun countEntries(folderId: String): Int
    fun addEvent(folderId: String, relPath: String, action: String, detail: String)
    fun listEvents(limit: Int = 50): List<SyncEvent>
}

class SqliteSyncStore(context: Context) :
    SQLiteOpenHelper(context, "2sync_state.db", null, 1), StateStore {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_entries (
                folder_id    TEXT NOT NULL,
                rel_path     TEXT NOT NULL,
                drive_id     TEXT NOT NULL,
                is_dir       INTEGER NOT NULL DEFAULT 0,
                local_md5    TEXT NOT NULL DEFAULT '',
                local_mtime  INTEGER NOT NULL DEFAULT 0,
                local_size   INTEGER NOT NULL DEFAULT 0,
                remote_md5   TEXT NOT NULL DEFAULT '',
                remote_mtime INTEGER NOT NULL DEFAULT 0,
                synced_at    INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (folder_id, rel_path)
            );
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_events (
                id         INTEGER PRIMARY KEY AUTOINCREMENT,
                folder_id  TEXT NOT NULL,
                rel_path   TEXT NOT NULL,
                action     TEXT NOT NULL,
                detail     TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            );
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    override fun getEntries(folderId: String): Map<String, SyncEntry> {
        val result = mutableMapOf<String, SyncEntry>()
        readableDatabase.rawQuery(
            """
            SELECT folder_id, rel_path, drive_id, is_dir, local_md5, local_mtime, local_size, remote_md5, remote_mtime, synced_at
            FROM sync_entries WHERE folder_id = ?
            """.trimIndent(),
            arrayOf(folderId)
        ).use { c ->
            while (c.moveToNext()) {
                val entry = SyncEntry(
                    folderId = c.getString(0),
                    relPath = c.getString(1),
                    driveId = c.getString(2),
                    isDir = c.getInt(3) != 0,
                    localMd5 = c.getString(4),
                    localMtime = c.getLong(5),
                    localSize = c.getLong(6),
                    remoteMd5 = c.getString(7),
                    remoteMtime = c.getLong(8),
                    syncedAt = c.getLong(9)
                )
                result[entry.relPath] = entry
            }
        }
        return result
    }

    override fun upsertEntry(entry: SyncEntry) {
        val cv = ContentValues().apply {
            put("folder_id", entry.folderId)
            put("rel_path", entry.relPath)
            put("drive_id", entry.driveId)
            put("is_dir", if (entry.isDir) 1 else 0)
            put("local_md5", entry.localMd5)
            put("local_mtime", entry.localMtime)
            put("local_size", entry.localSize)
            put("remote_md5", entry.remoteMd5)
            put("remote_mtime", entry.remoteMtime)
            put("synced_at", entry.syncedAt)
        }
        writableDatabase.insertWithOnConflict(
            "sync_entries",
            null,
            cv,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    override fun deleteEntry(folderId: String, relPath: String) {
        writableDatabase.delete(
            "sync_entries",
            "folder_id = ? AND rel_path = ?",
            arrayOf(folderId, relPath)
        )
    }

    override fun deleteFolder(folderId: String) {
        writableDatabase.delete("sync_entries", "folder_id = ?", arrayOf(folderId))
    }

    override fun countEntries(folderId: String): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM sync_entries WHERE folder_id = ? AND is_dir = 0",
            arrayOf(folderId)
        ).use { c ->
            if (c.moveToFirst()) return c.getInt(0)
        }
        return 0
    }

    override fun addEvent(folderId: String, relPath: String, action: String, detail: String) {
        val cv = ContentValues().apply {
            put("folder_id", folderId)
            put("rel_path", relPath)
            put("action", action)
            put("detail", detail)
            put("created_at", System.currentTimeMillis() / 1000L)
        }
        writableDatabase.insert("sync_events", null, cv)
        writableDatabase.execSQL(
            "DELETE FROM sync_events WHERE id NOT IN (SELECT id FROM sync_events ORDER BY id DESC LIMIT 400)"
        )
    }

    override fun listEvents(limit: Int): List<SyncEvent> {
        val events = mutableListOf<SyncEvent>()
        readableDatabase.rawQuery(
            "SELECT id, folder_id, rel_path, action, detail, created_at FROM sync_events ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                events.add(
                    SyncEvent(
                        id = c.getLong(0),
                        folderId = c.getString(1),
                        relPath = c.getString(2),
                        action = c.getString(3),
                        detail = c.getString(4),
                        createdAt = c.getLong(5)
                    )
                )
            }
        }
        return events
    }
}

class InMemoryStateStore : StateStore {
    private val entries = mutableMapOf<Pair<String, String>, SyncEntry>()
    private val events = mutableListOf<SyncEvent>()

    override fun getEntries(folderId: String): Map<String, SyncEntry> =
        entries.values.filter { it.folderId == folderId }.associateBy { it.relPath }

    override fun upsertEntry(entry: SyncEntry) {
        entries[entry.folderId to entry.relPath] = entry
    }

    override fun deleteEntry(folderId: String, relPath: String) {
        entries.remove(folderId to relPath)
    }

    override fun deleteFolder(folderId: String) {
        entries.keys.removeIf { it.first == folderId }
    }

    override fun countEntries(folderId: String): Int =
        entries.values.count { it.folderId == folderId && !it.isDir }

    override fun addEvent(folderId: String, relPath: String, action: String, detail: String) {
        events.add(
            0,
            SyncEvent(
                id = (events.size + 1).toLong(),
                folderId = folderId,
                relPath = relPath,
                action = action,
                detail = detail
            )
        )
    }

    override fun listEvents(limit: Int): List<SyncEvent> = events.take(limit)
}
