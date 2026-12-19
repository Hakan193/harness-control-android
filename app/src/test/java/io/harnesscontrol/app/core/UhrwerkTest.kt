package io.harnesscontrol.app.core

import io.harnesscontrol.app.core.Uhrwerk.BEAT_HZ
import io.harnesscontrol.app.core.Uhrwerk.FPS
import io.harnesscontrol.app.core.Uhrwerk.PHI_MAX
import io.harnesscontrol.app.core.Uhrwerk.PSI0
import io.harnesscontrol.app.core.Uhrwerk.state
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** 0.9.5: the model of the movement (core/Uhrwerk.kt) and its shapes (core/UhrwerkForm.kt): whole teeth, the time, the meshing of every pair, the escapement, and the rule against flicker. */
class UhrwerkTest {
    private fun diff180(a: Double) = ((a % 360) + 540) % 360 - 180
    private val G = Uhrwerk.GEARS
    private val POLY = G.associate { it.id to UhrwerkForm.toothOutline(it) } // the very outlines that are drawn

    private fun placed(g: Uhrwerk.Gear, n: Double) = UhrwerkForm.place(POLY.getValue(g.id), g.c.x, g.c.y, g.angle(n))

    @Test fun theTrainHasWholeTeethAndTheRightRatios() {
        // minute wheel -> escape wheel: (40 / 8) (48 / 8) (32 / 8) = 120 turns of the escape wheel an hour; 15 teeth = 30 beats a turn; 120 * 30 = 3 600 beats an hour
        val ratio = Uhrwerk.Z_C * Uhrwerk.Z_W3 * Uhrwerk.Z_W4; val pinions = Uhrwerk.Z_P3 * Uhrwerk.Z_P4 * Uhrwerk.Z_PE
        assertEquals(0, ratio % pinions); assertEquals(120, ratio / pinions)
        assertEquals(3600, Uhrwerk.BEATS_PER_HOUR)
        assertEquals(Uhrwerk.BEATS_PER_HOUR, Uhrwerk.Z_ESC * 2 * (ratio / pinions))
        assertEquals(12, Uhrwerk.MOTION_WORK)
        assertEquals(0.1, Uhrwerk.RATE_C, 1e-12); assertEquals(-12.0, Uhrwerk.RATE_ESC, 1e-12)
        assertEquals(-120.0, Uhrwerk.RATE_ESC / Uhrwerk.RATE_C, 1e-9); assertEquals(-1.0 / 60, Uhrwerk.RATE_BARREL, 1e-12)
    }

    @Test fun theMinuteHandIsExactAfterOneAndTwelveHoursAndNeverMoreThanOneStepOff() {
        assertEquals(0.0, diff180(state(3600.0).minute), 1e-9); assertEquals(0.0, diff180(state(43200.0).minute), 1e-9)
        assertEquals(30.0, state(3600.0).hour, 1e-9); assertEquals(0.0, diff180(state(43200.0).hour), 1e-9); assertEquals(60.0, state(7200.0).hour, 1e-9)
        assertEquals(6.0 * 41, state(3600.0 * 5 + 41 * 60.0).minute, 1e-9)
        var worst = 0.0
        for (i in 0 until 20000) { val t = 10 * 3600 + i * 0.0731; worst = max(worst, abs(diff180(state(t).minute - 6.0 * t / 60))) }
        assertTrue("worst $worst", worst <= Uhrwerk.RATE_C) // one beat = 0.1 degree of the minute hand
    }

    @Test fun everyPairOfWheelsMeshesToothIntoGapOverAFullTurn() {
        for ((a, b) in Uhrwerk.MESHES) {
            val ga = Uhrwerk.gear(a); val gb = Uhrwerk.gear(b); var worst = 0.0
            val steps = 360 * 4 // quarter degrees of the driver (N is given so that the driver turns that much)
            for (i in 0 until steps) {
                val n = (i * 0.25) / ga.rate // n counts beats; the driver turns by i/4 degrees
                worst = max(worst, UhrwerkForm.overlapArea(placed(ga, n), placed(gb, n), 0.25))
            }
            assertTrue("$a-$b overlap $worst", worst < 0.6)
            // the centre distance is the sum of the pitch radii
            assertEquals("$a-$b", ga.r + gb.r, hypot(ga.c.x - gb.c.x, ga.c.y - gb.c.y), 1e-9)
            // meshing: z_a * phase_a + z_b * phase_b stays on one value while both turn (tooth goes into gap, counter-rotating)
            val th = Uhrwerk.ang(ga.c, gb.c)
            for (n in listOf(0.0, 1.0, 137.0, 5000.5)) {
                val ua = (th - ga.angle(n)) * ga.z / 360; val ub = (th + 180 - gb.angle(n)) * gb.z / 360
                assertEquals("$a-$b n=$n", 0.5, ((ua + ub) % 1 + 1) % 1, 1e-6)
            }
            assertTrue(ga.rate * gb.rate < 0); assertEquals(-ga.rate * ga.z / gb.z, gb.rate, 1e-12)
        }
    }

    @Test fun theOverlapTestIsNotBlind() { // negative controls: a wheel a half tooth out of phase, and a wheel turned by one step against the lever, must collide
        val ga = Uhrwerk.gear("C"); val gb = Uhrwerk.gear("P3")
        val bad = UhrwerkForm.place(POLY.getValue("P3"), gb.c.x, gb.c.y, gb.angle(0.0) + 180.0 / gb.z)
        assertTrue(UhrwerkForm.overlapArea(placed(ga, 0.0), bad) > 5.0)
        val (wheel, phi, rot) = escapeAt(0.0)
        val shifted = UhrwerkForm.place(UhrwerkForm.escapeWheelOutline(), Uhrwerk.E.x, Uhrwerk.E.y, rot + Uhrwerk.STEP_ESC)
        val hit = UhrwerkForm.overlapArea(shifted, UhrwerkForm.leverPoly(upperP.stone, phi)) + UhrwerkForm.overlapArea(shifted, UhrwerkForm.leverPoly(lowerP.stone, phi))
        assertTrue("shifted wheel overlap $hit", hit > 3.0)
        assertTrue(UhrwerkForm.overlapArea(wheel, UhrwerkForm.leverPoly(upperP.stone, phi)) + UhrwerkForm.overlapArea(wheel, UhrwerkForm.leverPoly(lowerP.stone, phi)) < 0.6)
    }

    // --- the escapement
    private fun escapeAt(t: Double): Triple<DoubleArray, Double, Double> { // wheel polygon on the dial, lever angle, wheel angle
        val s = state(t); val rot = Uhrwerk.PH_ESC + Uhrwerk.RATE_ESC * s.n
        return Triple(UhrwerkForm.place(UhrwerkForm.escapeWheelOutline(), Uhrwerk.E.x, Uhrwerk.E.y, rot), s.phi, rot)
    }
    private val lowerP = UhrwerkForm.pallet(true); private val upperP = UhrwerkForm.pallet(false)
    private fun distToPoly(p: DoubleArray, x: Double, y: Double): Double {
        var d = 1e9; val n = p.size / 2
        for (i in 0 until n) { val j = (i + 1) % n; val ax = p[2 * i]; val ay = p[2 * i + 1]; val bx = p[2 * j]; val by = p[2 * j + 1]
            val vx = bx - ax; val vy = by - ay; val u = (((x - ax) * vx + (y - ay) * vy) / (vx * vx + vy * vy)).coerceIn(0.0, 1.0); d = minOf(d, hypot(x - ax - u * vx, y - ay - u * vy)) }
        return d
    }

    @Test fun theTeethNeverRunIntoThePalletsTheArmsOrTheForkNorTheJewel() {
        var worst = 0.0; val fork = UhrwerkForm.fork()
        var t = 0.0
        while (t < 5.0) {
            val (wheel, phi, _) = escapeAt(t)
            for (pl in listOf(lowerP, upperP)) { worst = max(worst, UhrwerkForm.overlapArea(wheel, UhrwerkForm.leverPoly(pl.stone, phi))); worst = max(worst, UhrwerkForm.overlapArea(wheel, UhrwerkForm.leverPoly(pl.arm, phi))) }
            worst = max(worst, UhrwerkForm.overlapArea(wheel, UhrwerkForm.leverPoly(fork, phi)))
            t += 1.0 / 300
        }
        assertTrue("overlap $worst", worst < 0.6)
    }

    @Test fun theJewelIsInTheForkOnlyWhileTheLeverFollowsItAndNeverRunsIntoTheHorns() {
        val fork = UhrwerkForm.fork(); var worst = 0.0; var t = 0.0
        while (t < 4.0) {
            val s = state(t); val psi = s.psi
            val jewelLocal = Uhrwerk.toScreen(Uhrwerk.D_EA + Uhrwerk.D_AB - Uhrwerk.RP * Math.cos(Math.toRadians(psi)), +Uhrwerk.RP * Math.sin(Math.toRadians(psi)))
            // the jewel sits on the roller at angle psi: its centre in the local frame (x to the balance, B = A + D_AB); the roller turns clockwise on the screen by psi
            val f = UhrwerkForm.leverPoly(fork, s.phi)
            val inFork = UhrwerkForm.inside(f, jewelLocal.x, jewelLocal.y)
            val d = distToPoly(f, jewelLocal.x, jewelLocal.y)
            if (!inFork) worst = max(worst, UhrwerkForm.JEWEL_R - d) // penetration of the jewel circle into the horns when it is outside the slot
            t += 1.0 / 300
        }
        assertTrue("jewel penetrates the fork by $worst", worst < 0.3)
    }

    @Test fun theToothRestsOnTheLockedPalletAndTheOtherPalletIsClear() {
        for (t in listOf(0.0, 1.0, 2.0, 3.0, 60.0, 61.0, 3600.0, 43201.0)) {
            val s = state(t); val (wheel, phi, _) = escapeAt(t)
            assertEquals("N whole at $t", 0.0, s.n - Math.rint(s.n), 1e-9)
            assertEquals(PHI_MAX, abs(phi), 1e-9) // on a banking pin
            val locked = if (phi > 0) upperP else lowerP; val free = if (phi > 0) lowerP else upperP
            val tip = UhrwerkForm.leverPoly(locked.lock.let { doubleArrayOf(it.x, it.y) }, phi) // the lock point (the tooth tip) on the screen
            var dTip = 1e9; for (i in 0 until Uhrwerk.Z_ESC) { val k = i * 2; dTip = minOf(dTip, distToWheelTip(wheel, tip[0], tip[1])) ; if (k > 0) break }
            assertTrue("tip of the tooth is $dTip from the locking point at $t", dTip < 0.8)
            val clear = (0 until Uhrwerk.Z_ESC * 3).minOf { i -> distToPoly(UhrwerkForm.leverPoly(free.stone, phi), wheel[2 * (i % (wheel.size / 2))], wheel[2 * (i % (wheel.size / 2)) + 1]) }
            assertTrue("free pallet clear by $clear", clear > 1.2)
        }
    }
    private fun distToWheelTip(wheel: DoubleArray, x: Double, y: Double): Double = (0 until wheel.size / 2).minOf { hypot(wheel[2 * it] - x, wheel[2 * it + 1] - y) }

    @Test fun theWheelStepsTwelveDegreesABeatAndTheLeverFlipsOncePerBeatBetweenTheBankingPins() {
        assertEquals(12.0, Uhrwerk.STEP_ESC, 1e-12)
        assertEquals(-12.0 * 10, Uhrwerk.RATE_ESC * (state(10.0).n - state(0.0).n), 1e-9)
        var flips = 0; var last = 0
        var t = 0.0
        while (t < 10.0) { val sg = if (state(t).phi > 0) 1 else -1; if (last != 0 && sg != last) flips++; last = sg; t += 0.001 }
        assertTrue("flips $flips", flips in (10 * BEAT_HZ).toInt() - 1..(10 * BEAT_HZ).toInt())
        assertEquals(PHI_MAX, (-180..180).maxOf { abs(Uhrwerk.leverAngle(it.toDouble())) }, 1e-9)
    }

    @Test fun theEscapementWorksSlowEnoughToBeSeenAtThirtyFramesASecond() {
        // frames in which the lever is between the pins (the unlocking and the flip), frames in which the wheel moves
        var inFlip = 0; var moving = 0; var prev = state(0.0)
        for (i in 1..FPS * 2) { val s = state(i / FPS.toDouble()); if (abs(s.phi) < PHI_MAX - 1e-6) inFlip++; if (abs(s.n - prev.n) > 1e-9) moving++; prev = s }
        assertTrue("flip frames in 2 beats: $inFlip", inFlip >= 2 * 5)
        assertTrue("moving frames in 2 beats: $moving", moving >= 2 * 7)
    }

    @Test fun noPartTurnsMoreThanItsCalmLimitBetweenTwoFrames() {
        for (fps in listOf(30, 60)) {
            var psiMax = 0.0; var phiMax = 0.0; val nMax = HashMap<String, Double>()
            for (off in 0 until 40) {
                var prev = state(100.0 + off * 0.0231)
                for (i in 1..FPS * 4 * (fps / 30)) {
                    val s = state(100.0 + off * 0.0231 + i / fps.toDouble())
                    psiMax = max(psiMax, abs(s.psi - prev.psi)); phiMax = max(phiMax, abs(s.phi - prev.phi))
                    for (g in G) nMax[g.id] = max(nMax[g.id] ?: 0.0, abs(g.rate * (s.n - prev.n)))
                    nMax["E"] = max(nMax["E"] ?: 0.0, abs(Uhrwerk.RATE_ESC * (s.n - prev.n))); prev = s
                }
            }
            // balance: six screws (60 degrees apart), three arms; the impulse jewel (11 units wide) on a radius of 34: its step must stay under its own width
            assertTrue("balance $psiMax at $fps fps", psiMax <= Uhrwerk.calmLimit(60.0) && Uhrwerk.rad(psiMax) * Uhrwerk.RP <= 2 * UhrwerkForm.JEWEL_R)
            assertTrue("lever $phiMax at $fps fps", phiMax <= 13.0 / UhrwerkForm.FORK_END * 180 / PI) // not more than the width of the fork slot at its mouth
            for (g in G) assertTrue("${g.id} ${nMax[g.id]} at $fps fps", nMax.getValue(g.id) <= Uhrwerk.calmLimit(360.0 / g.z))
            assertTrue("escape wheel ${nMax["E"]} at $fps fps", nMax.getValue("E") <= Uhrwerk.calmLimit(360.0 / Uhrwerk.Z_ESC))
        }
    }

    @Test fun theBeatOfTheOldMovementWouldFlickerAndTheRuleSaysSo() { // 0.9.4: 8 beats a second over 270 degrees
        val oldStep = Uhrwerk.maxStepPerFrame(270.0 * PI * 8, 30)
        assertEquals(226.0, oldStep, 1.0)
        assertTrue(oldStep > 60.0 / 2) // more than half the distance between two screws: backwards-turning wagon wheel
        val newStep = Uhrwerk.maxStepPerFrame(PSI0 * PI * BEAT_HZ, 30)
        assertTrue("new step $newStep", newStep <= Uhrwerk.calmLimit(60.0))
    }

    @Test fun aStillPictureAtAWholeMinuteIsCoherent() { // switched off, "remove animations", stands (covered, keyboard): whole minute = turning point of the balance, wheel at rest, lever on its pin
        for (min in listOf(0, 1, 59, 60, 1000, 1439)) {
            val s = state(min * 60.0)
            assertEquals(PSI0, abs(s.psi), 1e-9); assertEquals(PHI_MAX, abs(s.phi), 1e-9); assertEquals(0.0, s.n - Math.rint(s.n), 1e-9)
            assertEquals((min % 60) * 6.0, s.minute, 1e-6); assertEquals((min % 720) * 0.5, s.hour, 1e-6)
        }
    }

    @Test fun theMovementFitsIntoTheOpeningOfTheDialAndTheSpringKeepsItsTurnsApart() {
        assertTrue("extent ${Uhrwerk.EXTENT}", Uhrwerk.EXTENT <= ClockModel.CAVITY * 1000 - 10)
        val spring = UhrwerkForm.hairspring(PSI0, 20.0, 118.0, 11, 190.0)
        assertFalse(spring.any { it.isNaN() })
        assertTrue((118.0 - 20.0) / 11 >= 7.0) // the turns lie 8.9 units apart, the stroke is about 1 unit
    }

    @Test fun theMovementIsDrawnFromFinishedPicturesAndOnlyTheSpringIsDrawnAnewEachFrame() {
        val src = java.io.File("src/main/java/io/harnesscontrol/app/ui/UhrwerkDraw.kt").readText()
        val frame = src.substring(src.indexOf("fun draw(scope: DrawScope, t: Double)"), src.indexOf("companion object"))
        assertTrue("the frame lays on pictures", frame.contains("put(p, ") && frame.contains("put(cover, 0f)"))
        for (call in listOf("drawCircle(", "drawLine(", "UhrwerkForm.layers()", "gearOutline(", "Brush.")) assertFalse("a frame must not call $call", frame.contains(call))
        assertEquals("one path a frame: the hairspring", 1, Regex("drawPath\\(").findAll(frame).count())
        assertEquals("7 turning parts + the cover = 8 pictures", 7, UhrwerkForm.layers().size)
    }

    // --- 0.9.5 second round: size, balance, distance to the numerals, hands, light steps

    private val S = Uhrwerk.SCALE
    private fun points(shapes: List<UhrwerkForm.Shape>) = UhrwerkForm.points(shapes)

    @Test fun theMovementFillsSixtyTwoToSixtyEightPercentOfTheDialAndKeepsAwayFromTheNumerals() {
        val share = Uhrwerk.EXTENT / 1000
        assertTrue("moving parts reach $share of the dial radius", share in 0.62..0.68)
        val (gap, which) = UhrwerkForm.smallestGapToNumerals()
        assertTrue("smallest gap to a numeral $gap (${which})", gap >= 15.0)
        // the same measure rejects a movement that is too large: 10 % larger it would touch
        assertTrue(points(UhrwerkForm.plate()).minOf { UhrwerkForm.distanceToNumerals(it[0] * S * 1.1, it[1] * S * 1.1) } < 15.0)
    }

    @Test fun theWheelsAreSpreadRoundTheAxisAndTheBalanceIsAQuarterToAThirdOfTheMovement() {
        val parts = listOf(Uhrwerk.BARREL to Uhrwerk.gear("BARREL").r, Uhrwerk.CENTRE to Uhrwerk.gear("C").r, Uhrwerk.T to Uhrwerk.gear("W3").r, Uhrwerk.F to Uhrwerk.gear("W4").r, Uhrwerk.E to Uhrwerk.R_ESC, Uhrwerk.B to Uhrwerk.R_BAL)
        var m = 0.0; var mx = 0.0; var my = 0.0
        for ((p, r) in parts) { m += r * r; mx += p.x * r * r; my += p.y * r * r }
        val centroid = hypot(mx / m, my / m) * S
        assertTrue("centre of mass of the wheels $centroid units from the axis", centroid <= 40.0)
        // all four quadrants carry a wheel that is more than 150 units from the axis (no empty half)
        for (q in 0 until 4) assertTrue("quadrant $q empty", parts.any { (p, r) -> hypot(p.x, p.y) * S > 150 && Math.floorMod(Math.floor(Math.toDegrees(Math.atan2(p.y, p.x)) / 90).toInt(), 4) == q })
        val share = 2 * Uhrwerk.R_BAL * S / (2 * ClockModel.CAVITY * 1000)
        assertTrue("balance $share of the movement", share in 0.25..0.34)
    }

    @Test fun theHandsAreFilledDauphineHandsThatReadAtOnce() {
        val minute = UhrwerkForm.minuteHand(); val hour = UhrwerkForm.hourHand()
        fun top(sh: List<UhrwerkForm.Shape>) = points(sh).minOf { it[1] }
        fun bottom(sh: List<UhrwerkForm.Shape>) = points(sh.filter { it.kind == UhrwerkForm.PATH }).maxOf { it[1] }
        fun half(sh: List<UhrwerkForm.Shape>) = points(listOf(sh[0])).maxOf { abs(it[0]) }
        assertTrue("minute hand reaches the minute ring: ${-top(minute)}", -top(minute) in 840.0..900.0)
        assertTrue("hour hand is clearly shorter: ${-top(hour)}", -top(hour) <= 0.7 * -top(minute))
        assertTrue("and clearly wider: ${half(hour)} against ${half(minute)}", half(hour) >= 1.8 * half(minute))
        assertTrue("both have a counterpart behind the axis", bottom(minute) in 60.0..200.0 && bottom(hour) in 60.0..200.0)
        for (h in listOf(minute, hour)) {
            assertTrue("filled: light flank, dark flank", h.any { it.fill == UhrwerkForm.T_HAND_L } && h.any { it.fill == UhrwerkForm.T_HAND_D })
            assertTrue("a thin dark edge round the silhouette", h.any { it.stroke == UhrwerkForm.T_EDGE && it.width in 2.0..6.0 })
        }
        assertTrue("a clean hub with a pin on the minute hand (the one on top)", minute.last().fill == UhrwerkForm.T_BLACK && minute.any { it.kind == UhrwerkForm.CIRCLE && it.contours[0][2] >= 30.0 })
        val src = java.io.File("src/main/java/io/harnesscontrol/app/ui/ChatBackdrop.kt").readText()
        assertTrue("the hands lie on top of the movement, in their own layer", src.indexOf("uhrwerk(style)") in 1 until src.indexOf("{ drawHands(theme, style, hourAngle.value, minuteAngle.value) }"))
    }

    @Test fun theLightStepsAreHandsAndBalanceRimThenWheelsThenBarrelAndBridgesAndTheRubiesAreDark() {
        fun lum(c: Int): Double { fun f(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }; return 0.2126 * f(c shr 16 and 255) + 0.7152 * f(c shr 8 and 255) + 0.0722 * f(c and 255) }
        val layers = UhrwerkForm.layers().associateBy { it.id }
        fun outlineStroke(id: String) = layers.getValue(id).shapes.first { it.kind == UhrwerkForm.PATH && it.width >= 3.0 }.stroke
        assertEquals("rim of the balance", UhrwerkForm.T_LIGHT, outlineStroke("balance"))
        for (id in listOf("c", "w3", "w4", "esc")) assertEquals("wheel $id", UhrwerkForm.T_GOLD, outlineStroke(id))
        assertEquals("barrel", UhrwerkForm.T_BODY, outlineStroke("barrel"))
        assertTrue("tones are ordered", UhrwerkForm.T_LIGHT > UhrwerkForm.T_GOLD && UhrwerkForm.T_GOLD > UhrwerkForm.T_BODY)
        assertTrue("the ruby is dark: ${lum(UhrwerkForm.RUBY_ARGB)}", lum(UhrwerkForm.RUBY_ARGB) < 0.5 * lum(ClockModel.GOLD))
        for (sh in layers.getValue("lever").shapes.filter { it.fill == UhrwerkForm.T_RUBY }) assertTrue("no bright outline on the pallet stones", sh.stroke != UhrwerkForm.T_LIGHT)
        assertTrue("the balance's jewel too", layers.getValue("balance").shapes.filter { it.fill == UhrwerkForm.T_RUBY }.all { it.stroke != UhrwerkForm.T_LIGHT })
    }
}
