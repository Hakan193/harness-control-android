package io.harnesscontrol.app.chat

import io.harnesscontrol.app.md.safeLink

/**
 * 0.9.5 package "Medien": which addresses of the messages the page "Links" offers at all. The page only LISTS; opening goes through the same question as in the bubble (R.string.md_open_link).
 * Offered are web addresses (http, https) of the open internet. Not offered: anything with a user name in front of the host (`https://bank.example@evil.example`), the address of this phone or of a
 * network inside (localhost, 10.x, 192.168.x, 172.16-31.x, 169.254.x, 100.64-127.x, names like *.local, *.internal, *.lan), names without a dot, numbers written in a way that hides the address
 * (`http://2130706433`, `http://0x7f.0.0.1`, `http://010.0.0.1`), IPv6 literals, and names in punycode (`xn--`, look-alikes of other names).
 */
object LinkRules {
    private const val MAX_URL = 2048
    private val URL = Regex("https?://[^\\s<>]+")
    private val CODE = Regex("```[\\s\\S]*?(```|$)|`[^`\\n]*`")
    private val INTERNAL_TLD = setOf("localhost", "local", "internal", "lan", "home", "corp", "intranet", "private", "arpa")
    private val V4 = Regex("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})")

    /** The offered addresses in [text], in the order they stand, each once. Links inside code are not links (the bubble does not make them one either). */
    fun urlsIn(text: String): List<String> =
        URL.findAll(text.replace(CODE, " ")).map { trimEnd(it.value) }.filter(::offerable).distinct().toList()

    /** The same rule as the bubble: "." and the closing marks of a sentence or a markdown link do not belong to the address. */
    private fun trimEnd(s: String): String { var e = s.length; while (e > 0 && s[e - 1] in ".,;:!?)\"'") e--; return s.substring(0, e) }

    fun offerable(url: String): Boolean = url.length <= MAX_URL && safeLink(url) && '\\' !in url && hostOf(url)?.let(::publicHost) == true

    /** The host of [url] in lower case without port and trailing dot; null for no host, a user name, an IPv6 literal or an odd port. */
    fun hostOf(url: String): String? {
        val authority = url.substringAfter("://", "").takeWhile { it != '/' && it != '?' && it != '#' }
        if (authority.isEmpty() || '@' in authority || '[' in authority) return null
        val colon = authority.lastIndexOf(':')
        val host = if (colon >= 0) { if (authority.substring(colon + 1).let { it.isEmpty() || !it.all(Char::isDigit) }) return null; authority.substring(0, colon) } else authority
        return host.lowercase().trimEnd('.').takeIf { it.isNotEmpty() }
    }

    private fun publicHost(h: String): Boolean {
        if (h.length > 253 || !h.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' }) return false
        val labels = h.split('.')
        if (labels.any { it.isEmpty() || it.length > 63 || it.startsWith("-") || it.endsWith("-") || it.startsWith("xn--") }) return false
        val v4 = V4.matchEntire(h)
        if (v4 != null) return publicV4(v4.groupValues.drop(1))
        if (labels.size < 2) return false
        val tld = labels.last()
        return tld.length >= 2 && tld.all { it in 'a'..'z' } && tld !in INTERNAL_TLD
    }

    private fun publicV4(parts: List<String>): Boolean {
        if (parts.any { it.length > 1 && it.startsWith("0") }) return false // 010 is octal for some parsers
        val o = parts.map { it.toInt() }
        if (o.any { it > 255 }) return false
        val (a, b) = o
        return !(a == 0 || a == 10 || a == 127 || a >= 224 || (a == 100 && b in 64..127) || (a == 169 && b == 254) || (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) || (a == 192 && b == 0 && o[2] == 0) || (a == 198 && b in 18..19))
    }
}
