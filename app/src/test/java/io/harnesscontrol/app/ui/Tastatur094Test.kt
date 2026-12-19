package io.harnesscontrol.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.9.4, and the card with an own answer: the keyboard opens ONLY when he taps into a field.
 * Before: `imeNestedScroll` on the list pulled the keyboard up when the list was dragged or flung past its end (emulator, 0.9.3: second fling at the end of the chat, `mInputShown=true`, bilder/0.9.4 vorher-01).
 */
class Tastatur094Test {
    // --- the rules
    @Test fun aPullClosesAKeyboardThatIsUpWhenTheFingerGoesDownAndNeverOpensOne() {
        assertTrue(KeyboardRule.closesOnDrag(imeVisible = true, fingerDy = 12f))
        assertFalse("a keyboard that is down stays down, whatever the list does", KeyboardRule.closesOnDrag(imeVisible = false, fingerDy = 12f))
        assertFalse("a pull the other way (towards the newest, also past its end) does nothing", KeyboardRule.closesOnDrag(imeVisible = true, fingerDy = -12f))
        assertFalse(KeyboardRule.closesOnDrag(imeVisible = false, fingerDy = -400f))
    }

    @Test fun theFieldLetsGoOfTheFocusWhenTheKeyboardWentAway() {
        assertTrue(KeyboardRule.releasesFocus(wasVisible = true, visible = false))
        assertFalse(KeyboardRule.releasesFocus(wasVisible = false, visible = true))
        assertFalse(KeyboardRule.releasesFocus(wasVisible = true, visible = true))
        assertFalse(KeyboardRule.releasesFocus(wasVisible = false, visible = false))
    }

    @Test fun theConnectionClosesOnlyOnAUserDragAndTakesNothingFromTheList() {
        var closed = 0; var up = true
        val c = KeyboardCloseOnDrag({ up }, { closed++ })
        assertEquals(Offset.Zero, c.onPreScroll(Offset(0f, 30f), NestedScrollSource.UserInput))
        assertEquals(1, closed)
        c.onPreScroll(Offset(0f, 30f), NestedScrollSource.SideEffect) // a fling that goes on by itself does not count
        assertEquals(1, closed)
        up = false
        c.onPreScroll(Offset(0f, 30f), NestedScrollSource.UserInput)
        c.onPreScroll(Offset(0f, -30f), NestedScrollSource.UserInput)
        assertEquals("a keyboard that is down is left alone", 1, closed)
    }

    @Test fun theChatListDoesNotUseTheScrollThatPullsTheKeyboardUpAndNothingOpensItByCode() {
        val src = File("src/main/java/io/harnesscontrol/app/ui/ChatScreens.kt").readText()
        assertFalse("imeNestedScroll opens the keyboard at the end of the list", src.contains("imeNestedScroll"))
        assertTrue(src.contains("nestedScroll(closeOnDrag)"))
        assertFalse("no code opens the keyboard", Regex("""keyboard\??\.show\(|showSoftInput|requestFocus\(""").containsMatchIn(src.substringBefore("fun ChatSearchBar").replace(Regex("""LaunchedEffect\(Unit\) \{ focus\.requestFocus\(\) \}"""), "")))
    }
}
