package com.example.engine

import com.example.data.FileCategory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

object FormatUtils {

    private val dateFormatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
    private val shortDateFormatter = SimpleDateFormat("dd MMM", Locale.getDefault())

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val unit = 1024.0
        val exp = (ln(bytes.toDouble()) / ln(unit)).toInt().coerceIn(1, 4)
        val suffix = "KMGT"[exp - 1]
        val value = bytes / unit.pow(exp.toDouble())
        return if (value >= 100) {
            String.format(Locale.US, "%.0f %sB", value, suffix)
        } else if (value >= 10) {
            String.format(Locale.US, "%.1f %sB", value, suffix)
        } else {
            String.format(Locale.US, "%.2f %sB", value, suffix)
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "Calculating..."
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatEta(seconds: Long): String {
        if (seconds <= 0L) return "< 1s"
        val mins = seconds / 60L
        val secs = seconds % 60L
        return when {
            mins >= 60L -> "${mins / 60L}h ${mins % 60L}m"
            mins > 0L -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }

    fun formatTimestamp(millis: Long): String {
        if (millis <= 0L) return ""
        return synchronized(dateFormatter) { dateFormatter.format(Date(millis)) }
    }

    fun formatShortDate(millis: Long): String {
        if (millis <= 0L) return ""
        return synchronized(shortDateFormatter) { shortDateFormatter.format(Date(millis)) }
    }

    fun getExtension(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot == fileName.length - 1) return ""
        return fileName.substring(dot + 1).lowercase(Locale.US)
    }

    fun guessMimeType(fileName: String): String {
        return when (getExtension(fileName)) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "heic", "heif" -> "image/heif"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            "3gp" -> "video/3gpp"
            "ts", "m2ts" -> "video/mp2t"
            "flv" -> "video/x-flv"
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "aac", "m4a" -> "audio/mp4"
            "ogg", "opus" -> "audio/ogg"
            "amr" -> "audio/amr"
            "wma" -> "audio/x-ms-wma"
            "pdf" -> "application/pdf"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "doc" -> "application/msword"
            "odt" -> "application/vnd.oasis.opendocument.text"
            "rtf" -> "application/rtf"
            "txt", "log", "md", "csv", "ini", "cfg", "properties" -> "text/plain"
            "html", "htm" -> "text/html"
            "json" -> "application/json"
            "xml" -> "application/xml"
            "kt", "java", "py", "js", "ts", "c", "cpp", "h", "sh", "gradle", "kts", "yaml", "yml" -> "text/plain"
            "zip" -> "application/zip"
            "tar" -> "application/x-tar"
            "gz", "tgz" -> "application/gzip"
            "bz2" -> "application/x-bzip2"
            "xz" -> "application/x-xz"
            "7z" -> "application/x-7z-compressed"
            "rar" -> "application/vnd.rar"
            "apk" -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
    }

    fun classifyCategory(fileName: String, isDirectory: Boolean): FileCategory? {
        if (isDirectory) return null
        return when (getExtension(fileName)) {
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "svg", "dng", "raw" -> FileCategory.IMAGES
            "mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "m2ts", "flv", "wmv", "mpg", "mpeg" -> FileCategory.VIDEOS
            "mp3", "flac", "wav", "aac", "m4a", "ogg", "opus", "amr", "wma", "mid", "midi", "alac" -> FileCategory.AUDIO
            "pdf", "docx", "doc", "odt", "rtf", "txt", "md", "html", "htm", "json", "xml", "csv", "log",
            "kt", "java", "py", "js", "c", "cpp", "sh", "yaml", "yml", "ppt", "pptx", "xls", "xlsx" -> FileCategory.DOCUMENTS
            "apk", "apks", "xapk" -> FileCategory.APKS
            "zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar", "jar" -> FileCategory.ARCHIVES
            else -> null
        }
    }

    fun isArchiveExtension(ext: String): Boolean {
        return ext.lowercase(Locale.US) in setOf("zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "jar", "apk")
    }

    fun isEditableTextExtension(ext: String): Boolean {
        return ext.lowercase(Locale.US) in setOf(
            "txt", "md", "json", "xml", "csv", "log", "html", "htm",
            "kt", "java", "py", "js", "ts", "c", "cpp", "h", "sh", "yaml", "yml", "ini", "cfg", "properties"
        )
    }

    fun isDocumentViewableExtension(ext: String): Boolean {
        return isEditableTextExtension(ext) || ext.lowercase(Locale.US) in setOf("docx", "odt", "rtf", "doc")
    }

    fun resolveNonCollidingName(baseName: String, existingNames: Set<String>): String {
        if (baseName !in existingNames) return baseName
        val dot = baseName.lastIndexOf('.')
        val stem = if (dot > 0) baseName.substring(0, dot) else baseName
        val ext = if (dot > 0) baseName.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = "$stem ($index)$ext"
            if (candidate !in existingNames) return candidate
            index++
        }
    }
}
