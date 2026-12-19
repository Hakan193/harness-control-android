package io.harnesscontrol.app.preview

import io.harnesscontrol.app.ssh.Auth
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.runBlocking
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PublicKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.net.Socket
import java.security.MessageDigest

/**
 * The preview against a real web server on the throwaway server: python's http.server on 127.0.0.1:8765, started inside the container (see hc-setup).
 * The page and the picture are read through the door and must be the files on the server, byte for byte.
 */
class PreviewIntegrationTest {
    private val host = System.getenv("HC_TEST_HOST")
    private val port = System.getenv("HC_TEST_PORT")?.toIntOrNull() ?: 22
    private val user = System.getenv("HC_TEST_USER").orEmpty()
    private val pw = System.getenv("HC_TEST_PW").orEmpty()
    private var conn: SshConn? = null
    private var proxy: SecretDoor? = null

    @Before fun connect() = runBlocking {
        assumeTrue("no test server configured", host != null)
        conn = SshConn.open(host!!, port, user, Auth.Password(pw), object : HostKeyVerifier { override suspend fun verify(key: PublicKey) = true }).conn!!
        assumeTrue("no web server on 8765 of the test server", conn!!.exec("ss -ltn | grep -q ':8765 '")?.exitCode == 0L)
        proxy = SecretDoor(8765) { conn!!.openStream(it) }
    }

    @After fun close() = runBlocking { proxy?.close(); conn?.close(); Unit }

    private fun get(path: String, hostHeader: String = previewHost(proxy!!.token, proxy!!.port)): ByteArray = Socket("127.0.0.1", proxy!!.port).use { s ->
        s.soTimeout = 10_000
        s.getOutputStream().write("GET $path HTTP/1.1\r\nHost: $hostHeader\r\nConnection: keep-alive\r\n\r\n".toByteArray())
        s.getInputStream().readBytes()
    }

    private fun body(resp: ByteArray): ByteArray { val i = String(resp, Charsets.ISO_8859_1).indexOf("\r\n\r\n"); return resp.copyOfRange(i + 4, resp.size) }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private suspend fun remoteSha(f: String) = conn!!.exec("sha256sum /tmp/vorschau/$f | cut -d' ' -f1")!!.output.trim()

    @Test fun pageAndPictureComeThroughTheDoorIdenticalToTheFilesOnTheServer() = runBlocking {
        for (f in listOf("index.html", "logo.svg")) {
            val r = get("/$f")
            assertTrue("answer: " + String(r, Charsets.ISO_8859_1).take(200) + " / error: " + proxy!!.lastError, String(r, Charsets.ISO_8859_1).let { it.startsWith("HTTP/1.0 200") || it.startsWith("HTTP/1.1 200") })
            assertEquals(f, remoteSha(f), sha(body(r)))
        }
    }

    @Test fun aBigFileOf8MbComesThroughWhole() = runBlocking {
        conn!!.exec("head -c 8388608 /dev/urandom > /tmp/vorschau/gross.bin", 60_000)
        val t0 = System.nanoTime()
        val r = get("/gross.bin")
        val secs = (System.nanoTime() - t0) / 1e9
        assertEquals(remoteSha("gross.bin"), sha(body(r)))
        println("8 MB through the preview door: ${"%.2f".format(secs)} s")
    }

    @Test fun aMissingPageIsA404FromTheServerNotAnErrorOfTheDoor() {
        assertTrue(String(get("/gibt-es-nicht"), Charsets.ISO_8859_1).startsWith("HTTP/1.0 404"))
    }

    @Test fun manyRequestsInARowEachGetTheirOwnConnection() {
        repeat(25) { assertTrue(String(get("/index.html"), Charsets.ISO_8859_1).contains("200")) }
    }

    @Test fun withoutTheSecretTheServerSeesNothing() = runBlocking {
        val before = conn!!.exec("wc -l < /tmp/http8765.log")!!.output.trim().toInt()
        assertEquals(0, get("/index.html", "127.0.0.1:${proxy!!.port}").size)
        assertEquals(before, conn!!.exec("wc -l < /tmp/http8765.log")!!.output.trim().toInt())
    }

    @Test fun theListShowsTheWebServerOfTheUser() = runBlocking {
        val l = parseListening(conn!!.exec(LISTEN_COMMAND)!!.output)
        assertTrue(l.toString(), l.any { it.port == 8765 && it.process.startsWith("python") })
        assertTrue("sshd of the system is not ours", l.none { it.port == 22 })
    }
}
