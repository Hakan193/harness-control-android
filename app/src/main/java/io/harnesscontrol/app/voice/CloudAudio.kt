package io.harnesscontrol.app.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** 16 kHz, mono, 16 bit: what the speech services take, and small enough (about 2 MB a minute) for the 25 MB limit. */
const val SAMPLE_RATE = 16_000

fun wavOf(pcm: ShortArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
    val data = pcm.size * 2
    val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
    b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
    b.put("data".toByteArray()).putInt(data)
    for (s in pcm) b.putShort(s)
    return b.array()
}

/**
 * Cuts the stream of microphone frames into utterances at pauses, for providers that take a whole recording. Fed with frames of [FRAME_MS] ms.
 * It keeps a little before the first loud frame (so no first word is clipped), ends an utterance after [END_SILENCE_MS] of quiet, and gives up
 * after [NO_SPEECH_MS] without speech. "Loud" is relative to the room: the noise floor is followed (quiet frames raise it slowly, a quieter one sets it at once).
 */
class Utterances {
    sealed class Event {
        class Utterance(val pcm: ShortArray) : Event()
        object NothingHeard : Event()
    }

    private val preRoll = ArrayDeque<ShortArray>()
    private var current: ArrayList<ShortArray>? = null
    private var floor = START_FLOOR
    private var loudFrames = 0
    private var quietRun = 0
    private var idle = 0

    fun feed(frame: ShortArray): Event? {
        var sum = 0.0
        for (s in frame) sum += s.toDouble() * s
        val rms = if (frame.isEmpty()) 0.0 else sqrt(sum / frame.size)
        val loud = rms > maxOf(floor * 3, MIN_LEVEL)
        if (rms < floor) floor = maxOf(rms, 1.0) else if (rms < NOISE_CAP) floor += (rms - floor) * 0.02
        val cur = current
        if (cur == null) {
            if (loud) { current = ArrayList(preRoll).also { it.add(frame) }; preRoll.clear(); loudFrames = 1; quietRun = 0; return null }
            preRoll.addLast(frame); if (preRoll.size > PRE_ROLL) preRoll.removeFirst()
            if (++idle >= NO_SPEECH_MS / FRAME_MS) { idle = 0; return Event.NothingHeard }
            return null
        }
        cur.add(frame)
        if (loud) { loudFrames++; quietRun = 0 } else quietRun++
        if (quietRun >= END_SILENCE_MS / FRAME_MS || cur.size >= MAX_UTTERANCE_MS / FRAME_MS) {
            val pcm = take()
            return if (pcm != null) Event.Utterance(pcm) else null
        }
        return null
    }

    /** The utterance so far (when the user stops), or null if there was no speech. */
    fun flush(): ShortArray? = take()

    private fun take(): ShortArray? {
        val cur = current ?: return null
        val real = loudFrames >= MIN_SPEECH
        current = null; loudFrames = 0; quietRun = 0; idle = 0; preRoll.clear()
        if (!real) return null
        val out = ShortArray(cur.sumOf { it.size }); var at = 0
        for (f in cur) { f.copyInto(out, at); at += f.size }
        return out
    }

    companion object {
        const val FRAME_MS = 50; const val END_SILENCE_MS = 900; const val NO_SPEECH_MS = 6_000; const val MAX_UTTERANCE_MS = 60_000
        private const val PRE_ROLL = 6; private const val MIN_SPEECH = 3
        private const val START_FLOOR = 100.0; private const val MIN_LEVEL = 250.0; private const val NOISE_CAP = 1_000.0
    }
}

/**
 * One dictation with a provider that takes whole recordings, as a machine without Android in it: frames come in through [frame], recorded utterances
 * go out through [upload] (the answer comes back through [uploaded], on the same thread), text and errors go to [sink] like the system recognizer's.
 * The microphone stays open from [start] until a pause with no speech, [stop], [cancel] or an error; the upload of one utterance runs while the next is
 * recorded, so no word is lost between two rounds. After [stop] everything still on its way is delivered as one text.
 */
class CloudCore(private val sink: AndroidRecognizer.Sink, private val upload: (run: Int, pcm: ShortArray) -> Unit) {
    @Volatile var capturing = false; private set
    var run = 0; private set
    private var utt = Utterances()
    private var pending = 0
    private var stopping = false
    private var silent = false
    private val collected = ArrayList<String>()
    private var failure: VoiceError? = null

    /** A call while the microphone is open changes nothing: the dictation asks for its next round after every result. */
    fun start() {
        if (capturing) return
        if (stopping) cancel()
        run++; utt = Utterances(); pending = 0; silent = false; collected.clear(); failure = null; capturing = true
    }

    fun frame(f: ShortArray) {
        if (!capturing) return
        when (val e = utt.feed(f)) {
            is Utterances.Event.Utterance -> submit(e.pcm)
            Utterances.Event.NothingHeard -> { silent = true; settle() }
            null -> Unit
        }
    }

    /** The user stops: what was said last is sent too; the answer comes once all is understood. */
    fun stop() {
        if (!capturing) { sink.onResult(""); return }
        capturing = false; stopping = true
        utt.flush()?.let { submit(it) }
        if (pending == 0) finishStop()
    }

    /** The microphone broke: the round ends with this error. */
    fun fail(e: VoiceError) { if (!capturing && !stopping) return; cancel(); sink.onError(e) }

    fun cancel() { run++; capturing = false; stopping = false; silent = false; pending = 0; collected.clear(); failure = null }

    /** [run] is the number handed to [upload]; an answer of an earlier run (cancelled meanwhile) is dropped. */
    fun uploaded(run: Int, r: ApiResult<String>) {
        if (run != this.run || pending == 0) return
        pending--
        if (stopping) {
            when (r) { is ApiResult.Ok -> if (r.value.isNotBlank()) collected += r.value; is ApiResult.Fail -> failure = r.error }
            if (pending == 0) finishStop()
            return
        }
        when (r) {
            is ApiResult.Ok -> sink.onResult(r.value)
            is ApiResult.Fail -> { capturing = false; silent = false; sink.onError(r.error); return }
        }
        settle()
    }

    private fun submit(pcm: ShortArray) { pending++; upload(run, pcm) }

    /** A long silence ends the round, but only after the answers on their way have been delivered. */
    private fun settle() { if (silent && pending == 0 && capturing) { silent = false; capturing = false; sink.onError(VoiceError.NOTHING_HEARD) } }

    private fun finishStop() {
        stopping = false
        val text = collected.joinToString(" ").trim(); val f = failure
        collected.clear(); failure = null
        if (text.isEmpty() && f != null) sink.onError(f) else sink.onResult(text)
    }
}
