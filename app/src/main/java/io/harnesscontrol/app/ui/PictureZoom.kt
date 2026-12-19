package io.harnesscontrol.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * 0.9.5 (zooming worked only sometimes, and one finger could not move the picture): the gestures of the picture viewer in ONE place.
 * Before, three things competed for the fingers (the library `zoomable`, the vertical `draggable` of the page and the pager's own scroll), and a layer around all of them consumed every touch. The library decides once per gesture
 * whether it takes it (Zoomable.kt `canConsumeGesture`, kept in `consumeGesture` until the next touch down) and drops the gesture when anything consumes during the main pass (DetectZoomableGestures.kt `awaitTouchSlop`, the check of
 * the final pass). Here the decision is made at every event, and nobody else listens: the pager does not scroll by itself (`userScrollEnabled = false`), it is moved from here when the picture is at its edge.
 * The principle: two fingers always zoom, one finger moves a zoomed picture and only at its edge turns the page.
 */

/** The arithmetic of zooming and moving, on plain numbers (so the unit tests can run it). The picture is drawn fitted into the area and then scaled around the middle of the area and shifted by an offset. */
object ZoomMath {
    /** The size the picture has when it is fitted into [area] (whole, centred); the area itself if the size of the picture is not known yet. */
    fun fitSize(content: Size, area: Size): Size {
        if (content.width <= 0f || content.height <= 0f) return area
        val s = minOf(area.width / content.width, area.height / content.height)
        return Size(content.width * s, content.height * s)
    }

    /** How far the picture may be shifted from the middle at [scale] so that its edge does not pass the edge of the area (0 on an axis where it is smaller than the area). */
    fun maxOffset(fit: Size, area: Size, scale: Float): Offset = Offset(max(fit.width * scale - area.width, 0f) / 2f, max(fit.height * scale - area.height, 0f) / 2f)

    fun clamp(o: Offset, max: Offset) = Offset(o.x.coerceIn(-max.x, max.x), o.y.coerceIn(-max.y, max.y))

    /** The offset after the scale went from [scale] to [newScale] with the point of the picture under [focus] (counted from the middle of the area) staying where it is. */
    fun zoomAbout(offset: Offset, scale: Float, newScale: Float, focus: Offset): Offset = focus - (focus - offset) * (newScale / scale)

    /** [offset] moved by [delta] within [max]: the new offset and what did not fit (the part that goes on to the page). */
    fun pan(offset: Offset, delta: Offset, max: Offset): Pair<Offset, Offset> {
        val want = offset + delta
        val now = clamp(want, max)
        return now to (want - now)
    }
}

/** What a finger does at or above these speeds (dp/s, so that it is the same on every screen; the gestures multiply by the density of the screen): a zoomed picture runs on after the finger; a page turns although it was not dragged a third of its width.
 * From 650 dp/s a flick turns the page; from 100 dp/s (280 px/s on a phone of 450 dpi) a zoomed picture runs on after the finger. */
const val ZOOM_FLING_MIN_DP = 100f
const val PAGE_FLING_MIN_DP = 650f

/** A page turns when it was dragged over this part of its width, or flicked; a pull to close needs this many dp before the picture follows,
 * and the drag must be mostly vertical (twice as far down as sideways); a page turn must be clearly sideways (this many dp more across than down). In between nothing happens until the finger decides. */
const val PAGE_DRAG_FRACTION = 1f / 3f
const val PULL_START_DP = 30f
const val PULL_VERTICAL_RATIO = 2f
const val PAGE_LEAD_DP = 12f

/** While two fingers pinch, the picture may go a bit past its limits (like a rubber band); when they let go it springs back to the limit. */
const val PINCH_MIN = 0.5f
const val PINCH_MAX = ZOOM_MAX * 1.5f

/** Starts fast and slows down (used for the double tap and the spring back): 1 - (1 - t)^3. */
val ZoomCurve = Easing { t -> 1f - (1f - t) * (1f - t) * (1f - t) }

/** Which page a dragged or flicked page lands on: [vx] is the finger's speed in px/s ([density] = px per dp; negative = to the left = next), [drag] how far the page was dragged towards the next one (negative = the previous), [size] the width of a page. */
fun pageTarget(start: Int, drag: Float, vx: Float, size: Float, count: Int, density: Float = 1f): Int {
    return when {
        vx < -PAGE_FLING_MIN_DP * density -> start + 1
        vx > PAGE_FLING_MIN_DP * density -> start - 1
        size > 0f && drag > size * PAGE_DRAG_FRACTION -> start + 1
        size > 0f && drag < -size * PAGE_DRAG_FRACTION -> start - 1
        else -> start
    }.coerceIn(0, (count - 1).coerceAtLeast(0))
}

/** Scale and shift of the picture of one page, and what is needed to compute them. [area] and [content] are set by the page (its size, the size of the decoded picture). */
@Stable
class PictureZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var area by mutableStateOf(Size.Zero)
    var content by mutableStateOf(Size.Zero)

    /** Only a picture that is there can be zoomed or moved. */
    val ready: Boolean get() = area.width > 0f && area.height > 0f && content.width > 0f && content.height > 0f
    val zoomed: Boolean get() = isZoomed(scale)

    /** Pinched past a limit (smaller than the whole picture, larger than [ZOOM_MAX]): it has to spring back. */
    val pastLimit: Boolean get() = scale < 1f - 0.001f || scale > ZOOM_MAX + 0.001f

    private fun bound(s: Float) = ZoomMath.maxOffset(ZoomMath.fitSize(content, area), area, s)

    fun reset() { scale = 1f; offset = Offset.Zero }

    private fun put(s: Float, o: Offset) { scale = s; offset = ZoomMath.clamp(o, bound(s)) }

    /** Two or more fingers: scale by [zoom] around [focus] (from the middle of the area), then move by [pan]. */
    fun pinch(focus: Offset, zoom: Float, pan: Offset) {
        if (!ready) return
        val s = (scale * zoom).coerceIn(PINCH_MIN, PINCH_MAX)
        put(s, ZoomMath.zoomAbout(offset, scale, s, focus) + pan)
    }

    /** One finger: moves the picture by [delta] as far as its edges allow; returns what was left over. */
    fun pan(delta: Offset): Offset {
        if (!ready) return delta
        val (now, over) = ZoomMath.pan(offset, delta, bound(scale))
        offset = now
        return over
    }

    suspend fun animateTo(s: Float, o: Offset, ms: Int) {
        val s0 = scale; val o0 = offset
        val target = ZoomMath.clamp(o, bound(s))
        Animatable(0f).animateTo(1f, tween(ms, easing = ZoomCurve)) { put(s0 + (s - s0) * value, o0 + (target - o0) * value) }
    }

    /** Double tap: all the way out, or [DOUBLE_TAP_SCALE] times around the tapped point ([focus] from the middle of the area). */
    suspend fun toggle(focus: Offset) {
        if (zoomed) animateTo(1f, Offset.Zero, DOUBLE_TAP_MS)
        else animateTo(DOUBLE_TAP_SCALE, ZoomMath.zoomAbout(offset, scale, DOUBLE_TAP_SCALE, focus), DOUBLE_TAP_MS)
    }

    /** After the pinch: back to the nearest limit, a picture that was made smaller to the whole picture, one that was made larger around the point between the fingers ([focus] from the middle of the area). */
    suspend fun springBack(focus: Offset) {
        val s = scale.coerceIn(1f, ZOOM_MAX)
        animateTo(s, if (s <= 1f) Offset.Zero else ZoomMath.zoomAbout(offset, scale, s, focus), DOUBLE_TAP_MS)
    }

    /** The picture runs on after the finger let go, slowing down, and stops at its edges. */
    suspend fun fling(v: Offset) {
        coroutineScope {
            launch { Animatable(offset.x).animateDecay(v.x, exponentialDecay()) { offset = ZoomMath.clamp(Offset(value, offset.y), bound(scale)) } }
            launch { Animatable(offset.y).animateDecay(v.y, exponentialDecay()) { offset = ZoomMath.clamp(Offset(offset.x, value), bound(scale)) } }
        }
    }
}

/** What the gestures act on and tell: the zoom of the page that is shown, the pager, and the viewer (tap, pull down). */
class PictureGestures(
    val zoom: () -> PictureZoomState,
    val pager: PagerState,
    val scope: CoroutineScope,
    val onTap: () -> Unit,
    val onPull: (Float) -> Unit,
    val onPullEnd: (dy: Float, velocityY: Float) -> Unit,
) {
    private var motion: Job? = null
    /** A motion (the spring back after a pinch) is still running: the fingers that are down wait for it. */
    val busy: Boolean get() = motion?.isActive == true
    fun stopMotion() { motion?.cancel(); motion = null }
    fun launchMotion(block: suspend () -> Unit) { stopMotion(); motion = scope.launch { block() } }
}

/** One touch from the first finger down to the last up: which of the things a finger can do it does now. Decided at every event, except the axis of ONE finger on a picture that is not zoomed (pull down or turn the page). */
internal class PictureGestureRun(private val g: PictureGestures, private val z: PictureZoomState, private val slop: Float, private val dp: Float = 1f) {
    enum class Axis { NONE, PULL, PAGE, FREE }
    var past = false
        private set
    var maxPointers = 1
    var axis = Axis.NONE
        private set
    private var multi = false
    private var pull = 0f
    private var pageDrag = 0f
    private var pageStart = -1
    private var total = Offset.Zero
    private var focus = Offset.Zero

    /** Two or more fingers: always a zoom (and a move of the centre), whatever the first finger did before. */
    fun pinch(centroid: Offset, zoom: Float, pan: Offset) {
        multi = true; past = true; axis = Axis.FREE
        if (pull != 0f) { pull = 0f; g.onPull(0f) } // a pull that began gives way to the zoom
        focus = centroid - z.area.center
        z.pinch(focus, zoom, pan)
    }

    /** The count of fingers on the picture went from two or more down to one or none: a picture pinched past its limit springs back now, the finger that stays waits until it has. */
    fun pinchEnds() { if (z.pastLimit) g.launchMotion { z.springBack(focus) } }

    /** One finger on a picture that is not zoomed decides late: clearly down (twice as far as across, past [PULL_START_DP], the pull counts from there) it pulls, clearly sideways it turns the page, in between it waits. */
    private fun decide(): Axis = when {
        z.zoomed || multi -> Axis.FREE
        abs(total.y) > abs(total.x) * PULL_VERTICAL_RATIO && abs(total.y) >= PULL_START_DP * dp -> Axis.PULL
        abs(total.x) > abs(total.y) + PAGE_LEAD_DP * dp -> Axis.PAGE
        else -> Axis.NONE
    }

    fun one(pan: Offset) {
        if (g.busy) return
        total += pan
        var use = pan
        if (axis == Axis.NONE) {
            if (!past && total.getDistance() <= slop) return
            past = true
            axis = decide()
            if (axis == Axis.NONE) return
            use = if (axis == Axis.PULL) Offset.Zero else total
        }
        when (axis) {
            Axis.PULL -> { pull = (pull + use.y).coerceAtLeast(0f); g.onPull(pull) }
            Axis.PAGE -> page(-use.x)
            Axis.FREE -> free(use)
            Axis.NONE -> Unit
        }
    }

    /** A zoomed picture follows the finger in every direction; what its edge does not take turns the page, the same finger goes on. */
    private fun free(p: Offset) {
        if (pageDrag != 0f) { page(-p.x); return }
        val over = z.pan(p)
        if (over.x != 0f) page(-over.x)
    }

    private fun page(d: Float) {
        if (pageStart < 0) pageStart = g.pager.currentPage
        val next = pageDrag + d
        if (pageDrag != 0f && next * pageDrag <= 0f) { g.pager.dispatchRawDelta(-pageDrag); pageDrag = 0f; return } // back where it started: the picture is the finger's again
        pageDrag += g.pager.dispatchRawDelta(d)
    }

    fun end(v: Velocity) {
        when {
            g.busy -> Unit
            z.pastLimit -> pinchEnds()
            axis == Axis.PULL && pull > 0f -> g.onPullEnd(pull, v.y)
            pageDrag != 0f -> settle(v.x)
            axis == Axis.FREE && z.ready && z.zoomed && hypot(v.x, v.y) > ZOOM_FLING_MIN_DP * dp -> g.launchMotion { z.fling(Offset(v.x, v.y)) }
        }
    }

    /** The page that was dragged lands: on the neighbour if it was dragged over a third of its width or flicked, else back. */
    private fun settle(vx: Float) {
        val target = pageTarget(pageStart, pageDrag, vx, g.pager.layoutInfo.pageSize.toFloat(), g.pager.pageCount, dp)
        g.scope.launch { g.pager.animateScrollToPage(target) }
    }
}

internal suspend fun PointerInputScope.detectPictureGestures(g: PictureGestures) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    g.stopMotion()
    val run = PictureGestureRun(g, g.zoom(), viewConfiguration.touchSlop, density)
    val tracker = VelocityTracker().also { it.addPosition(down.uptimeMillis, down.position) }
    var last = down
    var fingers = 1
    do {
        val event = awaitPointerEvent()
        run.maxPointers = max(run.maxPointers, event.changes.count { it.pressed })
        val live = event.changes.count { it.pressed && it.previousPressed }
        val centroid = event.calculateCentroid(useCurrent = true)
        if (live != fingers) { // the centre jumps from between two fingers to one: that is no speed, so the speed tracker starts over when a finger comes
            if (live > 0) tracker.resetTracking() // not at the last finger up: its speed is what the page turn and the run-on need
            if (fingers >= 2 && live < 2) run.pinchEnds() // before the finger that stays is looked at: it waits for the spring back
            fingers = live
        }
        if (live >= 2) run.pinch(centroid, event.calculateZoom(), event.calculatePan()) else if (live == 1) run.one(event.calculatePan())
        if (centroid.isSpecified) tracker.addPosition(event.changes[0].uptimeMillis, centroid)
        event.changes.forEach { if (it.positionChanged()) it.consume() }
        last = event.changes[0]
    } while (event.changes.any { it.pressed })
    run.end(tracker.calculateVelocity())
    if (!run.past && run.maxPointers == 1) afterTap(g, down, last)
}

/** A finger that touched and let go without moving: a single tap, or, when a second touch follows quickly and does not move either, a double tap (zoom in on that point, or out again). */
private suspend fun AwaitPointerEventScope.afterTap(g: PictureGestures, down: PointerInputChange, up: PointerInputChange) {
    if (up.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) return
    val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown(requireUnconsumed = false) }
    if (second == null) { g.onTap(); return }
    var moved = false
    do {
        val e = awaitPointerEvent()
        if (e.changes.any { (it.position - second.position).getDistance() > viewConfiguration.touchSlop }) moved = true
    } while (e.changes.any { it.pressed })
    val z = g.zoom()
    if (!moved && z.ready) g.launchMotion { z.toggle(second.position - z.area.center) }
}
