package io.harnesscontrol.app.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Room a bubble keeps free on the side of its tail (the tail lives inside this strip); the text padding adds it on that side. */
val TAIL_ROOM = 6.dp

/**
 * The outline of a message bubble: a rounded body, and (on the last bubble of a run) a small curved tail that grows out of the bottom corner on the side of the sender:
 * left for others, right for own messages. Without a tail the body is the same size, so all bubbles of a column end on the same line.
 */
class BubbleShape(private val mine: Boolean, private val tail: Boolean) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width; val h = size.height
        val r = with(density) { 16.dp.toPx() }.coerceAtMost(h / 2f); val t = with(density) { TAIL_ROOM.toPx() }
        // drawn for the tail on the left; mirrored for own messages
        val x0 = t
        val path = Path().apply {
            if (!tail) {
                addRoundRect(RoundRect(x0, 0f, w, h, CornerRadius(r)))
            } else {
                moveTo(x0 + r, 0f)
                lineTo(w - r, 0f); arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f, 90f, false)
                lineTo(w, h - r); arcTo(Rect(w - 2 * r, h - 2 * r, w, h), 0f, 90f, false)
                lineTo(0f, h) // the bottom edge runs out to the tip of the tail
                quadraticTo(t * 0.7f, h, x0, h - t * 1.8f) // and the tail curves back up into the left edge
                lineTo(x0, r); arcTo(Rect(x0, 0f, x0 + 2 * r, 2 * r), 180f, 90f, false)
                close()
            }
        }
        if (!mine) return Outline.Generic(path)
        val mirror = Matrix().apply { translate(w, 0f); scale(-1f, 1f) }
        path.transform(mirror)
        return Outline.Generic(path)
    }
}
