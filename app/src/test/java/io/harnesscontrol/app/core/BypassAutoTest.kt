package io.harnesscontrol.app.core

import io.harnesscontrol.app.sessions.HARNESSES
import io.harnesscontrol.app.sessions.initialOptions
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** the bypass switch is per server, Auto or Manual, Manual from the factory; the start dialog begins with it. */
class BypassAutoTest {
    @get:Rule val tmp = TemporaryFolder()
    private val fast = Kdf(memoryKiB = 64, iterations = 1, parallelism = 1)
    private val CLAUDE_P = HARNESSES.first { it.id == "claude" }
    private val manual = Server("m", "Manual", "m.example", 22, "me", null)
    private val auto = Server("a", "Auto", "a.example", 22, "me", null, bypassAuto = true)

    @Test fun aNewServerIsManualFromTheFactory() = assertFalse(manual.bypassAuto)

    @Test fun theChoiceSurvivesTheServerStore() {
        val f = File(tmp.root, "servers.json")
        ServerStore(f).save(listOf(manual, auto))
        assertEquals(listOf(false, true), ServerStore(f).load().map { it.bypassAuto })
    }

    @Test fun anEntryOfAnEarlierVersionKeepsWhatTheDialogDidBefore() {
        // before this version bypass was preselected for the owner's phone: a stored server without the field stays Auto, nobody loses the preselection by updating
        val f = File(tmp.root, "old.json").apply { writeText("""[{"id":"x","name":"Old","host":"h","port":22,"user":"u","keyId":null}]""") }
        assertTrue(ServerStore(f).load().single().bypassAuto)
    }

    @Test fun theChoiceTravelsThroughTheBackupAndAnOlderFileReadsAsAuto() {
        val data = BackupData("2026-12-17T10:00:00Z", listOf(manual, auto), emptyList(), emptyList())
        val plain = Backup.encode(data, null)
        assertEquals(listOf(false, true), Backup.decode(plain, null).servers.map { it.bypassAuto })
        val enc = Backup.encode(data, "correct horse battery".toCharArray(), fast)
        assertEquals(listOf(false, true), Backup.decode(enc, "correct horse battery".toCharArray()).servers.map { it.bypassAuto })
        val without = JSONObject(String(plain)).also { o -> val a = o.getJSONObject("data").getJSONArray("servers"); for (i in 0 until a.length()) a.getJSONObject(i).remove("bypassAuto") }
        assertEquals(listOf(true, true), Backup.decode(without.toString().toByteArray(), null).servers.map { it.bypassAuto })
    }

    @Test fun theStartDialogBeginsWithTheChoiceOfTheServer() {
        assertTrue(initialOptions(CLAUDE_P, null, owner = auto.bypassAuto).on("bypass"))
        assertFalse(initialOptions(CLAUDE_P, null, owner = manual.bypassAuto).on("bypass"))
    }
}
