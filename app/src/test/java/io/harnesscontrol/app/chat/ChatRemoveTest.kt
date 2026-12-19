package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** chat list: select several chats, remove them from the list (app data only; a running session is never removable). */
class ChatRemoveTest {
    private fun inst(state: RunState) = Instance("s", "claude", state, channel = true, hasTerminal = true)
    private fun rows(vararg p: Pair<String, Boolean>) = p.map { RemoveRow(it.first, it.second) }

    // --- which chats may leave the list
    @Test fun aRunningSessionIsNeverRemovable() {
        for (s in RunState.values()) if (s != RunState.ENDED) { assertFalse("$s", removable(inst(s), true)); assertFalse("$s offline", removable(inst(s), false)) }
    }
    @Test fun anEndedSessionIsRemovableOnlineAndOffline() { assertTrue(removable(inst(RunState.ENDED), true)); assertTrue(removable(inst(RunState.ENDED), false)) }
    @Test fun aSessionTheServiceNoLongerListsIsRemovableOnlyWhenTheListIsKnown() {
        assertTrue(removable(null, true))
        assertFalse(removable(null, false)) // offline, or the list has not arrived yet: it may still run
    }
    @Test fun liveMeansListedAndNotEnded() {
        assertFalse(isLive(null)); assertFalse(isLive(inst(RunState.ENDED)))
        for (s in listOf(RunState.WORKING, RunState.WAITING, RunState.DONE, RunState.IDLE)) assertTrue("$s", isLive(inst(s)))
    }

    // --- the plan for a selection
    @Test fun theRunningOnesAreNotInTheRemoveListButStay() {
        val p = removePlan(setOf("a", "b", "c"), rows("a" to true, "b" to false, "c" to false, "d" to true))
        assertEquals(listOf("a"), p.go); assertEquals(listOf("b", "c"), p.stay) // d is not chosen
    }
    @Test fun nothingRunningMeansAllGo() { val p = removePlan(setOf("a", "b"), rows("a" to true, "b" to true)); assertEquals(listOf("a", "b"), p.go); assertTrue(p.stay.isEmpty()) }
    @Test fun onlyRunningOnesMeansNothingGoes() { val p = removePlan(setOf("a"), rows("a" to false)); assertTrue(p.go.isEmpty()); assertEquals(listOf("a"), p.stay) }
    @Test fun aChosenChatThatVanishedIsIgnored() { val p = removePlan(setOf("a", "gone"), rows("a" to true)); assertEquals(listOf("a"), p.go); assertTrue(p.stay.isEmpty()) }

    // --- the selection
    @Test fun tappingAddsAndTappingAgainTakesAway() {
        assertEquals(setOf("a", "b"), selectionAfterTap(setOf("a"), "b")); assertEquals(setOf("a"), selectionAfterTap(setOf("a", "b"), "b"))
    }
    @Test fun theSelectionEndsWhenItBecomesEmpty() { assertNull(selectionAfterTap(setOf("a"), "a")) }
    @Test fun vanishedChatsLeaveTheSelectionAndAnEmptyOneEnds() {
        assertEquals(setOf("a"), selectionOf(setOf("a", "gone"), setOf("a", "b"))); assertNull(selectionOf(setOf("gone"), setOf("a")))
    }

    // --- the memory of removed chats
    @Test fun aRemovedChatStaysOutWhileItsSessionIsOverAndComesBackWhenItRunsAgain() {
        assertFalse(listed(false, "k", setOf("k"))); assertTrue(listed(true, "k", setOf("k"))); assertTrue(listed(false, "other", setOf("k"))); assertTrue(listed(false, "k", emptySet()))
    }
    @Test fun aSessionThatRunsAgainLosesItsMark() { assertEquals(setOf("k"), marksToDrop(setOf("k", "m"), setOf("k", "x"))); assertTrue(marksToDrop(setOf("m"), setOf("x")).isEmpty()) }
    @Test fun removeMarksAndUndoGivesBackExactlyThoseRemoved() {
        val before = setOf("old")
        val removed = afterRemove(before, listOf("a", "b"))
        assertEquals(setOf("old", "a", "b"), removed)
        assertEquals(before, afterUndo(removed, listOf("a", "b"))) // "old" stays removed, a and b are back
        assertEquals(setOf("old", "b"), afterUndo(removed, listOf("a")))
    }

    // --- pinning several
    @Test fun pinningTheSelectionPinsAllUnlessAllWerePinned() {
        assertEquals(setOf("a", "b", "x"), pinnedAfter(setOf("a", "x"), setOf("a", "b"))) // one was not pinned: all are
        assertEquals(setOf("x"), pinnedAfter(setOf("a", "b", "x"), setOf("a", "b"))) // all were: all are released
    }

    // --- the swipe
    @Test fun aRowStaysOpenOnlyPastTheMiddleOfTheRedArea() {
        assertFalse(swipeRevealed(0f, 100f)); assertFalse(swipeRevealed(-49f, 100f)); assertFalse(swipeRevealed(-50f, 100f)); assertTrue(swipeRevealed(-51f, 100f)); assertTrue(swipeRevealed(-100f, 100f))
        assertFalse(swipeRevealed(30f, 100f)) // to the right never opens
    }

    // --- the question names the number and the running ones (the real texts of both languages)
    private fun plural(dir: String, name: String, quantity: String) =
        Regex("""<plurals name="$name">.*?<item quantity="$quantity">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).find(File("src/main/res/$dir/strings_1712.xml").readText())!!.groupValues[1]
    @Test fun theQuestionNamesTheNumberAndTheRunningOnes() {
        assertEquals("3 Chats aus der Liste entfernen?", plural("values-de", "chats_remove_ask", "other").format(3))
        assertEquals("1 Chat aus der Liste entfernen?", plural("values-de", "chats_remove_ask", "one").format(1))
        assertEquals("2 von 3 laufen noch und bleiben.", plural("values-de", "chats_remove_stay", "other").format(2, 3))
        assertEquals("1 von 3 läuft noch und bleibt.", plural("values-de", "chats_remove_stay", "one").format(1, 3))
        assertEquals("Remove 3 chats from the list?", plural("values", "chats_remove_ask", "other").format(3))
        assertEquals("2 of 3 are still running and stay.", plural("values", "chats_remove_stay", "other").format(2, 3))
    }
}
