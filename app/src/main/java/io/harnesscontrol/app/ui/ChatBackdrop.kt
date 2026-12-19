package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import io.harnesscontrol.app.core.ClockModel
import io.harnesscontrol.app.core.UhrwerkForm
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import io.harnesscontrol.app.core.FunktionSchalterB
import io.harnesscontrol.app.core.effectsReduced
import io.harnesscontrol.app.core.motionReduced
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.harnesscontrol.app.core.AppPalette
import io.harnesscontrol.app.core.BgKind
import io.harnesscontrol.app.core.ChatBg
import io.harnesscontrol.app.core.TimeFormat
import io.harnesscontrol.app.core.ClockTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The premium clock: black, gold. Drawn with the canvas, no pictures. */
val ClockGold = Color(ClockModel.GOLD)
val ClockGoldLight = Color(ClockModel.GOLD_LIGHT)
val ClockGoldDark = Color(ClockModel.GOLD_DARK)

/**
 * What is drawn behind the messages. The clock and the gradient only move while the app is in front: the clock once a minute (the hands glide over to the new
 * minute), the gradient five times a second at most; in the background nothing runs. [imageDir] holds the pictures of the backgrounds.
 */
@Composable
fun ChatBackdrop(bg: ChatBg, chatKey: String?, imageDir: File, imageName: String, modifier: Modifier = Modifier, calm: Boolean = false, calmAlpha: Float = CLOCK_CALM, calmLight: Float = ThemaWerte.UHR_HELL_RUHIG, paused: () -> Boolean = { false }) {
    Box(modifier.fillMaxSize()) {
        when (bg.kind) {
            BgKind.CLOCK -> PremiumClock(bg.clock, bg.digital, calm, paused, calmAlpha, calmLight)
            BgKind.GRADIENT -> SlowGradient()
            BgKind.SOLID -> Box(Modifier.fillMaxSize().background(Color(bg.color)))
            BgKind.PATTERN -> PatternBackground(Color(bg.color), bg.pattern)
            BgKind.IMAGE -> PictureBackground(File(imageDir, imageName))
        }
    }
}

@Composable
private fun PatternBackground(base: Color, pattern: Int) {
    val dark = ChatBg.luminance(base.value.shr(32).toInt()) < 0.45
    val ink = if (dark) Color.White.copy(alpha = ThemaWerte.MUSTER_TINTE_DUNKEL) else Color.Black.copy(alpha = ThemaWerte.MUSTER_TINTE_HELL)
    Canvas(Modifier.fillMaxSize().background(base)) {
        val step = 34.dp.toPx()
        when (pattern) {
            0 -> { var y = step / 2; while (y < size.height) { var x = step / 2 + (if (((y / step).toInt()) % 2 == 0) 0f else step / 2); while (x < size.width) { drawCircle(ink, 2.2.dp.toPx(), Offset(x, y)); x += step }; y += step } }
            1 -> { var x = -size.height; while (x < size.width) { drawLine(ink, Offset(x, 0f), Offset(x + size.height, size.height), 1.5.dp.toPx()); x += step }; }
            2 -> { var x = 0f; while (x < size.width) { drawLine(ink, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx()); x += step }; var y = 0f; while (y < size.height) { drawLine(ink, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()); y += step } }
            else -> { var y = 0f; var row = 0; while (y < size.height + step) { var x = if (row % 2 == 0) 0f else step / 2; while (x < size.width + step) { drawLine(ink, Offset(x, y), Offset(x + step / 2, y + step / 2), 1.5.dp.toPx()); drawLine(ink, Offset(x + step / 2, y + step / 2), Offset(x + step, y), 1.5.dp.toPx()); x += step }; y += step / 2; row++ } }
        }
    }
}

@Composable
private fun PictureBackground(file: File) {
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file.path, file.lastModified()) {
        value = withContext(Dispatchers.IO) { if (file.isFile) BitmapFactory.decodeFile(file.path)?.asImageBitmap() else null }
    }
    Box(Modifier.fillMaxSize().background(Color(ThemaWerte.BILD_HINTERGRUND_GRUND))) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = ThemaWerte.BILD_ABDUNKELN))) // the picture is dimmed so that text on it can be read
    }
}

/** A slow drift between the colours of the palette: the angle of the gradient moves, nothing else. */
@Composable
private fun SlowGradient() {
    var phase by remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { delay(200); phase = (phase + 0.0025f) % 1f } } }
    val c1 = Color(ThemaWerte.opak(AppPalette.rgb(true, "background"))); val c2 = Color(ThemaWerte.opak(AppPalette.rgb(true, "card"))); val c3 = Color(ThemaWerte.opak(AppPalette.rgb(true, "primary"))).copy(alpha = 0.55f)
    Canvas(Modifier.fillMaxSize()) {
        val a = phase * 2 * PI.toFloat(); val r = size.maxDimension
        val start = Offset(size.width / 2 + cos(a) * r / 2, size.height / 2 + sin(a) * r / 2); val end = Offset(size.width - start.x, size.height - start.y)
        drawRect(Brush.linearGradient(listOf(c1, c2, c3, c2, c1), start, end))
    }
}

/** The colours of one clock theme. */
internal data class ClockStyle(
    val backdrop: Color, val face: Color, val rim: Color, val line: Color, val lineLight: Color, val lineDark: Color, val roman: Color,
    val hand: Color, val handLight: Color, val handDark: Color, val cavity: Color,
    val lightK: Float = 1f, // 0.9.5: the share the brightest tone (T_LIGHT) is dimmed to behind messages
)

private fun styleOf(theme: ClockTheme): ClockStyle = when (theme) {
    ClockTheme.GOLD -> ClockStyle(Color.Black, Color.Black, Color(0xFF2A2A2A), ClockGold, ClockGoldLight, ClockGoldDark, ClockGold, ClockGold, ClockGoldLight, ClockGoldDark, Color(0xFF060606))
    ClockTheme.COPPER -> {
        fun c(token: String) = Color(0xFF000000.toInt() or AppPalette.rgb(true, token))
        val accent = c("primary")
        ClockStyle(c("background"), c("background"), c("border"), accent, accent.copy(red = (accent.red + 0.2f).coerceAtMost(1f), green = (accent.green + 0.2f).coerceAtMost(1f), blue = (accent.blue + 0.15f).coerceAtMost(1f)), accent.copy(red = accent.red * 0.6f, green = accent.green * 0.6f, blue = accent.blue * 0.6f), accent, accent, c("foreground"), accent.copy(red = accent.red * 0.6f, green = accent.green * 0.6f, blue = accent.blue * 0.6f), c("card"))
    }
    ClockTheme.MINIMAL -> ClockStyle(Color.Black, Color.Black, Color(0xFF1A1A1A), Color(0xFFE8E8E8), Color.White, Color(0xFF9A9A9A), Color.White, Color(0xFFEDEDED), Color.White, Color(0xFFB0B0B0), Color.Black)
    ClockTheme.CLASSIC -> ClockStyle(Color(0xFFE6E2DA), Color(0xFFF8F6F1), Color(0xFF1A1A1A), Color(0xFF1A1A1A), Color(0xFF3A3A3A), Color(0xFF000000), Color(0xFF1A1A1A), Color(0xFF1A1A1A), Color(0xFF3A3A3A), Color(0xFF000000), Color(0xFFF8F6F1))
}

/** Minutes of the local day with the fraction of the minute (seconds count). */
private fun minutesNow(): Double = java.time.LocalTime.now().let { it.hour * 60.0 + it.minute + it.second / 60.0 + it.nano / 6.0e10 }

/** Seconds of the local day with the fraction: the movement is a function of this time. */
private fun secondsNow(): Double = java.time.LocalTime.now().toNanoOfDay() / 1.0e9

/** The time of a still picture (switch off, "remove animations"): the whole minute (the hands move once a minute), where the balance stands at its turning point. */
private fun stillSeconds(): Double = Math.floor(secondsNow() / 60.0) * 60.0

/**
 * The clock background. Themes: GOLD (the standard, after the template of the owner), COPPER (the colours of the app), MINIMAL (fine strokes, no numerals), CLASSIC (white dial, black numerals).
 * The gold and the copper clock have a Swiss lever movement (balance with hairspring, lever, escape wheel, train; see core/Uhrwerk.kt); no clock has a seconds hand. The time as digits is optional.
 * Cost: the dial is drawn once, the hands when the minute changes, the movement 30 times a second, and all of it only while the app is in front; with the switch off or "remove animations" the movement is a still picture.
 */
@Composable
fun PremiumClock(theme: ClockTheme = ClockTheme.GOLD, showDigital: Boolean = false, calm: Boolean = false, paused: () -> Boolean = { false }, calmAlpha: Float = CLOCK_CALM, calmLight: Float = ThemaWerte.UHR_HELL_RUHIG) {
    val strength by androidx.compose.animation.core.animateFloatAsState(if (calm) calmAlpha else CLOCK_FULL, tween(400), label = "clockDim")
    val handsLight by androidx.compose.animation.core.animateFloatAsState(if (calm) calmLight else 1f, tween(400), label = "handsDim") // 0.9.5: behind messages the hands are dimmed on their own (ClockStrength.light)
    val owner = LocalLifecycleOwner.current
    val minutes = remember { minutesNow() }
    val minuteAngle = remember { Animatable(ClockModel.minuteHandDegrees(minutes.toInt().toDouble()).toFloat()) }
    val hourAngle = remember { Animatable(ClockModel.hourHandDegrees(minutes.toInt().toDouble()).toFloat()) }
    var wholeMinute by remember { mutableLongStateOf(minutes.toLong()) } // counts on, so that the hands never jump back at midnight
    var shown by remember { mutableStateOf(java.time.LocalDateTime.now()) }
    val ctx = LocalContext.current
    val powerSave = rememberPowerSave()
    val moving = theme.hasMovement && FunktionSchalterB.an(ctx, FunktionSchalterB.UHRWERK) && !motionReduced(ctx) && !effectsReduced(FunktionSchalterB.an(ctx, FunktionSchalterB.EFFEKTE), powerSave) // switched off, "remove animations" or power saver with "reduce effects": a still picture, the hands move once a minute
    var t by remember { mutableDoubleStateOf(stillSeconds()) }
    val pausedNow by rememberUpdatedState(paused)
    LaunchedEffect(owner, moving) { // one beat of the clock for every part: the system time, read at most ClockBeat.WORK_FPS times a second, only while the app is in front
        if (!moving) { t = stillSeconds(); return@LaunchedEffect }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { // 0.9.5: RESUMED, not STARTED: a system dialog or a permission window over the app pauses the activity (it is still started), and nothing is drawn behind it
            // 0.9.5: the movement stands where it is (no redraw) while the list is scrolled, the keyboard is up or slides, or a picture covers the chat; it goes on from the real time afterwards. The question is asked
            // here, in the flow, not in the composition: a scroll starting and stopping does not recompose the chat
            snapshotFlow { pausedNow() }.collectLatest { standing ->
                if (!standing) {
                    var last = 0L
                    while (true) withFrameNanos { n -> if (ClockBeat.due(n, last)) { last = n; t = secondsNow() } }
                }
            }
        }
    }
    LaunchedEffect(owner, theme.hasMovement, moving) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val m = minutesNow(); if (!moving) t = stillSeconds(); shown = java.time.LocalDateTime.now()
                val step = ((m.toLong() - wholeMinute % 1440 + 1440) % 1440)
                if (step != 0L) {
                    wholeMinute += step
                    val goal = minuteAngle.value + step * 6f
                    launch { minuteAngle.animateTo(goal, tween(1200)) }
                    launch { hourAngle.animateTo(hourAngle.value + step * 0.5f, tween(1200)) }
                }
                delay(1_000L)
            }
        }
    }
    val style = remember(theme, calm, calmLight) { styleOf(theme).let { if (calm) it.copy(lightK = calmLight) else it } } // the balance rim and the other brightest parts of the movement are dimmed in the pictures of the parts (once, when the first message comes)
    val measurer = rememberTextMeasurer()
    Box(Modifier.fillMaxSize().background(style.backdrop), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxSize().padding(bottom = if (calm) 0.dp else 128.dp).graphicsLayer { alpha = strength }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { // dimmed: the messages on top stay readable
            Box(Modifier.fillMaxWidth(0.96f).aspectRatio(1f)) {
                // 0.9.5: each part in its own layer. Dial and hands are OFFSCREEN layers: drawn into a texture once (the hands once a minute) and then only laid on as one picture; before, the render thread issued the ~150 draw
                // commands of the dial again with every tick of the movement. The movement (9 draw commands, see UhrwerkSprites: finished pictures of the parts, only turned) changes 30 times a second, so it gets the small square round its parts (MOVEMENT_SHARE of the dial):
                // the area that is redrawn, and with it everything that lies on top (the bubbles), shrinks to under half.
                Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) { drawDial(theme, style, measurer) } // reads no state: drawn once
                if (theme.hasMovement) Box(Modifier.fillMaxSize(MOVEMENT_SHARE).align(Alignment.Center).graphicsLayer { }.uhrwerk(style) { t })
                Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; alpha = handsLight }) { drawHands(theme, style, hourAngle.value, minuteAngle.value) }
            }
            if (showDigital) {
                Text(TimeFormat.hm(shown.toLocalTime()), color = style.roman, fontSize = 36.sp, fontWeight = FontWeight.Light, letterSpacing = 4.sp)
                Text(TimeFormat.weekdayDate(shown.toLocalDate()), color = style.roman.copy(alpha = 0.65f), fontSize = 13.sp, letterSpacing = 1.sp)
            }
        }
    }
}

/** A small still picture of a clock theme at ten past ten, for the choice in the background dialog. */
@Composable
fun ClockPreview(theme: ClockTheme, modifier: Modifier = Modifier) {
    val style = remember(theme) { styleOf(theme) }
    val measurer = rememberTextMeasurer()
    Box(modifier.background(style.backdrop, androidx.compose.foundation.shape.CircleShape)) {
        Canvas(Modifier.fillMaxSize()) { drawDial(theme, style, measurer); if (theme.hasMovement) drawUhrwerk(style, 10 * 3600.0 + 10 * 60); drawHands(theme, style, 10 * 30f + 5f, 60f) }
    }
}

/** How strong the clock shows: fully in an empty chat, dimmed to half as soon as there are messages on it (the bubbles are translucent, see ChatBg.BUBBLE_ALPHA). */
const val CLOCK_FULL = ThemaWerte.UHR_VOLL
const val CLOCK_CALM = ThemaWerte.UHR_RUHIG


private fun DrawScope.p(r: Float, deg: Double): Offset = center.let { c -> ClockModel.point(c.x.toDouble(), c.y.toDouble(), r.toDouble(), deg).let { Offset(it.first.toFloat(), it.second.toFloat()) } }

private fun DrawScope.drawDial(theme: ClockTheme, st: ClockStyle, measurer: androidx.compose.ui.text.TextMeasurer) {
    val c = center; val R = minOf(size.width, size.height) / 2f
    // case: a thin rim, the face inside it
    drawCircle(st.rim, R); drawCircle(st.face, R * 0.985f)
    when (theme) {
        ClockTheme.MINIMAL -> {
            for (i in 0 until 60) { val big = i % 5 == 0; drawLine(st.line.copy(alpha = if (big) 0.85f else 0.35f), p(R * (if (big) 0.86f else 0.91f), i * 6.0), p(R * 0.95f, i * 6.0), (if (big) 1.6f else 0.8f).dp.toPx()) }
            return
        }
        ClockTheme.CLASSIC -> {
            for (i in 0 until 60) { val big = i % 5 == 0; drawLine(st.line.copy(alpha = if (big) 1f else 0.6f), p(R * (if (big) 0.84f else 0.90f), i * 6.0), p(R * 0.95f, i * 6.0), (if (big) 2.2f else 0.9f).dp.toPx()) }
            for (h in 1..12) {
                val a = h * 30.0; val at = p(R * 0.72f, a)
                val res = measurer.measure(h.toString(), TextStyle(color = st.roman, fontSize = with(this) { (R * 0.14f).toSp() }, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium))
                drawText(res, topLeft = Offset(at.x - res.size.width / 2f, at.y - res.size.height / 2f))
            }
            return
        }
        else -> Unit
    }
    // 0.9.5 (draft "Ruhe"): two thin circles, the minute ring (every fifth stroke an hour stroke), twelve roman numerals on the ring 0.745; no minute numbers, no inner ring. Measures: ClockModel.
    drawCircle(st.face, R)
    val hairline = 1.1f // the thinnest line that still shows (the preview does the same)
    drawCircle(st.line, R * ClockModel.RIM_OUTER.toFloat(), style = Stroke(maxOf(R * 0.007f, hairline))); drawCircle(st.line.copy(alpha = 0.8f), R * ClockModel.RIM_INNER.toFloat(), style = Stroke(maxOf(R * 0.0022f, hairline)))
    for (i in 0 until 60) {
        val hour = i % 5 == 0
        val from = if (hour) ClockModel.HOUR_FROM else ClockModel.MINUTE_FROM; val to = if (hour) ClockModel.HOUR_TO else ClockModel.MINUTE_TO
        drawLine(st.line.copy(alpha = if (hour) 1f else 0.75f), p(R * from.toFloat(), i * 6.0), p(R * to.toFloat(), i * 6.0), maxOf(R * (if (hour) 0.009f else 0.0026f), hairline))
    }
    for ((h, text) in ClockModel.ROMAN.withIndex()) {
        val at = p(R * ClockModel.ROMAN_RING.toFloat(), ClockModel.hourDegrees(h))
        val size = R * ClockModel.ROMAN_SIZE.toFloat()
        val res = measurer.measure(text, TextStyle(color = st.roman.copy(alpha = ClockModel.ROMAN_ALPHA), fontSize = with(this) { size.toSp() }, fontFamily = HcSerif, fontWeight = FontWeight.SemiBold))
        // the ink (the capitals) sits on the ring, centred: the baseline is half a cap height below the centre
        drawText(res, topLeft = Offset(at.x - res.size.width / 2f, at.y + size * ClockModel.ROMAN_CAP / 2000f - res.firstBaseline))
    }
    // the opening of the movement
    val hole = R * ClockModel.CAVITY.toFloat()
    drawCircle(Brush.radialGradient(listOf(st.cavity.copy(red = (st.cavity.red + 0.06f).coerceAtMost(1f), green = (st.cavity.green + 0.06f).coerceAtMost(1f), blue = (st.cavity.blue + 0.06f).coerceAtMost(1f)), st.cavity), c, hole), hole); drawCircle(st.line.copy(alpha = 0.55f), hole, style = Stroke(1.2.dp.toPx()))
    // a faint reflection of the glass: a pale sheen across the upper left
    clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, R * 0.985f)) }) {
        drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.07f), Color.Transparent, Color.Transparent), Offset(c.x - R, c.y - R), Offset(c.x + R * 0.2f, c.y + R * 0.2f)))
    }
}

private fun DrawScope.drawHands(theme: ClockTheme, st: ClockStyle, hourDeg: Float, minuteDeg: Float) {
    val c = center; val R = minOf(size.width, size.height) / 2f
    if (theme == ClockTheme.MINIMAL || theme == ClockTheme.CLASSIC) {
        val w = if (theme == ClockTheme.MINIMAL) 1.8.dp.toPx() else 3.2.dp.toPx()
        rotate(hourDeg, c) { drawLine(st.hand, Offset(c.x, c.y + R * 0.06f), Offset(c.x, c.y - R * 0.48f), w * 1.5f, StrokeCap.Round) }
        rotate(minuteDeg, c) { drawLine(st.handLight, Offset(c.x, c.y + R * 0.08f), Offset(c.x, c.y - R * 0.74f), w, StrokeCap.Round) }
        drawCircle(st.hand, R * 0.03f, c); drawCircle(st.face, R * 0.011f, c)
        return
    }
    // 0.9.5: filled dauphine hands from the shapes of UhrwerkForm (the same list the preview draws): light and dark flank, a thin dark edge, a hub with a pin; on top of everything, in their own layer
    val k = R / 1000f; val minWidth = 1.1f / k
    withTransform({ translate(c.x, c.y); scale(k, k, Offset.Zero) }) {
        rotate(hourDeg, Offset.Zero) { for (s in UhrwerkForm.hourHand()) drawShape(st, s, minWidth) }
        rotate(minuteDeg, Offset.Zero) { for (s in UhrwerkForm.minuteHand()) drawShape(st, s, minWidth) }
    }
}
