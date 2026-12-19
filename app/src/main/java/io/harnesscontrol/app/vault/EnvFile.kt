package io.harnesscontrol.app.vault

/** The text of a .env file: which names and values are accepted, how one line looks, how a line is put into an existing file. No I/O. */
object EnvFile {
    private val NAME = Regex("[A-Za-z_][A-Za-z0-9_]{0,127}")
    private val PLAIN = Regex("[A-Za-z0-9_@%+=:,./-]+")
    const val MAX_VALUE = 8192

    fun validName(n: String) = NAME.matches(n)

    /** One line only: a value with a line break would put a second entry into the file (multi-line secrets are not supported). */
    fun validValue(v: String) = v.isNotEmpty() && v.length <= MAX_VALUE && v.none { it == '\u0000' || it == '\n' || it == '\r' }

    /** `NAME=value`; a value with anything but plain characters goes in double quotes with \ " $ ` escaped (what dotenv readers and `source` undo). */
    fun render(name: String, value: String): String {
        if (PLAIN.matches(value)) return "$name=$value"
        val sb = StringBuilder("$name=\"")
        for (c in value) { if (c == '\\' || c == '"' || c == '$' || c == '`') sb.append('\\'); sb.append(c) }
        return sb.append('"').toString()
    }

    /** [old] with the line of [name] replaced (every one of them, `export ` kept), or the line appended. The file's own line break style is kept. */
    fun merge(old: String, name: String, value: String): String {
        val nl = if (old.contains("\r\n")) "\r\n" else "\n"
        val line = render(name, value)
        val mine = Regex("""^(\s*export\s+)?${Regex.escape(name)}\s*=""")
        var found = false
        val out = StringBuilder()
        for (l in old.split(nl).let { if (old.isEmpty() || old.endsWith(nl)) it.dropLast(1) else it }) {
            val m = mine.find(l)
            if (m != null) { found = true; out.append(m.groupValues[1]).append(line) } else out.append(l)
            out.append(nl)
        }
        if (!found) out.append(line).append(nl)
        return out.toString()
    }
}

/** Where the writer may write: an absolute path to a file that is named like an environment file, nothing else. */
object EnvPath {
    private val BASE = Regex("""\.env(\.[A-Za-z0-9_.-]+)?|[A-Za-z0-9_-]+\.env""")

    /** The absolute path ("~/" = [home]), or null: relative, dot segments, empty segments, control characters, or a name that is not an env file. */
    fun resolve(raw: String, home: String): String? = shape(raw, home)?.takeIf { BASE.matches(it.substringAfterLast('/')) }

    /** What is wrong with a path [resolve] refused: BAD_PATH (not a clean absolute path) or NOT_ENV_FILE (clean, but not named like an env file). */
    fun why(raw: String, home: String) = if (shape(raw, home) == null) EnvFail.BAD_PATH else EnvFail.NOT_ENV_FILE

    private fun shape(raw: String, home: String): String? {
        if (raw.length > 1024 || raw.any { it.isISOControl() }) return null
        val p = if (raw.startsWith("~/")) home.trimEnd('/') + "/" + raw.substring(2) else raw
        if (!p.startsWith("/") || p.endsWith("/")) return null
        return p.takeIf { x -> x.substring(1).split('/').none { it.isEmpty() || it == "." || it == ".." } }
    }
}

/** What the file field of "Write to a server" starts with: nothing. A value is never written into a file of the home folder (`~/.env`) because the dialog was confirmed too fast; the user names the file of the project. */
const val ENV_TARGET_DEFAULT = ""
