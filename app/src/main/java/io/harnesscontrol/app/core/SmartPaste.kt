package io.harnesscontrol.app.core

/** What could be read out of pasted text such as `ssh user@host -p 2222`. */
data class PastedServer(val user: String?, val host: String, val port: Int?)

object SmartPaste {
    // ssh options that take a value, so the value is not mistaken for the destination
    private const val WITH_VALUE = "BbcDEeFIiJLlmOopQRSWw"
    private val HOST = Regex("^[A-Za-z0-9._-]+$")

    /** Returns null when the text does not look like a server address. */
    fun parse(raw: String): PastedServer? {
        val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        if (tokens.isEmpty()) return null
        val hadSsh = tokens.first().equals("ssh", ignoreCase = true)
        if (hadSsh) tokens.removeAt(0)
        var port: Int? = null
        var login: String? = null
        var dest: String? = null
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            if (t.startsWith("-") && t.length > 1) {
                val flag = t[1]
                if (flag in WITH_VALUE) {
                    val value = if (t.length > 2) t.substring(2) else tokens.getOrNull(++i) ?: return null
                    if (flag == 'p') port = parsePort(value) ?: return null
                    if (flag == 'l') login = value
                }
            } else if (dest == null) {
                dest = t
            } else {
                if (!hadSsh) return null // loose words, not an address
                break // after `ssh`, anything after the destination that is not an option is the remote command
            }
            i++
        }
        var d = dest ?: return null
        d = d.removePrefix("ssh://").removeSuffix("/")
        var user: String? = null
        val at = d.lastIndexOf('@')
        if (at >= 0) {
            user = d.substring(0, at).ifEmpty { return null }
            d = d.substring(at + 1)
        }
        val host: String
        if (d.startsWith("[")) {
            val end = d.indexOf(']')
            if (end < 0) return null
            host = d.substring(1, end)
            val rest = d.substring(end + 1)
            if (rest.isNotEmpty()) port = parsePort(rest.removePrefix(":")) ?: return null
            if (!host.all { it.isLetterOrDigit() || it == ':' || it == '.' } || host.isEmpty()) return null
        } else {
            val colon = d.lastIndexOf(':')
            if (colon >= 0 && d.indexOf(':') == colon) {
                port = parsePort(d.substring(colon + 1)) ?: return null
                host = d.substring(0, colon)
            } else {
                host = d
            }
            if (!HOST.matches(host)) return null
        }
        return PastedServer(user ?: login, host, port)
    }

    /**
     * The address field typed by hand as `user@host` (no paste, so [parse] never ran): the user in front of the `@` is the login, the rest the address. Without this the
     * login became `dev@dev@host`. An address without `@` and the login field stay as they are.
     */
    fun addressAndUser(host: String, user: String): Pair<String, String> {
        val at = host.lastIndexOf('@')
        if (at <= 0 || at == host.length - 1) return host to user
        return host.substring(at + 1) to host.substring(0, at)
    }

    private fun parsePort(s: String): Int? = s.toIntOrNull()?.takeIf { it in 1..65535 }
}
