package io.harnesscontrol.app.core

import io.harnesscontrol.app.core.Uhrwerk.HALF_SPAN
import io.harnesscontrol.app.core.Uhrwerk.PHI_MAX
import io.harnesscontrol.app.core.Uhrwerk.Q_N
import io.harnesscontrol.app.core.Uhrwerk.R_ESC
import io.harnesscontrol.app.core.Uhrwerk.STEP_ESC
import io.harnesscontrol.app.core.Uhrwerk.Z_ESC
import io.harnesscontrol.app.core.Uhrwerk.rad
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import io.harnesscontrol.app.core.Uhrwerk.deg
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * 0.9.5: the shapes of the movement as plain numbers (closed polygons, x0 y0 x1 y1 ... in dial units, round the part's own axis), so that the same shapes can be tested, drawn by Compose and by the preview pictures.
 * The wheels have involute teeth (module m, 20 degrees), the escape wheel and the pallets are derived from the motion itself: the working face of a pallet is the path of the tooth tip seen from the lever.
 */
object UhrwerkForm {
    const val ALPHA = 20.0 // pressure angle of the involute teeth
    const val TOOTH = 0.47 // tooth thickness at the pitch circle, as a share of the pitch (the rest is the gap and the play)

    private fun inv(x: Double) = tan(x) - x

    /** A toothed wheel as one polygon, tooth 0 centred on angle 0, teeth counted clockwise on the screen. [add] and [ded] are addendum and dedendum in modules. */
    fun gearOutline(z: Int, m: Double, add: Double, ded: Double): DoubleArray {
        val rp = z * m / 2; val rb = rp * cos(rad(ALPHA)); val ra = rp + add * m; val rr = rp - ded * m
        val half = TOOTH * PI / z
        fun flank(r: Double) = half + inv(rad(ALPHA)) - inv(acos((rb / r).coerceAtMost(1.0))) // half angle of the tooth at radius r (rad)
        val out = ArrayList<Double>()
        fun add(r: Double, a: Double) { out.add(r * cos(a)); out.add(r * sin(a)) }
        val r0 = max(rb, rr)
        for (i in 0 until z) {
            val c = 2 * PI * i / z
            if (rr < r0) add(rr, c - flank(r0))
            for (j in 0..6) { val r = r0 + (ra - r0) * j / 6; add(r, c - flank(r)) }
            add(ra, c); // tip centre (keeps the shape of a rounded tip)
            for (j in 6 downTo 0) { val r = r0 + (ra - r0) * j / 6; add(r, c + flank(r)) }
            if (rr < r0) add(rr, c + flank(r0))
            add(rr, c + PI / z)
        }
        return out.toDoubleArray()
    }

    /** The escape wheel (15 club-pointed teeth leaning back) in its own frame: the wheel turns to angle +gamma of the local frame, which is angle -gamma on the screen; tooth i has its tip at -24 i degrees. */
    fun escapeWheelOutline(): DoubleArray {
        val p = 360.0 / Z_ESC; val rr = 0.76 * R_ESC
        val out = ArrayList<Double>()
        fun add(r: Double, gamma: Double) { out.add(r * cos(rad(-gamma))); out.add(r * sin(rad(-gamma))) }
        for (i in 0 until Z_ESC) {
            val g = p * i
            add(rr, g - 0.62 * p)
            for (j in 1..7) { val s = j / 8.0; add(rr + (R_ESC - rr) * s, g - 0.62 * p * (1 - s).pow(1.35)) }
            add(R_ESC, g)
            add(rr, g - 0.07 * p)
            add(rr, g + 0.155 * p)
        }
        return out.toDoubleArray()
    }

    /** A pallet of the lever in the lever's own frame (origin = lever axis, x towards the balance, counter-clockwise like the local frame). [stone] the pallet stone, [arm] the arm to the axis. */
    class Pallet(val stone: DoubleArray, val arm: DoubleArray, val lock: Uhrwerk.P, val nose: Uhrwerk.P)

    val STONE_THICK = 0.12 * R_ESC; val STONE_EXT = 0.30 * R_ESC

    /** The tooth tip at progress [q] of the lever's turn, seen from the lever (origin at the lever axis): this is the working face of the pallet (locking face, then impulse face). [lower] = the pallet at -30 degrees. */
    fun tipInLeverFrame(q: Double, lower: Boolean): Uhrwerk.P {
        val s = if (lower) 1.0 else -1.0
        val phi = s * (-PHI_MAX + 2 * PHI_MAX * q)
        val g = rad(s * -HALF_SPAN + STEP_ESC * Uhrwerk.impulse(q))
        val dx = R_ESC * cos(g) - Uhrwerk.D_EA; val dy = R_ESC * sin(g)
        val c = cos(rad(-phi)); val sn = sin(rad(-phi))
        return Uhrwerk.P(dx * c - dy * sn, dx * sn + dy * c)
    }

    fun pallet(lower: Boolean): Pallet {
        val n = 40
        val path = (0..n).map { tipInLeverFrame(Q_N * it / n, lower) } // lock .. nose
        val p0 = path[0]; val p1 = path[1]
        var dx = p0.x - p1.x; var dy = p0.y - p1.y; val dl = hypot(dx, dy); dx /= dl; dy /= dl
        val s = if (lower) 1.0 else -1.0
        val g0 = rad(s * -HALF_SPAN); val phi0 = s * -PHI_MAX
        val hx = -sin(g0); val hy = cos(g0) // forward direction of the wheel at the tooth, turned into the lever frame
        val hxl = hx * cos(rad(-phi0)) - hy * sin(rad(-phi0)); val hyl = hx * sin(rad(-phi0)) + hy * cos(rad(-phi0))
        var nx = -dy; var ny = dx; if (nx * hxl + ny * hyl < 0) { nx = -nx; ny = -ny }
        val e0 = Uhrwerk.P(p0.x + dx * STONE_EXT, p0.y + dy * STONE_EXT)
        val line = path.reversed() + e0 // nose .. lock .. outer end
        val poly = ArrayList<Double>()
        for (p in line) { poly.add(p.x); poly.add(p.y) }
        for (p in line.reversed()) { poly.add(p.x + nx * STONE_THICK); poly.add(p.y + ny * STONE_THICK) }
        val tip = Uhrwerk.P(e0.x + nx * STONE_THICK / 2, e0.y + ny * STONE_THICK / 2)
        val wx = -tip.y; val wy = tip.x; val wl = hypot(wx, wy) // across the arm
        val w0 = 7.0 * SC; val w1 = STONE_THICK / 2
        val arm = doubleArrayOf(wx / wl * w0, wy / wl * w0, tip.x + wx / wl * w1, tip.y + wy / wl * w1, tip.x - wx / wl * w1, tip.y - wy / wl * w1, -wx / wl * w0, -wy / wl * w0)
        return Pallet(poly.toDoubleArray(), arm, p0, path.last())
    }

    private val SC = Uhrwerk.RP / 34.0 // the fork is drawn for a roller radius of 34 and scaled with it
    val JEWEL_R = 5.5 * SC; val FORK_IN = 100.0 * SC; val FORK_SLOT = 134.0 * SC; val FORK_FLARE = 148.0 * SC; val FORK_END = 158.0 * SC

    /** The fork of the lever (a U round the impulse jewel, the mouth widened so that the jewel runs in and out), lever frame. */
    fun fork(): DoubleArray {
        val s = JEWEL_R + 1.0 * SC; val m = s + 9.0 * SC; val h = 18.0 * SC
        return doubleArrayOf(FORK_IN, -h, FORK_END - 6, -h, FORK_END, -m - SC, FORK_END, -m, FORK_FLARE, -s, FORK_SLOT, -s, FORK_SLOT, s, FORK_FLARE, s, FORK_END, m, FORK_END, m + SC, FORK_END - 6, h, FORK_IN, h)
    }

    /** A point of [poly] (own frame) placed: turned by [deg] degrees clockwise on the screen and moved to ([cx], [cy]). */
    fun place(poly: DoubleArray, cx: Double, cy: Double, deg: Double): DoubleArray {
        val c = cos(rad(deg)); val s = sin(rad(deg)); val o = DoubleArray(poly.size)
        for (i in 0 until poly.size / 2) { val x = poly[2 * i]; val y = poly[2 * i + 1]; o[2 * i] = cx + x * c - y * s; o[2 * i + 1] = cy + x * s + y * c }
        return o
    }

    /** A polygon of the lever frame placed on the dial for the lever angle [phi] (local frame, counter-clockwise). */
    fun leverPoly(poly: DoubleArray, phi: Double): DoubleArray {
        val o = DoubleArray(poly.size); val c = cos(rad(phi)); val s = sin(rad(phi))
        for (i in 0 until poly.size / 2) {
            val x = poly[2 * i]; val y = poly[2 * i + 1]
            val q = Uhrwerk.toScreen(Uhrwerk.D_EA + x * c - y * s, y * c + x * s)
            o[2 * i] = q.x; o[2 * i + 1] = q.y
        }
        return o
    }

    // --- the picture: parts as layers of shapes (the same list is drawn by Compose and by the preview)
    const val T_PLATE = 0; const val T_SHADE = 1; const val T_BODY = 2; const val T_GOLD = 3; const val T_LIGHT = 4; const val T_RUBY = 5; const val T_BLACK = 6
    const val T_HAND_L = 7; const val T_HAND_D = 8; const val T_EDGE = 9 // the hands: light flank, dark flank, the thin dark edge that parts them from what lies below
    const val PATH = 0; const val CIRCLE = 1; const val LINE = 2
    /** The ruby: dark and small, the one colour besides gold (the preview uses the same value). */
    const val RUBY_ARGB = 0xFF7A2F27.toInt()

    /** [contours] closed polygons (even-odd when several), CIRCLE: one contour x y r, LINE: x1 y1 x2 y2. [fill]/[stroke] are tones (-1 = none), [width] in dial units, [alpha] of the whole shape. */
    class Shape(val kind: Int, val contours: List<DoubleArray>, val fill: Int, val stroke: Int, val width: Double, val alpha: Double = 1.0)

    /** A part that turns round ([px], [py]) as one picture; [rot] says what turns it (see UhrwerkLayers.angle). */
    class Layer(val id: String, val px: Double, val py: Double, val shapes: List<Shape>)

    private fun poly(c: DoubleArray, fill: Int, stroke: Int, w: Double, a: Double = 1.0) = Shape(PATH, listOf(c), fill, stroke, w, a)
    private fun disc(x: Double, y: Double, r: Double, fill: Int, stroke: Int, w: Double, a: Double = 1.0) = Shape(CIRCLE, listOf(doubleArrayOf(x, y, r)), fill, stroke, w, a)
    private fun line(x1: Double, y1: Double, x2: Double, y2: Double, tone: Int, w: Double, a: Double = 1.0) = Shape(LINE, listOf(doubleArrayOf(x1, y1, x2, y2)), -1, tone, w, a)

    private fun arc(r: Double, a0: Double, a1: Double, n: Int = 8) = (0..n).map { val a = rad(a0 + (a1 - a0) * it / n); doubleArrayOf(r * cos(a), r * sin(a)) }
    private fun flat(pts: List<DoubleArray>) = pts.flatMap { it.toList() }.toDoubleArray()

    /** The windows between [n] spokes: ring sectors between radius [r0] and [r1], the spokes [sw] units wide (placed at angle [a0] + 360 i / n). */
    fun windows(n: Int, r0: Double, r1: Double, sw: Double, a0: Double): List<DoubleArray> = (0 until n).map { i ->
        val c = a0 + 360.0 * i / n + 180.0 / n; val half = 180.0 / n
        val da1 = deg(sw / 2 / r1); val da0 = deg(sw / 2 / r0)
        flat(arc(r1, c - half + da1, c + half - da1, 10) + arc(r0, c + half - da0, c - half + da0, 6))
    }

    /** A ring band (steps of brightness: the rim of a wheel is lighter than its windows). */
    private fun band(r0: Double, r1: Double, tone: Int, a: Double) = Shape(PATH, listOf(flat(arc(r1, 0.0, 360.0, 72)), flat(arc(r0, 360.0, 0.0, 72))), tone, -1, 0.0, a)

    /** One arbor: the pinion (turned by [pinTurn] against the wheel, below) and the wheel with [spokes] spokes, rim, hub; all round the arbor. */
    private fun wheelLayer(id: String, g: Uhrwerk.Gear, pin: Uhrwerk.Gear?, outline: DoubleArray, pinOutline: DoubleArray?, spokes: Int): Layer {
        val sh = ArrayList<Shape>(); val rp = g.r
        if (pin != null && pinOutline != null) {
            sh.add(poly(place(pinOutline, 0.0, 0.0, pin.phase - g.phase), T_BODY, T_LIGHT, 1.6))
            sh.add(disc(0.0, 0.0, pin.r * 0.45, T_BLACK, T_GOLD, 1.2))
        }
        val root = rp - 1.3 * g.m; val rim = 0.15 * rp
        val contours = arrayListOf(place(outline, 0.0, 0.0, 0.0)); if (spokes > 0) contours.addAll(windows(spokes, 0.2 * rp, root - rim, 0.06 * rp, 90.0))
        sh.add(Shape(PATH, contours, T_SHADE, T_GOLD, 3.2))
        sh.add(disc(0.0, 0.0, root - 3.0, -1, T_LIGHT, 1.0, 0.5))
        if (spokes > 0) { sh.add(band(root - rim, root - 3.0, T_BODY, 0.5)) }
        if (spokes > 0) { sh.add(disc(0.0, 0.0, 0.2 * rp, T_SHADE, T_GOLD, 1.6)); sh.add(disc(0.0, 0.0, 0.06 * rp, T_BLACK, T_LIGHT, 1.0)) }
        return Layer(id, g.c.x, g.c.y, sh)
    }

    fun toothOutline(g: Uhrwerk.Gear): DoubleArray = if (g.z >= 20) gearOutline(g.z, g.m, 0.7, 1.3) else gearOutline(g.z, g.m, 1.15, 1.35)

    private fun barrelLayer(): Layer {
        val g = Uhrwerk.gear("BARREL"); val sh = ArrayList<Shape>(); val rp = g.r; val root = rp - 1.3 * g.m
        sh.add(poly(toothOutline(g), T_SHADE, T_BODY, 3.2))
        sh.add(band(root - 22.0, root - 3.0, T_BODY, 0.5))
        for (f in listOf(0.0, 4.0, 11.0)) sh.add(disc(0.0, 0.0, root - 3.0 - f * 3, -1, T_LIGHT, 1.0, 0.45 - f * 0.02))
        for (i in 0 until 120) { val a = rad(3.0 * i); sh.add(line(0.40 * rp * cos(a), 0.40 * rp * sin(a), (root - 24.0) * cos(a), (root - 24.0) * sin(a), T_BODY, 0.9, 0.22)) } // sun-ray finish
        sh.add(disc(0.0, 0.0, 0.34 * rp, -1, T_BODY, 1.6)); sh.add(disc(0.0, 0.0, 0.30 * rp, -1, T_GOLD, 1.0, 0.4))
        for (i in 0 until 6) { val a = rad(60.0 * i + 30); sh.add(disc(0.62 * rp * cos(a), 0.62 * rp * sin(a), 4.2, T_BODY, T_GOLD, 1.0)); sh.add(line(0.62 * rp * cos(a) - 3, 0.62 * rp * sin(a) - 0.0, 0.62 * rp * cos(a) + 3, 0.62 * rp * sin(a), T_BLACK, 1.2)) }
        sh.add(poly(doubleArrayOf(-9.0, -9.0, 9.0, -9.0, 9.0, 9.0, -9.0, 9.0), T_BODY, T_GOLD, 1.2))
        return Layer("barrel", g.c.x, g.c.y, sh)
    }

    private fun escLayer(): Layer {
        val e = Uhrwerk.gear("PE"); val sh = ArrayList<Shape>()
        sh.add(poly(place(toothOutline(e), 0.0, 0.0, e.phase - Uhrwerk.PH_ESC), T_BODY, T_LIGHT, 1.6)) // the pinion, below
        val contours = arrayListOf(escapeWheelOutline()); contours.addAll(windows(5, 0.24 * R_ESC, 0.62 * R_ESC, 6.0, 90.0))
        sh.add(Shape(PATH, contours, T_SHADE, T_GOLD, 3.4))
        sh.add(disc(0.0, 0.0, 0.62 * R_ESC + 3, -1, T_LIGHT, 1.0, 0.5)); sh.add(band(0.62 * R_ESC + 3, 0.76 * R_ESC - 2, T_BODY, 0.45)); sh.add(disc(0.0, 0.0, 0.24 * R_ESC, T_BODY, T_GOLD, 1.6)); sh.add(disc(0.0, 0.0, 0.07 * R_ESC, T_BLACK, T_LIGHT, 1.0))
        return Layer("esc", Uhrwerk.E.x, Uhrwerk.E.y, sh)
    }

    private fun toFrame(c: DoubleArray): DoubleArray { // lever frame (local, y up) -> the screen-aligned frame round the lever axis
        val a = rad(Uhrwerk.TH_EA); val o = DoubleArray(c.size)
        for (i in 0 until c.size / 2) { val x = c[2 * i]; val y = c[2 * i + 1]; o[2 * i] = x * cos(a) + y * sin(a); o[2 * i + 1] = x * sin(a) - y * cos(a) }
        return o
    }

    private fun leverLayer(): Layer {
        val sh = ArrayList<Shape>(); val bar = doubleArrayOf(0.0, -8.0, FORK_IN, -12.0, FORK_IN, 12.0, 0.0, 8.0)
        sh.add(poly(toFrame(bar), T_BODY, T_GOLD, 1.8)); sh.add(poly(toFrame(fork()), T_BODY, T_GOLD, 1.8))
        for (low in listOf(true, false)) { val p = pallet(low); sh.add(poly(toFrame(p.arm), T_BODY, T_GOLD, 1.8)); sh.add(poly(toFrame(p.stone), T_RUBY, T_BODY, 1.0)) }
        sh.add(disc(0.0, 0.0, 15.0, T_GOLD, T_LIGHT, 1.2)); sh.add(disc(0.0, 0.0, 5.0, T_BLACK, -1, 0.0))
        return Layer("lever", Uhrwerk.A.x, Uhrwerk.A.y, sh)
    }

    const val SCREWS = 6 // timing screws of the balance: one every 60 degrees (the rule against flicker uses this pitch)

    private fun balanceLayer(): Layer {
        val sh = ArrayList<Shape>(); val rb = Uhrwerk.R_BAL; val rw = 13.0
        val back = Uhrwerk.A_L + 180.0 // the jewel points to the lever at psi = 0
        sh.add(disc(0.0, 0.0, Uhrwerk.RP - 4, T_SHADE, T_LIGHT, 1.2)) // the roller
        sh.add(disc(Uhrwerk.RP * cos(rad(back)), Uhrwerk.RP * sin(rad(back)), JEWEL_R, T_RUBY, T_BODY, 1.0))
        sh.add(Shape(PATH, listOf(flat(arc(rb, 0.0, 360.0, 72)), flat(arc(rb - rw, 360.0, 0.0, 72))), T_GOLD, T_LIGHT, 3.6))
        sh.add(disc(0.0, 0.0, rb - rw / 2, -1, T_LIGHT, 1.0, 0.5))
        for (i in 0 until 3) { val a = rad(90.0 + 120 * i); val w = 8.0
            sh.add(poly(doubleArrayOf(-w * sin(a) * 0.9, w * cos(a) * 0.9, (rb - rw) * cos(a) - w * 0.55 * sin(a), (rb - rw) * sin(a) + w * 0.55 * cos(a), (rb - rw) * cos(a) + w * 0.55 * sin(a), (rb - rw) * sin(a) - w * 0.55 * cos(a), w * sin(a) * 0.9, -w * cos(a) * 0.9), T_BODY, T_GOLD, 1.6)) }
        for (i in 0 until SCREWS) { val a = rad(360.0 / SCREWS * i + 20); val x = (rb - rw / 2) * cos(a); val y = (rb - rw / 2) * sin(a)
            sh.add(disc(x, y, 7.4, T_GOLD, T_LIGHT, 1.2)); sh.add(line(x - 4.8 * sin(a), y + 4.8 * cos(a), x + 4.8 * sin(a), y - 4.8 * cos(a), T_BLACK, 1.6)) }
        sh.add(disc(0.0, 0.0, 19.0, T_GOLD, T_LIGHT, 1.4)); sh.add(disc(0.0, 0.0, 6.0, T_BLACK, -1, 0.0))
        return Layer("balance", Uhrwerk.B.x, Uhrwerk.B.y, sh)
    }

    /** Every part that turns, bottom to top; the plate, the cock and the jewels are in [fixedLayers]. */
    fun layers(): List<Layer> = listOf(
        barrelLayer(),
        wheelLayer("c", Uhrwerk.gear("C"), Uhrwerk.gear("CP"), toothOutline(Uhrwerk.gear("C")), toothOutline(Uhrwerk.gear("CP")), 5),
        wheelLayer("w3", Uhrwerk.gear("W3"), Uhrwerk.gear("P3"), toothOutline(Uhrwerk.gear("W3")), toothOutline(Uhrwerk.gear("P3")), 6),
        wheelLayer("w4", Uhrwerk.gear("W4"), Uhrwerk.gear("P4"), toothOutline(Uhrwerk.gear("W4")), toothOutline(Uhrwerk.gear("P4")), 5),
        escLayer(), leverLayer(), balanceLayer(),
    )

    /** The angle each layer stands at for the count [n] of beats, the lever angle [phi] and the balance angle [psi] (degrees, clockwise on the screen). */
    fun angles(n: Double, phi: Double, psi: Double): Map<String, Double> = mapOf(
        "barrel" to Uhrwerk.gear("BARREL").angle(n), "c" to Uhrwerk.gear("C").angle(n), "w3" to Uhrwerk.gear("W3").angle(n), "w4" to Uhrwerk.gear("W4").angle(n),
        "esc" to Uhrwerk.PH_ESC + Uhrwerk.RATE_ESC * n, "lever" to -phi, "balance" to psi,
    )

    // --- fixed parts: plate with grain, bridges with stripes, jewels, screws

    /** The middle of the ring plate round the movement (model units): the movement stands in the opening of the dial, [ClockModel.CAVITY] of the dial radius, and the ring closes it. */
    val PLATE_R = (ClockModel.CAVITY * 1000 - 6) / Uhrwerk.SCALE
    const val PLATE_W = 5.0 // half the width of the ring plate (model units)

    /** A bar of half width [w] between two points, rounded at both ends. */
    fun capsule(x1: Double, y1: Double, x2: Double, y2: Double, w: Double): DoubleArray {
        val a = Math.toDegrees(kotlin.math.atan2(y2 - y1, x2 - x1)); val out = ArrayList<DoubleArray>()
        for (pt in arc(w, a - 90, a + 90, 10)) out.add(doubleArrayOf(x2 + pt[0], y2 + pt[1]))
        for (pt in arc(w, a + 90, a + 270, 10)) out.add(doubleArrayOf(x1 + pt[0], y1 + pt[1]))
        return flat(out)
    }

    /** Stripes ("Genève waves", only hinted) across [poly]: lines [gap] apart at [angle], clipped to the polygon. */
    fun stripes(poly: DoubleArray, angle: Double, gap: Double, tone: Int, alpha: Double): List<Shape> {
        val r = place(poly, 0.0, 0.0, -angle)
        val y0 = (0 until r.size / 2).minOf { r[2 * it + 1] }; val y1 = (0 until r.size / 2).maxOf { r[2 * it + 1] }
        val out = ArrayList<Shape>(); var y = (kotlin.math.floor(y0 / gap) + 1) * gap; val c = cos(rad(angle)); val sn = sin(rad(angle))
        while (y < y1) { val xs = spans(r, y); var i = 0
            while (i + 1 < xs.size) { out.add(line(xs[i] * c - y * sn, xs[i] * sn + y * c, xs[i + 1] * c - y * sn, xs[i + 1] * sn + y * c, tone, 0.9, alpha)); i += 2 }
            y += gap }
        return out
    }

    private fun jewelCap(p: Uhrwerk.P, r: Double = 12.0): List<Shape> = listOf(
        disc(p.x, p.y, r, T_BLACK, T_BODY, 1.8), disc(p.x, p.y, r * 0.56, T_RUBY, -1, 0.0), disc(p.x - r * 0.16, p.y - r * 0.18, r * 0.12, T_LIGHT, -1, 0.0, 0.45))

    private fun screw(x: Double, y: Double, turn: Double = 20.0, r: Double = 7.5): List<Shape> {
        val a = rad(turn)
        return listOf(disc(x, y, r, T_BODY, T_GOLD, 1.2), line(x - r * 0.7 * cos(a), y - r * 0.7 * sin(a), x + r * 0.7 * cos(a), y + r * 0.7 * sin(a), T_BLACK, 1.6))
    }

    /** A bridge: bar with rounded ends, stripes, edge, a chamfer line inside; [holes] jewels in it. */
    private fun bridge(pts: List<Uhrwerk.P>, w: Double, holes: List<Uhrwerk.P>, screws: List<Uhrwerk.P>, angle: Double): List<Shape> {
        val sh = ArrayList<Shape>()
        val bars = pts.zipWithNext().map { (a, b) -> capsule(a.x, a.y, b.x, b.y, w) }
        for (b in bars) sh.add(poly(b, T_SHADE, T_BODY, 2.2))
        for (b in bars) sh.addAll(stripes(b, angle, 5.0, T_BODY, 0.55))
        for ((a, b) in pts.zipWithNext()) sh.add(poly(capsule(a.x, a.y, b.x, b.y, w - 3.2), -1, T_GOLD, 1.0, 0.35))
        for (h in holes) sh.addAll(jewelCap(h)); for (sc in screws) sh.addAll(screw(sc.x, sc.y))
        return sh
    }

    /** The ring plate at the edge of the opening: a band with a bright inner edge, fine stripes and six screws; the bridges of the arbors end in it. */
    fun plate(): List<Shape> {
        val sh = ArrayList<Shape>(); sh.add(Shape(PATH, listOf(flat(arc(PLATE_R + PLATE_W, 0.0, 360.0, 120)), flat(arc(PLATE_R - PLATE_W, 360.0, 0.0, 120))), T_SHADE, T_BODY, 2.2))
        sh.add(disc(0.0, 0.0, PLATE_R - PLATE_W + 2.0, -1, T_LIGHT, 1.0, 0.5))
        for (i in 0 until 180) { val a = rad(i * 2.0); sh.add(line((PLATE_R - PLATE_W + 3) * cos(a), (PLATE_R - PLATE_W + 3) * sin(a), (PLATE_R + PLATE_W - 3) * cos(a), (PLATE_R + PLATE_W - 3) * sin(a), T_BODY, 0.9, 0.45)) }
        for (i in 0 until 6) { val a = 60.0 * i + 15.0; val q = Uhrwerk.pt(Uhrwerk.CENTRE, PLATE_R, a); sh.addAll(screw(q.x, q.y, a + 30, 6.5)) }
        return sh
    }

    /** A curved band along the quadratic curve [p0] - [c] - [p1], [w0] half wide at the start and [w1] at the end, both ends rounded. */
    fun taperedBand(p0: Uhrwerk.P, c: Uhrwerk.P, p1: Uhrwerk.P, w0: Double, w1: Double, n: Int = 28): DoubleArray {
        val left = ArrayList<DoubleArray>(); val right = ArrayList<DoubleArray>()
        for (i in 0..n) {
            val t = i / n.toDouble(); val u = 1 - t
            val x = u * u * p0.x + 2 * u * t * c.x + t * t * p1.x; val y = u * u * p0.y + 2 * u * t * c.y + t * t * p1.y
            val dx = 2 * u * (c.x - p0.x) + 2 * t * (p1.x - c.x); val dy = 2 * u * (c.y - p0.y) + 2 * t * (p1.y - c.y)
            val l = hypot(dx, dy); val w = w0 + (w1 - w0) * t
            left.add(doubleArrayOf(x - dy / l * w, y + dx / l * w)); right.add(doubleArrayOf(x + dy / l * w, y - dx / l * w))
        }
        val end = Math.toDegrees(kotlin.math.atan2(p1.y - c.y, p1.x - c.x)); val out = ArrayList<DoubleArray>(left)
        for (pt in arc(w1, end + 90, end - 90, 8)) out.add(doubleArrayOf(p1.x + pt[0], p1.y + pt[1]))
        out.addAll(right.reversed()); return flat(out)
    }

    /** The cock of the balance: a curved arm with a fine light edge from the jewel of the balance to a foot with two screws (stripes across, the edge of the opening of the dial in the foot). */
    private fun cock(): List<Shape> {
        val b = Uhrwerk.B; val foot = Uhrwerk.pt(b, COCK_LEN, COCK_DEG); val mid = Uhrwerk.pt(Uhrwerk.pt(b, COCK_LEN / 2, COCK_DEG), COCK_BOW, COCK_DEG + 90)
        val body = taperedBand(b, mid, foot, 34.0, 15.0); val edge = taperedBand(b, mid, foot, 31.0, 12.5)
        val sh = ArrayList<Shape>(); sh.add(poly(body, T_SHADE, T_BODY, 2.4)); sh.addAll(stripes(body, COCK_DEG + 62, 5.0, T_BODY, 0.55))
        sh.add(poly(edge, -1, T_LIGHT, 1.0, 0.55))
        sh.add(disc(b.x, b.y, 44.0, T_SHADE, T_BODY, 2.4)); sh.add(disc(b.x, b.y, 40.0, -1, T_LIGHT, 1.0, 0.55))
        sh.addAll(jewelCap(b, 15.0))
        val st = rad(SPRING_STUD); sh.add(disc(b.x + SPRING_OUT * cos(st), b.y + SPRING_OUT * sin(st), 6.0, T_GOLD, T_LIGHT, 1.2)) // the stud of the hairspring
        sh.addAll(screw(foot.x, foot.y, 20.0, 8.0)); sh.addAll(screw(Uhrwerk.pt(foot, 38.0, COCK_DEG + 180 + 28).x, Uhrwerk.pt(foot, 38.0, COCK_DEG + 180 + 28).y, 70.0, 6.5))
        return sh
    }
    const val COCK_LEN = 250.0; const val COCK_DEG = 105.0; const val COCK_BOW = 46.0


    /** The ratchet wheel on the barrel (sawtooth, five spokes), the click with its spring and the crown wheel that meshes with it: they stand still while the watch runs (cover, no draw command of their own). */
    private fun winding(): List<Shape> {
        val sh = ArrayList<Shape>(); val b = Uhrwerk.BARREL; val rr = 0.52 * Uhrwerk.gear("BARREL").r; val z = 36; val pitch = 360.0 / z
        val saw = ArrayList<Double>()
        for (i in 0 until z) { val a0 = i * pitch; for ((r, d) in listOf(0.90 * rr to 0.0, rr to 0.80 * pitch, rr to 0.84 * pitch)) { val a = rad(a0 + d); saw.add(b.x + r * cos(a)); saw.add(b.y + r * sin(a)) } }
        val contours = arrayListOf(saw.toDoubleArray()); for (w in windows(5, 0.26 * rr, 0.74 * rr, 5.0, 90.0)) contours.add(DoubleArray(w.size) { w[it] + if (it % 2 == 0) b.x else b.y })
        sh.add(Shape(PATH, contours, T_SHADE, T_GOLD, 2.4, 0.9)); sh.add(disc(b.x, b.y, 0.26 * rr, T_SHADE, T_GOLD, 1.6, 0.9)); sh.addAll(screw(b.x, b.y, 35.0, 9.0))
        val ca = rad(Uhrwerk.DEG_BARREL - 125.0); val cp = Uhrwerk.P(b.x + rr * 0.78 * cos(ca), b.y + rr * 0.78 * sin(ca)) // the click: a small lever with a hook on the ratchet
        val tip = Uhrwerk.pt(cp, 34.0, Uhrwerk.DEG_BARREL - 125.0 + 118.0)
        sh.add(poly(capsule(cp.x, cp.y, tip.x, tip.y, 6.0), T_SHADE, T_GOLD, 1.6, 0.9)); sh.addAll(screw(cp.x, cp.y, 10.0, 7.0))
        val m = 2 * rr / z; val zc = 26; val rc = zc * m / 2; val dir = Uhrwerk.DEG_BARREL - 85.0
        val c = Uhrwerk.pt(b, (z + zc) * m / 2, dir)
        val phase = Uhrwerk.meshPhase(z, 0.0, dir, zc)
        val go = gearOutline(zc, m, 0.7, 1.3); val placed = place(go, c.x, c.y, phase)
        val crown = arrayListOf(placed); for (w in windows(4, 0.3 * rc, 0.72 * rc, 4.5, 45.0)) crown.add(place(w, c.x, c.y, 0.0))
        sh.add(Shape(PATH, crown, T_SHADE, T_GOLD, 2.4, 0.9)); sh.addAll(screw(c.x, c.y, 55.0, 8.0))
        return sh
    }

    /** What lies over the turning parts: the balance cock, the bridges over the wheels and the lever, the jewels and screws. */
    fun cover(): List<Shape> {
        val sh = ArrayList<Shape>(); val c = Uhrwerk.CENTRE
                sh.addAll(bridge(listOf(Uhrwerk.E, Uhrwerk.A), 12.0, listOf(Uhrwerk.E, Uhrwerk.A), emptyList(), Uhrwerk.A_L + 60))
        sh.addAll(winding()); sh.addAll(cock())
        for ((p, a) in listOf(Uhrwerk.T to Uhrwerk.DEG_T, Uhrwerk.F to Uhrwerk.ang(c, Uhrwerk.F), Uhrwerk.E to Uhrwerk.ang(c, Uhrwerk.E))) {
            val foot = Uhrwerk.pt(c, PLATE_R, a); sh.addAll(bridge(listOf(p, foot), 9.0, emptyList(), listOf(Uhrwerk.pt(foot, 0.0, 0.0)), a + 70))
        }
        for (p in listOf(Uhrwerk.BARREL, Uhrwerk.CENTRE, Uhrwerk.T, Uhrwerk.F)) { sh.addAll(jewelCap(p)); sh.addAll(screw(p.x + 28, p.y - 26, 70.0)) }
        return sh
    }

    // --- the movement against the dial: how far the parts stay from the roman numerals (the dial of the preview)

    /** Distance (dial units) from the point ([x], [y]) to the nearest numeral: the 12 roman numerals of the app's dial ([ClockModel]: ring 745, Literata semi-bold at 76 units), as boxes of the advance width and the height of the capitals. */
    fun distanceToNumerals(x: Double, y: Double): Double {
        val ring = ClockModel.ROMAN_RING * 1000; val hh = ClockModel.ROMAN_CAP * ClockModel.ROMAN_SIZE / 2
        return ClockModel.ROMAN.indices.minOf { h ->
            val a = rad(h * 30.0); val cx = ring * sin(a); val cy = -ring * cos(a)
            val hw = ClockModel.romanWidth(ClockModel.ROMAN[h]) / 2
            hypot(max(kotlin.math.abs(x - cx) - hw, 0.0), max(kotlin.math.abs(y - cy) - hh, 0.0))
        }
    }

    /** Every point of [shapes] (circles as 12 points on the rim). */
    fun points(shapes: List<Shape>): List<DoubleArray> = shapes.flatMap { sh ->
        sh.contours.flatMap { c ->
            if (sh.kind == CIRCLE) (0 until 12).map { val a = 2 * PI * it / 12; doubleArrayOf(c[0] + (c[2] + sh.width / 2) * cos(a), c[1] + (c[2] + sh.width / 2) * sin(a)) }
            else (0 until c.size / 2).map { doubleArrayOf(c[2 * it], c[2 * it + 1]) }
        }
    }

    /** The smallest gap between any part of the movement and a numeral, and the part: a turning part counts as the circle round its pivot that holds it, the fixed parts point by point. */
    fun smallestGapToNumerals(): Pair<Double, String> {
        val s = Uhrwerk.SCALE; var gap = Double.MAX_VALUE; var which = ""
        for (l in layers()) { val r = points(l.shapes).maxOf { hypot(it[0], it[1]) } * s; val d = distanceToNumerals(l.px * s, l.py * s) - r; if (d < gap) { gap = d; which = l.id } }
        for (pt in points(plate() + cover())) { val d = distanceToNumerals(pt[0] * s, pt[1] * s); if (d < gap) { gap = d; which = "fixed" } }
        return gap to which
    }

    // --- the hands (dial units, pointing up from the axis; the same shapes are drawn by Compose and by the preview)

    const val HAND_MIN = 860.0; const val HAND_HOUR = 540.0 // minute hand: to the minute ring (its marks start at 870); hour hand: shorter and twice as wide

    /** A dauphine hand: two flanks (light left, darker right) round a ridge, the silhouette outlined by a thin dark edge, a short counterpart behind the axis. */
    private fun dauphine(len: Double, w: Double, shoulder: Double, tail: Double, wTail: Double, edge: Double): List<Shape> {
        val out = doubleArrayOf(-wTail, tail, -w, -shoulder * len, 0.0, -len, w, -shoulder * len, wTail, tail)
        val left = doubleArrayOf(0.0, tail, -wTail, tail, -w, -shoulder * len, 0.0, -len)
        return listOf(poly(out, T_HAND_D, -1, 0.0), poly(left, T_HAND_L, -1, 0.0), poly(out, -1, T_EDGE, edge))
    }
    const val HAND_EDGE = 4.0

    /** The hub on top of both hands: gold disc, dark edge, a pin in the middle. */
    private fun hub(): List<Shape> = listOf(disc(0.0, 0.0, 36.0, T_HAND_D, T_EDGE, HAND_EDGE), disc(0.0, 0.0, 24.0, T_HAND_L, -1, 0.0), disc(0.0, 0.0, 9.0, T_BLACK, -1, 0.0))

    fun hourHand(): List<Shape> = dauphine(HAND_HOUR, 46.0, 0.34, 92.0, 17.0, 4.5)
    /** The minute hand with the hub (it is the one on top). */
    fun minuteHand(): List<Shape> = dauphine(HAND_MIN, 24.0, 0.16, 140.0, 11.0, 2.4) + hub()

    // --- tests of the shapes: a polygon's area of overlap (grid sample), used by UhrwerkTest and by the pictures
    fun inside(p: DoubleArray, x: Double, y: Double): Boolean {
        var c = false; val n = p.size / 2; var j = n - 1
        for (i in 0 until n) {
            val xi = p[2 * i]; val yi = p[2 * i + 1]; val xj = p[2 * j]; val yj = p[2 * j + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c
            j = i
        }
        return c
    }

    /** The x intervals in which the horizontal line at [y] lies inside [p] (even-odd). */
    private fun spans(p: DoubleArray, y: Double): List<Double> {
        val xs = ArrayList<Double>(); val n = p.size / 2; var j = n - 1
        for (i in 0 until n) {
            val yi = p[2 * i + 1]; val yj = p[2 * j + 1]
            if ((yi > y) != (yj > y)) xs.add(p[2 * i] + (y - yi) / (yj - yi) * (p[2 * j] - p[2 * i]))
            j = i
        }
        xs.sort(); return xs
    }

    /** Area (square units) in which both polygons lie, by scan lines [step] units apart (exact along x). */
    fun overlapArea(a: DoubleArray, b: DoubleArray, step: Double = 0.1): Double {
        fun lim(p: DoubleArray, o: Int, f: (Double, Double) -> Double) = (o until p.size step 2).map { p[it] }.reduce(f)
        val y0 = max(lim(a, 1, ::minOf), lim(b, 1, ::minOf)); val y1 = kotlin.math.min(lim(a, 1, ::maxOf), lim(b, 1, ::maxOf))
        var area = 0.0; var y = y0 + step / 2
        while (y < y1) {
            val sa = spans(a, y); val sb = spans(b, y)
            var i = 0
            while (i + 1 < sa.size) { var k = 0
                while (k + 1 < sb.size) { area += max(0.0, kotlin.math.min(sa[i + 1], sb[k + 1]) - max(sa[i], sb[k])); k += 2 }
                i += 2 }
            y += step
        }
        return area * step
    }

    const val SPRING_IN = 26.0; const val SPRING_OUT = 152.0; const val SPRING_TURNS = 11
    val SPRING_STUD = Uhrwerk.A_L + 180 - 60 // the outer end of the hairspring stands at this angle (screen), at the stud on the cock

    /** The hairspring of the movement for the balance angle [psi]: points round the balance axis (dial units). */
    fun hairspring(psi: Double): DoubleArray = hairspring(psi, SPRING_IN, SPRING_OUT, SPRING_TURNS, SPRING_STUD)

    /** Hairspring of [turns] turns as dial units round the balance axis: the inner end turns with the balance by [psi] degrees, the outer end stands at the stud; it breathes with the swing. */
    fun hairspring(psi: Double, rIn: Double, rOut: Double, turns: Int, studDeg: Double, n: Int = 400): DoubleArray {
        val f = rad(psi) / (2 * PI * turns); val beta = 3.0
        val out = DoubleArray(2 * (n + 1))
        for (i in 0..n) {
            val s = i / n.toDouble(); val r = rIn + (rOut - rIn) * s
            val r2 = rIn + (r - rIn) * (1 + beta * f * (1 - s) * turns / 6.0)
            val a = rad(studDeg + (s - 1) * 360.0 * turns + psi * (1 - s))
            out[2 * i] = r2 * cos(a); out[2 * i + 1] = r2 * sin(a)
        }
        return out
    }

}
