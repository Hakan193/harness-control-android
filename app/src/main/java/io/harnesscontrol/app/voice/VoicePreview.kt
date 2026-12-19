package io.harnesscontrol.app.voice

import android.content.Context
import android.speech.tts.TextToSpeech

/** its own speech engine for the voice choice: lists the voices of the phone's engine and plays a sample with one of them. [onReady] runs on the main thread once the engine is up (null list: it did not start). */
class VoiceLister(ctx: Context, private val onReady: (List<android.speech.tts.Voice>?) -> Unit) {
    private var tts: TextToSpeech? = null
    private val app = ctx.applicationContext

    init {
        tts = TextToSpeech(app) { status ->
            val list = if (status == TextToSpeech.SUCCESS) try { tts?.voices?.toList() } catch (_: Exception) { null } else null
            android.os.Handler(android.os.Looper.getMainLooper()).post { onReady(list) }
        }
    }

    /** Plays [text] with the voice named [name]; "" = the voice the app would pick by itself for [lang]. */
    fun play(name: String, text: String, lang: VoiceLang) {
        val t = tts ?: return
        try {
            t.setLanguage(lang.locale)
            val all = t.voices.orEmpty()
            val v = if (name.isEmpty()) pickVoice(all.map { it.toInfo() }, lang, isOnline(app), null)?.let { p -> all.firstOrNull { it.name == p.name } } else all.firstOrNull { it.name == name }
            v?.let { t.voice = it }
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "hc-sample")
        } catch (_: Exception) { }
    }

    fun shutdown() { tts?.stop(); tts?.shutdown(); tts = null }
}
