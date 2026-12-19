package io.harnesscontrol.app.chat

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.FileInputStream

/** A document the user picked, readable at any position (so an interrupted upload can continue). */
class UriSource private constructor(private val pfd: ParcelFileDescriptor, override val size: Long, override val identity: String) : ByteSource {
    private val ch = FileInputStream(pfd.fileDescriptor).channel

    override fun read(offset: Long, buf: ByteArray): Int {
        ch.position(offset)
        return ch.read(java.nio.ByteBuffer.wrap(buf))
    }

    override fun close() {
        runCatching { ch.close() }
        runCatching { pfd.close() }
    }

    companion object {
        /** Name and source of [uri]; null if it cannot be read. */
        fun open(cr: ContentResolver, uri: Uri): Pair<String, UriSource>? {
            val pfd = try { cr.openFileDescriptor(uri, "r") } catch (_: Exception) { null } ?: return null
            var name = "datei"
            var size = pfd.statSize
            cr.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
                }
            }
            if (size < 0) { pfd.close(); return null }
            return name to UriSource(pfd, size, "$size-${uri.hashCode()}-$name")
        }
    }
}
