package com.example

import com.example.data.FileCategory
import com.example.engine.FormatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun formatUtils_classifiesFormatsAndSizes() {
        assertEquals(FileCategory.ARCHIVES, FormatUtils.classifyCategory("backup.7z", false))
        assertEquals(FileCategory.DOCUMENTS, FormatUtils.classifyCategory("report.docx", false))
        assertEquals(FileCategory.VIDEOS, FormatUtils.classifyCategory("movie.mkv", false))
        assertEquals(FileCategory.AUDIO, FormatUtils.classifyCategory("track.flac", false))
        assertEquals(FileCategory.APKS, FormatUtils.classifyCategory("installer.apk", false))
        assertTrue(FormatUtils.isArchiveExtension("tar"))
        assertTrue(FormatUtils.isDocumentViewableExtension("docx"))
        assertEquals("01:05", FormatUtils.formatDuration(65_000L))
        assertEquals("1.00 MB", FormatUtils.formatBytes(1024L * 1024L))
        assertEquals(
            "notes (2).txt",
            FormatUtils.resolveNonCollidingName("notes.txt", setOf("notes.txt", "notes (1).txt"))
        )
    }
}
