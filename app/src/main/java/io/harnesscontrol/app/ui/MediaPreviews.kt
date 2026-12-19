package io.harnesscontrol.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import io.harnesscontrol.app.chat.Previews
import io.harnesscontrol.app.chat.thumbBudget
import java.io.File

/** A preview picture; [durationMs] is the length of a video (0 for a PDF). */
class Preview(val bitmap: Bitmap, val durationMs: Long = 0)

/**
 * The first page of a PDF and the first frame of a video for the tiles of the media page (0.9.5). Only files that are already on the phone are given to it: nothing is fetched for a preview.
 * One preview at a time in the background ([Previews]); a broken, protected or unreadable file gives null once and is not tried again, the tile then shows its sign.
 */
object MediaPreviews {
    private val previews = Previews<Preview>(thumbBudget(Runtime.getRuntime().maxMemory()) / 2, { it.bitmap.allocationByteCount.toLong() })

    fun cached(fileId: String): Preview? = previews.cached(fileId)

    fun isBroken(fileId: String) = previews.isBroken(fileId)

    suspend fun pdf(fileId: String, f: File): Preview? = previews.make(fileId) { firstPage(f) }

    suspend fun video(fileId: String, f: File): Preview? = previews.make(fileId) { firstFrame(f) }

    /** PdfRenderer: one page open at a time, closed again at once; a protected file throws SecurityException, a damaged one IOException (both are caught by [Previews]). */
    private fun firstPage(f: File): Preview? {
        val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            val renderer = PdfRenderer(pfd)
            try {
                if (renderer.pageCount < 1) return null
                val page = renderer.openPage(0)
                try {
                    val scale = MediaThumbs.THUMB_PX.toFloat() / maxOf(page.width, page.height).coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE) // a PDF page has no background of its own: the paper
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return Preview(bmp)
                } finally { page.close() }
            } finally { renderer.close() }
        } finally { pfd.close() }
    }

    private fun firstFrame(f: File): Preview? {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frame = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val big = maxOf(frame.width, frame.height)
            if (big <= MediaThumbs.THUMB_PX) return Preview(frame, ms)
            val k = MediaThumbs.THUMB_PX.toFloat() / big
            val small = Bitmap.createScaledBitmap(frame, (frame.width * k).toInt().coerceAtLeast(1), (frame.height * k).toInt().coerceAtLeast(1), true)
            if (small !== frame) frame.recycle()
            return Preview(small, ms)
        } finally { r.release() }
    }
}
