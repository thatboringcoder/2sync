package com.thatboringcoder.twosync.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.documentfile.provider.DocumentFile
import java.io.IOException

data class BrowsedItem(
    val name: String,
    val relPath: String,
    val uriString: String,
    val mimeType: String,
    val isDir: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val isEditableText: Boolean
)

object FolderBrowser {

    private const val MAX_INLINE_TEXT_BYTES = 1024L * 1024L // 1 MB safety cap for in-app editor

    private val textExtensions = setOf(
        "txt", "md", "markdown", "json", "yaml", "yml", "toml", "ini", "conf", "cfg",
        "env", "csv", "tsv", "log", "xml", "html", "htm", "css", "js", "mjs", "ts",
        "tsx", "jsx", "kt", "kts", "java", "go", "py", "rs", "c", "h", "cpp", "hpp",
        "sh", "bash", "zsh", "fish", "sql", "org", "tex", "rtf", "properties", "gradle"
    )

    fun isTextEditable(name: String, mimeType: String, sizeBytes: Long): Boolean {
        if (sizeBytes > MAX_INLINE_TEXT_BYTES) return false
        if (mimeType.startsWith("text/", ignoreCase = true)) return true
        if (mimeType.equals("application/json", ignoreCase = true) ||
            mimeType.equals("application/xml", ignoreCase = true)
        ) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in textExtensions
    }

    private fun resolveSubDir(context: Context, rootTreeUri: Uri, subRelPath: String): DocumentFile {
        var cur = DocumentFile.fromTreeUri(context, rootTreeUri)
            ?: throw IOException("Cannot access folder")
        if (subRelPath.isBlank()) return cur
        for (seg in subRelPath.split('/').filter { it.isNotBlank() }) {
            cur = cur.findFile(seg)
                ?.takeIf { it.isDirectory }
                ?: throw IOException("Subfolder not found: $subRelPath")
        }
        return cur
    }

    fun listDirectory(
        context: Context,
        rootTreeUri: Uri,
        subRelPath: String = ""
    ): List<BrowsedItem> {
        val dir = resolveSubDir(context, rootTreeUri, subRelPath)
        return listChildren(context, rootTreeUri, dir.uri, subRelPath)
    }

    fun listChildren(context: Context, tree: Uri, parent: Uri?, path: String): List<BrowsedItem> {
        val parentId = if (parent == null) DocumentsContract.getTreeDocumentId(tree)
            else DocumentsContract.getDocumentId(parent)
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        val matcher = IgnoreMatcher()
        val items = mutableListOf<BrowsedItem>()
        context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                val rel = if (path.isBlank()) name else "$path/$name"
                if (matcher.shouldIgnore(rel)) continue
                val child = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
                val mime = cursor.getString(2) ?: guessMimeType(name)
                val isDir = mime == Document.MIME_TYPE_DIR
                val size = if (isDir) 0L else cursor.getLong(3)
                items.add(BrowsedItem(name, rel, child.toString(), mime, isDir, size,
                    cursor.getLong(4), !isDir && isTextEditable(name, mime, size)))
            }
        } ?: throw IOException("Cannot read this folder. Check folder access.")
        return items.sortedWith(
            compareByDescending<BrowsedItem> { it.isDir }
                .thenBy { it.name.lowercase() }
        )
    }

    fun readTextFile(context: Context, fileUri: Uri): String {
        return context.contentResolver.openInputStream(fileUri)?.use { input ->
            input.bufferedReader(Charsets.UTF_8).readText()
        } ?: throw IOException("Could not open file for reading")
    }

    fun writeTextFile(context: Context, fileUri: Uri, content: String) {
        context.contentResolver.openOutputStream(fileUri, "wt")?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: throw IOException("Could not open file for writing")
    }

    fun createTextFile(
        context: Context,
        rootTreeUri: Uri,
        subRelPath: String,
        rawName: String,
        initialContent: String = ""
    ): BrowsedItem {
        val cleanName = rawName.trim().replace('/', '_')
        if (cleanName.isBlank()) throw IOException("File name cannot be empty")
        val finalName = if ('.' in cleanName) cleanName else "$cleanName.md"
        val dir = resolveSubDir(context, rootTreeUri, subRelPath)

        if (dir.findFile(finalName) != null) throw IOException("A file with this name already exists")
        val doc = dir.createFile(guessMimeType(finalName), finalName)
            ?: throw IOException("Could not create file '$finalName'")

        if (initialContent.isNotEmpty()) {
            writeTextFile(context, doc.uri, initialContent)
        }

        val rel = if (subRelPath.isBlank()) doc.name ?: finalName else "$subRelPath/${doc.name ?: finalName}"
        val mime = doc.type ?: guessMimeType(finalName)
        return BrowsedItem(
            name = doc.name ?: finalName,
            relPath = rel,
            uriString = doc.uri.toString(),
            mimeType = mime,
            isDir = false,
            sizeBytes = doc.length(),
            lastModifiedMs = doc.lastModified(),
            isEditableText = true
        )
    }

    fun deleteItem(context: Context, fileUri: Uri): Boolean {
        val doc = DocumentFile.fromSingleUri(context, fileUri) ?: return false
        return doc.delete()
    }

    fun openExternal(context: Context, fileUri: Uri, mimeType: String): Boolean {
        val resolvedMime = mimeType.ifBlank { "*/*" }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri, resolvedMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            val chooser = Intent.createChooser(intent, "Open with").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun guessMimeType(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "md", "markdown" -> "text/markdown"
            "txt", "log", "ini", "conf", "cfg" -> "text/plain"
            "json" -> "application/json"
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4", "mkv", "webm" -> "video/*"
            "mp3", "wav", "ogg", "flac" -> "audio/*"
            else -> "application/octet-stream"
        }
    }
}
