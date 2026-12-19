package io.harnesscontrol.app.share

import io.harnesscontrol.app.chat.ChannelClient
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The requests go out as the sharing API is specified in the app, and the answers are read the same way. */
class HttpSharingTest {
    private val server = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
    private val seen = LinkedBlockingQueue<Pair<String, String>>()
    @After fun close() = server.close()

    private fun serve(status: String, body: String) = thread(isDaemon = true) {
        server.accept().use { s ->
            val inp = s.getInputStream(); val head = ByteArrayOutputStream()
            while (!head.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) head.write(inp.read())
            val h = head.toString(Charsets.ISO_8859_1)
            val len = Regex("Content-Length: (\\d+)").find(h)?.groupValues?.get(1)?.toInt() ?: 0
            seen.put(h.lineSequence().first() to String(inp.readNBytes(len), Charsets.UTF_8))
            val b = body.toByteArray()
            s.getOutputStream().write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\n\r\n".toByteArray() + b)
        }
    }

    private fun sharing() = HttpSharing(ChannelClient(server.localPort, "tok"))
    private fun req() = seen.poll(5, TimeUnit.SECONDS)!!

    @Test fun createInviteSendsGrantsAndReadsTheToken() = runBlocking {
        serve("200 OK", """{"ok":true,"invite_id":"i1","token":"${"t".repeat(40)}","expires":1797240000}""")
        val r = sharing().createInvite(listOf(Grant("work", setOf(Right.READ, Right.WRITE))), 86_400) as ShareResult.Ok
        assertEquals(1797240000L, r.value.expires); assertEquals(40, r.value.token.length)
        val (line, body) = req()
        assertEquals("POST /v1/invite/create HTTP/1.1", line)
        val j = JSONObject(body)
        assertEquals(1, j.getInt("v")); assertEquals("invite_create", j.getString("type")); assertEquals(86_400, j.getInt("ttl"))
        assertEquals(listOf("read", "write"), j.getJSONArray("instances").getJSONObject(0).getJSONArray("rights").let { a -> (0 until a.length()).map { a.getString(it) } })
    }

    @Test fun redeemCarriesTheDeviceAndNothingSecret() = runBlocking {
        serve("200 OK", """{"ok":true,"status":"pending","request_id":"r9","server_name":"Büro","instances":[{"session":"work","title":"Example app","rights":["write"]}]}""")
        val r = sharing().redeem("T".repeat(40), DeviceInfo("HC-7F3A-91C2", "ecdsa-sha2-nistp256 AAAA hc", "Anna", byteArrayOf(1, 2, 3))) as ShareResult.Ok
        assertEquals("r9", r.value.requestId); assertEquals("Büro", r.value.serverName)
        assertEquals("Example app", r.value.instances.single().title); assertEquals(setOf(Right.READ, Right.WRITE), r.value.instances.single().rights)
        val body = JSONObject(req().second)
        assertEquals("invite_redeem", body.getString("type")); assertEquals("AQID", body.getJSONObject("device").getString("picture"))
        assertEquals(setOf("v", "type", "token", "device"), body.keys().asSequence().toSet())
    }

    @Test fun pendingRequestsAreRead() = runBlocking {
        serve("200 OK", """{"ok":true,"requests":[{"request":"r1","device":"HC-7F3A-91C2","name":"Anna","instances":[{"session":"work","rights":["write"]}],"ts":1}]}""")
        val r = (sharing().pendingRequests() as ShareResult.Ok).value.single()
        assertEquals("Anna (HC-7F3A-91C2)", "${r.name} (${r.deviceId})"); assertEquals(setOf(Right.READ, Right.WRITE), r.grants.single().rights)
        assertEquals("GET /v1/join/pending HTTP/1.1", req().first)
    }

    @Test fun approveAndRevokeAndMembers() = runBlocking {
        serve("200 OK", """{"ok":true}""")
        assertTrue(sharing().resolve("r1", true, listOf(Grant("work", setOf(Right.READ)))) is ShareResult.Ok)
        val b = JSONObject(req().second); assertEquals("join_approve", b.getString("type")); assertTrue(b.getBoolean("approve"))
        serve("200 OK", """{"ok":true}"""); sharing().revoke("HC-7F3A-91C2", null)
        assertTrue(!JSONObject(req().second).has("session")) // none = from everywhere
        serve("200 OK", """{"ok":true,"members":[{"device":"HC-7F3A-91C2","name":"Anna","rights":["read"],"since":1}]}""")
        assertEquals("Anna", (sharing().members("my work") as ShareResult.Ok).value.single().name)
        assertEquals("GET /v1/members?session=my+work HTTP/1.1", req().first)
    }

    @Test fun profilesGoOutInTheDraftsShape() = runBlocking {
        serve("200 OK", """{"ok":true}"""); sharing().setInstanceProfile("work", Profile("Example app", "Builds the example", byteArrayOf(9)))
        val a = JSONObject(req().second); assertEquals("profile_instance", a.getString("type")); assertEquals("Builds the example", a.getString("description"))
        serve("200 OK", """{"ok":true}"""); sharing().setMyProfile("HC-7F3A-91C2", Profile("Anna"))
        val b = JSONObject(req().second); assertEquals("profile_me", b.getString("type")); assertEquals("HC-7F3A-91C2", b.getString("device")); assertTrue(!b.has("picture"))
    }

    @Test fun anOlderServiceIsNotAvailableNotAnError() = runBlocking {
        serve("404 Not Found", """{"ok":false,"error":"not_found"}""")
        assertTrue(sharing().pendingRequests() is ShareResult.NotAvailable)
        serve("400 Bad Request", """{"ok":false,"error":"unknown_type","detail":"invite_create"}""")
        assertTrue(sharing().createInvite(listOf(Grant("a", setOf(Right.READ))), 1) is ShareResult.NotAvailable)
    }

    @Test fun aServiceThatDoesNotKnowGuestsRefusesTheTokenWith401AndThatIsNotAvailable() = runBlocking {
        serve("401 Unauthorized", """{"ok": false, "error": "unauthorized"}""")
        assertTrue(sharing().redeem("x", DeviceInfo("HC-0000-0000", "k", "n", null)) is ShareResult.NotAvailable)
        serve("401 Unauthorized", """{"ok": false, "error": "unauthorized"}""")
        assertEquals("unauthorized", (sharing().pendingRequests() as ShareResult.Failed).code) // for the owner it stays an error: the token is wrong
    }

    @Test fun aPlain404WithoutJsonIsNotAvailableToo() = runBlocking {
        serve("404 Not Found", "<html>no such page</html>")
        assertTrue(sharing().members("a") is ShareResult.NotAvailable)
    }

    @Test fun errorCodesOfTheServiceComeThrough() = runBlocking {
        serve("400 Bad Request", """{"ok":false,"error":"invite_expired"}""")
        assertEquals("invite_expired", (sharing().redeem("x", DeviceInfo("HC-0000-0000", "k", "n", null)) as ShareResult.Failed).code)
    }

    @Test fun noConnectionIsNetwork() = runBlocking {
        val p = server.localPort; server.close()
        assertEquals("network", (HttpSharing(ChannelClient(p, "t")).pendingRequests() as ShareResult.Failed).code)
    }
}
