package io.harnesscontrol.app.chat

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The file part against the DRAFT (see [KanalFiles]): wire format in one place, and what the app does with the answers. */
class FilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
    private val port get() = server.localPort
    private val requests = LinkedBlockingQueue<Pair<String, ByteArray>>()
    @After fun close() = server.close()

    private fun serveOnce(reply: ByteArray) = thread(isDaemon = true) {
        server.accept().use { s ->
            val inp = s.getInputStream(); val head = ByteArrayOutputStream()
            while (!head.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) head.write(inp.read())
            val len = Regex("Content-Length: (\\d+)").find(head.toString(Charsets.ISO_8859_1))?.groupValues?.get(1)?.toInt() ?: 0
            requests.put(head.toString(Charsets.ISO_8859_1) to inp.readNBytes(len))
            s.getOutputStream().apply { write(reply); flush() }
        }
    }

    /** One thread, one connection after the other, one scripted reply each. The chat asks the status of its resumable upload first ("nothing yet"), then uploads. */
    private fun serveSeq(vararg replies: ByteArray) = thread(isDaemon = true) {
        for (reply in replies) server.accept().use { s ->
            val inp = s.getInputStream(); val head = ByteArrayOutputStream()
            while (!head.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) head.write(inp.read())
            val len = Regex("Content-Length: (\\d+)").find(head.toString(Charsets.ISO_8859_1))?.groupValues?.get(1)?.toInt() ?: 0
            requests.put(head.toString(Charsets.ISO_8859_1) to inp.readNBytes(len))
            s.getOutputStream().apply { write(reply); flush() }
        }
    }
    private fun serveStatusThen(reply: ByteArray) = serveSeq(json("200 OK", """{"ok":true,"received":0}"""), reply)

    private fun json(status: String, body: String) = "HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body".toByteArray()
    private val okReply = """{"ok":true,"id":"00000000f1a2f1a2","name":"bild.png","size":5,"mime":"image/png","image":true,"route":"channel"}"""

    @Test fun theWireFormatIsInOnePlace() {
        assertEquals("/v1/upload?session=work&name=Gr%C3%BC%C3%9Fe+1.png", KanalFiles.uploadPath("work", "Grüße 1.png"))
        assertEquals("/v1/files/00ff00ff00ff00ff?session=work", KanalFiles.downloadPath("00ff00ff00ff00ff", "work"))
        for (bad in listOf("", "../etc/passwd", "a/b", "a b", "a?x=1", "x".repeat(65), "00FF00FF00FF00FF", "00ff00ff00ff00f", "00ff00ff00ff00ff0")) assertNull(bad, KanalFiles.downloadPath(bad, "work")) // an id that could change the path never goes into it
        assertNull(KanalFiles.downloadPath("00ff00ff00ff00ff", "w&x=1")); assertNull(KanalFiles.downloadPath("00ff00ff00ff00ff", ""))
    }

    @Test fun filesOfAMessageAreParsedAndOddOnesDropped() {
        val m = KanalV1.parse("""{"v":1,"seq":3,"ts":1.0,"type":"message","session":"s","id":"m1","role":"assistant","text":"","files":[{"id":"00000000000000a1","name":"a.png","size":10,"mime":"image/png","image":true},{"id":"../x","name":"evil"},{"id":"00000000000000d2","name":"r.pdf","size":2048,"mime":"application/pdf"},{"name":"noid"}]}""") as ChannelEvent.Message
        assertEquals(listOf("00000000000000a1", "00000000000000d2"), m.files.map { it.id }); assertTrue(m.files[0].isImage); assertFalse(m.files[1].isImage); assertEquals(2048L, m.files[1].size)
        assertTrue((KanalV1.parse("""{"v":1,"seq":4,"type":"message","session":"s","id":"m2","role":"user","text":"hi"}""") as ChannelEvent.Message).files.isEmpty())
    }

    @Test fun eachFileBecomesAnEntryOfItsOwnAndTheEchoOfAnUploadDoesNotDoubleIt() {
        var s = ChatState()
        s = s.apply(KanalV1.parse("""{"v":1,"seq":1,"ts":5.0,"type":"message","session":"s","id":"m1","role":"assistant","text":"Hier","files":[{"id":"00000000000000a1","name":"a.png","size":10,"mime":"image/png"}]}""")!!)
        assertEquals(listOf("m1", "f:00000000000000a1"), s.items("s").map { it.id }); val att = (s.items("s")[1] as TextItem).attachment!!
        assertEquals("00000000000000a1", att.fileId); assertTrue(att.isImage); assertEquals(Way.DOWN, att.way)
        // our own upload: the entry is made when it is sent, the echo from the service comes later with the same file id
        s = s.withLocal("s", TextItem("f:00000000000000e9", 6.0, Sender.USER, "mein.jpg", Attachment("mein.jpg", "", 3, Way.UP, "00000000000000e9", "image/jpeg")))
        s = s.apply(KanalV1.parse("""{"v":1,"seq":2,"ts":7.0,"type":"message","session":"s","id":"m2","role":"user","text":"","files":[{"id":"00000000000000e9","name":"mein.jpg","size":3,"mime":"image/jpeg"}]}""")!!)
        assertEquals(1, s.items("s").count { it.id == "f:00000000000000e9" }); assertEquals(3, s.items("s").size) // no empty text entry for a message that only carries a file
    }

    @Test fun anAttachmentWithItsFileIdSurvivesTheHistoryFile() {
        val i = TextItem("f:00000000000000a1", 1.0, Sender.ASSISTANT, "a.png", Attachment("a.png", "", 10, Way.DOWN, "00000000000000a1", "image/png"))
        val back = ItemJson.decode(ItemJson.encode(i)) as TextItem
        assertEquals("00000000000000a1", back.attachment!!.fileId); assertEquals("image/png", back.attachment!!.mime); assertTrue(back.attachment!!.isImage)
        val old = ItemJson.decode(ItemJson.encode(TextItem("x", 1.0, Sender.USER, "n", Attachment("n", "/home/a/n", 4, Way.UP)))) as TextItem
        assertNull(old.attachment!!.fileId) // entries of earlier versions have none
    }

    @Test fun uploadSendsTheBytesWithNameTypeAndProgress() {
        serveOnce(json("200 OK", okReply))
        val bytes = ByteArray(200_000) { (it % 251).toByte() }; val seen = ArrayList<Long>()
        val r = ChannelClient(port, "tok").upload("work", BytesSource(bytes), "Bild 1.png", "image/png", { d, _ -> seen += d })
        assertTrue(r.ok); assertEquals("00000000f1a2f1a2", r.file!!.id)
        val (head, body) = requests.poll(5, TimeUnit.SECONDS)!!
        assertTrue(head.startsWith("POST /v1/upload?session=work&name=Bild+1.png HTTP/1.1\r\n")); assertTrue(head.contains("Content-Type: image/png\r\n")); assertTrue(head.contains("Authorization: Bearer tok\r\n"))
        assertEquals(bytes.size, Regex("Content-Length: (\\d+)").find(head)!!.groupValues[1].toInt()); assertTrue(bytes.contentEquals(body))
        assertEquals(bytes.size.toLong(), seen.last()); assertTrue("progress grows", seen.zipWithNext().all { (a, b) -> b > a }); assertTrue(seen.size >= 3)
    }

    @Test fun uploadAnswersAreMappedAndAnUnknownPathIsRecognised() {
        serveOnce(json("404 Not Found", """{"ok":false,"error":"not_found"}"""))
        val r = ChannelClient(port, "t").upload("w", BytesSource(byteArrayOf(1)), "a", "x/y"); assertFalse(r.ok); assertTrue(KanalFiles.unsupported(r))
        val big = KanalFiles.uploadResult(413, JSONObject("""{"ok":false,"error":"too_large"}""")); assertEquals("too_large", big.error); assertFalse(KanalFiles.unsupported(big))
        val nochan = KanalFiles.uploadResult(409, JSONObject("""{"ok":false,"error":"no_channel"}""")); assertEquals("no_channel", nochan.error); assertFalse(KanalFiles.unsupported(nochan)) // Claude without its channel: told, not retried the old way
        assertFalse(KanalFiles.unsupported(KanalFiles.uploadResult(404, JSONObject("""{"ok":false,"error":"unknown_session"}""")))) // a 404 with a real answer is not an old service
        assertEquals("bad_reply", KanalFiles.uploadResult(200, JSONObject("""{"ok":true}""")).error)
        val gone = port; server.close(); assertEquals("network", ChannelClient(gone, "t").upload("w", BytesSource(byteArrayOf(1)), "a", "x/y").error)
    }

    @Test fun anAnswerThatComesWhileTheBodyIsStillBeingSentIsTheResult() {
        // the real service checks the size before it reads the body: it answers 413 and closes
        thread(isDaemon = true) { server.accept().use { s -> val inp = s.getInputStream(); val h = ByteArrayOutputStream(); while (!h.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) h.write(inp.read()); s.getOutputStream().apply { write(json("413 Payload Too Large", """{"ok":false,"error":"too_large"}""")); flush() } } }
        val r = ChannelClient(port, "t").upload("w", BytesSource(ByteArray(8_000_000)), "gross.bin", "application/octet-stream")
        assertEquals("too_large", r.error); assertEquals(413, r.status)
    }

    @Test fun cancellingStopsTheUploadBetweenPieces() {
        serveOnce(json("200 OK", okReply))
        var pieces = 0
        val r = ChannelClient(port, "t").upload("w", BytesSource(ByteArray(300_000)), "a", "x/y", { _, _ -> pieces++ }) { pieces >= 2 }
        assertEquals("cancelled", r.error); assertEquals(2, pieces)
    }

    @Test fun downloadWritesTheWholeFileOrNothing() {
        val data = ByteArray(150_000) { (it % 7).toByte() }
        serveOnce("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: ${data.size}\r\n\r\n".toByteArray() + data)
        val target = java.io.File(tmp.newFolder(), "x.png")
        ChannelClient(port, "t").download("work", "00000000f1a2f1a2", target); assertTrue(data.contentEquals(target.readBytes())); assertFalse(java.io.File(target.path + ".part").exists())
        assertTrue(requests.poll(5, TimeUnit.SECONDS)!!.first.startsWith("GET /v1/files/00000000f1a2f1a2?session=work HTTP/1.1\r\n"))
    }

    @Test fun aDownloadWithoutALengthIsNotAnEmptyFile() {
        serveOnce("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nConnection: close\r\n\r\nabc".toByteArray())
        val target = java.io.File(tmp.newFolder(), "z.png")
        try { ChannelClient(port, "t").download("work", "00000000f1a2f1a2", target); org.junit.Assert.fail() } catch (e: TransferFailed) { assertEquals("length", e.what) }
        assertFalse(target.exists())
    }

    @Test fun downloadFailuresLeaveNoFile() {
        val target = java.io.File(tmp.newFolder(), "y.bin")
        serveOnce(json("404 Not Found", """{"ok":false,"error":"unknown_file"}"""))
        try { ChannelClient(port, "t").download("work", "00000000f1a2f1a2", target); org.junit.Assert.fail() } catch (e: TransferFailed) { assertEquals("http404", e.what) }
        assertFalse(target.exists())
        try { ChannelClient(port, "t").download("work", "../etc", target); org.junit.Assert.fail() } catch (e: TransferFailed) { assertEquals("path", e.what) }
    }

    @Test fun theChatSendsThroughTheChannelAndFallsBackToTheFolderOnlyForAnOldService() {
        var folderUsed = 0
        fun chat(port: Int) = ChatSend(ChannelClient(port, "t"), { folderUsed++; null }, { _, _ -> "" }, { _, _ -> "" })
        serveStatusThen(json("200 OK", okReply))
        val ok = runBlocking { chat(port).file("work", BytesSource(ByteArray(5)), "bild.png", "i1", mime = "image/png") } as SendOutcome.Sent
        assertEquals("f:00000000f1a2f1a2", ok.item.id); assertEquals("00000000f1a2f1a2", ok.item.attachment!!.fileId); assertEquals(Way.UP, ok.item.attachment!!.way); assertEquals(0, folderUsed)
        requests.clear()
        serveSeq(json("404 Not Found", """{"ok":false,"error":"not_found"}"""), json("404 Not Found", """{"ok":false,"error":"not_found"}""")) // the status path: an old service does not know it, nor the plain upload
        val old = runBlocking { chat(port).file("work", BytesSource(ByteArray(5)), "a.txt", "i2") } as SendOutcome.Failed
        assertEquals("nofiles", old.reason); assertEquals(1, folderUsed) // the old way was tried (and this test has no SFTP)
    }

    @Test fun anEmptyFileIsNotEvenAskedFor() {
        var folderUsed = 0; val gone = port; server.close() // no service at all: a request would be a network failure
        val r = runBlocking { ChatSend(ChannelClient(gone, "t"), { folderUsed++; null }, { _, _ -> "" }, { _, _ -> "" }).file("w", BytesSource(ByteArray(0)), "leer.txt", "i") } as SendOutcome.Failed
        assertEquals("refused:empty", r.reason); assertEquals(0, folderUsed)
    }

    @Test fun aRefusalOfTheServiceIsNotRetriedTheOldWay() {
        var folderUsed = 0
        serveStatusThen(json("400 Bad Request", """{"ok":false,"error":"too_large"}"""))
        val r = runBlocking { ChatSend(ChannelClient(port, "t"), { folderUsed++; null }, { _, _ -> "" }, { _, _ -> "" }).file("w", BytesSource(ByteArray(5)), "a", "i") } as SendOutcome.Failed
        assertEquals("refused:too_large", r.reason); assertEquals(0, folderUsed)
    }

    @Test fun theFileOnThePhoneHasItsOwnFolderAndItsOwnName() {
        val d = tmp.newFolder()
        assertEquals(java.io.File(java.io.File(d, "00000000000000a1"), "a.png"), chatFile(d, "00000000000000a1", "a.png"))
        assertEquals("a_b.png", chatFile(d, "00000000000000a1", "a/b.png").name); assertEquals(d.resolve("00000000000000a1"), chatFile(d, "00000000000000a1", "../../x").parentFile) // a name cannot leave its folder
    }
}
