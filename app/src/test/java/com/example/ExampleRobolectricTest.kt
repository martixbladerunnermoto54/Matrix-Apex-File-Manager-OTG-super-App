package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.FileCategory
import com.example.engine.FormatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Matrix Apex", appName)
    }

    @Test
    fun `format utils classifies super-app formats and avoids name collisions`() {
        assertEquals(FileCategory.ARCHIVES, FormatUtils.classifyCategory("backup.7z", false))
        assertEquals(FileCategory.DOCUMENTS, FormatUtils.classifyCategory("report.docx", false))
        assertEquals(FileCategory.VIDEOS, FormatUtils.classifyCategory("movie.mkv", false))
        assertEquals(FileCategory.AUDIO, FormatUtils.classifyCategory("track.flac", false))
        assertTrue(FormatUtils.isArchiveExtension("tar"))
        assertEquals(
            "notes (2).txt",
            FormatUtils.resolveNonCollidingName("notes.txt", setOf("notes.txt", "notes (1).txt"))
        )
    }
}
