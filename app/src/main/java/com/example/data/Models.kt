package com.example.data

import androidx.compose.runtime.Immutable

enum class AppMode {
    SIMPLE,
    ADVANCED
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

enum class ViewLayout {
    LIST,
    GRID
}

enum class SortOption(val label: String) {
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    DATE_DESC("Newest First"),
    SIZE_DESC("Largest First"),
    TYPE_ASC("Type / Extension")
}

enum class MainTab(val label: String) {
    HOME("Home"),
    FILES("Files"),
    VIDEO("Video"),
    AUDIO("Audio"),
    TOOLS("Tools")
}

enum class StorageRoute(val label: String) {
    POSIX_DIRECT("Direct POSIX"),
    SAF_DOCUMENT_TREE("SAF Tree (OTG R/W)"),
    APP_SANDBOX("App Workspace"),
    READ_ONLY_NEEDS_SAF("Read-Only (Needs SAF)")
}

@Immutable
data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val subtitle: String,
    val path: String?,
    val safTreeUri: String?,
    val totalBytes: Long,
    val freeBytes: Long,
    val isRemovable: Boolean,
    val isUsbOtg: Boolean,
    val fileSystemType: String,
    val writeRoute: StorageRoute,
    val isWritable: Boolean,
    val storageUuid: String? = null
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Immutable
data class UsbHardwareInfo(
    val deviceId: Int,
    val deviceName: String,
    val productName: String,
    val manufacturerName: String,
    val vendorIdHex: String,
    val productIdHex: String,
    val deviceClassLabel: String,
    val isMassStorage: Boolean,
    val interfaceCount: Int
)

enum class FileCategory(val label: String) {
    IMAGES("Images"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    APKS("APKs"),
    ARCHIVES("Archives"),
    DOWNLOADS("Downloads"),
    LARGE_FILES("Large Files")
}

@Immutable
data class FileEntry(
    val id: String,
    val name: String,
    val path: String?,
    val uriString: String?,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val childCount: Int = 0,
    val lastModified: Long,
    val mimeType: String,
    val extension: String,
    val category: FileCategory?,
    val route: StorageRoute,
    val isWritable: Boolean,
    val isHidden: Boolean,
    val parentPath: String? = null,
    val permissionsString: String = "rw-"
)

@Immutable
data class DirectoryLocation(
    val label: String,
    val path: String? = null,
    val safUri: String? = null,
    val rootVolumeId: String = "internal",
    val route: StorageRoute = StorageRoute.POSIX_DIRECT,
    val isWritable: Boolean = true,
    val categoryFilter: FileCategory? = null
)

@Immutable
data class ClipboardState(
    val items: List<FileEntry> = emptyList(),
    val isCut: Boolean = false,
    val sourceLabel: String = ""
) {
    val isEmpty: Boolean get() = items.isEmpty()
    val count: Int get() = items.size
}

enum class TransferOperation(val label: String) {
    COPY("Copying"),
    MOVE("Moving"),
    DELETE("Deleting"),
    COMPRESS("Compressing"),
    EXTRACT("Extracting")
}

@Immutable
data class TransferProgress(
    val operation: TransferOperation = TransferOperation.COPY,
    val isRunning: Boolean = false,
    val isMinimized: Boolean = false,
    val currentFileName: String = "",
    val filesDone: Int = 0,
    val filesTotal: Int = 0,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = 0L,
    val errorMessage: String? = null,
    val completedSummary: String? = null
) {
    val fraction: Float
        get() = when {
            bytesTotal > 0L -> (bytesDone.toFloat() / bytesTotal.toFloat()).coerceIn(0f, 1f)
            filesTotal > 0 -> (filesDone.toFloat() / filesTotal.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
    val percent: Int get() = (fraction * 100f).toInt().coerceIn(0, 100)
}

@Immutable
data class AudioTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val folderName: String,
    val folderPath: String,
    val uriString: String,
    val filePath: String?,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long
)

@Immutable
data class AudioPlaylist(
    val id: String,
    val name: String,
    val trackIds: List<String>
)

enum class AudioSubTab(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    FOLDERS("Folders"),
    PLAYLISTS("Playlists")
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

@Immutable
data class AudioPlayerState(
    val currentTrack: AudioTrack? = null,
    val queue: List<AudioTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val sleepTimerMinutes: Int = 0,
    val sleepTimerRemainingSec: Long = 0L,
    val eqEnabled: Boolean = false,
    val eqBandLevels: List<Int> = listOf(0, 0, 0, 0, 0),
    val eqBandFreqsHz: List<Int> = listOf(60, 230, 910, 3600, 14000),
    val eqMinLevelMb: Int = -1500,
    val eqMaxLevelMb: Int = 1500,
    val eqPresetName: String = "Flat",
    val bassBoostStrength: Int = 0
)

@Immutable
data class VideoItem(
    val id: String,
    val title: String,
    val folderName: String,
    val uriString: String,
    val filePath: String?,
    val durationMs: Long,
    val sizeBytes: Long,
    val resolution: String,
    val dateAddedSec: Long
)

@Immutable
data class ArchiveEntryInfo(
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val compressedBytes: Long
)

@Immutable
data class ApkDetails(
    val fileName: String,
    val appLabel: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val sizeBytes: Long,
    val permissions: List<String>,
    val fileEntry: FileEntry
)

@Immutable
data class StorageBreakdownItem(
    val category: FileCategory,
    val fileCount: Int,
    val totalBytes: Long
)

@Immutable
data class ChecksumResult(
    val md5: String,
    val sha256: String
)

sealed class ViewerDestination {
    data object None : ViewerDestination()
    data class VideoPlayer(
        val uriString: String,
        val title: String,
        val filePath: String? = null
    ) : ViewerDestination()
    data class ImageViewer(
        val entry: FileEntry,
        val siblingImages: List<FileEntry>
    ) : ViewerDestination()
    data class PdfViewer(val entry: FileEntry) : ViewerDestination()
    data class DocumentViewer(val entry: FileEntry) : ViewerDestination()
    data class ArchiveExplorer(val entry: FileEntry) : ViewerDestination()
    data class ApkInspector(val entry: FileEntry) : ViewerDestination()
}
