package io.harnesscontrol.app.core

/**
 * 0.9.5, setting "Uhr hinter Nachrichten" (wanted the clock well visible and the bubbles translucent; the draft "Ruhe", chose it calm): quiet (the draft, from the factory), medium, strong.
 * [calm]: opacity of the clock behind messages; [light]: the share the hands and the brightest parts (the balance rim) are dimmed to on top of that (1 = not dimmed); [veil]: how much of the screen colour lies over it behind the text of answers; [bubble]: opacity of the own bubble (below 1 the clock shows through).
 * ClockStrengthTest keeps 4.5:1 for the text in every step: in quiet the text lies bare on the clock (the dimming is what holds it), in medium and strong it lies on a veil or a bubble.
 */
enum class ClockStrength(val key: String, val calm: Float, val light: Float, val veil: Float, val bubble: Float) {
    QUIET("quiet", ThemaWerte.UHR_RUHIG, ThemaWerte.UHR_HELL_RUHIG, ThemaWerte.TEXT_SCHLEIER, ThemaWerte.BLASE_DECKKRAFT),
    MEDIUM("medium", ThemaWerte.UHR_MITTEL, ThemaWerte.UHR_HELL_VOLL, ThemaWerte.TEXT_SCHLEIER_MITTEL, ThemaWerte.BLASE_MITTEL),
    STRONG("strong", ThemaWerte.UHR_KRAEFTIG, ThemaWerte.UHR_HELL_VOLL, ThemaWerte.TEXT_SCHLEIER_KRAEFTIG, ThemaWerte.BLASE_KRAEFTIG);

    companion object {
        /** What was kept; anything else (nothing yet, a damaged value) is the factory setting. */
        fun ofKey(key: String?): ClockStrength = entries.firstOrNull { it.key == key } ?: QUIET
    }
}
