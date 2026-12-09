package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AppMode
import com.example.data.ChecksumResult
import com.example.data.ClipboardState
import com.example.data.FileCategory
import com.example.data.FileEntry
import com.example.data.StorageVolumeInfo
import com.example.data.ThemeMode
import com.example.data.TransferProgress
import com.example.engine.FormatUtils
import com.example.ui.theme.CategoryApksColor
import com.example.ui.theme.CategoryArchivesColor
import com.example.ui.theme.CategoryAudioColor
import com.example.ui.theme.CategoryDocsColor
import com.example.ui.theme.CategoryDownloadsColor
import com.example.ui.theme.CategoryImagesColor
import com.example.ui.theme.CategoryLargeColor
import com.example.ui.theme.CategoryVideosColor
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun ModeSegmentedToggle(
    currentMode: AppMode,
    onModeChange: (AppMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.testTag("mode_segmented_toggle"),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppMode.entries.forEach { mode ->
                val selected = mode == currentMode
                val bg = if (selected) {
                    if (mode == AppMode.ADVANCED) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                } else {
                    Color.Transparent
                }
                val fg = if (selected) {
                    if (mode == AppMode.ADVANCED) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(bg)
                        .clickable { onModeChange(mode) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("mode_option_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (mode == AppMode.SIMPLE) "Simple" else "Advanced",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = fg
                    )
                }
            }
        }
    }
}

@Composable
fun ThemeCycleButton(
    themeMode: ThemeMode,
    onCycle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (icon, desc) = when (themeMode) {
        ThemeMode.LIGHT -> Icons.Filled.LightMode to "Light Theme"
        ThemeMode.DARK -> Icons.Filled.DarkMode to "Dark Theme"
        ThemeMode.SYSTEM -> Icons.Filled.SettingsBrightness to "System Theme"
    }
    IconButton(
        onClick = onCycle,
        modifier = modifier.testTag("theme_cycle_button")
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = MaterialTheme.colorScheme.onSurface
        )
    }
}

fun categoryColor(category: FileCategory?): Color {
    return when (category) {
        FileCategory.IMAGES -> CategoryImagesColor
        FileCategory.VIDEOS -> CategoryVideosColor
        FileCategory.AUDIO -> CategoryAudioColor
        FileCategory.DOCUMENTS -> CategoryDocsColor
        FileCategory.APKS -> CategoryApksColor
        FileCategory.ARCHIVES -> CategoryArchivesColor
        FileCategory.DOWNLOADS -> CategoryDownloadsColor
        FileCategory.LARGE_FILES -> CategoryLargeColor
        null -> CategoryDocsColor
    }
}

fun fileEntryIconAndTint(entry: FileEntry, primaryColor: Color): Pair<ImageVector, Color> {
    if (entry.isDirectory) return Icons.Filled.Folder to primaryColor
    return when {
        entry.extension.equals("pdf", ignoreCase = true) -> Icons.Filled.PictureAsPdf to CategoryVideosColor
        entry.category == FileCategory.IMAGES -> Icons.Filled.Image to CategoryImagesColor
        entry.category == FileCategory.VIDEOS -> Icons.Filled.VideoFile to CategoryVideosColor
        entry.category == FileCategory.AUDIO -> Icons.Filled.AudioFile to CategoryAudioColor
        entry.category == FileCategory.APKS -> Icons.Filled.Android to CategoryApksColor
        entry.category == FileCategory.ARCHIVES -> Icons.Filled.FolderZip to CategoryArchivesColor
        entry.category == FileCategory.DOCUMENTS -> Icons.Filled.Description to CategoryDocsColor
        else -> Icons.AutoMirrored.Filled.InsertDriveFile to primaryColor
    }
}

@Composable
fun StorageDriveCard(
    volume: StorageVolumeInfo,
    isAdvancedMode: Boolean,
    onOpen: () -> Unit,
    onMountSaf: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val accent = when {
        volume.isUsbOtg -> MaterialTheme.colorScheme.secondary
        volume.id == "workspace" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    val icon = when {
        volume.isUsbOtg -> Icons.Filled.Usb
        volume.isRemovable -> Icons.Filled.SdStorage
        else -> Icons.Filled.Storage
    }

    Card(
        onClick = onOpen,
        modifier = modifier
            .fillMaxWidth()
            .testTag("storage_card_${volume.id}"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (volume.isUsbOtg) accent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = volume.label,
                        tint = accent,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = volume.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isAdvancedMode) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = accent.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = volume.fileSystemType,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (volume.totalBytes > 0L) {
                            "${FormatUtils.formatBytes(volume.freeBytes)} free of ${FormatUtils.formatBytes(volume.totalBytes)}"
                        } else {
                            volume.subtitle
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (volume.totalBytes > 0L) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { volume.usedFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(50)),
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            }

            if (isAdvancedMode) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Write Route: ${volume.writeRoute.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (volume.isWritable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                    )
                    volume.path?.let { p ->
                        Text(
                            text = p,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (!volume.isWritable && onMountSaf != null) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onMountSaf,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unlock_write_${volume.id}"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(vertical = 10.dp)
                ) {
                    Icon(Icons.Filled.Usb, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (volume.isUsbOtg) "Enable USB Write Access (SAF Mount)" else "Grant All Files Write Access",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
fun FloatingPasteBar(
    clipboard: ClipboardState,
    canPasteHere: Boolean,
    onPasteHere: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = !clipboard.isEmpty,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("floating_paste_bar"),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            tonalElevation = 6.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentPaste,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${if (clipboard.isCut) "Move" else "Copy"} ${clipboard.count} item(s)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = if (canPasteHere) "From ${clipboard.sourceLabel}" else "Open any storage folder to paste",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (canPasteHere) {
                    Button(
                        onClick = onPasteHere,
                        modifier = Modifier.testTag("paste_here_button"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text("Paste Here")
                    }
                }
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.testTag("clear_clipboard_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear clipboard",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

@Composable
fun TransferProgressOverlay(
    progress: TransferProgress,
    onCancel: () -> Unit,
    onMinimizeToggle: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    if (!progress.isRunning) return

    if (progress.isMinimized) {
        Surface(
            onClick = { onMinimizeToggle(false) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("minimized_transfer_banner"),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${progress.operation.label} • ${progress.percent}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "${progress.currentFileName} • ${FormatUtils.formatSpeed(progress.speedBytesPerSec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = onCancel) {
                    Text("Cancel", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    } else {
        AlertDialog(
            onDismissRequest = { onMinimizeToggle(true) },
            title = {
                Text(
                    text = "${progress.operation.label} Files (${progress.percent}%)",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = progress.currentFileName.ifBlank { "Preparing..." },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    LinearProgressIndicator(
                        progress = { progress.fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Files: ${progress.filesDone}/${progress.filesTotal}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${FormatUtils.formatBytes(progress.bytesDone)} / ${FormatUtils.formatBytes(progress.bytesTotal)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Speed: ${FormatUtils.formatSpeed(progress.speedBytesPerSec)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        if (progress.etaSeconds > 0L) {
                            Text(
                                text = "ETA: ${FormatUtils.formatEta(progress.etaSeconds)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onMinimizeToggle(true) },
                    modifier = Modifier.testTag("transfer_minimize_button")
                ) {
                    Text("Minimize")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("transfer_cancel_button")
                ) {
                    Text("Cancel", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }
}

@Composable
fun TextInputDialog(
    title: String,
    initialValue: String,
    label: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = MaterialTheme.colorScheme.onSurface) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dialog_text_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(value) },
                enabled = value.isNotBlank(),
                modifier = Modifier.testTag("dialog_confirm_button")
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CompressArchiveDialog(
    itemCount: Int,
    defaultName: String,
    onDismiss: () -> Unit,
    onCompress: (name: String, asTarGz: Boolean) -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }
    var useTarGz by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compress $itemCount item(s)", color = MaterialTheme.colorScheme.onSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Archive name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = if (useTarGz) "Format: TAR.GZ (Gzip)" else "Format: ZIP (Standard)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Switch on for Linux/Unix TAR.GZ archive",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = useTarGz, onCheckedChange = { useTarGz = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCompress(name, useTarGz) },
                enabled = name.isNotBlank()
            ) { Text("Create Archive") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun FileInfoDialog(
    entry: FileEntry,
    isAdvancedMode: Boolean,
    checksum: ChecksumResult?,
    checksumLoading: Boolean,
    onComputeChecksums: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoRow("Type", if (entry.isDirectory) "Folder" else entry.mimeType)
                InfoRow(
                    "Size",
                    if (entry.isDirectory) "${entry.childCount} items"
                    else "${FormatUtils.formatBytes(entry.sizeBytes)} (${entry.sizeBytes} bytes)"
                )
                InfoRow("Modified", FormatUtils.formatTimestamp(entry.lastModified))
                InfoRow("Location", entry.path ?: entry.uriString ?: "Unknown")
                if (isAdvancedMode) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    InfoRow("Write Route", entry.route.label)
                    InfoRow("Permissions", entry.permissionsString)
                    if (!entry.isDirectory) {
                        Spacer(Modifier.height(4.dp))
                        if (checksum != null) {
                            Text("MD5", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(checksum.md5, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                            Text("SHA-256", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(checksum.sha256, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                        } else {
                            OutlinedButton(
                                onClick = onComputeChecksums,
                                enabled = !checksumLoading,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (checksumLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(if (checksumLoading) "Hashing..." else "Calculate MD5 & SHA-256")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!entry.isDirectory) {
                    TextButton(onClick = onOpenExternal) { Text("Open With") }
                    TextButton(onClick = onShare) { Text("Share") }
                }
                Button(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}
