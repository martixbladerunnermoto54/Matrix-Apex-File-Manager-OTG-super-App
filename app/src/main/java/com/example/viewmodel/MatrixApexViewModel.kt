package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ApkDetails
import com.example.data.AppMode
import com.example.data.ArchiveEntryInfo
import com.example.data.AudioPlaylist
import com.example.data.AudioTrack
import com.example.data.ChecksumResult
import com.example.data.ClipboardState
import com.example.data.DirectoryLocation
import com.example.data.FileCategory
import com.example.data.FileEntry
import com.example.data.MainTab
import com.example.data.PreferencesRepository
import com.example.data.SortOption
import com.example.data.StorageBreakdownItem
import com.example.data.StorageRoute
import com.example.data.StorageVolumeInfo
import com.example.data.ThemeMode
import com.example.data.TransferProgress
import com.example.data.UsbHardwareInfo
import com.example.data.UserPreferences
import com.example.data.VideoItem
import com.example.data.ViewLayout
import com.example.data.ViewerDestination
import com.example.engine.ArchiveEngine
import com.example.engine.AudioPlaybackController
import com.example.engine.DocumentParser
import com.example.engine.FormatUtils
import com.example.engine.ParsedDocumentContent
import com.example.engine.StorageDiscoveryEngine
import com.example.engine.UnifiedFileOperations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class MatrixUiState(
    val prefs: UserPreferences = UserPreferences(),
    val selectedTab: MainTab = MainTab.HOME,
    val hasAllFilesAccess: Boolean = false,
    val storageVolumes: List<StorageVolumeInfo> = emptyList(),
    val usbHardwareDevices: List<UsbHardwareInfo> = emptyList(),
    val recentFiles: List<FileEntry> = emptyList(),
    val browserStack: List<DirectoryLocation> = emptyList(),
    val browserFiles: List<FileEntry> = emptyList(),
    val browserLoading: Boolean = false,
    val browserSearchQuery: String = "",
    val selectedIds: Set<String> = emptySet(),
    val clipboard: ClipboardState = ClipboardState(),
    val transferProgress: TransferProgress = TransferProgress(),
    val videos: List<VideoItem> = emptyList(),
    val audioTracks: List<AudioTrack> = emptyList(),
    val storageBreakdown: List<StorageBreakdownItem> = emptyList(),
    val activeViewer: ViewerDestination = ViewerDestination.None,
    val showNowPlayingSheet: Boolean = false,
    val infoSheetEntry: FileEntry? = null,
    val infoChecksum: ChecksumResult? = null,
    val checksumLoading: Boolean = false,
    val snackbarMessage: String? = null
) {
    val currentLocation: DirectoryLocation? get() = browserStack.lastOrNull()
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
    val isAdvancedMode: Boolean get() = prefs.appMode == AppMode.ADVANCED
}

class MatrixApexViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefsRepo = PreferencesRepository(appContext)
    val storageEngine = StorageDiscoveryEngine(appContext)
    val fileOps = UnifiedFileOperations(appContext)
    val archiveEngine = ArchiveEngine(appContext, fileOps)
    val documentParser = DocumentParser(appContext, fileOps)
    val audioController = AudioPlaybackController(appContext, viewModelScope)

    private val _uiState = MutableStateFlow(MatrixUiState())
    val uiState: StateFlow<MatrixUiState> = _uiState.asStateFlow()

    private var activeTransferJob: Job? = null
    private var browserLoadJob: Job? = null

    init {
        viewModelScope.launch {
            prefsRepo.preferencesFlow.collectLatest { userPrefs ->
                val prevPrefs = _uiState.value.prefs
                _uiState.update { it.copy(prefs = userPrefs) }
                if (prevPrefs.safTreeUris != userPrefs.safTreeUris) {
                    refreshStorageAndHome()
                }
                if (prevPrefs.showHiddenFiles != userPrefs.showHiddenFiles ||
                    prevPrefs.sortOption != userPrefs.sortOption
                ) {
                    reloadCurrentDirectory()
                }
            }
        }
        refreshAll()
    }

    fun refreshAll() {
        refreshStorageAndHome()
        refreshMediaLibraries()
    }

    fun refreshStorageAndHome() {
        viewModelScope.launch(Dispatchers.IO) {
            val hasAccess = storageEngine.hasAllFilesAccess()
            val volumes = storageEngine.discoverStorageVolumes(_uiState.value.prefs.safTreeUris)
            val usbList = storageEngine.scanUsbHardwareDevices()
            val recent = fileOps.scanRecentFiles(20)
            val breakdown = fileOps.scanStorageBreakdown()

            _uiState.update { state ->
                val updatedStack = if (state.browserStack.isEmpty()) {
                    val defaultVol = volumes.firstOrNull { it.isWritable } ?: volumes.firstOrNull()
                    if (defaultVol != null) listOf(volumeToLocation(defaultVol)) else emptyList()
                } else {
                    state.browserStack
                }
                state.copy(
                    hasAllFilesAccess = hasAccess,
                    storageVolumes = volumes,
                    usbHardwareDevices = usbList,
                    recentFiles = recent,
                    storageBreakdown = breakdown,
                    browserStack = updatedStack
                )
            }
            reloadCurrentDirectory()
        }
    }

    fun refreshMediaLibraries() {
        viewModelScope.launch(Dispatchers.IO) {
            val videos = fileOps.queryVideoLibrary()
            val audios = fileOps.queryAudioLibrary()
            _uiState.update { it.copy(videos = videos, audioTracks = audios) }
        }
    }

    // --- Mode, Theme & Preferences ---

    fun setAppMode(mode: AppMode) {
        viewModelScope.launch {
            prefsRepo.setAppMode(mode)
            val msg = if (mode == AppMode.SIMPLE) {
                "Switched to Simple Mode — clean everyday file browser"
            } else {
                "Switched to Advanced Mode — USB diagnostics & power tools enabled"
            }
            showMessage(msg)
        }
    }

    fun cycleThemeMode() {
        val next = when (_uiState.value.prefs.themeMode) {
            ThemeMode.SYSTEM -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.SYSTEM
        }
        setThemeMode(next)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun toggleViewLayout() {
        val next = if (_uiState.value.prefs.viewLayout == ViewLayout.LIST) ViewLayout.GRID else ViewLayout.LIST
        viewModelScope.launch { prefsRepo.setViewLayout(next) }
    }

    fun setSortOption(option: SortOption) {
        viewModelScope.launch { prefsRepo.setSortOption(option) }
    }

    fun setShowHiddenFiles(show: Boolean) {
        viewModelScope.launch { prefsRepo.setShowHiddenFiles(show) }
    }

    fun onSafTreeGranted(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                appContext.contentResolver.takePersistableUriPermission(uri, flags)
            }
            prefsRepo.addSafTreeUri(uri.toString())
            val doc = DocumentFile.fromTreeUri(appContext, uri)
            val label = doc?.name?.takeIf { it.isNotBlank() } ?: "USB OTG Drive"
            showMessage("Mounted '$label' with Read & Write access!")
            refreshStorageAndHome()
            // Immediately open the newly mounted USB drive in full-screen browser!
            val loc = DirectoryLocation(
                label = label,
                path = null,
                safUri = uri.toString(),
                rootVolumeId = uri.toString(),
                route = StorageRoute.SAF_DOCUMENT_TREE,
                isWritable = doc?.canWrite() ?: true
            )
            openRootLocation(loc)
        }
    }

    fun revokeSafTree(uriString: String) {
        viewModelScope.launch {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                appContext.contentResolver.releasePersistableUriPermission(Uri.parse(uriString), flags)
            }
            prefsRepo.removeSafTreeUri(uriString)
            showMessage("Unmounted SAF drive")
            refreshStorageAndHome()
        }
    }

    // --- Navigation & Full-Screen File Browser ---

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        if (tab == MainTab.FILES && _uiState.value.browserFiles.isEmpty()) {
            reloadCurrentDirectory()
        }
        if (tab == MainTab.VIDEO || tab == MainTab.AUDIO) {
            refreshMediaLibraries()
        }
    }

    fun openStorageVolume(volume: StorageVolumeInfo) {
        val loc = volumeToLocation(volume)
        openRootLocation(loc)
    }

    fun openCategory(category: FileCategory) {
        val loc = DirectoryLocation(
            label = category.label,
            path = null,
            safUri = null,
            rootVolumeId = "category_${category.name}",
            route = StorageRoute.POSIX_DIRECT,
            isWritable = false,
            categoryFilter = category
        )
        openRootLocation(loc)
    }

    private fun openRootLocation(location: DirectoryLocation) {
        _uiState.update {
            it.copy(
                selectedTab = MainTab.FILES,
                browserStack = listOf(location),
                selectedIds = emptySet(),
                browserSearchQuery = ""
            )
        }
        reloadCurrentDirectory()
    }

    fun openDirectory(entry: FileEntry) {
        if (!entry.isDirectory) return
        val parentLoc = _uiState.value.currentLocation
        val nextLoc = DirectoryLocation(
            label = entry.name,
            path = entry.path,
            safUri = entry.uriString,
            rootVolumeId = parentLoc?.rootVolumeId ?: "internal",
            route = entry.route,
            isWritable = entry.isWritable
        )
        _uiState.update {
            it.copy(
                selectedTab = MainTab.FILES,
                browserStack = it.browserStack + nextLoc,
                selectedIds = emptySet(),
                browserSearchQuery = ""
            )
        }
        reloadCurrentDirectory()
    }

    fun jumpToBreadcrumb(index: Int) {
        val stack = _uiState.value.browserStack
        if (index !in stack.indices) return
        _uiState.update {
            it.copy(
                browserStack = stack.take(index + 1),
                selectedIds = emptySet(),
                browserSearchQuery = ""
            )
        }
        reloadCurrentDirectory()
    }

    /**
     * Steps up one folder in the browser stack, clears selection, or returns to Home.
     * Returns true if back press was consumed.
     */
    fun handleBackPress(): Boolean {
        val state = _uiState.value
        if (state.activeViewer !is ViewerDestination.None) {
            closeViewer()
            return true
        }
        if (state.showNowPlayingSheet) {
            setShowNowPlaying(false)
            return true
        }
        if (state.infoSheetEntry != null) {
            closeInfoSheet()
            return true
        }
        if (state.selectedTab == MainTab.FILES) {
            if (state.selectedIds.isNotEmpty()) {
                clearSelection()
                return true
            }
            if (state.browserStack.size > 1) {
                _uiState.update {
                    it.copy(
                        browserStack = it.browserStack.dropLast(1),
                        browserSearchQuery = ""
                    )
                }
                reloadCurrentDirectory()
                return true
            }
            _uiState.update { it.copy(selectedTab = MainTab.HOME) }
            return true
        }
        if (state.selectedTab != MainTab.HOME) {
            _uiState.update { it.copy(selectedTab = MainTab.HOME) }
            return true
        }
        return false
    }

    fun updateBrowserSearch(query: String) {
        _uiState.update { it.copy(browserSearchQuery = query) }
        reloadCurrentDirectory()
    }

    fun reloadCurrentDirectory() {
        val loc = _uiState.value.currentLocation ?: return
        browserLoadJob?.cancel()
        browserLoadJob = viewModelScope.launch {
            _uiState.update { it.copy(browserLoading = true) }
            val prefs = _uiState.value.prefs
            val items = fileOps.listDirectory(
                location = loc,
                showHidden = prefs.showHiddenFiles,
                sortOption = prefs.sortOption,
                query = _uiState.value.browserSearchQuery
            )
            _uiState.update { it.copy(browserFiles = items, browserLoading = false) }
        }
    }

    // --- Selection & Clipboard ---

    fun toggleSelect(entry: FileEntry) {
        _uiState.update { st ->
            val next = st.selectedIds.toMutableSet()
            if (entry.id in next) next.remove(entry.id) else next.add(entry.id)
            st.copy(selectedIds = next)
        }
    }

    fun selectAll() {
        val allIds = _uiState.value.browserFiles.map { it.id }.toSet()
        _uiState.update { st ->
            if (st.selectedIds.size == allIds.size) st.copy(selectedIds = emptySet())
            else st.copy(selectedIds = allIds)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
    }

    fun getSelectedEntries(): List<FileEntry> {
        val ids = _uiState.value.selectedIds
        return _uiState.value.browserFiles.filter { it.id in ids }
    }

    fun copyToClipboard(entries: List<FileEntry>, isCut: Boolean) {
        if (entries.isEmpty()) return
        val label = _uiState.value.currentLocation?.label ?: "Storage"
        _uiState.update {
            it.copy(
                clipboard = ClipboardState(items = entries, isCut = isCut, sourceLabel = label),
                selectedIds = emptySet()
            )
        }
        val verb = if (isCut) "Ready to move" else "Copied"
        showMessage("$verb ${entries.size} item(s). Navigate anywhere and tap Paste Here.")
    }

    fun clearClipboard() {
        _uiState.update { it.copy(clipboard = ClipboardState()) }
    }

    // --- Fast Background File Operations ---

    fun pasteHere() {
        val state = _uiState.value
        val clip = state.clipboard
        val dest = state.currentLocation
        if (clip.isEmpty || dest == null) return
        if (dest.categoryFilter != null) {
            showMessage("Open Internal Storage, USB OTG, or a folder to paste files.")
            return
        }

        launchTransfer {
            val res = fileOps.copyOrMoveItems(
                sources = clip.items,
                destination = dest,
                isMove = clip.isCut,
                onProgress = { prog ->
                    _uiState.update { it.copy(transferProgress = prog.copy(isMinimized = it.transferProgress.isMinimized)) }
                }
            )
            res.fold(
                onSuccess = { summary ->
                    if (clip.isCut) clearClipboard()
                    finishTransfer(summary = summary, error = null)
                    reloadCurrentDirectory()
                    refreshStorageAndHome()
                },
                onFailure = { err ->
                    if (err is CancellationException) {
                        finishTransfer(summary = "Transfer cancelled", error = null)
                    } else {
                        finishTransfer(summary = null, error = err.message ?: "Transfer failed")
                    }
                    reloadCurrentDirectory()
                }
            )
        }
    }

    fun createNewFolder(name: String) {
        val loc = _uiState.value.currentLocation ?: return
        viewModelScope.launch {
            fileOps.createFolder(loc, name).fold(
                onSuccess = { created ->
                    showMessage("Created folder '$created'")
                    reloadCurrentDirectory()
                },
                onFailure = { err ->
                    showMessage(err.message ?: "Failed to create folder")
                }
            )
        }
    }

    fun renameEntry(entry: FileEntry, newName: String) {
        viewModelScope.launch {
            fileOps.renameItem(entry, newName).fold(
                onSuccess = { renamed ->
                    showMessage("Renamed to '$renamed'")
                    clearSelection()
                    reloadCurrentDirectory()
                },
                onFailure = { err ->
                    showMessage(err.message ?: "Rename failed")
                }
            )
        }
    }

    fun deleteEntries(entries: List<FileEntry>) {
        if (entries.isEmpty()) return
        clearSelection()
        launchTransfer {
            val res = fileOps.deleteItems(entries) { prog ->
                _uiState.update { it.copy(transferProgress = prog.copy(isMinimized = it.transferProgress.isMinimized)) }
            }
            res.fold(
                onSuccess = { summary ->
                    finishTransfer(summary = summary, error = null)
                    reloadCurrentDirectory()
                    refreshStorageAndHome()
                },
                onFailure = { err ->
                    finishTransfer(summary = null, error = err.message ?: "Delete failed")
                    reloadCurrentDirectory()
                }
            )
        }
    }

    fun compressEntries(entries: List<FileEntry>, archiveName: String, asTarGz: Boolean) {
        val dest = _uiState.value.currentLocation ?: return
        if (entries.isEmpty()) return
        clearSelection()
        launchTransfer {
            val res = archiveEngine.createArchive(entries, dest, archiveName, asTarGz) { prog ->
                _uiState.update { it.copy(transferProgress = prog.copy(isMinimized = it.transferProgress.isMinimized)) }
            }
            res.fold(
                onSuccess = { summary ->
                    finishTransfer(summary = summary, error = null)
                    reloadCurrentDirectory()
                },
                onFailure = { err ->
                    finishTransfer(summary = null, error = err.message ?: "Compression failed")
                }
            )
        }
    }

    fun extractArchiveHere(archiveEntry: FileEntry) {
        val dest = _uiState.value.currentLocation?.takeIf { it.categoryFilter == null }
            ?: archiveEntry.parentPath?.let { parent ->
                DirectoryLocation(label = "Extracted", path = parent, route = StorageRoute.POSIX_DIRECT, isWritable = true)
            }
            ?: DirectoryLocation(
                label = "Matrix Workspace",
                path = storageEngine.ensureDemoWorkspaceSeeded().absolutePath,
                route = StorageRoute.APP_SANDBOX,
                isWritable = true
            )

        closeViewer()
        launchTransfer {
            val res = archiveEngine.extractArchive(archiveEntry, dest) { prog ->
                _uiState.update { it.copy(transferProgress = prog.copy(isMinimized = it.transferProgress.isMinimized)) }
            }
            res.fold(
                onSuccess = { summary ->
                    finishTransfer(summary = summary, error = null)
                    reloadCurrentDirectory()
                },
                onFailure = { err ->
                    finishTransfer(summary = null, error = err.message ?: "Extraction failed")
                }
            )
        }
    }

    fun cancelActiveTransfer() {
        activeTransferJob?.cancel()
        activeTransferJob = null
        _uiState.update { it.copy(transferProgress = TransferProgress()) }
        showMessage("Transfer cancelled")
    }

    fun setTransferMinimized(minimized: Boolean) {
        _uiState.update { st -> st.copy(transferProgress = st.transferProgress.copy(isMinimized = minimized)) }
    }

    fun dismissTransferStatus() {
        _uiState.update { it.copy(transferProgress = TransferProgress()) }
    }

    private fun launchTransfer(block: suspend () -> Unit) {
        if (activeTransferJob?.isActive == true) {
            showMessage("A file operation is already running.")
            return
        }
        activeTransferJob = viewModelScope.launch { block() }
    }

    private fun finishTransfer(summary: String?, error: String?) {
        _uiState.update {
            it.copy(
                transferProgress = TransferProgress(
                    isRunning = false,
                    completedSummary = summary,
                    errorMessage = error
                )
            )
        }
        if (error != null) showMessage(error) else if (summary != null) showMessage(summary)
    }

    // --- File Opening & Super-App Viewers ---

    fun openFile(entry: FileEntry) {
        if (entry.isDirectory) {
            openDirectory(entry)
            return
        }
        val ext = entry.extension.lowercase()
        when {
            entry.category == FileCategory.VIDEOS -> {
                val uriStr = entry.uriString ?: entry.path?.let { Uri.fromFile(File(it)).toString() } ?: return
                openVideo(uriStr, entry.name, entry.path)
            }
            entry.category == FileCategory.AUDIO -> {
                val uriStr = entry.uriString ?: entry.path?.let { Uri.fromFile(File(it)).toString() } ?: return
                val track = AudioTrack(
                    id = entry.id,
                    title = entry.name.substringBeforeLast('.'),
                    artist = "Local File",
                    album = entry.parentPath?.substringAfterLast('/') ?: "Storage",
                    folderName = entry.parentPath?.substringAfterLast('/') ?: "Storage",
                    folderPath = entry.parentPath ?: "",
                    uriString = uriStr,
                    filePath = entry.path,
                    durationMs = 0L,
                    sizeBytes = entry.sizeBytes,
                    dateAddedSec = entry.lastModified / 1000L
                )
                audioController.playQueue(listOf(track), 0)
                setShowNowPlaying(true)
            }
            entry.category == FileCategory.IMAGES -> {
                val siblings = _uiState.value.browserFiles.filter { it.category == FileCategory.IMAGES }
                    .ifEmpty { listOf(entry) }
                _uiState.update { it.copy(activeViewer = ViewerDestination.ImageViewer(entry, siblings)) }
            }
            ext == "pdf" -> {
                _uiState.update { it.copy(activeViewer = ViewerDestination.PdfViewer(entry)) }
            }
            ext == "apk" -> {
                _uiState.update { it.copy(activeViewer = ViewerDestination.ApkInspector(entry)) }
            }
            FormatUtils.isArchiveExtension(ext) -> {
                _uiState.update { it.copy(activeViewer = ViewerDestination.ArchiveExplorer(entry)) }
            }
            FormatUtils.isDocumentViewableExtension(ext) -> {
                _uiState.update { it.copy(activeViewer = ViewerDestination.DocumentViewer(entry)) }
            }
            else -> {
                // In Advanced Mode allow viewing unknown files as raw text/document; otherwise open externally
                if (_uiState.value.isAdvancedMode && entry.sizeBytes < 2 * 1024 * 1024) {
                    _uiState.update { it.copy(activeViewer = ViewerDestination.DocumentViewer(entry)) }
                } else {
                    openExternally(entry)
                }
            }
        }
    }

    fun openVideo(uriString: String, title: String, filePath: String? = null) {
        // Pause background audio when launching video player
        if (audioController.state.value.isPlaying) {
            audioController.togglePlayPause()
        }
        _uiState.update {
            it.copy(activeViewer = ViewerDestination.VideoPlayer(uriString, title, filePath))
        }
    }

    fun openArchiveFromApk(entry: FileEntry) {
        _uiState.update { it.copy(activeViewer = ViewerDestination.ArchiveExplorer(entry)) }
    }

    fun closeViewer() {
        _uiState.update { it.copy(activeViewer = ViewerDestination.None) }
    }

    fun setShowNowPlaying(show: Boolean) {
        _uiState.update { it.copy(showNowPlayingSheet = show) }
    }

    fun inspectApk(entry: FileEntry): ApkDetails {
        val pm = appContext.packageManager
        val path = entry.path
        val pkgInfo = if (path != null) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(
                        path,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(path, PackageManager.GET_PERMISSIONS)
                }
            }.getOrNull()
        } else null

        val appInfo = pkgInfo?.applicationInfo?.apply {
            if (path != null) {
                sourceDir = path
                publicSourceDir = path
            }
        }
        val label = appInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
            ?: entry.name.substringBeforeLast('.')
        val verCode = if (pkgInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
            else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
        } else 0L

        return ApkDetails(
            fileName = entry.name,
            appLabel = label,
            packageName = pkgInfo?.packageName ?: "Inspect APK via Archive Explorer",
            versionName = pkgInfo?.versionName ?: "Unknown",
            versionCode = verCode,
            sizeBytes = entry.sizeBytes,
            permissions = pkgInfo?.requestedPermissions?.toList().orEmpty(),
            fileEntry = entry
        )
    }

    fun openExternally(entry: FileEntry) {
        runCatching {
            val uri = resolveShareableUri(entry) ?: return
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, entry.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(Intent.createChooser(intent, "Open ${entry.name}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure {
            showMessage("No external app found to open '${entry.name}'")
        }
    }

    fun shareEntry(entry: FileEntry) {
        runCatching {
            val uri = resolveShareableUri(entry) ?: return
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = entry.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            appContext.startActivity(Intent.createChooser(intent, "Share ${entry.name}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure {
            showMessage("Could not share '${entry.name}'")
        }
    }

    private fun resolveShareableUri(entry: FileEntry): Uri? {
        return when {
            entry.uriString != null -> Uri.parse(entry.uriString)
            entry.path != null -> FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                File(entry.path)
            )
            else -> null
        }
    }

    // --- File Info & Checksums ---

    fun openInfoSheet(entry: FileEntry) {
        _uiState.update { it.copy(infoSheetEntry = entry, infoChecksum = null, checksumLoading = false) }
    }

    fun closeInfoSheet() {
        _uiState.update { it.copy(infoSheetEntry = null, infoChecksum = null, checksumLoading = false) }
    }

    fun computeInfoChecksums() {
        val entry = _uiState.value.infoSheetEntry ?: return
        if (entry.isDirectory) return
        viewModelScope.launch {
            _uiState.update { it.copy(checksumLoading = true) }
            fileOps.computeChecksums(entry).fold(
                onSuccess = { res -> _uiState.update { it.copy(infoChecksum = res, checksumLoading = false) } },
                onFailure = { err ->
                    _uiState.update { it.copy(checksumLoading = false) }
                    showMessage(err.message ?: "Hash calculation failed")
                }
            )
        }
    }

    // --- Offline Audio Playlists ---

    fun createPlaylist(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val updated = _uiState.value.prefs.playlists + AudioPlaylist(
                id = UUID.randomUUID().toString(),
                name = clean,
                trackIds = emptyList()
            )
            prefsRepo.savePlaylists(updated)
            showMessage("Created playlist '$clean'")
        }
    }

    fun addTrackToPlaylist(playlistId: String, track: AudioTrack) {
        viewModelScope.launch {
            val updated = _uiState.value.prefs.playlists.map { pl ->
                if (pl.id == playlistId && track.id !in pl.trackIds) {
                    pl.copy(trackIds = pl.trackIds + track.id)
                } else pl
            }
            prefsRepo.savePlaylists(updated)
            showMessage("Added '${track.title}' to playlist")
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            val updated = _uiState.value.prefs.playlists.filterNot { it.id == playlistId }
            prefsRepo.savePlaylists(updated)
            showMessage("Playlist deleted")
        }
    }

    // --- Document & Archive Helpers ---

    suspend fun loadDocument(entry: FileEntry): Result<ParsedDocumentContent> = documentParser.loadDocument(entry)

    suspend fun saveDocument(entry: FileEntry, content: String): Result<Unit> = documentParser.saveTextDocument(entry, content)

    suspend fun inspectArchive(entry: FileEntry): Result<List<ArchiveEntryInfo>> = archiveEngine.inspectArchive(entry)

    fun showMessage(msg: String) {
        _uiState.update { it.copy(snackbarMessage = msg) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun volumeToLocation(volume: StorageVolumeInfo): DirectoryLocation {
        return DirectoryLocation(
            label = volume.label,
            path = if (volume.safTreeUri == null) volume.path else null,
            safUri = volume.safTreeUri,
            rootVolumeId = volume.id,
            route = volume.writeRoute,
            isWritable = volume.isWritable
        )
    }

    override fun onCleared() {
        super.onCleared()
        activeTransferJob?.cancel()
        audioController.release()
    }
}
