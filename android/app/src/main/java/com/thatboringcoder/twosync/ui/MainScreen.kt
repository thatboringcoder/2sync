package com.thatboringcoder.twosync.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thatboringcoder.twosync.data.SyncEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onLaunchGoogleSignIn: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    var pendingTreeUri by remember { mutableStateOf<Uri?>(null) }
    var customDriveName by remember { mutableStateOf("") }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            pendingTreeUri = uri
            customDriveName = ""
        }
    }

    val GeminiGradient = Brush.linearGradient(
        colors = listOf(
            Color(0xFF4F8CFF),
            Color(0xFF9B72CB),
            Color(0xFFD96570)
        )
    )

    Scaffold(
        containerColor = ObsidianBg,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { folderPickerLauncher.launch(null) },
                containerColor = GeminiBlue,
                contentColor = Color(0xFF06152D),
                shape = RoundedCornerShape(20.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Link Folder", fontWeight = FontWeight.SemiBold)
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(GeminiGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "2S",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp
                            )
                        }
                        Column {
                            Text(
                                text = "2sync",
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color.White
                            )
                            Text(
                                text = "Linux ↔ Android · Zero-Copy Sync",
                                style = MaterialTheme.typography.labelMedium,
                                color = MutedText
                            )
                        }
                    }

                    // Device pill
                    Surface(
                        color = ObsidianSurfaceHigh,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, ObsidianBorder)
                    ) {
                        Text(
                            text = state.deviceName,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = GeminiBlue
                        )
                    }
                }
            }

            // Hero Status / Google Drive Connection Card
            item {
                HeroConnectionCard(
                    state = state,
                    gradient = GeminiGradient,
                    onSignIn = onLaunchGoogleSignIn,
                    onSignOut = { viewModel.signOut() },
                    onSyncAll = { viewModel.syncAllNow() }
                )
            }

            // Optional Wi-Fi only & settings strip
            item {
                Surface(
                    color = ObsidianSurface,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Wifi,
                                contentDescription = null,
                                tint = GeminiViolet
                            )
                            Column {
                                Text(
                                    "Background Sync on Wi-Fi Only",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Auto-syncs every 15m in the background",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MutedText
                                )
                            }
                        }
                        Switch(
                            checked = state.wifiOnly,
                            onCheckedChange = { viewModel.setWifiOnly(it) }
                        )
                    }
                }
            }

            // Synced Folders Section Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "In-Place Synced Folders",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "${state.folders.size} linked",
                        style = MaterialTheme.typography.labelMedium,
                        color = MutedText
                    )
                }
            }

            if (state.folders.isEmpty()) {
                item {
                    EmptyFoldersCard(onPickFolder = { folderPickerLauncher.launch(null) })
                }
            } else {
                items(state.folders, key = { it.config.id }) { item ->
                    FolderCard(
                        item = item,
                        onSync = { viewModel.syncSingleFolder(item.config.id) },
                        onToggle = { viewModel.toggleFolder(item.config.id, !item.config.enabled) },
                        onRemove = { viewModel.removeFolder(item.config.id) }
                    )
                }
            }

            // Recent Activity Section
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Activity Stream",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (state.recentEvents.isEmpty()) {
                item {
                    Surface(
                        color = ObsidianSurface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No sync events yet. Link a folder or tap Sync Now.",
                            modifier = Modifier.padding(18.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedText
                        )
                    }
                }
            } else {
                items(state.recentEvents.take(25), key = { it.id }) { ev ->
                    EventRowCard(ev)
                }
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    // Modal to map a newly picked Android folder to a Linux/Drive folder name
    if (pendingTreeUri != null) {
        AlertDialog(
            onDismissRequest = { pendingTreeUri = null },
            containerColor = ObsidianSurfaceHigh,
            title = {
                Text("Link to Google Drive Folder", style = MaterialTheme.typography.titleMedium)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Pick which subfolder inside My Drive/2sync/ this Android folder should sync with. " +
                            "To pair with a folder from your Linux PC, tap its name below or leave blank to use the folder's own name.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedText
                    )
                    if (state.remoteFolders.isNotEmpty()) {
                        Text(
                            "Existing folders on your Google Drive:",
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
                    }
                ) {
                    Text("Start Syncing")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingTreeUri = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun HeroConnectionCard(
    state: MainUiState,
    gradient: Brush,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onSyncAll: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "syncSpin")
    val angle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spinAngle"
    )

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, ObsidianBorder),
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(
                                if (state.isSignedIn) EmeraldOk.copy(alpha = 0.14f)
                                else AmberWarn.copy(alpha = 0.14f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (state.isSignedIn) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                            contentDescription = null,
                            tint = if (state.isSignedIn) EmeraldOk else AmberWarn
                        )
                    }
                    Column {
                        Text(
                            text = if (state.isSignedIn) "Connected to Google Drive" else "Connect Google Drive",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = state.accountEmail ?: "Sign in with the same Google account as your Linux PC",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedText
                        )
                    }
                }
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
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GeminiBlue,
                        contentColor = Color(0xFF06152D)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Sign in with Google", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onSyncAll,
                        enabled = !state.isSyncingAll,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GeminiBlue,
                            contentColor = Color(0xFF06152D)
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Sync,
                            contentDescription = null,
                            modifier = Modifier
                                .size(18.dp)
                                .rotate(if (state.isSyncingAll) angle else 0f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (state.isSyncingAll) "Syncing…" else "Sync All Now",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OutlinedButton(
                        onClick = onSignOut,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ObsidianBorder)
                    ) {
                        Text("Switch Account", color = MutedText)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyFoldersCard(onPickFolder: () -> Unit) {
    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPickFolder() }
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(GeminiBlue.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Folder, contentDescription = null, tint = GeminiBlue)
            }
            Text("No folders linked yet", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tap \"Link Folder\" to pick any existing folder on your phone. " +
                    "Files stay right where they are — zero duplicate storage.",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedText
            )
        }
    }
}

@Composable
private fun FolderCard(
    item: FolderUiItem,
    onSync: () -> Unit,
    onToggle: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = if (item.config.enabled) GeminiBlue else MutedText
                    )
                    Column {
                        Text(
                            text = item.config.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Drive: 2sync/${item.config.driveFolderName} · ${item.fileCount} files",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = MutedText
                        )
                    }
                }

                // Status badge
                val statusLabel = when {
                    !item.config.enabled -> "Paused"
                    item.syncing -> "Syncing…"
                    else -> "Active"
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
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (!item.lastError.isNullOrBlank()) {
                Text(
                    text = item.lastError,
                    color = CoralErr,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = onSync,
                    enabled = item.config.enabled && !item.syncing,
                    label = { Text("Sync") },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onToggle) {
                    Icon(
                        imageVector = if (item.config.enabled) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (item.config.enabled) "Pause" else "Resume",
                        tint = MutedText
                    )
                }
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Unlink folder",
                        tint = CoralErr
                    )
                }
            }
        }
    }
}

@Composable
private fun EventRowCard(ev: SyncEvent) {
    val badgeColor = when (ev.action) {
        "upload" -> GeminiBlue
        "download" -> EmeraldOk
        "conflict" -> AmberWarn
        else -> CoralErr
    }
    val timeStr = remember(ev.createdAt) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ev.createdAt * 1000L))
    }

    Surface(
        color = ObsidianSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    color = badgeColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = ev.action.uppercase(),
                        color = badgeColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                Column {
                    Text(
                        text = ev.relPath,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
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
                style = MaterialTheme.typography.labelMedium,
                color = MutedText
            )
        }
    }
}
