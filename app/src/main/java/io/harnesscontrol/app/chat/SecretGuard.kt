package io.harnesscontrol.app.chat

import io.harnesscontrol.app.vault.EnvFile
import kotlin.math.ln

/** A secret found in a text: where it is (the text is not kept here), what kind, and a variable name that suits it. */
class SecretFinding(val kind: String, val start: Int, val end: Int, val suggestedName: String)

/**
 * Looks at what the user is about to send or paste: does part of it look like a key, token or password? Known prefixes first, then an assignment
 * such as `API_KEY=...`, then long random-looking words. It errs towards asking: the question is cheap, a key in a chat is not.
 */
object SecretGuard {
    private class Rule(val kind: String, val name: String, val re: Regex, val group: Int = 0)

    private val rules = listOf(
        Rule("pem", "PRIVATE_KEY", Regex("""-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----(?:[\s\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----)?""")),
        Rule("anthropic", "ANTHROPIC_API_KEY", Regex("""\bsk-ant-[A-Za-z0-9_-]{20,}""")),
        Rule("openai", "OPENAI_API_KEY", Regex("""\bsk-(?:proj-|svcacct-|admin-)?[A-Za-z0-9_-]{32,}""")),
        Rule("aws", "AWS_ACCESS_KEY_ID", Regex("""\b(?:AKIA|ASIA)[A-Z0-9]{16}\b""")),
        Rule("github", "GITHUB_TOKEN", Regex("""\bgh[pousr]_[A-Za-z0-9]{36,}\b|\bgithub_pat_[A-Za-z0-9_]{22,}""")),
        Rule("gitlab", "GITLAB_TOKEN", Regex("""\bglpat-[A-Za-z0-9_-]{20,}""")),
        Rule("stripe", "STRIPE_KEY", Regex("""\b[sr]k_(?:live|test)_[A-Za-z0-9]{16,}""")),
        Rule("slack", "SLACK_TOKEN", Regex("""\bxox[abprs]-[A-Za-z0-9-]{10,}""")),
        Rule("google", "GOOGLE_API_KEY", Regex("""\bAIza[0-9A-Za-z_-]{35}""")),
        //: an address with the password in it (postgres://user:pass@host/db, redis:// mongodb+srv:// https://user:pw@host); a placeholder ($VAR, <pw>, {pw}, %s) is no secret
        Rule("dburl", "DATABASE_URL", Regex("""\b[A-Za-z][A-Za-z0-9+.-]{1,20}://[^\s:/@]+:(?![\$<{%])[^\s@/]+@[^\s"'<>]+""")),
        Rule("jwt", "JWT_TOKEN", Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}""")),
    )

    /** `NAME=value` where the name says it is a secret. Group 1 = the name, group 2 = the value. */
    private val assignment = Regex("""(?i)\b([A-Z0-9_]*(?:SECRET|TOKEN|PASSWORD|PASSWD|API_?KEY|PRIVATE_KEY|ACCESS_KEY)[A-Z0-9_]*)\s*[=:]\s*["']?([^\s"']{12,})""")
    private val word = Regex("""(?<![A-Za-z0-9_+=/.:-])[A-Za-z0-9_+=-]{32,}(?![A-Za-z0-9_+=/.:-])""")

    fun find(text: String): List<SecretFinding> {
        val all = mutableListOf<SecretFinding>()
        for (r in rules) for (m in r.re.findAll(text)) all += SecretFinding(r.kind, m.range.first, m.range.last + 1, r.name)
        for (m in assignment.findAll(text)) {
            val v = m.groups[2]!!
            if (v.value.startsWith("$") || v.value.startsWith("<") || v.value.startsWith("{") || !(v.value.any { it.isDigit() } && v.value.any { it.isLetter() })) continue
            val n = m.groupValues[1].uppercase().takeIf { EnvFile.validName(it) } ?: "SECRET_VALUE"
            all += SecretFinding("assignment", v.range.first, v.range.last + 1, n)
        }
        for (m in word.findAll(text)) if (randomLooking(m.value)) all += SecretFinding("random", m.range.first, m.range.last + 1, "SECRET_VALUE")
        // overlaps: the one that starts first wins, then the longer
        val kept = mutableListOf<SecretFinding>()
        for (f in all.sortedWith(compareBy({ it.start }, { -(it.end - it.start) }))) if (kept.isEmpty() || f.start >= kept.last().end) kept += f
        return kept
    }

    /** Mixed case and digits, not a hash (hex), and as unpredictable as a made-up key (not a long word or a name in camel case). */
    private fun randomLooking(w: String): Boolean {
        if (!(w.any { it.isUpperCase() } && w.any { it.isLowerCase() } && w.any { it.isDigit() })) return false
        val counts = w.groupingBy { it }.eachCount()
        val bits = -counts.values.sumOf { c -> val p = c.toDouble() / w.length; p * ln(p) / ln(2.0) }
        return bits >= 4.6
    }

    /** [text] with each finding replaced by `$NAME`: the first gets [name], the next ones [name]_2, [name]_3 ... */
    fun replace(text: String, findings: List<SecretFinding>, name: String): String =
        replace(text, findings) { i -> if (i == 0) name else "${name}_${i + 1}" }

    fun replace(text: String, findings: List<SecretFinding>, nameOf: (Int) -> String): String {
        val sb = StringBuilder(); var at = 0
        for ((i, f) in findings.sortedBy { it.start }.withIndex()) { sb.append(text, at, f.start).append('$').append(nameOf(i)); at = f.end }
        return sb.append(text, at, text.length).toString()
    }

    /** The first four characters: enough to recognise it, not enough to use it. */
    fun preview(text: String, f: SecretFinding): String = text.substring(f.start, minOf(f.end, f.start + 4)) + "\u2026"
}

enum class DangerReason { DELETE_ALL, PIPE_TO_SHELL, DISK_WRITE, FORK_BOMB, PERMISSIONS_ROOT, DROP_DATA }

/** Commands that can destroy a machine or run unseen code: they get a plain-words warning before they go to the instance (or into the terminal). */
object DangerGuard {
    private val rm = Regex("""(?<![\w-])rm\s+([^;&|\n]*)""")
    private val wide = setOf("/", "/*", "~", "~/", "~/*", "\$HOME", "\$HOME/", "\${HOME}", "*", ".", "..", "./", "./*", "/home", "/etc", "/usr", "/var", "/root", "/bin", "/boot", "/lib")
    private val pipe = listOf(
        Regex("""\b(?:curl|wget)\b[^\n|;]*\|\s*(?:sudo\s+(?:-\S+\s+)*)?(?:ba|z|da|k)?sh\b"""),
        Regex("""\b(?:ba|z)?sh\s+<\(\s*(?:curl|wget)\b"""),
        Regex("""\b(?:ba|z)?sh\s+-c\s+["']?\$\(\s*(?:curl|wget)\b"""),
    )
    private val disk = listOf(
        Regex("""\bdd\b[^\n;|]*\bof=/dev/(?!null\b|zero\b|stdout\b|stderr\b|tty)"""),
        Regex("""(?<![\w.-])mkfs(?:\.\w+)?\s"""),
        Regex(""">\s*/dev/(?:sd|nvme|hd|vd|mmcblk)\w*"""),
    )
    private val forkBomb = Regex(""":\s*\(\)\s*\{\s*:\s*\|\s*:\s*&\s*\}\s*;\s*:""")
    private val rootRights = Regex("""\b(?:chmod|chown)\s+-[a-zA-Z]*R[a-zA-Z]*\s+\S+\s+/(?:\*)?(?:\s|$)""")
    private val drop = Regex("""(?i)\bdrop\s+(?:database|schema|table)\b""")

    fun find(text: String): DangerReason? {
        for (m in rm.findAll(text)) {
            val args = m.groupValues[1].trim().split(Regex("\\s+"))
            val flags = args.filter { it.startsWith("-") }
            val recursive = flags.any { it == "--recursive" || (!it.startsWith("--") && (it.contains('r') || it.contains('R'))) }
            if ((recursive && args.any { !it.startsWith("-") && it in wide }) || "--no-preserve-root" in flags) return DangerReason.DELETE_ALL
        }
        if (pipe.any { it.containsMatchIn(text) }) return DangerReason.PIPE_TO_SHELL
        if (disk.any { it.containsMatchIn(text) }) return DangerReason.DISK_WRITE
        if (forkBomb.containsMatchIn(text)) return DangerReason.FORK_BOMB
        if (rootRights.containsMatchIn(text)) return DangerReason.PERMISSIONS_ROOT
        if (drop.containsMatchIn(text)) return DangerReason.DROP_DATA
        return null
    }
}

sealed interface Verdict {
    data object Fine : Verdict
    class Secret(val findings: List<SecretFinding>) : Verdict
    class Danger(val reason: DangerReason) : Verdict
}

/** What to do with a text before it is sent or pasted: a secret comes first (it cannot be taken back), then a dangerous command. */
object Guard {
    /** What one edit of the chat field put in at once (a paste), or null if it is only typing (fewer than [MIN_PASTE] new characters in one step). */
    fun pasted(before: String, after: String): String? {
        val grown = after.length - before.length
        if (grown < MIN_PASTE) return null
        var head = 0
        while (head < before.length && before[head] == after[head]) head++
        var tail = 0
        while (tail < before.length - head && before[before.length - 1 - tail] == after[after.length - 1 - tail]) tail++
        return after.substring(head, after.length - tail)
    }

    const val MIN_PASTE = 20

    fun check(text: String): Verdict {
        val s = SecretGuard.find(text)
        if (s.isNotEmpty()) return Verdict.Secret(s)
        DangerGuard.find(text)?.let { return Verdict.Danger(it) }
        return Verdict.Fine
    }
}
