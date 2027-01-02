package com.rifsxd.ksunext.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DownloadFileNameTest {
    @Test
    fun replacesPathSeparatorsAndControlCharacters() {
        assertEquals(
            "day_night-theme_v1_2.zip",
            sanitizeDownloadFileName("day/night-theme_v1/2.zip")
        )
        assertEquals("module_name_.zip", sanitizeDownloadFileName("module\\name\u0000.zip"))
    }

    @Test
    fun preservesNormalFileNames() {
        assertEquals("Theme 1.0.zip", sanitizeDownloadFileName("Theme 1.0.zip"))
    }

    @Test
    fun rejectsInvalidPathComponents() {
        listOf("", " ", ".", "..").forEach { fileName ->
            assertThrows(IllegalArgumentException::class.java) {
                sanitizeDownloadFileName(fileName)
            }
        }
    }
}
