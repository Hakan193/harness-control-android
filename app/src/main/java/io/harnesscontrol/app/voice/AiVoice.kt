package io.harnesscontrol.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

/**
 * A voice from a provider (OpenAI scheme or ElevenLabs): every sentence is fetched as an MP3, played with the [MediaPlayer], and the file is deleted at once.
 * While a sentence plays, the [Reader] asks to [prefetch] the next one, so there is hardly a gap. Main thread only. [setup] gives the profile and its key.
 */
class AiSpeaker(private val ctx: Context, private val sink: SystemSpeaker.Sink, private val api: ProviderApi, private val setup: () -> Pair<Profile, String?>?, private val rate: () -> Float = { SpeechRate.DEFAULT }) : Speaker {
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(2)
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val dir = File(ctx.cacheDir, "hc-voice").also { d -> d.listFiles()?.forEach { it.delete() }; d.mkdirs() } // left over from a crash
    private val fetches = HashMap<String, CompletableFuture<ApiResult<ByteArray>>>()
    private var player: MediaPlayer? = null
    private var file: File? = null
    private var focus: AudioFocusRequest? = null
    private var run = 0

    private fun fetch(text: String): CompletableFuture<ApiResult<ByteArray>> {
        val c = setup() ?: return CompletableFuture.completedFuture(ApiResult.Fail(VoiceError.NOT_CONNECTED))
        return CompletableFuture.supplyAsync({ api.speak(c.first, c.second, text) }, pool)
    }

    override fun prefetch(text: String, lang: VoiceLang) { if (text !in fetches && fetches.size < 3) fetches[text] = fetch(text) }

    override fun speak(utteranceId: String, text: String, lang: VoiceLang) {
        stopPlayer(); val me = ++run
        val f = fetches.remove(text) ?: fetch(text)
        fetches.clear()
        getFocus()
        f.thenAccept { r -> main.post { if (run == me) play(utteranceId, r) } }
    }

    private fun play(id: String, r: ApiResult<ByteArray>) {
        if (r is ApiResult.Fail) { dropFocus(); sink.onError(id, r.error); return }
        try {
            val out = File(dir, "v$run.mp3").also { it.writeBytes((r as ApiResult.Ok).value) }; file = out
            val mp = MediaPlayer().also { player = it }
            mp.setAudioAttributes(attrs); mp.setDataSource(out.path)
            mp.setOnCompletionListener { stopPlayer(); sink.onDone(id) }
            mp.setOnErrorListener { _, _, _ -> stopPlayer(); sink.onError(id, VoiceError.SPEECH_ENGINE); true }
            mp.prepare(); mp.start()
            if (rate() != SpeechRate.DEFAULT) mp.playbackParams = mp.playbackParams.setSpeed(rate()) // after start(), a set speed must not start a paused player
        } catch (_: Exception) { stopPlayer(); sink.onError(id, VoiceError.SPEECH_ENGINE) }
    }

    override fun stop() { run++; fetches.clear(); stopPlayer(); dropFocus() }

    private fun stopPlayer() { player?.let { try { it.stop() } catch (_: IllegalStateException) { }; it.release() }; player = null; file?.delete(); file = null }

    fun shutdown() { stop(); pool.shutdownNow() }

    private fun getFocus() {
        if (focus != null) return
        val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
        if (audio.requestAudioFocus(f) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = f
    }

    private fun dropFocus() { focus?.let { audio.abandonAudioFocusRequest(it) }; focus = null }
}
