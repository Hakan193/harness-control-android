package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeAnswerTest {
    private val yes = CardOption("allow", "Ja", OptionRole.ALLOW)
    private val no = CardOption("deny", "Nein", OptionRole.DENY)
    private fun card(title: String, vararg ctx: String, options: List<CardOption> = listOf(yes, no)) = Card("c", "s", "permission", title, ctx.toList(), options, false, false, false)

    @Test fun harmlessYesNoCardGoesBothWays() {
        val c = card("Allow Read?", "file_path: /tmp/a.txt")
        assertEquals("allow", SwipeAnswer.optionFor(c, true)!!.id)
        assertEquals("deny", SwipeAnswer.optionFor(c, false)!!.id)
    }

    @Test fun dangerousCardIsOnlyDeniedNeverAllowedBySwipe() {
        val c = card("Allow Bash?", "command: rm -rf /tmp/x")
        assertNull(SwipeAnswer.optionFor(c, true))
        assertTrue(SwipeAnswer.refusedAsDangerous(c, true))
        assertEquals("deny", SwipeAnswer.optionFor(c, false)!!.id)
        assertFalse(SwipeAnswer.refusedAsDangerous(c, false))
    }

    @Test fun otherCardsDoNotSwipe() {
        val three = card("Weiter?", options = listOf(yes, CardOption("always", "Immer"), no))
        assertNull(SwipeAnswer.optionFor(three, true)); assertNull(SwipeAnswer.optionFor(three, false))
        assertFalse(SwipeAnswer.refusedAsDangerous(three, true))
    }

    @Test fun aDangerousCardWithThreeOptionsIsNotRefusedByTheSwipeItNeverSwipes() {
        val three = card("Allow Bash?", "command: rm -rf /tmp/x", options = listOf(yes, CardOption("always", "Immer"), no))
        assertFalse(SwipeAnswer.refusedAsDangerous(three, true))
        assertNull(SwipeAnswer.optionFor(three, true))
    }
}
