package io.harnesscontrol.app.chat

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** 0.9.5 package "Medien", point 7: does the service still have a file ("nicht mehr auf dem Server" instead of an empty tile)? Against a stand-in service made of a plain socket. */
class MediaServerTest {
    private val server = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
    private val requests = LinkedBlockingQueue<String>()
    private val port get() = server.localPort
    private val id = "0123456789abcdef"
    @After fun close() = server.close()

    private fun serveOnce(reply: String) = thread(isDaemon = true) {
        server.accept().use { s: Socket ->
            val inp = s.getInputStream(); val head = ByteArrayOutputStream()
            while (!head.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) head.write(inp.read())
            requests.put(head.toString(Charsets.ISO_8859_1))
            s.getOutputStream().apply { write(reply.toByteArray(Charsets.ISO_8859_1)); flush() }
        }
    }

    @Test fun aFileTheServiceHasIsAskedForOneByteAndAnswersYes() {
        serveOnce("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-0/90\r\nContent-Length: 1\r\n\r\nx")
        assertEquals(true, ChannelClient(port, "tok").fileStillThere("work", id))
        val head = requests.poll(5, TimeUnit.SECONDS)!!
        assertTrue(head, head.startsWith("GET /v1/files/$id?session=work HTTP/1.1\r\n")); assertTrue(head.contains("Range: bytes=0-0\r\n")); assertTrue(head.contains("Authorization: Bearer tok\r\n"))
    }

    @Test fun aFileTheServiceHasDroppedIsNo() {
        serveOnce("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n")
        assertEquals(false, ChannelClient(port, "t").fileStillThere("work", id))
    }

    @Test fun noClearAnswerIsNotNo() {
        serveOnce("HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\n\r\n")
        assertNull(ChannelClient(port, "t").fileStillThere("work", id))
        val p = port; server.close()
        assertNull("a service that is not there: cannot tell", ChannelClient(p, "t").fileStillThere("work", id))
        assertNull("an id that could change the path is never sent", ChannelClient(p, "t").fileStillThere("work", "../etc"))
    }

    @Test fun theDownloadOfADroppedFileFailsWithHttp404WhichTheScreenReadsAsGone() {
        serveOnce("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n")
        val target = File.createTempFile("hcmedia", ".bin").also { it.delete(); it.deleteOnExit() }
        try { ChannelClient(port, "t").download("work", id, target, retries = 0, pause = {}); fail("must fail") } catch (e: TransferFailed) {
            assertEquals("http404", e.what); assertSame(FileFetch.Gone, fetchFailure(e.what))
        }
        assertFalse(target.exists())
    }
}
