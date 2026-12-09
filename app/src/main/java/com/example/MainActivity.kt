package com.example

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AudioTrack
import com.example.data.FileCategory
import com.example.data.MainTab
import com.example.data.ViewerDestination
import com.example.ui.components.FileInfoDialog
import com.example.ui.components.FloatingPasteBar
import com.example.ui.components.ModeSegmentedToggle
import com.example.ui.components.ThemeCycleButton
import com.example.ui.components.TransferProgressOverlay
import com.example.ui.screens.ApkInspectorScreen
import com.example.ui.screens.ArchiveExplorerScreen
import com.example.ui.screens.AudioHubScreen
import com.example.ui.screens.DocumentViewerScreen
import com.example.ui.screens.FileBrowserScreen
import com.example.ui.screens.FullNowPlayingScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImageViewerScreen
import com.example.ui.screens.PdfViewerScreen
import com.example.ui.screens.PersistentAudioMiniPlayer
import com.example.ui.screens.ToolsAndSettingsScreen
import com.example.ui.screens.VideoHubScreen
import com.example.ui.screens.VlcKmVideoPlayerScreen
import com.example.ui.theme.MatrixApexTheme
import com.example.viewmodel.MatrixApexViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MatrixApexViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            MatrixApexTheme(themeMode = state.prefs.themeMode) {
                MatrixApexApp(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStorageAndHome()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatrixApexApp(viewModel: MatrixApexViewModel) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val audioState by viewModel.audioController.state.collectAsStateWithLifecycle()
    val albumArt by viewModel.audioController.albumArtBitmap.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // Live USB OTG Attach / Detach & Media Mount Receiver
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                        viewModel.showMessage("USB OTG device connected — tap Mount USB OTG for full write access")
                        viewModel.refreshStorageAndHome()
                    }
                    UsbManager.ACTION_USB_DEVICE_DETACHED,
                    Intent.ACTION_MEDIA_MOUNTED,
                    Intent.ACTION_MEDIA_UNMOUNTED -> {
                        viewModel.refreshStorageAndHome()
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // SAF USB OTG Tree Mount Launcher
    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        if (uri != null) {
            viewModel.onSafTreeGranted(uri)
        }
    }

    // Legacy Storage / Media Permission Launcher (Android 8 - 10 & MediaStore audio/video on 13+)
    val mediaPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshAll()
    }

    // Open Any Video File Launcher
    val pickVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val title = uri.lastPathSegment?.substringAfterLast('/') ?: "Video"
            viewModel.openVideo(uri.toString(), title)
        }
    }

    // Open Any Audio File Launcher
    val pickAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val title = uri.lastPathSegment?.substringAfterLast('/') ?: "Audio Track"
            val track = AudioTrack(
                id = uri.toString(),
                title = title.substringBeforeLast('.'),
                artist = "External / USB File",
                album = "Direct Playback",
                folderName = "Storage",
                folderPath = "",
                uriString = uri.toString(),
                filePath = null,
                durationMs = 0L,
                sizeBytes = 0L,
                dateAddedSec = System.currentTimeMillis() / 1000L
            )
            viewModel.audioController.playQueue(listOf(track), 0)
            viewModel.setShowNowPlaying(true)
        }
    }

    // Request media read permissions gently on first start so Video & Audio hubs populate cleanly
    LaunchedEffect(Unit) {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_IMAGES
            )
        } else {
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        }
        mediaPermissionsLauncher.launch(perms)
    }

    fun launchAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            runCatching { context.startActivity(intent) }.onFailure {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            mediaPermissionsLauncher.launch(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            )
        }
    }

    fun launchMountUsbOtg(uuid: String? = null) {
        val intent = viewModel.storageEngine.buildOpenDocumentTreeIntent(uuid)
        runCatching { safTreeLauncher.launch(intent) }.onFailure {
            viewModel.showMessage("Could not open system USB/SAF picker")
        }
    }

    // Snackbar feedback
    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    // Top-level BackHandler when not in Files tab (Files tab has its own BackHandler)
    BackHandler(enabled = state.selectedTab != MainTab.HOME || state.activeViewer !is ViewerDestination.None || state.showNowPlayingSheet) {
        viewModel.handleBackPress()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Matrix Apex",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        ModeSegmentedToggle(
                            currentMode = state.prefs.appMode,
                            onModeChange = { viewModel.setAppMode(it) }
                        )
                        Spacer(Modifier.width(2.dp))
                        ThemeCycleButton(
                            themeMode = state.prefs.themeMode,
                            onCycle = { viewModel.cycleThemeMode() }
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            },
            bottomBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Minimized transfer status pill
                    if (state.transferProgress.isRunning && state.transferProgress.isMinimized) {
                        TransferProgressOverlay(
                            progress = state.transferProgress,
                            onCancel = { viewModel.cancelActiveTransfer() },
                            onMinimizeToggle = { viewModel.setTransferMinimized(it) },
                            onDismiss = { viewModel.dismissTransferStatus() }
                        )
                    }

                    // Persistent Floating "Paste Here" Bar across all screens & drives!
                    val canPasteHere = state.selectedTab == MainTab.FILES &&
                        state.currentLocation != null &&
                        state.currentLocation?.categoryFilter == null
                    FloatingPasteBar(
                        clipboard = state.clipboard,
                        canPasteHere = canPasteHere,
                        onPasteHere = { viewModel.pasteHere() },
                        onClear = { viewModel.clearClipboard() }
                    )

                    // Persistent Musicolet Mini-Player Bar
                    if (audioState.currentTrack != null) {
                        PersistentAudioMiniPlayer(
                            playerState = audioState,
                            albumArt = albumArt,
                            onOpenNowPlaying = { viewModel.setShowNowPlaying(true) },
                            onTogglePlayPause = { viewModel.audioController.togglePlayPause() },
                            onNext = { viewModel.audioController.next() },
                            onClose = { viewModel.audioController.stopAndClear() }
                        )
                    }

                    // M3 Bottom Navigation Bar (automatically respects WindowInsets.navigationBars)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 4.dp
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = tab == state.selectedTab
                            val icon = when (tab) {
                                MainTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
                                MainTab.FILES -> if (selected) Icons.Filled.Folder else Icons.Outlined.Folder
                                MainTab.VIDEO -> if (selected) Icons.Filled.VideoLibrary else Icons.Outlined.VideoLibrary
                                MainTab.AUDIO -> if (selected) Icons.Filled.MusicNote else Icons.Outlined.MusicNote
                                MainTab.TOOLS -> if (selected) Icons.Filled.Build else Icons.Outlined.Build
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(icon, contentDescription = tab.label) },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (state.selectedTab) {
                    MainTab.HOME -> HomeScreen(
                        state = state,
                        onOpenVolume = { viewModel.openStorageVolume(it) },
                        onMountUsbOtg = { uuid -> launchMountUsbOtg(uuid) },
                        onRequestAllFilesAccess = { launchAllFilesAccess() },
                        onRevokeSafUri = { viewModel.revokeSafTree(it) },
                        onOpenCategory = { viewModel.openCategory(it) },
                        onOpenRecentFile = { viewModel.openFile(it) },
                        onRefresh = { viewModel.refreshAll() },
                        onToggleHiddenFiles = { viewModel.setShowHiddenFiles(it) }
                    )

                    MainTab.FILES -> FileBrowserScreen(
                        state = state,
                        onJumpBreadcrumb = { viewModel.jumpToBreadcrumb(it) },
                        onNavigateUp = { viewModel.handleBackPress() },
                        onSearchChange = { viewModel.updateBrowserSearch(it) },
                        onToggleLayout = { viewModel.toggleViewLayout() },
                        onSortChange = { viewModel.setSortOption(it) },
                        onEntryClick = { viewModel.openFile(it) },
                        onToggleSelect = { viewModel.toggleSelect(it) },
                        onSelectAll = { viewModel.selectAll() },
                        onClearSelection = { viewModel.clearSelection() },
                        onCopySelected = { viewModel.copyToClipboard(it, isCut = false) },
                        onMoveSelected = { viewModel.copyToClipboard(it, isCut = true) },
                        onPasteHere = { viewModel.pasteHere() },
                        onCreateFolder = { viewModel.createNewFolder(it) },
                        onRenameEntry = { entry, newName -> viewModel.renameEntry(entry, newName) },
                        onDeleteEntries = { viewModel.deleteEntries(it) },
                        onCompressEntries = { items, name, tarGz -> viewModel.compressEntries(items, name, tarGz) },
                        onExtractArchive = { viewModel.extractArchiveHere(it) },
                        onOpenInfo = { viewModel.openInfoSheet(it) },
                        onShare = { viewModel.shareEntry(it) },
                        onUnlockWriteAccess = {
                            if (state.currentLocation?.rootVolumeId == "internal") {
                                launchAllFilesAccess()
                            } else {
                                launchMountUsbOtg(state.currentLocation?.rootVolumeId)
                            }
                        }
                    )

                    MainTab.VIDEO -> VideoHubScreen(
                        videos = state.videos,
                        onPlayVideo = { v -> viewModel.openVideo(v.uriString, v.title, v.filePath) },
                        onPickVideoFile = { pickVideoLauncher.launch(arrayOf("video/*")) },
                        onRefresh = { viewModel.refreshMediaLibraries() }
                    )

                    MainTab.AUDIO -> AudioHubScreen(
                        tracks = state.audioTracks,
                        playlists = state.prefs.playlists,
                        playerState = audioState,
                        onPlayQueue = { list, idx -> viewModel.audioController.playQueue(list, idx) },
                        onAddToQueue = { viewModel.audioController.addToQueue(it); viewModel.showMessage("Added to queue") },
                        onCreatePlaylist = { viewModel.createPlaylist(it) },
                        onAddTrackToPlaylist = { pid, tr -> viewModel.addTrackToPlaylist(pid, tr) },
                        onDeletePlaylist = { viewModel.deletePlaylist(it) },
                        onPickAudioFile = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                        onOpenNowPlaying = { viewModel.setShowNowPlaying(true) }
                    )

                    MainTab.TOOLS -> ToolsAndSettingsScreen(
                        state = state,
                        onSetAppMode = { viewModel.setAppMode(it) },
                        onSetThemeMode = { viewModel.setThemeMode(it) },
                        onSetShowHidden = { viewModel.setShowHiddenFiles(it) },
                        onOpenLargeFiles = { viewModel.openCategory(FileCategory.LARGE_FILES) },
                        onOpenArchives = { viewModel.openCategory(FileCategory.ARCHIVES) },
                        onRequestAllFilesAccess = { launchAllFilesAccess() },
                        onMountUsbOtg = { launchMountUsbOtg(null) }
                    )
                }
            }
        }

        // Full-Screen Transfer Progress Dialog (when running and not minimized)
        if (state.transferProgress.isRunning && !state.transferProgress.isMinimized) {
            TransferProgressOverlay(
                progress = state.transferProgress,
                onCancel = { viewModel.cancelActiveTransfer() },
                onMinimizeToggle = { viewModel.setTransferMinimized(it) },
                onDismiss = { viewModel.dismissTransferStatus() }
            )
        }

        // File Info & Checksum Sheet Dialog
        state.infoSheetEntry?.let { entry ->
            FileInfoDialog(
                entry = entry,
                isAdvancedMode = state.isAdvancedMode,
                checksum = state.infoChecksum,
                checksumLoading = state.checksumLoading,
                onComputeChecksums = { viewModel.computeInfoChecksums() },
                onShare = { viewModel.shareEntry(entry) },
                onOpenExternal = { viewModel.openExternally(entry) },
                onDismiss = { viewModel.closeInfoSheet() }
            )
        }

        // Full-Screen Musicolet Now-Playing Modal Overlay
        if (state.showNowPlayingSheet && audioState.currentTrack != null) {
            FullNowPlayingScreen(
                playerState = audioState,
                albumArt = albumArt,
                eqPresets = viewModel.audioController.eqPresets,
                onClose = { viewModel.setShowNowPlaying(false) },
                onTogglePlayPause = { viewModel.audioController.togglePlayPause() },
                onPrevious = { viewModel.audioController.previous() },
                onNext = { viewModel.audioController.next() },
                onSeekTo = { viewModel.audioController.seekTo(it) },
                onToggleShuffle = { viewModel.audioController.toggleShuffle() },
                onCycleRepeat = { viewModel.audioController.cycleRepeatMode() },
                onJumpQueue = { viewModel.audioController.jumpToQueueIndex(it) },
                onRemoveQueue = { viewModel.audioController.removeFromQueue(it) },
                onSetSpeedPitch = { s, p -> viewModel.audioController.setSpeedAndPitch(s, p) },
                onSetSleepTimer = { viewModel.audioController.setSleepTimer(it) },
                onSetEqEnabled = { viewModel.audioController.setEqualizerEnabled(it) },
                onSetEqBand = { b, lvl -> viewModel.audioController.setEqBandLevel(b, lvl) },
                onApplyEqPreset = { viewModel.audioController.applyEqPreset(it) },
                onSetBassBoost = { viewModel.audioController.setBassBoost(it) }
            )
        }

        // Full-Screen Built-In Super-App Viewers (Video, Image, PDF, Document/Word, Archive, APK)
        when (val viewer = state.activeViewer) {
            is ViewerDestination.None -> Unit
            is ViewerDestination.VideoPlayer -> VlcKmVideoPlayerScreen(
                uriString = viewer.uriString,
                title = viewer.title,
                onClose = { viewModel.closeViewer() }
            )
            is ViewerDestination.ImageViewer -> ImageViewerScreen(
                initialEntry = viewer.entry,
                siblings = viewer.siblingImages,
                onShare = { viewModel.shareEntry(it) },
                onClose = { viewModel.closeViewer() }
            )
            is ViewerDestination.PdfViewer -> PdfViewerScreen(
                entry = viewer.entry,
                onClose = { viewModel.closeViewer() },
                onShare = { viewModel.shareEntry(viewer.entry) }
            )
            is ViewerDestination.DocumentViewer -> DocumentViewerScreen(
                entry = viewer.entry,
                onLoad = { viewModel.loadDocument(it) },
                onSave = { e, txt -> viewModel.saveDocument(e, txt) },
                onMessage = { viewModel.showMessage(it) },
                onClose = { viewModel.closeViewer() }
            )
            is ViewerDestination.ArchiveExplorer -> ArchiveExplorerScreen(
                entry = viewer.entry,
                onInspect = { viewModel.inspectArchive(it) },
                onExtractHere = { viewModel.extractArchiveHere(it) },
                onClose = { viewModel.closeViewer() }
            )
            is ViewerDestination.ApkInspector -> {
                val apkDetails = remember(viewer.entry.id) { viewModel.inspectApk(viewer.entry) }
                ApkInspectorScreen(
                    details = apkDetails,
                    onBrowseAsArchive = { viewModel.openArchiveFromApk(viewer.entry) },
                    onOpenExternal = { viewModel.openExternally(viewer.entry) },
                    onClose = { viewModel.closeViewer() }
                )
            }
        }
    }
}
