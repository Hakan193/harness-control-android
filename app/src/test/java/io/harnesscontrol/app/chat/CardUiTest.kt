package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardUiTest {
    private fun card(multi: Boolean = false, custom: Boolean = false, vararg o: CardOption) = Card("c", "s", "ask", "Frage", emptyList(), o.toList(), multi, custom, false)
    private val yes = CardOption("1", "Ja", OptionRole.ALLOW)
    private val no = CardOption("2", "Nein", OptionRole.DENY)
    private fun abc() = arrayOf(CardOption("1", "Rot"), CardOption("2", "Grün"), CardOption("3", "Blau"))

    @Test fun layoutFollowsTheCardNotItsOrigin() {
        assertEquals(CardLayout.YES_NO, layoutOf(card(false, false, yes, no)))
        assertEquals(CardLayout.CHOICES, layoutOf(card(false, false, *abc())))
        assertEquals(CardLayout.CHOICES, layoutOf(card(false, false, CardOption("1", "A"), CardOption("2", "B")))) // two options without yes/no roles
        assertEquals(CardLayout.MULTI, layoutOf(card(true, false, *abc())))
        assertEquals(CardLayout.CHOICES, layoutOf(card(false, false, yes, CardOption("2", "Immer"), no))) // three answers: a list, not yes/no
    }

    @Test fun lettersCountFromAAndNeverRunOut() {
        assertEquals(listOf("A", "B", "C"), (0..2).map(::letterOf))
        assertEquals("Z", letterOf(25))
        assertEquals("27", letterOf(26))
    }

    @Test fun oneTapOnAnOptionIsTheAnswer() {
        val a = CardDraft(card(false, false, *abc())).pick("2")
        assertEquals(listOf("2"), a.selected); assertNull(a.custom)
    }

    @Test fun severalAnswersAreTickedAndSentInCardOrder() {
        val d = CardDraft(card(true, false, *abc()))
        assertNull(d.send()) // nothing ticked: nothing to send
        d.toggle("3"); d.toggle("1"); d.toggle("2"); d.toggle("2")
        assertEquals(listOf("1", "3"), d.send()!!.selected)
    }

    @Test fun anOwnAnswerNeedsTextAndAnAllowingCard() {
        val d = CardDraft(card(false, true, *abc()))
        assertNull(d.send()); d.custom = "   "; assertNull(d.send())
        d.custom = " lieber Gelb "
        assertEquals("lieber Gelb", d.send()!!.custom); assertTrue(d.send()!!.selected.isEmpty())
        val closed = CardDraft(card(false, false, *abc())).also { it.custom = "x" }
        assertNull(closed.send())
    }

    @Test fun tickedStartsWithWhatTheServiceAlreadyTicked() {
        assertEquals(setOf("2"), CardDraft(card(true, false, CardOption("1", "a"), CardOption("2", "b", checked = true))).ticked)
    }

    @Test fun serviceErrorsBecomeProblemsTheScreenCanSay() {
        fun r(error: String?, detail: String? = null) = SendResult(error == null, error, detail, null, if (error == null) 200 else 400)
        assertNull(problemOf(r(null)))
        assertEquals(CardProblem.ALREADY_ANSWERED, problemOf(r("already_resolved")))
        assertEquals(CardProblem.MENU_CHANGED, problemOf(r("select_failed", "menu_changed")))
        assertEquals(CardProblem.OTHER, problemOf(r("select_failed", "menu_still_visible")))
        assertEquals(CardProblem.OFFLINE, problemOf(r("network")))
        assertEquals(CardProblem.NO_OWN_ANSWER, problemOf(r("no_custom")))
    }

    @Test fun answeredCardsNameTheChosenOptionsAndTheOwnText() {
        val c = card(false, true, *abc())
        assertEquals(listOf("Grün"), answeredLabels(c, Resolution("app", listOf("2"), null)))
        assertEquals(listOf("Blau", "Gelb"), answeredLabels(c, Resolution("terminal", listOf("3"), "Gelb")))
        assertTrue(answeredLabels(c, Resolution("timeout", emptyList(), null)).isEmpty())
    }

    @Test fun aRefusedChooseOnADisplayCardMeansTheTerminal() {
        assertEquals(CardProblem.TERMINAL_ONLY, problemOf(SendResult(false, "terminal_only", null, null, 409)))
        assertEquals(CardProblem.MENU_CHANGED, problemOf(SendResult(false, "select_failed", "menu_changed", null, 400)))
    }

    @Test fun theRelayCardIsRecognisedByItsShapeAndNotByItsWords() {
        val yes = CardOption("allow", "Yes", OptionRole.ALLOW); val no = CardOption("deny", "No", OptionRole.DENY)
        val relay = Card("c", "s", "permission", "Allow Bash?", listOf("rm -rf x"), listOf(yes, no), false, false, false)
        assertEquals("Bash", ApprovalWords.toolOf(relay)); assertTrue(ApprovalWords.isAllow(relay, yes)); assertTrue(ApprovalWords.isDeny(relay, no)); assertFalse(ApprovalWords.isAllow(relay, no))
        // a question of Claude with the same words is shown as it is: other kind, other ids
        val ask = Card("c", "s", "ask", "Allow Bash?", emptyList(), listOf(CardOption("1", "Yes", OptionRole.ALLOW), CardOption("2", "No", OptionRole.DENY)), false, true, false)
        assertNull(ApprovalWords.toolOf(ask)); assertFalse(ApprovalWords.isAllow(ask, ask.options[0]))
        // an "Allow X?" card whose answers are not the relay's own ids keeps its own words
        assertFalse(ApprovalWords.isAllow(relay, CardOption("1", "Yes", OptionRole.ALLOW))); assertFalse(ApprovalWords.isDeny(relay, CardOption("2", "No", OptionRole.DENY)))
        assertNull(ApprovalWords.toolOf(Card("c", "s", "permission", "Do you want to proceed?", emptyList(), listOf(yes, no), false, false, true))) // read off the screen: its own words
    }

    private fun relay(vararg ctx: String) = Card("c", "s", "permission", "Allow Bash?", ctx.toList(), listOf(CardOption("allow", "Yes", OptionRole.ALLOW), CardOption("deny", "No", OptionRole.DENY)), false, false, false)

    @Test fun theInputOfARelayCardIsReadableNotJson() {
        val c = relay("Testordner aufräumen", """{ "command": "rm -rf /tmp/testordner", "description": "Testordner aufräumen" }""")
        assertEquals(listOf("Testordner aufräumen", "Befehl: rm -rf /tmp/testordner"), ApprovalWords.readableContext(c)) // the description once
        assertEquals(listOf("Befehl: echo \"hi\"", "Datei: /tmp/a.txt"), ApprovalWords.readableContext(relay("""{"command":"echo \"hi\"","file_path":"/tmp/a.txt"}""")))
        assertEquals(listOf("Befehl: sleep 5 && echo fertig"), ApprovalWords.readableContext(relay("""{ "command": "sleep 5 && echo fertig", "descr""")).take(1)) // cut off by the service: what is there is read
        assertEquals(listOf("rm -rf x"), ApprovalWords.readableContext(relay("rm -rf x"))) // plain lines stay
        val other = Card("c", "s", "ask", "t", listOf("""{"a":"b"}"""), emptyList(), false, true, false); assertEquals(other.context, ApprovalWords.readableContext(other)) // only relay cards
    }

    @Test fun theAnswerOfARelayCardIsAllowedOrDeniedNotYesOrNo() {
        val c = relay("x"); assertEquals(true, ApprovalWords.choiceOf(c, "allow")); assertEquals(false, ApprovalWords.choiceOf(c, "deny")); assertNull(ApprovalWords.choiceOf(c, "1"))
        assertNull(ApprovalWords.choiceOf(Card("c", "s", "ask", "Allow Bash?", emptyList(), emptyList(), false, true, false), "allow"))
    }
}
