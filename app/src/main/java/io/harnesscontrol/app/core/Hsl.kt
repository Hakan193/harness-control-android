package io.harnesscontrol.app.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** A colour as CSS writes it: hue in degrees, saturation and lightness in percent. */
data class Hsl(val h: Double, val s: Double, val l: Double)

/** CSS hsl() to 0xRRGGBB (no alpha), rounded per channel. */
fun hslToRgb(c: Hsl): Int {
    val s = c.s / 100.0
    val l = c.l / 100.0
    val k = (1 - abs(2 * l - 1)) * s
    val hp = ((c.h % 360.0) + 360.0) % 360.0 / 60.0
    val x = k * (1 - abs(hp % 2 - 1))
    val (r1, g1, b1) = when {
        hp < 1 -> Triple(k, x, 0.0)
        hp < 2 -> Triple(x, k, 0.0)
        hp < 3 -> Triple(0.0, k, x)
        hp < 4 -> Triple(0.0, x, k)
        hp < 5 -> Triple(x, 0.0, k)
        else -> Triple(k, 0.0, x)
    }
    val m = l - k / 2
    fun ch(v: Double) = ((v + m) * 255).roundToInt().coerceIn(0, 255)
    return (ch(r1) shl 16) or (ch(g1) shl 8) or ch(b1)
}

/** 0xRRGGBB to CSS hsl(); the inverse of [hslToRgb] (without rounding, so that [hslToRgb] gives the same colour back). */
fun rgbToHsl(rgb: Int): Hsl {
    val r = (rgb shr 16 and 0xFF) / 255.0; val g = (rgb shr 8 and 0xFF) / 255.0; val b = (rgb and 0xFF) / 255.0
    val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = mx - mn
    val l = (mx + mn) / 2
    if (d == 0.0) return Hsl(0.0, 0.0, l * 100)
    val s = d / (1 - abs(2 * l - 1))
    val h = when (mx) { r -> ((g - b) / d + 6) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 } * 60
    return Hsl(h, s * 100, l * 100)
}
