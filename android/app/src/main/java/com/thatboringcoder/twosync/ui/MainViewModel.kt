package com.thatboringcoder.twosync.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.thatboringcoder.twosync.sync.LocalMatch
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.thatboringcoder.twosync.BuildConfig
import com.thatboringcoder.twosync.auth.DriveAuthHelper
import com.thatboringcoder.twosync.data.ConfigRepository
import com.thatboringcoder.twosync.data.FolderConfig
import com.thatboringcoder.twosync.data.SqliteSyncStore
import com.thatboringcoder.twosync.data.SyncEvent
import com.thatboringcoder.twosync.drive.GoogleDriveHttpClient
import com.thatboringcoder.twosync.sync.BrowsedItem
import com.thatboringcoder.twosync.sync.FolderBrowser
import com.thatboringcoder.twosync.sync.SafFileSystem
import com.thatboringcoder.twosync.sync.SyncEngine
import com.thatboringcoder.twosync.updater.OtaUpdater
import com.thatboringcoder.twosync.updater.ReleaseInfo
import com.thatboringcoder.twosync.updater.UpdateCheckResult
import com.thatboringcoder.twosync.worker.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File

data class FolderUiItem(
    val config: FolderConfig,
    val fileCount: Int = 0,
    val syncing: Boolean = false,
    val lastError: String? = null
)

data class OtaUiState(
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val checking: Boolean = false,
    val availableRelease: ReleaseInfo? = null,
    val bannerDismissed: Boolean = false,
    val downloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedApk: File? = null,
    val statusMessage: String? = null,
    val needsInstallPermission: Boolean = false
)

data class BrowserUiState(
    val folder: FolderConfig? = null,
    val currentSubPath: String = "",
    val items: List<BrowsedItem> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val editingFile: BrowsedItem? = null,
    val editorText: String = "",
    val editorDirty: Boolean = false,
    val saving: Boolean = false,
    val feedbackMessage: String? = null,
    val externalOpenPendingSync: Boolean = false
)

data class MainUiState(
    val deviceName: String = "android",
    val accountEmail: String? = null,
    val online: Boolean = false,
    val unmetered: Boolean = false,
    val isSignedIn: Boolean = false,
    val isSyncingAll: Boolean = false,
    val wifiOnly: Boolean = false,
    val syncIntervalMinutes: Int = 15,
    val useDynamicColor: Boolean = false,
    val folders: List<FolderUiItem> = emptyList(),
    val recentEvents: List<SyncEvent> = emptyList(),
    val remoteFolders: List<String> = emptyList(),
    val statusBanner: String? = null,
    val ota: OtaUiState = OtaUiState(),
    val browser: BrowserUiState = BrowserUiState()
) {
    val networkReady get() = online && (!wifiOnly || unmetered)
    val canSync get() = isSignedIn && networkReady
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val configRepo = ConfigRepository(appContext)
    private val store = SqliteSyncStore(appContext)
    private val otaUpdater = OtaUpdater()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)!!
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = updateNetwork()
        override fun onLost(network: Network) = updateNetwork()
    }

    private fun updateNetwork() {
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        _uiState.update {
            it.copy(
                online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
                unmetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
            )
        }
    }

    init {
        connectivity.registerDefaultNetworkCallback(networkCallback)
        updateNetwork()
        refreshState()
        SyncWorker.schedulePeriodic(
            appContext,
            configRepo.backgroundSyncMinutes,
            configRepo.wifiOnly
        )
        checkForUpdates(silent = true)
    }

    fun refreshState() {
        val account = DriveAuthHelper.getSignedInAccount(appContext)
        if (account?.email != null) {
            configRepo.accountEmail = account.email
        }
        val prevFolders = _uiState.value.folders.associateBy { it.config.id }
        val folders = configRepo.getFolders().map { f ->
            val prev = prevFolders[f.id]
            FolderUiItem(
                config = f,
                fileCount = store.countEntries(f.id),
                syncing = f.enabled && prev?.syncing == true,
                lastError = prev?.lastError
            )
        }
        val events = store.listEvents(60)
        _uiState.update {
            it.copy(
                deviceName = configRepo.deviceName,
                accountEmail = account?.email ?: configRepo.accountEmail,
                isSignedIn = account != null,
                wifiOnly = configRepo.wifiOnly,
                syncIntervalMinutes = configRepo.backgroundSyncMinutes,
                useDynamicColor = configRepo.useDynamicColor,
                folders = folders,
                recentEvents = events
            )
        }
        if (_uiState.value.canSync) {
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

    fun addFolderFromTreeUri(treeUri: Uri, customDriveSubfolder: String, localOnly: Boolean = false) {
        val existing = configRepo.getFolders().firstOrNull { it.localUri == treeUri.toString() }
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            _uiState.update { it.copy(statusBanner = "Choose a folder with read and write access.") }
            return
        }

        if (existing != null && (!existing.localOnly || localOnly)) {
            openFolderBrowser(existing)
            return
        }
        val doc = DocumentFile.fromTreeUri(appContext, treeUri)
        val displayName = doc?.name?.ifBlank { "Folder" } ?: "Folder"
        val driveSub = customDriveSubfolder.ifBlank { ConfigRepository.sanitizeName(displayName) }

        val created = existing?.copy(driveFolderName = driveSub.ifBlank { existing.id }, enabled = true)
            ?.also(configRepo::updateFolder) ?: configRepo.addFolder(
            name = displayName,
            localUri = treeUri.toString(),
            driveFolderName = driveSub,
            localOnly = localOnly
        )
        refreshState()
        if (created.enabled) syncSingleFolder(created.id)
    }

    fun toggleFolder(folderId: String, enabled: Boolean) {
        val f = configRepo.getFolders().find { it.id == folderId } ?: return
        if (f.localOnly) return
        configRepo.updateFolder(f.copy(enabled = enabled))
        refreshState()
        if (enabled) syncSingleFolder(folderId)
    }

    fun removeFolder(folderId: String) {
        configRepo.removeFolder(folderId)
        store.deleteFolder(folderId)
        if (_uiState.value.browser.folder?.id == folderId) {
            closeFolderBrowser()
        }
        refreshState()
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        configRepo.wifiOnly = wifiOnly
        SyncWorker.schedulePeriodic(appContext, configRepo.backgroundSyncMinutes, wifiOnly)
        refreshState()
    }

    fun setSyncInterval(minutes: Int) {
        configRepo.backgroundSyncMinutes = minutes
        SyncWorker.schedulePeriodic(appContext, minutes, configRepo.wifiOnly)
        refreshState()
    }

    fun setDeviceName(name: String) {
        configRepo.deviceName = name
        refreshState()
    }

    fun setUseDynamicColor(enabled: Boolean) {
        configRepo.useDynamicColor = enabled
        refreshState()
    }

    // --- In-App Folder Browser & File Editor ---

    fun openMatch(match: LocalMatch) {
        val item = match.item
        val path = if (item.isDir) item.relPath else item.relPath.substringBeforeLast('/', "")
        openFolderBrowser(match.folder, path)
        if (!item.isDir) openBrowsedItem(item)
    }

    fun openFolderBrowser(folder: FolderConfig, path: String = "") {
        _uiState.update {
            it.copy(
                browser = BrowserUiState(
                    folder = folder,
                    currentSubPath = path,
                    loading = true
                )
            )
        }
        loadBrowserDirectory(folder, path)
    }

    fun closeFolderBrowser() {
        listing?.cancel()
        _uiState.update { it.copy(browser = BrowserUiState()) }
    }

    fun navigateIntoSubfolder(subRelPath: String) {
        val folder = _uiState.value.browser.folder ?: return
        _uiState.update {
            it.copy(
                browser = it.browser.copy(
                    currentSubPath = subRelPath,
                    items = emptyList(),
                    loading = true,
                    error = null,
                    feedbackMessage = null
                )
            )
        }
        loadBrowserDirectory(folder, subRelPath)
    }

    fun navigateUpInBrowser() {
        val cur = _uiState.value.browser
        if (cur.editingFile != null) {
            closeEditor()
            return
        }
        if (cur.currentSubPath.isBlank()) {
            closeFolderBrowser()
            return
        }
        val parent = cur.currentSubPath.substringBeforeLast('/', "")
        navigateIntoSubfolder(parent)
    }

    fun refreshBrowser() {
        val b = _uiState.value.browser
        val folder = b.folder ?: return
        loadBrowserDirectory(folder, b.currentSubPath)
    }

    private var listing: kotlinx.coroutines.Job? = null

    private fun loadBrowserDirectory(folder: FolderConfig, subRelPath: String) {
        listing?.cancel()
        listing = viewModelScope.launch {
            try {
                val items = withContext(Dispatchers.IO) {
                    FolderBrowser.listDirectory(appContext, Uri.parse(folder.localUri), subRelPath)
                }
                _uiState.update {
                    if (it.browser.folder?.id != folder.id) it
                    else it.copy(
                        browser = it.browser.copy(
                            currentSubPath = subRelPath,
                            items = items,
                            loading = false
                        )
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        browser = it.browser.copy(
                            loading = false,
                            error = e.message ?: "Could not open folder"
                        )
                    )
                }
            }
        }
    }

    fun openBrowsedItem(item: BrowsedItem) {
        if (item.isDir) {
            navigateIntoSubfolder(item.relPath)
            return
        }
        if (item.isEditableText) {
            val source = _uiState.value.browser
            viewModelScope.launch {
                _uiState.update {
                    it.copy(browser = it.browser.copy(loading = true, error = null, feedbackMessage = null))
                }
                try {
                    val content = withContext(Dispatchers.IO) {
                        FolderBrowser.readTextFile(appContext, Uri.parse(item.uriString))
                    }
                    _uiState.update {
                        if (it.browser.folder != source.folder || it.browser.currentSubPath != source.currentSubPath) it
                        else it.copy(
                            browser = it.browser.copy(
                                loading = false,
                                editingFile = item,
                                editorText = content,
                                editorDirty = false
                            )
                        )
                    }
                } catch (e: Exception) {
                    _uiState.update {
                        if (it.browser.folder != source.folder || it.browser.currentSubPath != source.currentSubPath) it
                        else it.copy(
                            browser = it.browser.copy(
                                loading = false,
                                error = "Cannot open file: ${e.message}"
                            )
                        )
                    }
                }
            }
        } else {
            openExternallyAndTrack(item)
        }
    }

    fun openEditingFileExternally() {
        val item = _uiState.value.browser.editingFile ?: return
        openExternallyAndTrack(item)
    }

    private fun openExternallyAndTrack(item: BrowsedItem) {
        val opened = FolderBrowser.openExternal(appContext, Uri.parse(item.uriString), item.mimeType)
        if (opened) {
            _uiState.update {
                it.copy(
                    browser = it.browser.copy(
                        externalOpenPendingSync = true,
                        feedbackMessage = "Opened in another app"
                    )
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    browser = it.browser.copy(
                        error = "No app installed on your phone can open ${item.name}"
                    )
                )
            }
        }
    }

    fun updateEditorText(newText: String) {
        _uiState.update {
            it.copy(
                browser = it.browser.copy(
                    editorText = newText,
                    editorDirty = true,
                    feedbackMessage = null
                )
            )
        }
    }

    fun saveEditorAndSync(closeAfterSave: Boolean = false) {
        val b = _uiState.value.browser
        val folder = b.folder ?: return
        val file = b.editingFile ?: return
        if (b.saving) return
        val text = b.editorText

        viewModelScope.launch {
            _uiState.update { it.copy(browser = it.browser.copy(saving = true, error = null)) }
            try {
                withContext(Dispatchers.IO) {
                    FolderBrowser.writeTextFile(appContext, Uri.parse(file.uriString), text)
                }
                _uiState.update {
                    it.copy(
                        browser = it.browser.copy(
                            saving = false,
                            editorDirty = false,
                            feedbackMessage = "Saved on this device"
                        )
                    )
                }
                if (closeAfterSave) closeEditor()
                loadBrowserDirectory(folder, b.currentSubPath)
                if (_uiState.value.canSync && folder.enabled) {
                    syncSingleFolder(folder.id)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        browser = it.browser.copy(
                            saving = false,
                            error = "Save failed: ${e.message}"
                        )
                    )
                }
            }
        }
    }

    fun closeEditor() {
        _uiState.update {
            it.copy(
                browser = it.browser.copy(
                    editingFile = null,
                    editorText = "",
                    editorDirty = false,
                    saving = false,
                    feedbackMessage = null
                )
            )
        }
    }

    fun createNewFile(rawName: String) {
        val b = _uiState.value.browser
        val folder = b.folder ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(browser = it.browser.copy(loading = true, error = null)) }
            try {
                val created = withContext(Dispatchers.IO) {
                    FolderBrowser.createTextFile(
                        context = appContext,
                        rootTreeUri = Uri.parse(folder.localUri),
                        subRelPath = b.currentSubPath,
                        rawName = rawName
                    )
                }
                loadBrowserDirectory(folder, b.currentSubPath)
                _uiState.update {
                    it.copy(
                        browser = it.browser.copy(
                            loading = false,
                            editingFile = created,
                            editorText = "",
                            editorDirty = false,
                            feedbackMessage = "Created ${created.name}"
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        browser = it.browser.copy(
                            loading = false,
                            error = e.message ?: "Could not create file"
                        )
                    )
                }
            }
        }
    }

    fun deleteBrowsedFile(item: BrowsedItem) {
        val b = _uiState.value.browser
        val folder = b.folder ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    check(FolderBrowser.deleteItem(appContext, Uri.parse(item.uriString))) { "Access denied" }
                }
                if (b.editingFile?.uriString == item.uriString) {
                    closeEditor()
                }
                loadBrowserDirectory(folder, b.currentSubPath)
                _uiState.update {
                    it.copy(
                        browser = it.browser.copy(
                            feedbackMessage = "Deleted ${item.name} on this device"
                        )
                    )
                }
                if (_uiState.value.canSync && folder.enabled) {
                    syncSingleFolder(folder.id)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(browser = it.browser.copy(error = "Delete failed: ${e.message}"))
                }
            }
        }
    }

    /**
     * Called when the Activity resumes: if the user just edited a file in an external app,
     * reload the folder and automatically sync changes to Google Drive.
     */
    fun onAppResumed() {
        val b = _uiState.value.browser
        val folder = b.folder
        if (b.externalOpenPendingSync && folder != null) {
            _uiState.update {
                it.copy(
                    browser = it.browser.copy(
                        externalOpenPendingSync = false,
                        feedbackMessage = "Checking for local edits…"
                    )
                )
            }
            loadBrowserDirectory(folder, b.currentSubPath)
            if (_uiState.value.canSync && folder.enabled) {
                syncSingleFolder(folder.id)
            }
        }
    }

    // --- OTA Updates ---

    fun checkForUpdates(silent: Boolean = false) {
        if (_uiState.value.ota.checking || _uiState.value.ota.downloading) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    ota = it.ota.copy(
                        checking = true,
                        statusMessage = if (silent) it.ota.statusMessage else "Checking GitHub Releases…"
                    )
                )
            }

            val result = withContext(Dispatchers.IO) {
                otaUpdater.checkForUpdate(BuildConfig.VERSION_NAME)
            }

            _uiState.update { state ->
                val newOta = when (result) {
                    is UpdateCheckResult.Available -> state.ota.copy(
                        checking = false,
                        availableRelease = result.release,
                        bannerDismissed = false,
                        statusMessage = "New version v${result.release.versionName} is ready!"
                    )
                    is UpdateCheckResult.UpToDate -> state.ota.copy(
                        checking = false,
                        availableRelease = null,
                        statusMessage = if (silent) null else "You're up to date (v${result.currentVersion})"
                    )
                    is UpdateCheckResult.Error -> state.ota.copy(
                        checking = false,
                        statusMessage = if (silent) null else "Update check failed: ${result.message}"
                    )
                }
                state.copy(ota = newOta)
            }
        }
    }

    fun dismissUpdateBanner() {
        _uiState.update { it.copy(ota = it.ota.copy(bannerDismissed = true)) }
    }

    fun downloadAndInstallUpdate() {
        val ota = _uiState.value.ota
        val cached = ota.downloadedApk
        if (cached != null && cached.exists()) {
            triggerApkInstaller(cached)
            return
        }

        val release = ota.availableRelease ?: return
        if (ota.downloading) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    ota = it.ota.copy(
                        downloading = true,
                        downloadProgress = 0f,
                        needsInstallPermission = false,
                        statusMessage = "Downloading v${release.versionName}…"
                    )
                )
            }

            try {
                val apkFile = withContext(Dispatchers.IO) {
                    otaUpdater.downloadApk(appContext, release) { progress ->
                        _uiState.update { st ->
                            st.copy(ota = st.ota.copy(downloadProgress = progress))
                        }
                    }
                }
                _uiState.update {
                    it.copy(
                        ota = it.ota.copy(
                            downloading = false,
                            downloadProgress = 1f,
                            downloadedApk = apkFile,
                            statusMessage = "Downloaded! Launching installer…"
                        )
                    )
                }
                triggerApkInstaller(apkFile)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        ota = it.ota.copy(
                            downloading = false,
                            statusMessage = "Download failed: ${e.message}"
                        )
                    )
                }
            }
        }
    }

    private fun triggerApkInstaller(apkFile: File) {
        val launched = otaUpdater.launchInstall(appContext, apkFile)
        if (!launched) {
            _uiState.update {
                it.copy(
                    ota = it.ota.copy(
                        needsInstallPermission = true,
                        statusMessage = "Allow \"Install unknown apps\" for Miralier, then tap Install Update again."
                    )
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    ota = it.ota.copy(
                        needsInstallPermission = false,
                        statusMessage = "Installer opened."
                    )
                )
            }
        }
    }

    // --- Sync ---

    fun syncAllNow() {
        syncInternal(onlyFolderId = null)
    }

    fun syncSingleFolder(folderId: String) {
        syncInternal(onlyFolderId = folderId)
    }

    private fun syncInternal(onlyFolderId: String?) {
        if (!_uiState.value.networkReady) return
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
                        if (item.config.enabled && (onlyFolderId == null || item.config.id == onlyFolderId)) {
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
                        setFolderDone(folder.id, res.errors.firstOrNull())
                    } catch (e: Exception) {
                        setFolderDone(folder.id, e.message ?: "Sync failed")
                    }
                }
            }

            _uiState.update { it.copy(isSyncingAll = false) }
            refreshState()

            // If user is currently browsing a synced folder, refresh its file list too
            val b = _uiState.value.browser
            if (b.folder != null && (onlyFolderId == null || b.folder.id == onlyFolderId)) {
                loadBrowserDirectory(b.folder, b.currentSubPath)
                _uiState.update {
                    it.copy(
                        browser = it.browser.copy(
                            feedbackMessage = if (it.folders.any { f -> f.config.id == b.folder.id && f.lastError != null })
                                "Sync failed. Check the folder for details."
                            else "Synced with Google Drive"
                        )
                    )
                }
            }
        }
    }

    private fun setFolderDone(folderId: String, errorMsg: String?) {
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
        connectivity.unregisterNetworkCallback(networkCallback)
        store.close()
        super.onCleared()
    }
}
