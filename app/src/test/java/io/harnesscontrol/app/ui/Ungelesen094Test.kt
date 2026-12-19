package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem
import io.harnesscontrol.app.chat.unreadIdsOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** 0.9.4: the line "Ungelesene Nachrichten", the list that opens there, the unread that stand out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-w384dp-h832dp-440dpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class Ungelesen094Test {
    @get:Rule val rule = createComposeRule()

    private fun asst(id: String, ts: Double) = TextItem(id, ts, Sender.ASSISTANT, "t")
    private fun mine(id: String, ts: Double) = TextItem(id, ts, Sender.USER, "t")

    @Test fun theUnreadAreTheAssistantsTextsAfterTheLastLookInTheOrderOfTheChat() {
        val items = listOf(asst("a", 100.0), mine("b", 150.0), asst("c", 210.0), mine("d", 220.0), asst("e", 230.0), asst("x", 0.0))
        assertEquals(listOf("c", "e"), unreadIdsOf(items, 200.0))
        assertEquals("exactly on the time of the look is read", listOf("e"), unreadIdsOf(items, 210.0))
    }

    @Test fun aChatNeverOpenedHasNoSince() { assertEquals(emptyList<String>(), unreadIdsOf(listOf(asst("a", 100.0)), 0.0)) }

    @Test fun nothingNewMeansNoLine() { assertEquals(emptyList<String>(), unreadIdsOf(listOf(asst("a", 100.0), asst("b", 120.0)), 120.0)) }

    @Test fun theLineSaysUnreadMessages() {
        rule.setContent { MaterialTheme { UnreadDivider() } }
        rule.onNodeWithText("Ungelesene Nachrichten").assertIsDisplayed()
    }

    // --- the list: reversed like the chat (0 = the newest, at the bottom); 30 entries of 100 dp in a screen of 500 dp
    private lateinit var scope: CoroutineScope
    private lateinit var state: androidx.compose.foundation.lazy.LazyListState
    private fun list() = rule.setContent {
        MaterialTheme {
            scope = rememberCoroutineScope(); state = rememberLazyListState()
            Box(Modifier.height(500.dp).testTag("viewport")) {
                LazyColumn(Modifier.fillMaxWidth(), state = state, reverseLayout = true) { itemsIndexed(List(30) { it }) { i, _ -> Box(Modifier.height(100.dp).fillMaxWidth().testTag("e$i")) { Text("e$i") } } }
            }
        }
    }

    private fun top(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().top.value

    @Test fun theFirstUnreadStandsAtTheTopAndTheNewerOnesFollowBelow() {
        list()
        rule.runOnIdle { scope.launch { state.showFromTop(10) } }; rule.waitForIdle()
        assertEquals("the first unread at the top edge", 0f, top("e10"), 1f)
        rule.onNodeWithTag("e9").assertIsDisplayed(); rule.onNodeWithTag("e6").assertIsDisplayed() // the newer ones come under it
    }

    @Test fun withTheEntryAtTheBottomEdgeOnlyItWouldShowAndTheNewerOnesWouldBeOffScreen() { // the counter test: what a plain scrollToItem does
        list()
        rule.runOnIdle { scope.launch { state.scrollToItem(10) } }; rule.waitForIdle()
        assertEquals(400f, top("e10"), 1f) // the bottom edge: it is the lowest on the screen, the unread under it are out of sight
    }

    @Test fun fewUnreadDoNotPullTheListPastItsNewestEntry() {
        list()
        rule.runOnIdle { scope.launch { state.showFromTop(2) } }; rule.waitForIdle()
        rule.onNodeWithTag("e0").assertIsDisplayed(); rule.onNodeWithTag("e2").assertIsDisplayed()
        assertTrue("the newest entry stays at the bottom edge", top("e0") >= 399f)
    }

    // the limits of the session arrive a moment after the chat opened and take room above the list (the list is anchored at the bottom, its top gets cut)
    private var above by androidx.compose.runtime.mutableIntStateOf(0)
    private fun listWithLinesAbove() = rule.setContent {
        MaterialTheme {
            scope = rememberCoroutineScope(); state = rememberLazyListState()
            Column(Modifier.height(500.dp)) {
                Box(Modifier.fillMaxWidth().height(above.dp))
                LazyColumn(Modifier.fillMaxWidth().weight(1f), state = state, reverseLayout = true) { itemsIndexed(List(30) { it }) { i, _ -> Box(Modifier.height(100.dp).fillMaxWidth().testTag("e$i")) { Text("e$i") } } }
            }
        }
    }

    @Test fun theFirstUnreadStaysAtTheTopWhenLinesAppearAboveTheList() {
        above = 0; listWithLinesAbove()
        rule.runOnIdle { scope.launch { state.showFromTopSettled(10) } }; rule.waitForIdle()
        rule.runOnIdle { above = 60 }; rule.waitForIdle()
        assertEquals("the top of the list is now at 60 and the first unread stands there", 60f, top("e10"), 1f)
    }

    @Test fun withoutTheSettlingTheFirstUnreadWouldSlipUnderTheLinesThatCame() { // the counter test: showFromTop alone
        above = 0; listWithLinesAbove()
        rule.runOnIdle { scope.launch { state.showFromTop(10) } }; rule.waitForIdle()
        rule.runOnIdle { above = 60 }; rule.waitForIdle()
        assertEquals("cut off at the top by the 60 that came", 0f, top("e10"), 1f)
    }
}
