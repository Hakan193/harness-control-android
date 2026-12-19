package io.harnesscontrol.app.chat

import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import kotlin.concurrent.thread

/** the update offer of the own service (hello + download), the version comparison, the 6 hour rule, the checks before the install dialog. */
class UpdateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
    private val requests = LinkedBlockingQueue<String>()
    @After fun close() = server.close()
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private val sum = "a".repeat(64)

    private fun serveOnce(reply: ByteArray) = thread(isDaemon = true) {
        server.accept().use { s ->
            val inp = s.getInputStream(); val head = java.io.ByteArrayOutputStream()
            while (!head.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) head.write(inp.read())
            requests.put(head.toString(Charsets.ISO_8859_1))
            s.getOutputStream().apply { write(reply); flush() }
        }
    }
    private fun json(status: String, body: String) = "HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body".toByteArray()

    // --- version comparison: numbers per part, never text
    @Test fun aHigherNumberIsNewerEvenWhenTheTextSortsLower() {
        assertTrue(UpdateCheck.isNewer("0.10.0", "0.9.1")); assertTrue(UpdateCheck.isNewer("1.0.0", "0.99.99")); assertTrue(UpdateCheck.isNewer("0.9.2", "0.9.1")); assertTrue(UpdateCheck.isNewer("0.9.1.1", "0.9.1"))
    }
    @Test fun theSameOrAnOlderVersionIsNotNewer() {
        assertFalse(UpdateCheck.isNewer("0.9.1", "0.9.1")); assertFalse(UpdateCheck.isNewer("0.9.0", "0.9.1")); assertFalse(UpdateCheck.isNewer("0.9.9", "0.10.0")); assertFalse(UpdateCheck.isNewer("1.0", "1.0.0")); assertFalse(UpdateCheck.isNewer("1.0.0", "1.0"))
    }
    @Test fun aBuildSuffixOfOurOwnVersionDoesNotCount() { assertFalse(UpdateCheck.isNewer("0.9.1", "0.9.1-debug")); assertTrue(UpdateCheck.isNewer("0.9.2", "0.9.1-debug")) }
    @Test fun anUnreadableVersionIsNeverNewer() {
        for (bad in listOf("", "x", "1..2", "1.2.3.4.5", "-1.0", "1.0-beta", "../1.0", "1.0 ", "99999.0")) assertFalse("server '$bad'", UpdateCheck.isNewer(bad, "0.9.1"))
        assertFalse(UpdateCheck.isNewer("1.0.0", "")); assertFalse(UpdateCheck.isNewer("1.0.0", "x"))
    }

    // --- what hello may say
    private fun hello(update: String?) = JSONObject("""{"ok":true,"protocol":1,"server":"0.1.0"${if (update != null) ",\"update\":$update" else ""}}""")
    @Test fun aGoodOfferIsTaken() {
        val o = UpdateOffer.from(hello("""{"version":"0.9.2","size":67265682,"sha256":"$sum"}"""))!!
        assertEquals("0.9.2", o.version); assertEquals(67265682L, o.size); assertEquals(sum, o.sha256)
    }
    @Test fun noOfferWhenHelloHasNone() { assertNull(UpdateOffer.from(hello(null))); assertNull(UpdateOffer.from(null)) }
    @Test fun aBrokenOfferIsNoOffer() {
        for (u in listOf("""{"version":"0.9.2","size":10,"sha256":"${"a".repeat(63)}"}""", """{"version":"0.9.2","size":10,"sha256":"${"g".repeat(64)}"}""", """{"version":"0.9.2","size":10}""",
            """{"version":"../x","size":10,"sha256":"$sum"}""", """{"version":"0.9.2","size":0,"sha256":"$sum"}""", """{"version":"0.9.2","size":-5,"sha256":"$sum"}""", """{"size":10,"sha256":"$sum"}""", "\"text\"", "5"))
            assertNull(u, UpdateOffer.from(hello(u)))
    }
    @Test fun theSizeLimitIsAHardOne() {
        assertEquals(256L * 1024 * 1024, UpdateOffer.MAX_BYTES)
        assertNotNull(UpdateOffer.from(hello("""{"version":"0.9.2","size":${UpdateOffer.MAX_BYTES},"sha256":"$sum"}""")))
        assertNull(UpdateOffer.from(hello("""{"version":"0.9.2","size":${UpdateOffer.MAX_BYTES + 1},"sha256":"$sum"}""")))
    }
    @Test fun theDownloadPathHoldsOnlyAPlainVersion() {
        assertEquals("/v1/update/apk?version=0.9.2", UpdateCheck.downloadPath("0.9.2"))
        for (bad in listOf("", "../x", "0.9.2&x=1", "0.9.2/..", "0.9.2 ", "a")) assertNull(bad, UpdateCheck.downloadPath(bad))
    }

    // --- at most once in 6 hours
    private fun policy(own: String, now: () -> Long, last: LongArray) = UpdatePolicy(own, now, { last[0] }, { last[0] = it })
    private val offer = UpdateOffer("0.9.2", 10, sum)
    @Test fun theFirstSightingShowsAndIsRemembered() {
        val last = longArrayOf(0); assertTrue(policy("0.9.1", { 1_000_000L }, last).accept(offer)); assertEquals(1_000_000L, last[0])
    }
    @Test fun withinSixHoursNothingShowsAndTheTimeStaysPut() {
        val six = 6 * 3600_000L; val last = longArrayOf(10 * six)
        assertFalse(policy("0.9.1", { 10 * six + six - 1 }, last).accept(offer)); assertEquals(10 * six, last[0])
        assertTrue(policy("0.9.1", { 10 * six + six }, last).accept(offer)); assertEquals(11 * six, last[0])
    }
    @Test fun anOfferThatIsNotNewerShowsNothingAndDoesNotUseUpTheSixHours() {
        val last = longArrayOf(0); val p = policy("0.9.2", { 5_000_000L }, last)
        assertFalse(p.accept(offer)); assertFalse(p.accept(null)); assertEquals(0L, last[0])
    }
    @Test fun aClockSetBackDoesNotBlockForever() { assertTrue(policy("0.9.1", { 1_000L }, longArrayOf(900_000_000L)).accept(offer)) }

    // --- the file: checksum and signature
    @Test fun theChecksumIsComputedAgainAndMustMatchTheOffer() {
        val f = tmp.newFile("a.apk").apply { writeBytes(ByteArray(100_000) { (it % 13).toByte() }) }
        assertTrue(UpdateCheck.sumMatches(f, hex(f.readBytes())))
        assertTrue(UpdateCheck.sumMatches(f, hex(f.readBytes()).uppercase()))
        f.writeBytes(f.readBytes().also { it[5] = (it[5] + 1).toByte() })
        assertFalse(UpdateCheck.sumMatches(f, hex(ByteArray(100_000) { (it % 13).toByte() })))
        assertFalse(UpdateCheck.sumMatches(File(f.path + ".none"), sum))
    }
    @Test fun signersMustBeTheSameSetAndNeverEmpty() {
        val a = byteArrayOf(1, 2, 3); val b = byteArrayOf(4, 5)
        assertTrue(UpdateCheck.sameSigners(listOf(a), listOf(a.clone()))); assertTrue(UpdateCheck.sameSigners(listOf(a, b), listOf(b.clone(), a.clone())))
        assertFalse(UpdateCheck.sameSigners(listOf(a), listOf(b))); assertFalse(UpdateCheck.sameSigners(listOf(a), listOf(a, b))); assertFalse(UpdateCheck.sameSigners(listOf(a, b), listOf(a)))
        assertFalse(UpdateCheck.sameSigners(emptyList(), emptyList())); assertFalse(UpdateCheck.sameSigners(listOf(a), emptyList()))
        assertFalse(UpdateCheck.sameSigners(listOf(byteArrayOf(1, 2, 3)), listOf(byteArrayOf(1, 2, 4))))
    }

    @Test fun aFetchThatChecksOutIsReady() {
        val data = ByteArray(5000) { it.toByte() }; val t = File(tmp.root, "u.apk")
        val r = UpdateCheck.fetched(t, UpdateOffer("0.9.2", 5000, hex(data))) { it.writeBytes(data) }
        assertTrue(r is UpdateOutcome.Ready); assertEquals(t, (r as UpdateOutcome.Ready).file)
    }
    @Test fun aFetchWithAWrongChecksumIsRemovedAndNamed() {
        val t = File(tmp.root, "u.apk")
        val r = UpdateCheck.fetched(t, UpdateOffer("0.9.2", 3, sum)) { it.writeBytes(byteArrayOf(1, 2, 3)) }
        assertEquals("checksum", (r as UpdateOutcome.Failed).code); assertFalse(t.exists())
    }
    @Test fun aFetchThatFailsNamesTheReasonAndLeavesNothing() {
        val t = File(tmp.root, "u.apk")
        assertEquals("http404", (UpdateCheck.fetched(t, offer) { throw TransferFailed("http404") } as UpdateOutcome.Failed).code)
        assertEquals("network", (UpdateCheck.fetched(t, offer) { throw IOException("cut") } as UpdateOutcome.Failed).code)
        assertFalse(t.exists())
    }
    @Test fun anOldFileOfTheSameNameIsNeverTakenForTheNewOne() {
        val t = tmp.newFile("u.apk").apply { writeBytes(byteArrayOf(9, 9)) }
        val r = UpdateCheck.fetched(t, UpdateOffer("0.9.2", 2, hex(byteArrayOf(9, 9)))) { throw IOException("cut") }
        assertTrue(r is UpdateOutcome.Failed)
    }

    // --- the client against a stand-in service
    @Test fun helloIsReadForTheOffer() {
        serveOnce(json("200 OK", """{"ok":true,"protocol":1,"server":"0.1.0","update":{"version":"0.9.2","size":10,"sha256":"$sum"}}"""))
        val o = ChannelClient(server.localPort, "tok").updateOffer(); assertEquals("0.9.2", o!!.version)
        val head = requests.poll(5, TimeUnit.SECONDS)!!; assertTrue(head.startsWith("GET /v1/hello HTTP/1.1\r\n")); assertTrue(head.contains("Authorization: Bearer tok\r\n"))
    }
    @Test fun noOfferWhenTheTokenIsWrongOrNobodyAnswers() {
        serveOnce(json("401 Unauthorized", """{"ok":false,"error":"unauthorized","update":{"version":"9.9.9","size":10,"sha256":"$sum"}}"""))
        assertNull(ChannelClient(server.localPort, "x").updateOffer())
        val port = server.localPort; server.close(); assertNull(ChannelClient(port, "x").updateOffer())
    }
    @Test fun theDownloadAsksForThatVersionAndKeepsTheFileOnlyWhenTheServiceChecksumFits() {
        val data = ByteArray(80_000) { (it % 11).toByte() }
        serveOnce("HTTP/1.1 200 OK\r\nContent-Length: ${data.size}\r\nX-HC-SHA256: ${hex(data)}\r\n\r\n".toByteArray() + data)
        val t = File(tmp.root, "ok.apk"); ChannelClient(server.localPort, "t").downloadUpdate("0.9.2", t)
        assertTrue(data.contentEquals(t.readBytes())); assertTrue(requests.poll(5, TimeUnit.SECONDS)!!.startsWith("GET /v1/update/apk?version=0.9.2 HTTP/1.1\r\n"))
    }
    @Test fun aDownloadWhoseServiceChecksumIsWrongLeavesNothing() {
        val data = ByteArray(1000) { 7 }
        serveOnce("HTTP/1.1 200 OK\r\nContent-Length: ${data.size}\r\nX-HC-SHA256: $sum\r\n\r\n".toByteArray() + data)
        val t = File(tmp.root, "bad.apk")
        try { ChannelClient(server.localPort, "t").downloadUpdate("0.9.2", t); org.junit.Assert.fail() } catch (e: TransferFailed) { assertEquals("checksum", e.what) }
        assertFalse(t.exists()); assertFalse(File(t.path + ".part").exists())
    }
    @Test fun aVersionThatCouldChangeThePathIsNotSent() {
        try { ChannelClient(server.localPort, "t").downloadUpdate("../x", File(tmp.root, "p.apk")); org.junit.Assert.fail() } catch (e: TransferFailed) { assertEquals("path", e.what) }
    }

    // --- the chat engine: the gate decides what is shown
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun end() { scope.cancel() }
    private fun chat(p: UpdatePolicy?): ServerChat {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        return ServerChat("x:22:u", "X", scope, HistoryStore(Files.createTempDirectory("hc-up").toFile(), AesGcmBox { key }), { SshConn.Opened(null, OpenResult.Failed("none")) }, updatePolicy = p)
    }
    @Test fun theOfferShowsOnceUntilTheUserSaysLater() {
        val last = longArrayOf(0); var now = 100_000_000L; val c = chat(policy("0.9.1", { now }, last))
        c.offerSeen(offer); assertEquals("0.9.2", c.update!!.version)
        c.offerSeen(UpdateOffer("0.9.3", 10, sum)); assertEquals("a second sighting within 6 h changes nothing", "0.9.2", c.update!!.version)
        c.dismissUpdate(); assertNull(c.update)
        c.offerSeen(offer); assertNull("later means later: not before 6 h are over", c.update)
        now += 6 * 3600_000L; c.offerSeen(offer); assertEquals("0.9.2", c.update!!.version)
    }
    @Test fun withoutAPolicyNothingIsEverShown() { val c = chat(null); c.offerSeen(offer); assertNull(c.update) }
    @Test fun anOlderOrEqualServerVersionShowsNothing() { val c = chat(policy("0.9.2", { 1L }, longArrayOf(0))); c.offerSeen(offer); assertNull(c.update) }
}
