package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardTest {
    private fun t(id: String, who: Sender, text: String, ts: Double = 1.0, att: Attachment? = null) = TextItem(id, ts, who, text, att)

    @Test fun messagesBecomeOneTextWithTheNameBeforeEachAndKeepTheirOrderOfTime() {
        val items = listOf(t("b", Sender.ASSISTANT, "Antwort", 2.0), t("a", Sender.USER, "Frage", 1.0))
        val p = forwardPlan(items) { if (it.sender == Sender.USER) "Ich" else "work" }
        assertEquals("Ich: Frage\n\nwork: Antwort", p.text)
        assertTrue(p.files.isEmpty())
    }

    @Test fun aPictureAndAFileGoAlongAsFilesAndTheirNamesStayOutOfTheText() {
        val img = Attachment("shot.png", "", 10, Way.DOWN, "f1", "image/png")
        val remote = Attachment("old.txt", "/home/u/hc-dateien/work/old.txt", 5, Way.UP) // only a path on the server, nothing to hand over
        val p = forwardPlan(listOf(t("a", Sender.USER, "shot.png", 1.0, img), t("b", Sender.USER, "Datei", 2.0, remote), t("c", Sender.USER, "Text", 3.0))) { "Ich" }
        assertEquals(listOf("shot.png"), p.files.map { it.name })
        assertEquals("Ich: Text", p.text)
    }

    @Test fun nothingSelectedIsNothingToForward() {
        val p = forwardPlan(emptyList()) { "x" }
        assertEquals("", p.text); assertTrue(p.files.isEmpty())
    }

    @Test fun veryLongTextIsKeptWhole() {
        val long = "a".repeat(50_000)
        assertEquals(50_000 + "Ich: ".length, forwardPlan(listOf(t("a", Sender.USER, long))) { "Ich" }.text.length)
    }
}
