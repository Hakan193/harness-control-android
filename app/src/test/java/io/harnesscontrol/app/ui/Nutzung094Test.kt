package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.sessions.SessionUsage
import io.harnesscontrol.app.sessions.UsageWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * 0.9.4: the usage at the top of the chat in own FULL lines, as wide as the S24 Ultra really is
 * (1080 px at 450 dpi = 384 dp) and with the letters of the larger setting (1.3). The line 1 is the cost, line 2 "5 h: X % verbraucht · neu HH:MM", line 3 "Woche: Y % verbraucht · neu <Tag>";
 * the thin bar sits UNDER its text, so that it never takes room from the words.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-w384dp-h832dp-440dpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class Nutzung094Test {
    @get:Rule val rule = createComposeRule()
    private val now = 1_999_990_000L
    private fun usage() = SessionUsage(UsageWindow(42.0, now + 3 * 3600L), UsageWindow(52.0, now + 2 * 86_400L))
    private val costText = "Kosten \$12.34 · 1 h 05 min"
    private val ctxText = "Kontext 63 %"

    private fun show(scale: Float, u: SessionUsage = usage(), costOn: Boolean = true) = rule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
            MaterialTheme { Column(Modifier.width(384.dp)) { UsageLines(u, now, { Text(costText, Modifier.testTag("kosten")) }, { Text(ctxText, Modifier.testTag("kontext")) }, costOn) } }
        }
    }

    private fun layout(n: SemanticsNodeInteraction): TextLayoutResult { val l = mutableListOf<TextLayoutResult>(); n.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(l); return l[0] }
    private fun why(n: SemanticsNodeInteraction): String = layout(n).let { r -> "lines=${r.lineCount} ellipsized=${r.isLineEllipsized(0)} overflowWidth=${r.didOverflowWidth} size=${r.size} constraints=${r.layoutInput.constraints} style=${r.layoutInput.style.fontSize} text=${r.layoutInput.text}" }
    private fun whole(n: SemanticsNodeInteraction): Boolean = layout(n).let { r -> r.lineCount == 1 && !r.isLineEllipsized(0) } // one line and no "…" (didOverflowWidth is not used: Robolectric reports a width of 33 px for a whole line)

    private fun everyLineIsWhole() {
        val five = rule.onNodeWithText("5 h: 42 % verbraucht", substring = true); val week = rule.onNodeWithText("Woche: 52 % verbraucht", substring = true)
        five.assertIsDisplayed(); week.assertIsDisplayed()
        assertTrue("the 5 h line is whole: ${why(five)}", whole(five))
        assertTrue("the week line is whole: ${why(week)}", whole(week))
        assertTrue("the cost line is whole", whole(rule.onNodeWithTag("kosten")))
    }

    @Test fun onTheS24WidthEveryLineIsWhole() { show(1.0f); everyLineIsWhole() }

    @Test fun withTheLargerLettersEveryLineIsStillWhole() { show(1.3f); everyLineIsWhole() }

    @Test fun theBarIsUnderItsTextAndLow() {
        show(1.3f)
        val bars = rule.onAllNodesWithTag("usage_bar"); bars.assertCountEquals(2)
        val five = rule.onNodeWithText("5 h: 42 % verbraucht", substring = true).getUnclippedBoundsInRoot(); val b0 = bars[0].getUnclippedBoundsInRoot()
        val week = rule.onNodeWithText("Woche: 52 % verbraucht", substring = true).getUnclippedBoundsInRoot(); val b1 = bars[1].getUnclippedBoundsInRoot()
        assertTrue("bar 1 under the 5 h text", b0.top >= five.bottom - 0.5.dp); assertTrue("bar 2 under the week text", b1.top >= week.bottom - 0.5.dp)
        assertTrue("bars are low (at most 4 dp)", (b0.bottom - b0.top) <= 4.dp && (b1.bottom - b1.top) <= 4.dp)
        assertTrue("the week text is under the first bar", week.top >= b0.bottom - 0.5.dp)
    }

    @Test fun theCostLineIsTheFirstLine() {
        show(1.0f)
        val cost = rule.onNodeWithTag("kosten").getUnclippedBoundsInRoot(); val five = rule.onNodeWithText("5 h: 42 % verbraucht", substring = true).getUnclippedBoundsInRoot()
        assertTrue("cost above the 5 h line", cost.bottom <= five.top + 0.5.dp)
    }

    @Test fun theTextsSayUsedAndResetAtTheTimeAndTheDay() {
        show(1.0f)
        rule.onAllNodesWithText("neu ", substring = true).assertCountEquals(2)
        assertEquals(0, rule.onAllNodesWithText("neu ab", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("zurück", substring = true).fetchSemanticsNodes().size)
        assertFalse(rule.onAllNodesWithText("5 h: 42 % verbraucht · neu", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun withTheCostSwitchedOffThereAreTwoLinesAndNoCost() {
        show(1.0f, costOn = false)
        assertEquals("no cost line", 0, rule.onAllNodesWithTag("kosten").fetchSemanticsNodes().size)
        val five = rule.onNodeWithText("5 h: 42 % verbraucht", substring = true); five.assertIsDisplayed()
        rule.onNodeWithText("Woche: 52 % verbraucht", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("kontext").assertIsDisplayed() // the context hangs on the 5 h line: still two lines
        assertTrue("the 5 h line is the first line", five.getUnclippedBoundsInRoot().top < 8.dp)
        assertTrue("both texts whole: ${why(five)}", whole(rule.onNodeWithText("Woche: 52 % verbraucht", substring = true)))
    }

    @Test fun aWindowThatTheAgentDoesNotReportHasNoLineAndNothingIsMadeUp() { // the values come from the agent of the session; a missing one is missing
        show(1.0f, SessionUsage(UsageWindow(42.0, now + 3 * 3600L), null))
        rule.onNodeWithText("5 h: 42 % verbraucht", substring = true).assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Woche", substring = true).fetchSemanticsNodes().size)
        rule.onAllNodesWithTag("usage_bar").assertCountEquals(1)
    }
}
