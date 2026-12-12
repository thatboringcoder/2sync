package com.thatboringcoder.twosync.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thatboringcoder.twosync.sync.BrowsedItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FolderBrowserScreen(
    browser: BrowserUiState,
    isFolderSyncing: Boolean,
    canSync: Boolean,
    onNavigateUp: () -> Unit,
    onOpenItem: (BrowsedItem) -> Unit,
    onOpenExternally: () -> Unit,
    onUpdateText: (String) -> Unit,
    onSaveAndSync: () -> Unit,
    onCloseEditor: () -> Unit,
    onCreateFile: (String) -> Unit,
    onDeleteItem: (BrowsedItem) -> Unit,
    onSyncFolder: () -> Unit
) {
    var showNewFileDialog by remember { mutableStateOf(false) }
    var itemToDelete by remember { mutableStateOf<BrowsedItem?>(null) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    val handleBack = {
        if (browser.editingFile != null && browser.editorDirty) {
            showDiscardDialog = true
        } else {
            onNavigateUp()
        }
    }

    BackHandler { handleBack() }

    val editing = browser.editingFile
    if (editing != null) {
        FileEditorScreen(
            file = editing,
            text = browser.editorText,
            dirty = browser.editorDirty,
            saving = browser.saving,
            syncing = isFolderSyncing,
            canSync = canSync,
            feedback = browser.feedbackMessage,
            error = browser.error,
            onBack = handleBack,
            onTextChange = onUpdateText,
            onSaveAndSync = onSaveAndSync,
            onOpenExternally = onOpenExternally
        )
    } else {
        DirectoryListScreen(
            browser = browser,
            isFolderSyncing = isFolderSyncing,
            canSync = canSync,
            onBack = handleBack,
            onOpenItem = onOpenItem,
            onRequestNewFile = { showNewFileDialog = true },
            onRequestDelete = { itemToDelete = it },
            onSyncFolder = onSyncFolder
        )
    }

    // Create New Note / File Dialog
    if (showNewFileDialog) {
        var draftName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            containerColor = Raised,
            shape = RoundedCornerShape(24.dp),
            title = { Text("New Note or File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Creates a file right inside this synced folder (defaults to .md if no extension is given).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedText
                    )
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        label = { Text("File name") },
                        placeholder = { Text("e.g. ideas.md or todo.txt") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (draftName.isNotBlank()) {
                            onCreateFile(draftName.trim())
                            showNewFileDialog = false
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Create & Edit")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFileDialog = false }) {
                    Text("Cancel", color = MutedText)
                }
            }
        )
    }

    // Delete File Confirmation Dialog
    val del = itemToDelete
    if (del != null) {
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            containerColor = Raised,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete \"${del.name}\"?") },
            text = {
                Text(
                    "This deletes the file on your phone and moves the synced copy to Google Drive Trash (recoverable from Drive Trash).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedText
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteItem(del)
                        itemToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CoralErr,
                        contentColor = Color(0xFF1F0609)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Delete", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToDelete = null }) {
                    Text("Cancel", color = MutedText)
                }
            }
        )
    }

    // Unsaved Changes Dialog
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = Raised,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Unsaved changes") },
            text = {
                Text(
                    "Save your edits and sync them to Google Drive before leaving?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedText
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        onSaveAndSync()
                        onCloseEditor()
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save & Sync")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onCloseEditor()
                    }
                ) {
                    Text("Discard", color = CoralErr)
                }
            }
        )
    }
}

@Composable
private fun DirectoryListScreen(
    browser: BrowserUiState,
    isFolderSyncing: Boolean,
    canSync: Boolean,
    onBack: () -> Unit,
    onOpenItem: (BrowsedItem) -> Unit,
    onRequestNewFile: () -> Unit,
    onRequestDelete: (BrowsedItem) -> Unit,
    onSyncFolder: () -> Unit
) {
    val folder = browser.folder ?: return

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasBg)
            .arrive(browser.currentSubPath)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Explorer Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Paper
                    )
                }
                Column(modifier = Modifier.padding(start = 4.dp)) {
                    Text(
                        text = folder.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontSize = 18.sp,
                        color = Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (browser.currentSubPath.isBlank()) {
                            "2sync/${folder.driveFolderName}"
                        } else {
                            "2sync/${folder.driveFolderName}/${browser.currentSubPath}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onRequestNewFile) {
                    Icon(Icons.Rounded.NoteAdd, contentDescription = "New File", tint = Tangerine)
                }
                IconButton(onClick = onSyncFolder, enabled = canSync && !isFolderSyncing) {
                    Icon(
                        Icons.Rounded.Sync,
                        contentDescription = "Sync folder",
                        tint = if (canSync) Tangerine else SubtleText
                    )
                }
            }
        }

        AnimatedVisibility(visible = browser.loading || isFolderSyncing) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                color = Tangerine,
                trackColor = Panel
            )
        }

        HorizontalDivider(color = Rule)

        if (!browser.error.isNullOrBlank()) {
            Surface(
                color = CoralErr.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = browser.error,
                    color = CoralErr,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else if (!browser.feedbackMessage.isNullOrBlank()) {
            Surface(
                color = EmeraldOk.copy(alpha = 0.12f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = browser.feedbackMessage,
                    color = EmeraldOk,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (!browser.loading && browser.items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = SubtleText,
                        modifier = Modifier.size(44.dp)
                    )
                    Text("This folder is empty", style = MaterialTheme.typography.titleMedium, color = Paper)
                    Text(
                        "Create a file here or sync with your computer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedText
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                items(browser.items, key = { it.uriString }) { item ->
                    BrowsedItemRow(
                        item = item,
                        onClick = { onOpenItem(item) },
                        onDelete = { onRequestDelete(item) }
                    )
                    HorizontalDivider(color = Rule)
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun BrowsedItemRow(
    item: BrowsedItem,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val touch = remember { MutableInteractionSource() }
    val (icon, tint) = iconForItem(item)
    val dateStr = remember(item.lastModifiedMs) {
        if (item.lastModifiedMs > 0L) {
            SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()).format(Date(item.lastModifiedMs))
        } else ""
    }

    Surface(
        color = CanvasBg,
        modifier = Modifier
            .fillMaxWidth()
            .pressFeedback(touch)
            .clickable(interactionSource = touch, indication = LocalIndication.current, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier.size(36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = if (item.isDir) {
                        "Folder"
                    } else {
                        val actionHint = if (item.isEditableText) "Edit in-app" else "Open"
                        "${formatBytes(item.sizeBytes)} · $dateStr · $actionHint"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (item.isDir) {
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = SubtleText)
            } else {
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete file",
                        tint = SubtleText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FileEditorScreen(
    file: BrowsedItem,
    text: String,
    dirty: Boolean,
    saving: Boolean,
    syncing: Boolean,
    canSync: Boolean,
    feedback: String?,
    error: String?,
    onBack: () -> Unit,
    onTextChange: (String) -> Unit,
    onSaveAndSync: () -> Unit,
    onOpenExternally: () -> Unit
) {
    val lineCount = remember(text) { if (text.isEmpty()) 1 else text.count { it == '\n' } + 1 }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasBg)
            .arrive(file.uriString)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Editor Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Paper
                    )
                }
                Column(modifier = Modifier.padding(start = 2.dp)) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = Paper,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            saving -> "Saving…"
                            syncing -> "Syncing to Drive…"
                            dirty -> "Unsaved changes"
                            !feedback.isNullOrBlank() -> feedback
                            !canSync -> "Local only"
                            else -> "No unsaved changes"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            dirty -> AmberWarn
                            syncing -> Tangerine
                            else -> EmeraldOk
                        }
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onOpenExternally) {
                    Icon(
                        Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Open in external app",
                        tint = MutedText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Button(
                    onClick = onSaveAndSync,
                    enabled = !saving && !syncing && (dirty || canSync),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (dirty) Tangerine else Raised,
                        contentColor = if (dirty) CanvasBg else Tangerine
                    )
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = CanvasBg
                        )
                    } else {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (canSync) "Save & sync" else "Save", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
            }
        }

        AnimatedVisibility(visible = saving || syncing) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                color = Tangerine,
                trackColor = Panel
            )
        }

        HorizontalDivider(color = Rule)

        if (!error.isNullOrBlank()) {
            Surface(
                color = CoralErr.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = error,
                    color = CoralErr,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        // Full-height distraction-free dark editor
        val isCode = remember(file.name) {
            val ext = file.name.substringAfterLast('.', "").lowercase()
            ext in setOf("json", "yaml", "yml", "kt", "go", "py", "js", "ts", "sh", "xml", "html", "css", "toml", "sql")
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            if (text.isEmpty()) {
                Text(
                    text = "Start typing… Tap \"Save & Sync\" when done to update your Linux PC.",
                    style = TextStyle(
                        color = SubtleText,
                        fontSize = 15.sp,
                        lineHeight = 23.sp
                    )
                )
            }
            BasicTextField(
                value = text,
                onValueChange = onTextChange,
                textStyle = TextStyle(
                    color = Paper,
                    fontSize = if (isCode) 13.5.sp else 15.5.sp,
                    lineHeight = if (isCode) 21.sp else 24.sp,
                    fontFamily = if (isCode) FontFamily.Monospace else FontFamily.Default
                ),
                cursorBrush = SolidColor(Tangerine),
                modifier = Modifier.fillMaxSize()
            )
        }

        // Subtle Footer Bar
        HorizontalDivider(color = Rule)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Panel)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "$lineCount lines · ${text.length} chars",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = SubtleText
            )
            Text(
                text = "UTF-8 · In-Place Sync",
                style = MaterialTheme.typography.labelSmall,
                color = SubtleText
            )
        }
    }
}

private fun iconForItem(item: BrowsedItem): Pair<ImageVector, Color> {
    if (item.isDir) return Icons.Rounded.Folder to Tangerine
    val ext = item.name.substringAfterLast('.', "").lowercase()
    return when {
        ext in setOf("md", "markdown", "txt", "org", "log") -> Icons.Rounded.Description to Paper
        ext in setOf("json", "yaml", "yml", "kt", "go", "py", "js", "ts", "sh", "xml", "html", "css", "toml") ->
            Icons.Rounded.Code to Tangerine
        ext == "pdf" -> Icons.Rounded.PictureAsPdf to CoralErr
        ext in setOf("png", "jpg", "jpeg", "webp", "gif", "heic") -> Icons.Rounded.Image to EmeraldOk
        ext in setOf("mp4", "mkv", "webm", "mov") -> Icons.Rounded.VideoFile to AmberWarn
        ext in setOf("mp3", "wav", "ogg", "flac", "m4a") -> Icons.Rounded.AudioFile to CoralErr
        else -> Icons.Rounded.InsertDriveFile to MutedText
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}
