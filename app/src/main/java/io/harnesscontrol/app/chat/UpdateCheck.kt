package io.harnesscontrol.app.chat

import org.json.JSONObject
import java.io.File
import java.io.IOException

/** What the own service offers (`update` in GET /v1/hello, PROTOKOLL.md 7k): the newest app file of its update folder. */
class UpdateOffer(val version: String, val size: Long, val sha256: String) {
    companion object {
        /** The service offers nothing bigger (its own limit is the same); a bigger or empty size in the answer is no offer. */
        const val MAX_BYTES = 256L * 1024 * 1024

        /** The offer in the answer of hello, or null: none, or one that is not well formed (version, size, 64 hex characters). */
        fun from(hello: JSONObject?): UpdateOffer? {
            val u = hello?.optJSONObject("update") ?: return null
            val version = u.optString("version").takeIf { UpdateCheck.parse(it, strict = true) != null } ?: return null
            val size = u.optLong("size", 0).takeIf { it in 1..MAX_BYTES } ?: return null
            val sha = u.optString("sha256").takeIf { HEX64.matches(it) } ?: return null
            return UpdateOffer(version, size, sha)
        }
        private val HEX64 = Regex("[0-9a-f]{64}")
    }
}

sealed interface UpdateOutcome {
    class Ready(val file: File) : UpdateOutcome

    /** [code]: the reason as a word ("checksum", "network", "http404", "length", "path", "offline" ...). */
    class Failed(val code: String) : UpdateOutcome
}

/** The rule "at most once in 6 hours": [accept] says whether to show [offer] now (and remembers the time when it does). */
class UpdatePolicy(private val ownVersion: String, private val now: () -> Long, private val lastShown: () -> Long, private val remember: (Long) -> Unit) {
    fun accept(offer: UpdateOffer?): Boolean {
        if (offer == null || !UpdateCheck.isNewer(offer.version, ownVersion)) return false
        val t = now(); val last = lastShown()
        if (last != 0L && t - last in 0 until UpdateCheck.INTERVAL_MS) return false // a clock that went back is no reason to wait for ever
        remember(t)
        return true
    }
}

/** Everything about an update that needs no Android class. */
object UpdateCheck {
    const val INTERVAL_MS = 6 * 3600_000L
    private val STRICT = Regex("\\d{1,4}(\\.\\d{1,4}){0,3}")
    private val PREFIX = Regex("^\\d{1,4}(\\.\\d{1,4}){0,3}")

    /** The numbers of a version, or null. [strict]: the whole text must be a version (the service's); else only its start (our own: "0.9.1-debug"). */
    fun parse(v: String, strict: Boolean): List<Int>? =
        (if (strict) STRICT.matchEntire(v)?.value else PREFIX.find(v)?.value)?.split('.')?.map { it.toInt() }

    /** [offered] is higher than [own], compared as numbers per part (0.10.0 > 0.9.1; 1.0 = 1.0.0). Either one unreadable = not newer. */
    fun isNewer(offered: String, own: String): Boolean {
        val a = parse(offered, strict = true) ?: return false
        val b = parse(own, strict = false) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) { val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 }); if (d != 0) return d > 0 }
        return false
    }

    /** The path of the download; only a plain version goes into it. */
    fun downloadPath(version: String): String? = if (parse(version, strict = true) != null) "/v1/update/apk?version=$version" else null

    /** SHA-256 of [file] equals [expected] (hex, any case). A missing or unreadable file does not match. */
    fun sumMatches(file: File, expected: String): Boolean =
        try { file.inputStream().use(ApkInstall::sha256Hex) == expected.lowercase() } catch (_: IOException) { false }

    /** The signing certificates of the downloaded file and of this app are the same set (never empty): else the system would refuse the update, and we say so before. */
    fun sameSigners(file: List<ByteArray>, own: List<ByteArray>): Boolean {
        fun set(l: List<ByteArray>) = l.map { it.toList() }.toSet()
        return file.isNotEmpty() && own.isNotEmpty() && set(file) == set(own)
    }

    /** Fetches into [target] with [download] and checks the checksum of the offer again; a file that does not pass, or any failure, leaves nothing behind. */
    fun fetched(target: File, offer: UpdateOffer, download: (File) -> Unit): UpdateOutcome {
        target.delete()
        target.parentFile?.mkdirs()
        val failed = try { download(target); null } catch (e: TransferFailed) { e.what } catch (e: IOException) { "network" }
        val code = failed ?: if (sumMatches(target, offer.sha256)) return UpdateOutcome.Ready(target) else "checksum"
        target.delete()
        return UpdateOutcome.Failed(code)
    }
}
