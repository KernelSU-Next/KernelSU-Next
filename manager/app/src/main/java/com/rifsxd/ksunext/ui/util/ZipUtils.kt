package com.rifsxd.ksunext.ui.util

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

object ZipUtils {

    private const val MAX_SCAN_ENTRIES = 300
    private const val ANYKERNEL_MARKER = "anykernel.sh"

    /**
     * Reads a single entry, or null if it is missing. java.util.zip rejects the whole
     * archive if any entry uses a method such as XZ, so fall back to reading the
     * central directory ourselves.
     */
    fun readEntry(file: File, name: String): ByteArray? = try {
        ZipFile(file).use { zip ->
            zip.getEntry(name)?.let { entry -> zip.getInputStream(entry).use { it.readBytes() } }
        }
    } catch (ignored: ZipException) {
        readFromCentralDirectory(file, name)
    }

    private fun readFromCentralDirectory(file: File, name: String): ByteArray? =
        RandomAccessFile(file, "r").use { zip ->
            // The end record is 22 bytes, followed by a comment of at most 65535 bytes
            val tailSize = minOf(zip.length(), 22L + 0xffff).toInt()
            val tail = zip.readAt(zip.length() - tailSize, tailSize)
            val end = (tailSize - 22 downTo 0).firstOrNull { tail.getInt(it) == 0x06054b50 }
                ?: return null
            val directorySize = tail.getInt(end + 12)
            val directoryOffset = tail.uint(end + 16)
            // Non-zero when data is prepended to the archive
            val base = zip.length() - tailSize + end - directorySize - directoryOffset
            val directory = zip.readAt(base + directoryOffset, directorySize)

            var position = 0
            repeat(tail.ushort(end + 10)) {
                val nameLength = directory.ushort(position + 28)
                if (String(directory.array(), position + 46, nameLength) == name) {
                    val method = directory.ushort(position + 10)
                    val compressedSize = directory.getInt(position + 20)
                    val localOffset = base + directory.uint(position + 42)
                    val header = zip.readAt(localOffset, 30)
                    val data = zip.readAt(
                        localOffset + 30 + header.ushort(26) + header.ushort(28),
                        compressedSize
                    ).array()
                    return when (method) {
                        ZipEntry.STORED -> data
                        ZipEntry.DEFLATED -> inflate(data)
                        else -> null
                    }
                }
                position += 46 + nameLength +
                    directory.ushort(position + 30) + directory.ushort(position + 32)
            }
            null
        }

    private fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater(true)
        return try {
            // Raw inflation needs one extra dummy byte
            InflaterInputStream(data.copyOf(data.size + 1).inputStream(), inflater).readBytes()
        } finally {
            inflater.end()
        }
    }

    private fun RandomAccessFile.readAt(offset: Long, size: Int): ByteBuffer {
        val bytes = ByteArray(size)
        seek(offset)
        readFully(bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun ByteBuffer.ushort(index: Int) = getShort(index).toInt() and 0xffff

    private fun ByteBuffer.uint(index: Int) = getInt(index).toLong() and 0xffffffffL

    /**
     * Detects whether the given zip is an AnyKernel3 package by looking for a
     * root-level "anykernel.sh" entry. Anything unreadable or non-zip is
     * treated as not-AnyKernel (i.e. a regular module).
     */
    fun isAnyKernel3Zip(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                ZipInputStream(BufferedInputStream(inputStream)).use { zip ->
                    var found = false
                    var scanned = 0
                    while (!found && scanned < MAX_SCAN_ENTRIES) {
                        val entry = zip.nextEntry ?: break
                        if (!entry.isDirectory &&
                            entry.name.trimStart('.', '/').equals(ANYKERNEL_MARKER, ignoreCase = true)
                        ) {
                            found = true
                        }
                        scanned++
                    }
                    found
                }
            } ?: false
        } catch (ignored: Exception) {
            false
        }
    }
}
