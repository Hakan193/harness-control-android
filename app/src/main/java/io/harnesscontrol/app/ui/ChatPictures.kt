package io.harnesscontrol.app.ui

import android.content.Context

/**
 * 0.9.5: the shape of a picture in a bubble. The channel tells the app a picture's name and size, not its width and height; the list must not jump when the picture arrives. So the app remembers
 * the shape of every picture it has seen or sent: a picture that is shown again, and every picture sent from this phone, has its right shape from the first frame. Only a picture of someone else seen for the
 * very first time is laid out as 4:3 and corrected once it is there (the proposal to let the service report width and height is in the report).
 */
object PictureShape {
    const val DEFAULT_RATIO = 4f / 3f
    private const val MIN_RATIO = 0.6f // taller than this is cut at the sides of the box
    private const val MAX_RATIO = 1.8f

    /** Width to height of a picture of [w] x [h], limited to what a bubble can show well; null if a side is not known. */
    fun ratio(w: Int, h: Int): Float? = if (w > 0 && h > 0) (w.toFloat() / h).coerceIn(MIN_RATIO, MAX_RATIO) else null

    fun pack(w: Int, h: Int) = "${w}x$h"

    fun unpack(s: String?): Float? {
        val p = s?.split('x') ?: return null
        return if (p.size == 2) ratio(p[0].toIntOrNull() ?: return null, p[1].toIntOrNull() ?: return null) else null
    }

    /** Keys: by file id (what the service gave) or, for a picture sent from this phone, by its own name, which the service keeps (`bild-<date>-<time>.jpg`). */
    fun idKey(id: String) = "id:$id"
    fun nameKey(name: String) = if (name.startsWith("bild-")) "name:$name" else null
}

/** The memory of the shapes (a small file of the app; at most [LIMIT] entries, the oldest half goes when it is full). */
object PictureDims {
    private const val LIMIT = 600
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("hc_picdims", Context.MODE_PRIVATE)

    fun ratioOf(ctx: Context, id: String?, name: String): Float? {
        val p = prefs(ctx)
        return PictureShape.unpack(id?.let { p.getString(PictureShape.idKey(it), null) }) ?: PictureShape.unpack(PictureShape.nameKey(name)?.let { p.getString(it, null) })
    }

    fun put(ctx: Context, key: String?, w: Int, h: Int) {
        if (key == null || PictureShape.ratio(w, h) == null) return
        val p = prefs(ctx)
        if (p.getString(key, null) == PictureShape.pack(w, h)) return
        p.edit().apply { if (p.all.size >= LIMIT) p.all.keys.take(LIMIT / 2).forEach { remove(it) }; putString(key, PictureShape.pack(w, h)) }.apply()
    }
}
