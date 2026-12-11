package com.example

import com.example.model.EditConfig
import com.example.model.ExportResolution
import com.example.util.FormatUtils
import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun formatDuration_formatsMinutesSecondsAndTenths() {
        assertEquals("00:00", FormatUtils.formatDuration(0L))
        assertEquals("01:05", FormatUtils.formatDuration(65_000L))
        assertEquals("00:12.4", FormatUtils.formatDuration(12_450L, includeTenths = true))
        assertEquals("01:01:01", FormatUtils.formatDuration(3_661_000L))
    }

    @Test
    fun formatFileSize_formatsBytesKbAndMb() {
        assertEquals("512 B", FormatUtils.formatFileSize(512L))
        assertEquals("2 KB", FormatUtils.formatFileSize(2048L))
        assertEquals("1.5 MB", FormatUtils.formatFileSize(1_572_864L))
    }

    @Test
    fun editConfig_defaultsToOriginalResolution() {
        val config = EditConfig(trimStartMs = 1000L, trimEndMs = 8000L)
        assertEquals(ExportResolution.ORIGINAL, config.exportResolution)
        assertEquals(0, config.rotationDegrees)
    }
}
