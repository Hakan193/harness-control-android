package io.harnesscontrol.app.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** the 5 hour limit menu of Claude Code is the card "Claude waits in the terminal"; a tap on it opens the terminal. Only that menu, only when it is shown, not answered. */
class LimitCardTest {
    private fun card(kind: String, actionable: Boolean) = Card("c", "s", kind, "You've hit your limit", emptyList(), listOf(CardOption("1", "Stop and wait for limit to reset")), false, false, true, actionable = actionable)

    @Test fun theLimitMenuWaitsInTheTerminal() = assertTrue(waitsInTerminal(card("limit", false)))
    @Test fun otherMenusKeepTheirOwnTitle() { for (k in listOf("model", "login", "ask", "permission", "first_start", "")) assertFalse(k, waitsInTerminal(card(k, false))) }
    @Test fun aLimitCardThatTheServiceLetsUsAnswerIsAnsweredNotOnlyShown() = assertFalse(waitsInTerminal(card("limit", true)))
}
