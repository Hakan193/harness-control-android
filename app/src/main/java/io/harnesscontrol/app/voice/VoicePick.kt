package io.harnesscontrol.app.voice

/** One voice of the phone's speech engine, as far as the choice needs it. [tag] is its locale (de-DE), [quality] Android's 100..500, [network] needs the internet, [installed] false while its data is not downloaded. */
data class TtsVoice(val name: String, val tag: String, val quality: Int, val network: Boolean, val installed: Boolean)

/** Android's quality steps (VERY_LOW 100 .. VERY_HIGH 500) as 1..5. */
fun qualityStep(quality: Int): Int = (quality / 100).coerceIn(1, 5)

/** The voices that may read [lang] now, the best first: the language's own country before the others, then quality, then the phone's own voice before a network one, then the name. Offline, network voices are left out. */
fun candidates(voices: List<TtsVoice>, lang: VoiceLang, online: Boolean): List<TtsVoice> {
    val l = lang.locale
    return voices.filter { it.installed && (online || !it.network) && java.util.Locale.forLanguageTag(it.tag).language == l.language }
        .sortedWith(compareByDescending<TtsVoice> { java.util.Locale.forLanguageTag(it.tag).country == l.country }.thenByDescending { it.quality }.thenBy { it.network }.thenBy { it.name })
}

/** The voice to read [lang] with: [chosen] (by name) while it is usable, else the best candidate; null if there is none (then the engine keeps the voice it has). */
fun pickVoice(voices: List<TtsVoice>, lang: VoiceLang, online: Boolean, chosen: String?): TtsVoice? {
    val c = candidates(voices, lang, online)
    return c.firstOrNull { it.name == chosen } ?: c.firstOrNull()
}
