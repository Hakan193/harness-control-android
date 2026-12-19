package io.harnesscontrol.app.voice

import android.os.Handler
import android.os.Looper

/**
 * Stand-ins for a recognizer and a voice, for tests and for debug builds on a machine without a microphone (the emulator): they play a fixed script on a timer.
 * They are only ever put in place by a debug build (see the "hc_demo_voice" extra of MainActivity).
 */
class DemoRecognizer(private val script: List<String>, private val sink: AndroidRecognizer.Sink, private val stepMs: Long = 600) : Recognizer {
    private val main = Handler(Looper.getMainLooper())
    private var round = 0
    private var run = 0
    private var open = false
    private var talking = false

    override fun start(lang: VoiceLang, offline: Boolean) {
        val me = ++run
        open = true
        if (script.isEmpty()) { // the stand-in only hears what is handed to say(); after a while of nothing a round ends, as the real one does
            main.postDelayed({ if (run == me && !talking) { open = false; sink.onError(VoiceError.NOTHING_HEARD) } }, SILENT_ROUND_MS)
            return
        }
        val words = script[round % script.size].split(" ")
        round++
        for (i in words.indices) main.postDelayed({ if (run == me) sink.onPartial(words.take(i + 1).joinToString(" ")) }, stepMs * (i + 1))
        main.postDelayed({ if (run == me) sink.onResult(words.joinToString(" ")) }, stepMs * (words.size + 1))
    }

    /** The user says [text] now: it is heard only if a round is open (the microphone is on). */
    fun say(text: String) {
        if (!open) return
        val me = run
        val words = text.split(" ").filter { it.isNotEmpty() }
        talking = true
        for (i in words.indices) main.postDelayed({ if (run == me) sink.onPartial(words.take(i + 1).joinToString(" ")) }, stepMs / 2 * (i + 1))
        main.postDelayed({ talking = false; if (run == me) { open = false; sink.onResult(words.joinToString(" ")) } }, stepMs / 2 * (words.size + 1))
    }

    override fun stop() { val me = run; main.postDelayed({ if (run == me) { open = false; sink.onResult("") } }, 200) }

    override fun cancel() { run++; open = false; talking = false }

    private companion object { const val SILENT_ROUND_MS = 4_000L }
}

/** A voice that "speaks" by waiting as long as the text takes, then reports done. */
class DemoSpeaker(private val sink: SystemSpeaker.Sink, private val msPerChar: Long = 140) : Speaker {
    private val main = Handler(Looper.getMainLooper())
    private var run = 0

    override fun speak(utteranceId: String, text: String, lang: VoiceLang) {
        val me = ++run
        main.postDelayed({ if (run == me) sink.onDone(utteranceId) }, 300 + msPerChar * text.length)
    }

    override fun stop() { run++ }
}
