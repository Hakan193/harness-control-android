package io.harnesscontrol.app.chat

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

class ApiReply(val status: Int, val json: JSONObject?)

/** The service's answer to a command: [ok], or [error] (its code, e.g. already_resolved) with [detail]. */
class SendResult(val ok: Boolean, val error: String?, val detail: String?, val route: String?, val status: Int)

/**
 * Talks to the channel service through the local door of the tunnel: short POSTs for commands, one long GET for the event stream.
 * Plain sockets and a few lines of HTTP/1.1 instead of a library: the traffic never leaves the phone (the tunnel carries it), and the
 * platform's HTTP classes refuse unencrypted addresses by default.
 */
class ChannelClient(
    private val port: Int, private val token: String, private val proto: ChannelProtocol = KanalV1, private val hostHeader: String = "127.0.0.1:$port",
    /** 0.9.5: the device id sent with messages and uploads (null: none, e.g. for a guest). */
    private val dev: String? = null,
) {
    /** 0.9.5: called for each keepalive line of [stream]. A property and not a parameter of [stream]: a further parameter would take the trailing lambda of every caller. */
    @Volatile var onBeat: () -> Unit = {}

    private fun open(timeoutMs: Int): Socket = Socket().also {
        it.soTimeout = timeoutMs
        it.connect(InetSocketAddress("127.0.0.1", port), CONNECT_MS)
    }

    private fun head(method: String, path: String, extra: String, bodyLen: Long?, contentType: String = "application/json"): ByteArray =
        ("$method $path HTTP/1.1\r\nHost: $hostHeader\r\nAuthorization: Bearer $token\r\nConnection: close\r\n" +
            (if (bodyLen != null) "Content-Type: $contentType\r\nContent-Length: $bodyLen\r\n" else "") + extra + "\r\n").toByteArray(Charsets.ISO_8859_1)

    /** Status line and headers; the stream is left at the first byte of the body. */
    private fun readHead(s: InputStream): Pair<Int, Map<String, String>> {
        fun line(): String? {
            val b = ByteArrayOutputStream()
            while (true) {
                val c = s.read()
                if (c < 0) return if (b.size() == 0) null else b.toString(Charsets.ISO_8859_1)
                if (c == '\n'.code) return b.toString(Charsets.ISO_8859_1).trimEnd('\r')
                b.write(c)
                if (b.size() > MAX_HEAD_LINE) throw IOException("header too long")
            }
        }
        val status = line()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: throw IOException("no status line")
        val headers = HashMap<String, String>()
        while (true) {
            val l = line() ?: throw IOException("cut off")
            if (l.isEmpty()) break
            l.indexOf(':').takeIf { it > 0 }?.let { headers[l.substring(0, it).trim().lowercase()] = l.substring(it + 1).trim() }
        }
        return status to headers
    }

    private fun post(body: String): SendResult {
        val bytes = body.toByteArray(Charsets.UTF_8)
        open(CALL_TIMEOUT_MS).use { sock ->
            sock.getOutputStream().apply { write(head("POST", "/v1/send", "", bytes.size.toLong())); write(bytes); flush() }
            val input = BufferedInputStream(sock.getInputStream())
            val (status, headers) = readHead(input)
            val len = headers["content-length"]?.toIntOrNull()
            val text = (if (len != null) input.readNBytes(len) else input.readBytes()).toString(Charsets.UTF_8)
            val o = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            return SendResult(o.optBoolean("ok"), if (o.has("error")) o.optString("error") else null, if (o.has("detail")) o.optString("detail") else null, if (o.has("route")) o.optString("route") else null, status)
        }
    }

    /** Any request of the service's API; throws [IOException] if the connection fails. [json] is null if the answer is not JSON. */
    fun call(method: String, path: String, body: String?): ApiReply {
        val bytes = body?.toByteArray(Charsets.UTF_8)
        open(CALL_TIMEOUT_MS).use { sock ->
            sock.getOutputStream().apply { write(head(method, path, "", bytes?.size?.toLong())); if (bytes != null) write(bytes); flush() }
            val input = BufferedInputStream(sock.getInputStream())
            val (status, headers) = readHead(input)
            val len = headers["content-length"]?.toIntOrNull()
            val text = (if (len != null) input.readNBytes(len) else input.readBytes()).toString(Charsets.UTF_8)
            return ApiReply(status, try { JSONObject(text) } catch (_: Exception) { null })
        }
    }

    /** A network failure is a [SendResult] with error "network": the caller shows "not sent", not a crash. */
    private fun safe(body: String) = try { post(body) } catch (e: IOException) { SendResult(false, "network", e.javaClass.simpleName, null, 0) }

    fun message(session: String, text: String, id: String) = safe(proto.message(session, text, id, dev))
    fun choose(cardId: String, selected: List<String>, custom: String?) = safe(proto.choose(cardId, selected, custom))
    fun stop(session: String) = safe(proto.stop(session))
    fun forget(session: String) = safe(proto.forget(session))

    /** Only the terminal view may call this (PROTOKOLL.md 4); the chat never does. */
    fun key(session: String, keys: List<String>) = safe(proto.key(session, keys))

    /**
     * Sends [src] to the service as a file of the chat [session] ([KanalFiles]); the bytes stream from the source, [onProgress] gets (sent, total),
     * [cancelled] is asked between pieces. A network failure is an [UploadResult] with error "network". One try, no resuming: see [uploadResumable].
     */
    fun upload(session: String, src: ByteSource, name: String, mime: String, onProgress: (Long, Long) -> Unit = { _, _ -> }, caption: String = "", cid: String? = null, cancelled: () -> Boolean = { false }): UploadResult =
        postFile(KanalFiles.uploadPath(session, name, caption, cid, dev), src, 0, mime, onProgress, cancelled)

    /** Sends the bytes of [src] from [from] to the end (Content-Length is what is left) and reads the service's answer. */
    private fun postFile(path: String, src: ByteSource, from: Long, mime: String, onProgress: (Long, Long) -> Unit, cancelled: () -> Boolean): UploadResult = try {
        open(UPLOAD_TIMEOUT_MS).use { sock ->
            val out = sock.getOutputStream()
            val input = BufferedInputStream(sock.getInputStream())
            // The service checks size and rights before it reads the body and may answer (413, 409 ...) and close while we are still sending: an answer that is already there stops
            // the sending, and a write that fails because of it still leaves us the answer to read.
            try {
                out.write(head("POST", path, "", src.size - from, mime)); out.flush()
                val buf = ByteArray(64 * 1024)
                var at = from
                while (at < src.size && input.available() == 0) {
                    if (cancelled()) return UploadResult(null, "cancelled", 0)
                    val n = src.read(at, buf)
                    if (n <= 0) return UploadResult(null, "read", 0)
                    val take = minOf(n.toLong(), src.size - at).toInt()
                    out.write(buf, 0, take); at += take; onProgress(at, src.size)
                }
                out.flush()
            } catch (_: IOException) { /* the answer, if there is one, is read below; if not, that read fails too and it is a network failure */ }
            val (status, headers) = readHead(input)
            val len = headers["content-length"]?.toIntOrNull()
            val text = (if (len != null) input.readNBytes(len) else input.readBytes()).toString(Charsets.UTF_8)
            KanalFiles.uploadResult(status, try { JSONObject(text) } catch (_: Exception) { null })
        }
    } catch (e: IOException) { UploadResult(null, "network", 0) }

    /**
     * Like [upload], but a cut transfer goes on from the last byte the service holds (PROTOKOLL.md 7c): the upload has an id made from the file (name, content, SHA-256),
     * `GET /v1/upload/status` says how much arrived, the next POST sends the rest from that offset; the service checks the SHA-256 of the whole file at the end.
     * After a network failure it tries again up to [retries] times ([pause] between). A service without the status path (an older one) gets the plain [upload].
     */
    fun uploadResumable(
        session: String, src: ByteSource, name: String, mime: String, onProgress: (Long, Long) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false },
        retries: Int = 5, pause: (Int) -> Unit = { Thread.sleep(minOf(1000L shl (it - 1).coerceAtMost(3), 8000L)) }, caption: String = "", cid: String? = null,
    ): UploadResult {
        val sha = sha256Hex(src, cancelled) ?: return UploadResult(null, if (cancelled()) "cancelled" else "read", 0)
        val uid = KanalResume.uploadId(session, name, src.identity, sha)
        var failures = 0
        while (true) {
            if (cancelled()) return UploadResult(null, "cancelled", 0)
            val have = try {
                val r = call("GET", KanalResume.statusPath(session, uid), null)
                when {
                    r.status == 200 && r.json?.optBoolean("ok") == true -> r.json.optLong("received", 0)
                    r.status == 404 && r.json?.optString("error") == "not_found" -> return upload(session, src, name, mime, onProgress, caption, cid, cancelled) // an older service
                    else -> return UploadResult(null, r.json?.takeIf { it.has("error") }?.optString("error") ?: "bad_reply", r.status)
                }
            } catch (e: IOException) { -1L }
            if (have < 0) { // no answer: the network
                if (++failures > retries) return UploadResult(null, "network", 0)
                pause(failures); continue
            }
            val from = if (have in 0 until src.size) have else 0L // everything or nothing: a part that is not shorter than the file is not ours
            val r = postFile(KanalFiles.uploadPath(session, name, caption, cid, dev) + "&upload=$uid&offset=$from&total=${src.size}&sha256=$sha", src, from, mime, onProgress, cancelled)
            if (r.ok || r.error == "cancelled" || r.error == "read") return r
            // a cut connection, a part that does not fit (the service says what it has: asked again at the top) or a checksum that failed (the part is gone: from the start)
            if (r.error != "network" && r.error != "offset_mismatch" && r.error != "checksum_mismatch") return r
            if (++failures > retries) return r
            if (r.error == "network") pause(failures)
        }
    }

    private fun sha256Hex(src: ByteSource, cancelled: () -> Boolean): String? {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var at = 0L
        while (at < src.size) {
            if (cancelled()) return null
            val n = src.read(at, buf)
            if (n <= 0) return null
            val take = minOf(n.toLong(), src.size - at).toInt()
            md.update(buf, 0, take); at += take
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Fetches the file [id] of [session] into [target] (written whole or not at all); throws [TransferFailed] ("http<status>", "path", "length", "checksum") or an [IOException].
     * A cut transfer goes on from the last byte (`Range`, the bytes already in `<target>.part`; [retries] times, [pause] between), and the SHA-256 the service names
     * (`X-HC-SHA256`, of the whole file) is checked at the end. [onProgress] gets (received, total).
     */
    fun download(session: String, id: String, target: java.io.File, onProgress: (Long, Long) -> Unit = { _, _ -> }, retries: Int = 5, pause: (Int) -> Unit = { Thread.sleep(minOf(1000L shl (it - 1).coerceAtMost(3), 8000L)) }) {
        fetch(KanalFiles.downloadPath(id, session) ?: throw TransferFailed("path"), target, onProgress, retries, pause)
    }

    /** Whether the service still has the file [id] of [session]: its answer to a request for the first byte (200/206 yes, 404 no); null if the answer cannot be read. Nothing is stored. */
    fun fileStillThere(session: String, id: String): Boolean? {
        val path = KanalFiles.downloadPath(id, session) ?: return null
        return try {
            open(CALL_TIMEOUT_MS).use { sock ->
                sock.getOutputStream().apply { write(head("GET", path, "Range: bytes=0-0\r\n", null)); flush() }
                when (readHead(BufferedInputStream(sock.getInputStream())).first) { 200, 206 -> true; 404 -> false; else -> null }
            }
        } catch (_: IOException) { null }
    }

    /** The newest app file of the service's update folder (PROTOKOLL.md 7k), into [target] like [download]; [version] is the one named in hello. */
    fun downloadUpdate(version: String, target: java.io.File, onProgress: (Long, Long) -> Unit = { _, _ -> }, retries: Int = 5, pause: (Int) -> Unit = { Thread.sleep(minOf(1000L shl (it - 1).coerceAtMost(3), 8000L)) }) =
        fetch(UpdateCheck.downloadPath(version) ?: throw TransferFailed("path"), target, onProgress, retries, pause)

    private fun fetch(path: String, target: java.io.File, onProgress: (Long, Long) -> Unit, retries: Int, pause: (Int) -> Unit) {
        var failures = 0
        while (true) {
            try { downloadOnce(path, target, onProgress); return } catch (e: IOException) { if (++failures > retries) throw e; pause(failures) }
        }
    }

    private fun downloadOnce(path: String, target: java.io.File, onProgress: (Long, Long) -> Unit) {
        val part = java.io.File(target.path + ".part")
        val have = if (part.isFile) part.length() else 0L
        open(UPLOAD_TIMEOUT_MS).use { sock ->
            sock.getOutputStream().apply { write(head("GET", path, if (have > 0) "Range: bytes=$have-\r\n" else "", null)); flush() }
            val input = BufferedInputStream(sock.getInputStream())
            val (status, headers) = readHead(input)
            var start = 0L
            val total: Long
            when (status) {
                200 -> total = headers["content-length"]?.toLongOrNull() ?: throw TransferFailed("length")
                206 -> { // "bytes <a>-<b>/<total>": it must go on exactly where our part ends
                    val m = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(headers["content-range"].orEmpty()) ?: throw TransferFailed("length")
                    start = m.groupValues[1].toLong(); total = m.groupValues[3].toLong()
                    if (start != have) throw TransferFailed("length")
                }
                416 -> { // the part is as long as the file (or longer): complete, or not ours
                    val size = Regex("bytes \\*/(\\d+)").matchEntire(headers["content-range"].orEmpty())?.groupValues?.get(1)?.toLong()
                    if (size != have) { part.delete(); throw IOException("part does not fit, again from the start") }
                    finish(part, target, headers["x-hc-sha256"]); return
                }
                else -> throw TransferFailed("http$status")
            }
            java.io.FileOutputStream(part, start > 0).use { o ->
                val buf = ByteArray(64 * 1024); var got = start
                while (got < total) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), total - got).toInt())
                    if (n < 0) throw IOException("cut off")
                    o.write(buf, 0, n); got += n; onProgress(got, total)
                }
            }
            finish(part, target, headers["x-hc-sha256"])
        }
    }

    /** The checksum of the whole file (when the service names one) must match, then the part becomes the file. */
    private fun finish(part: java.io.File, target: java.io.File, sha: String?) {
        if (sha != null) {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            part.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
            if (md.digest().joinToString("") { "%02x".format(it) } != sha.lowercase()) { part.delete(); throw TransferFailed("checksum") }
        }
        if (!part.renameTo(target)) { part.delete(); throw TransferFailed("save") }
    }

    /** What the service offers as an app update (`update` in hello), or null: none, not well formed, or the service does not answer. Never throws. */
    fun updateOffer(): UpdateOffer? = hello200()?.let { UpdateOffer.from(it.json) }

    @Volatile private var caps: Set<String>? = null

    /** GET /v1/hello answered 200: its `caps` are kept (0.9.5), the offer of an update is read from the same answer. Null: no answer. Never throws. */
    private fun hello200(): ApiReply? = try { call("GET", "/v1/hello", null).takeIf { it.status == 200 }?.also { r -> KanalCaps.parse(r.json)?.let { caps = it } } } catch (_: IOException) { null }

    /** Does the service tell a repeat of a send (`caps` of hello has "cid")? True / false; null while hello has not been answered (asked here once, then remembered per connection). */
    fun cidCapable(): Boolean? = (caps ?: run { hello200(); caps })?.let { KanalCaps.CID in it }

    /** GET /v1/hello: the status, to tell a wrong token (401) from a service that is not there. */
    fun hello(): Int = open(CALL_TIMEOUT_MS).use { sock ->
        sock.getOutputStream().apply { write(head("GET", "/v1/hello", "", null)); flush() }
        readHead(BufferedInputStream(sock.getInputStream())).first
    }

    /** Does the service answer through the tunnel within [timeoutMs]? (GET /v1/hello = 200). Never throws: a dead tunnel is an answer of "no". */
    fun alive(timeoutMs: Int = ALIVE_MS): Boolean = try {
        open(timeoutMs).use { sock ->
            sock.getOutputStream().apply { write(head("GET", "/v1/hello", "", null)); flush() }
            readHead(BufferedInputStream(sock.getInputStream())).first == 200
        }
    } catch (_: IOException) { false }

    /**
     * Reads the event stream until it ends or fails (then it throws [IOException]); [onEvent] gets each known event.
     * [lastSeq] asks for what was missed (Last-Event-ID). [onOpen] gets the socket so the caller can close it to stop the read.
     * No data for [STREAM_SILENCE_MS] counts as a dead connection: the service sends a keepalive every 15 s; [onBeat] (0.9.5) is called for each of them, so the caller knows the link is alive while nothing else happens.
     */
    fun stream(lastSeq: Long?, onOpen: (Socket) -> Unit, onEvent: (ChannelEvent) -> Unit) {
        open(STREAM_SILENCE_MS).use { sock ->
            onOpen(sock)
            sock.getOutputStream().apply { write(head("GET", "/v1/events", if (lastSeq != null && lastSeq >= 0) "Last-Event-ID: $lastSeq\r\n" else "", null)); flush() }
            val input = BufferedInputStream(sock.getInputStream())
            val (status, _) = readHead(input)
            if (status != 200) throw ChannelRefused(status)
            val data = StringBuilder()
            val line = ByteArrayOutputStream()
            while (true) {
                val c = input.read()
                if (c < 0) throw IOException("stream ended")
                if (c != '\n'.code) { line.write(c); continue }
                val l = line.toString(Charsets.UTF_8).trimEnd('\r')
                line.reset()
                when {
                    l.startsWith("data:") -> { if (data.isNotEmpty()) data.append('\n'); data.append(l.removePrefix("data:").removePrefix(" ")) }
                    l.isEmpty() -> { if (data.isNotEmpty()) proto.parse(data.toString())?.let(onEvent); data.setLength(0) }
                    l.startsWith(":") -> onBeat() // ": keepalive"
                    // "id:" needs nothing: the sequence number is inside the event
                }
            }
        }
    }

    companion object {
        const val CONNECT_MS = 5_000
        const val CALL_TIMEOUT_MS = 20_000
        const val ALIVE_MS = 5_000
        const val UPLOAD_TIMEOUT_MS = 120_000
        const val STREAM_SILENCE_MS = 45_000
        private const val MAX_HEAD_LINE = 16 * 1024
    }
}

/** The service answered the stream request with something other than 200 (401 = wrong token, 503 = service has none). */
class ChannelRefused(val status: Int) : IOException("status $status")
