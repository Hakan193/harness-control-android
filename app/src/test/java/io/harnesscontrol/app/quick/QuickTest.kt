package io.harnesscontrol.app.quick

import io.harnesscontrol.app.core.Backup
import io.harnesscontrol.app.core.BackupData
import io.harnesscontrol.app.core.BackupError
import io.harnesscontrol.app.core.BackupException
import io.harnesscontrol.app.core.Kdf
import io.harnesscontrol.app.core.Server
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class QuickTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A stand-in tmux that writes down every call, one argument per line (NUL-separated), so the real quoting is what is checked. */
    private fun fakeTmux(): File {
        val b = tmp.newFolder("bin")
        File(b, "tmux").apply { writeText("#!/bin/sh\nd=\"\$(dirname \"\$0\")\"\nprintf '%s\\0' \"\$@\" >> \"\$d/calls\"; printf '\\n' >> \"\$d/calls\"\n"); setExecutable(true) }
        return b
    }

    private fun run(cmd: String, bin: File): Pair<String, List<List<String>>> {
        val pb = ProcessBuilder("sh", "-c", cmd).directory(tmp.newFolder()).redirectErrorStream(true) // a throwaway folder: whatever an injection touches lands there
        pb.environment()["PATH"] = bin.absolutePath + ":" + System.getenv("PATH"); pb.environment()["HOME"] = tmp.root.absolutePath
        val p = pb.start(); val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor()
        val calls = File(bin, "calls").takeIf { it.exists() }?.readText().orEmpty().split("\u0000\n").filter { it.isNotEmpty() }.map { it.split('\u0000') }
        return out to calls
    }

    @Test fun theTextIsPastedAsABracketedPasteThroughATmuxBufferThenEnter() {
        val (out, calls) = run(sendCommand("hc", "hc-work", "/compact", true, "x1"), fakeTmux())
        assertTrue(out, sent(out))
        assertEquals(listOf("-L", "hc", "set-buffer", "-b", "hcqx1", "--", "/compact"), calls[0])
        assertEquals(listOf("-L", "hc", "paste-buffer", "-p", "-d", "-b", "hcqx1", "-t", "=hc-work:"), calls[1]) // -p: bracketed paste, -d: buffer is deleted again
        assertEquals(listOf("-L", "hc", "send-keys", "-t", "=hc-work:", "Enter"), calls[2])
    }

    @Test fun withoutEnterNothingIsPressed() {
        val (_, calls) = run(sendCommand("hc", "hc-work", "draft", false, "x2"), fakeTmux())
        assertEquals(2, calls.size); assertTrue(calls.none { "send-keys" in it })
    }

    @Test fun nastyTextAndSessionNamesArriveAsPlainArguments() {
        val text = "run \$(touch PWNED_Q); `touch PWNED_Q` 'q' \"d\" \\ ünï\nsecond line\tTab"
        val dir = tmp.newFolder("danger")
        val bin = fakeTmux()
        val (out, calls) = run(sendCommand("hc", "a b'\$(touch PWNED_Q)", text, true, "x3"), bin)
        assertTrue(out, sent(out))
        assertEquals(text, calls[0].last()); assertEquals("=a b'\$(touch PWNED_Q):", calls[1].last())
        assertEquals(0, dir.list()!!.size); assertFalse(File("PWNED_Q").exists()); assertFalse(File(tmp.root, "PWNED_Q").exists())
    }

    @Test fun aNastySocketNameIsOnePlainArgument() {
        val sock = "so ck'\$(touch PWNED_S)"
        val (out, calls) = run(sendCommand(sock, "s", "t", true, "x5"), fakeTmux())
        assertTrue(out, sent(out)); assertTrue(calls.all { it[1] == sock }); assertFalse(File(tmp.root, "PWNED_S").exists())
    }

    @Test fun controlCharactersCannotEndThePasteEarlyOrPressKeys() {
        val evil = "a\u001b[201~rm -rf ~\u001b[200~b\u0003c\u0000d\u007fe\u0085f\u009bg\th\ni"
        assertEquals("a[201~rm -rf ~[200~bcdefg\th\ni", pasteSafe(evil))
        val (_, calls) = run(sendCommand("hc", "s", evil, false, "x4"), fakeTmux())
        assertFalse(calls[0].last().contains('\u001b'))
        assertEquals("ünï € 😀", pasteSafe("ünï € 😀"))
    }

    @Test fun badBufferIdsAreRefused() { for (b in listOf("", "a b", "a;b", "x".repeat(21), "ä")) try { sendCommand("hc", "s", "t", true, b); fail(b) } catch (_: IllegalArgumentException) { } }

    @Test fun aFailureIsNotReportedAsSent() = assertFalse(sent("can't find session\nHC_FAILED\n"))

    // --- storage
    @Test fun buttonsAreKeptPerInstanceAcrossARestart() {
        val f = File(tmp.root, "q.json")
        QuickStore(f).apply {
            put("srv|work", QuickCommand("1", "Compact", "/compact")); put("srv|work", QuickCommand("2", "Tests", "Run the tests", enter = false)); put("srv|docs", QuickCommand("3", "X", "x"))
            put("srv|work", QuickCommand("1", "Compact now", "/compact now")) // same id: replaced in place
        }
        val q = QuickStore(f)
        assertEquals(listOf("Compact now", "Tests"), q.of("srv|work").map { it.label }); assertFalse(q.of("srv|work")[1].enter); assertEquals(1, q.of("srv|docs").size); assertTrue(q.of("none").isEmpty())
        q.remove("srv|work", "1"); q.remove("srv|docs", "3")
        assertEquals(listOf("2"), QuickStore(f).of("srv|work").map { it.id }); assertFalse(QuickStore(f).all().containsKey("srv|docs"))
    }

    @Test fun aDamagedFileMeansNoButtonsNotACrash() { val f = File(tmp.root, "bad.json").also { it.writeText("{{{") }; assertTrue(QuickStore(f).all().isEmpty()) }

    @Test fun mergeAddsOnlyWhatIsNotThereYet() {
        val q = QuickStore(File(tmp.root, "m.json")); q.put("k", QuickCommand("1", "mine", "mine"))
        assertEquals(1, q.merge(mapOf("k" to listOf(QuickCommand("1", "other", "other"), QuickCommand("2", "new", "new")))))
        assertEquals(listOf("mine", "new"), q.of("k").map { it.label }); assertEquals(0, q.merge(q.all()))
    }

    // --- backup
    private val fast = Kdf(64, 1, 1)
    private val data = BackupData("2026-12-13T10:00:00Z", listOf(Server("s", "S", "h", 22, "u", null)), emptyList(), emptyList(), emptyMap(), mapOf("h:22:u|work" to listOf(QuickCommand("1", "Compact", "/compact"), QuickCommand("2", "Tests", "Run \"tests\"\nnow", false))))

    @Test fun buttonsTravelInTheEncryptedBackupAndComeBackIdentical() {
        val bytes = Backup.encode(data, "correct horse".toCharArray(), fast)
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("Compact"))
        assertEquals(data.quick, Backup.decode(bytes, "correct horse".toCharArray()).quick)
    }

    @Test fun buttonsNeverGoIntoAPlainBackup() {
        try { Backup.encode(data, null); fail("plain export of buttons") } catch (e: BackupException) { assertEquals(BackupError.SECRETS_NEED_PASSWORD, e.error) }
    }
}
