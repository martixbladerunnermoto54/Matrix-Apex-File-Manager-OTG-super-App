package com.example.engine

import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.documentfile.provider.DocumentFile
import com.example.data.StorageRoute
import com.example.data.StorageVolumeInfo
import com.example.data.UsbHardwareInfo
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StorageDiscoveryEngine(private val context: Context) {

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val root = Environment.getExternalStorageDirectory()
            root.canRead() && root.canWrite()
        }
    }

    fun ensureDemoWorkspaceSeeded(): File {
        val workspace = File(context.getExternalFilesDir(null) ?: context.filesDir, "MatrixWorkspace")
        if (!workspace.exists()) {
            workspace.mkdirs()
        }
        val readme = File(workspace, "Welcome_Matrix_Apex.md")
        if (!readme.exists()) {
            readme.writeText(
                """
                # Matrix Apex File Manager // OTG

                Welcome to your high-speed offline file manager built for stock Android (Motorola, Nothing, Lava, HMD, Pixel) and Android 8–16+.

                ## Key Capabilities
                - **Hybrid POSIX + SAF Engine**: Fixes read-only USB OTG (FAT32, exFAT, NTFS) write errors with one-tap persistent SAF mounting.
                - **256 KB Buffered & Zero-Copy Engine**: Rapid batch copy, move, and delete with throttled live MB/s progress.
                - **Built-in Super Viewers**: VLC/KMPlayer-inspired Video Player, Musicolet-inspired Audio Player with 5-band Equalizer, PDF Renderer, Word (.docx) & Code Reader, Image Zoomer, and ZArchiver-style Archive Explorer.

                Tip: Grant **All Files Access** or tap **Mount USB Drive** on the Home tab to manage Internal Storage and external SSDs/Pen Drives directly.
                """.trimIndent()
            )
        }
        val docsDir = File(workspace, "Documents").apply { mkdirs() }
        val configFile = File(docsDir, "usb_otg_compatibility.json")
        if (!configFile.exists()) {
            configFile.writeText(
                """
                {
                  "engine": "MatrixApex-DualRoute-v2",
                  "bufferBytes": 262144,
                  "supportedFilesystems": ["FAT32", "exFAT", "NTFS (via SAF/FUSE)", "ext4", "F2FS"],
                  "stockAndroidOptimized": ["Motorola", "Nothing", "Lava", "HMD", "Pixel"],
                  "androidApiRange": "Android 8.0 (API 26) - Android 16+ (API 36)"
                }
                """.trimIndent()
            )
        }
        val archivesDir = File(workspace, "Archives").apply { mkdirs() }
        val sampleZip = File(archivesDir, "sample_notes_pack.zip")
        if (!sampleZip.exists()) {
            runCatching {
                ZipOutputStream(FileOutputStream(sampleZip)).use { zos ->
                    zos.putNextEntry(ZipEntry("release_notes.txt"))
                    zos.write("Matrix Apex Archive Engine supports ZIP, TAR, GZ, BZ2, XZ, 7Z, JAR, and APK inspection & extraction.\n".toByteArray())
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("specs/transfer_speed.csv"))
                    zos.write("Route,Buffer,Strategy\nPOSIX_SAME_VOL,0,Atomic Rename\nPOSIX_COPY,256KB,FileChannel Zero-Copy\nUSB_OTG_SAF,256KB,Indexed DocumentFile Stream\n".toByteArray())
                    zos.closeEntry()
                }
            }
        }
        return workspace
    }

    fun discoverStorageVolumes(savedSafUris: Set<String>): List<StorageVolumeInfo> {
        val result = mutableListOf<StorageVolumeInfo>()
        val mountsMap = readProcMounts()

        // Collect all currently valid persisted SAF tree URIs from system + preferences
        val persistedUris = buildSet {
            addAll(savedSafUris)
            context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission || it.isWritePermission }
                .forEach { add(it.uri.toString()) }
        }
        val matchedSafUris = mutableSetOf<String>()

        // 1. Primary Internal Storage
        val internalDir = Environment.getExternalStorageDirectory()
        val internalStat = safeStatFs(internalDir.absolutePath)
        val internalWritable = hasAllFilesAccess() && internalDir.canWrite()
        val internalFs = detectFsForPath(internalDir.absolutePath, mountsMap) ?: "FUSE / ext4"
        result.add(
            StorageVolumeInfo(
                id = "internal",
                label = "Internal Storage",
                subtitle = if (internalWritable) "Full Read & Write Access" else "Tap to grant All Files Access for full write",
                path = internalDir.absolutePath,
                safTreeUri = null,
                totalBytes = internalStat.first,
                freeBytes = internalStat.second,
                isRemovable = false,
                isUsbOtg = false,
                fileSystemType = internalFs,
                writeRoute = if (internalWritable) StorageRoute.POSIX_DIRECT else StorageRoute.READ_ONLY_NEEDS_SAF,
                isWritable = internalWritable
            )
        )

        // 2. Discover External / USB OTG / SD Card Volumes via StorageManager
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val volumes: List<StorageVolume> = runCatching { storageManager?.storageVolumes.orEmpty() }.getOrDefault(emptyList())

        volumes.filter { !it.isPrimary }.forEachIndexed { idx, vol ->
            val uuid = vol.uuid
            val dirPath = resolveVolumeDirectory(vol, uuid)
            val label = vol.getDescription(context).takeIf { !it.isNullOrBlank() }
                ?: if (uuid != null) "USB / External ($uuid)" else "USB Drive ${idx + 1}"

            // Match persisted SAF tree URI by UUID so stock Android USB OTG gets seamless R/W!
            val matchingSaf = persistedUris.firstOrNull { uriStr ->
                uuid != null && uriStr.contains(uuid, ignoreCase = true)
            }
            if (matchingSaf != null) {
                matchedSafUris.add(matchingSaf)
            }

            val stat = if (dirPath != null) safeStatFs(dirPath) else (0L to 0L)
            val posixWritable = dirPath != null && runCatching { File(dirPath).canWrite() }.getOrDefault(false)
            val safDoc = matchingSaf?.let { runCatching { DocumentFile.fromTreeUri(context, Uri.parse(it)) }.getOrNull() }
            val safWritable = safDoc != null && safDoc.exists() && safDoc.canWrite()

            val route = when {
                safWritable -> StorageRoute.SAF_DOCUMENT_TREE
                posixWritable -> StorageRoute.POSIX_DIRECT
                else -> StorageRoute.READ_ONLY_NEEDS_SAF
            }
            val fsType = (dirPath?.let { detectFsForPath(it, mountsMap) }
                ?: uuid?.let { detectFsForUuid(it, mountsMap) }
                ?: "exFAT / FAT32 / NTFS").uppercase()

            val isUsb = label.contains("USB", ignoreCase = true) ||
                label.contains("OTG", ignoreCase = true) ||
                label.contains("SSD", ignoreCase = true) ||
                vol.isRemovable

            result.add(
                StorageVolumeInfo(
                    id = uuid ?: "ext_$idx",
                    label = label,
                    subtitle = when (route) {
                        StorageRoute.SAF_DOCUMENT_TREE -> "USB OTG Mounted (Read & Write Ready)"
                        StorageRoute.POSIX_DIRECT -> "Direct Storage Mounted (Read & Write)"
                        else -> "Read-Only on Stock Android — Tap Mount to Enable Write"
                    },
                    path = dirPath,
                    safTreeUri = if (safWritable) matchingSaf else null,
                    totalBytes = stat.first,
                    freeBytes = stat.second,
                    isRemovable = vol.isRemovable,
                    isUsbOtg = isUsb,
                    fileSystemType = fsType,
                    writeRoute = route,
                    isWritable = safWritable || posixWritable,
                    storageUuid = uuid
                )
            )
        }

        // 3. Add any extra persisted SAF Trees (e.g. user mounted a USB OTG drive or SD folder via SAF picker)
        persistedUris.filter { it !in matchedSafUris }.forEachIndexed { idx, uriStr ->
            val doc = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(uriStr)) }.getOrNull()
            if (doc != null && doc.exists()) {
                val decoded = Uri.decode(uriStr)
                val uuidGuess = decoded.substringAfter("/tree/", "").substringBefore(":")
                val fsType = detectFsForUuid(uuidGuess, mountsMap)?.uppercase() ?: "SAF / OTG Volume"
                val stat = if (uuidGuess.isNotBlank() && File("/storage/$uuidGuess").exists()) {
                    safeStatFs("/storage/$uuidGuess")
                } else {
                    0L to 0L
                }
                result.add(
                    StorageVolumeInfo(
                        id = "saf_$idx",
                        label = doc.name?.takeIf { it.isNotBlank() } ?: "Mounted USB / SAF Drive",
                        subtitle = if (doc.canWrite()) "SAF Mounted (Full Read & Write)" else "SAF Read-Only",
                        path = null,
                        safTreeUri = uriStr,
                        totalBytes = stat.first,
                        freeBytes = stat.second,
                        isRemovable = true,
                        isUsbOtg = true,
                        fileSystemType = fsType,
                        writeRoute = StorageRoute.SAF_DOCUMENT_TREE,
                        isWritable = doc.canWrite(),
                        storageUuid = uuidGuess.ifBlank { null }
                    )
                )
            }
        }

        // 4. App Offline Workspace (always writable without special permissions — great for instant testing & safe vault)
        val workspace = ensureDemoWorkspaceSeeded()
        val wsStat = safeStatFs(workspace.absolutePath)
        result.add(
            StorageVolumeInfo(
                id = "workspace",
                label = "Matrix Workspace",
                subtitle = "Always-Writable Offline Vault & Samples",
                path = workspace.absolutePath,
                safTreeUri = null,
                totalBytes = wsStat.first,
                freeBytes = wsStat.second,
                isRemovable = false,
                isUsbOtg = false,
                fileSystemType = "Local App Storage",
                writeRoute = StorageRoute.APP_SANDBOX,
                isWritable = true
            )
        )

        return result
    }

    fun scanUsbHardwareDevices(): List<UsbHardwareInfo> {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
        return runCatching {
            usbManager.deviceList.values.map { dev ->
                var hasMassStorage = dev.deviceClass == UsbConstants.USB_CLASS_MASS_STORAGE
                for (i in 0 until dev.interfaceCount) {
                    if (dev.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE) {
                        hasMassStorage = true
                    }
                }
                UsbHardwareInfo(
                    deviceId = dev.deviceId,
                    deviceName = dev.deviceName,
                    productName = dev.productName ?: "USB Storage Device",
                    manufacturerName = dev.manufacturerName ?: "Generic USB",
                    vendorIdHex = String.format("0x%04X", dev.vendorId),
                    productIdHex = String.format("0x%04X", dev.productId),
                    deviceClassLabel = if (hasMassStorage) "USB Mass Storage (Class 0x08)" else "USB Class ${dev.deviceClass}",
                    isMassStorage = hasMassStorage,
                    interfaceCount = dev.interfaceCount
                )
            }
        }.getOrDefault(emptyList())
    }

    fun buildOpenDocumentTreeIntent(volumeUuid: String? = null): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && volumeUuid != null) {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            val targetVol = sm?.storageVolumes?.firstOrNull { it.uuid.equals(volumeUuid, ignoreCase = true) }
            if (targetVol != null) {
                return targetVol.createOpenDocumentTreeIntent().apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    )
                }
            }
        }
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
    }

    private fun resolveVolumeDirectory(volume: StorageVolume, uuid: String?): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            volume.directory?.absolutePath?.let { return it }
        }
        if (!uuid.isNullOrBlank()) {
            val candidate = File("/storage/$uuid")
            if (candidate.exists()) return candidate.absolutePath
        }
        return null
    }

    private fun safeStatFs(path: String): Pair<Long, Long> {
        return runCatching {
            val stat = StatFs(path)
            stat.totalBytes to stat.availableBytes
        }.getOrDefault(0L to 0L)
    }

    private fun readProcMounts(): List<Pair<String, String>> {
        return runCatching {
            File("/proc/mounts").readLines().mapNotNull { line ->
                val parts = line.split(" ")
                if (parts.size >= 3) parts[1] to parts[2] else null
            }
        }.getOrDefault(emptyList())
    }

    private fun detectFsForPath(path: String, mounts: List<Pair<String, String>>): String? {
        return mounts
            .filter { (mountPoint, _) -> path.startsWith(mountPoint) && mountPoint.length > 1 }
            .maxByOrNull { it.first.length }
            ?.second
    }

    private fun detectFsForUuid(uuid: String, mounts: List<Pair<String, String>>): String? {
        if (uuid.isBlank()) return null
        return mounts.firstOrNull { (mountPoint, _) -> mountPoint.contains(uuid, ignoreCase = true) }?.second
    }
}
