package com.example.engine

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.documentfile.provider.DocumentFile
import com.example.data.ArchiveEntryInfo
import com.example.data.DirectoryLocation
import com.example.data.FileEntry
import com.example.data.TransferOperation
import com.example.data.TransferProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ArchiveEngine(
    private val context: Context,
    private val fileOps: UnifiedFileOperations
) {
    companion object {
        private const val BUFFER_SIZE = 256 * 1024
        private const val THROTTLE_MS = 150L
    }

    suspend fun inspectArchive(entry: FileEntry): Result<List<ArchiveEntryInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val lower = entry.name.lowercase()
            when {
                lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".apk") -> inspectZip(entry)
                lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> inspectTar(entry, "gz")
                lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> inspectTar(entry, "bz2")
                lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> inspectTar(entry, "xz")
                lower.endsWith(".tar") -> inspectTar(entry, null)
                lower.endsWith(".7z") -> inspectSevenZ(entry)
                lower.endsWith(".gz") || lower.endsWith(".bz2") || lower.endsWith(".xz") -> {
                    val innerName = entry.name.substringBeforeLast('.')
                    listOf(
                        ArchiveEntryInfo(
                            name = innerName,
                            fullPath = innerName,
                            isDirectory = false,
                            sizeBytes = entry.sizeBytes,
                            compressedBytes = entry.sizeBytes
                        )
                    )
                }
                else -> error("Unsupported archive format: ${entry.extension.uppercase()}")
            }
        }
    }

    private fun inspectZip(entry: FileEntry): List<ArchiveEntryInfo> {
        val list = mutableListOf<ArchiveEntryInfo>()
        val ins = fileOps.openEntryInputStream(entry) ?: error("Cannot open archive")
        ZipInputStream(BufferedInputStream(ins, BUFFER_SIZE)).use { zis ->
            var ze: ZipEntry? = zis.nextEntry
            while (ze != null) {
                list.add(
                    ArchiveEntryInfo(
                        name = ze.name.trimEnd('/').substringAfterLast('/'),
                        fullPath = ze.name,
                        isDirectory = ze.isDirectory,
                        sizeBytes = ze.size.coerceAtLeast(0L),
                        compressedBytes = ze.compressedSize.coerceAtLeast(0L)
                    )
                )
                ze = zis.nextEntry
            }
        }
        return list
    }

    private fun inspectTar(entry: FileEntry, compression: String?): List<ArchiveEntryInfo> {
        val list = mutableListOf<ArchiveEntryInfo>()
        val baseIn = BufferedInputStream(fileOps.openEntryInputStream(entry) ?: error("Cannot open archive"), BUFFER_SIZE)
        val wrapped: InputStream = when (compression) {
            "gz" -> GzipCompressorInputStream(baseIn)
            "bz2" -> BZip2CompressorInputStream(baseIn)
            "xz" -> XZCompressorInputStream(baseIn)
            else -> baseIn
        }
        TarArchiveInputStream(wrapped).use { tis ->
            var te = tis.nextEntry
            while (te != null) {
                list.add(
                    ArchiveEntryInfo(
                        name = te.name.trimEnd('/').substringAfterLast('/'),
                        fullPath = te.name,
                        isDirectory = te.isDirectory,
                        sizeBytes = te.size.coerceAtLeast(0L),
                        compressedBytes = te.size.coerceAtLeast(0L)
                    )
                )
                te = tis.nextEntry
            }
        }
        return list
    }

    private fun inspectSevenZ(entry: FileEntry): List<ArchiveEntryInfo> {
        val localFile = ensureLocalTempFileIfNeeded(entry)
        val isTemp = entry.path == null
        return try {
            val list = mutableListOf<ArchiveEntryInfo>()
            SevenZFile.builder().setFile(localFile).get().use { sz ->
                var item = sz.nextEntry
                while (item != null) {
                    list.add(
                        ArchiveEntryInfo(
                            name = item.name.trimEnd('/').substringAfterLast('/'),
                            fullPath = item.name,
                            isDirectory = item.isDirectory,
                            sizeBytes = item.size.coerceAtLeast(0L),
                            compressedBytes = item.size.coerceAtLeast(0L)
                        )
                    )
                    item = sz.nextEntry
                }
            }
            list
        } finally {
            if (isTemp) runCatching { localFile.delete() }
        }
    }

    suspend fun extractArchive(
        archiveEntry: FileEntry,
        destination: DirectoryLocation,
        onProgress: (TransferProgress) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val folderBase = archiveEntry.name.substringBeforeLast('.').ifBlank { "Extracted" }
            val startTime = SystemClock.elapsedRealtime()
            var lastEmit = 0L
            var filesDone = 0
            var bytesDone = 0L

            fun emit(name: String, force: Boolean = false) {
                val now = SystemClock.elapsedRealtime()
                if (!force && now - lastEmit < THROTTLE_MS) return
                lastEmit = now
                val elapsed = ((now - startTime).coerceAtLeast(1L)) / 1000.0
                onProgress(
                    TransferProgress(
                        operation = TransferOperation.EXTRACT,
                        isRunning = true,
                        currentFileName = name,
                        filesDone = filesDone,
                        filesTotal = (filesDone + 1),
                        bytesDone = bytesDone,
                        bytesTotal = archiveEntry.sizeBytes.coerceAtLeast(bytesDone),
                        speedBytesPerSec = (bytesDone / elapsed).toLong()
                    )
                )
            }

            // Extract to a staging POSIX folder (or direct destination if POSIX)
            val targetPosixDir: File = if (destination.path != null) {
                val parent = File(destination.path)
                val existing = parent.list()?.toSet() ?: emptySet()
                val name = FormatUtils.resolveNonCollidingName(folderBase, existing)
                File(parent, name).apply { mkdirs() }
            } else {
                File(context.cacheDir, "extract_${System.currentTimeMillis()}").apply { mkdirs() }
            }

            val lower = archiveEntry.name.lowercase()
            val buf = ByteArray(BUFFER_SIZE)
            try {
                when {
                    lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".apk") -> {
                        val ins = fileOps.openEntryInputStream(archiveEntry) ?: error("Cannot open archive")
                        ZipInputStream(BufferedInputStream(ins, BUFFER_SIZE)).use { zis ->
                            var ze: ZipEntry? = zis.nextEntry
                            while (ze != null) {
                                currentCoroutineContext().ensureActive()
                                val outFile = safeResolveChild(targetPosixDir, ze.name)
                                if (ze.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    BufferedOutputStream(FileOutputStream(outFile), BUFFER_SIZE).use { fos ->
                                        while (true) {
                                            val r = zis.read(buf)
                                            if (r == -1) break
                                            fos.write(buf, 0, r)
                                            bytesDone += r
                                            emit(outFile.name)
                                        }
                                    }
                                    filesDone++
                                }
                                ze = zis.nextEntry
                            }
                        }
                    }
                    lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz") ||
                        lower.endsWith(".tar.bz2") || lower.endsWith(".tar.xz") -> {
                        val baseIn = BufferedInputStream(fileOps.openEntryInputStream(archiveEntry) ?: error("Cannot open"), BUFFER_SIZE)
                        val wrapped: InputStream = when {
                            lower.endsWith(".gz") || lower.endsWith(".tgz") -> GzipCompressorInputStream(baseIn)
                            lower.endsWith(".bz2") -> BZip2CompressorInputStream(baseIn)
                            lower.endsWith(".xz") -> XZCompressorInputStream(baseIn)
                            else -> baseIn
                        }
                        TarArchiveInputStream(wrapped).use { tis ->
                            var te = tis.nextEntry
                            while (te != null) {
                                currentCoroutineContext().ensureActive()
                                val outFile = safeResolveChild(targetPosixDir, te.name)
                                if (te.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    BufferedOutputStream(FileOutputStream(outFile), BUFFER_SIZE).use { fos ->
                                        while (true) {
                                            val r = tis.read(buf)
                                            if (r == -1) break
                                            fos.write(buf, 0, r)
                                            bytesDone += r
                                            emit(outFile.name)
                                        }
                                    }
                                    filesDone++
                                }
                                te = tis.nextEntry
                            }
                        }
                    }
                    lower.endsWith(".7z") -> {
                        val localFile = ensureLocalTempFileIfNeeded(archiveEntry)
                        val isTemp = archiveEntry.path == null
                        try {
                            SevenZFile.builder().setFile(localFile).get().use { sz ->
                                var item = sz.nextEntry
                                while (item != null) {
                                    currentCoroutineContext().ensureActive()
                                    val outFile = safeResolveChild(targetPosixDir, item.name)
                                    if (item.isDirectory) {
                                        outFile.mkdirs()
                                    } else {
                                        outFile.parentFile?.mkdirs()
                                        BufferedOutputStream(FileOutputStream(outFile), BUFFER_SIZE).use { fos ->
                                            while (true) {
                                                val r = sz.read(buf)
                                                if (r <= 0) break
                                                fos.write(buf, 0, r)
                                                bytesDone += r
                                                emit(outFile.name)
                                            }
                                        }
                                        filesDone++
                                    }
                                    item = sz.nextEntry
                                }
                            }
                        } finally {
                            if (isTemp) runCatching { localFile.delete() }
                        }
                    }
                    lower.endsWith(".gz") || lower.endsWith(".bz2") || lower.endsWith(".xz") -> {
                        val baseIn = BufferedInputStream(fileOps.openEntryInputStream(archiveEntry) ?: error("Cannot open"), BUFFER_SIZE)
                        val wrapped: InputStream = when {
                            lower.endsWith(".gz") -> GzipCompressorInputStream(baseIn)
                            lower.endsWith(".bz2") -> BZip2CompressorInputStream(baseIn)
                            else -> XZCompressorInputStream(baseIn)
                        }
                        val outFile = safeResolveChild(targetPosixDir, folderBase)
                        wrapped.use { ins ->
                            BufferedOutputStream(FileOutputStream(outFile), BUFFER_SIZE).use { fos ->
                                while (true) {
                                    val r = ins.read(buf)
                                    if (r == -1) break
                                    fos.write(buf, 0, r)
                                    bytesDone += r
                                    emit(outFile.name)
                                }
                            }
                        }
                        filesDone++
                    }
                    else -> error("Unsupported archive format for extraction.")
                }

                // If destination is SAF USB OTG, copy extracted folder into SAF!
                if (destination.path == null && destination.safUri != null) {
                    val stagedEntry = fileOps.fileToEntry(targetPosixDir)
                    val copyRes = fileOps.copyOrMoveItems(
                        sources = listOf(stagedEntry.copy(name = folderBase)),
                        destination = destination,
                        isMove = false,
                        onProgress = onProgress
                    )
                    copyRes.getOrThrow()
                }
            } finally {
                if (destination.path == null) {
                    runCatching { targetPosixDir.deleteRecursively() }
                }
            }

            "Extracted $filesDone file(s) to $folderBase"
        }
    }

    suspend fun createArchive(
        sources: List<FileEntry>,
        destination: DirectoryLocation,
        archiveName: String,
        asTarGz: Boolean = false,
        onProgress: (TransferProgress) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val ext = if (asTarGz) ".tar.gz" else ".zip"
            val finalName = if (archiveName.endsWith(ext, ignoreCase = true)) archiveName else "$archiveName$ext"
            val outputStream: OutputStream = when {
                destination.path != null -> {
                    val target = File(destination.path, finalName)
                    BufferedOutputStream(FileOutputStream(target), BUFFER_SIZE)
                }
                destination.safUri != null -> {
                    val parent = DocumentFile.fromTreeUri(context, Uri.parse(destination.safUri))
                        ?: error("SAF destination unavailable")
                    val doc = parent.createFile(if (asTarGz) "application/gzip" else "application/zip", finalName)
                        ?: error("Could not create archive on USB drive")
                    BufferedOutputStream(context.contentResolver.openOutputStream(doc.uri, "w")!!, BUFFER_SIZE)
                }
                else -> error("Open a folder before creating an archive.")
            }

            var filesDone = 0
            var bytesDone = 0L
            val startTime = SystemClock.elapsedRealtime()
            var lastEmit = 0L
            val buf = ByteArray(BUFFER_SIZE)

            fun emit(name: String) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastEmit < THROTTLE_MS) return
                lastEmit = now
                val elapsed = ((now - startTime).coerceAtLeast(1L)) / 1000.0
                onProgress(
                    TransferProgress(
                        operation = TransferOperation.COMPRESS,
                        isRunning = true,
                        currentFileName = name,
                        filesDone = filesDone,
                        filesTotal = (filesDone + 1),
                        bytesDone = bytesDone,
                        bytesTotal = bytesDone,
                        speedBytesPerSec = (bytesDone / elapsed).toLong()
                    )
                )
            }

            if (!asTarGz) {
                ZipOutputStream(outputStream).use { zos ->
                    suspend fun addEntryToZip(entry: FileEntry, prefix: String) {
                        currentCoroutineContext().ensureActive()
                        val pathInZip = if (prefix.isEmpty()) entry.name else "$prefix/${entry.name}"
                        if (entry.isDirectory) {
                            if (entry.path != null) {
                                File(entry.path).listFiles().orEmpty().forEach { child ->
                                    addEntryToZip(fileOps.fileToEntry(child), pathInZip)
                                }
                            } else if (entry.uriString != null) {
                                DocumentFile.fromTreeUri(context, Uri.parse(entry.uriString))?.listFiles().orEmpty().forEach { child ->
                                    val cName = child.name ?: return@forEach
                                    addEntryToZip(
                                        entry.copy(
                                            id = child.uri.toString(),
                                            name = cName,
                                            path = null,
                                            uriString = child.uri.toString(),
                                            isDirectory = child.isDirectory,
                                            sizeBytes = child.length()
                                        ),
                                        pathInZip
                                    )
                                }
                            }
                        } else {
                            zos.putNextEntry(ZipEntry(pathInZip))
                            fileOps.openEntryInputStream(entry)?.use { ins ->
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val r = ins.read(buf)
                                    if (r == -1) break
                                    zos.write(buf, 0, r)
                                    bytesDone += r
                                    emit(entry.name)
                                }
                            }
                            zos.closeEntry()
                            filesDone++
                        }
                    }
                    sources.forEach { addEntryToZip(it, "") }
                }
            } else {
                TarArchiveOutputStream(GzipCompressorOutputStream(outputStream)).use { tos ->
                    tos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    suspend fun addEntryToTar(entry: FileEntry, prefix: String) {
                        currentCoroutineContext().ensureActive()
                        val pathInTar = if (prefix.isEmpty()) entry.name else "$prefix/${entry.name}"
                        if (entry.isDirectory) {
                            if (entry.path != null) {
                                File(entry.path).listFiles().orEmpty().forEach { child ->
                                    addEntryToTar(fileOps.fileToEntry(child), pathInTar)
                                }
                            }
                        } else {
                            val tarEntry = TarArchiveEntry(pathInTar).apply { size = entry.sizeBytes }
                            tos.putArchiveEntry(tarEntry)
                            fileOps.openEntryInputStream(entry)?.use { ins ->
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val r = ins.read(buf)
                                    if (r == -1) break
                                    tos.write(buf, 0, r)
                                    bytesDone += r
                                    emit(entry.name)
                                }
                            }
                            tos.closeArchiveEntry()
                            filesDone++
                        }
                    }
                    sources.forEach { addEntryToTar(it, "") }
                }
            }

            "Created $finalName ($filesDone files)"
        }
    }

    private fun ensureLocalTempFileIfNeeded(entry: FileEntry): File {
        if (entry.path != null) return File(entry.path)
        val tmp = File(context.cacheDir, "tmp_7z_${System.currentTimeMillis()}.7z")
        val ins = fileOps.openEntryInputStream(entry) ?: error("Cannot read 7Z file")
        ins.use { input ->
            FileOutputStream(tmp).use { output ->
                input.copyTo(output, BUFFER_SIZE)
            }
        }
        return tmp
    }

    private fun safeResolveChild(rootDir: File, relativeName: String): File {
        val out = File(rootDir, relativeName)
        val canonicalRoot = rootDir.canonicalPath
        val canonicalOut = out.canonicalPath
        if (!canonicalOut.startsWith(canonicalRoot + File.separator) && canonicalOut != canonicalRoot) {
            throw SecurityException("Blocked unsafe zip-slip entry: $relativeName")
        }
        return out
    }
}
