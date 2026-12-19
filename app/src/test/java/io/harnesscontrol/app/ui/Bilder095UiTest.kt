package io.harnesscontrol.app.ui

import android.net.Uri
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** 0.9.5: the text of each picture lives with the picture; the preview field writes into the picture that is shown. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class Bilder095UiTest {
    @get:Rule val rule = createComposeRule()
    private fun uri(n: Int) = Uri.parse("content://hc.test/bild$n.jpg")
    private fun drafts(vararg texts: String) = PictureDrafts().also { d -> d.putBack(texts.mapIndexed { i, t -> PicDraft(i.toLong(), uri(i)).also { p -> p.caption.setTextAndPlaceCursorAtEnd(t) } }) }

    @Test fun theTextOfAPictureStaysWhenItIsEditedAndOthersAreNotTouched() {
        val d = drafts("eins", "zwei")
        val before = d.items[0].caption
        d.replace(0, uri(9)) // an edit gives the picture a new file
        assertEquals(uri(9), d.items[0].uri); assertSame(before, d.items[0].caption); assertEquals("eins", d.items[0].text); assertEquals("zwei", d.items[1].text)
    }

    @Test fun takingPicturesOutKeepsTheTextOfTheOthersAndTellsWhenNoneIsLeft() {
        val d = drafts("a", "b", "c")
        assertTrue(d.remove(1)); assertEquals(listOf("a", "c"), d.items.map { it.text })
        assertTrue(d.remove(0)); assertFalse(d.remove(0)) // the last one: the preview has nothing to show
    }

    @Test fun aThrownAwayPreviewHasNothingToGiveBackAndASentOneIsEmpty() {
        assertNull(PictureDrafts().cancel())
        val d = drafts("x"); d.sent()
        assertTrue(d.items.isEmpty()); assertFalse(d.open)
    }

    @Test fun thePictureThatDidNotGoOutComesBackInFrontOfTheOthersWithItsText() {
        val d = drafts("c")
        d.putBack(listOf(PicDraft(5, uri(5)).also { it.caption.setTextAndPlaceCursorAtEnd("a") }, PicDraft(6, uri(6)).also { it.caption.setTextAndPlaceCursorAtEnd("b") }))
        assertEquals(listOf("a", "b", "c"), d.items.map { it.text }); assertTrue(d.open)
    }

    @Test fun theFieldOfThePreviewWritesIntoTheShownPictureOnly() {
        val d = drafts("", "")
        rule.setContent { PicturePreview(d, motion = false, sending = false, note = null, onAdd = {}, onSend = {}, onCancel = {}) }
        rule.onNodeWithTag("pp_caption").performTextInput("Erstes Bild")
        rule.waitForIdle()
        assertEquals("Erstes Bild", d.items[0].text); assertEquals("", d.items[1].text)
    }
}
