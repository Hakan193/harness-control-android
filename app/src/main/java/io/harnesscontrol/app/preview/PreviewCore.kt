package io.harnesscontrol.app.preview

/** A port a program of the user is listening on, on the server. */
data class Listening(val port: Int, val process: String)

/**
 * Reads the output of `ss -ltnp`. Only sockets that listen on the server itself (loopback, or every address: both answer on localhost) and that belong to a
 * process of the logged-in user count: `ss` shows the process only for the user's own sockets, so a line without one is somebody else's (or the system's).
 */
fun parseListening(ssOutput: String): List<Listening> = ssOutput.lineSequence().mapNotNull { line ->
    val cols = line.trim().split(Regex("\\s+"))
    if (cols.size < 5 || cols[0] != "LISTEN") return@mapNotNull null
    val local = cols[3]
    val host = local.substringBeforeLast(':')
    val port = local.substringAfterLast(':').toIntOrNull() ?: return@mapNotNull null
    val onThisServer = host == "*" || host == "0.0.0.0" || host == "[::]" || host == "[::1]" || host.startsWith("127.")
    val name = Regex("users:\\(\\(\"([^\"]*)\"").find(line)?.groupValues?.get(1)
    if (!onThisServer || name == null || port !in 1..65535) null else Listening(port, name)
}.distinctBy { it.port }.sortedBy { it.port }.toList()

/** The command that lists the ports; `ss` ships with every current Linux. */
const val LISTEN_COMMAND = "ss -ltnp 2>/dev/null"

/** The secret host name of one preview: only the browser in the app knows it, see [SecretDoor]. */
fun previewHost(token: String, proxyPort: Int) = "$token.localhost:$proxyPort"

private const val MAX_HEAD = 16 * 1024

/** Index just behind the blank line that ends the request head, or -1 if it is not complete yet. */
fun headEnd(buf: ByteArray, len: Int): Int {
    for (i in 0..len - 4) if (buf[i] == '\r'.code.toByte() && buf[i + 1] == '\n'.code.toByte() && buf[i + 2] == '\r'.code.toByte() && buf[i + 3] == '\n'.code.toByte()) return i + 4
    return -1
}

fun tooLongHead(len: Int) = len > MAX_HEAD

/** The value of the Host header of [head] (lines separated by CRLF), or null. */
fun hostHeader(head: String): String? = head.split("\r\n").drop(1).firstOrNull { it.startsWith("host:", ignoreCase = true) }?.substringAfter(':')?.trim()

/**
 * The head to send on to the server: Host says what the server expects ([remoteHost], so servers that check the host name, like Vite, accept it),
 * and the connection is closed after the answer so that the next request is checked and rewritten again. A request that asks for an upgrade
 * (WebSocket, live reload) keeps its connection.
 */
fun forwardHead(head: String, remoteHost: String): String {
    val lines = head.split("\r\n").toMutableList() // last two entries are the empty ones of the blank line
    val upgrade = lines.drop(1).any { it.startsWith("upgrade:", ignoreCase = true) }
    val out = mutableListOf(lines[0])
    var hostDone = false
    for (l in lines.drop(1)) {
        when {
            l.isEmpty() -> {}
            l.startsWith("host:", ignoreCase = true) -> { out += "Host: $remoteHost"; hostDone = true }
            l.startsWith("connection:", ignoreCase = true) && !upgrade -> {}
            else -> out += l
        }
    }
    if (!hostDone) out += "Host: $remoteHost"
    if (!upgrade) out += "Connection: close"
    return out.joinToString("\r\n") + "\r\n\r\n"
}
