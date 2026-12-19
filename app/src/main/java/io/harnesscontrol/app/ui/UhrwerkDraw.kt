package io.harnesscontrol.app.ui

import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import io.harnesscontrol.app.core.Uhrwerk
import io.harnesscontrol.app.core.UhrwerkForm
import io.harnesscontrol.app.core.UhrwerkForm.CIRCLE
import io.harnesscontrol.app.core.UhrwerkForm.LINE
import io.harnesscontrol.app.core.UhrwerkForm.Shape
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/**
 * 0.9.5: the Swiss lever movement of [Uhrwerk] built from finished pictures. Every part that turns (barrel, four wheels with their pinions, lever, balance) is drawn ONCE into its own bitmap from the shapes of
 * [UhrwerkForm.layers]; each frame only lays the bitmaps on, turned about their pivots: 7 images, the hairspring (one path of 401 points, the only thing drawn anew) and the cover (plate ring, cock, bridge, jewels, screws, stud
 * as one image) = 9 draw commands a frame instead of about 142 (0.9.4: 8 wheels x 2 paths with gradients, 32 spokes, ...). The pictures are made at [SPRITE_SS] times the pixels and laid on at 1 / [SPRITE_SS] (mip-mapped
 * filter), so the hairlines stay crisp after the turn. Built again only when the size or the style changes ([drawWithCache]); everything is a function of the time handed to [draw].
 */
internal class UhrwerkSprites(private val st: ClockStyle, private val radius: Float, private val density: Density, private val dir: LayoutDirection) {
    private class Sprite(val image: ImageBitmap, val id: String, val px: Float, val py: Float)

    private val k = radius / 1000f * Uhrwerk.SCALE.toFloat() // pixels a model unit (the dial is 1 000 units in radius, the model is drawn SCALE times larger)
    private val parts: List<Sprite> = UhrwerkForm.layers().map { build(it.shapes, it.id, it.px.toFloat() * k, it.py.toFloat() * k) }
    private val cover: Sprite = build(UhrwerkForm.plate() + UhrwerkForm.cover(), "cover", 0f, 0f)
    private val spring = Path()
    private val hair = max(1.3f * k, 1.1f)

    private fun extent(shapes: List<Shape>): Double {
        var m = 1.0
        for (s in shapes) for (c in s.contours) {
            if (s.kind == CIRCLE) m = max(m, hypot(c[0], c[1]) + c[2] + s.width)
            else for (i in 0 until c.size step 2) m = max(m, hypot(c[i], c[i + 1]) + s.width)
        }
        return m + 3
    }

    private fun build(shapes: List<Shape>, id: String, px: Float, py: Float): Sprite {
        val rmax = extent(shapes).toFloat(); val n = ceil(2 * rmax * k * SPRITE_SS).toInt().let { it + it % 2 }.coerceAtLeast(2)
        val image = ImageBitmap(n, n)
        CanvasDrawScope().draw(density, dir, Canvas(image), Size(n.toFloat(), n.toFloat())) {
            withTransform({ translate(n / 2f, n / 2f); scale(k * SPRITE_SS, k * SPRITE_SS, Offset.Zero) }) { for (s in shapes) drawShape(st, s, 1.1f / (k * SPRITE_SS)) }
        }
        return Sprite(image, id, px, py)
    }

    private fun DrawScope.put(s: Sprite, deg: Float) = withTransform({ translate(center.x + s.px, center.y + s.py); rotate(deg, Offset.Zero); scale(1f / SPRITE_SS, 1f / SPRITE_SS, Offset.Zero) }) {
        val w = s.image.width; val h = s.image.height // even sizes: the pivot is exactly the middle
        drawImage(s.image, IntOffset.Zero, IntSize(w, h), IntOffset(-w / 2, -h / 2), IntSize(w, h), filterQuality = FilterQuality.Medium)
    }

    /** One frame at [t] (seconds since midnight) into the square of the movement (the pivot of the dial is the centre of the scope). */
    fun draw(scope: DrawScope, t: Double) = with(scope) {
        val s = Uhrwerk.state(t); val ang = UhrwerkForm.angles(s.n, s.phi, s.psi)
        for (p in parts) put(p, ang.getValue(p.id).toFloat())
        val h = UhrwerkForm.hairspring(s.psi); val bx = center.x + Uhrwerk.B.x.toFloat() * k; val by = center.y + Uhrwerk.B.y.toFloat() * k
        spring.reset(); spring.moveTo(bx + h[0].toFloat() * k, by + h[1].toFloat() * k)
        for (i in 2 until h.size step 2) spring.lineTo(bx + h[i].toFloat() * k, by + h[i + 1].toFloat() * k)
        drawPath(spring, st.line, style = Stroke(hair, join = StrokeJoin.Round))
        put(cover, 0f)
    }

    companion object {
        /** Pixels of a picture of a part per pixel on the screen. */
        const val SPRITE_SS = 2f
        /** The ruby of the pallets and jewels (the one colour besides gold; dark and small). */
        val RUBY = Color(UhrwerkForm.RUBY_ARGB)
    }
}

/** The colour of a tone of [UhrwerkForm] in the clock style [st]. */
internal fun toneOf(st: ClockStyle, t: Int): Color = when (t) {
    UhrwerkForm.T_PLATE -> st.cavity
    UhrwerkForm.T_SHADE -> lerp(st.backdrop, st.lineDark, 0.2f)
    UhrwerkForm.T_BODY -> st.lineDark
    UhrwerkForm.T_GOLD -> st.line
    UhrwerkForm.T_LIGHT -> st.lineLight.let { it.copy(alpha = it.alpha * st.lightK) }
    UhrwerkForm.T_RUBY -> UhrwerkSprites.RUBY
    UhrwerkForm.T_HAND_L -> st.handLight
    UhrwerkForm.T_HAND_D -> st.hand
    UhrwerkForm.T_EDGE -> st.cavity
    else -> Color(0xFF080706)
}

/** One shape in dial units; [minWidth] keeps hairlines at one pixel. */
internal fun DrawScope.drawShape(st: ClockStyle, s: Shape, minWidth: Float) {
    val w = max(s.width.toFloat(), minWidth); val fill = if (s.fill >= 0) toneOf(st, s.fill).let { it.copy(alpha = it.alpha * s.alpha.toFloat()) } else null
    val line = if (s.stroke >= 0) toneOf(st, s.stroke).let { it.copy(alpha = it.alpha * s.alpha.toFloat()) } else null
    when (s.kind) {
        CIRCLE -> { val c = s.contours[0]; val o = Offset(c[0].toFloat(), c[1].toFloat()); if (fill != null) drawCircle(fill, c[2].toFloat(), o); if (line != null) drawCircle(line, c[2].toFloat(), o, style = Stroke(w)) }
        LINE -> { val c = s.contours[0]; drawLine(line ?: return, Offset(c[0].toFloat(), c[1].toFloat()), Offset(c[2].toFloat(), c[3].toFloat()), w, StrokeCap.Round) }
        else -> {
            val p = Path().apply {
                fillType = PathFillType.EvenOdd
                for (c in s.contours) { moveTo(c[0].toFloat(), c[1].toFloat()); for (i in 2 until c.size step 2) lineTo(c[i].toFloat(), c[i + 1].toFloat()); close() }
            }
            if (fill != null) drawPath(p, fill); if (line != null) drawPath(p, line, style = Stroke(w, join = StrokeJoin.Round, cap = StrokeCap.Round))
        }
    }
}


/**
 * The movement of [t] as a modifier: the pictures are made once per size and style, every draw only lays them on. [t] is read in the draw phase (the state read invalidates the drawing, not the composition).
 * The size of the node is the square of the movement ([MOVEMENT_SHARE] of the dial), the dial's radius is its half side divided by that share.
 */
internal fun Modifier.uhrwerk(st: ClockStyle, t: () -> Double): Modifier = drawWithCache {
    val sprites = UhrwerkSprites(st, size.minDimension / MOVEMENT_SHARE / 2f, this, layoutDirection)
    onDrawBehind { sprites.draw(this, t()) }
}

/** A still picture (preview, the pictures of the settings) at [t]; builds the pictures for this one call, so not for a running clock: use [uhrwerk]. */
internal fun DrawScope.drawUhrwerk(st: ClockStyle, t: Double, radius: Float = minOf(size.width, size.height) / 2f) {
    UhrwerkSprites(st, radius, this, layoutDirection).draw(this, t)
}
