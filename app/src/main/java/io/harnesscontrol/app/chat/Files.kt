package io.harnesscontrol.app.chat

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** A file that went through the channel service (a picture or any file), by the id the service gave it. */
class FileRef(val id: String, val name: String, val size: Long, val mime: String) {
    val isImage get() = mime.startsWith("image/")
}

/** The service's answer to an upload: [file] when it took it; else [error] (its code) and the HTTP [status]. */
class UploadResult(val file: FileRef?, val error: String?, val status: Int) {
    val ok get() = file != null
}

/**
 * The file part of the channel protocol (server/PROTOKOLL.md section 7c). Everything about the wire format is here and nowhere else:
 *  - `POST /v1/upload?session=<name>&name=<file name>[&text=<caption>]`, Bearer token, the raw bytes as body, `Content-Length` required (no chunking) ->
 *    200 `{"ok":true,"id":"<16 hex>","name","mime","size","image","route":"channel"}`. Errors: 400 `bad_field`, 404 `unknown_session`, 409 `no_channel` (Claude is not connected
 *    through the channel, nothing is stored), 411 `length_required`, 413 `too_large` / `quota`, 500 `files_unsafe`. The service checks the size before it reads the body and may
 *    answer and close while we still send: the answer is read even then;
 *  - the `message` event carries `files: [{"id","name","mime","size","image"}]` (role "user": the echo of our upload; role "assistant": what Claude sent with `reply`);
 *  - `GET /v1/files/<id>?session=<name>` (Bearer) -> the bytes with Content-Length and Content-Type; `<id>` is 16 lowercase hex characters and belongs to the session (else 404).
 * A service that does not know these paths answers 404 `not_found`; the app then falls back to the old way (the file goes into the instance's folder over SFTP).
 * What Claude may send (`file_refused`) is decided by the service and told to Claude, not to the app.
 */
object KanalFiles {
    /** Ids are what the service makes up: 16 lowercase hex characters; only these ever go into a path. */
    private val ID = Regex("[0-9a-f]{16}")

    /** The service keeps at most this many characters of a caption (daemon.py: `text[:2000]`); a longer text goes as a message of its own. */
    const val CAPTION_MAX = 2000

    /** [caption]: the text that belongs to the picture; it goes in `&text=` and comes back in the echo, so picture and text are one message. */
    fun uploadPath(session: String, name: String, caption: String = "", cid: String? = null, dev: String? = null) = "/v1/upload?session=" + URLEncoder.encode(session, "UTF-8") + "&name=" + URLEncoder.encode(name, "UTF-8") +
        (if (caption.isBlank()) "" else "&text=" + URLEncoder.encode(caption.trim(), "UTF-8")) +
        (if (cid != null && DeviceId.FORMAT.matches(cid)) "&cid=$cid" else "") + (if (dev != null && DeviceId.FORMAT.matches(dev)) "&dev=$dev" else "") // 0.9.5: the same cid on every try (PROTOKOLL.md 4a)

    /** The text as a caption of a picture, or null if it is empty or too long for the service to keep it whole (then it is sent as its own message). */
    fun captionOf(text: String): String? = text.trim().takeIf { it.isNotEmpty() && it.codePointCount(0, it.length) <= CAPTION_MAX }

    /** Null for an id (or session name) that could change the path. */
    fun downloadPath(id: String, session: String): String? = if (ID.matches(id) && SESSION.matches(session)) "/v1/files/$id?session=$session" else null
    private val SESSION = Regex("[A-Za-z0-9_.:@-]{1,64}")

    fun file(o: JSONObject?): FileRef? {
        if (o == null || !o.has("id") || o.isNull("id")) return null
        val id = o.optString("id").takeIf { ID.matches(it) } ?: return null
        val mime = o.optString("mime").ifEmpty { "application/octet-stream" }
        return FileRef(id, o.optString("name").ifEmpty { "datei" }, o.optLong("size", 0).coerceAtLeast(0), if (o.optBoolean("image") && !mime.startsWith("image/")) "image/*" else mime)
    }

    fun files(a: JSONArray?): List<FileRef> = a?.let { x -> (0 until x.length()).mapNotNull { file(x.optJSONObject(it)) } } ?: emptyList()

    fun uploadResult(status: Int, body: JSONObject?): UploadResult {
        val f = if (status == 200 && body?.optBoolean("ok") == true) file(body) else null
        return if (f != null) UploadResult(f, null, status) else UploadResult(null, body?.takeIf { it.has("error") }?.optString("error") ?: "bad_reply", status)
    }

    /** The service has no such path (an older one: 404 "not_found"): use the old way. A 404 "unknown_session" is a real answer and not this. */
    fun unsupported(r: UploadResult) = r.error == "not_found"
}

/** Where a file of the chat is kept on the phone: one folder per file id (so a picture is fetched once) with the file under its own name (so "open" and "share" show a real name). */
fun chatFile(dir: java.io.File, id: String, name: String): java.io.File = java.io.File(java.io.File(dir, id), Transfer.safeName(name))
