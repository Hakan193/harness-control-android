package io.harnesscontrol.app.chat

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/*
 * 0.9.5 repeat memory, app side (PROTOKOLL.md 4a). A send whose answer got lost is sent again with the SAME id: the service then answers with the first answer and delivers nothing twice.
 * The app sends two things for that: a device id (`dev`, once per installation) and an id per send (`id` of a message, `cid` of an upload). Only a service that says `cid` in `caps` of
 * `hello` is relied on; for an older one nothing is repeated by itself and the question "maybe it arrived" stays.
 */

/**
 * The device id: random bytes, made once per installation and kept in a file of the app's own folder. It says nothing about the phone or the person (no name, no serial number, no
 * address), is never logged and is not part of the backup of the app (the file is not in the history folder the backup reads; the system backup is off).
 */
object DeviceId {
    /** What the service accepts for `dev` and `cid` (PROTOKOLL.md 4a). */
    val FORMAT = Regex("[A-Za-z0-9_-]{1,64}")

    private val rng = SecureRandom()
    private fun bytes(): ByteArray = ByteArray(16).also { rng.nextBytes(it) }

    fun create(random: () -> ByteArray = ::bytes): String = random().joinToString("") { "%02x".format(it) }

    /** The id kept in [file]; a missing, empty or damaged file gets a new one. A file that cannot be written still gives an id (for this run): sending never fails because of it. */
    fun load(file: File, random: () -> ByteArray = ::bytes): String {
        runCatching { file.readText().trim() }.getOrNull()?.takeIf { FORMAT.matches(it) }?.let { return it }
        val id = create(random)
        runCatching { file.parentFile?.mkdirs(); file.writeText(id) }
        return id
    }
}

/** The ids of single sends. */
object Cids {
    /** For a send of the chat: new for every send, so that the same text sent twice on purpose arrives twice. */
    fun fresh(): String = "a" + DeviceId.create().take(14)

    /** One id per run of a share. */
    fun run(): String = DeviceId.create()

    /** The id of one thing of a share to one chat: the same for every try, another for another chat, thing or run. */
    fun forItem(run: String, target: String, item: String): String =
        MessageDigest.getInstance("SHA-256").digest("$run|$target|$item".toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
}

/** What the service says it can (`caps` in `hello`). */
object KanalCaps {
    const val CID = "cid"

    /** The abilities, empty for a service that names none (an older one), null if there was no answer to read. */
    fun parse(hello: JSONObject?): Set<String>? = hello?.let { h -> h.optJSONArray("caps")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet() }
}

/** What one try came to, for [RepeatPolicy]: done (with whatever answer), the answer was lost, or the service says the first try of this id is still running. */
enum class Attempt { FINAL, LOST, BUSY }

/**
 * When and how often a send is tried again by itself: [delaysMs] are the waits before the 1st, 2nd ... repeat (growing, so at most as many repeats as there are waits).
 * A lost answer is only repeated when the service can tell a repeat; an answer "still running" is asked again whatever it said (it knows the id). The wait goes in slices of [SLICE_MS],
 * so a cancel by the user is seen at once; once cancelled nothing more is sent.
 */
class RepeatPolicy(val delaysMs: List<Long> = listOf(1_000, 2_000, 4_000, 8_000, 15_000), val sleep: (Long) -> Unit = { Thread.sleep(it) }) {
    /** [capable]: does the service know repeats (true / false / null = not known yet: wait and look again, send nothing meanwhile). Returns the answer of the last try. */
    fun <R> run(kind: (R) -> Attempt, capable: () -> Boolean?, cancelled: () -> Boolean, attempt: () -> R): R {
        var r = attempt()
        var done = 0
        while (true) {
            val k = kind(r)
            if (k == Attempt.FINAL || done >= delaysMs.size || cancelled()) return r
            val can = if (k == Attempt.LOST) capable() else true
            if (can == false) return r
            wait(delaysMs[done++], cancelled)
            if (cancelled()) return r
            if (can == true) r = attempt()
        }
    }

    private fun wait(ms: Long, cancelled: () -> Boolean) {
        var left = ms
        while (left > 0 && !cancelled()) { val s = minOf(left, SLICE_MS); sleep(s); left -= s }
    }

    companion object {
        const val SLICE_MS = 250L

        /** The wait of the resumable upload before its n-th own try (1, 2, 4, 8, 8 ... seconds). */
        fun growing(n: Int): Long = minOf(1000L shl (n - 1).coerceAtMost(3), 8000L)
    }
}
