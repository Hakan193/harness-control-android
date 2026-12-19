package io.harnesscontrol.app.core

/**
 * The colours of the app as hue, saturation %, lightness %, made from the hex tables of [ThemaWerte] (0.9.5: look "Ruhe"). A test compares them with the hex values of the draft (bilder/0.9.5-entwurf/2/system.md).
 */
object AppPalette {
    /** Light: warm paper, dark amber as the accent (the look "Ruhe" in light, 0.9.5). The hex values are in [ThemaWerte.HELL]. */
    val light: Map<String, Hsl> = ThemaWerte.HELL.mapValues { rgbToHsl(it.value) }

    /** Dark: warm dark greys and the one gold (the look "Ruhe"). The hex values are in [ThemaWerte.DUNKEL]. */
    val dark: Map<String, Hsl> = ThemaWerte.DUNKEL.mapValues { rgbToHsl(it.value) }

    fun rgb(dark: Boolean, token: String): Int = hslToRgb((if (dark) this.dark else light).getValue(token))
}
