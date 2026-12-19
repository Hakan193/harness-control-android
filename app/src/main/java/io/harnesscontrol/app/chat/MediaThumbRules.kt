package io.harnesscontrol.app.chat

import kotlinx.coroutines.sync.withLock

/** Rules for the small pictures of the media page (no Android classes, so they run in the unit tests). */

/** The power of two to read a picture of [w] x [h] with so that its long side is at most [maxPx] (BitmapFactory.inSampleSize); 1 for a picture that is small enough or has no size. */
fun thumbSample(w: Int, h: Int, maxPx: Int): Int {
    var s = 1
    while (w > 0 && maxOf(w, h) / s > maxPx) s *= 2
    return s
}

/** Memory for the pictures kept for the grid: a sixteenth of what the app may use, at least 4 MB and at most 32 MB. */
fun thumbBudget(maxMemory: Long): Long = (maxMemory / 16).coerceIn(4L shl 20, 32L shl 20)

/** A cache that holds at most [maxBytes] of values (by [sizeOf]); the one used longest ago goes first. One value alone that is larger than the whole cache is not kept. */
class ByteLru<K : Any, V : Any>(private val maxBytes: Long, private val sizeOf: (V) -> Long) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var bytes = 0L

    val size get() = synchronized(this) { map.size }
    val usedBytes get() = synchronized(this) { bytes }

    fun get(key: K): V? = synchronized(this) { map[key] }

    fun put(key: K, value: V) = synchronized(this) {
        map.remove(key)?.let { bytes -= sizeOf(it) }
        val n = sizeOf(value)
        if (n > maxBytes) return@synchronized
        map[key] = value; bytes += n
        val old = map.entries.iterator()
        while (bytes > maxBytes && old.hasNext()) { val e = old.next(); bytes -= sizeOf(e.value); old.remove() }
    }
}

/**
 * Previews that are made one after the other, in the background ([context]), and kept within [maxBytes]. PdfRenderer allows one open page at a time and a video decoder is heavy: [lock] lets one [make] draw at once.
 * [draw] returns null or throws for a file that is broken, protected or no good: that is remembered ([isBroken]) and the file is not tried again; nothing ever propagates to the screen.
 */
class Previews<T : Any>(maxBytes: Long, sizeOf: (T) -> Long, private val context: kotlin.coroutines.CoroutineContext = kotlinx.coroutines.Dispatchers.IO) {
    private val cache = ByteLru<String, T>(maxBytes, sizeOf)
    private val lock = kotlinx.coroutines.sync.Mutex()
    private val broken = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun cached(id: String): T? = cache.get(id)
    fun isBroken(id: String) = id in broken

    suspend fun make(id: String, draw: () -> T?): T? {
        cache.get(id)?.let { return it }
        if (id in broken) return null
        val made = lock.withLock {
            kotlinx.coroutines.withContext(context) { try { draw() } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } }
        }
        if (made == null) broken += id else cache.put(id, made)
        return made
    }
}

/** "0:07", "12:34", "1:02:03" for a length in milliseconds (rounded down to whole seconds); negative counts as 0. */
fun durationText(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000)
    val h = s / 3600; val m = s % 3600 / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
