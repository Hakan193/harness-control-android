package io.harnesscontrol.app.ui

/** 0.9.2 F1: the rules of the picture viewer (3x on a double tap within 250 ms; the picture follows the finger down and closes beyond a sixth of the height). The gestures themselves are in PictureZoom.kt (0.9.5; the library zoomable is gone). */
const val DOUBLE_TAP_SCALE = 3f
const val DOUBLE_TAP_MS = 250
const val DISMISS_FRACTION = 1f / 6f
const val DISMISS_FLING_DP = 430f // dp/s downwards (1200 px/s on a phone of 450 dpi): a quick flick closes even before the distance is reached; in dp so that it feels the same on every screen
const val ZOOMED_ABOVE = 1.01f
const val ZOOM_MAX = 6f

fun doubleTapTarget(scale: Float): Float = if (isZoomed(scale)) 1f else DOUBLE_TAP_SCALE

fun isZoomed(scale: Float): Boolean = scale > ZOOMED_ABOVE

/** [dy] and [viewH] in px, [velocityY] in px/s, [density] = px per dp of the screen. */
fun shouldDismiss(dy: Float, velocityY: Float, viewH: Float, density: Float = 1f): Boolean = dy > 0f && (dy > viewH * DISMISS_FRACTION || velocityY > DISMISS_FLING_DP * density)

/** 1 at rest, falling to 0.2 when the picture was pulled half the window height down: the chat shines through while it is pulled. */
fun backdropAlpha(dy: Float, viewH: Float): Float = if (viewH <= 0f) 1f else 1f - 0.8f * (dy / (viewH / 2f)).coerceIn(0f, 1f)

/** 0.9.5: the picture of the chat flies out of its place in the bubble to the full view and back. The times are those of the other motions of the app (opening slower than closing). */
const val FLIGHT_OPEN_MS = 300
const val FLIGHT_CLOSE_MS = 220

/** Where the pictures of the chat are on the screen right now (window coordinates), by the id of their file: the viewer starts there and ends there. Written by the pictures in the bubbles while they are shown. */
object ViewerOrigins {
    private val places = HashMap<String, androidx.compose.ui.geometry.Rect>()
    fun put(id: String, r: androidx.compose.ui.geometry.Rect) { places[id] = r }
    fun get(id: String?): androidx.compose.ui.geometry.Rect? = id?.let { places[it] }
    fun remove(id: String) { places.remove(id) }
}

/** The place a picture of [cw] x [ch] takes in an area of [aw] x [ah] when it is fitted in whole (as `ContentScale.Fit` centres it). */
fun fitRect(cw: Float, ch: Float, aw: Float, ah: Float): androidx.compose.ui.geometry.Rect {
    if (cw <= 0f || ch <= 0f) return androidx.compose.ui.geometry.Rect(0f, 0f, aw, ah)
    val s = minOf(aw / cw, ah / ch)
    val w = cw * s; val h = ch * s
    return androidx.compose.ui.geometry.Rect((aw - w) / 2f, (ah - h) / 2f, (aw + w) / 2f, (ah + h) / 2f)
}

/** Scale and shift (top left corner as the pivot) that put the picture, resting in [fit], at stage [p] of its way from [origin] (0) to [fit] (1). */
class Flight(val scale: Float, val tx: Float, val ty: Float)

fun flightTransform(origin: androidx.compose.ui.geometry.Rect, fit: androidx.compose.ui.geometry.Rect, p: Float): Flight {
    val q = p.coerceIn(0f, 1f)
    fun mix(a: Float, b: Float) = a + (b - a) * q
    val s = if (fit.width <= 0f) 1f else mix(origin.width, fit.width) / fit.width
    return Flight(s, mix(origin.left, fit.left) - fit.left * s, mix(origin.top, fit.top) - fit.top * s)
}
