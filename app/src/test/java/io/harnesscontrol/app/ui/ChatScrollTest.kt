package io.harnesscontrol.app.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test

/** dictated words do not scroll the field. (The keyboard and the end of the list: ChatA092Test.) 0.9.3: the field is state based, [InputText] is the String view of it. */
class ChatScrollTest {
    private fun text(state: TextFieldState) = InputText(state)

    // --- (2) dictation: the text grows by itself, the cursor goes to its end
    @Test fun dictatedTextMovesTheCursorToTheEnd() {
        val s = TextFieldState("hello", TextRange(5)); var t by text(s)
        t = "hello world and more"
        assertEquals("hello world and more", s.text.toString()); assertEquals(TextRange(20), s.selection)
    }

    @Test fun typingKeepsTheCursorWhereItIs() {
        val s = TextFieldState("hello world", TextRange(5)) // the user put the cursor into the middle and typed
        val t by text(s); assertEquals("hello world", t); assertEquals(TextRange(5), s.selection)
    }

    @Test fun aClearedFieldAfterSendingIsEmptyWithTheCursorAtTheStart() {
        val s = TextFieldState("sent", TextRange(4)); var t by text(s)
        t = ""
        assertEquals("", s.text.toString()); assertEquals(TextRange(0), s.selection)
    }

    @Test fun aDictationOnAFieldRestoredWithTheCursorAtTheStartStillGoesToTheEnd() {
        val s = TextFieldState("abc", TextRange(0)); var t by text(s)
        t = "abc def"
        assertEquals(TextRange(7), s.selection)
    }
}
