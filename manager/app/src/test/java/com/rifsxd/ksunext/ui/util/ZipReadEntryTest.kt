package com.rifsxd.ksunext.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipReadEntryTest {

    @Test
    fun readsModulePropWhenAnotherEntryUsesXz() {
        val bytes = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                listOf("action.sh", "module.prop").forEach {
                    zip.putNextEntry(ZipEntry(it))
                    zip.write("id=$it".toByteArray())
                }
            }
        }.toByteArray()

        // Mark the first entry as XZ (95) in its local and central headers
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val central = (0..bytes.size - 4).first { buffer.getInt(it) == 0x02014b50 }
        buffer.putShort(8, 95)
        buffer.putShort(central + 10, 95)

        val file = File.createTempFile("xz-entry", ".zip")
        try {
            file.writeBytes(bytes)
            assertEquals("id=module.prop", ZipUtils.readEntry(file, "module.prop")?.decodeToString())
            assertNull(ZipUtils.readEntry(file, "missing"))
        } finally {
            file.delete()
        }
    }
}
