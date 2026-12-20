package com.thatboringcoder.twosync.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.thatboringcoder.twosync.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long
)

sealed class UpdateCheckResult {
    data class Available(val release: ReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

class OtaUpdater(
    private val repoSlug: String = "thatboringcoder/2sync"
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun checkForUpdate(currentVersion: String = BuildConfig.VERSION_NAME): UpdateCheckResult {
        val url = "https://api.github.com/repos/$repoSlug/releases/latest"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Miralier-android/$currentVersion")
            .get()
            .build()

        return try {
            http.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    return UpdateCheckResult.UpToDate(currentVersion)
                }
                if (!resp.isSuccessful) {
                    return UpdateCheckResult.Error("GitHub returned HTTP ${resp.code}")
                }
                val body = resp.body?.string() ?: return UpdateCheckResult.Error("Empty response")
                val release = parseReleaseJson(body)
                    ?: return UpdateCheckResult.UpToDate(currentVersion)

                if (isNewerVersion(release.versionName, currentVersion)) {
                    UpdateCheckResult.Available(release)
                } else {
                    UpdateCheckResult.UpToDate(currentVersion)
                }
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Could not reach GitHub")
        }
    }

    fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Float) -> Unit
    ): File {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean old cached APKs so cache stays tiny
        updatesDir.listFiles()?.forEach { it.delete() }

        val safeName = release.apkName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "Miralier-${release.versionName}.apk" }
        val outFile = File(updatesDir, safeName)

        val req = Request.Builder()
            .url(release.apkDownloadUrl)
            .header("User-Agent", "Miralier-android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Download failed (HTTP ${resp.code})")
            }
            val body = resp.body ?: throw IOException("Empty APK stream")
            val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
            var downloaded = 0L
            val buf = ByteArray(16 * 1024)

            body.byteStream().use { input ->
                outFile.outputStream().use { output ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }
        onProgress(1f)
        return outFile
    }

    /**
     * Launches Android's package installer for [apkFile].
     * Returns false if the user first needs to grant "Install unknown apps" permission
     * (and automatically opens that settings screen).
     */
    fun launchInstall(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            return false
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }

    companion object {
        fun parseReleaseJson(jsonStr: String): ReleaseInfo? {
            val obj = JSONObject(jsonStr)
            val tag = obj.optString("tag_name", "").trim()
            if (tag.isEmpty()) return null
            val version = normalizeVersion(tag)
            val assets = obj.optJSONArray("assets") ?: JSONArray()

            var apkName = ""
            var apkUrl = ""
            var apkSize = 0L
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkName = name
                    apkUrl = a.optString("browser_download_url", "")
                    apkSize = a.optLong("size", 0L)
                    break
                }
            }
            if (apkUrl.isEmpty()) return null

            return ReleaseInfo(
                tagName = tag,
                versionName = version,
                title = obj.optString("name", tag).ifBlank { tag },
                releaseNotes = obj.optString("body", "").trim(),
                htmlUrl = obj.optString("html_url", ""),
                apkName = apkName,
                apkDownloadUrl = apkUrl,
                apkSizeBytes = apkSize
            )
        }

        fun normalizeVersion(raw: String): String =
            raw.trim().removePrefix("v").removePrefix("V")

        fun isNewerVersion(candidate: String, current: String): Boolean {
            val a = parseVersionParts(candidate)
            val b = parseVersionParts(current)
            val len = maxOf(a.size, b.size)
            for (i in 0 until len) {
                val av = a.getOrElse(i) { 0 }
                val bv = b.getOrElse(i) { 0 }
                if (av != bv) return av > bv
            }
            return false
        }

        private fun parseVersionParts(v: String): List<Int> =
            normalizeVersion(v)
                .substringBefore('-')
                .split('.')
                .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }
}
