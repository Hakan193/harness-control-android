package io.harnesscontrol.app.share

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

/** Contact pictures: a square [SIDE] px picture that fits into [Profile.MAX_PICTURE]. */
object Picture {
    const val SIDE = 128

    /** [raw] (any image the phone can read) as a centred square JPEG of at most 20 KB; null if it is not an image. */
    fun fit(raw: ByteArray): ByteArray? {
        val src = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
        val side = minOf(src.width, src.height)
        val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val small = Bitmap.createScaledBitmap(square, SIDE, SIDE, true)
        for (q in listOf(90, 80, 65, 50, 35, 20)) {
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, q, out)
            if (out.size() <= Profile.MAX_PICTURE) return out.toByteArray()
        }
        return null
    }

    fun bitmap(b: ByteArray?): Bitmap? = b?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
}
