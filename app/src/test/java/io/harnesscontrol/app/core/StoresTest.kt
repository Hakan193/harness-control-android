package io.harnesscontrol.app.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StoresTest {
    @get:Rule val tmp = TemporaryFolder()

    private val a = Server("id-a", "Alpha", "alpha.example", 22, "me", null)
    private val b = Server("id-b", "Beta", "192.0.2.7", 2222, "root", "key-1")

    @Test fun serversRoundTripKeepOrderAndNullKey() {
        val f = File(tmp.root, "servers.json")
        ServerStore(f).save(listOf(a, b))
        val back = ServerStore(f).load()
        assertEquals(listOf(a, b), back)
        assertNull(back[0].keyId)
        assertEquals("key-1", back[1].keyId)
    }

    @Test fun tmuxIsOffByDefaultAndWhatTheUserSetsSurvives() {
        val f = File(tmp.root, "servers.json")
        assertFalse(Server("n", "New", "h", 22, "u", null).tmux) // a new entry opens a plain shell
        assertTrue(ServerStore(f).load().isEmpty()) // the first start: nothing to migrate, the marker is written
        val on = Server("id-c", "Gamma", "gamma.example", 22, "me", null, tmux = true, offerKey = false)
        ServerStore(f).save(listOf(a, on))
        val back = ServerStore(f).load()
        assertEquals(listOf(a, on), back) // set after the migration: stays on
        assertTrue(back[1].tmux && !back[1].offerKey)
        // a servers.json without the field: off (no automatic tmux)
        val g = File(tmp.root, "old.json").apply { writeText("""[{"id":"x","name":"Old","host":"h","port":22,"user":"u","keyId":null}]""") }
        assertTrue(ServerStore(g).load()[0].let { !it.tmux && it.offerKey })
    }

    @Test fun entriesOfEarlierVersionsAreSwitchedToAPlainShellOnceAndNotAgain() {
        val f = File(tmp.root, "servers.json").apply { writeText("""[{"id":"x","name":"Alt","host":"h","port":22,"user":"u","keyId":null,"tmux":true,"offerKey":false},{"id":"y","name":"Alt2","host":"h2","port":22,"user":"u","keyId":null,"tmux":false}]""") }
        val first = ServerStore(f).load()
        assertEquals(listOf(false, false), first.map { it.tmux }); assertFalse(first[0].offerKey) // only tmux changes
        assertEquals(listOf(false, false), ServerStore(f).load().map { it.tmux }) // written back
        // the user switches it on again: the next start does not undo it
        ServerStore(f).save(first.map { it.copy(tmux = true) })
        assertEquals(listOf(true, true), ServerStore(f).load().map { it.tmux })
    }

    @Test fun missingFileIsEmptyList() = assertTrue(ServerStore(File(tmp.root, "none.json")).load().isEmpty())

    @Test fun damagedFileIsEmptyListNotCrash() {
        val f = File(tmp.root, "bad.json").apply { writeText("[{\"id\":") }
        assertTrue(ServerStore(f).load().isEmpty())
    }

    @Test fun oneBrokenEntryDoesNotHideTheOthers() {
        val f = File(tmp.root, "s.json").apply {
            writeText("""[{"id":"x"},{"id":"id-a","name":"Alpha","host":"alpha.example","port":22,"user":"me","keyId":null}]""")
        }
        assertEquals(listOf(a.copy(bypassAuto = true)), ServerStore(f).load()) // an entry without the field: Auto, as the dialog behaved before
    }

    @Test fun saveOverwritesAndLeavesNoTempFile() {
        val f = File(tmp.root, "servers.json")
        val s = ServerStore(f)
        s.save(listOf(a, b))
        s.save(listOf(b))
        assertEquals(listOf(b), s.load())
        assertEquals(listOf("servers.json", "servers.json.tmux-off"), tmp.root.list()!!.sorted()) // the file and the marker of the tmux migration, no temp file
    }

    @Test fun keysRoundTripWithoutEverStoringPlainText() {
        val f = File(tmp.root, "keys.json")
        val secret = "-----BEGIN OPENSSH PRIVATE KEY-----SECRETMARKER"
        val k = StoredKey("k1", "phone", KeyKind.IMPORTED, "ssh-ed25519 AAAA phone", true, true, byteArrayOf(1, 2, 3), byteArrayOf(9, 8, 7))
        KeyIndex(f).save(listOf(k, StoredKey("k2", "ec", KeyKind.KEYSTORE_EC, "ecdsa-sha2-nistp256 AAAA ec", false)))
        val back = KeyIndex(f).load()
        assertEquals(2, back.size)
        assertEquals(KeyKind.IMPORTED, back[0].kind)
        assertTrue(back[0].biometric && back[0].needsPassphrase)
        assertArrayEquals(byteArrayOf(1, 2, 3), back[0].iv)
        assertArrayEquals(byteArrayOf(9, 8, 7), back[0].cipher)
        assertNull(back[1].iv)
        assertTrue(!f.readText().contains(secret))
    }
}
