package io.harnesscontrol.app.ssh

import io.harnesscontrol.app.core.Backup
import io.harnesscontrol.app.core.BackupData
import io.harnesscontrol.app.core.BackupHost
import io.harnesscontrol.app.core.DuplicateMode
import io.harnesscontrol.app.core.Endpoint
import io.harnesscontrol.app.core.HostKeyPolicy
import io.harnesscontrol.app.core.HostKeyQuestion
import io.harnesscontrol.app.core.KnownHosts
import io.harnesscontrol.app.core.KnownKey
import io.harnesscontrol.app.core.Server
import io.harnesscontrol.app.core.ServerStore
import io.harnesscontrol.app.core.applyImport
import io.harnesscontrol.app.core.endpoints
import io.harnesscontrol.app.core.pickReachable
import io.harnesscontrol.app.core.planImport
import io.harnesscontrol.app.core.tcpProbe
import kotlinx.coroutines.runBlocking
import org.connectbot.sshlib.KeyFingerprint
import org.connectbot.sshlib.PublicKey
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket

/** Several ways to one server: list, order, last good way, one host key on all ways, old entries and old backups. */
class RoutesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val lan = Endpoint("192.168.1.5", 22)
    private val ts = Endpoint("100.64.0.9", 2222)
    private val pub = Endpoint("srv.example.org", 22)
    private fun server(vararg more: Endpoint, alt: String? = null) = Server("s1", "Home", lan.host, 22, "me", null, altHost = alt, altPort = 22022, routes = more.toList())

    // --- the text of the editor
    @Test fun routeTextOneAddressPerLineWithOptionalPort() {
        assertEquals(listOf(lan, ts, Endpoint("fe80::1", 22), Endpoint("v6.example", 2200)), parseRoutes("192.168.1.5\n 100.64.0.9:2222 \n\nfe80::1\n[v6.example]:2200"))
        assertEquals(emptyList<Endpoint>(), parseRoutes("  \n"))
    }

    @Test fun routeTextRejectsWhatIsNoAddress() {
        for (bad in listOf("host:abc", "host:0", "host:70000", ":22", "a b", "ok\nhost:99999")) assertNull(bad, parseRoutes(bad))
    }

    @Test fun routeTextRoundTrips() {
        val l = listOf(lan, ts, Endpoint("fe80::1", 22), Endpoint("fe80::2", 2200))
        assertEquals(l, parseRoutes(formatRoutes(l)))
        assertEquals("192.168.1.5\n100.64.0.9:2222", formatRoutes(listOf(lan, ts)))
    }

    // --- order
    @Test fun endpointsAreMainThenSecondThenTheFurtherRoutesWithoutDuplicates() {
        assertEquals(listOf(lan, Endpoint("alt.example", 22022), ts, pub), server(ts, pub, lan, alt = "alt.example").endpoints())
        assertEquals(listOf(lan), server().endpoints()) // an old entry: exactly its one address
    }

    @Test fun theLastGoodWayGoesFirstTheRestKeepsItsOrder() {
        assertEquals(listOf(ts, lan, pub), orderedRoutes(listOf(lan, ts, pub), ts))
        assertEquals(listOf(lan, ts, pub), orderedRoutes(listOf(lan, ts, pub), null))
        assertEquals(listOf(lan, ts, pub), orderedRoutes(listOf(lan, ts, pub), Endpoint("gone", 1))) // a way that was taken out is ignored
    }

    @Test fun waysAreTriedOneAfterAnotherAndTheFirstAnswerWins() = runBlocking {
        val tried = mutableListOf<Endpoint>()
        val got = pickRoute(server(ts, pub), RouteMemory(null)) { tried += it; it == ts }
        assertEquals(ts, got)
        assertEquals(listOf(lan, ts), tried) // main first, dead; the second answers; the third is never tried
    }

    @Test fun theLastGoodWayIsTriedFirstNextTimeAndForgottenWhenItDies() = runBlocking {
        val mem = RouteMemory(null); val s = server(ts, pub)
        pickRoute(s, mem) { it == pub }
        assertEquals(pub, mem.last("s1"))
        val tried = mutableListOf<Endpoint>()
        assertEquals(pub, pickRoute(s, mem) { tried += it; it == pub })
        assertEquals(listOf(pub), tried)
        assertEquals(ts, pickRoute(s, mem) { it == ts }) // the remembered way is dead now: the others in order
        assertEquals(ts, mem.last("s1"))
        assertNull(pickRoute(s, mem) { false })
        assertNull(mem.last("s1"))
    }

    @Test fun theLastGoodWaySurvivesARestart() {
        val f = File(tmp.root, "last.json")
        RouteMemory(f).remember("s1", ts)
        assertEquals(ts, RouteMemory(f).last("s1"))
        assertNull(RouteMemory(f).last("other"))
        File(tmp.root, "bad.json").writeText("{{{"); assertNull(RouteMemory(File(tmp.root, "bad.json")).last("s1")) // a damaged file is no reason to fail
    }

    @Test fun theOldEntryPointStillPicksTheFirstAnswerOfSeveralWays() = runBlocking {
        assertEquals(pub, pickReachable(server(ts, pub)) { it == pub })
        assertEquals(lan, pickReachable(server(ts, pub)) { true })
    }

    @Test fun aRealDeadAddressCostsNoMoreThanItsTimeoutAndALiveOneIsTaken() = runBlocking {
        val live = ServerSocket(0); val dead = ServerSocket(0); val deadPort = dead.localPort; dead.close()
        val s = Server("s1", "n", "127.0.0.1", deadPort, "u", null, routes = listOf(Endpoint("127.0.0.1", live.localPort)))
        val t0 = System.nanoTime()
        val got = pickRoute(s, RouteMemory(null)) { tcpProbe(it, ROUTE_TIMEOUT_MS) }
        live.close()
        assertEquals(Endpoint("127.0.0.1", live.localPort), got)
        assertTrue((System.nanoTime() - t0) / 1_000_000 < ROUTE_TIMEOUT_MS + 1000)
    }

    // --- old entries and old backups stay valid
    @Test fun anOldServerFileLoadsWithNoFurtherRoutesAndNewOnesSurviveASave() {
        val f = File(tmp.root, "servers.json")
        f.writeText("""[{"id":"i","name":"Old","host":"old.example","port":22,"user":"u","keyId":null,"tmux":false,"offerKey":true,"altHost":"alt.example","altPort":2200}]""")
        File(tmp.root, "servers.json.tmux-off").writeText("1")
        val old = ServerStore(f).load().single()
        assertEquals(emptyList<Endpoint>(), old.routes)
        assertEquals(listOf(Endpoint("old.example", 22), Endpoint("alt.example", 2200)), old.endpoints())
        ServerStore(f).save(listOf(old.copy(routes = listOf(ts, pub))))
        assertEquals(listOf(ts, pub), ServerStore(f).load().single().routes)
    }

    private fun oldBackup(): ByteArray {
        val s = JSONObject().put("id", "s1").put("name", "Old").put("host", "old.example").put("port", 22).put("user", "u").put("keyId", JSONObject.NULL).put("tmux", false).put("offerKey", true).put("altHost", "alt.example").put("altPort", 2200)
        val data = JSONObject().put("created", "2026-12-01T00:00:00Z").put("servers", JSONArray().put(s)).put("keys", JSONArray()).put("hosts", JSONArray())
        return JSONObject().put("format", "hcbak").put("version", 3).put("encrypted", false).put("data", data).toString().toByteArray()
    }

    @Test fun anOldBackupFileReadsWithNoFurtherRoutes() {
        val d = Backup.decode(oldBackup(), null)
        assertEquals(emptyList<Endpoint>(), d.servers.single().routes)
        assertEquals("alt.example", d.servers.single().altHost)
    }

    @Test fun furtherRoutesGoThroughABackup() {
        val back = Backup.decode(Backup.encode(BackupData("2026-12-15T00:00:00Z", listOf(server(ts, pub)), emptyList(), emptyList<BackupHost>()), null), null)
        assertEquals(listOf(ts, pub), back.servers.single().routes)
    }

    @Test fun anImportTakesTheRoutesOfTheFileOnMergeAndForNewEntries() {
        val file = BackupData("2026-12-15T00:00:00Z", listOf(server(ts, pub)), emptyList(), emptyList<BackupHost>()) // not through encode: this tests the import alone
        val existing = listOf(server().copy(id = "e1"))
        val out = applyImport(planImport(file, existing, emptyMap()), DuplicateMode.MERGE, existing, emptyMap()) { "n" }
        assertEquals(listOf(ts, pub), out.single().routes)
        val fresh = applyImport(planImport(file, emptyList(), emptyMap()), DuplicateMode.MERGE, emptyList(), emptyMap()) { "n" }
        assertEquals(listOf(ts, pub), fresh.single().routes)
    }

    @Test fun anOlderAppRefusesANewerBackupInsteadOfDroppingRoutesInSilence() {
        val v = JSONObject(String(Backup.encode(BackupData("c", emptyList(), emptyList(), emptyList()), null))).getInt("version")
        assertTrue("the file version must be above the one that had no routes (3)", v > 3)
    }

    // --- one host key on all ways
    private val keyA = PublicKey("ssh-ed25519", byteArrayOf(1, 2, 3, 4))
    private val keyB = PublicKey("ssh-ed25519", byteArrayOf(9, 9, 9, 9))
    private fun fp(k: PublicKey) = KnownKey(k.type, KeyFingerprint.sha256(k.encoded))
    private fun known() = KnownHosts(File(tmp.root, "known.json")).also { it.routeGroups = { listOf(listOf(lan, ts, pub)) } }
    private class Asker { val asked = mutableListOf<HostKeyQuestion>(); suspend fun ask(q: HostKeyQuestion): Boolean { asked += q; return true } }

    @Test fun theSameKeyOnAnotherWayIsTrustedWithoutAskingAndRemembered() = runBlocking {
        val h = known(); h.trust(lan.host, lan.port, fp(keyA), false)
        val a = Asker()
        assertTrue(HostKeyPolicy(h, ts.host, ts.port, a::ask).verify(keyA))
        assertTrue(a.asked.isEmpty())
        assertEquals(listOf(fp(keyA)), h.entries(ts.host, ts.port))
    }

    @Test fun aDifferentKeyOnAnotherWayWarnsAndNeverConnectsEvenIfTheUserSaysYes() = runBlocking {
        val h = known(); h.trust(lan.host, lan.port, fp(keyA), false)
        val a = Asker()
        assertFalse(HostKeyPolicy(h, ts.host, ts.port, a::ask).verify(keyB))
        assertTrue(a.asked.single() is HostKeyQuestion.RouteMismatch)
        assertTrue(h.entries(ts.host, ts.port).isEmpty()) // nothing was remembered
    }

    @Test fun aKeyKnownOnThisWayThatDiffersFromAnotherWayAlsoStops() = runBlocking {
        val h = known(); h.trust(lan.host, lan.port, fp(keyA), false); h.trust(ts.host, ts.port, fp(keyB), false)
        assertFalse(HostKeyPolicy(h, ts.host, ts.port, Asker()::ask).verify(keyB))
    }

    @Test fun withNothingKnownOnAnyWayItIsTheUsualFirstQuestion() = runBlocking {
        val a = Asker()
        assertTrue(HostKeyPolicy(known(), ts.host, ts.port, a::ask).verify(keyA))
        assertTrue(a.asked.single() is HostKeyQuestion.First)
    }

    @Test fun anAddressOutsideAnyGroupBehavesAsBefore() = runBlocking {
        val h = known(); h.trust(lan.host, lan.port, fp(keyA), false)
        val a = Asker()
        assertTrue(HostKeyPolicy(h, "elsewhere.example", 22, a::ask).verify(keyB))
        assertTrue(a.asked.single() is HostKeyQuestion.First)
    }
}
