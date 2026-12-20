package com.thatboringcoder.twosync.ui

import androidx.compose.ui.res.painterResource
import com.thatboringcoder.twosync.R
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.saveable.rememberSaveable
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.thatboringcoder.twosync.sync.FolderBrowser
import com.thatboringcoder.twosync.sync.LocalMatch
import com.thatboringcoder.twosync.sync.SearchResults
import com.thatboringcoder.twosync.sync.searchLocal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thatboringcoder.twosync.data.SyncEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class NavTab(val label: String, val icon: ImageVector) {
    SYNC("Folders", Icons.Rounded.Folder),
    ACTIVITY("Activity", Icons.Rounded.History),
    SETTINGS("Settings", Icons.Rounded.Tune)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onLaunchGoogleSignIn: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var pendingTreeUri by remember { mutableStateOf<Uri?>(null) }
    var customDriveName by remember { mutableStateOf("") }
    var folderToUnlink by remember { mutableStateOf<FolderUiItem?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val existing = state.folders.find { it.config.localUri == uri.toString() }
            if (existing != null && !existing.config.localOnly) {
                viewModel.openFolderBrowser(existing.config)
            } else {
                pendingTreeUri = uri
                customDriveName = ""
            }
        }
    }

    val hasOtaUpdate = state.ota.availableRelease != null

    val tabs = rememberSaveableStateHolder()
    // Full-screen in-app File Explorer & Editor when a folder is opened
    val activeBrowserFolder = state.browser.folder
    if (activeBrowserFolder != null) {
        val isFolderSyncing = state.folders.any { it.config.id == activeBrowserFolder.id && it.syncing }
        FolderBrowserScreen(
            browser = state.browser,
            canSync = state.canSync && activeBrowserFolder.enabled,
            isFolderSyncing = isFolderSyncing,
            onNavigateUp = { viewModel.navigateUpInBrowser() },
            onOpenItem = { viewModel.openBrowsedItem(it) },
            onOpenExternally = { viewModel.openEditingFileExternally() },
            onUpdateText = { viewModel.updateEditorText(it) },
            onSaveAndSync = { viewModel.saveEditorAndSync(it) },
            onCloseEditor = { viewModel.closeEditor() },
            onCreateFile = { viewModel.createNewFile(it) },
            onDeleteItem = { viewModel.deleteBrowsedFile(it) },
            onSyncFolder = { viewModel.syncSingleFolder(activeBrowserFolder.id) }
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasBg)
    ) {
        Scaffold(
            containerColor = CanvasBg,
            bottomBar = {
                Column(modifier = Modifier.background(Panel.copy(alpha = 0.96f))) {
                    HorizontalDivider(color = Rule, thickness = 1.dp)
                    NavigationBar(
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp
                    ) {
                        NavTab.entries.forEachIndexed { idx, tab ->
                            val selected = selectedTab == idx
                            val pop = animateFloatAsState(
                                if (selected) 1f else 0f, spring(.54f, 480f), label = "Tab lift"
                            )
                            val lift = Modifier.graphicsLayer {
                                translationY = -2.dp.toPx() * pop.value
                                scaleX = 1 + .10f * pop.value
                                scaleY = scaleX
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTab = idx },
                                icon = {
                                    if (tab == NavTab.SETTINGS && hasOtaUpdate) {
                                        BadgedBox(
                                            badge = {
                                                Badge(containerColor = Tangerine)
                                            }
                                        ) {
                                            Icon(tab.icon, contentDescription = null, modifier = lift)
                                        }
                                    } else {
                                        Icon(tab.icon, contentDescription = null, modifier = lift)
                                    }
                                },
                                label = {
                                    Text(
                                        tab.label,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    unselectedIconColor = MutedText,
                                    unselectedTextColor = MutedText
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selectedTab == 0) {
                        Icon(
                            painter = painterResource(R.drawable.miralier_wordmark),
                            contentDescription = "Miralier",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.width(156.dp).height(38.dp)
                        )
                        Spacer(Modifier.weight(1f))
                    } else Text(
                        listOf("Folders", "Activity", "Settings")[selectedTab],
                        fontSize = 30.sp, letterSpacing = (-1).sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                    )
                    if (selectedTab == 0 && state.folders.isNotEmpty()) {
                        TextButton(onClick = { folderPickerLauncher.launch(null) }) {
                            Icon(Icons.Rounded.Add, null)
                            Text("Add folder")
                        }
                    }
                }

                AnimatedContent(
                    targetState = NavTab.entries[selectedTab],
                    label = "Navigate tabs",
                    transitionSpec = {
                        val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                        (slideInHorizontally(tween(245)) { direction * it / 9 } + fadeIn(tween(180)))
                            .togetherWith(slideOutHorizontally(tween(155)) { -direction * it / 12 } + fadeOut(tween(110)))
                    },
                    modifier = Modifier.weight(1f)
                ) { tab ->
                    tabs.SaveableStateProvider(tab.name) {
                        when (tab) {
                            NavTab.SYNC -> SyncTabContent(
                                state = state,
                                onSignIn = onLaunchGoogleSignIn,
                                onSyncAll = { viewModel.syncAllNow() },
                                onPickFolder = { folderPickerLauncher.launch(null) },
                                onPair = {
                                    customDriveName = ""
                                    pendingTreeUri = Uri.parse(it.config.localUri)
                                },
                                onMatch = viewModel::openMatch,
                                onOpenFolder = { viewModel.openFolderBrowser(it.config) },
                                onSyncFolder = { viewModel.syncSingleFolder(it) },
                                onToggleFolder = { id, enabled -> viewModel.toggleFolder(id, enabled) },
                                onRequestUnlink = { folderToUnlink = it },
                                onOpenOta = { selectedTab = NavTab.SETTINGS.ordinal },
                                onDismissOtaBanner = { viewModel.dismissUpdateBanner() }
                            )

                            NavTab.ACTIVITY -> ActivityTabContent(
                                events = state.recentEvents
                            )

                            NavTab.SETTINGS -> SettingsTabContent(
                                state = state,
                                onSignIn = onLaunchGoogleSignIn,
                                onSignOut = { viewModel.signOut() },
                                onOpenRename = { showRenameDialog = true },
                                onSetWifiOnly = { viewModel.setWifiOnly(it) },
                                onSetInterval = { viewModel.setSyncInterval(it) },
                                onSetDynamicColor = { viewModel.setUseDynamicColor(it) },
                                onCheckUpdates = { viewModel.checkForUpdates(silent = false) },
                                onInstallUpdate = { viewModel.downloadAndInstallUpdate() }
                            )
                        }
                    }
                }
            }
        }
    }

    // Link Folder Dialog
    if (pendingTreeUri != null) {
        AlertDialog(
            onDismissRequest = { pendingTreeUri = null },
            containerColor = Raised,
            shape = RoundedCornerShape(26.dp),
            title = {
                Text("Add folder", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        pendingTreeUri?.let { viewModel.addFolderFromTreeUri(it, "", localOnly = true) }
                        pendingTreeUri = null
                    }, modifier = Modifier.fillMaxWidth()) { Text("Keep on this device only") }
                    Text("Browse, search and edit without syncing to Drive.", color = MutedText)
                    if (!state.isSignedIn) return@Column
                    HorizontalDivider(color = Rule)
                    Text("Sync with Google Drive", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Choose a matching Drive folder. Files download to your phone for offline use. Changes and deletions sync both ways.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedText
                    )
                    if (state.remoteFolders.isNotEmpty()) {
                        Text(
                            "On Google Drive",
                            style = MaterialTheme.typography.labelMedium,
                            color = Tangerine
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.remoteFolders.forEach { remoteName ->
                                FilterChip(
                                    selected = customDriveName == remoteName,
                                    onClick = { customDriveName = remoteName },
                                    label = { Text(remoteName) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = customDriveName,
                        onValueChange = { customDriveName = it },
                        label = { Text("Drive folder in My Drive / 2sync") },
                        placeholder = { Text("e.g. notes, documents, photos") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                if (state.isSignedIn) Button(
                    onClick = {
                        val uri = pendingTreeUri
                        pendingTreeUri = null
                        if (uri != null) {
                            viewModel.addFolderFromTreeUri(uri, customDriveName.trim())
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (state.networkReady) "Link and sync" else "Link for next sync")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingTreeUri = null }) {
                    Text("Cancel", color = MutedText)
                }
            }
        )
    }

    // Unlink Confirmation Dialog
    val unlinkTarget = folderToUnlink
    if (unlinkTarget != null) {
        AlertDialog(
            onDismissRequest = { folderToUnlink = null },
            containerColor = Raised,
            shape = RoundedCornerShape(24.dp),
            title = { Text(if (unlinkTarget.config.localOnly) "Remove folder from Miralier?" else "Unlink \"${unlinkTarget.config.name}\"?") },
            text = {
                Text(
                    if (unlinkTarget.config.localOnly) "Files stay on this device." else "Miralier will stop syncing this folder. None of your files on your phone or Google Drive will be deleted.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedText
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.removeFolder(unlinkTarget.config.id)
                        folderToUnlink = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CoralErr,
                        contentColor = Color(0xFF1F0609)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (unlinkTarget.config.localOnly) "Remove" else "Unlink", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { folderToUnlink = null }) {
                    Text("Cancel", color = MutedText)
                }
            }
        )
    }

    // Rename Device Dialog
    if (showRenameDialog) {
        var draftName by remember(state.deviceName) { mutableStateOf(state.deviceName) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = Raised,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Device name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Used to label conflict copies (e.g. notes.conflict-$draftName.md).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedText
                    )
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setDeviceName(draftName)
                        showRenameDialog = false
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel", color = MutedText)
                }
            }
        )
    }
}

@Composable
private fun SyncTabContent(
    state: MainUiState,
    onSignIn: () -> Unit,
    onSyncAll: () -> Unit,
    onPickFolder: () -> Unit,
    onPair: (FolderUiItem) -> Unit,
    onMatch: (LocalMatch) -> Unit,
    onOpenFolder: (FolderUiItem) -> Unit,
    onSyncFolder: (String) -> Unit,
    onToggleFolder: (String, Boolean) -> Unit,
    onRequestUnlink: (FolderUiItem) -> Unit,
    onOpenOta: () -> Unit,
    onDismissOtaBanner: () -> Unit
) {
    val active = state.folders.filter { it.config.enabled }
    val syncing = state.isSyncingAll || active.any { it.syncing }
    val problem = active.any { !it.lastError.isNullOrBlank() }
    val signedOut = !state.isSignedIn
    val empty = state.folders.isEmpty()
    val accent = MaterialTheme.colorScheme.primary
    var query by rememberSaveable { mutableStateOf("") }
    val term = query.trim()
    val roots = state.folders.map { it.config }
    val context = LocalContext.current
    val results by produceState<SearchResults?>(null, term, roots) {
        value = null
        if (term.isNotEmpty()) {
            delay(250)
            value = withContext(Dispatchers.IO) {
                searchLocal(roots, term) { folder, parent ->
                    FolderBrowser.listChildren(context, Uri.parse(folder.localUri),
                        parent?.let { Uri.parse(it.uriString) }, parent?.relPath.orEmpty())
                }
            }
        }
    }
    BackHandler(enabled = query.isNotEmpty()) { query = "" }
    val visible = state.folders.filter {
        it.config.name.contains(term, true) || it.config.driveFolderName.contains(term, true)
    }
    val status = when {
        roots.all { it.localOnly } -> "Local files · No Drive sync"
        signedOut -> "Sign in to sync with Drive"
        !state.online -> "Offline · Changes stay on this device"
        !state.networkReady -> "Waiting for Wi-Fi"
        syncing -> "Syncing with Google Drive…"
        active.isEmpty() -> "Sync paused"
        problem -> "Some folders need attention"
        else -> "Auto sync · Every ${state.syncIntervalMinutes} min"
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        if (!empty) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                shape = RoundedCornerShape(28.dp),
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                placeholder = { Text("Search files and folders") },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, "Clear search")
                    }
                }
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (empty) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        TransferRoute(RouteState.Setup, accent)
                        Text("Your files, available offline", style = MaterialTheme.typography.titleLarge)
                        Text("Add a folder from your phone to browse, search and edit files offline. You can link it to Google Drive later.", color = MutedText)
                        Button(onClick = onPickFolder) { Text("Add folder") }
                        if (signedOut) TextButton(onClick = onSignIn) { Text("Sign in with Google") }
                    }
                }
            } else if (term.isEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("On this device", style = MaterialTheme.typography.titleMedium)
                            Text(status, color = if (problem) AmberWarn else MutedText,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (signedOut) TextButton(onClick = onSignIn) { Text("Sign in") }
                        else if (active.isNotEmpty()) IconButton(onClick = onSyncAll, enabled = state.canSync && !syncing) {
                            Icon(Icons.Rounded.Sync, "Sync all folders")
                        }
                    }
                    if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else HorizontalDivider(color = Rule)
                }
            }
            state.statusBanner?.let { message ->
                item { Text(message, color = AmberWarn, modifier = Modifier.padding(top = 12.dp)) }
            }
            val release = state.ota.availableRelease
            if (release != null && !state.ota.bannerDismissed) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onOpenOta, modifier = Modifier.weight(1f)) {
                            Text("Update to ${release.versionName}")
                        }
                        IconButton(onClick = onDismissOtaBanner) { Icon(Icons.Rounded.Close, "Dismiss update") }
                    }
                }
            }
            items(visible, key = { it.config.id }) { folder ->
                FolderLine(folder, state.canSync && !syncing,
                    onOpen = { onOpenFolder(folder) },
                    onSync = { onSyncFolder(folder.config.id) },
                    onToggle = {
                        if (folder.config.localOnly) {
                            if (signedOut) onSignIn() else onPair(folder)
                        } else onToggleFolder(folder.config.id, !folder.config.enabled)
                    },
                    onUnlink = { onRequestUnlink(folder) })
            }
            if (term.isNotEmpty() && !empty) {
                val found = results
                item {
                    if (found == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else {
                        if (found.incomplete) Text("Some folders could not be read.", color = AmberWarn)
                        if (found.limited) Text("Showing the first 100 results. Try a more specific name.", color = MutedText)
                        if (visible.isEmpty() && found.matches.isEmpty()) Text("No matches on this device", color = MutedText)
                    }
                }
                items(found?.matches.orEmpty()) { match ->
                    BrowsedItemRow(match.item, onClick = { onMatch(match) },
                        location = listOf(match.folder.name, match.item.relPath.substringBeforeLast('/', ""))
                            .filter { it.isNotBlank() }.joinToString(" / "))
                }
            }
        }
    }
}

@Composable
private fun FolderLine(
    folder: FolderUiItem, canSync: Boolean, onOpen: () -> Unit,
    onSync: () -> Unit, onToggle: () -> Unit, onUnlink: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val config = folder.config
    val busy = config.enabled && folder.syncing
    val error = folder.lastError?.takeIf { config.enabled && it.isNotBlank() }
    val touch = remember { MutableInteractionSource() }
    val tilt = animateFloatAsState(
        if (config.enabled || config.localOnly) 0f else -12f, spring(.54f, 460f), label = "Folder at rest"
    )
    val tint by animateColorAsState(when {
        !config.enabled && !config.localOnly -> SubtleText
        error != null -> CoralErr
        else -> MaterialTheme.colorScheme.primary
    }, label = "Folder color")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).pressFeedback(touch)
                .clickable(interactionSource = touch, indication = LocalIndication.current, onClick = onOpen)
                .padding(vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = tint, strokeWidth = 2.dp)
            else Icon(Icons.Rounded.Folder, null, Modifier.size(28.dp).graphicsLayer { rotationZ = tilt.value }, tint = tint)
            Column {
                Text(config.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val count = if (folder.fileCount == 1) "1 synced item" else "${folder.fileCount} synced items"
                val status = when {
                    !config.enabled -> "Paused"
                    busy -> "Syncing…"
                    folder.fileCount == 0 -> "Linked"
                    else -> count
                }
                Text(if (config.localOnly) "On this device only" else "$status  ·  Drive / ${config.driveFolderName}", style = MaterialTheme.typography.bodyMedium,
                    color = MutedText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (error != null) Text(error, color = CoralErr, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Box {
            IconButton(onClick = { expanded = true }) {
                Icon(Icons.Rounded.MoreVert, "Actions for ${config.name}", tint = MutedText)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                if (!config.localOnly) DropdownMenuItem(text = { Text("Sync now") }, enabled = canSync && config.enabled,
                    leadingIcon = { Icon(Icons.Rounded.Sync, null) },
                    onClick = { expanded = false; onSync() })
                DropdownMenuItem(text = { Text(if (config.localOnly) "Link to Google Drive" else if (config.enabled) "Pause" else "Resume") }, enabled = !busy,
                    leadingIcon = { Icon(if (config.enabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null) },
                    onClick = { expanded = false; onToggle() })
                DropdownMenuItem(text = { Text(if (config.localOnly) "Remove from list" else "Unlink", color = CoralErr) }, enabled = !busy,
                    leadingIcon = { Icon(Icons.Rounded.LinkOff, null, tint = CoralErr) },
                    onClick = { expanded = false; onUnlink() })
            }
        }
    }
    HorizontalDivider(color = Rule)
}

@Composable
private fun ActivityTabContent(events: List<SyncEvent>) {
    var filter by rememberSaveable { mutableStateOf("all") }

    val filtered = remember(events, filter) {
        when (filter) {
            "upload" -> events.filter { it.action == "upload" }
            "download" -> events.filter { it.action == "download" }
            "conflict" -> events.filter { it.action == "conflict" }
            "delete" -> events.filter { it.action == "trash_remote" || it.action == "delete_local" }
            else -> events
        }
    }

    val filters = listOf(
        "all" to "All (${events.size})",
        "upload" to "Uploads",
        "download" to "Downloads",
        "conflict" to "Conflicts",
        "delete" to "Deletes"
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filters) { (key, label) ->
                    FilterChip(
                        selected = filter == key,
                        onClick = { filter = key },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Tangerine.copy(alpha = 0.2f),
                            selectedLabelColor = Tangerine
                        )
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    color = Panel,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Rule),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.History,
                            contentDescription = null,
                            tint = SubtleText,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            "No activity yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = Paper
                        )
                        Text(
                            "File changes will appear here after sync.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedText
                        )
                    }
                }
            }
        } else {
            val date = SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault())
            filtered.groupBy { date.format(Date(it.createdAt * 1000L)) }.forEach { (day, changes) ->
                item(key = day) {
                    Text(day, color = MutedText, fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 14.dp))
                }
                items(changes, key = { it.id }) { ev ->
                    EventRow(ev)
                    HorizontalDivider(color = Rule)
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun EventRow(ev: SyncEvent) {
    val (accent, icon) = when (ev.action) {
        "upload" -> Tangerine to Icons.Rounded.CloudUpload
        "download" -> EmeraldOk to Icons.Rounded.CloudDownload
        "conflict" -> AmberWarn to Icons.Rounded.WarningAmber
        else -> CoralErr to Icons.Rounded.DeleteOutline
    }
    val timeStr = remember(ev.createdAt) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ev.createdAt * 1000L))
    }

    Surface(
        color = CanvasBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(icon, null, Modifier.size(22.dp), tint = accent)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = ev.relPath,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${ev.folderId} · ${ev.detail}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = timeStr,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = SubtleText
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsTabContent(
    state: MainUiState,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onOpenRename: () -> Unit,
    onSetWifiOnly: (Boolean) -> Unit,
    onSetInterval: (Int) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Google Drive Card
        item {
            Surface(
                color = Panel,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Rule),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Google Drive", style = MaterialTheme.typography.titleMedium, color = Paper)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.accountEmail ?: "Not signed in",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (state.isSignedIn) Paper else MutedText
                            )
                            Text(
                                text = if (state.isSignedIn) "Authorized for Google Drive sync" else "Sign in to start syncing",
                                style = MaterialTheme.typography.labelMedium,
                                color = MutedText
                            )
                        }
                        if (state.isSignedIn) {
                            OutlinedButton(
                                onClick = onSignOut,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Rule)
                            ) {
                                Text("Sign out", color = MutedText)
                            }
                        } else {
                            Button(
                                onClick = onSignIn,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Sign In")
                            }
                        }
                    }
                }
            }
        }

        // Preferences Card
        item {
            Surface(
                color = Panel,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Rule),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Preferences", style = MaterialTheme.typography.titleMedium, color = Paper)
                    Spacer(Modifier.height(14.dp))

                    // Device name
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenRename() }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.Smartphone, contentDescription = null, tint = Paper)
                            Column {
                                Text("Device name", style = MaterialTheme.typography.bodyMedium, color = Paper)
                                Text(state.deviceName, style = MaterialTheme.typography.labelMedium, color = MutedText)
                            }
                        }
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = MutedText, modifier = Modifier.size(18.dp))
                    }

                    HorizontalDivider(color = Rule, modifier = Modifier.padding(vertical = 8.dp))

                    // Wi-Fi Only
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = Tangerine)
                            Column {
                                Text("Wi-Fi only", style = MaterialTheme.typography.bodyMedium, color = Paper)
                                Text("Save mobile data for background sync", style = MaterialTheme.typography.labelMedium, color = MutedText)
                            }
                        }
                        Switch(checked = state.wifiOnly, onCheckedChange = onSetWifiOnly)
                    }

                    HorizontalDivider(color = Rule, modifier = Modifier.padding(vertical = 8.dp))

                    // Background sync
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = Tangerine)
                        Column {
                            Text("Background sync", style = MaterialTheme.typography.bodyMedium, color = Paper)
                            Text("Android may delay sync to save power.", style = MaterialTheme.typography.labelMedium, color = MutedText)
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour").forEach { (mins, label) ->
                            FilterChip(
                                selected = state.syncIntervalMinutes == mins,
                                onClick = { onSetInterval(mins) },
                                label = { Text(label) }
                            )
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        HorizontalDivider(color = Rule, modifier = Modifier.padding(vertical = 8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Palette, contentDescription = null, tint = EmeraldOk)
                                Column {
                                    Text("Wallpaper colors", style = MaterialTheme.typography.bodyMedium, color = Paper)
                                    Text("Adapt accent colors to your wallpaper", style = MaterialTheme.typography.labelMedium, color = MutedText)
                                }
                            }
                            Switch(checked = state.useDynamicColor, onCheckedChange = onSetDynamicColor)
                        }
                    }
                }
            }
        }

        // Software Updates (OTA) Card
        item {
            OtaUpdateCard(
                ota = state.ota,
                onCheckUpdates = onCheckUpdates,
                onInstallUpdate = onInstallUpdate
            )
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun OtaUpdateCard(
    ota: OtaUiState,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit
) {
    val release = ota.availableRelease

    Surface(
        color = Panel,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (release != null) Tangerine else Rule),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Tangerine.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = Tangerine
                        )
                    }
                    Column {
                        Text("Miralier updates", style = MaterialTheme.typography.titleMedium, color = Paper)
                        Text(
                            "Version ${ota.currentVersion}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MutedText
                        )
                    }
                }

                IconButton(
                    onClick = onCheckUpdates,
                    enabled = !ota.checking && !ota.downloading
                ) {
                    if (ota.checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = Tangerine
                        )
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Check for updates", tint = Tangerine)
                    }
                }
            }

            if (!ota.statusMessage.isNullOrBlank()) {
                Text(
                    text = ota.statusMessage,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (release != null) EmeraldOk else MutedText
                )
            }

            if (release != null) {
                Surface(
                    color = Raised,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Rule),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val sizeMb = if (release.apkSizeBytes > 0) {
                            String.format(Locale.US, " · %.1f MB", release.apkSizeBytes / (1024.0 * 1024.0))
                        } else ""
                        Text(
                            text = "${release.title}$sizeMb",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Paper
                        )
                        if (release.releaseNotes.isNotBlank()) {
                            Text(
                                text = release.releaseNotes,
                                style = MaterialTheme.typography.labelMedium,
                                color = MutedText,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (ota.downloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { ota.downloadProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50)),
                            color = Tangerine,
                            trackColor = Raised,
                            strokeCap = StrokeCap.Round
                        )
                        Text(
                            text = "Downloading… ${(ota.downloadProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = Tangerine
                        )
                    }
                } else {
                    Button(
                        onClick = onInstallUpdate,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Tangerine,
                            contentColor = CanvasBg
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (ota.downloadedApk != null) "Install v${release.versionName}" else "Download & Install v${release.versionName}",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onCheckUpdates,
                    enabled = !ota.checking,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Rule),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (ota.checking) "Checking…" else "Check for Updates",
                        color = Tangerine
                    )
                }
            }
        }
    }
}
