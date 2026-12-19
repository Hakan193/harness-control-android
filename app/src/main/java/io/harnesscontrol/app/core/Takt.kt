package io.harnesscontrol.app.core

/**
 * 0.9.5: one beat for everything that only decorates (the three dots of "working", the breathing of a placeholder). Both read the same clock instead of one transition each;
 * the clock runs only while something that uses it is on the screen (ui/Bewegung.kt). Pure arithmetic, so it can be tested.
 */
object Takt {
    /** Where in its run of [periodMs] the time [nowMs] is, 0 until 1. */
    fun phase(nowMs: Long, periodMs: Int): Float = ((nowMs % periodMs + periodMs) % periodMs) / periodMs.toFloat()

    /** The opacity of a breathing placeholder: 1, down to [ThemaWerte.ATMEN_TIEF] in the middle of [ThemaWerte.ATMEN_MS], back to 1; a straight line each way. */
    fun breath(nowMs: Long): Float {
        val p = phase(nowMs, ThemaWerte.ATMEN_MS)
        val down = if (p < 0.5f) p * 2f else 2f - p * 2f // 0 -> 1 -> 0 over one run
        return 1f - (1f - ThemaWerte.ATMEN_TIEF) * down
    }
}

/** 0.9.5: the entries of a menu come in one after the other. */
object Staffel {
    /** The delay of entry [index] (0 = the first) in ms; entries from [ThemaWerte.MENUE_STUFEN] on come with the last step, so that a long menu does not take long to show. */
    fun verzoegerungMs(index: Int): Int = index.coerceIn(0, ThemaWerte.MENUE_STUFEN - 1) * ThemaWerte.MENUE_STAFFEL_MS
}
