package com.thatboringcoder.twosync.drive

import com.thatboringcoder.twosync.data.RemoteFile
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.concurrent.TimeUnit

class GoogleDriveHttpClient(
    private val tokenProvider: () -> String
) : DriveClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val octetMedia = "application/octet-stream".toMediaType()

    private fun authRequest(url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${tokenProvider()}")

    private fun escapeQuery(value: String): String =
        value.replace("\\", "\\\\").replace("'", "\\'")

    private fun parseIsoSeconds(iso: String?): Long {
        if (iso.isNullOrBlank()) return 0L
        return try {
            Instant.parse(iso).epochSecond
        } catch (_: Exception) {
            0L
        }
    }

    override fun ensureFolderPath(parts: List<String>): String {
        var parentId = "root"
        for (name in parts) {
            if (name.isBlank()) continue
            val q = "name = '${escapeQuery(name)}' and '$parentId' in parents and mimeType = '$FOLDER_MIME_TYPE' and trashed = false"
            val url = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
                .addQueryParameter("q", q)
                .addQueryParameter("fields", "files(id,name)")
                .addQueryParameter("pageSize", "1")
                .build()

            val req = authRequest(url.toString()).get().build()
            val foundId = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Drive find folder '$name' failed (${resp.code}): ${resp.body?.string()}")
                }
                val files = JSONObject(resp.body?.string() ?: "{}").optJSONArray("files")
                if (files != null && files.length() > 0) {
                    files.getJSONObject(0).getString("id")
                } else {
                    null
                }
            }
            parentId = foundId ?: createFolder(parentId, name).id
        }
        return parentId
    }

    override fun listSubfolders(parentId: String): List<RemoteFile> {
        val q = "'$parentId' in parents and mimeType = '$FOLDER_MIME_TYPE' and trashed = false"
        val url = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("fields", "files(id,name,modifiedTime)")
            .addQueryParameter("pageSize", "100")
            .build()

        val req = authRequest(url.toString()).get().build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Drive listSubfolders failed (${resp.code}): ${resp.body?.string()}")
            }
            val files = JSONObject(resp.body?.string() ?: "{}").optJSONArray("files") ?: JSONArray()
            val list = mutableListOf<RemoteFile>()
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                list.add(
                    RemoteFile(
                        id = f.getString("id"),
                        name = f.getString("name"),
                        parentId = parentId,
                        isDir = true,
                        modTime = parseIsoSeconds(f.optString("modifiedTime"))
                    )
                )
            }
            list
        }
    }

    override fun listTree(rootFolderId: String): Map<String, RemoteFile> {
        val out = mutableMapOf<String, RemoteFile>()
        listChildren(rootFolderId, "", out)
        return out
    }

    private fun listChildren(parentId: String, prefix: String, out: MutableMap<String, RemoteFile>) {
        var pageToken: String? = null
        do {
            val q = "'$parentId' in parents and trashed = false"
            val urlBuilder = "https://www.googleapis.com/drive/v3/files".toHttpUrl().newBuilder()
                .addQueryParameter("q", q)
                .addQueryParameter(
                    "fields",
                    "nextPageToken,files(id,name,mimeType,md5Checksum,size,modifiedTime)"
                )
                .addQueryParameter("pageSize", "1000")
            if (!pageToken.isNullOrBlank()) {
                urlBuilder.addQueryParameter("pageToken", pageToken)
            }

            val req = authRequest(urlBuilder.build().toString()).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Drive listChildren failed (${resp.code}): ${resp.body?.string()}")
                }
                val root = JSONObject(resp.body?.string() ?: "{}")
                val files = root.optJSONArray("files") ?: JSONArray()
                for (i in 0 until files.length()) {
                    val f = files.getJSONObject(i)
                    val mime = f.optString("mimeType", "")
                    val isDir = mime == FOLDER_MIME_TYPE
                    if (!isDir && mime.startsWith("application/vnd.google-apps.")) {
                        continue
                    }
                    val name = f.getString("name")
                    val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                    val rf = RemoteFile(
                        id = f.getString("id"),
                        name = name,
                        relPath = rel,
                        parentId = parentId,
                        isDir = isDir,
                        md5 = f.optString("md5Checksum", ""),
                        size = f.optLong("size", 0L),
                        modTime = parseIsoSeconds(f.optString("modifiedTime"))
                    )
                    out[rel] = rf
                    if (isDir) {
                        listChildren(rf.id, rel, out)
                    }
                }
                pageToken = root.optString("nextPageToken", "").ifBlank { null }
            }
        } while (pageToken != null)
    }

    override fun createFolder(parentId: String, name: String): RemoteFile {
        val meta = JSONObject().apply {
            put("name", name)
            put("mimeType", FOLDER_MIME_TYPE)
            put("parents", JSONArray().put(parentId))
        }
        val url = "https://www.googleapis.com/drive/v3/files?fields=id,name,modifiedTime"
        val req = authRequest(url)
            .post(meta.toString().toRequestBody(jsonMedia))
            .build()

        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Drive createFolder '$name' failed (${resp.code}): ${resp.body?.string()}")
            }
            val f = JSONObject(resp.body?.string() ?: "{}")
            RemoteFile(
                id = f.getString("id"),
                name = f.getString("name"),
                parentId = parentId,
                isDir = true,
                modTime = parseIsoSeconds(f.optString("modifiedTime"))
            )
        }
    }

    override fun uploadFile(
        parentId: String,
        name: String,
        existingId: String,
        input: InputStream,
        modTimeSec: Long
    ): RemoteFile {
        val meta = JSONObject().apply {
            if (modTimeSec > 0L) {
                put("modifiedTime", Instant.ofEpochSecond(modTimeSec).toString())
            }
            if (existingId.isBlank()) {
                put("name", name)
                put("parents", JSONArray().put(parentId))
            }
        }

        val streamBody = object : RequestBody() {
            override fun contentType() = octetMedia
            override fun writeTo(sink: BufferedSink) {
                input.source().use { src -> sink.writeAll(src) }
            }
        }

        val multipart = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(meta.toString().toRequestBody(jsonMedia))
            .addPart(streamBody)
            .build()

        val url = if (existingId.isNotBlank()) {
            "https://www.googleapis.com/upload/drive/v3/files/$existingId?uploadType=multipart&fields=id,name,md5Checksum,size,modifiedTime"
        } else {
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,md5Checksum,size,modifiedTime"
        }

        val builder = authRequest(url)
        val req = if (existingId.isNotBlank()) {
            builder.patch(multipart).build()
        } else {
            builder.post(multipart).build()
        }

        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Drive upload '$name' failed (${resp.code}): ${resp.body?.string()}")
            }
            val f = JSONObject(resp.body?.string() ?: "{}")
            RemoteFile(
                id = f.getString("id"),
                name = f.optString("name", name),
                parentId = parentId,
                isDir = false,
                md5 = f.optString("md5Checksum", ""),
                size = f.optLong("size", 0L),
                modTime = parseIsoSeconds(f.optString("modifiedTime"))
            )
        }
    }

    override fun downloadFile(fileId: String, output: OutputStream) {
        val url = "https://www.googleapis.com/drive/v3/files/$fileId?alt=media"
        val req = authRequest(url).get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Drive download '$fileId' failed (${resp.code}): ${resp.body?.string()}")
            }
            val body = resp.body ?: throw IOException("Empty download body for $fileId")
            body.byteStream().use { src ->
                src.copyTo(output)
            }
        }
    }

    override fun trashFile(fileId: String) {
        val meta = JSONObject().put("trashed", true)
        val url = "https://www.googleapis.com/drive/v3/files/$fileId?fields=id,trashed"
        val req = authRequest(url).patch(meta.toString().toRequestBody(jsonMedia)).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 404) {
                throw IOException("Drive trash '$fileId' failed (${resp.code}): ${resp.body?.string()}")
            }
        }
    }
}
