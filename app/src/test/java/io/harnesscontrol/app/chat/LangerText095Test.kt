package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.9.5, a text over 20000 characters goes to the instance as a file and one short message with the path. The service tells a repeat by the id of the send AND the text of the message; if the path
 * changed between two tries of the same send (before: a time stamp in the name, and a free name when the first one was taken), the message was another text under the same id and the service answered
 * `cid_conflict` to the user's "again" (a share, after a restart). The file now has a name that follows from the id, and a file of the first try is used again.
 */
class LangerText095Test {
    private val folder = "/home/u/hc-dateien/work"
    private val note = { path: String, n: Int -> "Text mit $n Zeichen: $path" }

    @Test fun theNameFollowsFromTheIdAndNotFromTheClock() {
        assertEquals(LongText.name("a1b2c3"), LongText.name("a1b2c3"))
        assertNotEquals(LongText.name("a1b2c3"), LongText.name("a1b2c4"))
        for (id in listOf("a1b2c3", "x".repeat(64), "t-1_2", "ä ö/..", "")) assertTrue("${LongText.name(id)}", Regex("text-[A-Za-z0-9_-]+\\.txt").matches(LongText.name(id)))
    }

    @Test fun aFirstTryUploadsUnderThatNameAndANewTryUsesTheFileThatIsThere() {
        val first = LongText.plan(folder, "a1", 25_000, emptyList())
        assertEquals(LongText.Plan.Upload(LongText.name("a1")), first)
        val again = LongText.plan(folder, "a1", 25_000, listOf(RemoteFile(LongText.name("a1"), 25_000, false), RemoteFile("other.txt", 3, false)))
        assertEquals(LongText.Plan.Reuse("$folder/${LongText.name("a1")}"), again)
    }

    @Test fun theMessageToTheInstanceIsTheSameTextOnEveryTryOfTheSameSend() {
        val a = LongText.plan(folder, "a1", 25_000, emptyList()).let { "$folder/" + (it as LongText.Plan.Upload).name }
        val b = (LongText.plan(folder, "a1", 25_000, listOf(RemoteFile(LongText.name("a1"), 25_000, false))) as LongText.Plan.Reuse).path
        assertEquals(note(a, 25_000), note(b, 25_000))
    }

    @Test fun anotherSendOfTheSameTextGetsAnotherFile() {
        assertNotEquals(LongText.name("a1"), LongText.name("a2"))
    }

    @Test fun aFileOfTheSameNameButAnotherSizeIsNeverOverwrittenNorTaken() {
        val p = LongText.plan(folder, "a1", 25_000, listOf(RemoteFile(LongText.name("a1"), 99, false))) as LongText.Plan.Upload
        assertNotEquals(LongText.name("a1"), p.name); assertTrue(p.name, p.name.endsWith(".txt"))
        val q = LongText.plan(folder, "a1", 25_000, listOf(RemoteFile(LongText.name("a1"), 99, false), RemoteFile(p.name, 1, false))) as LongText.Plan.Upload
        assertFalse(q.name == p.name)
    }

    @Test fun aFolderThatIsCalledLikeTheFileIsNotTakenForTheFile() {
        assertTrue(LongText.plan(folder, "a1", 5, listOf(RemoteFile(LongText.name("a1"), 5, true))) is LongText.Plan.Upload)
    }

    @Test fun theSendDoesNotAskTheClockAnyMore() {
        val src = File("src/main/java/io/harnesscontrol/app/chat/ChatSend.kt").readText()
        assertFalse("no time stamp in the name of the file", src.contains("stamp()") || src.contains("yyyyMMdd"))
        assertTrue(src.contains("LongText.plan("))
    }
}
