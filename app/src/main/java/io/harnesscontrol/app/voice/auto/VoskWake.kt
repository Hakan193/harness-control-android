package io.harnesscontrol.app.voice.auto

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.audiofx.AcousticEchoCanceler
import android.os.Handler
import android.os.Looper
import io.harnesscontrol.app.voice.AndroidRecognizer
import io.harnesscontrol.app.voice.VoiceError
import io.harnesscontrol.app.voice.VoiceLang
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer as VoskRecognizer

/**
 * The offline wake word: Vosk (Apache-2.0) with a grammar of two or three words, on the microphone of the phone. No sound leaves the phone; there is no network use at all
 * while listening. It reports a heard word to the [sink] as a result, once, then stops; the automatic mode starts it again when it needs it.
 * The sound is only read into memory for Vosk and thrown away; nothing is written to disk (RulesTest checks that this file has no file output).
 * [echoCancel]: attach the system echo canceller to the recording (off by default; works differently from car to car).
 */
class VoskWake(private val models: WakeModels, private val sink: AndroidRecognizer.Sink, private val echoCancel: () -> Boolean = { false }) : WordSpotter {
    private val main = Handler(Looper.getMainLooper())
    private var words = listOf("start", "stopp")
    @Volatile private var run: Any? = null
    private var thread: Thread? = null
    private var model: Model? = null
    private var modelLang: VoiceLang? = null

    override fun setWords(words: List<String>) { this.words = words }

    @SuppressLint("MissingPermission") // the permission is asked for before the automatic mode starts; a refusal comes back as an error from AudioRecord below
    override fun start(lang: VoiceLang, offline: Boolean) {
        cancel()
        val dir = models.dir(lang)
        if (dir == null) { main.post { sink.onError(VoiceError.LANGUAGE_MISSING) }; return }
        val token = Any(); run = token
        val ws = words; val aec = echoCancel()
        thread = Thread {
            var rec: AudioRecord? = null; var canceller: AcousticEchoCanceler? = null; var vosk: VoskRecognizer? = null
            try {
                if (modelLang != lang || model == null) { model?.close(); LibVosk.setLogLevel(LogLevel.WARNINGS); model = Model(dir.absolutePath); modelLang = lang }
                vosk = VoskRecognizer(model, RATE.toFloat(), wakeGrammar(ws))
                val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                rec = AudioRecord(AUDIO_SOURCE_VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE))
                if (rec.state != AudioRecord.STATE_INITIALIZED) { post(token) { sink.onError(VoiceError.AUDIO) }; return@Thread }
                if (aec && AcousticEchoCanceler.isAvailable()) canceller = AcousticEchoCanceler.create(rec.audioSessionId)?.also { it.enabled = true }
                rec.startRecording()
                val buf = ShortArray(RATE / 5)
                while (run === token) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n < 0) { post(token) { sink.onError(VoiceError.AUDIO) }; return@Thread }
                    if (n == 0 || !vosk.acceptWaveForm(buf, n)) continue
                    val hit = spotted(voskText(vosk.result), ws)
                    if (hit != null) { runCatching { rec.stop() }; rec.release(); post(token) { sink.onResult(hit) }; return@Thread } // the microphone is free before the next recognizer asks for it
                }
            } catch (_: Throwable) { post(token) { sink.onError(VoiceError.OTHER) } }
            finally { runCatching { rec?.stop() }; rec?.release(); canceller?.release(); vosk?.close() }
        }.apply { name = "hc-wake"; isDaemon = true; start() }
    }

    /** Only reports if this run is still the current one (a cancelled run says nothing). */
    private fun post(token: Any, f: () -> Unit) { main.post { if (run === token) { run = null; f() } } }

    override fun stop() = cancel()

    /** Ends the recording and waits (at most half a second, one read is 200 ms) until the microphone is really free: the next recognizer opens it at once. */
    override fun cancel() { run = null; thread?.takeIf { it !== Thread.currentThread() }?.join(500); thread = null }

    fun release() { cancel(); model?.close(); model = null }

    private companion object { const val RATE = 16_000; const val AUDIO_SOURCE_VOICE_RECOGNITION = 6 }
}
