package io.harnesscontrol.app.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** 0.9.3: pasting a picture from the clipboard did not work. The picture of the clipboard or the keyboard must reach [ChatInputField] as an image, text stays text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF) // the app brings conscrypt-android (no JVM native library); Robolectric's own provider is not needed here
class ChatInputFieldTest {
    @get:Rule val rule = createComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val key = "sk-ant-api03-" + "aB3xK9mQ2vL7nR4tY8wZ5cF1dG6hJ0pS" // made up from pieces, not real

    private fun clip(c: ClipData) { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(c) }
    private fun clipImage() = clip(ClipData(ClipDescription("bild", arrayOf("image/png")), ClipData.Item(Uri.parse("content://hc.test/bild.png"))))
    private fun clipText(t: String) = clip(ClipData.newPlainText("t", t))

    private class Host(val state: TextFieldState = TextFieldState(), val guard: GuardFlow = GuardFlow(), val images: MutableList<Uri> = mutableListOf(), var edited: Int = 0)

    private fun show(h: Host, acceptImages: Boolean = true) {
        rule.setContent {
            ChatInputField(h.state, h.guard, enabled = true, readOnly = false, placeholder = "Nachricht",
                onImage = if (acceptImages) ({ u -> h.images.add(u) }) else null, onEnter = {}, onEdited = { h.edited++ }, modifier = Modifier.testTag("feld"))
        }
    }

    private fun paste() {
        rule.onNodeWithTag("feld").requestFocus()
        rule.waitForIdle()
        rule.onNodeWithTag("feld").performSemanticsAction(SemanticsActions.PasteText)
        rule.waitForIdle()
    }

    @Test fun aPictureOnTheClipboardArrivesAsAnImageAndNotAsText() {
        val h = Host(); show(h); clipImage(); paste()
        assertEquals(listOf(Uri.parse("content://hc.test/bild.png")), h.images)
        assertEquals("", h.state.text.toString())
    }

    @Test fun aPictureIsNotTakenWhenImagesAreSwitchedOff() {
        val h = Host(); show(h, acceptImages = false); clipImage(); paste()
        assertEquals(emptyList<Uri>(), h.images)
    }

    @Test fun pastedTextStaysTextAndIsReported() {
        val h = Host(); show(h); clipText("Hallo Welt"); paste()
        assertEquals("Hallo Welt", h.state.text.toString()); assertEquals(emptyList<Uri>(), h.images); assert(h.edited > 0)
    }

    @Test fun aPastedKeyIsNotLeftInTheFieldAndOpensTheVaultQuestion() {
        val h = Host(); show(h); clipText("Nimm $key bitte"); paste()
        assertEquals("", h.state.text.toString()); assertNotNull(h.guard.waiting)
    }

    @Test fun aPastedKeyThatIsKeptAsItIsComesBackWhenTheUserAnswers() {
        val h = Host(); show(h); clipText("Nimm $key bitte"); paste()
        val w = h.guard.waiting!!; w.go(w.text); rule.waitForIdle()
        assertEquals("Nimm $key bitte", h.state.text.toString())
    }

    @Test fun harmlessTextOpensNoQuestion() {
        val h = Host(); show(h); clipText("Das ist ein ganz harmloser Satz, lang genug"); paste()
        assertNull(h.guard.waiting)
    }
}
