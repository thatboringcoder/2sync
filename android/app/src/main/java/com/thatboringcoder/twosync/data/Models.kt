package com.thatboringcoder.twosync.data

data class FolderConfig(
    val id: String,
    val name: String,
    val localUri: String,
    val driveFolderName: String,
    val driveFolderId: String = "",
    val enabled: Boolean = true
) {
    val localOnly get() = driveFolderName.isEmpty() && !enabled
}

data class SyncEntry(
    val folderId: String,
    val relPath: String,
    val driveId: String,
    val isDir: Boolean,
    val localMd5: String = "",
    val localMtime: Long = 0L,
    val localSize: Long = 0L,
    val remoteMd5: String = "",
    val remoteMtime: Long = 0L,
    val syncedAt: Long = System.currentTimeMillis() / 1000L
)

data class SyncEvent(
    val id: Long = 0L,
    val folderId: String,
    val relPath: String,
    val action: String,
    val detail: String,
    val createdAt: Long = System.currentTimeMillis() / 1000L
)

data class RemoteFile(
    val id: String,
    val name: String,
    val relPath: String = "",
    val parentId: String = "",
    val isDir: Boolean = false,
    val md5: String = "",
    val size: Long = 0L,
    val modTime: Long = 0L
)

data class LocalNode(
    val relPath: String,
    val isDir: Boolean,
    val size: Long = 0L,
    val modTime: Long = 0L,
    val md5: String = ""
)

data class SyncResult(
    val folderId: String,
    var uploaded: Int = 0,
    var downloaded: Int = 0,
    var deletedLocal: Int = 0,
    var trashedRemote: Int = 0,
    var conflicts: Int = 0,
    val errors: MutableList<String> = mutableListOf(),
    var durationMs: Long = 0L
)
