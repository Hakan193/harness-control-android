package io.harnesscontrol.app.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener

/** What the device can do without network: only ask what the documentation says can be asked. */
enum class OfflineSupport { UNKNOWABLE_OLD_ANDROID, ON_DEVICE, NOT_AVAILABLE }

/**
 * Before Android 12 (API 31) there is no way to ask for an on-device recognizer; the offline wish (EXTRA_PREFER_OFFLINE) is only a request the recognizer may ignore.
 * From API 31, SpeechRecognizer.isOnDeviceRecognitionAvailable tells it.
 */
fun offlineSupport(sdk: Int, onDeviceAvailable: Boolean): OfflineSupport = when {
    sdk < 31 -> OfflineSupport.UNKNOWABLE_OLD_ANDROID
    onDeviceAvailable -> OfflineSupport.ON_DEVICE
    else -> OfflineSupport.NOT_AVAILABLE
}

/** The system recognizer. Every method has to run on the main thread (the documentation says so); every round gets a fresh recognizer, so none is ever busy. */
class AndroidRecognizer(private val ctx: Context, private val sink: Sink) : Recognizer {
    interface Sink { fun onPartial(text: String); fun onResult(text: String); fun onError(e: VoiceError) }

    private var sr: SpeechRecognizer? = null

    fun available(): Boolean = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun offlineSupport(): OfflineSupport = offlineSupport(Build.VERSION.SDK_INT, Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx))

    override fun start(lang: VoiceLang, offline: Boolean) {
        destroy()
        val onDevice = offline && offlineSupport() == OfflineSupport.ON_DEVICE
        val r = try { if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx) } catch (_: Exception) { sink.onError(VoiceError.OTHER); return }
        sr = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) { if (sr === r) sink.onError(mapRecognizerError(error)) }
            override fun onResults(results: Bundle?) { if (sr === r) sink.onResult(first(results)) }
            override fun onPartialResults(partial: Bundle?) { if (sr === r) first(partial).let { if (it.isNotEmpty()) sink.onPartial(it) } }
            private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        })
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.tag)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offline),
        )
    }

    override fun stop() { sr?.stopListening() }

    override fun cancel() { destroy() }

    fun destroy() { sr?.let { it.cancel(); it.destroy() }; sr = null }
}

/** The system speech engine. Its callbacks come on its own thread; they are handed to the main thread before they reach the [Reader]. */
class SystemSpeaker(private val ctx: Context, private val sink: Sink, private val chosenVoice: (VoiceLang) -> String? = { null }, private val rate: () -> Float = { SpeechRate.DEFAULT }) : Speaker {
    interface Sink { fun onDone(utteranceId: String); fun onError(utteranceId: String, e: VoiceError) }

    private val main = Handler(Looper.getMainLooper())
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var focus: AudioFocusRequest? = null
    private var ready = false
    private var failed = false
    private var waiting: Triple<String, String, VoiceLang>? = null
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(ctx) { status ->
            main.post {
                if (status == TextToSpeech.SUCCESS) { ready = true; tts?.setAudioAttributes(attrs); waiting?.let { speak(it.first, it.second, it.third) } }
                else { failed = true; waiting?.let { sink.onError(it.first, VoiceError.SPEECH_ENGINE) } }
                waiting = null
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { utteranceId?.let { main.post { sink.onDone(it) } } }
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { utteranceId?.let { main.post { sink.onError(it, VoiceError.SPEECH_ENGINE) } } }
            override fun onError(utteranceId: String?, errorCode: Int) { utteranceId?.let { main.post { sink.onError(it, VoiceError.SPEECH_ENGINE) } } }
        })
    }

    override fun speak(utteranceId: String, text: String, lang: VoiceLang) {
        val t = tts
        if (failed || t == null) { main.post { sink.onError(utteranceId, VoiceError.SPEECH_ENGINE) }; return }
        if (!ready) { waiting = Triple(utteranceId, text, lang); return }
        val r = t.setLanguage(lang.locale)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) { main.post { sink.onError(utteranceId, VoiceError.LANGUAGE_MISSING) }; return }
        pickedVoice(t, lang)?.let { t.voice = it }
        t.setSpeechRate(rate())
        getFocus()
        if (t.speak(text.take(TextToSpeech.getMaxSpeechInputLength()), TextToSpeech.QUEUE_FLUSH, null, utteranceId) != TextToSpeech.SUCCESS) main.post { sink.onError(utteranceId, VoiceError.SPEECH_ENGINE) }
    }

    /** the engine would speak with its first voice of the language; the best one (or the one the user chose) is taken instead. */
    private fun pickedVoice(t: TextToSpeech, lang: VoiceLang): android.speech.tts.Voice? = try {
        val all = t.voices.orEmpty()
        pickVoice(all.map { it.toInfo() }, lang, isOnline(ctx), chosenVoice(lang))?.let { p -> all.firstOrNull { it.name == p.name } }
    } catch (_: Exception) { null }

    override fun stop() { waiting = null; tts?.stop(); dropFocus() }

    fun shutdown() { waiting = null; tts?.stop(); tts?.shutdown(); tts = null; dropFocus() }

    private fun getFocus() {
        if (focus != null) return
        val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
        if (audio.requestAudioFocus(f) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = f
    }

    private fun dropFocus() { focus?.let { audio.abandonAudioFocusRequest(it) }; focus = null }
}

/** The voice as the choice sees it. */
fun android.speech.tts.Voice.toInfo() = TtsVoice(name, locale.toLanguageTag(), quality, isNetworkConnectionRequired, TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features.orEmpty())

/** Does the phone have a connection to the internet now (a wish of the voice choice only: network voices are used when it is). */
fun isOnline(ctx: Context): Boolean = try {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
    cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
} catch (_: Exception) { false }
