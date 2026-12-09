package com.example.engine

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.example.data.FileEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

data class ParsedDocumentContent(
    val title: String,
    val formatLabel: String,
    val text: String,
    val isEditable: Boolean,
    val truncated: Boolean = false
)

class DocumentParser(
    private val context: Context,
    private val fileOps: UnifiedFileOperations
) {
    companion object {
        private const val MAX_TEXT_BYTES = 2 * 1024 * 1024 // 2 MB cap for smooth Compose rendering
    }

    suspend fun loadDocument(entry: FileEntry): Result<ParsedDocumentContent> = withContext(Dispatchers.IO) {
        runCatching {
            val ext = entry.extension.lowercase()
            when (ext) {
                "docx" -> ParsedDocumentContent(
                    title = entry.name,
                    formatLabel = "Microsoft Word (.docx)",
                    text = parseDocx(entry),
                    isEditable = false
                )
                "odt" -> ParsedDocumentContent(
                    title = entry.name,
                    formatLabel = "OpenDocument Text (.odt)",
                    text = parseOdt(entry),
                    isEditable = false
                )
                "rtf" -> ParsedDocumentContent(
                    title = entry.name,
                    formatLabel = "Rich Text (.rtf)",
                    text = stripRtf(readLimitedUtf8(entry).first),
                    isEditable = false
                )
                else -> {
                    val (content, truncated) = readLimitedUtf8(entry)
                    val format = when (ext) {
                        "md" -> "Markdown"
                        "json" -> "JSON"
                        "xml" -> "XML"
                        "html", "htm" -> "HTML"
                        "csv" -> "CSV Table"
                        "kt", "java", "py", "js", "ts", "c", "cpp" -> "Source Code (${ext.uppercase()})"
                        else -> "Plain Text"
                    }
                    ParsedDocumentContent(
                        title = entry.name,
                        formatLabel = format,
                        text = content,
                        isEditable = FormatUtils.isEditableTextExtension(ext) && entry.isWritable && !truncated,
                        truncated = truncated
                    )
                }
            }
        }
    }

    suspend fun saveTextDocument(entry: FileEntry, newText: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            when {
                entry.path != null -> {
                    File(entry.path).writeText(newText, Charsets.UTF_8)
                }
                entry.uriString != null -> {
                    val out = context.contentResolver.openOutputStream(Uri.parse(entry.uriString), "wt")
                        ?: error("Cannot write to document")
                    out.use { it.write(newText.toByteArray(Charsets.UTF_8)) }
                }
                else -> error("Document cannot be written")
            }
        }
    }

    private fun readLimitedUtf8(entry: FileEntry): Pair<String, Boolean> {
        val stream = fileOps.openEntryInputStream(entry) ?: error("Cannot read file")
        return stream.use { ins ->
            val bytes = ins.readNBytesCompat(MAX_TEXT_BYTES + 1)
            val truncated = bytes.size > MAX_TEXT_BYTES
            val text = String(bytes, 0, minOf(bytes.size, MAX_TEXT_BYTES), Charsets.UTF_8)
            text to truncated
        }
    }

    private fun InputStream.readNBytesCompat(maxLen: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (total < maxLen) {
            val toRead = minOf(buf.size, maxLen - total)
            val r = read(buf, 0, toRead)
            if (r == -1) break
            out.write(buf, 0, r)
            total += r
        }
        return out.toByteArray()
    }

    private fun parseDocx(entry: FileEntry): String {
        val ins = fileOps.openEntryInputStream(entry) ?: error("Cannot open Word document")
        val sb = StringBuilder()
        ZipInputStream(BufferedInputStream(ins)).use { zis ->
            var ze = zis.nextEntry
            while (ze != null) {
                if (ze.name == "word/document.xml") {
                    val parser = Xml.newPullParser()
                    parser.setInput(zis, "UTF-8")
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        when (event) {
                            XmlPullParser.START_TAG -> {
                                val localName = parser.name.substringAfter(':')
                                if (localName == "tab") sb.append("\t")
                                if (localName == "br") sb.append("\n")
                            }
                            XmlPullParser.TEXT -> {
                                val txt = parser.text
                                if (!txt.isNullOrEmpty()) sb.append(txt)
                            }
                            XmlPullParser.END_TAG -> {
                                val localName = parser.name.substringAfter(':')
                                if (localName == "p" || localName == "tr") sb.append("\n\n")
                            }
                        }
                        event = parser.next()
                    }
                    break
                }
                ze = zis.nextEntry
            }
        }
        return sb.toString().replace(Regex("\n{3,}"), "\n\n").trim().ifEmpty { "(Empty Word document)" }
    }

    private fun parseOdt(entry: FileEntry): String {
        val ins = fileOps.openEntryInputStream(entry) ?: error("Cannot open OpenDocument file")
        val sb = StringBuilder()
        ZipInputStream(BufferedInputStream(ins)).use { zis ->
            var ze = zis.nextEntry
            while (ze != null) {
                if (ze.name == "content.xml") {
                    val parser = Xml.newPullParser()
                    parser.setInput(zis, "UTF-8")
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        when (event) {
                            XmlPullParser.TEXT -> sb.append(parser.text.orEmpty())
                            XmlPullParser.END_TAG -> {
                                val localName = parser.name.substringAfter(':')
                                if (localName == "p" || localName == "h") sb.append("\n\n")
                            }
                        }
                        event = parser.next()
                    }
                    break
                }
                ze = zis.nextEntry
            }
        }
        return sb.toString().replace(Regex("\n{3,}"), "\n\n").trim().ifEmpty { "(Empty OpenDocument file)" }
    }

    private fun stripRtf(raw: String): String {
        return raw
            .replace(Regex("\\\\par[d]?"), "\n")
            .replace(Regex("\\\\'[0-9a-fA-F]{2}"), "")
            .replace(Regex("\\\\[a-zA-Z]+-?\\d*\\s?"), "")
            .replace("{", "")
            .replace("}", "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
}
