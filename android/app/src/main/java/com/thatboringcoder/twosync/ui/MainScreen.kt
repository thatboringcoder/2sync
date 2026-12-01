package com.thatboringcoder.twosync.ui

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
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
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thatboringcoder.twosync.R
import com.thatboringcoder.twosync.data.SyncEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class NavTab(val label: String, val icon: ImageVector) {
    SYNC("Sync", Icons.Rounded.CloudSync),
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
    var selectedTab by remember { mutableIntStateOf(0) }
    var pendingTreeUri by remember { mutableStateOf<Uri?>(null) }
    var customDriveName by remember { mutableStateOf("") }
    var folderToUnlink by remember { mutableStateOf<FolderUiItem?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            pendingTreeUri = uri
            customDriveName = ""
        }
    }

    val hasOtaUpdate = state.ota.availableRelease != null

    // Full-screen in-app File Explorer & Editor when a folder is opened
    val activeBrowserFolder = state.browser.folder
    if (activeBrowserFolder != null) {
        val isFolderSyncing = state.isSyncingAll ||
            state.folders.any { it.config.id == activeBrowserFolder.id && it.syncing }
        FolderBrowserScreen(
            browser = state.browser,
            isFolderSyncing = isFolderSyncing,
            onNavigateUp = { viewModel.navigateUpInBrowser() },
            onOpenItem = { viewModel.openBrowsedItem(it) },
            onOpenExternally = { viewModel.openEditingFileExternally() },
            onUpdateText = { viewModel.updateEditorText(it) },
            onSaveAndSync = { viewModel.saveEditorAndSync() },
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
            .background(ObsidianBg)
    ) {
        // Subtle Gemini-style ambient top aurora glow
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF4F8CFF).copy(alpha = 0.16f),
                            Color(0xFF9B72CB).copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(320f, 60f),
                        radius = 780f
                    )
                )
        )

        Scaffold(
            containerColor = Color.Transparent,
            floatingActionButton = {
                AnimatedVisibility(
                    visible = selectedTab == 0,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    ExtendedFloatingActionButton(
                        onClick = { folderPickerLauncher.launch(null) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Link Folder", fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            bottomBar = {
                Column(modifier = Modifier.background(ObsidianSurface.copy(alpha = 0.96f))) {
                    HorizontalDivider(color = ObsidianBorderSubtle, thickness = 1.dp)
                    NavigationBar(
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp,
                        modifier = Modifier.navigationBarsPadding()
                    ) {
                        NavTab.entries.forEachIndexed { idx, tab ->
                            val selected = selectedTab == idx
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTab = idx },
                                icon = {
                                    if (tab == NavTab.SETTINGS && hasOtaUpdate) {
                                        BadgedBox(
                                            badge = {
                                                Badge(containerColor = GeminiViolet)
                                            }
                                        ) {
                                            Icon(tab.icon, contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(tab.icon, contentDescription = tab.label)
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
                    .statusBarsPadding()
            ) {
                TopBrandBar(
                    state = state,
                    onTapUpdateBadge = { selectedTab = NavTab.SETTINGS.ordinal }
                )

                Crossfade(
                    targetState = NavTab.entries[selectedTab],
                    label = "tabCrossfade",
                    modifier = Modifier.weight(1f)
                ) { tab ->
                    when (tab) {
                        NavTab.SYNC -> SyncTabContent(
                            state = state,
                            onSignIn = onLaunchGoogleSignIn,
                            onSyncAll = { viewModel.syncAllNow() },
                            onPickFolder = { folderPickerLauncher.launch(null) },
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

    // Link Folder Dialog
    if (pendingTreeUri != null) {
        AlertDialog(
            onDismissRequest = { pendingTreeUri = null },
            containerColor = ObsidianSurfaceHigh,
            shape = RoundedCornerShape(26.dp),
            title = {
                Text("Pair with Google Drive", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Choose which subfolder inside My Drive/2sync/ to pair with this phone folder. " +
                            "Your files stay right in place with zero duplicate storage.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedText
                    )
                    if (state.remoteFolders.isNotEmpty()) {
                        Text(
                            "Existing folders from your Linux PC:",
                            style = MaterialTheme.typography.labelMedium,
                            color = GeminiBlue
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
                        label = { Text("Drive subfolder under 2sync/") },
                        placeholder = { Text("e.g. notes, documents, photos") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val uri = pendingTreeUri
                        pendingTreeUri = null
                        if (uri != null) {
                            viewModel.addFolderFromTreeUri(uri, customDriveName.trim())
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Start Syncing")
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
            containerColor = ObsidianSurfaceHigh,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Unlink \"${unlinkTarget.config.name}\"?") },
            text = {
                Text(
                    "2sync will stop syncing this folder. None of your files on your phone or Google Drive will be deleted.",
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
                    Text("Unlink", fontWeight = FontWeight.SemiBold)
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
            containerColor = ObsidianSurfaceHigh,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Device Name") },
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
private fun TopBrandBar(
    state: MainUiState,
    onTapUpdateBadge: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Brand icon matching adaptive launcher icon
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(ObsidianSurfaceHigh)
                    .border(1.dp, AuroraBorderGradient, RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                    contentDescription = "2sync icon",
                    modifier = Modifier.size(44.dp)
                )
            }
            Column {
                Text(
                    text = "2sync",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
                Text(
                    text = "Linux ↔ Android · In-Place Drive Sync",
                    style = MaterialTheme.typography.labelMedium,
                    color = MutedText
                )
            }
        }

        if (state.ota.availableRelease != null) {
            Surface(
                color = GeminiViolet.copy(alpha = 0.16f),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, GeminiViolet.copy(alpha = 0.45f)),
                modifier = Modifier.clickable { onTapUpdateBadge() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = GeminiViolet,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "v${state.ota.availableRelease.versionName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = GeminiViolet
                    )
                }
            }
        } else {
            Surface(
                color = ObsidianSurfaceHigh,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (state.isSignedIn) EmeraldOk else AmberWarn)
                    )
                    Text(
                        text = state.deviceName,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFD6DEEE)
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncTabContent(
    state: MainUiState,
    onSignIn: () -> Unit,
    onSyncAll: () -> Unit,
    onPickFolder: () -> Unit,
    onOpenFolder: (FolderUiItem) -> Unit,
    onSyncFolder: (String) -> Unit,
    onToggleFolder: (String, Boolean) -> Unit,
    onRequestUnlink: (FolderUiItem) -> Unit,
    onOpenOta: () -> Unit,
    onDismissOtaBanner: () -> Unit
) {
    val totalFiles = remember(state.folders) { state.folders.sumOf { it.fileCount } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Dismissible OTA Update Banner
        val release = state.ota.availableRelease
        if (release != null && !state.ota.bannerDismissed) {
            item {
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn() + slideInVertically()
                ) {
                    Surface(
                        color = ObsidianSurfaceHigh,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, AuroraBorderGradient),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenOta() }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(GeminiViolet.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.SystemUpdate,
                                        contentDescription = null,
                                        tint = GeminiViolet,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        "Update available · v${release.versionName}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontSize = 14.sp,
                                        color = Color.White
                                    )
                                    Text(
                                        "Tap to view changelog & install over the air",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MutedText
                                    )
                                }
                            }
                            IconButton(
                                onClick = onDismissOtaBanner,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Dismiss",
                                    tint = MutedText,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Hero Dashboard Card
        item {
            HeroDashboardCard(
                state = state,
                totalFiles = totalFiles,
                onSignIn = onSignIn,
                onSyncAll = onSyncAll
            )
        }

        // Folders Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Synced Folders",
                    style = MaterialTheme.typography.titleLarge,
                    fontSize = 18.sp
                )
                Text(
                    text = "${state.folders.size} active",
                    style = MaterialTheme.typography.labelMedium,
                    color = MutedText
                )
            }
        }

        if (state.folders.isEmpty()) {
            item {
                EmptyFoldersCard(onPickFolder = onPickFolder)
            }
        } else {
            itemsIndexed(state.folders, key = { _, it -> it.config.id }) { idx, item ->
                FolderCard(
                    item = item,
                    accentIndex = idx,
                    onOpen = { onOpenFolder(item) },
                    onSync = { onSyncFolder(item.config.id) },
                    onToggle = { onToggleFolder(item.config.id, !item.config.enabled) },
                    onRemove = { onRequestUnlink(item) }
                )
            }
        }

        item { Spacer(Modifier.height(84.dp)) }
    }
}

@Composable
private fun HeroDashboardCard(
    state: MainUiState,
    totalFiles: Int,
    onSignIn: () -> Unit,
    onSyncAll: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "heroAnim")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "syncRotation"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    val anySyncing = state.isSyncingAll || state.folders.any { it.syncing }

    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(26.dp),
        border = BorderStroke(1.dp, if (state.isSignedIn) AuroraBorderGradient else Brush.linearGradient(listOf(ObsidianBorder, ObsidianBorder))),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val initials = state.accountEmail?.firstOrNull()?.uppercaseChar()?.toString() ?: "G"
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                if (state.isSignedIn) ObsidianSurfaceHigh
                                else AmberWarn.copy(alpha = 0.14f)
                            )
                            .border(
                                width = 1.5.dp,
                                brush = if (state.isSignedIn) AuroraGradient
                                else Brush.linearGradient(listOf(AmberWarn, AmberWarn)),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (state.isSignedIn) {
                            Text(
                                text = initials,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = Color.White
                            )
                        } else {
                            Icon(
                                Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = AmberWarn,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = when {
                                    !state.isSignedIn -> "Connect Google Drive"
                                    anySyncing -> "Syncing with Drive…"
                                    else -> "Drive Connected"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                            if (state.isSignedIn) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            (if (anySyncing) GeminiViolet else EmeraldOk)
                                                .copy(alpha = if (anySyncing) pulseAlpha else 1f)
                                        )
                                )
                            }
                        }
                        Text(
                            text = state.accountEmail ?: "Sign in with the same Google account as Linux",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 3-Column Metrics Strip
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    label = "Folders",
                    value = state.folders.size.toString(),
                    accent = GeminiCyan,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Files",
                    value = totalFiles.toString(),
                    accent = GeminiBlue,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Events",
                    value = state.recentEvents.size.toString(),
                    accent = GeminiViolet,
                    modifier = Modifier.weight(1f)
                )
            }

            AnimatedVisibility(visible = state.statusBanner != null) {
                Text(
                    text = state.statusBanner.orEmpty(),
                    color = AmberWarn,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }

            Spacer(Modifier.height(16.dp))

            if (!state.isSignedIn) {
                Button(
                    onClick = onSignIn,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sign in with Google", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            } else {
                Button(
                    onClick = onSyncAll,
                    enabled = !anySyncing,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = ObsidianSurfaceHigh,
                        disabledContentColor = GeminiBlue
                    ),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        modifier = Modifier
                            .size(19.dp)
                            .rotate(if (anySyncing) spinAngle else 0f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (anySyncing) "Syncing Folders…" else "Sync All Now",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                }

                AnimatedVisibility(visible = anySyncing) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(50)),
                        color = GeminiViolet,
                        trackColor = ObsidianSurfaceHigh,
                        strokeCap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ObsidianSurfaceHigh,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, ObsidianBorderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MutedText
            )
        }
    }
}

@Composable
private fun EmptyFoldersCard(onPickFolder: () -> Unit) {
    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPickFolder() }
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(GeminiBlue.copy(alpha = 0.14f))
                    .border(1.dp, GeminiBlue.copy(alpha = 0.3f), RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = GeminiBlue,
                    modifier = Modifier.size(28.dp)
                )
            }
            Text("No folders linked yet", style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(
                "Tap \"Link Folder\" to pick any folder on your phone and pair it directly with your Linux PC via Google Drive — zero duplicate storage.",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedText
            )
        }
    }
}

@Composable
private fun FolderCard(
    item: FolderUiItem,
    accentIndex: Int,
    onOpen: () -> Unit,
    onSync: () -> Unit,
    onToggle: () -> Unit,
    onRemove: () -> Unit
) {
    val palette = listOf(GeminiBlue, GeminiViolet, GeminiCyan, EmeraldOk)
    val folderAccent = if (item.config.enabled) palette[accentIndex % palette.size] else MutedText

    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, if (item.syncing) folderAccent.copy(alpha = 0.45f) else ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() }
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(folderAccent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = folderAccent,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = item.config.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                color = ObsidianSurfaceHigh,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "2sync/${item.config.driveFolderName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MutedText,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = "· ${item.fileCount} files",
                                style = MaterialTheme.typography.labelMedium,
                                color = SubtleText
                            )
                        }
                    }
                }

                val statusLabel = when {
                    !item.config.enabled -> "Paused"
                    item.syncing -> "Syncing"
                    else -> "Ready"
                }
                val statusColor = when {
                    !item.config.enabled -> MutedText
                    item.syncing -> GeminiViolet
                    else -> EmeraldOk
                }
                Surface(
                    color = statusColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = statusLabel,
                        color = statusColor,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            AnimatedVisibility(visible = item.syncing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(50)),
                    color = folderAccent,
                    trackColor = ObsidianSurfaceHigh
                )
            }

            if (!item.lastError.isNullOrBlank()) {
                Surface(
                    color = CoralErr.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    Text(
                        text = item.lastError,
                        color = CoralErr,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = ObsidianBorderSubtle, thickness = 1.dp)
            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onOpen,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Open Files",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    TextButton(
                        onClick = onSync,
                        enabled = item.config.enabled && !item.syncing,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = if (item.config.enabled) folderAccent else SubtleText,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "Sync",
                            color = if (item.config.enabled) folderAccent else SubtleText,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggle, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (item.config.enabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (item.config.enabled) "Pause" else "Resume",
                            tint = MutedText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Unlink folder",
                            tint = CoralErr.copy(alpha = 0.85f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityTabContent(events: List<SyncEvent>) {
    var filter by remember { mutableStateOf("all") }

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
                            selectedContainerColor = GeminiBlue.copy(alpha = 0.2f),
                            selectedLabelColor = GeminiBlue
                        )
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    color = ObsidianSurface,
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, ObsidianBorder),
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
                            color = Color.White
                        )
                        Text(
                            "Uploads, downloads, and conflict resolutions will stream here in real time.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedText
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { ev ->
                EventRowCard(ev)
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun EventRowCard(ev: SyncEvent) {
    val (accent, icon) = when (ev.action) {
        "upload" -> GeminiBlue to Icons.Rounded.CloudUpload
        "download" -> EmeraldOk to Icons.Rounded.CloudDownload
        "conflict" -> AmberWarn to Icons.Rounded.WarningAmber
        else -> CoralErr to Icons.Rounded.DeleteOutline
    }
    val timeStr = remember(ev.createdAt) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ev.createdAt * 1000L))
    }

    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, ObsidianBorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = ev.relPath,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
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
        // Software Updates (OTA) Card
        item {
            OtaUpdateCard(
                ota = state.ota,
                onCheckUpdates = onCheckUpdates,
                onInstallUpdate = onInstallUpdate
            )
        }

        // Google Account Card
        item {
            Surface(
                color = ObsidianSurface,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Google Account", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.accountEmail ?: "Not signed in",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (state.isSignedIn) Color.White else MutedText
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
                                border = BorderStroke(1.dp, ObsidianBorder)
                            ) {
                                Text("Switch", color = MutedText)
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
                color = ObsidianSurface,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Sync & Appearance", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Spacer(Modifier.height(14.dp))

                    // Device Name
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
                            Icon(Icons.Rounded.Smartphone, contentDescription = null, tint = GeminiCyan)
                            Column {
                                Text("Device Name", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                Text(state.deviceName, style = MaterialTheme.typography.labelMedium, color = MutedText)
                            }
                        }
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = MutedText, modifier = Modifier.size(18.dp))
                    }

                    HorizontalDivider(color = ObsidianBorderSubtle, modifier = Modifier.padding(vertical = 8.dp))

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
                            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = GeminiViolet)
                            Column {
                                Text("Sync on Wi-Fi Only", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                Text("Save mobile data for background sync", style = MaterialTheme.typography.labelMedium, color = MutedText)
                            }
                        }
                        Switch(checked = state.wifiOnly, onCheckedChange = onSetWifiOnly)
                    }

                    HorizontalDivider(color = ObsidianBorderSubtle, modifier = Modifier.padding(vertical = 8.dp))

                    // Background Sync Interval
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = GeminiBlue)
                        Column {
                            Text("Background Sync Interval", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                            Text("Automatic periodic sync via WorkManager", style = MaterialTheme.typography.labelMedium, color = MutedText)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour").forEach { (mins, label) ->
                            FilterChip(
                                selected = state.syncIntervalMinutes == mins,
                                onClick = { onSetInterval(mins) },
                                label = { Text(label) }
                            )
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        HorizontalDivider(color = ObsidianBorderSubtle, modifier = Modifier.padding(vertical = 8.dp))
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
                                    Text("Material You Wallpaper Tint", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                    Text("Adapt accent colors to your wallpaper", style = MaterialTheme.typography.labelMedium, color = MutedText)
                                }
                            }
                            Switch(checked = state.useDynamicColor, onCheckedChange = onSetDynamicColor)
                        }
                    }
                }
            }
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
        color = ObsidianSurface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            1.dp,
            if (release != null) AuroraBorderGradient else Brush.linearGradient(listOf(ObsidianBorder, ObsidianBorder))
        ),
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(GeminiViolet.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = GeminiViolet
                        )
                    }
                    Column {
                        Text("App Updates (OTA)", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text(
                            "Installed: v${ota.currentVersion} · GitHub Releases",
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
                            color = GeminiBlue
                        )
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Check for updates", tint = GeminiBlue)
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
                    color = ObsidianSurfaceHigh,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ObsidianBorderSubtle),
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
                            color = Color.White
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
                            color = GeminiViolet,
                            trackColor = ObsidianSurfaceHigh,
                            strokeCap = StrokeCap.Round
                        )
                        Text(
                            text = "Downloading… ${(ota.downloadProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = GeminiViolet
                        )
                    }
                } else {
                    Button(
                        onClick = onInstallUpdate,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GeminiViolet,
                            contentColor = Color(0xFF1D0A33)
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
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (ota.checking) "Checking…" else "Check for Updates",
                        color = GeminiBlue
                    )
                }
            }
        }
    }
}
