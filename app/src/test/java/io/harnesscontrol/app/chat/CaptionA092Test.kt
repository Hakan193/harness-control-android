package io.harnesscontrol.app.chat

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** (picture and text in one message) and the card that is answered with ticks and an own text. */
class CaptionA092Test {
    private val server = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
    private val port get() = server.localPort
    private val heads = LinkedBlockingQueue<String>()
    @After fun close() = server.close()

    private fun json(status: String, body: String) = "HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body".toByteArray()
    private fun serveSeq(vararg replies: ByteArray) = thread(isDaemon = true) {
        for (reply in replies) server.accept().use { s ->
            val inp = s.getInputStream(); val head = ByteArrayOutputStream()
            while (!head.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) head.write(inp.read())
            val len = Regex("Content-Length: (\\d+)").find(head.toString(Charsets.ISO_8859_1))?.groupValues?.get(1)?.toInt() ?: 0
            inp.readNBytes(len); heads.put(head.toString(Charsets.ISO_8859_1))
            s.getOutputStream().apply { write(reply); flush() }
        }
    }
    private val okReply = """{"ok":true,"id":"00000000f1a2f1a2","name":"bild.png","size":5,"mime":"image/png","image":true,"route":"channel"}"""

    @Test fun theCaptionGoesIntoTheUploadPathAndNothingElseChanges() {
        assertEquals("/v1/upload?session=work&name=a.png", KanalFiles.uploadPath("work", "a.png"))
        assertEquals("/v1/upload?session=work&name=a.png", KanalFiles.uploadPath("work", "a.png", "  "))
        assertEquals("/v1/upload?session=work&name=a.png&text=Hallo+Welt+%26+mehr%3F", KanalFiles.uploadPath("work", "a.png", " Hallo Welt & mehr? "))
    }

    @Test fun aTextFitsAsCaptionUpToWhatTheServiceKeeps() {
        assertNull(KanalFiles.captionOf("")); assertNull(KanalFiles.captionOf("  \n "))
        assertEquals("x".repeat(2000), KanalFiles.captionOf("x".repeat(2000)))
        assertNull(KanalFiles.captionOf("x".repeat(2001)))
        assertEquals("a".repeat(1000) + "😀".repeat(1000), KanalFiles.captionOf("a".repeat(1000) + "😀".repeat(1000))) // counted in characters, not in UTF-16 units
        assertEquals(2000, KanalFiles.CAPTION_MAX)
    }

    @Test fun theChatSendsPictureAndTextAsOneUploadAndShowsTheTextUnderThePicture() {
        serveSeq(json("200 OK", """{"ok":true,"received":0}"""), json("200 OK", okReply))
        val chat = ChatSend(ChannelClient(port, "t"), { null }, { _, _ -> "" }, { _, _ -> "" })
        val out = runBlocking { chat.file("work", BytesSource(ByteArray(5)), "bild.png", "i1", mime = "image/png", caption = " Schau mal ") } as SendOutcome.Sent
        assertEquals("Schau mal", out.item.attachment!!.caption)
        heads.poll(5, TimeUnit.SECONDS) // the status question
        val post = heads.poll(5, TimeUnit.SECONDS)!!
        assertTrue(post, post.contains("&text=Schau+mal&cid=i1&upload=")); assertTrue(post.startsWith("POST /v1/upload?session=work&name=bild.png&text=Schau+mal"))
    }

    @Test fun withoutATextThereIsNoCaption() {
        serveSeq(json("200 OK", """{"ok":true,"received":0}"""), json("200 OK", okReply))
        val chat = ChatSend(ChannelClient(port, "t"), { null }, { _, _ -> "" }, { _, _ -> "" })
        val out = runBlocking { chat.file("work", BytesSource(ByteArray(5)), "bild.png", "i1", mime = "image/png") } as SendOutcome.Sent
        assertEquals("", out.item.attachment!!.caption)
        heads.poll(5, TimeUnit.SECONDS); assertFalse(heads.poll(5, TimeUnit.SECONDS)!!.contains("text="))
    }

    private fun echo(text: String) = KanalV1.parse("""{"v":1,"seq":2,"ts":7.0,"type":"message","session":"s","id":"m2","role":"user","text":"$text","files":[{"id":"00000000000000e9","name":"mein.jpg","size":3,"mime":"image/jpeg"}]}""")!!

    @Test fun theEchoOfAnUploadWithTextIsOneEntryWithTheTextAsCaption() {
        var s = ChatState()
        s = s.withLocal("s", TextItem("f:00000000000000e9", 6.0, Sender.USER, "mein.jpg", Attachment("mein.jpg", "", 3, Way.UP, "00000000000000e9", "image/jpeg", "Schau mal")))
        s = s.apply(echo("Schau mal"))
        assertEquals(listOf("f:00000000000000e9"), s.items("s").map { it.id }) // no entry of its own for the text
        assertEquals("Schau mal", (s.items("s")[0] as TextItem).attachment!!.caption)
    }

    @Test fun aHistoryThatArrivesWithoutOurLocalEntryStillShowsTheCaption() {
        val s = ChatState().apply(echo("Aus dem Verlauf"))
        assertEquals(listOf("f:00000000000000e9"), s.items("s").map { it.id })
        assertEquals("Aus dem Verlauf", (s.items("s")[0] as TextItem).attachment!!.caption)
        val late = ChatState().withLocal("s", TextItem("f:00000000000000e9", 6.0, Sender.USER, "mein.jpg", Attachment("mein.jpg", "", 3, Way.UP, "00000000000000e9", "image/jpeg"))).apply(echo("Nachgetragen"))
        assertEquals("Nachgetragen", (late.items("s")[0] as TextItem).attachment!!.caption) // our entry had none: the echo brings it
    }

    @Test fun aMessageOfTheAssistantWithAFileKeepsItsTextAsAnEntryOfItsOwn() {
        val s = ChatState().apply(KanalV1.parse("""{"v":1,"seq":1,"ts":5.0,"type":"message","session":"s","id":"m1","role":"assistant","text":"Hier","files":[{"id":"00000000000000a1","name":"a.png","size":10,"mime":"image/png"}]}""")!!)
        assertEquals(listOf("m1", "f:00000000000000a1"), s.items("s").map { it.id }); assertEquals("", (s.items("s")[1] as TextItem).attachment!!.caption)
    }

    @Test fun theCaptionSurvivesTheHistoryFile() {
        val i = TextItem("f:1", 1.0, Sender.USER, "a.png", Attachment("a.png", "", 10, Way.UP, "00000000000000a1", "image/png", "Mit Text"))
        assertEquals("Mit Text", (ItemJson.decode(ItemJson.encode(i)) as TextItem).attachment!!.caption)
        assertEquals("", (ItemJson.decode(ItemJson.encode(TextItem("f:2", 1.0, Sender.USER, "b.png", Attachment("b.png", "", 10, Way.UP, "00000000000000a2", "image/png")))) as TextItem).attachment!!.caption)
    }

    // --- cards: ticks and an own text together
    private fun multi(vararg labels: String) = Card("c", "s", "ask", "Frage", emptyList(), labels.mapIndexed { i, l -> CardOption("o$i", l, OptionRole.NONE, false) }, true, true, false)

    @Test fun ticksAndAnOwnTextGoTogetherAsOneText() {
        val d = CardDraft(multi("W1", "W2", "W3")); d.toggle("o2"); d.toggle("o0"); d.custom = " Aber schaltbar "
        val a = d.send()!!
        assertTrue(a.selected.isEmpty()); assertEquals("W1; W3 — Aber schaltbar", a.custom) // in the order of the card, not of the ticking
    }

    @Test fun anOwnTextAloneAndTicksAloneStayAsTheyWere() {
        val d = CardDraft(multi("W1", "W2")); d.custom = "nur Text"
        assertEquals("nur Text", d.send()!!.custom)
        val e = CardDraft(multi("W1", "W2")); e.toggle("o1")
        assertEquals(listOf("o1"), e.send()!!.selected); assertNull(e.send()!!.custom)
        assertEquals("a; b — c", joinedAnswer(listOf("a", "b"), "c")); assertEquals("c", joinedAnswer(emptyList(), " c "))
    }

    @Test fun aCardWithoutOwnAnswersIgnoresTheText() {
        val d = CardDraft(Card("c", "s", "ask", "F", emptyList(), listOf(CardOption("o0", "W1", OptionRole.NONE, false)), true, false, false)); d.toggle("o0"); d.custom = "x"
        assertEquals(listOf("o0"), d.send()!!.selected)
    }
}
