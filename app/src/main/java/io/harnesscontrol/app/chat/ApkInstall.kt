package io.harnesscontrol.app.chat

import java.io.InputStream
import java.security.MessageDigest

/** What the "Install" card of a file from Claude needs to know, without any Android class. */
object ApkInstall {
    const val MIME = "application/vnd.android.package-archive"

    /** An app package: the system's mime type, or the ending .apk (a server often sends it as plain bytes). */
    fun isApk(name: String, mime: String?): Boolean = mime.equals(MIME, ignoreCase = true) || name.endsWith(".apk", ignoreCase = true)

    /** SHA-256 of the stream as 64 lower-case hex characters. */
    fun sha256Hex(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** The sum in four lines of 16 characters, so it can be compared by eye with what the sender says. */
    fun readable(hex: String): String = if (hex.length == 64) hex.chunked(16).joinToString("\n") else hex
}
