package com.thatboringcoder.twosync.drive

import com.thatboringcoder.twosync.data.RemoteFile
import java.io.InputStream
import java.io.OutputStream

const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"

interface DriveClient {
    fun ensureFolderPath(parts: List<String>): String
    fun listSubfolders(parentId: String): List<RemoteFile>
    fun listTree(rootFolderId: String): Map<String, RemoteFile>
    fun createFolder(parentId: String, name: String): RemoteFile
    fun uploadFile(
        parentId: String,
        name: String,
        existingId: String,
        input: InputStream,
        modTimeSec: Long
    ): RemoteFile
    fun downloadFile(fileId: String, output: OutputStream)
    fun trashFile(fileId: String)
}
