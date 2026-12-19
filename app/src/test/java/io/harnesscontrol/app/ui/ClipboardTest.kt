package io.harnesscontrol.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardTest {
    private class Sink : ClipSink {
        var text: String? = null; var sensitive = false; var foreign = false; var clears = 0
        override fun put(label: String, text: String, sensitive: Boolean) { this.text = text; this.sensitive = sensitive; foreign = false }
        override fun isOurs(label: String) = text != null && !foreign
        override fun clear() { text = null; clears++ }
    }
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()
    private val sink = Sink()
    private val clip = SensitiveClip(sink) { ms, r -> timers += ms to r }

    @Test fun itIsMarkedSensitiveAndGoneAfterThirtySeconds() {
        clip.copy("geheim")
        assertEquals("geheim", sink.text); assertTrue(sink.sensitive)
        assertEquals(30_000L, timers.single().first)
        timers.single().second()
        assertEquals(null, sink.text)
    }

    @Test fun anOlderTimerDoesNotCutTheNewerCopyShort() {
        clip.copy("eins"); clip.copy("zwei")
        timers[0].second()
        assertEquals("zwei", sink.text)
        timers[1].second()
        assertEquals(null, sink.text)
    }

    @Test fun somethingTheUserCopiedInTheMeantimeStays() {
        clip.copy("geheim"); sink.text = "etwas anderes"; sink.foreign = true
        timers.single().second()
        assertEquals("etwas anderes", sink.text); assertEquals(0, sink.clears)
    }

    @Test fun lockingClearsAtOnceAndTheTimerThenDoesNothingMore() {
        clip.copy("geheim"); clip.clearNow()
        assertEquals(null, sink.text); assertEquals(1, sink.clears)
        timers.single().second()
        assertEquals(1, sink.clears)
    }

    @Test fun nothingToClearIsNoError() {
        clip.clearNow(); assertFalse(sink.sensitive); assertEquals(0, sink.clears)
    }
}
