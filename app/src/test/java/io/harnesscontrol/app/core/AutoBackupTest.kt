package io.harnesscontrol.app.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBackupTest {
    private class Mem : AutoBackupSettings {
        override var enabled = false; override var folder: String? = null; override var lastMs = 0L; override var lastTryMs = 0L; override var failed = false
    }
    private val s = Mem()
    private var t = 10 * AutoBackupRules.DAY_MS
    private var pw: String? = "secret-pass"
    private var buildFails = false
    private var writeFails = false
    private val written = mutableListOf<Triple<String, String, ByteArray>>()
    private var builtWith: String? = null
    private val ab = AutoBackup(s, { t }, { "D${it / AutoBackupRules.DAY_MS}" }, { pw }, { p -> builtWith = String(p); if (buildFails) error("x") else "bytes".toByteArray() }, { f, n, b -> if (writeFails) error("w"); written += Triple(f, n, b) })
    private fun on() { s.enabled = true; s.folder = "content://tree/x" }

    @Test fun offByDefaultAndNothingIsWritten() = runBlocking {
        assertEquals(AutoBackupOutcome.OFF, ab.runIfDue()); assertTrue(written.isEmpty())
        s.enabled = true // on, but no folder picked
        assertEquals(AutoBackupOutcome.OFF, ab.runIfDue()); assertTrue(written.isEmpty())
    }

    @Test fun neverRunBeforeIsDue_thenNotUntil24HoursPassed() = runBlocking {
        on()
        assertEquals(AutoBackupOutcome.DONE, ab.runIfDue())
        assertEquals(1, written.size); assertEquals("content://tree/x", written[0].first); assertEquals("harness-control-auto-D10.hcbak", written[0].second)
        assertEquals("password reaches the build", "secret-pass", builtWith)
        assertEquals(t, s.lastMs); assertFalse(s.failed)
        t += AutoBackupRules.DAY_MS - 1; assertEquals(AutoBackupOutcome.NOT_DUE, ab.runIfDue()); assertEquals(1, written.size)
        t += 1; assertEquals(AutoBackupOutcome.DONE, ab.runIfDue()); assertEquals(2, written.size)
    }

    @Test fun aClockSetBackDoesNotBlockTheBackupForGood() = runBlocking {
        on(); s.lastMs = t + 5 * AutoBackupRules.DAY_MS
        assertEquals(AutoBackupOutcome.DONE, ab.runIfDue())
    }

    @Test fun withoutThePasswordNothingIsWrittenNotEvenPlain() = runBlocking {
        on(); pw = null
        assertEquals(AutoBackupOutcome.FAILED, ab.runIfDue())
        assertTrue(written.isEmpty()); assertTrue(s.failed); assertEquals(0L, s.lastMs)
    }

    @Test fun aFailedWriteIsRememberedAndRetriedAfterAnHourOnly() = runBlocking {
        on(); writeFails = true
        assertEquals(AutoBackupOutcome.FAILED, ab.runIfDue()); assertTrue(s.failed); assertEquals(0L, s.lastMs)
        t += AutoBackupRules.RETRY_MS - 1; assertEquals(AutoBackupOutcome.NOT_DUE, ab.runIfDue())
        t += 1; writeFails = false; assertEquals(AutoBackupOutcome.DONE, ab.runIfDue()); assertFalse(s.failed)
    }

    @Test fun aFailedBuildIsAFailureToo() = runBlocking {
        on(); buildFails = true
        assertEquals(AutoBackupOutcome.FAILED, ab.runIfDue()); assertTrue(written.isEmpty())
    }

    @Test fun onlyOurOwnOldFilesGo() {
        val mine = (1..9).map { "harness-control-auto-2026-12-0$it.hcbak" }
        val other = listOf("harness-control-sicherung-2026-12-01.hcbak", "notes.txt", "harness-control-auto-2026-12-01.hcbak.bak")
        val gone = AutoBackupRules.stale(other + mine.reversed())
        assertEquals(mine.take(2).toSet(), gone.toSet()) // the 7 newest stay
        assertEquals(emptyList<String>(), AutoBackupRules.stale(other + mine.take(7)))
    }

    @Test fun thePasswordGoesOnlyThroughTheSealedKeyStoreAndIsNeverInThePrefs() {
        val src = java.io.File("src/main/java/io/harnesscontrol/app/ui/AutoBackupHub.kt").readText()
        assertTrue("sealed", src.contains("keys.save(PW, password)"))
        assertFalse("prefs only hold the settings", Regex("""put\w+\("[^"]*",\s*(password|pw)\b""").containsMatchIn(src))
        assertTrue("off by default", src.contains("""getBoolean("enabled", false)"""))
        assertTrue("no private key text in the unattended backup", src.contains("withKeyText = false"))
    }

    @Test fun aTryThatWorkedRecentlyDoesNotBlockTheDailyBackup() = runBlocking {
        on(); s.lastMs = t - AutoBackupRules.DAY_MS; s.lastTryMs = t - 1; s.failed = false
        assertEquals(AutoBackupOutcome.DONE, ab.runIfDue())
    }

    @Test fun switchedOffWithAFolderIsOffNotJustNotDue() = runBlocking {
        s.folder = "content://tree/x" // folder picked, but enabled stays false
        assertEquals(AutoBackupOutcome.OFF, ab.runIfDue()); assertTrue(written.isEmpty())
    }

    @Test fun thePasswordCharsAreWipedAfterTheRun() = runBlocking {
        on(); var seen: CharArray? = null
        val own = AutoBackup(s, { t }, { "D" }, { pw }, { p -> seen = p; "b".toByteArray() }, { _, _, _ -> })
        assertEquals(AutoBackupOutcome.DONE, own.runIfDue())
        assertTrue(seen!!.isNotEmpty() && seen!!.all { it == 0.toChar() })
    }
}
