package io.harnesscontrol.app.ui

// 0.9.5: the numbers of the clock's timing and size, plain data (no Compose), so that a test can run them and another movement model can change them.

/**
 * The beat of the movement (0.9.5): redrawn [WORK_FPS] times a second, smooth for the swing of the balance, light enough for the battery (the Python model counts in real time; a beat of the escapement is too short to see at this rate).
 * [due] says whether a frame is far enough from the last one that was used. A frame time is a multiple of the refresh period (8.333... ms at 120 Hz); the exact test "at least 33 333 333 ns" missed the fourth frame at 120 Hz by one
 * nanosecond (4 x 8 333 333 = 33 333 332) and took the fifth: 24 instead of 30 steps a second, and uneven ones. A frame that is early by less than half a 120 Hz frame still counts.
 */
object ClockBeat {
    const val WORK_FPS = 30
    private const val PERIOD_NS = 1_000_000_000L / WORK_FPS
    private const val SLACK_NS = 4_000_000L // under half of 8.33 ms: no refresh rate up to 120 Hz lets a frame in too early (3 frames at 120 Hz are 25 ms, 4 are 33.3 ms)

    fun due(frameNs: Long, lastNs: Long): Boolean = frameNs - lastNs >= PERIOD_NS - SLACK_NS
}

/** The side of the square the movement is drawn in, as a share of the dial's side: its farthest part ends at about 62 % of the dial radius (the ring plate at 64.5 %) (Uhrwerk.EXTENT), the rest is margin for strokes and teeth. */
const val MOVEMENT_SHARE = 0.72f
