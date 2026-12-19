package io.harnesscontrol.app.voice

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

sealed class ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>()
    data class Fail(val error: VoiceError, val detail: String = "") : ApiResult<Nothing>()
}

data class VoiceInfo(val id: String, val name: String)

/**
 * The calls to a provider, blocking: call them off the main thread. Two schemes: the OpenAI one (`/audio/transcriptions`, `/audio/speech`, `/models`,
 * bearer key; Groq, OpenAI and servers of your own speak it) and the ElevenLabs one (`/text-to-speech/<voice>`, `xi-api-key`). The key goes only into
 * the request header, never into the address; a redirect is not followed, so the key is never handed to another server.
 */
class ProviderApi(private val timeoutMs: Int = 30_000) {
    private class Raw(val status: Int, val body: ByteArray)

    fun transcribe(p: Profile, key: String?, wav: ByteArray, lang: VoiceLang): ApiResult<String> {
        if (wav.size > MAX_UPLOAD) return ApiResult.Fail(VoiceError.TOO_LONG)
        val base = base(p) ?: return ApiResult.Fail(VoiceError.OTHER, "address")
        val boundary = "----hc" + UUID.randomUUID().toString().replace("-", "")
        val out = ByteArrayOutputStream(wav.size + 600)
        fun field(name: String, value: String) { out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray()) }
        field("model", p.model); field("language", lang.tag.substringBefore('-')); field("response_format", "json")
        out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\nContent-Type: audio/wav\r\n\r\n".toByteArray()); out.write(wav)
        out.write("\r\n--$boundary--\r\n".toByteArray())
        return call("POST", "$base/audio/transcriptions", auth(p, key), "multipart/form-data; boundary=$boundary", out.toByteArray(), key) { b ->
            try { JSONObject(String(b, Charsets.UTF_8)).getString("text").trim() } catch (_: Exception) { null }
        }
    }

    fun speak(p: Profile, key: String?, text: String): ApiResult<ByteArray> {
        val base = base(p) ?: return ApiResult.Fail(VoiceError.OTHER, "address")
        val json: String; val url: String
        if (p.type == ProviderType.ELEVENLABS) {
            if (p.voice.isBlank()) return ApiResult.Fail(VoiceError.SERVICE, "voice")
            url = "$base/text-to-speech/" + URLEncoder.encode(p.voice, "UTF-8") + "?output_format=mp3_44100_128"
            json = JSONObject().put("text", text).put("model_id", p.model).toString()
        } else {
            url = "$base/audio/speech"
            json = JSONObject().put("model", p.model).put("input", text).apply { if (p.voice.isNotBlank()) put("voice", p.voice) }.put("response_format", "mp3").toString()
        }
        return call("POST", url, auth(p, key), "application/json", json.toByteArray(Charsets.UTF_8), key) { b -> b.takeIf { it.isNotEmpty() } }
    }

    fun models(p: Profile, key: String?, purpose: Purpose): ApiResult<List<String>> {
        val base = base(p) ?: return ApiResult.Fail(VoiceError.OTHER, "address")
        return call("GET", "$base/models", auth(p, key), null, null, key) { b ->
            try {
                val text = String(b, Charsets.UTF_8)
                val all: List<String>; val fits: List<String>
                if (p.type == ProviderType.ELEVENLABS) {
                    val a = JSONArray(text); val os = (0 until a.length()).map { a.getJSONObject(it) }
                    all = os.map { it.getString("model_id") }; fits = os.filter { it.optBoolean("can_do_text_to_speech") }.map { it.getString("model_id") }
                } else {
                    val a = JSONObject(text).getJSONArray("data"); all = (0 until a.length()).map { a.getJSONObject(it).getString("id") }
                    fits = all.filter { id -> val l = id.lowercase(); if (purpose == Purpose.DICTATION) "whisper" in l || "transcribe" in l else "tts" in l || "speech" in l }
                }
                fits.ifEmpty { all }.sorted()
            } catch (_: Exception) { null }
        }
    }

    /** The voices of an account; only ElevenLabs has such a list (the OpenAI scheme names its voices in its documentation). */
    fun voices(p: Profile, key: String?): ApiResult<List<VoiceInfo>> {
        if (p.type != ProviderType.ELEVENLABS) return ApiResult.Fail(VoiceError.OTHER, "no list")
        val base = base(p) ?: return ApiResult.Fail(VoiceError.OTHER, "address")
        return call("GET", "$base/voices", auth(p, key), null, null, key) { b ->
            try { val a = JSONObject(String(b, Charsets.UTF_8)).getJSONArray("voices"); (0 until a.length()).map { a.getJSONObject(it).let { v -> VoiceInfo(v.getString("voice_id"), v.optString("name", v.getString("voice_id"))) } } } catch (_: Exception) { null }
        }
    }

    private fun base(p: Profile): String? = if (checkBaseUrl(p.baseUrl) == UrlCheck.OK) p.baseUrl.trim().trimEnd('/') else null

    private fun auth(p: Profile, key: String?): Map<String, String> = when {
        key.isNullOrBlank() -> emptyMap()
        p.type == ProviderType.ELEVENLABS -> mapOf("xi-api-key" to key)
        else -> mapOf("Authorization" to "Bearer $key")
    }

    private fun <T> call(method: String, url: String, headers: Map<String, String>, contentType: String?, body: ByteArray?, key: String?, parse: (ByteArray) -> T?): ApiResult<T> {
        val raw = try { send(method, url, headers, contentType, body) } catch (_: IOException) { return ApiResult.Fail(VoiceError.NETWORK) }
        if (raw.status !in 200..299) return fail(raw, key)
        val v = parse(raw.body) ?: return ApiResult.Fail(VoiceError.SERVICE, "answer")
        return ApiResult.Ok(v)
    }

    private fun send(method: String, url: String, headers: Map<String, String>, contentType: String?, body: ByteArray?): Raw {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs; c.instanceFollowRedirects = false
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) { c.doOutput = true; c.setFixedLengthStreamingMode(body.size); contentType?.let { c.setRequestProperty("Content-Type", it) }; c.outputStream.use { it.write(body) } }
            val status = c.responseCode
            val stream = if (status >= 400) c.errorStream else c.inputStream
            return Raw(status, stream?.use { readLimited(it) } ?: ByteArray(0))
        } finally { c.disconnect() }
    }

    /** InputStream.readNBytes only exists from Android 13; the app runs from Android 8. */
    private fun readLimited(i: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream(); val buf = ByteArray(8192)
        while (out.size() < MAX_REPLY) { val n = i.read(buf); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    private fun fail(r: Raw, key: String?): ApiResult.Fail = when (r.status) {
        401, 403 -> ApiResult.Fail(VoiceError.KEY_REJECTED)
        413 -> ApiResult.Fail(VoiceError.TOO_LONG)
        429 -> ApiResult.Fail(VoiceError.BUSY)
        else -> ApiResult.Fail(VoiceError.SERVICE, message(r, key))
    }

    /** What the provider says is wrong, short, and without the key if it should repeat it. */
    private fun message(r: Raw, key: String?): String {
        val text = String(r.body, Charsets.UTF_8)
        val m = try {
            val j = JSONObject(text); val e = j.opt("error") ?: j.opt("detail")
            when (e) { is JSONObject -> e.optString("message"); is String -> e; else -> "" }
        } catch (_: Exception) { "" }
        val out = m.ifBlank { "HTTP ${r.status}" }.take(200)
        return if (!key.isNullOrBlank()) out.replace(key, "***") else out
    }

    private companion object { const val MAX_UPLOAD = 24 * 1024 * 1024; const val MAX_REPLY = 32 * 1024 * 1024 }
}
