package com.thatboringcoder.twosync.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.thatboringcoder.twosync.auth.DriveAuthHelper
import com.thatboringcoder.twosync.data.ConfigRepository
import com.thatboringcoder.twosync.data.FolderConfig
import com.thatboringcoder.twosync.data.SqliteSyncStore
import com.thatboringcoder.twosync.data.SyncEvent
import com.thatboringcoder.twosync.drive.GoogleDriveHttpClient
import com.thatboringcoder.twosync.sync.SafFileSystem
import com.thatboringcoder.twosync.sync.SyncEngine
import com.thatboringcoder.twosync.worker.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class FolderUiItem(
    val config: FolderConfig,
    val fileCount: Int = 0,
    val syncing: Boolean = false,
    val lastError: String? = null
)

data class MainUiState(
    val deviceName: String = "android",
    val accountEmail: String? = null,
    val isSignedIn: Boolean = false,
    val isSyncingAll: Boolean = false,
    val wifiOnly: Boolean = false,
    val folders: List<FolderUiItem> = emptyList(),
    val recentEvents: List<SyncEvent> = emptyList(),
    val remoteFolders: List<String> = emptyList(),
    val statusBanner: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val configRepo = ConfigRepository(appContext)
    private val store = SqliteSyncStore(appContext)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        refreshState()
        SyncWorker.schedulePeriodic(
            appContext,
            configRepo.backgroundSyncMinutes,
            configRepo.wifiOnly
        )
    }

    fun refreshState() {
        val account = DriveAuthHelper.getSignedInAccount(appContext)
        if (account?.email != null) {
            configRepo.accountEmail = account.email
        }
        val folders = configRepo.getFolders().map { f ->
            FolderUiItem(
                config = f,
                fileCount = store.countEntries(f.id)
            )
        }
        val events = store.listEvents(40)
        _uiState.update {
            it.copy(
                deviceName = configRepo.deviceName,
                accountEmail = account?.email ?: configRepo.accountEmail,
                isSignedIn = account != null,
                wifiOnly = configRepo.wifiOnly,
                folders = folders,
                recentEvents = events
            )
        }
        if (account != null) {
            fetchRemoteDriveSubfolders()
        }
    }

    private fun fetchRemoteDriveSubfolders() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val client = GoogleDriveHttpClient { DriveAuthHelper.fetchAccessToken(appContext) }
                val rootId = client.ensureFolderPath(listOf(configRepo.driveRootName))
                val subs = client.listSubfolders(rootId).map { it.name }.sorted()
                _uiState.update { it.copy(remoteFolders = subs) }
            } catch (_: Exception) {
            }
        }
    }

    fun onSignInCompleted() {
        refreshState()
        syncAllNow()
    }

    fun signOut() {
        viewModelScope.launch {
            try {
                DriveAuthHelper.getSignInClient(appContext).signOut().await()
            } catch (_: Exception) {
            }
            configRepo.accountEmail = null
            refreshState()
        }
    }

    fun addFolderFromTreeUri(treeUri: Uri, customDriveSubfolder: String) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: Exception) {
        }

        val doc = DocumentFile.fromTreeUri(appContext, treeUri)
        val displayName = doc?.name?.ifBlank { "Folder" } ?: "Folder"
        val driveSub = customDriveSubfolder.ifBlank { ConfigRepository.sanitizeName(displayName) }

        val created = configRepo.addFolder(
            name = displayName,
            localUri = treeUri.toString(),
            driveFolderName = driveSub
        )
        refreshState()
        syncSingleFolder(created.id)
    }

    fun toggleFolder(folderId: String, enabled: Boolean) {
        val f = configRepo.getFolders().find { it.id == folderId } ?: return
        configRepo.updateFolder(f.copy(enabled = enabled))
        refreshState()
        if (enabled) syncSingleFolder(folderId)
    }

    fun removeFolder(folderId: String) {
        configRepo.removeFolder(folderId)
        store.deleteFolder(folderId)
        refreshState()
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        configRepo.wifiOnly = wifiOnly
        SyncWorker.schedulePeriodic(appContext, configRepo.backgroundSyncMinutes, wifiOnly)
        refreshState()
    }

    fun syncAllNow() {
        syncInternal(onlyFolderId = null)
    }

    fun syncSingleFolder(folderId: String) {
        syncInternal(onlyFolderId = folderId)
    }

    private fun syncInternal(onlyFolderId: String?) {
        if (!_uiState.value.isSignedIn) {
            _uiState.update { it.copy(statusBanner = "Sign in with Google first to sync.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isSyncingAll = onlyFolderId == null,
                    statusBanner = null,
                    folders = state.folders.map { item ->
                        if (onlyFolderId == null || item.config.id == onlyFolderId) {
                            item.copy(syncing = true, lastError = null)
                        } else item
                    }
                )
            }

            withContext(Dispatchers.IO) {
                val client = GoogleDriveHttpClient { DriveAuthHelper.fetchAccessToken(appContext) }
                val engine = SyncEngine(
                    drive = client,
                    store = store,
                    deviceName = configRepo.deviceName,
                    driveRootName = configRepo.driveRootName
                )

                val targets = configRepo.getFolders().filter {
                    it.enabled && (onlyFolderId == null || it.id == onlyFolderId)
                }

                for (folder in targets) {
                    try {
                        val fs = SafFileSystem(appContext, Uri.parse(folder.localUri))
                        val res = engine.syncFolder(folder, fs) { resolvedId ->
                            configRepo.updateFolder(folder.copy(driveFolderId = resolvedId))
                        }
                        if (res.errors.isNotEmpty()) {
                            setFolderError(folder.id, res.errors.first())
                        }
                    } catch (e: Exception) {
                        setFolderError(folder.id, e.message ?: "Sync failed")
                    }
                }
            }

            _uiState.update { it.copy(isSyncingAll = false) }
            refreshState()
        }
    }

    private fun setFolderError(folderId: String, errorMsg: String) {
        _uiState.update { state ->
            state.copy(
                folders = state.folders.map { item ->
                    if (item.config.id == folderId) {
                        item.copy(syncing = false, lastError = errorMsg)
                    } else item
                }
            )
        }
    }

    override fun onCleared() {
        store.close()
        super.onCleared()
    }
}
