package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.stopAndSendOffered
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.9.5 Aussehen, "Tippen": a letter in the chat field must compose the field and nothing else. The screen used to read the whole text in its own composition (draft, slash chips, the hint for "stop and send", the round button, the slot
 * context), so every letter composed the whole chat screen anew. Now the screen reads only what it needs: whether the text is blank (changes with the first and the last letter, not with every one).
 * What the screen is built of is read from the source (as in Fluessig095Test): a reading of the text in the composition of the screen makes this test red.
 */
class Tippen095Test {
    private val chat = File("src/main/java/io/harnesscontrol/app/ui/ChatScreens.kt").readText()
    private val slots = File("src/main/java/io/harnesscontrol/app/ui/ChatSlots.kt").readText()
    private val paketC = File("src/main/java/io/harnesscontrol/app/ui/PaketCUi.kt").readText()

    @Test fun theScreenReadsNoTextInItsCompositionExceptWhetherItIsBlank() {
        for (old in listOf(
            "LaunchedEffect(text)", "rememberUpdatedState(text)", "ChatSlotContext(vm, ref, text,", "if (!guest && text.startsWith(\"/\"))",
            "stopAndSendOffered(workingNow, text,", "stopAndSendOffered(working, text,", "text.isNotBlank() && !sending && canWrite",
        )) assertFalse("read of the text in the composition of the screen: $old", chat.contains(old))
        val act = chat.lines().single { it.trim().startsWith("val act = when") }
        assertFalse("the round button asks whether the text is blank, not what it is: $act", act.contains("text."))
        assertTrue(chat.contains("val textBlank by remember(inputState) { derivedStateOf { inputState.text.isBlank() } }"))
    }

    @Test fun draftAndSlashChipsReadTheTextInTheirOwnPlace() {
        assertTrue("the draft is saved by its own function, from an effect", chat.contains("DraftSaver(inputState)"))
        assertTrue("the slash chips read the text themselves", chat.contains("SlashChipsFor(inputState"))
        assertTrue("the slot gets the text as a function, read when it is needed", slots.contains("val text: () -> String") && chat.contains("ChatSlotContext(vm, ref, { text },"))
        assertFalse("nobody reads the text of the slot as a value any more", Regex("""\bc\.text\b(?!\()""").containsMatchIn(paketC))
    }

    @Test fun theHintForStopAndSendHasTheSameRuleWithTheBlankFactAsWithTheText() {
        for (working in listOf(true, false)) for (text in listOf("", "  ", "x", " x ")) for (write in listOf(true, false)) for (sending in listOf(true, false))
            assertEquals("$working '$text' $write $sending", stopAndSendOffered(working, text, write, sending), stopAndSendOffered(working, text.isBlank(), write, sending))
        assertTrue(stopAndSendOffered(true, false, true, false)); assertFalse(stopAndSendOffered(true, true, true, false)); assertFalse(stopAndSendOffered(false, false, true, false))
    }
}
