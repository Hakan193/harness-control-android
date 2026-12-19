package io.harnesscontrol.app.voice.auto

import io.harnesscontrol.app.voice.AutoPhase
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaKeysTest {
    @Test fun playPauseAndTheHeadsetButtonAreTheBigButton() { for (k in listOf(KEY_PLAY_PAUSE, KEY_PLAY, KEY_PAUSE, KEY_HEADSETHOOK)) assertEquals(k.toString(), KeyAction.TAP, keyAction(k, AutoPhase.READ)) }

    @Test fun nextSendsOnlyWhileDictating() { assertEquals(KeyAction.SEND, keyAction(KEY_NEXT, AutoPhase.LISTEN)); assertEquals(KeyAction.NONE, keyAction(KEY_NEXT, AutoPhase.READ)); assertEquals(KeyAction.NONE, keyAction(KEY_NEXT, AutoPhase.WAKE)) }

    @Test fun previousDeletesTheLastSentenceOnlyWhileDictating() { assertEquals(KeyAction.DELETE, keyAction(KEY_PREVIOUS, AutoPhase.LISTEN)); assertEquals(KeyAction.NONE, keyAction(KEY_PREVIOUS, AutoPhase.READ)) }

    @Test fun stopIsStop() { assertEquals(KeyAction.HALT, keyAction(KEY_STOP, AutoPhase.READ)) }

    @Test fun nothingWorksWhenAutoIsOff() { for (k in listOf(KEY_PLAY_PAUSE, KEY_NEXT, KEY_PREVIOUS, KEY_STOP)) assertEquals(KeyAction.NONE, keyAction(k, AutoPhase.OFF)) }

    @Test fun otherKeysAreNotOurs() { assertEquals(KeyAction.NONE, keyAction(24, AutoPhase.LISTEN)) } // volume up
}
