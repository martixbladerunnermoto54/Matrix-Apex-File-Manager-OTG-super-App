package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.FileEntry
import com.example.data.SortOption
import com.example.data.StorageRoute
import com.example.data.ViewLayout
import com.example.engine.FormatUtils
import com.example.ui.components.CompressArchiveDialog
import com.example.ui.components.TextInputDialog
import com.example.ui.components.fileEntryIconAndTint
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.MatrixUiState

@Composable
fun FileBrowserScreen(
    state: MatrixUiState,
    onJumpBreadcrumb: (Int) -> Unit,
    onNavigateUp: () -> Boolean,
    onSearchChange: (String) -> Unit,
    onToggleLayout: () -> Unit,
    onSortChange: (SortOption) -> Unit,
    onEntryClick: (FileEntry) -> Unit,
    onToggleSelect: (FileEntry) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onCopySelected: (List<FileEntry>) -> Unit,
    onMoveSelected: (List<FileEntry>) -> Unit,
    onPasteHere: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameEntry: (FileEntry, String) -> Unit,
    onDeleteEntries: (List<FileEntry>) -> Unit,
    onCompressEntries: (List<FileEntry>, String, Boolean) -> Unit,
    onExtractArchive: (FileEntry) -> Unit,
    onOpenInfo: (FileEntry) -> Unit,
    onShare: (FileEntry) -> Unit,
    onUnlockWriteAccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler {
        onNavigateUp()
    }

    val currentLoc = state.currentLocation
    val isAdvanced = state.isAdvancedMode
    val selectedEntries = remember(state.selectedIds, state.browserFiles) {
        state.browserFiles.filter { it.id in state.selectedIds }
    }
    val canWriteHere = currentLoc != null && currentLoc.categoryFilter == null

    var showSearchBar by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var deleteTargets by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var compressTargets by remember { mutableStateOf<List<FileEntry>>(emptyList()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("file_browser_screen")
    ) {
        // 1. Clickable Breadcrumb Navigation & Quick Controls Strip
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("breadcrumb_bar"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(state.browserStack) { idx, loc ->
                            val isLast = idx == state.browserStack.lastIndex
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    onClick = { onJumpBreadcrumb(idx) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isLast) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.testTag("breadcrumb_$idx")
                                ) {
                                    Text(
                                        text = loc.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isLast) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                                if (!isLast) {
                                    Icon(
                                        imageVector = Icons.Filled.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            showSearchBar = !showSearchBar
                            if (!showSearchBar) onSearchChange("")
                        },
                        modifier = Modifier.testTag("browser_search_toggle")
                    ) {
                        Icon(
                            imageVector = if (showSearchBar) Icons.Filled.Close else Icons.Filled.Search,
                            contentDescription = "Search folder",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    IconButton(
                        onClick = onToggleLayout,
                        modifier = Modifier.testTag("browser_layout_toggle")
                    ) {
                        Icon(
                            imageVector = if (state.prefs.viewLayout == ViewLayout.LIST) Icons.Filled.GridView else Icons.AutoMirrored.Filled.ViewList,
                            contentDescription = "Switch list or grid view",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showSortMenu = true },
                            modifier = Modifier.testTag("browser_sort_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = "Sort files",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            SortOption.entries.forEach { opt ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = opt.label,
                                            fontWeight = if (opt == state.prefs.sortOption) FontWeight.Bold else FontWeight.Normal,
                                            color = if (opt == state.prefs.sortOption) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        onSortChange(opt)
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                }

                // Advanced Mode technical path & write-route strip (Hidden in Simple Mode!)
                if (isAdvanced && currentLoc != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = currentLoc.path ?: currentLoc.safUri?.substringAfter("tree/") ?: currentLoc.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = currentLoc.route.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (currentLoc.isWritable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        )
                    }
                }

                if (showSearchBar) {
                    OutlinedTextField(
                        value = state.browserSearchQuery,
                        onValueChange = onSearchChange,
                        placeholder = { Text("Filter files in ${currentLoc?.label ?: "folder"}...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("browser_search_field")
                    )
                }

                // Multi-select header bar
                if (state.isSelectionMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onClearSelection) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Cancel selection",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = "${state.selectedIds.size} selected",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        TextButton(
                            onClick = onSelectAll,
                            modifier = Modifier.testTag("select_all_button")
                        ) {
                            Icon(
                                Icons.Filled.SelectAll,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (state.selectedIds.size == state.browserFiles.size) "None" else "All",
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                // Read-only USB / Storage One-Tap Write Fix Banner
                if (currentLoc != null && currentLoc.categoryFilter == null && !currentLoc.isWritable) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Read-Only Storage Route",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = "Mount this drive via SAF or grant All Files Access to copy, rename & delete.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = onUnlockWriteAccess,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Filled.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Enable Write", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        // 2. Full-Screen File / Folder List or Grid
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.browserLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Scanning folder...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                state.browserFiles.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (state.browserSearchQuery.isNotBlank()) "No matching files" else "This folder is empty",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (canWriteHere) "Tap New Folder below or paste files here." else "No files found in this category.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                state.prefs.viewLayout == ViewLayout.LIST -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("file_list_view"),
                        contentPadding = PaddingValues(vertical = 6.dp, horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(state.browserFiles, key = { it.id }) { entry ->
                            val isSelected = entry.id in state.selectedIds
                            FileListRow(
                                entry = entry,
                                isSelected = isSelected,
                                isAdvancedMode = isAdvanced,
                                onClick = {
                                    if (state.isSelectionMode) onToggleSelect(entry) else onEntryClick(entry)
                                },
                                onLongClick = { onToggleSelect(entry) },
                                onToggleCheck = { onToggleSelect(entry) },
                                onCopy = { onCopySelected(listOf(entry)) },
                                onMove = { onMoveSelected(listOf(entry)) },
                                onRename = { renameTarget = entry },
                                onDelete = { deleteTargets = listOf(entry) },
                                onCompress = { compressTargets = listOf(entry) },
                                onExtract = { onExtractArchive(entry) },
                                onShare = { onShare(entry) },
                                onInfo = { onOpenInfo(entry) }
                            )
                        }
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 114.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("file_grid_view"),
                        contentPadding = PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.browserFiles, key = { it.id }) { entry ->
                            val isSelected = entry.id in state.selectedIds
                            FileGridTile(
                                entry = entry,
                                isSelected = isSelected,
                                onClick = {
                                    if (state.isSelectionMode) onToggleSelect(entry) else onEntryClick(entry)
                                },
                                onLongClick = { onToggleSelect(entry) },
                                onToggleCheck = { onToggleSelect(entry) }
                            )
                        }
                    }
                }
            }
        }

        // 3. Prominent Bottom File Action Bar (Copy, Move, Paste, New Folder, Delete + More)
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 4.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("file_action_bar")
        ) {
            var showMoreMenu by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ActionBarButton(
                    icon = Icons.Filled.ContentCopy,
                    label = "Copy",
                    enabled = selectedEntries.isNotEmpty(),
                    onClick = { onCopySelected(selectedEntries) },
                    testTag = "action_copy_button"
                )
                ActionBarButton(
                    icon = Icons.AutoMirrored.Filled.DriveFileMove,
                    label = "Move",
                    enabled = selectedEntries.isNotEmpty(),
                    onClick = { onMoveSelected(selectedEntries) },
                    testTag = "action_move_button"
                )
                ActionBarButton(
                    icon = Icons.Filled.ContentPaste,
                    label = if (!state.clipboard.isEmpty) "Paste (${state.clipboard.count})" else "Paste",
                    enabled = !state.clipboard.isEmpty && canWriteHere,
                    highlighted = !state.clipboard.isEmpty && canWriteHere,
                    onClick = onPasteHere,
                    testTag = "action_paste_button"
                )
                ActionBarButton(
                    icon = Icons.Filled.CreateNewFolder,
                    label = "New",
                    enabled = canWriteHere,
                    onClick = { showNewFolderDialog = true },
                    testTag = "action_new_folder_button"
                )
                ActionBarButton(
                    icon = Icons.Filled.Delete,
                    label = "Delete",
                    enabled = selectedEntries.isNotEmpty(),
                    destructive = true,
                    onClick = { deleteTargets = selectedEntries },
                    testTag = "action_delete_button"
                )
                if (selectedEntries.isNotEmpty()) {
                    Box {
                        ActionBarButton(
                            icon = Icons.Filled.MoreVert,
                            label = "More",
                            enabled = true,
                            onClick = { showMoreMenu = true },
                            testTag = "action_more_button"
                        )
                        DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                            if (selectedEntries.size == 1) {
                                DropdownMenuItem(
                                    text = { Text("Rename") },
                                    leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        renameTarget = selectedEntries.first()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Details & Checksum") },
                                    leadingIcon = { Icon(Icons.Filled.Info, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onOpenInfo(selectedEntries.first())
                                    }
                                )
                            }
                            if (canWriteHere) {
                                DropdownMenuItem(
                                    text = { Text("Compress (ZIP / TAR.GZ)") },
                                    leadingIcon = { Icon(Icons.Filled.FolderZip, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        compressTargets = selectedEntries
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialogs
    if (showNewFolderDialog) {
        TextInputDialog(
            title = "Create New Folder",
            initialValue = "",
            label = "Folder name",
            confirmText = "Create",
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                onCreateFolder(name)
            }
        )
    }

    renameTarget?.let { target ->
        TextInputDialog(
            title = "Rename",
            initialValue = target.name,
            label = "New name",
            confirmText = "Rename",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                onRenameEntry(target, newName)
            }
        )
    }

    if (deleteTargets.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { deleteTargets = emptyList() },
            title = { Text("Delete ${deleteTargets.size} item(s)?", color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Text(
                    text = if (deleteTargets.size == 1) {
                        "Permanently delete '${deleteTargets.first().name}'?"
                    } else {
                        "Permanently delete ${deleteTargets.size} selected items? This cannot be undone."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targets = deleteTargets
                        deleteTargets = emptyList()
                        onDeleteEntries(targets)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargets = emptyList() }) { Text("Cancel") }
            }
        )
    }

    if (compressTargets.isNotEmpty()) {
        val defaultArchive = if (compressTargets.size == 1) {
            compressTargets.first().name.substringBeforeLast('.')
        } else {
            "Matrix_Archive_${System.currentTimeMillis() % 10000}"
        }
        CompressArchiveDialog(
            itemCount = compressTargets.size,
            defaultName = defaultArchive,
            onDismiss = { compressTargets = emptyList() },
            onCompress = { name, asTarGz ->
                val targets = compressTargets
                compressTargets = emptyList()
                onCompressEntries(targets, name, asTarGz)
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileListRow(
    entry: FileEntry,
    isSelected: Boolean,
    isAdvancedMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleCheck: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onCompress: () -> Unit,
    onExtract: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit
) {
    val (icon, tint) = fileEntryIconAndTint(entry, MaterialTheme.colorScheme.primary)
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("file_row_${entry.name}"),
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surface,
        border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleCheck() },
                modifier = Modifier.size(40.dp)
            )
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val metaText = if (entry.isDirectory) {
                    val countPart = if (entry.childCount > 0) "${entry.childCount} items • " else "Folder • "
                    "$countPart${FormatUtils.formatShortDate(entry.lastModified)}"
                } else {
                    "${FormatUtils.formatBytes(entry.sizeBytes)} • ${FormatUtils.formatShortDate(entry.lastModified)}"
                }
                Text(
                    text = if (isAdvancedMode) "$metaText • ${entry.permissionsString}" else metaText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "File options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Copy") },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                        onClick = { menuExpanded = false; onCopy() }
                    )
                    DropdownMenuItem(
                        text = { Text("Move") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null) },
                        onClick = { menuExpanded = false; onMove() }
                    )
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) },
                        onClick = { menuExpanded = false; onRename() }
                    )
                    if (!entry.isDirectory && FormatUtils.isArchiveExtension(entry.extension)) {
                        DropdownMenuItem(
                            text = { Text("Extract Here") },
                            leadingIcon = { Icon(Icons.Filled.Unarchive, null) },
                            onClick = { menuExpanded = false; onExtract() }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("Compress to ZIP") },
                            leadingIcon = { Icon(Icons.Filled.FolderZip, null) },
                            onClick = { menuExpanded = false; onCompress() }
                        )
                    }
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Filled.Share, null) },
                            onClick = { menuExpanded = false; onShare() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Info & Properties") },
                        leadingIcon = { Icon(Icons.Filled.Info, null) },
                        onClick = { menuExpanded = false; onInfo() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridTile(
    entry: FileEntry,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleCheck: () -> Unit
) {
    val (icon, tint) = fileEntryIconAndTint(entry, MaterialTheme.colorScheme.primary)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
        ),
        border = BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleCheck() },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(28.dp)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(tint.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (entry.isDirectory) "Folder" else FormatUtils.formatBytes(entry.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ActionBarButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    highlighted: Boolean = false,
    destructive: Boolean = false,
    onClick: () -> Unit,
    testTag: String
) {
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f)
        destructive -> MaterialTheme.colorScheme.error
        highlighted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
