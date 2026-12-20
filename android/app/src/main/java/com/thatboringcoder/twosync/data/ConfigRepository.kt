package com.thatboringcoder.twosync.data

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

class ConfigRepository(context: Context) {
    private val prefs = context.getSharedPreferences("2sync_prefs", Context.MODE_PRIVATE)

    var deviceName: String
        get() = prefs.getString("device_name", null) ?: sanitizeName(Build.MODEL).ifEmpty { "android" }
        set(value) = prefs.edit().putString("device_name", sanitizeName(value).ifEmpty { "android" }).apply()

    var driveRootName: String
        get() = prefs.getString("drive_root_name", "2sync") ?: "2sync"
        set(value) = prefs.edit().putString("drive_root_name", value.ifBlank { "2sync" }).apply()

    var accountEmail: String?
        get() = prefs.getString("account_email", null)
        set(value) = prefs.edit().putString("account_email", value).apply()

    var backgroundSyncMinutes: Int
        get() = prefs.getInt("bg_sync_minutes", 15)
        set(value) = prefs.edit().putInt("bg_sync_minutes", value.coerceAtLeast(15)).apply()

    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi_only", false)
        set(value) = prefs.edit().putBoolean("wifi_only", value).apply()

    var useDynamicColor: Boolean
        get() = prefs.getBoolean("use_dynamic_color", false)
        set(value) = prefs.edit().putBoolean("use_dynamic_color", value).apply()

    fun getFolders(): List<FolderConfig> {
        val raw = prefs.getString("folders_json", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val out = mutableListOf<FolderConfig>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                FolderConfig(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    localUri = o.getString("local_uri"),
                    driveFolderName = o.getString("drive_folder_name"),
                    driveFolderId = o.optString("drive_folder_id", ""),
                    enabled = o.optBoolean("enabled", true)
                )
            )
        }
        return out
    }

    fun saveFolders(folders: List<FolderConfig>) {
        val arr = JSONArray()
        for (f in folders) {
            arr.put(
                JSONObject().apply {
                    put("id", f.id)
                    put("name", f.name)
                    put("local_uri", f.localUri)
                    put("drive_folder_name", f.driveFolderName)
                    put("drive_folder_id", f.driveFolderId)
                    put("enabled", f.enabled)
                }
            )
        }
        prefs.edit().putString("folders_json", arr.toString()).apply()
    }

    fun addFolder(name: String, localUri: String, driveFolderName: String, localOnly: Boolean = false): FolderConfig {
        val current = getFolders().toMutableList()
        val baseId = sanitizeName(driveFolderName.ifBlank { name }).ifEmpty {
            "folder-${System.currentTimeMillis() % 10000}"
        }
        var id = baseId
        if (current.any { it.id == id }) {
            id = "$baseId-${System.currentTimeMillis() % 1000}"
        }
        val cfg = FolderConfig(
            id = id,
            name = name.ifBlank { id },
            localUri = localUri,
            driveFolderName = if (localOnly) "" else driveFolderName.ifBlank { id },
            enabled = !localOnly
        )
        current.add(cfg)
        saveFolders(current)
        return cfg
    }

    fun updateFolder(updated: FolderConfig) {
        val current = getFolders().map { if (it.id == updated.id) updated else it }
        saveFolders(current)
    }

    fun removeFolder(folderId: String) {
        saveFolders(getFolders().filterNot { it.id == folderId })
    }

    companion object {
        fun sanitizeName(input: String): String =
            input.trim().lowercase()
                .replace(Regex("[^a-z0-9_-]+"), "-")
                .trim('-')
    }
}
