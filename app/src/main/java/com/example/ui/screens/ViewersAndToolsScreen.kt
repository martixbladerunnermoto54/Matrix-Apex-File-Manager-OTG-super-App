package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.ApkDetails
import com.example.data.AppMode
import com.example.data.ArchiveEntryInfo
import com.example.data.FileCategory
import com.example.data.FileEntry
import com.example.data.ThemeMode
import com.example.engine.FormatUtils
import com.example.engine.ParsedDocumentContent
import com.example.ui.components.categoryColor
import com.example.ui.theme.CategoryApksColor
import com.example.ui.theme.CategoryArchivesColor
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VideoForeground
import com.example.ui.theme.VideoScrimDark
import com.example.viewmodel.MatrixUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ============================================================================
// 1. BUILT-IN PDF VIEWER (Real android.graphics.pdf.PdfRenderer)
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    entry: FileEntry,
    onClose: () -> Unit,
    onShare: () -> Unit
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    var pageIndex by remember { mutableIntStateOf(0) }
    var pageCount by remember { mutableIntStateOf(0) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var invertNightMode by remember { mutableStateOf(false) }

    val rendererHolder = remember(entry.id) {
        runCatching {
            val pfd = when {
                entry.path != null -> ParcelFileDescriptor.open(File(entry.path), ParcelFileDescriptor.MODE_READ_ONLY)
                entry.uriString != null -> context.contentResolver.openFileDescriptor(Uri.parse(entry.uriString), "r")
                else -> null
            } ?: error("Unable to open PDF file descriptor")
            val renderer = PdfRenderer(pfd)
            pfd to renderer
        }.getOrElse {
            errorMsg = it.message ?: "Failed to open PDF"
            null
        }
    }

    DisposableEffect(rendererHolder) {
        pageCount = rendererHolder?.second?.pageCount ?: 0
        onDispose {
            runCatching { rendererHolder?.second?.close() }
            runCatching { rendererHolder?.first?.close() }
        }
    }

    LaunchedEffect(rendererHolder, pageIndex) {
        val renderer = rendererHolder?.second ?: return@LaunchedEffect
        if (pageCount <= 0 || pageIndex !in 0 until pageCount) return@LaunchedEffect
        val rendered = withContext(Dispatchers.IO) {
            runCatching {
                renderer.openPage(pageIndex).use { page ->
                    val width = (page.width * 2).coerceIn(600, 2200)
                    val height = (page.height * 2).coerceIn(800, 3200)
                    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }.getOrNull()
        }
        pageBitmap = rendered
    }

    val invertFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = if (pageCount > 0) "Page ${pageIndex + 1} of $pageCount" else "PDF Document",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { invertNightMode = !invertNightMode }) {
                        Icon(
                            if (invertNightMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                            contentDescription = "Invert reading mode"
                        )
                    }
                    IconButton(onClick = onShare) {
                        Icon(Icons.Filled.Share, contentDescription = "Share PDF")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 4.dp,
                modifier = Modifier.navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { if (pageIndex > 0) pageIndex-- }, enabled = pageIndex > 0) {
                        Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous page")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { zoomScale = (zoomScale - 0.25f).coerceAtLeast(1f) }) {
                            Icon(Icons.Filled.ZoomOut, contentDescription = "Zoom out")
                        }
                        Text("${(zoomScale * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                        IconButton(onClick = { zoomScale = (zoomScale + 0.25f).coerceAtMost(3f) }) {
                            Icon(Icons.Filled.ZoomIn, contentDescription = "Zoom in")
                        }
                    }
                    IconButton(onClick = { if (pageIndex < pageCount - 1) pageIndex++ }, enabled = pageIndex < pageCount - 1) {
                        Icon(Icons.Filled.ChevronRight, contentDescription = "Next page")
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            when {
                errorMsg != null -> Text(errorMsg!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
                pageBitmap == null -> CircularProgressIndicator()
                else -> {
                    Image(
                        bitmap = pageBitmap!!.asImageBitmap(),
                        contentDescription = "PDF Page ${pageIndex + 1}",
                        contentScale = ContentScale.Fit,
                        colorFilter = if (invertNightMode) invertFilter else null,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                            .graphicsLayer(scaleX = zoomScale, scaleY = zoomScale)
                    )
                }
            }
        }
    }
}

// ============================================================================
// 2. BUILT-IN DOCUMENT / WORD (.DOCX) / ODT / CODE / TEXT VIEWER & EDITOR
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    entry: FileEntry,
    onLoad: suspend (FileEntry) -> Result<ParsedDocumentContent>,
    onSave: suspend (FileEntry, String) -> Result<Unit>,
    onMessage: (String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }
    val scope = rememberCoroutineScope()
    var parsed by remember { mutableStateOf<ParsedDocumentContent?>(null) }
    var editableText by remember { mutableStateOf("") }
    var isEditing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var fontSizeSp by remember { mutableIntStateOf(14) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }

    LaunchedEffect(entry.id) {
        loading = true
        onLoad(entry).fold(
            onSuccess = { doc ->
                parsed = doc
                editableText = doc.text
                loading = false
            },
            onFailure = { err ->
                errorMsg = err.message ?: "Unable to read document"
                loading = false
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = parsed?.formatLabel ?: "Document Viewer",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(Icons.Filled.Search, contentDescription = "Search text")
                    }
                    IconButton(onClick = { fontSizeSp = (fontSizeSp - 2).coerceAtLeast(10) }) {
                        Icon(Icons.Filled.Remove, contentDescription = "Decrease font")
                    }
                    IconButton(onClick = { fontSizeSp = (fontSizeSp + 2).coerceAtMost(26) }) {
                        Icon(Icons.Filled.Add, contentDescription = "Increase font")
                    }
                    if (parsed?.isEditable == true) {
                        if (isEditing) {
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        onSave(entry, editableText).fold(
                                            onSuccess = {
                                                isEditing = false
                                                onMessage("Saved '${entry.name}'")
                                            },
                                            onFailure = { onMessage(it.message ?: "Save failed") }
                                        )
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Save, contentDescription = "Save document", tint = MaterialTheme.colorScheme.secondary)
                            }
                        } else {
                            IconButton(onClick = { isEditing = true }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit text")
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (showSearch) {
                val matchCount = remember(searchQuery, editableText) {
                    if (searchQuery.isBlank()) 0
                    else Regex(Regex.escape(searchQuery), RegexOption.IGNORE_CASE).findAll(editableText).count()
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Find in document...") },
                    supportingText = { if (searchQuery.isNotBlank()) Text("$matchCount match(es) found") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                errorMsg != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error)
                }
                isEditing -> {
                    OutlinedTextField(
                        value = editableText,
                        onValueChange = { editableText = it },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = fontSizeSp.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                    )
                }
                else -> {
                    val isCode = entry.extension.lowercase() in setOf("json", "xml", "kt", "java", "py", "js", "ts", "c", "cpp", "sh", "csv", "html")
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                    ) {
                        Text(
                            text = editableText,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = if (isCode) JetBrainsMonoFontFamily else MaterialTheme.typography.bodyLarge.fontFamily,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp + 7).sp
                            ),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
// 3. HIGH-RES IMAGE VIEWER (Pinch-to-Zoom, Pan, Rotate, Gallery Swipe)
// ============================================================================
@Composable
fun ImageViewerScreen(
    initialEntry: FileEntry,
    siblings: List<FileEntry>,
    onShare: (FileEntry) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }
    val startIdx = remember(initialEntry, siblings) { siblings.indexOfFirst { it.id == initialEntry.id }.coerceAtLeast(0) }
    var currentIdx by remember { mutableIntStateOf(startIdx) }
    val active = siblings.getOrElse(currentIdx) { initialEntry }

    var scale by remember(active.id) { mutableFloatStateOf(1f) }
    var offset by remember(active.id) { mutableStateOf(Offset.Zero) }
    var rotationDeg by remember(active.id) { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(active.id) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    if (scale > 1f) {
                        offset += pan
                    } else {
                        offset = Offset.Zero
                    }
                }
            }
            .pointerInput(active.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
    ) {
        val modelData: Any? = active.uriString?.let { Uri.parse(it) } ?: active.path?.let { File(it) }
        AsyncImage(
            model = modelData,
            contentDescription = active.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                    rotationZ = rotationDeg
                )
        )

        // Top High-Contrast Scrim Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(VideoScrimDark)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close", tint = VideoForeground)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(active.name, color = VideoForeground, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${currentIdx + 1}/${siblings.size.coerceAtLeast(1)} • ${FormatUtils.formatBytes(active.sizeBytes)}",
                    color = VideoForeground.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelSmall
                )
            }
            IconButton(onClick = { rotationDeg = (rotationDeg + 90f) % 360f }) {
                Icon(Icons.Filled.RotateRight, contentDescription = "Rotate", tint = VideoForeground)
            }
            IconButton(onClick = { onShare(active) }) {
                Icon(Icons.Filled.Share, contentDescription = "Share image", tint = VideoForeground)
            }
        }

        // Bottom Gallery Controls
        if (siblings.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(VideoScrimDark)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { if (currentIdx > 0) currentIdx-- }, enabled = currentIdx > 0) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous image", tint = VideoForeground)
                }
                Text("Pinch or double-tap to zoom", style = MaterialTheme.typography.labelSmall, color = VideoForeground.copy(alpha = 0.8f))
                IconButton(onClick = { if (currentIdx < siblings.lastIndex) currentIdx++ }, enabled = currentIdx < siblings.lastIndex) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = "Next image", tint = VideoForeground)
                }
            }
        }
    }
}

// ============================================================================
// 4. ZARCHIVER / WINRAR-STYLE ARCHIVE EXPLORER (ZIP, TAR, GZ, BZ2, XZ, 7Z, APK)
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveExplorerScreen(
    entry: FileEntry,
    onInspect: suspend (FileEntry) -> Result<List<ArchiveEntryInfo>>,
    onExtractHere: (FileEntry) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }
    var itemsList by remember { mutableStateOf<List<ArchiveEntryInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.id) {
        loading = true
        onInspect(entry).fold(
            onSuccess = {
                itemsList = it
                loading = false
            },
            onFailure = {
                errorMsg = it.message ?: "Failed to read archive"
                loading = false
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "${entry.extension.uppercase()} Archive • ${itemsList.size} entries • ${FormatUtils.formatBytes(entry.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CategoryArchivesColor
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 4.dp,
                modifier = Modifier.navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { onExtractHere(entry) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("extract_archive_button")
                    ) {
                        Icon(Icons.Filled.Unarchive, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Extract All to Folder")
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            when {
                loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                errorMsg != null -> Text(errorMsg!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                itemsList.isEmpty() -> Text("Archive is empty", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(itemsList, key = { it.fullPath }) { item ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (item.isDirectory) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                                        contentDescription = null,
                                        tint = if (item.isDirectory) CategoryArchivesColor else MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.fullPath, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        if (!item.isDirectory) {
                                            Text(
                                                text = "Uncompressed: ${FormatUtils.formatBytes(item.sizeBytes)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 5. APK PACKAGE INSPECTOR
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkInspectorScreen(
    details: ApkDetails,
    onBrowseAsArchive: () -> Unit,
    onOpenExternal: () -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("APK Inspector") },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(CategoryApksColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Android, null, tint = CategoryApksColor, modifier = Modifier.size(34.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(details.appLabel, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                            Text(details.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "v${details.versionName} (${details.versionCode}) • ${FormatUtils.formatBytes(details.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onBrowseAsArchive, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.FolderZip, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Inspect Contents")
                    }
                    Button(onClick = onOpenExternal, modifier = Modifier.weight(1f)) {
                        Text("Open Externally")
                    }
                }
            }

            item {
                Text(
                    text = "Requested Permissions (${details.permissions.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            if (details.permissions.isEmpty()) {
                item {
                    Text(
                        text = "No permissions listed or APK is stored on a non-POSIX SAF route. Tap Inspect Contents to view APK structure.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(details.permissions) { perm ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = perm.substringAfterLast('.'),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
// 6. TOOLS, STORAGE ANALYZER, STOCK ANDROID OTG FIX & SETTINGS HUB
// ============================================================================
@Composable
fun ToolsAndSettingsScreen(
    state: MatrixUiState,
    onSetAppMode: (AppMode) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetShowHidden: (Boolean) -> Unit,
    onOpenLargeFiles: () -> Unit,
    onOpenArchives: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onMountUsbOtg: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("tools_settings_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Tools & Preferences",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Stock Android OTG Write Fix • Storage Analyzer • Themes",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Interface Mode Selector (Simple vs Advanced)
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Interface Mode", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        ModeChoiceCard(
                            title = "Simple Mode",
                            desc = "Clean Oppo/Google Files look. Zero diagnostic clutter.",
                            selected = state.prefs.appMode == AppMode.SIMPLE,
                            onClick = { onSetAppMode(AppMode.SIMPLE) },
                            modifier = Modifier.weight(1f)
                        )
                        ModeChoiceCard(
                            title = "Advanced Mode",
                            desc = "USB VID/PID diagnostics, SAF routes, dotfiles & SHA-256.",
                            selected = state.prefs.appMode == AppMode.ADVANCED,
                            onClick = { onSetAppMode(AppMode.ADVANCED) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Theme Selector (System / Light / Dark)
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Appearance & Contrast", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            Triple(ThemeMode.SYSTEM, "System", Icons.Filled.SettingsBrightness),
                            Triple(ThemeMode.LIGHT, "Light", Icons.Filled.LightMode),
                            Triple(ThemeMode.DARK, "Dark", Icons.Filled.DarkMode)
                        ).forEach { (mode, label, icon) ->
                            val selected = state.prefs.themeMode == mode
                            Surface(
                                onClick = { onSetThemeMode(mode) },
                                shape = MaterialTheme.shapes.medium,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("theme_option_${mode.name.lowercase()}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        icon,
                                        contentDescription = label,
                                        tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Show Hidden Files", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            Text("Display dot-prefixed system files in browser", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = state.prefs.showHiddenFiles, onCheckedChange = onSetShowHidden)
                    }
                }
            }
        }

        // Stock Android USB OTG Write-Fix Panel
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Usb, null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Stock Android USB OTG Write Fix",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "Optimized for Motorola, Nothing, Lava, HMD & Pixel (Android 8–16+). If your NTFS, exFAT, or FAT32 pen drive / SSD is Read-Only, mount it via SAF below to unlock full 256 KB buffered write, rename, and delete.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onMountUsbOtg, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Usb, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Mount USB SAF")
                        }
                        OutlinedButton(onClick = onRequestAllFilesAccess, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.LockOpen, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.hasAllFilesAccess) "Access Granted" else "All Files Access")
                        }
                    }
                }
            }
        }

        // Storage Breakdown Analyzer
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.DataUsage, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Storage Breakdown", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                        OutlinedButton(onClick = onOpenLargeFiles, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                            Text("Large Files")
                        }
                    }

                    val totalScanned = state.storageBreakdown.sumOf { it.totalBytes }.coerceAtLeast(1L)
                    state.storageBreakdown.forEach { item ->
                        val frac = (item.totalBytes.toFloat() / totalScanned.toFloat()).coerceIn(0f, 1f)
                        val color = categoryColor(item.category)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${item.category.label} (${item.fileCount})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = FormatUtils.formatBytes(item.totalBytes),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            LinearProgressIndicator(
                                progress = { frac },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = color,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        }
                    }

                    OutlinedButton(onClick = onOpenArchives, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.FolderZip, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Archive Manager (ZIP / 7Z / TAR)")
                    }
                }
            }
        }

        item { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
private fun ModeChoiceCard(
    title: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
