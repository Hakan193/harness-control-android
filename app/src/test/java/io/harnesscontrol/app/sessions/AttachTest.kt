package io.harnesscontrol.app.sessions

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachTest {
    private val s = DetectedSession(HARNESSES.first(), "/w", 5, 1, TmuxRef("hc", "hc-a", 0))

    @Test fun untilTheServerPartExistsTheAnswerIsNotAvailable() = runBlocking { assertTrue(UnavailableAttacher.attach(s) is AttachResult.NotAvailable) }

    @Test fun theStandInRecordsWhatWasAttached() = runBlocking {
        val f = FakeAttacher(); assertTrue(f.attach(s) is AttachResult.Done); assertEquals(listOf(s), f.attached)
        assertTrue(FakeAttacher(AttachResult.Failed("x")).attach(s) is AttachResult.Failed)
    }
}
