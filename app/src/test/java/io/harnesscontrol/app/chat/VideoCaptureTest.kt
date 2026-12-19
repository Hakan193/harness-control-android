package io.harnesscontrol.app.chat

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoCaptureTest {
    @Test fun nameHasTheTimeAndTheEnding() {
        assertEquals("video-20261217-160213.mp4", VideoCapture.fileName(LocalDateTime.of(2026, 12, 17, 16, 2, 13)))
    }

    @Test fun onlyANonEmptyClipOfAnOkResultIsSent() {
        assertTrue(VideoCapture.usable(true, 1))
        assertFalse(VideoCapture.usable(true, 0)) // cancelled in the camera app: an empty file may be left
        assertFalse(VideoCapture.usable(false, 5_000))
    }

    @Test fun clipsStaySmall() {
        assertTrue(VideoCapture.SIZE_LIMIT_BYTES in 1..(100L * 1024 * 1024)) // below the service's limit per file
        assertTrue(VideoCapture.DURATION_LIMIT_S in 1..300)
    }
}
