package io.harnesscontrol.app.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Dictation through a provider (see [CloudCore] for the rules): records from the microphone, cuts at pauses, uploads each utterance as a WAV file.
 * Main thread only; the recording and the uploads run on their own threads and report back to the main thread. [setup] gives the profile and its key
 * at the start of a dictation. [onRecord] may configure the microphone before it starts (the automatic mode attaches an echo canceler there).
 */
class CloudRecognizer(
    private val ctx: Context, sink: AndroidRecognizer.Sink, private val api: ProviderApi,
    private val setup: () -> Pair<Profile, String?>?, private val onRecord: (AudioRecord) -> Unit = {},
) : Recognizer {
    private val main = Handler(Looper.getMainLooper())
    private val uploads = Executors.newSingleThreadExecutor()
    private var lang = VoiceLang.DE
    private var cfg: Pair<Profile, String?>? = null
    private var reader = 0

    private val core: CloudCore = CloudCore(sink) { run, pcm ->
        val c = cfg; val l = lang
        if (c == null) main.post { core.uploaded(run, ApiResult.Fail(VoiceError.OTHER)) }
        else uploads.execute { val r = api.transcribe(c.first, c.second, wavOf(pcm), l); main.post { core.uploaded(run, r) } }
    }

    override fun start(lang: VoiceLang, offline: Boolean) {
        if (core.capturing) return
        this.lang = lang; cfg = setup()
        core.start()
        val me = ++reader
        val n = SAMPLE_RATE * Utterances.FRAME_MS / 1000
        val rec = try {
            val size = maxOf(AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), n * 2 * 8)
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
        } catch (_: Exception) { null }
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { rec?.release(); main.post { core.fail(VoiceError.AUDIO) }; return } // reported after this call: the caller counts the round as open first
        onRecord(rec)
        Thread({
            try {
                rec.startRecording()
                while (core.capturing && reader == me) {
                    val f = ShortArray(n); var got = 0
                    while (got < n) { val r = rec.read(f, got, n - got); if (r < 0) { main.post { if (reader == me) core.fail(VoiceError.AUDIO) }; return@Thread }; got += r }
                    main.post { if (reader == me) core.frame(f) }
                }
            } finally { try { rec.stop() } catch (_: IllegalStateException) { }; rec.release() }
        }, "hc-cloud-mic").start()
    }

    override fun stop() = core.stop()
    override fun cancel() { reader++; core.cancel() }
    fun destroy() { cancel(); uploads.shutdownNow() }
}
