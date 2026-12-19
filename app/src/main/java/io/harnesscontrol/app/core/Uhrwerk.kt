package io.harnesscontrol.app.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * 0.9.5: the Swiss lever movement behind the chat, slow enough to be SEEN (0.9.4 beat 8 times a second over 270 degrees: 226 degrees a frame at 30 frames a second, which can only flicker).
 * Pure, so it can be tested; the shapes are core/UhrwerkForm.kt, the drawing ui/UhrwerkDraw.kt. The state is a function of the time (seconds since midnight): nothing runs along, nothing drifts.
 *
 * One counter N (half swings = beats since midnight, whole while the escape wheel stands, a fraction during a beat) drives every wheel; the balance is the source of N.
 * Angles in degrees, positive = clockwise on the screen (y down), 0 = to the right. Lengths in permille of the dial radius (the dial is 1000 units).
 * The escapement is worked out in a mirrored local frame (x from the escape wheel E to the lever axis A, angle gamma counter-clockwise, the wheel turns to +gamma); [toScreen] maps it back.
 *
 * The rule against flicker ([maxStepPerFrame], [calmLimit]): a part with a feature every p degrees (teeth, spokes, screws) must not turn more than p/2 a frame (above that the eye sees it
 * turning backwards, the wagon-wheel effect) and, for a calm picture, not more than p/4 (the feature still overlaps itself by three quarters). At 30 frames a second, which is what the app draws.
 */
object Uhrwerk {
    const val BEAT_HZ = 1.0 // beats (half swings of the balance) a second = 3 600 an hour, the classic regulator beat
    const val PSI0 = 115.0 // amplitude of the balance
    const val PHI_MAX = 7.5 // lever: +-7.5 degrees between the banking pins
    const val PSI_IN = 36.0 // balance angle at which the impulse jewel enters / leaves the fork
    const val RP = 44.0 // radius of the impulse jewel round the balance axis
    const val FPS = 30 // frames a second of the movement in the app (ClockBeat.WORK_FPS)
    val BEATS_PER_HOUR = (BEAT_HZ * 3600).roundToInt()

    // --- the escapement: one beat = unlocking (the tooth slides on the locking face), impulse (the tooth slides on the impulse face), drop (free fall onto the other pallet), recoil and rest
    const val Z_ESC = 15; const val R_ESC = 130.0
    const val HALF_SPAN = 30.0 // the pallets stand +-30 degrees from the line wheel-lever: 2.5 teeth of 24 degrees
    const val STEP_ESC = 360.0 / Z_ESC / 2 // the wheel moves half a tooth distance (12 degrees) a beat
    const val Q_C = 0.16 // share of the lever's turn at which the tooth reaches the corner between locking and impulse face
    const val Q_N = 0.80 // share at which it leaves the nose of the pallet: the drop begins
    const val W_IMP = 0.30 // share of the step the wheel makes while the impulse lasts
    const val T_DROP = 0.10 // seconds the wheel falls onto the other pallet (constant acceleration)
    const val T_REST = 0.05 // seconds of the recoil after the tooth has hit the locking face
    const val RECOIL = 0.06 // share of the step the wheel springs back

    // --- the train: wheel teeth / pinion leaves, whole numbers all
    const val Z_BARREL = 60; const val Z_PC = 10; const val Z_C = 40; const val Z_P3 = 8; const val Z_W3 = 48; const val Z_P4 = 8; const val Z_W4 = 32; const val Z_PE = 8
    const val Z_MINUTE_PINION = 12; const val Z_CHANGE = 36; const val Z_CHANGE_PINION = 12; const val Z_HOUR = 48 // motion work: minute pinion -> change wheel -> hour wheel = 12 : 1
    val MOTION_WORK = (Z_CHANGE / Z_MINUTE_PINION) * (Z_HOUR / Z_CHANGE_PINION)
    const val M_BARREL = 7.92; const val M_C = 10.08; const val M_T = 8.16; const val M_F = 8.88

    val RATE_C = 360.0 / BEATS_PER_HOUR // degrees of the minute wheel a beat: one turn an hour
    val RATE_W3 = -RATE_C * Z_C / Z_P3
    val RATE_W4 = -RATE_W3 * Z_W3 / Z_P4
    val RATE_ESC = -RATE_W4 * Z_W4 / Z_PE
    val RATE_BARREL = -RATE_C * Z_PC / Z_BARREL

    /** Distance balance axis - lever axis, from the roller radius and the angle of entry. */
    val D_AB = RP * (cos(rad(PSI_IN)) + sin(rad(PSI_IN)) / tan(rad(PHI_MAX)))

    fun rad(d: Double) = d * PI / 180
    fun deg(r: Double) = r * 180 / PI

    class P(val x: Double, val y: Double)
    fun pt(c: P, r: Double, d: Double) = P(c.x + r * cos(rad(d)), c.y + r * sin(rad(d)))
    fun ang(a: P, b: P) = deg(atan2(b.y - a.y, b.x - a.x))
    private fun radius(z: Int, m: Double) = z * m / 2.0
    private fun mod(a: Double, n: Double = 360.0) = ((a % n) + n) % n

    // --- geometry (the origin is the centre of the dial where the hands sit)
    const val SCALE = 1.205 // the model is drawn this much larger: dial units = model units * SCALE (the opening of the dial is 1 000 units to the radius)
    const val R_BAL = 175.0 // rim of the balance (model units; 175 * SCALE of 1 000 = 20 % of the dial radius: a third of the movement's width)
    const val A_L = 75.0 // direction escape wheel -> lever -> balance
    const val DEG_BARREL = 120.0; const val DEG_T = 225.0; const val DEG_F = -30.0; const val DEG_E = 0.0 // directions of the arbors (screen degrees): centre -> barrel, centre -> third wheel, ... 
    val CENTRE = P(0.0, 0.0)
    val BARREL = pt(CENTRE, radius(Z_BARREL, M_BARREL) + radius(Z_PC, M_BARREL), DEG_BARREL)
    val T = pt(CENTRE, radius(Z_C, M_C) + radius(Z_P3, M_C), DEG_T)
    val F = pt(T, radius(Z_W3, M_T) + radius(Z_P4, M_T), DEG_F)
    val E = pt(F, radius(Z_W4, M_F) + radius(Z_PE, M_F), DEG_E)
    val D_EA = R_ESC / cos(rad(HALF_SPAN))
    val A = pt(E, D_EA, A_L)
    val B = pt(A, D_AB, A_L)

    /** The farthest point of any part from the centre, in dial units (x 1 000 = the radius): the movement fills this share of the dial. */
    val EXTENT: Double = SCALE * listOf(BARREL to radius(Z_BARREL, M_BARREL), CENTRE to radius(Z_C, M_C), T to radius(Z_W3, M_T), F to radius(Z_W4, M_F), E to R_ESC, B to R_BAL).maxOf { (p, r) -> kotlin.math.hypot(p.x, p.y) + r }

    /** Tooth phase of a wheel that meshes with a parent (a tooth goes into the gap, and stays so while both turn against each other). */
    fun meshPhase(zp: Int, phP: Double, theta: Double, zc: Int): Double = mod(theta + 180.0 - 180.0 / zc + (theta - phP) * zp / zc, 360.0 / zc)

    /** A toothed part: [phase] the angle of tooth 0 at N = 0, [rate] the degrees it turns a beat. */
    class Gear(val id: String, val z: Int, val m: Double, val c: P, val phase: Double, val rate: Double, val spokes: Int) {
        val r get() = radius(z, m)
        fun angle(n: Double) = phase + rate * n
    }

    val TH_EA = ang(E, A)
    val PH_ESC = mod(TH_EA + HALF_SPAN + STEP_ESC) // screen angle of tooth 0 of the escape wheel at N = 0 (local: tooth tips at -30 + 12 (N - 1) + 24 i)

    /** All turning toothed parts, wheel and pinion of each arbor; the escape wheel is shaped in UhrwerkForm (its teeth have the form of the pallets). */
    val GEARS: List<Gear> = run {
        val c = Gear("C", Z_C, M_C, CENTRE, 0.0, RATE_C, 5)
        val cp = Gear("CP", Z_PC, M_BARREL, CENTRE, 18.0, RATE_C, 0)
        val barrel = Gear("BARREL", Z_BARREL, M_BARREL, BARREL, meshPhase(Z_PC, cp.phase, ang(BARREL, CENTRE) + 180, Z_BARREL), RATE_BARREL, 0)
        val p3 = Gear("P3", Z_P3, M_C, T, meshPhase(Z_C, c.phase, ang(CENTRE, T), Z_P3), RATE_W3, 0)
        val w3 = Gear("W3", Z_W3, M_T, T, 30.0, RATE_W3, 6)
        val p4 = Gear("P4", Z_P4, M_T, F, meshPhase(Z_W3, w3.phase, ang(T, F), Z_P4), RATE_W4, 0)
        val w4 = Gear("W4", Z_W4, M_F, F, 12.0, RATE_W4, 5)
        val pe = Gear("PE", Z_PE, M_F, E, meshPhase(Z_W4, w4.phase, ang(F, E), Z_PE), RATE_ESC, 0)
        listOf(barrel, c, cp, p3, w3, p4, w4, pe)
    }

    /** The pairs that mesh: driver, driven. */
    val MESHES = listOf("CP" to "BARREL", "C" to "P3", "W3" to "P4", "W4" to "PE")
    fun gear(id: String) = GEARS.first { it.id == id }

    // --- the balance, the lever
    fun balanceAngle(t: Double): Double = PSI0 * cos(PI * BEAT_HZ * t)

    /** Lever angle from the balance angle while the jewel is in the fork; local frame (counter-clockwise), odd in psi. Outside the fork the lever lies on the banking pin of the last crossing. */
    fun leverAngle(psi: Double): Double {
        if (abs(psi) > 90) return if (psi >= 0) PHI_MAX else -PHI_MAX
        val pr = rad(psi)
        return deg(atan2(RP * sin(pr), D_AB - RP * cos(pr))).coerceIn(-PHI_MAX, PHI_MAX)
    }

    /** Inverse of the above: the balance angle at which the lever stands at [nu] (|nu| <= PHI_MAX): RP sin(p + nu) = D sin(nu). */
    fun balanceAtLever(nu: Double): Double = deg(asin(D_AB * sin(rad(nu)) / RP)) - nu

    /** Progress (0..1) of the wheel step over the progress [q] (0..1) of the lever's turn while the tooth is on the pallet: nothing while it unlocks, then the impulse (eased in). */
    fun impulse(q: Double): Double {
        val x = ((q - Q_C) / (Q_N - Q_C)).coerceIn(0.0, 1.0)
        return W_IMP * (0.5 * x + 0.5 * x * x * (3 - 2 * x))
    }

    /** Progress of the step [tau] seconds after the tooth has left the nose: free fall, hit, recoil, rest. */
    fun drop(tau: Double): Double = when {
        tau < 0 -> W_IMP
        tau < T_DROP -> (tau / T_DROP).let { W_IMP + (1 - W_IMP) * it * it }
        tau < T_DROP + T_REST -> 1 - RECOIL * sin(PI * (tau - T_DROP) / T_REST)
        else -> 1.0
    }

    /** Half swing (as a share of a beat, counted from the zero crossing) at which the tooth leaves the nose of the pallet. */
    val S_NOSE = asin(balanceAtLever(-PHI_MAX + 2 * PHI_MAX * Q_N) / PSI0) / PI

    /** The beat in which time [t] lies (half swing k) and the progress w (0..1, a little less than 1 in the recoil) of the escape wheel's step in it. */
    fun beat(t: Double): Pair<Int, Double> {
        val u = BEAT_HZ * t; val k = floor(u).toInt(); val s = u - k - 0.5
        val p = PSI0 * sin(PI * s) // balance angle in the direction of this half swing (from -PSI0 to +PSI0)
        val nu = leverAngle(p)
        val q = (nu + PHI_MAX) / (2 * PHI_MAX)
        return k to if (s < S_NOSE) impulse(q) else drop((s - S_NOSE) / BEAT_HZ)
    }

    /** N: beats since midnight (whole while it stands, a fraction during a beat). */
    fun beatProgress(t: Double): Double = beat(t).let { it.first + it.second }

    class State(val n: Double, val k: Int, val psi: Double, val phi: Double, val minute: Double, val hour: Double)

    /** [phi] is the lever angle in the local frame; the lever turns by -phi on the screen. */
    fun state(t: Double): State {
        val (k, w) = beat(t); val n = k + w; val psi = balanceAngle(t)
        return State(n, k, psi, leverAngle(psi), mod(RATE_C * n), mod(RATE_C * n / MOTION_WORK))
    }

    /** Local frame (x from E to A, gamma counter-clockwise) to dial coordinates. */
    fun toScreen(x: Double, y: Double): P { val a = rad(TH_EA); return P(E.x + x * cos(a) + y * sin(a), E.y + x * sin(a) - y * cos(a)) }

    /** Greatest angle a part with the given angular speed (degrees a second) turns between two frames. */
    fun maxStepPerFrame(speed: Double, fps: Int) = speed / fps

    /** The calm limit for a part with a feature every [pitch] degrees; [maxStepPerFrame] above half of it is the wagon-wheel effect. */
    fun calmLimit(pitch: Double) = pitch / 4
}
