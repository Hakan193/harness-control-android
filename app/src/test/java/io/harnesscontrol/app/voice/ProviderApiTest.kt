package io.harnesscontrol.app.voice

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

/** A stand-in provider on this machine (no real service, no real key): it writes down what it was asked and answers as told. */
class FakeProvider {
    class Seen(val method: String, val path: String, val query: String?, val headers: Map<String, String>, val body: ByteArray)
    val seen = mutableListOf<Seen>()
    var status = 200
    var reply: ByteArray = ByteArray(0)
    var location: String? = null
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x: HttpExchange ->
            seen += Seen(x.requestMethod, x.requestURI.path, x.requestURI.rawQuery, x.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() }, x.requestBody.readBytes())
            location?.let { x.responseHeaders.add("Location", it) }
            x.sendResponseHeaders(status, if (reply.isEmpty()) -1 else reply.size.toLong()); if (reply.isNotEmpty()) x.responseBody.write(reply); x.close()
        }
        start()
    }
    val url get() = "http://127.0.0.1:${server.address.port}"
    fun json(s: String) { reply = s.toByteArray() }
    fun stop() = server.stop(0)
}

class ProviderApiTest {
    private val fake = FakeProvider()
    private val api = ProviderApi(timeoutMs = 3_000)
    private val key = "sk-TEST-not-real"
    private fun openai(model: String = "whisper-large-v3-turbo", voice: String = "alloy") = Profile("p", "own", ProviderType.OPENAI_COMPAT, fake.url + "/v1", model, voice)
    private val eleven get() = Profile("e", "el", ProviderType.ELEVENLABS, fake.url + "/v1", "eleven_multilingual_v2", "VOICE123")
    @After fun down() = fake.stop()

    private fun text(b: ByteArray) = String(b, Charsets.ISO_8859_1)

    // --- dictation
    @Test fun dictationPostsTheRecordingAsAFormAndReadsTheText() {
        fake.json("""{"text":" Hallo Welt. "}""")
        val wav = ByteArray(2000) { (it % 251).toByte() }
        val r = api.transcribe(openai(), key, wav, VoiceLang.DE)
        assertEquals(ApiResult.Ok("Hallo Welt."), r)
        val s = fake.seen.single()
        assertEquals("POST", s.method); assertEquals("/v1/audio/transcriptions", s.path)
        assertEquals("Bearer $key", s.headers["authorization"])
        val ct = s.headers.getValue("content-type"); assertTrue(ct, ct.startsWith("multipart/form-data; boundary="))
        val body = text(s.body)
        assertTrue(body.contains("name=\"model\"\r\n\r\nwhisper-large-v3-turbo\r\n")); assertTrue(body.contains("name=\"language\"\r\n\r\nde\r\n")); assertTrue(body.contains("name=\"response_format\"\r\n\r\njson\r\n"))
        assertTrue(body.contains("name=\"file\"; filename=\"audio.wav\"")); assertTrue("the recording itself", body.contains(text(wav)))
        assertFalse("the key is only in the header", s.path.contains(key) || (s.query ?: "").contains(key) || body.contains(key))
    }

    @Test fun anOwnServerWithoutAKeyGetsNoAuthorizationHeader() {
        fake.json("""{"text":"ok"}"""); api.transcribe(openai(), null, ByteArray(10), VoiceLang.EN)
        assertNull(fake.seen.single().headers["authorization"]); assertTrue(text(fake.seen.single().body).contains("name=\"language\"\r\n\r\nen\r\n"))
    }

    @Test fun errorsOfTheProviderBecomeOurErrors() {
        fun code(status: Int, body: String = "") = run { fake.status = status; fake.json(body); (api.transcribe(openai(), key, ByteArray(10), VoiceLang.DE) as ApiResult.Fail) }
        assertEquals(VoiceError.KEY_REJECTED, code(401).error); assertEquals(VoiceError.KEY_REJECTED, code(403).error)
        assertEquals(VoiceError.BUSY, code(429).error); assertEquals(VoiceError.TOO_LONG, code(413).error)
        val f = code(400, """{"error":{"message":"model not found"}}"""); assertEquals(VoiceError.SERVICE, f.error); assertTrue(f.detail, f.detail.contains("model not found"))
        assertEquals(VoiceError.SERVICE, code(500).error)
        assertEquals("a text that is not JSON", VoiceError.SERVICE, code(200, "<html>").error)
    }

    @Test fun aRedirectIsNotFollowedSoTheKeyGoesToNoOtherServer() {
        val other = FakeProvider()
        try {
            fake.status = 307; fake.location = other.url + "/v1/audio/transcriptions"
            assertEquals(VoiceError.SERVICE, (api.transcribe(openai(), key, ByteArray(10), VoiceLang.DE) as ApiResult.Fail).error); assertEquals(1, fake.seen.size)
            assertTrue("the other server was never asked", other.seen.isEmpty())
        } finally { other.stop() }
    }

    @Test fun aProviderThatRepeatsTheKeyInItsMessageDoesNotLeakItIntoOurs() {
        fake.status = 400; fake.json("""{"error":{"message":"bad request for $key (check it)"}}""")
        val f = api.transcribe(openai(), key, ByteArray(10), VoiceLang.DE) as ApiResult.Fail
        assertEquals(VoiceError.SERVICE, f.error); assertFalse(f.detail, f.detail.contains(key)); assertTrue(f.detail, f.detail.contains("bad request"))
    }

    @Test fun noConnectionIsANetworkError() {
        fake.stop(); assertEquals(VoiceError.NETWORK, (api.transcribe(openai(), key, ByteArray(10), VoiceLang.DE) as ApiResult.Fail).error)
    }

    @Test fun aRecordingOverTheLimitIsNotSentAtAll() {
        assertEquals(VoiceError.TOO_LONG, (api.transcribe(openai(), key, ByteArray(25 * 1024 * 1024), VoiceLang.DE) as ApiResult.Fail).error); assertTrue(fake.seen.isEmpty())
    }

    @Test fun anAddressThatIsNotAllowedIsNotCalled() {
        val bad = openai().copy(baseUrl = "http://stt.example.org/v1")
        assertTrue(api.transcribe(bad, key, ByteArray(10), VoiceLang.DE) is ApiResult.Fail); assertTrue(api.speak(bad, key, "x") is ApiResult.Fail); assertTrue(api.models(bad, key, Purpose.DICTATION) is ApiResult.Fail)
    }

    // --- reading aloud
    @Test fun theOpenAiSchemeSpeaksThroughAudioSpeech() {
        fake.reply = byteArrayOf(1, 2, 3, 4)
        val r = api.speak(openai(model = "tts-1", voice = "nova"), key, "Guten Tag")
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), (r as ApiResult.Ok).value)
        val s = fake.seen.single(); assertEquals("POST", s.method); assertEquals("/v1/audio/speech", s.path); assertEquals("Bearer $key", s.headers["authorization"]); assertTrue(s.headers.getValue("content-type").startsWith("application/json"))
        val j = JSONObject(String(s.body)); assertEquals("tts-1", j.getString("model")); assertEquals("Guten Tag", j.getString("input")); assertEquals("nova", j.getString("voice")); assertEquals("mp3", j.getString("response_format"))
    }

    @Test fun elevenLabsSpeaksThroughItsOwnSchemeWithItsOwnHeader() {
        fake.reply = byteArrayOf(9, 8, 7)
        val r = api.speak(eleven, key, "Hallo \"Du\"")
        assertArrayEquals(byteArrayOf(9, 8, 7), (r as ApiResult.Ok).value)
        val s = fake.seen.single(); assertEquals("/v1/text-to-speech/VOICE123", s.path); assertEquals("output_format=mp3_44100_128", s.query)
        assertEquals(key, s.headers["xi-api-key"]); assertNull(s.headers["authorization"])
        val j = JSONObject(String(s.body)); assertEquals("Hallo \"Du\"", j.getString("text")); assertEquals("eleven_multilingual_v2", j.getString("model_id"))
    }

    @Test fun anEmptyAnswerOfTheVoiceIsAnError() { fake.reply = ByteArray(0); assertEquals(VoiceError.SERVICE, (api.speak(openai(), key, "x") as ApiResult.Fail).error) }

    // --- lists
    @Test fun theModelListOfTheOpenAiSchemeIsFilteredForThePurposeButNeverEmptied() {
        fake.json("""{"data":[{"id":"llama-3.3-70b"},{"id":"whisper-large-v3"},{"id":"whisper-large-v3-turbo"},{"id":"tts-1"},{"id":"gpt-4o-mini-tts"}]}""")
        assertEquals(listOf("whisper-large-v3", "whisper-large-v3-turbo"), (api.models(openai(), key, Purpose.DICTATION) as ApiResult.Ok).value)
        assertEquals(listOf("gpt-4o-mini-tts", "tts-1"), (api.models(openai(), key, Purpose.SPEECH) as ApiResult.Ok).value)
        assertEquals("/v1/models", fake.seen[0].path); assertEquals("GET", fake.seen[0].method)
        fake.json("""{"data":[{"id":"b"},{"id":"a"}]}""")
        assertEquals("nothing fits the filter: all of them, sorted", listOf("a", "b"), (api.models(openai(), key, Purpose.SPEECH) as ApiResult.Ok).value)
    }

    @Test fun theModelListOfElevenLabsKeepsTheModelsThatSpeak() {
        fake.json("""[{"model_id":"eleven_multilingual_v2","can_do_text_to_speech":true},{"model_id":"scribe","can_do_text_to_speech":false}]""")
        assertEquals(listOf("eleven_multilingual_v2"), (api.models(eleven, key, Purpose.SPEECH) as ApiResult.Ok).value); assertEquals(key, fake.seen.single().headers["xi-api-key"])
    }

    @Test fun theVoicesOfElevenLabs() {
        fake.json("""{"voices":[{"voice_id":"v1","name":"Rachel"},{"voice_id":"v2","name":"Adam"}]}""")
        assertEquals(listOf(VoiceInfo("v1", "Rachel"), VoiceInfo("v2", "Adam")), (api.voices(eleven, key) as ApiResult.Ok).value); assertEquals("/v1/voices", fake.seen.single().path)
        assertTrue("the OpenAI scheme has no list of voices", api.voices(openai(), key) is ApiResult.Fail)
    }
}
