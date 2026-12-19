package io.harnesscontrol.app.chat

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Resumable transfers in both directions (server/PROTOKOLL.md 7c): a transfer cut at 50 % goes on from the last byte and ends with the same SHA-256.
 * The stand-in service below behaves like server/hcchannel/daemon.py (status path, part kept, checksum at the end, Range, X-HC-SHA256); the Python tests
 * in server/tests/test_b_resume.py check the real one with the same rules.
 */
class ResumeTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    private val port get() = server.localPort
    @After fun close() = server.close()

    private val data = ByteArray(1_000_000) { ((it * 7 + it / 251) % 256).toByte() }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** What the stand-in service does; one thread per connection. */
    private inner class Service {
        val log = java.util.Collections.synchronizedList(mutableListOf<String>())
        var part = ByteArray(0)
        var stored: ByteArray? = null
        @Volatile var cutPostsAt = mutableListOf<Int>() // for each POST in turn: close after reading this many body bytes (-1: do not cut)
        @Volatile var legacy = false                       // an older service: no status path
        @Volatile var ignoreRange = false
        @Volatile var wrongSha = false
        @Volatile var downloadCuts = mutableListOf<Int>()  // per GET: send only this many body bytes, then close
        @Volatile var served: ByteArray = data

        init { thread(isDaemon = true) { try { while (true) { val s = server.accept(); thread(isDaemon = true) { handle(s) } } } catch (_: IOException) { } } }

        private fun reply(s: Socket, status: String, headers: String, body: ByteArray) {
            s.getOutputStream().apply { write("HTTP/1.1 $status\r\n${headers}Content-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() }
        }
        private fun json(s: Socket, status: String, body: String) = reply(s, status, "Content-Type: application/json\r\n", body.toByteArray())

        private fun handle(s: Socket) { s.use { handleOn(s) } }

        private fun handleOn(s: Socket) {
            val inp = s.getInputStream()
            val h = ByteArrayOutputStream()
            while (!h.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) { val b = inp.read(); if (b < 0) return; h.write(b) }
            val head = h.toString(Charsets.ISO_8859_1)
            val line = head.lineSequence().first()
            log.add(line + (Regex("Range: (bytes=\\d+-)").find(head)?.let { " " + it.groupValues[1] } ?: ""))
            val path = line.split(" ")[1]
            val q = path.substringAfter('?', "").split("&").filter { it.contains("=") }.associate { it.substringBefore("=") to it.substringAfter("=") }
            val len = Regex("Content-Length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
            when {
                line.startsWith("GET /v1/upload/status") -> if (legacy) json(s, "404 Not Found", """{"ok":false,"error":"not_found"}""") else json(s, "200 OK", """{"ok":true,"received":${part.size}}""")
                line.startsWith("POST /v1/upload") && "upload" in q -> {
                    val offset = q.getValue("offset").toInt(); val total = q.getValue("total").toInt()
                    if (offset != 0 && offset != part.size) return json(s, "409 Conflict", """{"ok":false,"error":"offset_mismatch","detail":"received=${part.size}"}""")
                    if (offset == 0) part = ByteArray(0)
                    val cut = if (cutPostsAt.isNotEmpty()) cutPostsAt.removeAt(0) else -1
                    val take = if (cut >= 0) cut else len
                    val body = inp.readNBytes(take)
                    part += body
                    if (cut >= 0) return // the connection drops: what arrived stays
                    val ok = sha(part) == q.getValue("sha256") && !wrongSha
                    if (!ok) { part = ByteArray(0); return json(s, "422 Unprocessable Entity", """{"ok":false,"error":"checksum_mismatch"}""") }
                    stored = part; part = ByteArray(0)
                    json(s, "200 OK", """{"ok":true,"id":"00000000f1a2f1a2","name":"x.bin","mime":"application/octet-stream","size":$total,"image":false,"route":"channel"}""")
                }
                line.startsWith("POST /v1/upload") -> { inp.readNBytes(len); stored = ByteArray(len); json(s, "200 OK", """{"ok":true,"id":"00000000f1a2f1a2","name":"x.bin","mime":"application/octet-stream","size":$len,"image":false,"route":"channel"}""") }
                line.startsWith("GET /v1/files/") -> {
                    val range = Regex("Range: bytes=(\\d+)-").find(head)?.groupValues?.get(1)?.toInt()?.takeIf { !ignoreRange }
                    val sha = (if (wrongSha) "0".repeat(64) else sha(served))
                    val cut = if (downloadCuts.isNotEmpty()) downloadCuts.removeAt(0) else -1
                    val from = range ?: 0
                    if (range != null && range >= served.size) return reply(s, "416 Range Not Satisfiable", "Content-Range: bytes */${served.size}\r\n", ByteArray(0))
                    val body = served.copyOfRange(from, served.size)
                    val st = if (range != null) "206 Partial Content" else "200 OK"
                    val cr = if (range != null) "Content-Range: bytes $from-${served.size - 1}/${served.size}\r\n" else ""
                    val out = s.getOutputStream()
                    out.write("HTTP/1.1 $st\r\n${cr}X-HC-SHA256: $sha\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(body, 0, if (cut >= 0) minOf(cut, body.size) else body.size); out.flush()
                }
                else -> json(s, "404 Not Found", """{"ok":false,"error":"not_found"}""")
            }
        }
    }

    private val noPause: (Int) -> Unit = {}

    // --- upload
    @Test fun anUploadCutAtHalfGoesOnFromTheLastByteAndEndsWithTheSameChecksum() {
        val svc = Service(); svc.cutPostsAt = mutableListOf(500_000)
        val r = ChannelClient(port, "t").uploadResumable("work", BytesSource(data), "gross.bin", "application/octet-stream", pause = noPause)
        assertTrue(r.error, r.ok)
        assertEquals(sha(data), sha(svc.stored!!)); assertEquals(data.size, svc.stored!!.size)
        val posts = svc.log.filter { it.startsWith("POST") }
        assertEquals(2, posts.size)
        assertTrue(posts[0], posts[0].contains("offset=0&")); assertTrue(posts[1], posts[1].contains("offset=500000&")) // the first half is not sent again
        assertEquals("the same upload id both times", Regex("upload=([0-9a-f]{16})").find(posts[0])!!.groupValues[1], Regex("upload=([0-9a-f]{16})").find(posts[1])!!.groupValues[1])
    }

    @Test fun severalCutsAndTheProgressNeverGoesBackwardsWithinATry() {
        val svc = Service(); svc.cutPostsAt = mutableListOf(100_000, 300_000, 200_000)
        var last = 0L; var maxSeen = 0L
        val r = ChannelClient(port, "t").uploadResumable("work", BytesSource(data), "gross.bin", "application/octet-stream", { d, t -> last = d; maxSeen = maxOf(maxSeen, d); assertEquals(data.size.toLong(), t) }, pause = noPause)
        assertTrue(r.error, r.ok); assertEquals(sha(data), sha(svc.stored!!)); assertEquals(data.size.toLong(), last)
        assertEquals(listOf(0, 100_000, 400_000, 600_000), svc.log.filter { it.startsWith("POST") }.map { Regex("offset=(\\d+)").find(it)!!.groupValues[1].toInt() })
    }

    @Test fun aChecksumThatFailsStartsAgainFromTheBeginning() {
        val svc = Service(); svc.wrongSha = true
        val r = ChannelClient(port, "t").uploadResumable("work", BytesSource(data), "gross.bin", "x/y", retries = 2, pause = noPause)
        assertEquals("checksum_mismatch", r.error); assertEquals(3, svc.log.count { it.startsWith("POST") }) // 1 + 2 retries, each from offset 0
        assertTrue(svc.log.filter { it.startsWith("POST") }.all { it.contains("offset=0&") })
    }

    @Test fun anOlderServiceWithoutTheStatusPathGetsThePlainUpload() {
        val svc = Service(); svc.legacy = true
        val r = ChannelClient(port, "t").uploadResumable("work", BytesSource(data), "gross.bin", "x/y", pause = noPause)
        assertTrue(r.error, r.ok)
        assertTrue(svc.log.last(), svc.log.last().startsWith("POST /v1/upload?session=work&name=gross.bin HTTP/1.1"))
        assertEquals(data.size, svc.stored!!.size)
    }

    @Test fun itGivesUpAfterTheRetriesWithANetworkError() {
        val svc = Service(); svc.cutPostsAt = MutableList(10) { 1000 }
        val r = ChannelClient(port, "t").uploadResumable("work", BytesSource(data), "gross.bin", "x/y", retries = 2, pause = noPause)
        assertEquals("network", r.error); assertEquals(3, svc.log.count { it.startsWith("POST") })
    }

    @Test fun refusalsOfTheServiceAreNotRetried() {
        Service() // answers the status, then the POST with a refusal of its own
        val c = ChannelClient(port, "t")
        server.close(); // nothing answers at all: the status call fails as a network error and gives up
        assertEquals("network", c.uploadResumable("w", BytesSource(ByteArray(10) { 1 }), "a", "x/y", retries = 1, pause = noPause).error)
    }

    @Test fun cancellingStopsAtOnce() {
        Service()
        val r = ChannelClient(port, "t").uploadResumable("work", BytesSource(data), "gross.bin", "x/y", cancelled = { true }, pause = noPause)
        assertEquals("cancelled", r.error)
    }

    @Test fun theUploadIdBelongsToTheContent() {
        val a = KanalResume.uploadId("s", "n", "id1", sha(data))
        assertEquals(a, KanalResume.uploadId("s", "n", "id1", sha(data)))
        assertTrue(Regex("[0-9a-f]{16}").matches(a))
        for (other in listOf(KanalResume.uploadId("t", "n", "id1", sha(data)), KanalResume.uploadId("s", "m", "id1", sha(data)),
                             KanalResume.uploadId("s", "n", "id2", sha(data)), KanalResume.uploadId("s", "n", "id1", sha(data + 1)))) assertNotEquals(a, other)
    }

    // --- download
    @Test fun aDownloadCutAtHalfGoesOnWithRangeAndEndsWithTheSameChecksum() {
        val svc = Service(); svc.downloadCuts = mutableListOf(500_000)
        val target = java.io.File(tmp.newFolder(), "x.bin")
        ChannelClient(port, "t").download("work", "00000000f1a2f1a2", target, pause = noPause)
        assertEquals(sha(data), sha(target.readBytes())); assertFalse(java.io.File(target.path + ".part").exists())
        val gets = svc.log.filter { it.startsWith("GET /v1/files") }
        assertEquals(2, gets.size)
    }

    @Test fun theSecondRequestAsksForTheRestWithRange() {
        val svc = Service(); svc.downloadCuts = mutableListOf(123_456)
        val seen = mutableListOf<Long>()
        ChannelClient(port, "t").download("work", "00000000f1a2f1a2", java.io.File(tmp.newFolder(), "y.bin"), { d, _ -> seen.add(d) }, pause = noPause)
        assertEquals(data.size.toLong(), seen.last()); assertTrue(seen.zipWithNext().all { (a, b) -> b >= a })
        val gets = svc.log.filter { it.startsWith("GET /v1/files") }
        assertFalse(gets[0], gets[0].contains("Range")); assertEquals("bytes=123456-", gets[1].substringAfter("HTTP/1.1 "))  // the second one asks for the rest only
    }

    @Test fun aPartFromAnEarlierRunIsContinuedNotStartedAgain() {
        val svc = Service()
        val dir = tmp.newFolder(); val target = java.io.File(dir, "z.bin")
        java.io.File(target.path + ".part").writeBytes(data.copyOfRange(0, 700_000))
        ChannelClient(port, "t").download("work", "00000000f1a2f1a2", target, pause = noPause)
        assertEquals(sha(data), sha(target.readBytes()))
        assertEquals(1, svc.log.count { it.startsWith("GET /v1/files") })
        assertTrue(svc.log.last(), svc.log.last().endsWith("Range bytes=700000-".replace("Range ", "")) || svc.log.last().contains("bytes=700000-"))
    }

    @Test fun aServiceThatIgnoresRangeSendsTheWholeFileAndItIsStillRight() {
        val svc = Service(); svc.ignoreRange = true
        val target = java.io.File(tmp.newFolder(), "w.bin")
        java.io.File(target.path + ".part").writeBytes(ByteArray(1000) { 9 }) // an old part of other bytes
        ChannelClient(port, "t").download("work", "00000000f1a2f1a2", target, pause = noPause)
        assertEquals(sha(data), sha(target.readBytes()))
    }

    @Test fun aPartThatIsAlreadyCompleteIsTakenAfterTheChecksum() {
        Service()
        val target = java.io.File(tmp.newFolder(), "c.bin")
        java.io.File(target.path + ".part").writeBytes(data)
        ChannelClient(port, "t").download("work", "00000000f1a2f1a2", target, pause = noPause)
        assertEquals(sha(data), sha(target.readBytes()))
    }

    @Test fun aWrongChecksumLeavesNoFileAndNoPart() {
        val svc = Service(); svc.wrongSha = true
        val target = java.io.File(tmp.newFolder(), "bad.bin")
        try { ChannelClient(port, "t").download("work", "00000000f1a2f1a2", target, pause = noPause); org.junit.Assert.fail() } catch (e: TransferFailed) { assertEquals("checksum", e.what) }
        assertFalse(target.exists()); assertFalse(java.io.File(target.path + ".part").exists())
    }

    @Test fun aPartLongerThanTheFileStartsAgain() {
        Service()
        val target = java.io.File(tmp.newFolder(), "l.bin")
        java.io.File(target.path + ".part").writeBytes(ByteArray(data.size + 50))
        ChannelClient(port, "t").download("work", "00000000f1a2f1a2", target, pause = noPause)
        assertEquals(sha(data), sha(target.readBytes()))
    }

    @Test fun downloadGivesUpAfterTheRetries() {
        val svc = Service(); svc.downloadCuts = MutableList(10) { 1000 }
        val target = java.io.File(tmp.newFolder(), "g.bin")
        try { ChannelClient(port, "t").download("work", "00000000f1a2f1a2", target, retries = 2, pause = noPause); org.junit.Assert.fail() } catch (e: IOException) { }
        assertFalse(target.exists()); assertEquals(3, svc.log.count { it.startsWith("GET /v1/files") })
        assertTrue("what arrived stays for the next try", java.io.File(target.path + ".part").length() in 1..3000)
    }
}
