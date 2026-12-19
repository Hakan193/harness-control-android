package io.harnesscontrol.app.chat

import io.harnesscontrol.app.core.Backup
import io.harnesscontrol.app.core.BackupData
import io.harnesscontrol.app.core.BackupError
import io.harnesscontrol.app.core.BackupException
import io.harnesscontrol.app.core.Kdf
import io.harnesscontrol.app.core.Server
import io.harnesscontrol.app.core.chatKey
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class HistoryTest {
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val box = AesGcmBox { key }
    private fun dir() = Files.createTempDirectory("hc-hist").toFile()
    private val fast = Kdf(64, 1, 1)
    private val pw = "correct horse battery".toCharArray()

    private fun text(id: String, s: String, who: Sender = Sender.USER) = TextItem(id, 10.0, who, s)
    private fun card(id: String, res: Resolution? = null) =
        CardItem(id, 11.0, Card(id, "work", "permission", "Weiter?", listOf("rm -rf x"), listOf(CardOption("1", "Ja", OptionRole.ALLOW), CardOption("2", "Nein", OptionRole.DENY)), false, true, true), res)

    private fun same(a: List<Item>, b: List<Item>) = assertEquals(a.map { ItemJson.encode(it).toString() }, b.map { ItemJson.encode(it).toString() })

    @Test fun savedEntriesComeBackInOrderAfterARestart() {
        val d = dir()
        val items = listOf(text("1", "Grüße ä ö ü € 😀"), text("2", "Antwort", Sender.ASSISTANT), card("c1"), TextItem("3", 12.0, Sender.USER, "Datei", Attachment("a.bin", "/home/u/hc-dateien/work/a.bin", 123, Way.UP)))
        HistoryStore(d, box).also { s -> items.forEach { s.append("chat", it) } }
        same(items, HistoryStore(d, box).load("chat")) // a new object: nothing was kept in memory
    }

    @Test fun theSenderOfAPersonsMessageIsKept() {
        val d = dir()
        HistoryStore(d, box).append("c", TextItem("1", 1.0, Sender.USER, "hi", null, "HC-7F3A-91C2"))
        assertEquals("HC-7F3A-91C2", (HistoryStore(d, box).load("c").single() as TextItem).senderId)
    }

    @Test fun nothingOnTheDiskIsReadableAndNamesAreHidden() {
        val d = dir()
        HistoryStore(d, box).append("home.example:22:me|geheim-instanz", text("1", "GEHEIMER-TEXT-4711"))
        val names = d.listFiles()!!.map { it.name }
        assertTrue(names.none { it.contains("geheim") || it.contains("home") })
        val raw = d.listFiles()!!.single().readBytes()
        assertFalse(String(raw, Charsets.ISO_8859_1).contains("GEHEIMER"))
        assertFalse(String(raw, Charsets.ISO_8859_1).contains("geheim-instanz"))
    }

    @Test fun anAnsweredCardReplacesTheOpenOneInPlace() {
        val d = dir()
        val s = HistoryStore(d, box)
        s.append("c", text("1", "a")); s.append("c", card("c1")); s.append("c", text("2", "b"))
        s.append("c", card("c1", Resolution("app", listOf("1"), null)))
        val l = HistoryStore(d, box).load("c")
        assertEquals(listOf("1", "c1", "2"), l.map { it.id })
        assertEquals(listOf("1"), (l[1] as CardItem).resolution!!.selected)
    }

    @Test fun aLongTextOf200KbIsStoredWhole() {
        val d = dir()
        val big = buildString { var i = 0; while (length < 200_000) append("Zeile ").append(i++).append(" äöü €\n") }.take(200_000)
        HistoryStore(d, box).append("c", text("big", big))
        assertEquals(big, (HistoryStore(d, box).load("c").single() as TextItem).text)
    }

    @Test fun aWrongKeyOpensNothingAndAChangedByteIsSkipped() {
        val d = dir()
        HistoryStore(d, box).also { it.append("c", text("1", "eins")); it.append("c", text("2", "zwei")) }
        val other = AesGcmBox { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
        assertTrue(HistoryStore(d, other).load("c").isEmpty())
        val f = d.listFiles()!!.single()
        val b = f.readBytes()
        b[b.size - 5] = (b[b.size - 5].toInt() xor 1).toByte() // inside the second record
        f.writeBytes(b)
        assertEquals(listOf("1"), HistoryStore(d, box).load("c").map { it.id })
    }

    @Test fun aRecordCutOffByACrashLeavesTheEarlierOnes() {
        val d = dir()
        HistoryStore(d, box).also { it.append("c", text("1", "eins")); it.append("c", text("2", "zwei")) }
        val f = d.listFiles()!!.single()
        f.writeBytes(f.readBytes().let { it.copyOf(it.size - 10) })
        assertEquals(listOf("1"), HistoryStore(d, box).load("c").map { it.id })
    }

    @Test fun chatsAreSeparate() {
        val d = dir()
        val s = HistoryStore(d, box)
        s.append("a", text("1", "x")); s.append("b", text("2", "y"))
        assertEquals(listOf("1"), s.load("a").map { it.id })
        assertEquals(setOf("a", "b"), s.loadAll().keys)
        s.delete("a")
        assertTrue(s.load("a").isEmpty()); assertEquals(1, s.load("b").size)
    }

    @Test fun mergeAddsUnknownEntriesAndLetsAnAnswerBeatAnOpenCard() {
        val d = dir()
        val s = HistoryStore(d, box)
        s.append("c", text("1", "lokal")); s.append("c", card("c1"))
        val n = s.merge(mapOf("c" to listOf(text("1", "aus Datei"), text("2", "neu"), card("c1", Resolution("app", listOf("2"), null)))))
        assertEquals(2, n)
        val l = s.load("c")
        assertEquals("lokal", (l[0] as TextItem).text) // what the phone has stays
        assertEquals(listOf("2"), (l.first { it.id == "c1" } as CardItem).resolution!!.selected)
        assertEquals(0, s.merge(mapOf("c" to l))) // twice is no change
    }

    // --- in the backup
    private val server = Server("s1", "Home", "Home.Example", 22, "me", null)
    private fun data(h: Map<String, List<Item>>) = BackupData("2026-12-13T10:00:00Z", listOf(server), emptyList(), emptyList(), h)

    @Test fun historyTravelsInTheEncryptedBackupAndComesBackIdentical() {
        val h = mapOf(chatKey(server, "work") to listOf(text("1", "Hallo"), card("c1", Resolution("terminal", listOf("1"), null))), chatKey(server, "zwei") to listOf(text("9", "x".repeat(200_000))))
        val bytes = Backup.encode(data(h), pw, fast)
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("Hallo"))
        val back = Backup.decode(bytes, pw).history
        assertEquals(h.keys, back.keys)
        for (k in h.keys) same(h.getValue(k), back.getValue(k))
    }

    @Test fun historyNeverGoesIntoAPlainBackup() {
        try { Backup.encode(data(mapOf("k" to listOf(text("1", "privat")))), null); fail("plain export of a chat") } catch (e: BackupException) { assertEquals(BackupError.SECRETS_NEED_PASSWORD, e.error) }
        assertTrue(Backup.decode(Backup.encode(data(emptyMap()), null), null).history.isEmpty())
    }

    @Test fun aVersion1FileWithoutHistoryStillReads() {
        val v1 = JSONObject(String(Backup.encode(data(emptyMap()), null))).put("version", 1)
        v1.getJSONObject("data").remove("history")
        assertTrue(Backup.decode(v1.toString().toByteArray(), null).history.isEmpty())
        assertEquals(1, Backup.decode(v1.toString().toByteArray(), null).servers.size)
    }

    @Test fun chatKeyIgnoresCaseOfTheHostAndTheServerId() {
        assertEquals(chatKey(server, "w"), chatKey(server.copy(id = "other", host = "HOME.example"), "w"))
    }
}
