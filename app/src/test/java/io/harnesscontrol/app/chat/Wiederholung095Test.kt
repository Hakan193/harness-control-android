package io.harnesscontrol.app.chat

import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * 0.9.5 repeat memory, app side (PROTOKOLL.md 4a): the app sends a device id (`dev`, random, once per installation) and a fixed id per send (`id` of a message, `cid` of an upload).
 * An answer that got lost is then sent again by itself, with the same id, when (and only when) the service says in `hello` that it knows `cid`. The stand-in service below answers
 * like server/hcchannel/daemon.py (the Python tests there check the real one; the real one was also run against this code).
 */
class Wiederholung095Test {
    @get:Rule val tmp = TemporaryFolder()
    private val server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    private val port get() = server.localPort
    @After fun close() = server.close()

    private val noSleep = RepeatPolicy(sleep = { })

    // --- the device id

    @Test fun theDeviceIdIsRandomAndFitsWhatTheServiceAccepts() {
        val ids = (1..50).map { DeviceId.create() }
        assertEquals(50, ids.toSet().size)
        assertTrue(ids.all { DeviceId.FORMAT.matches(it) && it.length >= 16 })
    }

    @Test fun theDeviceIdIsNothingButRandomBytes() {
        assertEquals("01".repeat(16), DeviceId.create { ByteArray(16) { 1 } })
        assertEquals("ff00".repeat(8), DeviceId.create { ByteArray(16) { if (it % 2 == 0) 0xff.toByte() else 0 } })
    }

    @Test fun theDeviceIdStaysTheSameForTheInstallation() {
        val f = tmp.newFile("dev.id").also { it.delete() }
        val first = DeviceId.load(f)
        assertTrue(f.exists())
        assertEquals(first, DeviceId.load(f))
        assertEquals(first, f.readText().trim())
    }

    @Test fun aDamagedFileGetsANewValidId() {
        val f = tmp.newFile("dev.id").also { it.writeText("not valid!! \n") }
        val id = DeviceId.load(f)
        assertTrue(DeviceId.FORMAT.matches(id))
        assertEquals(id, f.readText().trim())
        f.writeText("")
        assertTrue(DeviceId.FORMAT.matches(DeviceId.load(f)))
    }

    @Test fun aFileThatCannotBeWrittenStillGivesAnIdAndNeverFails() {
        val notADir = tmp.newFile("x")
        val id = DeviceId.load(java.io.File(notADir, "dev.id")) // the parent is a file
        assertTrue(DeviceId.FORMAT.matches(id))
    }

    // --- what goes on the wire

    @Test fun aMessageCarriesTheDeviceAndItsId() {
        val o = JSONObject(KanalV1.message("main", "hi", "c1", "dev9"))
        assertEquals("c1", o.getString("id")); assertEquals("dev9", o.getString("dev")); assertEquals("hi", o.getString("text"))
    }

    @Test fun withoutADeviceThereIsNoDeviceField() {
        assertFalse(JSONObject(KanalV1.message("main", "hi", "c1")).has("dev"))
    }

    @Test fun anUploadPathCarriesCidAndDevAndNothingUnfitting() {
        val p = KanalFiles.uploadPath("main", "a b.png", "unterschrift", "c1", "dev9")
        assertTrue(p, p.contains("&cid=c1&dev=dev9"))
        assertEquals(KanalFiles.uploadPath("main", "a.png"), "/v1/upload?session=main&name=a.png") // no cid, no dev: as before
        for (bad in listOf("a b", "a&b=c", "x".repeat(65), "", "\u00e4")) {
            val q = KanalFiles.uploadPath("main", "a.png", "", bad, bad)
            assertFalse(q, "cid=" in q || "dev=" in q)
        }
    }

    @Test fun theAnswerOfARepeatIsASuccessLikeTheFirst() {
        val r = KanalFiles.uploadResult(200, JSONObject("""{"ok":true,"id":"0123456789abcdef","name":"a.png","mime":"image/png","size":4,"image":true,"route":"channel","duplicate":true}"""))
        assertTrue(r.ok); assertEquals("0123456789abcdef", r.file!!.id)
    }

    @Test fun capsAreReadFromHello() {
        assertEquals(setOf("cid"), KanalCaps.parse(JSONObject("""{"ok":true,"protocol":1,"caps":["cid"]}""")))
        assertEquals(emptySet<String>(), KanalCaps.parse(JSONObject("""{"ok":true,"protocol":1}""")))
        assertNull(KanalCaps.parse(null))
    }

    // --- when to ask again

    private class Run(val kinds: List<Attempt>, val capable: () -> Boolean? = { true }, val cancelAfter: Int = Int.MAX_VALUE) {
        var attempts = 0
        val pauses = mutableListOf<Long>()
        fun go(p: RepeatPolicy): Attempt {
            val policy = RepeatPolicy(p.delaysMs) { pauses += it }
            return policy.run({ it }, capable, { attempts >= cancelAfter }) { kinds.getOrElse(attempts++) { kinds.last() } }
        }
    }

    @Test fun aLostAnswerIsAskedAgainWithGrowingPausesAndNotMoreThanFiveTimes() {
        val r = Run(listOf(Attempt.LOST))
        assertEquals(Attempt.LOST, r.go(RepeatPolicy()))
        assertEquals(6, r.attempts)                                   // the first try and five repeats
        assertEquals(1000L + 2000 + 4000 + 8000 + 15000, r.pauses.sum())
    }

    @Test fun thePausesGrow() {
        val d = RepeatPolicy().delaysMs
        assertEquals(5, d.size)
        assertTrue(d.zipWithNext().all { (a, b) -> b > a })
        assertTrue(d.first() >= 1000)
    }

    @Test fun withoutTheAbilityNothingIsAskedAgain() {
        val r = Run(listOf(Attempt.LOST), capable = { false })
        assertEquals(Attempt.LOST, r.go(RepeatPolicy()))
        assertEquals(1, r.attempts); assertTrue(r.pauses.isEmpty())
    }

    @Test fun anUnknownAbilityWaitsAndLooksAgainButSendsNothing() {
        val answers = ArrayDeque(listOf<Boolean?>(null, null, true))
        val r = Run(listOf(Attempt.LOST, Attempt.FINAL), capable = { answers.removeFirst() })
        assertEquals(Attempt.FINAL, r.go(RepeatPolicy()))
        assertEquals(2, r.attempts)       // the first try, and one more only after the service said it can
        assertEquals(1000L + 2000 + 4000, r.pauses.sum())    // two waits for the answer of hello, one before the repeat
    }

    @Test fun itStopsWhenTheUserCancelled() {
        val r = Run(listOf(Attempt.LOST), cancelAfter = 1)
        r.go(RepeatPolicy())
        assertEquals(1, r.attempts)
    }

    @Test fun theWaitIsInSlicesSoThatACancelIsSeenAtOnce() {
        var n = 0
        val slept = mutableListOf<Long>()
        val p = RepeatPolicy(listOf(10_000)) { slept += it }
        p.run({ Attempt.LOST }, { true }, { ++n > 3 }) { 0 }
        assertTrue(slept.toString(), slept.isNotEmpty() && slept.all { it <= 250 } && slept.size <= 4)
    }

    @Test fun itStopsAtTheFirstSuccess() {
        val r = Run(listOf(Attempt.LOST, Attempt.LOST, Attempt.FINAL))
        assertEquals(Attempt.FINAL, r.go(RepeatPolicy()))
        assertEquals(3, r.attempts)
    }

    @Test fun aBusyAnswerIsAskedAgainEvenWithoutTheAbilityToRepeat() { // the service named the id: it can
        val r = Run(listOf(Attempt.BUSY, Attempt.BUSY, Attempt.FINAL), capable = { false })
        assertEquals(Attempt.FINAL, r.go(RepeatPolicy()))
        assertEquals(3, r.attempts)
    }

    // --- the stand-in service

    private class Req(val method: String, val path: String, val body: String)

    /** [script] answers the n-th POST of [post] (0-based): null = read it all and hang up without a word, else (status, json). */
    private inner class Service(val caps: String? = ""","caps":["cid"]""", val statusReceived: Boolean = false) {
        val seen = java.util.Collections.synchronizedList(mutableListOf<Req>())
        @Volatile var script: (Int) -> Pair<Int, String>? = { 200 to """{"ok":true,"id":"x","route":"channel"}""" }
        private var n = 0
        init {
            thread(isDaemon = true) {
                while (true) {
                    val s = try { server.accept() } catch (_: Exception) { return@thread }
                    thread(isDaemon = true) { try { serve(s) } catch (_: Exception) { } finally { s.close() } }
                }
            }
        }
        fun posts(prefix: String) = seen.filter { it.method == "POST" && it.path.startsWith(prefix) }
        private fun serve(s: java.net.Socket) {
            val ins = s.getInputStream()
            val head = ByteArrayOutputStream()
            while (!head.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) { val c = ins.read(); if (c < 0) return; head.write(c) }
            val lines = head.toString(Charsets.ISO_8859_1).split("\r\n")
            val (method, path) = lines[0].split(' ').let { it[0] to it[1] }
            val len = lines.firstOrNull { it.lowercase().startsWith("content-length:") }?.substringAfter(':')?.trim()?.toInt() ?: 0
            val body = ins.readNBytes(len).toString(Charsets.UTF_8)
            seen += Req(method, path, body)
            val answer: Pair<Int, String>? = when {
                method == "GET" && path.startsWith("/v1/hello") -> 200 to """{"ok":true,"protocol":1,"server":"0.1.0"${caps.orEmpty()}}"""
                method == "GET" && path.startsWith("/v1/upload/status") -> if (statusReceived) 200 to """{"ok":true,"received":0}""" else 404 to """{"ok":false,"error":"not_found"}"""
                else -> script(synchronized(this) { n++ })
            }
            if (answer == null) return
            val b = answer.second.toByteArray()
            s.getOutputStream().apply { write("HTTP/1.1 ${answer.first} X\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
        }
    }

    private val ok = 200 to """{"ok":true,"id":"c1","route":"channel"}"""
    private val dup = 200 to """{"ok":true,"id":"c1","route":"channel","duplicate":true}"""
    private val conflict = 409 to """{"ok":false,"error":"cid_conflict"}"""
    private val busy = 409 to """{"ok":false,"error":"in_progress"}"""
    private val file = """{"ok":true,"id":"0123456789abcdef","name":"a.png","mime":"image/png","size":4,"image":true,"route":"channel"}"""

    private fun sender(policy: RepeatPolicy = noSleep) = ChatSend(ChannelClient(port, "t", dev = "dev9"), { null }, { _, _ -> "" }, { _, _ -> "" }, repeat = policy)
    private fun text(c: ChatSend, id: String = "c1") = runBlocking { c.text("main", "hallo", id) }
    private fun failed(o: SendOutcome) = o as SendOutcome.Failed

    @Test fun aLostAnswerIsSentAgainByItselfWithTheSameIdAndTheDevice() {
        val s = Service(); s.script = { if (it == 0) null else dup }
        val out = text(sender())
        assertTrue(out is SendOutcome.Sent)
        val posts = s.posts("/v1/send")
        assertEquals(2, posts.size)
        for (p in posts) { val o = JSONObject(p.body); assertEquals("c1", o.getString("id")); assertEquals("dev9", o.getString("dev")) }
        assertEquals(posts[0].body, posts[1].body)
    }

    @Test fun withoutCidInHelloNothingIsSentAgainAndTheQuestionStays() {
        val s = Service(caps = ""); s.script = { null }
        val out = failed(text(sender()))
        assertEquals("network", out.reason); assertFalse(out.safeToRepeat)
        assertEquals(1, s.posts("/v1/send").size)
    }

    @Test fun aServiceThatSaysCapsWithoutCidIsTheSameAsNone() {
        val s = Service(caps = ""","caps":[]"""); s.script = { null }
        assertFalse(failed(text(sender())).safeToRepeat)
        assertEquals(1, s.posts("/v1/send").size)
    }

    @Test fun afterTheLastTryItIsAFailureThatIsSafeToSendAgain() {
        val s = Service(); s.script = { null }
        val out = failed(text(sender()))
        assertEquals(6, s.posts("/v1/send").size)
        assertEquals("network", out.reason); assertTrue(out.safeToRepeat)
        assertEquals(1, s.posts("/v1/send").map { it.body }.toSet().size) // always the same message
    }

    @Test fun theUserCancellingStopsTheRepeats() {
        val s = Service(); s.script = { null }
        runBlocking {
            lateinit var job: Job
            val c = sender(RepeatPolicy { job.cancel() })
            job = launch { c.text("main", "hallo", "c1") }
            job.join()
        }
        assertEquals(1, s.posts("/v1/send").size)
    }

    @Test fun cidConflictFailsWithItsReasonAndIsNotSentAgain() {
        val s = Service(); s.script = { conflict }
        val out = failed(text(sender()))
        assertEquals("refused:cid_conflict", out.reason); assertFalse(out.safeToRepeat)
        assertEquals(1, s.posts("/v1/send").size)
    }

    @Test fun inProgressIsAskedAgainWithTheSameId() {
        val s = Service(); s.script = { if (it < 2) busy else dup }
        assertTrue(text(sender()) is SendOutcome.Sent)
        val posts = s.posts("/v1/send")
        assertEquals(3, posts.size); assertEquals(1, posts.map { it.body }.toSet().size)
    }

    @Test fun inProgressForeverEndsAsAFailureThatMaySafelyBeAskedAgain() {
        val s = Service(); s.script = { busy }
        val out = failed(text(sender()))
        assertEquals(6, s.posts("/v1/send").size)
        assertEquals("refused:in_progress", out.reason); assertTrue(out.safeToRepeat)
    }

    @Test fun aRealRefusalIsNotAskedAgain() {
        val s = Service(); s.script = { 409 to """{"ok":false,"error":"busy"}""" }
        val out = failed(text(sender()))
        assertEquals("refused:busy", out.reason); assertFalse(out.safeToRepeat)
        assertEquals(1, s.posts("/v1/send").size)
    }

    @Test fun twoSendsOfTheSameTextGetTwoIds() {
        assertEquals(2000, (1..2000).map { Cids.fresh() }.toSet().size)
        assertTrue((1..50).all { DeviceId.FORMAT.matches(Cids.fresh()) })
    }

    @Test fun aSendWithoutAGivenIdMakesAFreshOneNotTheOneOfTheText() {
        val s = Service(); s.script = { ok }
        val c = ChatSend(ChannelClient(port, "t", dev = "dev9"), { null }, { _, _ -> "" }, { _, _ -> "" }, repeat = noSleep)
        runBlocking { c.text("main", "gleich", Cids.fresh()); c.text("main", "gleich", Cids.fresh()) }
        val ids = s.posts("/v1/send").map { JSONObject(it.body).getString("id") }
        assertEquals(2, ids.toSet().size)
    }

    // --- uploads

    private fun src() = BytesSource(byteArrayOf(1, 2, 3, 4))
    private fun up(c: ChatSend, cid: String = "u1") = runBlocking { c.file("main", src(), "a.png", cid, { _, _ -> }, "image/png", "") }

    @Test fun everyPostOfAnUploadCarriesCidAndDev() {
        val s = Service(statusReceived = true); s.script = { 200 to file }
        assertTrue(up(sender()) is SendOutcome.Sent)
        val p = s.posts("/v1/upload").single().path
        assertTrue(p, "&cid=u1&dev=dev9" in p)
        assertTrue(p, "&upload=" in p)
    }

    @Test fun theAnswerOfARepeatedUploadIsSuccessAndMakesTheOneEntryOfTheFirst() {
        val s = Service(statusReceived = true); s.script = { if (it == 0) null else 200 to file.dropLast(1) + ""","duplicate":true}""" }
        val out = up(sender())
        assertTrue(out is SendOutcome.Sent)
        val posts = s.posts("/v1/upload")
        assertEquals(2, posts.size)
        assertTrue(posts.all { "&cid=u1&dev=dev9" in it.path })
        assertEquals("f:0123456789abcdef", (out as SendOutcome.Sent).item.id)
    }

    @Test fun anUploadThatIsStillBeingReceivedIsAskedAgainNotSentAsAnotherOne() {
        val s = Service(statusReceived = true); s.script = { if (it == 0) busy else 200 to file.dropLast(1) + ""","duplicate":true}""" }
        assertTrue(up(sender()) is SendOutcome.Sent)
        val cids = s.posts("/v1/upload").map { Regex("cid=([^&]*)").find(it.path)!!.groupValues[1] }
        assertEquals(listOf("u1", "u1"), cids)
    }

    @Test fun aLostAnswerOfAPlainUploadIsAskedAgainToo() { // a service without resumable files: no status path, one POST per try
        val s = Service(statusReceived = false); s.script = { if (it == 0) null else 200 to file.dropLast(1) + ""","duplicate":true}""" }
        assertTrue(up(sender()) is SendOutcome.Sent)
        val posts = s.posts("/v1/upload")
        assertEquals(2, posts.size); assertTrue(posts.all { "&cid=u1&dev=dev9" in it.path && "&upload=" !in it.path })
    }

    @Test fun cidConflictOfAnUploadFailsWithItsReason() {
        val s = Service(statusReceived = true); s.script = { conflict }
        val out = failed(up(sender()))
        assertEquals("refused:cid_conflict", out.reason); assertFalse(out.safeToRepeat)
        assertEquals(1, s.posts("/v1/upload").size)
    }

    @Test fun aLostUploadAnswerOfAnOldServiceStaysTheQuestion() {
        val s = Service(caps = "", statusReceived = true); s.script = { null }
        val out = failed(up(sender()))
        assertEquals("network", out.reason); assertFalse(out.safeToRepeat)
    }

    @Test fun aLostUploadAnswerOfAServiceThatKnowsCidIsAFailureThatMaySafelyBeSentAgain() {
        val s = Service(statusReceived = true); s.script = { null }
        val out = failed(up(sender()))
        assertEquals("network", out.reason); assertTrue(out.safeToRepeat)
        assertTrue(s.posts("/v1/upload").all { "&cid=u1&dev=dev9" in it.path })
    }

    // --- the history: one entry, whichever comes first

    private val ref = FileRef("0123456789abcdef", "a.png", 4, "image/png")

    @Test fun theEchoOfTheFirstTryAndTheAnswerOfTheRepeatAreOneEntryInEitherOrder() {
        val echo = ChannelEvent.Message(1, 1.0, "main", "m1", Sender.USER, "", null, listOf(ref))
        val local = TextItem("f:" + ref.id, 2.0, Sender.USER, "a.png", Attachment("a.png", "", 4, Way.UP, ref.id, "image/png", ""))
        val a = ChatState.fromItems(emptyMap()).apply(echo).withLocal("main", local)
        val b = ChatState.fromItems(emptyMap()).withLocal("main", local).apply(echo)
        assertEquals(1, a.items("main").size); assertEquals(1, b.items("main").size)
        assertNotEquals(0, a.items("main").size)
    }
}
