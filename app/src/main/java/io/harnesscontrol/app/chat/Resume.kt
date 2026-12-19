package io.harnesscontrol.app.chat

import java.net.URLEncoder
import java.security.MessageDigest

/** The names of the resumable file transfer (server/PROTOKOLL.md 7c, "fortsetzbar"): the id of an upload and the path that says how much of it the service holds. */
object KanalResume {
    /**
     * 16 hex characters made from everything that makes the upload "the same": session, file name, [identity] of the source and the SHA-256 of its content.
     * The same file sent again after a cut gets the same id (so the service finds its part); another content or name never does.
     */
    fun uploadId(session: String, name: String, identity: String, sha256: String): String =
        MessageDigest.getInstance("SHA-256").digest("$session|$name|$identity|$sha256".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(16)

    fun statusPath(session: String, uploadId: String) = "/v1/upload/status?session=" + URLEncoder.encode(session, "UTF-8") + "&upload=" + uploadId
}
