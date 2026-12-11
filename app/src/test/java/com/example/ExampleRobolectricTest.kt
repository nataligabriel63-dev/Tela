package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.RecordingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Game Recorder`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Game Recorder", appName)
    }

    @Test
    fun `recordings repository creates valid GameRecorder mp4 filenames`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = RecordingsRepository(context)
        val rawFile = repo.createNewRecordingFile(isEditExport = false)
        val editedFile = repo.createNewRecordingFile(isEditExport = true)
        assertTrue(rawFile.name.startsWith("GameRecorder_"))
        assertTrue(rawFile.name.endsWith(".mp4"))
        assertTrue(editedFile.name.startsWith("GameRecorder_Edit_"))
        assertTrue(editedFile.name.endsWith(".mp4"))
    }
}
