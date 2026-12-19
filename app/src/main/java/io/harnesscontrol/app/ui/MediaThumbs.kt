package io.harnesscontrol.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.harnesscontrol.app.chat.ByteLru
import io.harnesscontrol.app.chat.thumbBudget
import io.harnesscontrol.app.chat.thumbSample
import kotlinx.coroutines.sync.Semaphore
import java.io.File

/**
 * The small pictures of the media grid (0.9.5). Read at most [THUMB_PX] on the long side (the file is opened twice: size first, then the reduced picture, 16 bit colour: half the memory) and kept in memory only, within
 * [thumbBudget]; nothing is written to the disk (the files themselves are what the chat has fetched into its cache folder anyway). [gate] lets three tiles fetch and decode at the same time, however many the grid shows.
 */
object MediaThumbs {
    const val THUMB_PX = 512

    private val lru = ByteLru<String, Bitmap>(thumbBudget(Runtime.getRuntime().maxMemory())) { it.allocationByteCount.toLong() }
    val gate = Semaphore(3)

    fun cached(fileId: String): Bitmap? = lru.get(fileId)

    fun put(fileId: String, b: Bitmap) = lru.put(fileId, b)

    /** Null if [f] is not a picture. Runs on the thread that calls it: call it from IO. */
    fun decode(f: File, maxPx: Int = THUMB_PX): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return null
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = thumbSample(o.outWidth, o.outHeight, maxPx); inPreferredConfig = Bitmap.Config.RGB_565 })
    }
}
