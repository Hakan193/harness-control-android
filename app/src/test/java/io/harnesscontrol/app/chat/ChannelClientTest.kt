package io.harnesscontrol.app.chat

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The client against a stand-in service made of a plain socket: what goes out, what comes in. */
class ChannelClientTest {
    private val server = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
    private val requests = LinkedBlockingQueue<Pair<String, ByteArray>>() // head text, body
    private val port get() = server.localPort
    @After fun close() = server.close()

    /** Serves one connection: records the request, answers with [reply] (bytes) and then [after] on the same socket. */
    private fun serveOnce(reply: ByteArray, after: (Socket) -> Unit = {}) = thread(isDaemon = true) {
        server.accept().use { s ->
            val inp = s.getInputStream()
            val head = ByteArrayOutputStream()
            while (!head.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) head.write(inp.read())
            val len = Regex("Content-Length: (\\d+)").find(head.toString(Charsets.ISO_8859_1))?.groupValues?.get(1)?.toInt() ?: 0
            requests.put(head.toString(Charsets.ISO_8859_1) to inp.readNBytes(len))
            s.getOutputStream().apply { write(reply); flush() }
            after(s)
        }
    }

    private fun json(status: String, body: String) = "HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body".toByteArray()

    @Test fun postSendsTokenHostAndTheUtf8BodyByteForByte() {
        serveOnce(json("200 OK", """{"ok": true, "id": "i1", "route": "channel"}"""))
        val text = "Grüße 😀 " + "ä".repeat(30_000)
        val r = ChannelClient(port, "tok-123").message("work", text, "i1")
        assertTrue(r.ok); assertEquals("channel", r.route)
        val (head, body) = requests.poll(5, TimeUnit.SECONDS)!!
        assertTrue(head.startsWith("POST /v1/send HTTP/1.1\r\n"))
        assertTrue(head.contains("Host: 127.0.0.1:$port\r\n")); assertTrue(head.contains("Authorization: Bearer tok-123\r\n"))
        assertFalse(head.contains("Origin"))
        assertEquals(body.size, Regex("Content-Length: (\\d+)").find(head)!!.groupValues[1].toInt())
        assertEquals(text, org.json.JSONObject(String(body, Charsets.UTF_8)).getString("text"))
    }

    @Test fun errorsOfTheServiceComeBackAsCodes() {
        serveOnce(json("400 Bad Request", """{"ok": false, "error": "already_resolved", "detail": "x"}"""))
        val r = ChannelClient(port, "t").choose("c1", listOf("1"), null)
        assertFalse(r.ok); assertEquals("already_resolved", r.error); assertEquals(400, r.status)
    }

    @Test fun theServiceRefusingADisplayCardIsOneCode() {
        serveOnce(json("409 Conflict", """{"ok": false, "error": "terminal_only"}"""))
        val r = ChannelClient(port, "t").choose("c1", listOf("1"), null)
        assertFalse(r.ok); assertEquals("terminal_only", r.error); assertEquals(409, r.status)
    }

    @Test fun theKeyCommandGoesWithTerminalViewTrue() {
        serveOnce(json("200 OK", """{"ok": true}"""))
        val r = ChannelClient(port, "t").key("work", listOf("Escape"))
        assertTrue(r.ok)
        val o = org.json.JSONObject(String(requests.poll(5, TimeUnit.SECONDS)!!.second, Charsets.UTF_8))
        assertEquals("key", o.getString("type")); assertTrue(o.getBoolean("terminal_view")); assertEquals("Escape", o.getJSONArray("keys").getString(0))
    }

    @Test fun aServiceThatIsNotThereIsAResultNotACrash() {
        val p = port; server.close()
        val r = ChannelClient(p, "t").stop("work")
        assertFalse(r.ok); assertEquals("network", r.error)
    }

    @Test fun streamAsksForWhatWasMissedAndSkipsKeepalivesAndUnknownLines() {
        val sse = ("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n" +
            "id: 0\ndata: {\"v\": 1, \"seq\": 0, \"type\": \"snapshot\", \"sessions\": [], \"cards\": []}\n\n" +
            ": keepalive\n\n" +
            "id: 1\ndata: {\"v\": 1, \"seq\": 1, \"type\": \"new_thing\"}\n\n" +
            "id: 2\ndata: {\"v\": 1, \"seq\": 2, \"ts\": 1.0, \"type\": \"message\", \"session\": \"w\", \"id\": \"m\", \"role\": \"assistant\", \"text\": \"Grüße\"}\n\n").toByteArray()
        serveOnce(sse)
        val got = mutableListOf<ChannelEvent>()
        try { ChannelClient(port, "t").stream(41, {}, { got += it }); fail("the end of the stream is an error") } catch (_: IOException) { }
        assertTrue(requests.poll(5, TimeUnit.SECONDS)!!.first.contains("Last-Event-ID: 41\r\n"))
        assertEquals(2, got.size) // the unknown type is skipped
        assertEquals("Grüße", (got[1] as ChannelEvent.Message).text)
    }

    @Test fun aWrongTokenIsToldApartFromADeadConnection() {
        serveOnce(json("401 Unauthorized", """{"ok": false, "error": "unauthorized"}"""))
        try { ChannelClient(port, "bad").stream(null, {}, {}); fail() } catch (e: ChannelRefused) { assertEquals(401, e.status) }
    }

    @Test fun closingTheSocketStopsAWaitingRead() {
        val sock = LinkedBlockingQueue<Socket>()
        serveOnce("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n\r\n".toByteArray()) { Thread.sleep(3000) }
        val t = thread { try { ChannelClient(port, "t").stream(null, { sock.put(it) }, {}) } catch (_: IOException) { } }
        sock.poll(5, TimeUnit.SECONDS)!!.close()
        t.join(2000)
        assertFalse("the read must end when the caller closes the socket", t.isAlive)
    }

    @Test fun noStatusLineIsAnErrorNotAHang() {
        serveOnce(ByteArray(0))
        assertEquals("network", ChannelClient(port, "t").stop("w").error)
    }
}
