package io.harnesscontrol.app.voice

/** The two languages of dictation and reading aloud. [tag] is the IETF tag the system recognizer and speech engine take. */
enum class VoiceLang(val tag: String) {
    DE("de-DE"), EN("en-US");

    val locale: java.util.Locale get() = java.util.Locale.forLanguageTag(tag)

    companion object {
        fun ofTag(tag: String?): VoiceLang? = entries.firstOrNull { it.tag == tag }
        /** German if the phone is set to German, English otherwise. */
        fun forDevice(language: String): VoiceLang = if (language == "de") DE else EN
    }
}

/** Puts [spoken] after [existing]: spoken punctuation becomes marks, the first word of a sentence gets a capital letter. */
fun applySpoken(existing: String, spoken: String, lang: VoiceLang): String {
    val words = spoken.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return existing
    val marks = MARKS.getValue(lang)
    val sb = StringBuilder(existing)
    var i = 0
    while (i < words.size) {
        val one = words[i].lowercase()
        val two = if (i + 1 < words.size) one + " " + words[i + 1].lowercase() else null
        val cmd = two?.let { marks[it] } ?: marks[one]
        i += if (two != null && marks[two] != null) 2 else 1
        if (cmd != null) {
            while (sb.isNotEmpty() && (sb.last() == ' ' || sb.last() == '\t')) sb.setLength(sb.length - 1)
            sb.append(cmd)
        } else {
            val capital = startsSentence(sb)
            if (sb.isNotEmpty() && !sb.last().isWhitespace()) sb.append(' ')
            val w = words[i - 1]
            sb.append(if (capital) w.replaceFirstChar { it.uppercase() } else w)
        }
    }
    return sb.toString()
}

/** True at the start of the text and after a sentence mark or a line break. */
private fun startsSentence(sb: CharSequence): Boolean {
    val t = sb.trimEnd(' ', '\t')
    return t.isEmpty() || t.last() == '\n' || t.last() in ".!?"
}

private val MARKS: Map<VoiceLang, Map<String, String>> = mapOf(
    VoiceLang.DE to mapOf(
        "punkt" to ".", "komma" to ",", "fragezeichen" to "?", "ausrufezeichen" to "!", "doppelpunkt" to ":", "semikolon" to ";",
        "neue zeile" to "\n", "neuer absatz" to "\n\n",
    ),
    VoiceLang.EN to mapOf(
        "period" to ".", "full stop" to ".", "comma" to ",", "question mark" to "?", "exclamation mark" to "!", "exclamation point" to "!", "colon" to ":", "semicolon" to ";",
        "new line" to "\n", "new paragraph" to "\n\n",
    ),
)
