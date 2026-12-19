package io.harnesscontrol.app.vault

import kotlinx.coroutines.CancellationException
import org.connectbot.sshlib.SftpAttributes
import org.connectbot.sshlib.SftpClient
import org.connectbot.sshlib.SftpFileHandle
import org.connectbot.sshlib.SftpOpenFlag
import org.connectbot.sshlib.SftpResult
import org.connectbot.sshlib.SftpStatusCode
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.UUID

/** Why a write was refused or failed. Only these codes leave the writer: no value, no server text. */
enum class EnvFail { BAD_NAME, BAD_VALUE, BAD_PATH, NOT_ENV_FILE, SYMLINK, NOT_REGULAR, NO_DIR, TOO_BIG, NOT_TEXT, SERVER }

class EnvWriteFailed(val reason: EnvFail) : Exception(reason.name)

class EnvWritten(val path: String, val replaced: Boolean, val backedUp: Boolean)

/**
 * Writes `NAME=value` into an env file on the server over the file channel (SFTP): its own channel next to the terminal, no shell, so no text is ever
 * put together for a shell and the value is not in any command line. Order: check name, value and path; refuse a link as the file or on the way to it;
 * write the whole new file under a temporary name with rights 600 (set before the first byte); keep the old file as `<name>.bak` (600); put the
 * new file in place. The file channel's rename does not replace an existing file, so the swap is two renames (old to .bak, new to its name) and
 * the first one is undone if the second fails.
 */
class EnvWriter(private val sftp: SftpClient, private val unique: () -> String = { UUID.randomUUID().toString().replace("-", "").take(12) }) {
    suspend fun write(rawPath: String, name: String, value: String): EnvWritten {
        if (!EnvFile.validName(name)) throw EnvWriteFailed(EnvFail.BAD_NAME)
        if (!EnvFile.validValue(value)) throw EnvWriteFailed(EnvFail.BAD_VALUE)
        val home = (sftp.realpath(".") as? SftpResult.Success)?.value ?: throw EnvWriteFailed(EnvFail.SERVER)
        val path = EnvPath.resolve(rawPath, home) ?: throw EnvWriteFailed(EnvPath.why(rawPath, home))
        val dir = path.substringBeforeLast('/').ifEmpty { "/" }
        val base = path.substringAfterLast('/')
        try {
            return doWrite(path, dir, base, name, value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: EnvWriteFailed) {
            throw e
        } catch (e: Exception) {
            throw EnvWriteFailed(EnvFail.SERVER) // a message of the library could hold anything; only the code goes on
        }
    }

    private suspend fun doWrite(path: String, dir: String, base: String, name: String, value: String): EnvWritten {
        // the folder: it must exist, be a folder, and not be reached through a link (its real path is the path we were given)
        val real = (sftp.realpath(dir) as? SftpResult.Success)?.value ?: throw EnvWriteFailed(EnvFail.NO_DIR)
        if (real.trimEnd('/') != dir.trimEnd('/')) throw EnvWriteFailed(EnvFail.SYMLINK)
        val d = (sftp.stat(dir) as? SftpResult.Success)?.value ?: throw EnvWriteFailed(EnvFail.NO_DIR)
        if (kind(d) != DIR) throw EnvWriteFailed(EnvFail.NO_DIR)

        val existing = when (val r = sftp.lstat(path)) {
            is SftpResult.Success -> r.value
            is SftpResult.ServerError -> if (r.statusCode == SftpStatusCode.NO_SUCH_FILE) null else throw EnvWriteFailed(EnvFail.SERVER)
            else -> throw EnvWriteFailed(EnvFail.SERVER)
        }
        if (existing != null) {
            if (kind(existing) == LINK) throw EnvWriteFailed(EnvFail.SYMLINK)
            if (kind(existing) != FILE) throw EnvWriteFailed(EnvFail.NOT_REGULAR)
            if ((existing.size ?: 0) > MAX_OLD) throw EnvWriteFailed(EnvFail.TOO_BIG)
        }
        val old = if (existing == null) "" else decode(readAll(path, (existing.size ?: 0).toInt()))
        val bak = "$path.bak"
        (sftp.lstat(bak) as? SftpResult.Success)?.value?.let { if (kind(it) == DIR) throw EnvWriteFailed(EnvFail.NOT_REGULAR) }

        val bytes = EnvFile.merge(old, name, value).toByteArray(Charsets.UTF_8)
        val tmp = (if (dir == "/") "" else dir) + "/.$base.hc-${unique()}.tmp"
        var swapped = false
        try {
            createPrivate(tmp, bytes)
            var backedUp = false
            if (existing != null) {
                (sftp.lstat(bak) as? SftpResult.Success)?.let { ok(sftp.remove(bak)) } // an older backup (or a link of that name) goes; a link is removed itself, never followed
                ok(sftp.setstat(path, MODE_ONLY))
                ok(sftp.rename(path, bak))
                backedUp = true
            }
            val moved = sftp.rename(tmp, path)
            if (moved !is SftpResult.Success) {
                if (backedUp) sftp.rename(bak, path)
                throw EnvWriteFailed(EnvFail.SERVER)
            }
            swapped = true
            return EnvWritten(path, existing != null, backedUp)
        } finally {
            if (!swapped) runCatching { sftp.remove(tmp) }
        }
    }

    /** Creates [path] new (never over something), rights 600 before any content, writes all of [bytes], and checks rights and size afterwards. */
    private suspend fun createPrivate(path: String, bytes: ByteArray) {
        val h: SftpFileHandle = ok(sftp.open(path, setOf(SftpOpenFlag.WRITE, SftpOpenFlag.CREATE, SftpOpenFlag.EXCLUDE), MODE_ONLY))
        try {
            ok(sftp.fsetstat(h, MODE_ONLY))
            var off = 0
            while (off < bytes.size) {
                val n = minOf(CHUNK, bytes.size - off)
                ok(sftp.write(h, off.toLong(), bytes.copyOfRange(off, off + n)))
                off += n
            }
        } finally {
            sftp.close(h)
        }
        val st = ok(sftp.lstat(path))
        if (((st.permissions ?: 0) and 0x1FF) != MODE || (st.size ?: -1L) != bytes.size.toLong() || kind(st) != FILE) throw EnvWriteFailed(EnvFail.SERVER)
    }

    private suspend fun readAll(path: String, size: Int): ByteArray {
        val h = ok(sftp.open(path, setOf(SftpOpenFlag.READ), SftpAttributes()))
        try {
            val out = java.io.ByteArrayOutputStream(size)
            var off = 0L
            while (off < size) {
                val part = ok(sftp.read(h, off, CHUNK)) ?: break
                if (part.isEmpty()) break
                out.write(part); off += part.size
            }
            if (off != size.toLong()) throw EnvWriteFailed(EnvFail.SERVER)
            return out.toByteArray()
        } finally {
            sftp.close(h)
        }
    }

    private fun decode(b: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) {
        throw EnvWriteFailed(EnvFail.NOT_TEXT)
    }

    private fun <T> ok(r: SftpResult<T>): T = if (r is SftpResult.Success) r.value else throw EnvWriteFailed(EnvFail.SERVER)

    private fun kind(a: SftpAttributes) = (a.permissions ?: 0) and 0xF000

    companion object {
        private const val MODE = 0b110_000_000 // 600
        private val MODE_ONLY = SftpAttributes(null, null, null, MODE, null, null)
        private const val FILE = 0x8000
        private const val DIR = 0x4000
        private const val LINK = 0xA000
        private const val CHUNK = 32 * 1024
        private const val MAX_OLD = 1L * 1024 * 1024

    }
}
