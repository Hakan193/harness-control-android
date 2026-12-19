package io.harnesscontrol.app.sessions

/**
 * Everything that goes into a command line for the server passes through here. A word is wrapped in single quotes, the only quoting in which
 * nothing is special except the quote itself, which is closed, escaped and opened again. So `$(rm -rf ~)`, `;`, spaces, quotes and newlines in a folder
 * name or a parameter reach the program as the plain text they are.
 */
fun shq(s: String): String = "'" + s.replace("'", "'\\''") + "'"

/** [words] as one command line: each word quoted. */
fun commandLine(words: List<String>): String = words.joinToString(" ") { shq(it) }

/**
 * Splits what a user typed into parameters like a shell would for quotes and blanks, and for nothing else: 'a b', "a b" and a\ b are one word;
 * `$x`, backticks, `;` and `$(…)` stay literal text (they are quoted again by [shq]). Null if a quote is left open or a backslash ends the text.
 */
fun splitArgs(text: String): List<String>? {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var inWord = false
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            c == '\'' -> {
                val e = text.indexOf('\'', i + 1)
                if (e < 0) return null
                cur.append(text, i + 1, e); inWord = true; i = e
            }
            c == '"' -> {
                i++
                while (i < text.length && text[i] != '"') {
                    if (text[i] == '\\' && i + 1 < text.length && text[i + 1] in "\"\\") i++
                    cur.append(text[i]); i++
                }
                if (i >= text.length) return null
                inWord = true
            }
            c == '\\' -> { if (i + 1 >= text.length) return null; cur.append(text[i + 1]); inWord = true; i++ }
            c.isWhitespace() -> { if (inWord) { out += cur.toString(); cur.clear(); inWord = false } }
            else -> { cur.append(c); inWord = true }
        }
        i++
    }
    if (inWord) out += cur.toString()
    return out
}
