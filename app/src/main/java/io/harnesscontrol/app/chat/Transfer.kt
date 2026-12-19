package io.harnesscontrol.app.chat

import kotlinx.coroutines.ensureActive
import org.connectbot.sshlib.SftpAttributes
import org.connectbot.sshlib.SftpClient
import org.connectbot.sshlib.SftpFileHandle
import org.connectbot.sshlib.SftpOpenFlag
import org.connectbot.sshlib.SftpResult
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Where the bytes of an upload come from: a file, or on the phone a document the user picked. Must allow reading at any position. */
interface ByteSource : AutoCloseable {
    val size: Long

    /** Changes when the content changes (size and time stamp), so a half-sent file is never continued with other content. */
    val identity: String
    fun read(offset: Long, buf: ByteArray): Int
}

class FileSource(private val file: File) : ByteSource {
    private val raf = RandomAccessFile(file, "r")
    override val size: Long get() = file.length()
    override val identity: String get() = "${file.length()}-${file.lastModified()}"
    override fun read(offset: Long, buf: ByteArray): Int { raf.seek(offset); return raf.read(buf) }
    override fun close() = raf.close()
}

class BytesSource(private val bytes: ByteArray) : ByteSource {
    override val size: Long get() = bytes.size.toLong()
    override val identity: String get() = "${bytes.size}-" + sha(bytes)
    override fun read(offset: Long, buf: ByteArray): Int {
        if (offset >= bytes.size) return -1
        val n = minOf(buf.size.toLong(), bytes.size - offset).toInt()
        System.arraycopy(bytes, offset.toInt(), buf, 0, n)
        return n
    }
    override fun close() {}
}

private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }.take(16)

class TransferFailed(val what: String) : Exception(what)

class RemoteFile(val name: String, val size: Long, val isDir: Boolean)

/**
 * File transfer to and from the instance's folder on the server over SFTP, in both directions resumable: data goes to a ".part" file whose name carries
 * the identity of the source; the next try continues behind what is there, and only a complete file gets its real name.
 */
object Transfer {
    const val CHUNK = 32 * 1024
    private const val DIR_MODE = 0b111_101_101 // 0755

    /** The fixed folder of an instance, relative to the server's home folder: ~/hc-dateien/<name>. */
    fun instanceFolder(home: String, session: String) = "${home.trimEnd('/')}/hc-dateien/${safeName(session)}"

    /** A file name that cannot leave the folder or end up as something odd on the server. */
    fun safeName(raw: String): String = raw.map { if (it.isISOControl() || it == '/' || it == '\\' || it == ':') '_' else it }.joinToString("").trim().trimStart('.').ifEmpty { "datei" }.take(120)

    private fun <T> ok(r: SftpResult<T>, what: String): T = if (r is SftpResult.Success) r.value else throw TransferFailed(what + ": " + describe(r))

    private fun describe(r: SftpResult<*>): String = when (r) {
        is SftpResult.ServerError -> "${r.statusCode} ${r.message}"
        is SftpResult.IoError -> r.cause.javaClass.simpleName
        is SftpResult.ProtocolError -> r.message
        else -> "?"
    }

    private suspend fun SftpClient.sizeOf(path: String): Long? = (stat(path) as? SftpResult.Success)?.value?.size

    /** The home folder as the server sees it (SFTP's "." resolved). */
    suspend fun home(sftp: SftpClient): String = ok(sftp.realpath("."), "home")

    /** Creates [path] and every folder above it that is missing. */
    suspend fun makeDirs(sftp: SftpClient, path: String) {
        var cur = ""
        for (seg in path.split('/').filter { it.isNotEmpty() }) {
            cur += "/$seg"
            if (sftp.stat(cur) is SftpResult.Success) continue
            sftp.mkdir(cur, SftpAttributes(null, null, null, DIR_MODE, null, null))
            if (sftp.stat(cur) !is SftpResult.Success) throw TransferFailed("mkdir $cur")
        }
    }

    suspend fun list(sftp: SftpClient, dir: String): List<RemoteFile> =
        (sftp.listdir(dir) as? SftpResult.Success)?.value.orEmpty()
            .filter { it.filename != "." && it.filename != ".." && !it.filename.endsWith(".part") }
            .map { RemoteFile(it.filename, it.attrs.size ?: 0, ((it.attrs.permissions ?: 0) and 0xF000) == 0x4000) }
            .sortedBy { it.name.lowercase() }

    /** [wanted] if it is free in [dir], else "name (2).ext", "name (3).ext" ... */
    suspend fun freeName(sftp: SftpClient, dir: String, wanted: String): String {
        val taken = list(sftp, dir).map { it.name }.toSet()
        if (wanted !in taken) return wanted
        val dot = wanted.lastIndexOf('.').takeIf { it > 0 } ?: wanted.length
        return (2..10_000).map { wanted.substring(0, dot) + " ($it)" + wanted.substring(dot) }.first { it !in taken }
    }

    /**
     * Sends [src] to [dir]/[name]. Returns the full path of the finished file. [onProgress] gets (bytes there, bytes in total).
     * If the connection breaks, the call throws; calling it again with the same [src] continues where it stopped.
     */
    suspend fun upload(sftp: SftpClient, src: ByteSource, dir: String, name: String, onProgress: (Long, Long) -> Unit = { _, _ -> }): String {
        makeDirs(sftp, dir)
        val final = "$dir/$name"
        val part = "$dir/.${name}.${sha(src.identity.toByteArray())}.part"
        val total = src.size
        var offset = sftp.sizeOf(part) ?: 0L
        val fresh = offset == 0L || offset > total
        if (offset > total) offset = 0
        val flags = if (fresh) setOf(SftpOpenFlag.WRITE, SftpOpenFlag.CREATE, SftpOpenFlag.TRUNCATE) else setOf(SftpOpenFlag.WRITE)
        val h: SftpFileHandle = ok(sftp.open(part, flags, SftpAttributes()), "open")
        try {
            val buf = ByteArray(CHUNK)
            onProgress(offset, total)
            while (offset < total) {
                coroutineContext.ensureActive()
                val n = src.read(offset, buf)
                if (n <= 0) throw TransferFailed("source ended at $offset of $total")
                ok(sftp.write(h, offset, if (n == buf.size) buf else buf.copyOf(n)), "write at $offset")
                offset += n
                onProgress(offset, total)
            }
        } finally {
            sftp.close(h)
        }
        if (sftp.sizeOf(part) != total) throw TransferFailed("size on the server differs")
        ok(sftp.rename(part, final), "rename")
        return final
    }

    /** Fetches [remote] into [target]. Continues a ".part" next to [target] if one of the same file is there. */
    suspend fun download(sftp: SftpClient, remote: String, target: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        val attrs = ok(sftp.stat(remote), "stat")
        val total = attrs.size ?: throw TransferFailed("size unknown")
        val part = File(target.parentFile, "." + target.name + "." + sha("$remote|$total|${attrs.mtime}".toByteArray()) + ".part")
        target.parentFile?.mkdirs()
        var offset = part.takeIf { it.isFile }?.length() ?: 0L
        if (offset > total) { part.delete(); offset = 0 }
        val h = ok(sftp.open(remote, setOf(SftpOpenFlag.READ), SftpAttributes()), "open")
        try {
            RandomAccessFile(part, "rw").use { out ->
                out.seek(offset)
                onProgress(offset, total)
                while (offset < total) {
                    coroutineContext.ensureActive()
                    val data = ok(sftp.read(h, offset, CHUNK), "read at $offset")
                    if (data == null || data.isEmpty()) throw TransferFailed("empty read at $offset")
                    out.write(data)
                    offset += data.size
                    onProgress(offset, total)
                }
            }
        } finally {
            sftp.close(h)
        }
        if (part.length() != total) throw TransferFailed("size differs")
        target.delete()
        if (!part.renameTo(target)) throw TransferFailed("rename")
        return target
    }
}
