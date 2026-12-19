package io.harnesscontrol.app.voice

import kotlin.math.roundToInt

/** how fast the voice reads, from half to double speed in steps of a quarter. */
object SpeechRate {
    const val MIN = 0.5f
    const val MAX = 2f
    const val STEP = 0.25f
    const val DEFAULT = 1f
    const val STEPS = 5 // the slider's steps between MIN and MAX

    /** Snapped to the nearest step, then kept between [MIN] and [MAX]. */
    fun clamp(v: Float): Float = ((v / STEP).roundToInt() * STEP).coerceIn(MIN, MAX)

    fun fromStore(s: String?): Float = s?.toFloatOrNull()?.takeIf { it.isFinite() }?.let(::clamp) ?: DEFAULT
}
