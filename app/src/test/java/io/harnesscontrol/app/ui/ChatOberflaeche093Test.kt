package io.harnesscontrol.app.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.harnesscontrol.app.sessions.SessionUsage
import io.harnesscontrol.app.sessions.UsageWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** 0.9.3: the three things he sees: the paste entry of the attach menu, the width of the input field, the usage lines at the top of the chat. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-w412dp-h900dp")
@ConscryptMode(ConscryptMode.Mode.OFF)
class ChatOberflaeche093Test {
    @get:Rule val rule = createComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    class PicProvider : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = if (uri.lastPathSegment == "foto") "image/jpeg" else null
        override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
        override fun insert(u: Uri, v: ContentValues?): Uri? = null
        override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
        override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private fun clip(c: ClipData?) { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(c ?: ClipData.newPlainText("", "")) }

    // --- A: the paste entry
    private class Seen { val pics = mutableListOf<Uri>(); var none = 0; var done = 0 }
    private fun showItem(s: Seen) = rule.setContent { AttachPasteItem({ s.pics.add(it) }, { s.none++ }, { s.done++ }) }

    @Test fun theEntryIsThereWhenTheClipboardIsEmpty() {
        clip(null); showItem(Seen())
        rule.onNodeWithText("Bild aus Zwischenablage einfügen").assertIsDisplayed()
    }

    @Test fun textOnTheClipboardGivesTheHintAndNoPicture() {
        clip(ClipData.newPlainText("t", "nur Text")); val s = Seen(); showItem(s)
        rule.onNodeWithText("Bild aus Zwischenablage einfügen").performClick()
        assertEquals(1, s.none); assertEquals(emptyList<Uri>(), s.pics); assertEquals(1, s.done)
    }

    @Test fun aPictureThatTheClipSaysIsAPictureIsTaken() {
        val u = Uri.parse("content://hc.test/irgendwas")
        clip(ClipData(ClipDescription("b", arrayOf("image/png")), ClipData.Item(u))); val s = Seen(); showItem(s)
        rule.onNodeWithText("Bild aus Zwischenablage einfügen").performClick()
        assertEquals(listOf(u), s.pics); assertEquals(0, s.none)
    }

    @Test fun aUriWithoutImageTypeInTheClipIsAPictureWhenTheProviderSaysSo() { // the clipboard tray of Samsung: the clip says "uri-list", the provider knows better
        Robolectric.setupContentProvider(PicProvider::class.java, "hc.test")
        val u = Uri.parse("content://hc.test/foto")
        clip(ClipData(ClipDescription("b", arrayOf("text/uri-list")), ClipData.Item(u)))
        assertEquals(u, clipboardPicture(ctx))
    }

    @Test fun aUriThatNoOneTypesAsAPictureIsNoPicture() {
        Robolectric.setupContentProvider(PicProvider::class.java, "hc.test")
        clip(ClipData(ClipDescription("b", arrayOf("text/uri-list")), ClipData.Item(Uri.parse("content://hc.test/akte"))))
        assertNull(clipboardPicture(ctx))
    }

    // --- B: the field over the whole width, the tools under it
    @Test fun theFieldIsAsWideAsTheMessagesAndTheToolsAreUnderIt() {
        rule.setContent {
            Column(Modifier.width(412.dp).padding(horizontal = 12.dp)) { // the chat column: list and input have the same width
                Box(Modifier.fillMaxWidth().height(40.dp).testTag("liste"))
                ChatComposerLayout(
                    field = { ChatInputField(TextFieldState(), GuardFlow(), true, false, "Nachricht", null, {}, {}, Modifier.fillMaxWidth().testTag("feld")) },
                    tools = { Box(Modifier.size(48.dp).testTag("klammer")); Box(Modifier.size(48.dp).testTag("kamera")) },
                    action = { Box(Modifier.size(48.dp).testTag("senden")) },
                )
            }
        }
        val list = rule.onNodeWithTag("liste").getUnclippedBoundsInRoot(); val field = rule.onNodeWithTag("feld").getUnclippedBoundsInRoot()
        // 0.9.5 (look "Ruhe"): the composer sits 4 dp in from each side (ChatComposerLayout); the tools beside the field still take no width, so the field is the width of the list minus exactly these 2 x 4 dp
        assertEquals("field as wide as the list minus the 4 dp inset on each side", (list.right - list.left).value - 8f, (field.right - field.left).value, 0.5f)
        val clip = rule.onNodeWithTag("klammer").getUnclippedBoundsInRoot(); val send = rule.onNodeWithTag("senden").getUnclippedBoundsInRoot()
        assertTrue("tools under the field", clip.top >= field.bottom - 0.5.dp); assertTrue("send under the field", send.top >= field.bottom - 0.5.dp)
        assertEquals("send button on the right edge of the composer (4 dp in)", list.right.value - 4f, send.right.value, 0.5f)
        rule.onNodeWithTag("senden").assertHeightIsEqualTo(48.dp)
    }

    // --- C: the usage lines
    private fun usage(est: Boolean = false) = SessionUsage(UsageWindow(42.0, 2_000_000_000L), UsageWindow(52.0, 2_000_000_000L + 86_400L), est)
    private fun showUsage(u: SessionUsage) = rule.setContent { MaterialTheme { Column(Modifier.width(412.dp)) { Box(Modifier.testTag("alle")) { UsageLines(u, 1_999_990_000L) } } } }

    @Test fun theTextSaysUsedAndResetsNotBack() { // used_percentage of the status line is what is USED; "zurück" read as "52 % left"
        showUsage(usage())
        rule.onNodeWithText("Woche: 52 % verbraucht", substring = true).assertIsDisplayed()
        rule.onNodeWithText("5 h: 42 % verbraucht", substring = true).assertIsDisplayed()
        rule.onAllNodesWithText("neu ", substring = true).assertCountEquals(2) // 0.9.4: "neu 14:30", no longer "neu ab"
        assertEquals(0, rule.onAllNodesWithText("zurück", substring = true).fetchSemanticsNodes().size)
    }
}
