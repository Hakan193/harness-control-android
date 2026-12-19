package io.harnesscontrol.app.chat

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** removing chats for good also tells the service to forget the sessions that are over (`forget`); a running one is never named. */
class ForgetTest {
    private fun inst(name: String, state: RunState) = Instance(name, "claude", state, channel = true, hasTerminal = true)
    private val server = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
    private val requests = LinkedBlockingQueue<String>()
    @After fun close() = server.close()

    private fun serveOnce(status: String, body: String) = thread(isDaemon = true) {
        server.accept().use { s ->
            val inp = s.getInputStream()
            val head = java.io.ByteArrayOutputStream()
            while (!head.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) head.write(inp.read())
            val len = Regex("Content-Length: (\\d+)").find(head.toString(Charsets.ISO_8859_1))?.groupValues?.get(1)?.toInt() ?: 0
            requests.put(head.toString(Charsets.ISO_8859_1) + String(inp.readNBytes(len), Charsets.UTF_8))
            s.getOutputStream().apply { write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body".toByteArray()); flush() }
        }
    }

    @Test fun onlySessionsTheServiceReportedEndedAreNamed() {
        val all = mapOf("run" to inst("run", RunState.WORKING), "wait" to inst("wait", RunState.WAITING), "idle" to inst("idle", RunState.IDLE), "done" to inst("done", RunState.DONE), "end" to inst("end", RunState.ENDED))
        assertEquals(listOf("end"), forgetTargets(listOf("run", "wait", "idle", "done", "end", "unlisted"), all))
    }

    @Test fun nothingIsNamedWithoutAnInstanceOrForAnEmptyChoice() {
        assertTrue(forgetTargets(listOf("a", "b"), emptyMap()).isEmpty())
        assertTrue(forgetTargets(emptyList(), mapOf("a" to inst("a", RunState.ENDED))).isEmpty())
    }

    @Test fun theCommandIsTypeForgetWithTheSessionAndVersion1() {
        val o = org.json.JSONObject(KanalV1.forget("work"))
        assertEquals(1, o.getInt("v")); assertEquals("forget", o.getString("type")); assertEquals("work", o.getString("session"))
    }

    @Test fun theClientPostsItToSendAndTheAnswerIsACode() {
        serveOnce("200 OK", """{"ok": true}""")
        val r = ChannelClient(server.localPort, "tok").forget("work")
        assertTrue(r.ok)
        val sent = requests.poll(5, TimeUnit.SECONDS)!!
        assertTrue(sent.startsWith("POST /v1/send HTTP/1.1\r\n")); assertTrue(sent.contains("\"type\":\"forget\"")); assertTrue(sent.contains("\"session\":\"work\""))
    }

    @Test fun aRunningSessionAnswerIsAQuietCodeNotAnException() {
        serveOnce("409 Conflict", """{"ok": false, "error": "still_running", "detail": "work"}""")
        val r = ChannelClient(server.localPort, "tok").forget("work")
        assertFalse(r.ok); assertEquals("still_running", r.error); assertEquals(409, r.status)
    }

    @Test fun noConnectionIsACodeToo() {
        val port = server.localPort; server.close()
        val r = ChannelClient(port, "tok").forget("work")
        assertFalse(r.ok); assertEquals("network", r.error)
    }

    @Test fun everyNamedSessionIsTriedEvenWhenOneFails() {
        val tried = ArrayList<String>()
        val n = forgetAll(listOf("a", "b", "c", "d")) { s ->
            tried += s
            when (s) { "a" -> throw IOException("down"); "b" -> SendResult(false, "still_running", "b", null, 409); else -> SendResult(true, null, null, null, 200) }
        }
        assertEquals(listOf("a", "b", "c", "d"), tried); assertEquals("only the accepted ones count", 2, n)
    }

    @Test fun theServiceEventDropsTheRowButKeepsTheHistory() {
        val ev = KanalV1.parse("""{"v":1,"seq":9,"type":"session_removed","session":"old"}""")
        assertTrue(ev is ChannelEvent.SessionRemoved)
        val s0 = ChatState(5, mapOf("old" to inst("old", RunState.ENDED), "live" to inst("live", RunState.IDLE)), mapOf("old" to listOf(TextItem("m1", 1.0, Sender.USER, "hi"))))
        val s1 = s0.apply(ev!!)
        assertNull(s1.instances["old"]); assertTrue(s1.instances.containsKey("live")); assertEquals(1, s1.items("old").size); assertEquals(9, s1.lastSeq)
    }

    @Test fun aRemovalOfAnUnknownSessionChangesNothingButTheSequence() {
        val s1 = ChatState(5, mapOf("live" to inst("live", RunState.IDLE))).apply(ChannelEvent.SessionRemoved(7, "nope"))
        assertEquals(setOf("live"), s1.instances.keys); assertEquals(7, s1.lastSeq)
    }
}
