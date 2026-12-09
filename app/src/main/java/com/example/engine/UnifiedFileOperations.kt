package com.example.engine

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.data.AudioTrack
import com.example.data.ChecksumResult
import com.example.data.DirectoryLocation
import com.example.data.FileCategory
import com.example.data.FileEntry
import com.example.data.SortOption
import com.example.data.StorageBreakdownItem
import com.example.data.StorageRoute
import com.example.data.TransferOperation
import com.example.data.TransferProgress
import com.example.data.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

class UnifiedFileOperations(private val context: Context) {

    companion object {
        // 256 KB buffer dramatically outperforms tiny 4KB buffers on USB OTG & Flash storage
        private const val IO_BUFFER_SIZE = 256 * 1024
        private const val PROGRESS_THROTTLE_MS = 150L
    }

    suspend fun listDirectory(
        location: DirectoryLocation,
        showHidden: Boolean,
        sortOption: SortOption,
        query: String = ""
    ): List<FileEntry> = withContext(Dispatchers.IO) {
        val raw = when {
            location.categoryFilter != null -> scanCategory(location.categoryFilter)
            location.safUri != null -> listSafDirectory(location.safUri, showHidden)
            location.path != null -> listPosixDirectory(location.path, location.route, showHidden)
            else -> emptyList()
        }
        val filtered = if (query.isBlank()) {
            raw
        } else {
            val q = query.trim().lowercase()
            raw.filter { it.name.lowercase().contains(q) }
        }
        sortEntries(filtered, sortOption)
    }

    private fun listPosixDirectory(
        dirPath: String,
        route: StorageRoute,
        showHidden: Boolean
    ): List<FileEntry> {
        val dir = File(dirPath)
        val children = dir.listFiles() ?: return emptyList()
        return children.mapNotNull { file ->
            val hidden = file.name.startsWith(".") || file.isHidden
            if (!showHidden && hidden) return@mapNotNull null
            fileToEntry(file, route)
        }
    }

    private fun listSafDirectory(treeUriString: String, showHidden: Boolean): List<FileEntry> {
        val uri = Uri.parse(treeUriString)
        val doc = DocumentFile.fromTreeUri(context, uri) ?: return emptyList()
        val children = runCatching { doc.listFiles() }.getOrDefault(emptyArray())
        return children.mapNotNull { child ->
            val name = child.name ?: return@mapNotNull null
            val hidden = name.startsWith(".")
            if (!showHidden && hidden) return@mapNotNull null
            val isDir = child.isDirectory
            val ext = if (isDir) "" else FormatUtils.getExtension(name)
            FileEntry(
                id = child.uri.toString(),
                name = name,
                path = null,
                uriString = child.uri.toString(),
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else child.length(),
                childCount = 0, // Avoid slow nested Binder IPC per row on SAF
                lastModified = child.lastModified(),
                mimeType = child.type ?: FormatUtils.guessMimeType(name),
                extension = ext,
                category = FormatUtils.classifyCategory(name, isDir),
                route = StorageRoute.SAF_DOCUMENT_TREE,
                isWritable = child.canWrite(),
                isHidden = hidden,
                parentPath = treeUriString,
                permissionsString = if (child.canWrite()) "rw- (SAF)" else "r-- (SAF)"
            )
        }
    }

    fun fileToEntry(file: File, route: StorageRoute = StorageRoute.POSIX_DIRECT): FileEntry {
        val isDir = file.isDirectory
        val name = file.name
        val ext = if (isDir) "" else FormatUtils.getExtension(name)
        val childCount = if (isDir) runCatching { file.list()?.size ?: 0 }.getOrDefault(0) else 0
        val perm = buildString {
            append(if (file.canRead()) 'r' else '-')
            append(if (file.canWrite()) 'w' else '-')
            append(if (file.canExecute()) 'x' else '-')
        }
        return FileEntry(
            id = file.absolutePath,
            name = name,
            path = file.absolutePath,
            uriString = null,
            isDirectory = isDir,
            sizeBytes = if (isDir) 0L else file.length(),
            childCount = childCount,
            lastModified = file.lastModified(),
            mimeType = if (isDir) "inode/directory" else FormatUtils.guessMimeType(name),
            extension = ext,
            category = FormatUtils.classifyCategory(name, isDir),
            route = if (file.canWrite()) route else StorageRoute.READ_ONLY_NEEDS_SAF,
            isWritable = file.canWrite(),
            isHidden = name.startsWith(".") || file.isHidden,
            parentPath = file.parent,
            permissionsString = perm
        )
    }

    private fun sortEntries(list: List<FileEntry>, sortOption: SortOption): List<FileEntry> {
        val comparator: Comparator<FileEntry> = when (sortOption) {
            SortOption.NAME_ASC -> compareBy<FileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() }
            SortOption.NAME_DESC -> compareBy<FileEntry> { !it.isDirectory }.thenByDescending { it.name.lowercase() }
            SortOption.DATE_DESC -> compareBy<FileEntry> { !it.isDirectory }.thenByDescending { it.lastModified }
            SortOption.SIZE_DESC -> compareBy<FileEntry> { !it.isDirectory }.thenByDescending { it.sizeBytes }
            SortOption.TYPE_ASC -> compareBy<FileEntry> { !it.isDirectory }.thenBy { it.extension }.thenBy { it.name.lowercase() }
        }
        return list.sortedWith(comparator)
    }

    suspend fun createFolder(location: DirectoryLocation, folderName: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanName = folderName.trim().replace("/", "_")
        if (cleanName.isBlank()) return@withContext Result.failure(IllegalArgumentException("Folder name cannot be empty"))

        runCatching {
            if (location.safUri != null) {
                val parent = DocumentFile.fromTreeUri(context, Uri.parse(location.safUri))
                    ?: error("SAF folder not accessible. Re-mount USB drive.")
                if (!parent.canWrite()) error("USB Drive is read-only. Tap Mount USB Drive to grant write permission.")
                val created = parent.createDirectory(cleanName)
                    ?: error("Could not create folder on USB drive.")
                created.name ?: cleanName
            } else if (location.path != null) {
                val parent = File(location.path)
                if (!parent.canWrite()) error("Directory is read-only. Grant All Files Access or mount via USB SAF.")
                val target = File(parent, cleanName)
                if (target.exists()) error("Folder '$cleanName' already exists.")
                if (!target.mkdirs()) error("Failed to create folder '$cleanName'.")
                target.name
            } else {
                error("Cannot create folder in category view. Open a storage folder first.")
            }
        }
    }

    suspend fun renameItem(entry: FileEntry, newName: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanName = newName.trim().replace("/", "_")
        if (cleanName.isBlank()) return@withContext Result.failure(IllegalArgumentException("Name cannot be empty"))

        runCatching {
            if (entry.uriString != null) {
                val doc = DocumentFile.fromSingleUri(context, Uri.parse(entry.uriString))
                    ?: DocumentFile.fromTreeUri(context, Uri.parse(entry.uriString))
                    ?: error("File not found via SAF")
                if (!doc.renameTo(cleanName)) error("Rename failed on USB/SAF drive.")
                cleanName
            } else if (entry.path != null) {
                val src = File(entry.path)
                val dst = File(src.parentFile, cleanName)
                if (dst.exists()) error("'$cleanName' already exists.")
                if (!src.renameTo(dst)) error("Rename failed. Ensure write permission is granted.")
                cleanName
            } else {
                error("Invalid file entry.")
            }
        }
    }

    suspend fun deleteItems(
        items: List<FileEntry>,
        onProgress: (TransferProgress) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val total = items.size
            var done = 0
            var lastEmit = 0L

            for (item in items) {
                currentCoroutineContext().ensureActive()
                val now = SystemClock.elapsedRealtime()
                if (now - lastEmit >= PROGRESS_THROTTLE_MS || done == 0) {
                    lastEmit = now
                    onProgress(
                        TransferProgress(
                            operation = TransferOperation.DELETE,
                            isRunning = true,
                            currentFileName = item.name,
                            filesDone = done,
                            filesTotal = total
                        )
                    )
                }

                val deleted = if (item.uriString != null) {
                    val doc = DocumentFile.fromSingleUri(context, Uri.parse(item.uriString))
                        ?: DocumentFile.fromTreeUri(context, Uri.parse(item.uriString))
                    doc?.delete() == true
                } else if (item.path != null) {
                    val file = File(item.path)
                    if (file.isDirectory) file.deleteRecursively() else file.delete()
                } else {
                    false
                }

                if (!deleted) {
                    error("Could not delete '${item.name}'. Check write access or mount USB via SAF.")
                }
                done++
            }
            "Deleted $done item(s)"
        }
    }

    suspend fun copyOrMoveItems(
        sources: List<FileEntry>,
        destination: DirectoryLocation,
        isMove: Boolean,
        onProgress: (TransferProgress) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val op = if (isMove) TransferOperation.MOVE else TransferOperation.COPY
        runCatching {
            if (destination.path == null && destination.safUri == null) {
                error("Navigate into Internal Storage, USB OTG, or a folder before pasting.")
            }

            // 1. Pre-scan total files & bytes for accurate progress + free-space check
            var totalBytes = 0L
            var totalFiles = 0
            for (src in sources) {
                currentCoroutineContext().ensureActive()
                val (cnt, sz) = measureSourceSize(src)
                totalFiles += cnt
                totalBytes += sz
            }

            // 2. Verify destination free space (for POSIX paths)
            if (destination.path != null) {
                val destDir = File(destination.path)
                if (!destDir.canWrite()) {
                    error("Destination is read-only. Grant All Files Access or mount USB drive with SAF.")
                }
                val freeBytes = runCatching { StatFs(destDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
                if (totalBytes > 0L && totalBytes > freeBytes - (4L * 1024L * 1024L)) {
                    error("Not enough free space. Need ${FormatUtils.formatBytes(totalBytes)}, available ${FormatUtils.formatBytes(freeBytes)}.")
                }
            } else if (destination.safUri != null) {
                val destDoc = DocumentFile.fromTreeUri(context, Uri.parse(destination.safUri))
                    ?: error("USB OTG destination not accessible. Re-mount drive.")
                if (!destDoc.canWrite()) {
                    error("USB OTG drive is read-only. Re-mount with write permission.")
                }
            }

            val startTime = SystemClock.elapsedRealtime()
            var lastEmit = 0L
            var bytesDone = 0L
            var filesDone = 0

            fun emitProgress(currentName: String, force: Boolean = false) {
                val now = SystemClock.elapsedRealtime()
                if (!force && now - lastEmit < PROGRESS_THROTTLE_MS) return
                lastEmit = now
                val elapsedSec = ((now - startTime).coerceAtLeast(1L)) / 1000.0
                val speed = (bytesDone / elapsedSec).toLong()
                val remainingBytes = (totalBytes - bytesDone).coerceAtLeast(0L)
                val eta = if (speed > 0L) remainingBytes / speed else 0L
                onProgress(
                    TransferProgress(
                        operation = op,
                        isRunning = true,
                        currentFileName = currentName,
                        filesDone = filesDone,
                        filesTotal = totalFiles.coerceAtLeast(1),
                        bytesDone = bytesDone,
                        bytesTotal = totalBytes,
                        speedBytesPerSec = speed,
                        etaSeconds = eta
                    )
                )
            }

            emitProgress(sources.firstOrNull()?.name ?: "", force = true)

            if (destination.path != null) {
                val destDir = File(destination.path)
                val existing = destDir.list()?.toMutableSet() ?: mutableSetOf()
                for (src in sources) {
                    currentCoroutineContext().ensureActive()
                    // Prevent pasting folder into itself
                    if (src.isDirectory && src.path != null &&
                        (destDir.absolutePath == src.path || destDir.absolutePath.startsWith(src.path + File.separator))
                    ) {
                        error("Cannot ${op.label.lowercase()} folder '${src.name}' into itself.")
                    }
                    val targetName = FormatUtils.resolveNonCollidingName(src.name, existing)
                    existing.add(targetName)
                    val targetFile = File(destDir, targetName)

                    // Fast O(1) atomic rename for same-filesystem POSIX move!
                    if (isMove && src.path != null) {
                        val srcFile = File(src.path)
                        if (srcFile.renameTo(targetFile)) {
                            val (cnt, sz) = measureSourceSize(src.copy(path = targetFile.absolutePath))
                            filesDone += cnt
                            bytesDone += sz
                            emitProgress(targetName, force = true)
                            continue
                        }
                    }

                    copyEntryToPosix(
                        source = src,
                        target = targetFile,
                        onFileStart = { name -> emitProgress(name) },
                        onChunk = { delta ->
                            bytesDone += delta
                            emitProgress(src.name)
                        },
                        onFileComplete = { filesDone++ }
                    )

                    if (isMove) {
                        deleteSingleSource(src)
                    }
                }
            } else if (destination.safUri != null) {
                val destDoc = DocumentFile.fromTreeUri(context, Uri.parse(destination.safUri))
                    ?: error("SAF destination unavailable.")
                // Pre-index destination children ONCE to avoid O(N^2) DocumentFile.findFile IPC calls!
                val existingNames = destDoc.listFiles().mapNotNull { it.name }.toMutableSet()
                for (src in sources) {
                    currentCoroutineContext().ensureActive()
                    val targetName = FormatUtils.resolveNonCollidingName(src.name, existingNames)
                    existingNames.add(targetName)
                    copyEntryToSaf(
                        source = src,
                        destParentDoc = destDoc,
                        targetName = targetName,
                        onFileStart = { name -> emitProgress(name) },
                        onChunk = { delta ->
                            bytesDone += delta
                            emitProgress(src.name)
                        },
                        onFileComplete = { filesDone++ }
                    )
                    if (isMove) {
                        deleteSingleSource(src)
                    }
                }
            }

            emitProgress("Done", force = true)
            val verb = if (isMove) "Moved" else "Copied"
            "$verb ${sources.size} item(s) (${FormatUtils.formatBytes(totalBytes)})"
        }
    }

    private suspend fun copyEntryToPosix(
        source: FileEntry,
        target: File,
        onFileStart: (String) -> Unit,
        onChunk: (Long) -> Unit,
        onFileComplete: () -> Unit
    ) {
        currentCoroutineContext().ensureActive()
        if (source.isDirectory) {
            target.mkdirs()
            if (source.path != null) {
                val children = File(source.path).listFiles().orEmpty()
                for (child in children) {
                    copyEntryToPosix(
                        source = fileToEntry(child, source.route),
                        target = File(target, child.name),
                        onFileStart = onFileStart,
                        onChunk = onChunk,
                        onFileComplete = onFileComplete
                    )
                }
            } else if (source.uriString != null) {
                val doc = DocumentFile.fromTreeUri(context, Uri.parse(source.uriString))
                doc?.listFiles().orEmpty().forEach { child ->
                    val childName = child.name ?: return@forEach
                    val childEntry = FileEntry(
                        id = child.uri.toString(),
                        name = childName,
                        path = null,
                        uriString = child.uri.toString(),
                        isDirectory = child.isDirectory,
                        sizeBytes = child.length(),
                        lastModified = child.lastModified(),
                        mimeType = child.type ?: FormatUtils.guessMimeType(childName),
                        extension = FormatUtils.getExtension(childName),
                        category = null,
                        route = StorageRoute.SAF_DOCUMENT_TREE,
                        isWritable = child.canWrite(),
                        isHidden = false
                    )
                    copyEntryToPosix(childEntry, File(target, childName), onFileStart, onChunk, onFileComplete)
                }
            }
            return
        }

        onFileStart(source.name)
        try {
            if (source.path != null) {
                // Ultra-fast FileChannel chunked zero-copy transfer for POSIX -> POSIX
                FileInputStream(File(source.path)).use { fis ->
                    FileOutputStream(target).use { fos ->
                        val inCh = fis.channel
                        val outCh = fos.channel
                        val totalSize = inCh.size()
                        var pos = 0L
                        val chunkLimit = 1024L * 1024L // 1 MB transferTo bursts for responsiveness + max throughput
                        while (pos < totalSize) {
                            currentCoroutineContext().ensureActive()
                            val transferred = inCh.transferTo(pos, minOf(chunkLimit, totalSize - pos), outCh)
                            if (transferred <= 0L) break
                            pos += transferred
                            onChunk(transferred)
                        }
                    }
                }
            } else if (source.uriString != null) {
                val input = context.contentResolver.openInputStream(Uri.parse(source.uriString))
                    ?: error("Cannot read '${source.name}'")
                input.use { ins ->
                    BufferedOutputStream(FileOutputStream(target), IO_BUFFER_SIZE).use { outs ->
                        streamCopyBuffered(ins, outs, onChunk)
                    }
                }
            }
            onFileComplete()
        } catch (t: Throwable) {
            runCatching { target.delete() }
            throw t
        }
    }

    private suspend fun copyEntryToSaf(
        source: FileEntry,
        destParentDoc: DocumentFile,
        targetName: String,
        onFileStart: (String) -> Unit,
        onChunk: (Long) -> Unit,
        onFileComplete: () -> Unit
    ) {
        currentCoroutineContext().ensureActive()
        if (source.isDirectory) {
            val newDir = destParentDoc.createDirectory(targetName)
                ?: error("Could not create directory '$targetName' on USB drive.")
            if (source.path != null) {
                File(source.path).listFiles().orEmpty().forEach { child ->
                    copyEntryToSaf(
                        source = fileToEntry(child, source.route),
                        destParentDoc = newDir,
                        targetName = child.name,
                        onFileStart = onFileStart,
                        onChunk = onChunk,
                        onFileComplete = onFileComplete
                    )
                }
            } else if (source.uriString != null) {
                val srcDoc = DocumentFile.fromTreeUri(context, Uri.parse(source.uriString))
                srcDoc?.listFiles().orEmpty().forEach { child ->
                    val childName = child.name ?: return@forEach
                    val childEntry = FileEntry(
                        id = child.uri.toString(),
                        name = childName,
                        path = null,
                        uriString = child.uri.toString(),
                        isDirectory = child.isDirectory,
                        sizeBytes = child.length(),
                        lastModified = child.lastModified(),
                        mimeType = child.type ?: FormatUtils.guessMimeType(childName),
                        extension = FormatUtils.getExtension(childName),
                        category = null,
                        route = StorageRoute.SAF_DOCUMENT_TREE,
                        isWritable = child.canWrite(),
                        isHidden = false
                    )
                    copyEntryToSaf(childEntry, newDir, childName, onFileStart, onChunk, onFileComplete)
                }
            }
            return
        }

        onFileStart(source.name)
        val mime = FormatUtils.guessMimeType(targetName)
        val newFile = destParentDoc.createFile(mime, targetName)
            ?: error("Could not create file '$targetName' on USB OTG drive.")

        try {
            val input: InputStream = when {
                source.path != null -> BufferedInputStream(FileInputStream(File(source.path)), IO_BUFFER_SIZE)
                source.uriString != null -> context.contentResolver.openInputStream(Uri.parse(source.uriString))
                    ?: error("Cannot open '${source.name}'")
                else -> error("Unknown file source")
            }
            val rawOut = context.contentResolver.openOutputStream(newFile.uri, "w")
                ?: error("Cannot write to '${newFile.name}' on USB drive.")
            input.use { ins ->
                BufferedOutputStream(rawOut, IO_BUFFER_SIZE).use { outs ->
                    streamCopyBuffered(ins, outs, onChunk)
                }
            }
            onFileComplete()
        } catch (t: Throwable) {
            runCatching { newFile.delete() }
            throw t
        }
    }

    private suspend fun streamCopyBuffered(
        input: InputStream,
        output: OutputStream,
        onChunk: (Long) -> Unit
    ) {
        val buffer = ByteArray(IO_BUFFER_SIZE)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            onChunk(read.toLong())
        }
        output.flush()
    }

    private fun deleteSingleSource(entry: FileEntry) {
        if (entry.path != null) {
            val f = File(entry.path)
            if (f.isDirectory) f.deleteRecursively() else f.delete()
        } else if (entry.uriString != null) {
            val doc = DocumentFile.fromSingleUri(context, Uri.parse(entry.uriString))
                ?: DocumentFile.fromTreeUri(context, Uri.parse(entry.uriString))
            doc?.delete()
        }
    }

    private fun measureSourceSize(entry: FileEntry): Pair<Int, Long> {
        if (!entry.isDirectory) return 1 to entry.sizeBytes.coerceAtLeast(0L)
        var count = 0
        var bytes = 0L
        if (entry.path != null) {
            File(entry.path).walkTopDown().forEach { f ->
                if (f.isFile) {
                    count++
                    bytes += f.length()
                }
            }
        } else if (entry.uriString != null) {
            val doc = DocumentFile.fromTreeUri(context, Uri.parse(entry.uriString))
            fun walkDoc(d: DocumentFile) {
                d.listFiles().forEach { child ->
                    if (child.isDirectory) walkDoc(child) else {
                        count++
                        bytes += child.length()
                    }
                }
            }
            if (doc != null) walkDoc(doc)
        }
        return count.coerceAtLeast(1) to bytes
    }

    suspend fun computeChecksums(entry: FileEntry): Result<ChecksumResult> = withContext(Dispatchers.IO) {
        runCatching {
            val md5 = MessageDigest.getInstance("MD5")
            val sha256 = MessageDigest.getInstance("SHA-256")
            val stream = openEntryInputStream(entry) ?: error("Unable to open file for hashing")
            stream.use { ins ->
                val buf = ByteArray(IO_BUFFER_SIZE)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val r = ins.read(buf)
                    if (r == -1) break
                    md5.update(buf, 0, r)
                    sha256.update(buf, 0, r)
                }
            }
            ChecksumResult(
                md5 = md5.digest().joinToString("") { "%02x".format(it) },
                sha256 = sha256.digest().joinToString("") { "%02x".format(it) }
            )
        }
    }

    fun openEntryInputStream(entry: FileEntry): InputStream? {
        return when {
            entry.path != null -> FileInputStream(File(entry.path))
            entry.uriString != null -> context.contentResolver.openInputStream(Uri.parse(entry.uriString))
            else -> null
        }
    }

    suspend fun scanCategory(category: FileCategory): List<FileEntry> = withContext(Dispatchers.IO) {
        when (category) {
            FileCategory.IMAGES -> queryMediaStoreImages()
            FileCategory.VIDEOS -> queryMediaStoreVideosAsEntries()
            FileCategory.AUDIO -> queryMediaStoreAudioAsEntries()
            FileCategory.DOWNLOADS -> scanDownloadsFolder()
            FileCategory.LARGE_FILES -> scanFilesByFilter(limit = 120) { it.length() >= 25L * 1024L * 1024L }
                .sortedByDescending { it.sizeBytes }
            FileCategory.DOCUMENTS, FileCategory.APKS, FileCategory.ARCHIVES -> {
                scanFilesByFilter(limit = 200) { f ->
                    FormatUtils.classifyCategory(f.name, false) == category
                }.sortedByDescending { it.lastModified }
            }
        }
    }

    suspend fun scanRecentFiles(limit: Int = 25): List<FileEntry> = withContext(Dispatchers.IO) {
        val list = mutableListOf<FileEntry>()
        val roots = listOfNotNull(
            File(context.getExternalFilesDir(null) ?: context.filesDir, "MatrixWorkspace"),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
        )
        roots.forEach { root ->
            if (root.exists() && root.canRead()) {
                runCatching {
                    root.walkTopDown().maxDepth(3).forEach { file ->
                        if (file.isFile && !file.name.startsWith(".")) {
                            list.add(fileToEntry(file))
                        }
                    }
                }
            }
        }
        list.distinctBy { it.path ?: it.id }
            .sortedByDescending { it.lastModified }
            .take(limit)
    }

    suspend fun scanStorageBreakdown(): List<StorageBreakdownItem> = withContext(Dispatchers.IO) {
        val buckets = mutableMapOf<FileCategory, Pair<Int, Long>>()
        FileCategory.entries.filter { it != FileCategory.DOWNLOADS && it != FileCategory.LARGE_FILES }
            .forEach { buckets[it] = 0 to 0L }

        val roots = listOfNotNull(
            Environment.getExternalStorageDirectory(),
            File(context.getExternalFilesDir(null) ?: context.filesDir, "MatrixWorkspace")
        ).distinctBy { it.absolutePath }

        var scanned = 0
        for (root in roots) {
            if (!root.exists() || !root.canRead()) continue
            runCatching {
                root.walkTopDown()
                    .maxDepth(5)
                    .onEnter { dir -> !dir.name.startsWith(".") && dir.name != "Android" }
                    .forEach { file ->
                        if (scanned > 5000) return@forEach
                        if (file.isFile) {
                            scanned++
                            val cat = FormatUtils.classifyCategory(file.name, false)
                            if (cat != null && buckets.containsKey(cat)) {
                                val (c, b) = buckets[cat]!!
                                buckets[cat] = (c + 1) to (b + file.length())
                            }
                        }
                    }
            }
        }
        buckets.entries
            .map { StorageBreakdownItem(it.key, it.value.first, it.value.second) }
            .sortedByDescending { it.totalBytes }
    }

    private fun scanDownloadsFolder(): List<FileEntry> {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists() || !dir.canRead()) return emptyList()
        return dir.listFiles().orEmpty()
            .filter { !it.name.startsWith(".") }
            .map { fileToEntry(it) }
            .sortedByDescending { it.lastModified }
    }

    private fun scanFilesByFilter(limit: Int, predicate: (File) -> Boolean): List<FileEntry> {
        val results = mutableListOf<FileEntry>()
        val roots = listOfNotNull(
            File(context.getExternalFilesDir(null) ?: context.filesDir, "MatrixWorkspace"),
            Environment.getExternalStorageDirectory()
        ).distinctBy { it.absolutePath }

        for (root in roots) {
            if (!root.exists() || !root.canRead()) continue
            runCatching {
                root.walkTopDown()
                    .maxDepth(5)
                    .onEnter { dir -> !dir.name.startsWith(".") && dir.name != "Android" }
                    .forEach { file ->
                        if (results.size >= limit) return@forEach
                        if (file.isFile && !file.name.startsWith(".") && predicate(file)) {
                            results.add(fileToEntry(file))
                        }
                    }
            }
        }
        return results.distinctBy { it.path ?: it.id }
    }

    private fun queryMediaStoreImages(): List<FileEntry> {
        val out = mutableListOf<FileEntry>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.DATA,
            MediaStore.Images.Media.MIME_TYPE
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val modCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val dataCol = cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                val mimeCol = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
                while (cursor.moveToNext() && out.size < 300) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "image_$id"
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    val path = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val fileExists = path != null && File(path).exists()
                    out.add(
                        FileEntry(
                            id = uri.toString(),
                            name = name,
                            path = if (fileExists) path else null,
                            uriString = uri.toString(),
                            isDirectory = false,
                            sizeBytes = cursor.getLong(sizeCol),
                            lastModified = cursor.getLong(modCol) * 1000L,
                            mimeType = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "image/*" else "image/*",
                            extension = FormatUtils.getExtension(name),
                            category = FileCategory.IMAGES,
                            route = StorageRoute.POSIX_DIRECT,
                            isWritable = fileExists && File(path!!).canWrite(),
                            isHidden = false
                        )
                    )
                }
            }
        }
        return out
    }

    suspend fun queryVideoLibrary(): List<VideoItem> = withContext(Dispatchers.IO) {
        val out = mutableListOf<VideoItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DATA
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val wCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                val bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                while (cursor.moveToNext() && out.size < 300) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    val w = if (wCol >= 0) cursor.getInt(wCol) else 0
                    val h = if (hCol >= 0) cursor.getInt(hCol) else 0
                    out.add(
                        VideoItem(
                            id = uri.toString(),
                            title = cursor.getString(nameCol) ?: "Video $id",
                            folderName = if (bucketCol >= 0) cursor.getString(bucketCol) ?: "Videos" else "Videos",
                            uriString = uri.toString(),
                            filePath = if (dataCol >= 0) cursor.getString(dataCol) else null,
                            durationMs = cursor.getLong(durCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            resolution = if (w > 0 && h > 0) "${w}×${h}" else "HD",
                            dateAddedSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                        )
                    )
                }
            }
        }
        out
    }

    private suspend fun queryMediaStoreVideosAsEntries(): List<FileEntry> {
        return queryVideoLibrary().map { v ->
            FileEntry(
                id = v.id,
                name = v.title,
                path = v.filePath,
                uriString = v.uriString,
                isDirectory = false,
                sizeBytes = v.sizeBytes,
                lastModified = v.dateAddedSec * 1000L,
                mimeType = FormatUtils.guessMimeType(v.title),
                extension = FormatUtils.getExtension(v.title),
                category = FileCategory.VIDEOS,
                route = StorageRoute.POSIX_DIRECT,
                isWritable = v.filePath != null && File(v.filePath).canWrite(),
                isHidden = false
            )
        }
    }

    suspend fun queryAudioLibrary(): List<AudioTrack> = withContext(Dispatchers.IO) {
        val out = mutableListOf<AudioTrack>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATA
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} > 5000",
                null,
                "${MediaStore.Audio.Media.TITLE} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                while (cursor.moveToNext() && out.size < 1000) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val path = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val parentFile = path?.let { File(it).parentFile }
                    val artistRaw = if (artistCol >= 0) cursor.getString(artistCol) else null
                    val albumRaw = if (albumCol >= 0) cursor.getString(albumCol) else null
                    out.add(
                        AudioTrack(
                            id = uri.toString(),
                            title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Track $id",
                            artist = artistRaw?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown Artist",
                            album = albumRaw?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown Album",
                            folderName = parentFile?.name ?: "Music",
                            folderPath = parentFile?.absolutePath ?: "/Music",
                            uriString = uri.toString(),
                            filePath = path,
                            durationMs = cursor.getLong(durCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            dateAddedSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                        )
                    )
                }
            }
        }
        out
    }

    private suspend fun queryMediaStoreAudioAsEntries(): List<FileEntry> {
        return queryAudioLibrary().map { t ->
            FileEntry(
                id = t.id,
                name = t.filePath?.let { File(it).name } ?: "${t.title}.mp3",
                path = t.filePath,
                uriString = t.uriString,
                isDirectory = false,
                sizeBytes = t.sizeBytes,
                lastModified = t.dateAddedSec * 1000L,
                mimeType = "audio/*",
                extension = FormatUtils.getExtension(t.filePath ?: "mp3"),
                category = FileCategory.AUDIO,
                route = StorageRoute.POSIX_DIRECT,
                isWritable = t.filePath != null && File(t.filePath).canWrite(),
                isHidden = false
            )
        }
    }
}
