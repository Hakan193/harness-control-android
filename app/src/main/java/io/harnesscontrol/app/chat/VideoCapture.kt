package io.harnesscontrol.app.chat

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** "Record video" in the attach menu: the camera app of the phone records into a file of ours, and the result goes the way of every other file (not through the picture editor). */
object VideoCapture {
    /** Low quality and a ceiling, so a clip stays small (the service takes up to 100 MiB per file). */
    const val SIZE_LIMIT_BYTES = 25L * 1024 * 1024
    const val DURATION_LIMIT_S = 60

    /** The name of a new clip, e.g. video-20261217-160213.mp4. */
    fun fileName(now: LocalDateTime): String = "video-" + now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".mp4"

    /** True when the camera app delivered a usable clip: it said OK and the file has content. */
    fun usable(resultOk: Boolean, size: Long): Boolean = resultOk && size > 0
}
