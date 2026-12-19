package io.harnesscontrol.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.CompositionLocalProvider
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.AppPalette
import io.harnesscontrol.app.core.ThemaWerte

private fun c(dark: Boolean, token: String) = Color(ThemaWerte.opak(AppPalette.rgb(dark, token)))

/** Green for "reachable": not part of the Material roles. */
val LocalOk = staticCompositionLocalOf { Color(ThemaWerte.OK_GRUEN) }

/** Colours of the look "Ruhe" that Material has no role for: the third text grade (time, labels, placeholders) and the gold edge of the permission card. */
class HcExtra(val text3: Color, val goldEdge: Color)
val LocalHcExtra = staticCompositionLocalOf { HcExtra(Color(ThemaWerte.opak(ThemaWerte.DUNKEL.getValue("text3"))), Color(ThemaWerte.opak(ThemaWerte.DUNKEL.getValue("goldRand")))) }

/** 0.9.5: how strong the clock shows behind messages (setting "Clock behind messages"); the chat reads it for the clock, the veil behind answers and the own bubble. */
val LocalClockStrength = staticCompositionLocalOf { io.harnesscontrol.app.core.ClockStrength.QUIET }

/** Short access to the named colours: `Hc.gold` is the one colour that means "you can or must act here". */
object Hc {
    val gold: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
    val onGold: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary
    val text2: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val text3: Color @Composable get() = LocalHcExtra.current.text3
    val goldEdge: Color @Composable get() = LocalHcExtra.current.goldEdge
    val line: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outlineVariant
    val line2: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outline
    val field: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceVariant // s2
    val ownBubble: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primaryContainer // s3
}

/** The terminal stays dark in both themes, in the dark palette's colours. */
val TerminalBackground = c(true, "background")
val TerminalForeground = c(true, "foreground")

private fun scheme(dark: Boolean): ColorScheme {
    val bg = c(dark, "background"); val fg = c(dark, "foreground"); val card = c(dark, "card")
    val primary = c(dark, "primary"); val onPrimary = c(dark, "primaryForeground")
    val muted = c(dark, "muted"); val mutedFg = c(dark, "mutedForeground")
    val accent = c(dark, "accent"); val border = c(dark, "border"); val input = c(dark, "input")
    val destructive = c(dark, "destructive"); val onDestructive = c(dark, "destructiveForeground")
    val common = ColorSchemeParts(bg, fg, card, primary, onPrimary, muted, mutedFg, accent, border, input, destructive, onDestructive)
    return if (dark) common.dark() else common.light()
}

private class ColorSchemeParts(
    val bg: Color, val fg: Color, val card: Color, val primary: Color, val onPrimary: Color, val muted: Color, val mutedFg: Color,
    val accent: Color, val border: Color, val input: Color, val destructive: Color, val onDestructive: Color,
) {
    // surface = the sand ground, cards and dialogs = the card colour, "variant" = muted; outlines use the stronger input colour
    fun light() = lightColorScheme(
        primary = primary, onPrimary = onPrimary, primaryContainer = accent, onPrimaryContainer = fg,
        secondary = muted, onSecondary = fg, secondaryContainer = muted, onSecondaryContainer = fg,
        tertiary = mutedFg, onTertiary = card, tertiaryContainer = accent, onTertiaryContainer = fg,
        background = bg, onBackground = fg, surface = bg, onSurface = fg, surfaceVariant = muted, onSurfaceVariant = mutedFg,
        surfaceTint = primary, inverseSurface = fg, inverseOnSurface = bg, inversePrimary = primary,
        error = destructive, onError = onDestructive, errorContainer = muted, onErrorContainer = fg,
        outline = input, outlineVariant = border, scrim = Color.Black,
        surfaceBright = card, surfaceDim = muted, surfaceContainerLowest = card, surfaceContainerLow = card,
        surfaceContainer = card, surfaceContainerHigh = card, surfaceContainerHighest = muted,
    )

    fun dark() = darkColorScheme(
        primary = primary, onPrimary = onPrimary, primaryContainer = accent, onPrimaryContainer = fg,
        secondary = muted, onSecondary = fg, secondaryContainer = muted, onSecondaryContainer = fg,
        tertiary = mutedFg, onTertiary = bg, tertiaryContainer = accent, onTertiaryContainer = fg,
        background = bg, onBackground = fg, surface = bg, onSurface = fg, surfaceVariant = muted, onSurfaceVariant = mutedFg,
        surfaceTint = primary, inverseSurface = fg, inverseOnSurface = bg, inversePrimary = primary,
        error = destructive, onError = onDestructive, errorContainer = muted, onErrorContainer = fg,
        outline = input, outlineVariant = border, scrim = Color.Black,
        surfaceBright = card, surfaceDim = bg, surfaceContainerLowest = bg, surfaceContainerLow = card,
        surfaceContainer = card, surfaceContainerHigh = card, surfaceContainerHighest = muted,
    )
}

@OptIn(ExperimentalTextApi::class)
private fun family(res: Int) = FontFamily(
    listOf(400, 500, 600).map { w -> Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w))) },
)

private val Geist by lazy { family(R.font.geist) }
private val Literata by lazy { family(R.font.literata) }
private val GeistMono by lazy { family(R.font.geist_mono) }

/** The code font of the look "Ruhe": commands, code blocks, inline code. */
val HcMono: FontFamily get() = GeistMono

/** The serif of the answers, headings and names. */
val HcSerif: FontFamily get() = Literata

/**
 * Look "Ruhe": Literata (serif, semi-bold) for headings, names and the answers of the agent; Geist for the operation (own message, fields, buttons, time, labels).
 * Sizes in sp with the line height from the draft; the small side values (time, sender, labels) are 14 sp so that they step back; everything scales with the system font size (up to 200 %).
 */
private fun typography(): Typography {
    val d = Typography()
    fun st(s: TextStyle, f: FontFamily, w: Int, size: Int, line: Int, track: Float = 0f) = s.copy(fontFamily = f, fontWeight = FontWeight(w), fontSize = size.sp, lineHeight = line.sp, letterSpacing = track.em)
    val label = Premium.LABEL_TRACKING_EM
    return Typography(
        displayLarge = st(d.displayLarge, Literata, 600, 40, 46, -0.015f), displayMedium = st(d.displayMedium, Literata, 600, 36, 42, -0.015f), displaySmall = st(d.displaySmall, Literata, 600, 30, 36, -0.01f),
        headlineLarge = st(d.headlineLarge, Literata, 600, 36, 42, -0.015f), headlineMedium = st(d.headlineMedium, Literata, 600, 24, 30), headlineSmall = st(d.headlineSmall, Literata, 600, 23, 30),
        titleLarge = st(d.titleLarge, Literata, 600, 19, 24), titleMedium = st(d.titleMedium, Literata, 600, 18, 24), titleSmall = st(d.titleSmall, Geist, 500, 16, 22),
        bodyLarge = st(d.bodyLarge, Geist, 400, 17, 26), bodyMedium = st(d.bodyMedium, Geist, 400, 15, 22), bodySmall = st(d.bodySmall, Geist, 400, 14, 20),
        labelLarge = st(d.labelLarge, Geist, 600, 17, 22, label), labelMedium = st(d.labelMedium, Geist, 500, 14, 18, label), labelSmall = st(d.labelSmall, Geist, 500, 14, 18, label),
    )
}

// 0.9.5 look "Ruhe": one language of forms (ThemaWerte.ECKE_*): 7 (checkbox, inline code), 14 (code block, thumbnails), 24 (cards, search), 28 (dialogs)
internal val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(ThemaWerte.ECKE_MINI.dp), small = RoundedCornerShape(Premium.RADIUS_SMALL.dp), medium = RoundedCornerShape(Premium.RADIUS_CARD.dp),
    large = RoundedCornerShape(Premium.RADIUS_CARD.dp), extraLarge = RoundedCornerShape(Premium.RADIUS_BIG.dp),
)

@Composable
fun AppTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOk provides c(dark, "ok"), LocalHcExtra provides HcExtra(c(dark, "text3"), c(dark, "goldRand"))) {
        MaterialTheme(colorScheme = scheme(dark), typography = typography(), shapes = AppShapes, content = content)
    }
}
