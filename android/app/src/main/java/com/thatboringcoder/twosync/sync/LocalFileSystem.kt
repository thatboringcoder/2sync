package com.thatboringcoder.twosync.sync

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.thatboringcoder.twosync.data.LocalNode
import com.thatboringcoder.twosync.data.SyncEntry
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

interface LocalFileSystem {
    fun scan(baseMap: Map<String, SyncEntry>, ignoreMatcher: IgnoreMatcher): Map<String, LocalNode>
    fun ensureDir(relPath: String)
    fun openInput(relPath: String): InputStream
    fun writeAtomic(relPath: String, modTimeSec: Long, writer: (OutputStream) -> Unit): LocalNode
    fun rename(fromRelPath: String, toRelPath: String): LocalNode
    fun delete(relPath: String)
}

object Md5Util {
    fun compute(stream: InputStream): String {
        val md = MessageDigest.getInstance("MD5")
        val buf = ByteArray(16 * 1024)
        while (true) {
            val r = stream.read(buf)
            if (r <= 0) break
            md.update(buf, 0, r)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * In-place Storage Access Framework (SAF) file system backed by the user's selected Android folder URI.
 * Never duplicates files into app-private storage.
 */
class SafFileSystem(
    private val context: Context,
    private val treeUri: Uri
) : LocalFileSystem {

    private fun rootDoc(): DocumentFile =
        DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("Cannot access folder URI: $treeUri")

    override fun scan(
        baseMap: Map<String, SyncEntry>,
        ignoreMatcher: IgnoreMatcher
    ): Map<String, LocalNode> {
        val out = mutableMapOf<String, LocalNode>()
        walkDoc(rootDoc(), "", baseMap, ignoreMatcher, out)
        return out
    }

    private fun walkDoc(
        dir: DocumentFile,
        prefix: String,
        baseMap: Map<String, SyncEntry>,
        ignoreMatcher: IgnoreMatcher,
        out: MutableMap<String, LocalNode>
    ) {
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            val rel = if (prefix.isEmpty()) name else "$prefix/$name"
            if (ignoreMatcher.shouldIgnore(rel)) continue

            val mtimeSec = child.lastModified() / 1000L
            if (child.isDirectory) {
                out[rel] = LocalNode(relPath = rel, isDir = true, modTime = mtimeSec)
                walkDoc(child, rel, baseMap, ignoreMatcher, out)
            } else if (child.isFile) {
                val size = child.length()
                val base = baseMap[rel]
                val md5 = if (base != null && !base.isDir &&
                    base.localSize == size && base.localMtime == mtimeSec && base.localMd5.isNotEmpty()
                ) {
                    base.localMd5
                } else {
                    context.contentResolver.openInputStream(child.uri)?.use { Md5Util.compute(it) } ?: ""
                }
                out[rel] = LocalNode(
                    relPath = rel,
                    isDir = false,
                    size = size,
                    modTime = mtimeSec,
                    md5 = md5
                )
            }
        }
    }

    private fun resolveDir(relDir: String, create: Boolean): DocumentFile {
        var cur = rootDoc()
        if (relDir.isEmpty() || relDir == ".") return cur
        for (seg in relDir.split("/").filter { it.isNotEmpty() }) {
            val existing = cur.findFile(seg)
            cur = when {
                existing != null && existing.isDirectory -> existing
                create -> cur.createDirectory(seg)
                    ?: throw IllegalStateException("Failed to create directory '$seg' in $relDir")
                else -> throw IllegalStateException("Directory not found: $relDir")
            }
        }
        return cur
    }

    private fun resolveFile(relPath: String): DocumentFile? {
        val parts = relPath.split("/").filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        var cur = rootDoc()
        for (i in 0 until parts.size - 1) {
            cur = cur.findFile(parts[i]) ?: return null
        }
        return cur.findFile(parts.last())
    }

    override fun ensureDir(relPath: String) {
        resolveDir(relPath, create = true)
    }

    override fun openInput(relPath: String): InputStream {
        val doc = resolveFile(relPath) ?: throw IllegalStateException("File not found: $relPath")
        return context.contentResolver.openInputStream(doc.uri)
            ?: throw IllegalStateException("Cannot open input stream for $relPath")
    }

    override fun writeAtomic(
        relPath: String,
        modTimeSec: Long,
        writer: (OutputStream) -> Unit
    ): LocalNode {
        val slash = relPath.lastIndexOf('/')
        val parentRel = if (slash == -1) "" else relPath.substring(0, slash)
        val fileName = if (slash == -1) relPath else relPath.substring(slash + 1)
        val parentDoc = resolveDir(parentRel, create = true)

        val target = parentDoc.findFile(fileName)
            ?: parentDoc.createFile("application/octet-stream", fileName)
            ?: throw IllegalStateException("Cannot create file $relPath")

        context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
            writer(out)
        } ?: throw IllegalStateException("Cannot open output stream for $relPath")

        val md5 = context.contentResolver.openInputStream(target.uri)?.use { Md5Util.compute(it) } ?: ""
        return LocalNode(
            relPath = relPath,
            isDir = false,
            size = target.length(),
            modTime = target.lastModified() / 1000L,
            md5 = md5
        )
    }

    override fun rename(fromRelPath: String, toRelPath: String): LocalNode {
        val doc = resolveFile(fromRelPath)
            ?: throw IllegalStateException("Cannot rename missing file: $fromRelPath")
        val newName = toRelPath.substringAfterLast('/')
        if (!doc.renameTo(newName)) {
            // Fallback: copy + delete if underlying SAF provider doesn't support renameTo
            val bytes = openInput(fromRelPath).use { it.readBytes() }
            val node = writeAtomic(toRelPath, doc.lastModified() / 1000L) { it.write(bytes) }
            doc.delete()
            return node
        }
        val md5 = context.contentResolver.openInputStream(doc.uri)?.use { Md5Util.compute(it) } ?: ""
        return LocalNode(
            relPath = toRelPath,
            isDir = false,
            size = doc.length(),
            modTime = doc.lastModified() / 1000L,
            md5 = md5
        )
    }

    override fun delete(relPath: String) {
        resolveFile(relPath)?.delete()
    }
}

/**
 * Standard java.io.File implementation of LocalFileSystem (used in unit tests and direct path folders).
 */
class JavaFileSystem(private val rootDir: File) : LocalFileSystem {
    init {
        rootDir.mkdirs()
    }

    override fun scan(
        baseMap: Map<String, SyncEntry>,
        ignoreMatcher: IgnoreMatcher
    ): Map<String, LocalNode> {
        val out = mutableMapOf<String, LocalNode>()
        walkJava(rootDir, "", baseMap, ignoreMatcher, out)
        return out
    }

    private fun walkJava(
        dir: File,
        prefix: String,
        baseMap: Map<String, SyncEntry>,
        ignoreMatcher: IgnoreMatcher,
        out: MutableMap<String, LocalNode>
    ) {
        val list = dir.listFiles() ?: return
        for (f in list) {
            val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
            if (ignoreMatcher.shouldIgnore(rel)) continue
            val mtimeSec = f.lastModified() / 1000L
            if (f.isDirectory) {
                out[rel] = LocalNode(relPath = rel, isDir = true, modTime = mtimeSec)
                walkJava(f, rel, baseMap, ignoreMatcher, out)
            } else if (f.isFile) {
                val size = f.length()
                val base = baseMap[rel]
                val md5 = if (base != null && !base.isDir &&
                    base.localSize == size && base.localMtime == mtimeSec && base.localMd5.isNotEmpty()
                ) {
                    base.localMd5
                } else {
                    f.inputStream().use { Md5Util.compute(it) }
                }
                out[rel] = LocalNode(
                    relPath = rel,
                    isDir = false,
                    size = size,
                    modTime = mtimeSec,
                    md5 = md5
                )
            }
        }
    }

    override fun ensureDir(relPath: String) {
        File(rootDir, relPath).mkdirs()
    }

    override fun openInput(relPath: String): InputStream =
        File(rootDir, relPath).inputStream()

    override fun writeAtomic(
        relPath: String,
        modTimeSec: Long,
        writer: (OutputStream) -> Unit
    ): LocalNode {
        val target = File(rootDir, relPath)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, ".2sync.tmp.${System.nanoTime()}")
        tmp.outputStream().use { writer(it) }
        if (modTimeSec > 0L) {
            tmp.setLastModified(modTimeSec * 1000L)
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        val md5 = target.inputStream().use { Md5Util.compute(it) }
        return LocalNode(
            relPath = relPath,
            isDir = false,
            size = target.length(),
            modTime = target.lastModified() / 1000L,
            md5 = md5
        )
    }

    override fun rename(fromRelPath: String, toRelPath: String): LocalNode {
        val src = File(rootDir, fromRelPath)
        val dst = File(rootDir, toRelPath)
        dst.parentFile?.mkdirs()
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
        val md5 = dst.inputStream().use { Md5Util.compute(it) }
        return LocalNode(
            relPath = toRelPath,
            isDir = false,
            size = dst.length(),
            modTime = dst.lastModified() / 1000L,
            md5 = md5
        )
    }

    override fun delete(relPath: String) {
        File(rootDir, relPath).delete()
    }
}
