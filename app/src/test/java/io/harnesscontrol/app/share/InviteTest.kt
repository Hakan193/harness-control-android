package io.harnesscontrol.app.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

class InviteTest {
    private fun fullFp(seed: Int) = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(ByteArray(32) { (it * 7 + seed).toByte() })
    private fun fp(seed: Int) = FingerprintShort.of(fullFp(seed))!!
    private fun tok(c: Char) = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16) { (c.code + it * 5).toByte() }) // 22 characters
    private val one = Invite(1_797_240_000, listOf(ServerInvite("server.example.org", 22, fp(1), tok('a'), "i7f3a9c1")))
    private val two = Invite(1_797_240_000, listOf(ServerInvite("server.example.org", 22, fp(1), tok('a'), "i7f3a9c1"), ServerInvite("home.example.net", 2222, fp(2), tok('b'), "i2c8d4e5")))

    @Test fun linkRoundTripKeepsEveryField() {
        assertEquals(one, InviteLink.decode(InviteLink.encode(one))!!)
        assertEquals(two, InviteLink.decode(InviteLink.encode(two))!!)
    }

    @Test fun linkHoldsOnlyAddressShortFingerprintTokenAndId() {
        val link = InviteLink.encode(two)
        assertTrue(link.startsWith("hcshare://join/"))
        assertEquals(1 + 2 * 5, link.removePrefix(InviteLink.PREFIX).split('/').size) // expiry + five fields per server: no names, no instances, no rights
        assertFalse(link.contains("write", ignoreCase = true)); assertFalse(link.contains("password", ignoreCase = true))
    }

    @Test fun anythingElseIsNotAnInvitation() {
        for (bad in listOf("", "hello", "https://example.org/join/x", "hcshare://join/", "hcshare://join/zz/h/22/fp", "hcshare://join/%%%")) assertNull(bad, InviteLink.decode(bad))
    }

    @Test fun weakOrMalformedFieldsAreRefused() {
        val ok = InviteLink.encode(one)
        val parts = ok.removePrefix(InviteLink.PREFIX).split('/')
        val exp = parts[0]; val host = parts[1]; val port = parts[2]; val f = parts[3]; val t = parts[4]; val id = parts[5]
        fun link(h: String = host, p: String = port, ff: String = f, tt: String = t, i: String = id) = "${InviteLink.PREFIX}$exp/$h/$p/$ff/$tt/$i"
        assertEquals(one, InviteLink.decode(link()))
        assertNull(InviteLink.decode(link(tt = "short")))
        assertNull(InviteLink.decode(link(p = "70000"))); assertNull(InviteLink.decode(link(p = "x")))
        assertNull(InviteLink.decode(link(ff = "short"))); assertNull(InviteLink.decode(link(ff = "!".repeat(22))))
        assertNull(InviteLink.decode(link(i = "a b"))); assertNull(InviteLink.decode(link(h = "")))
        assertNull(InviteLink.decode(ok + "/extra")) // fields come in fives
    }

    @Test fun surroundingBlanksAreFine() = assertEquals(one, InviteLink.decode("  \n" + InviteLink.encode(one) + "\r\n"))

    @Test fun inviteExpiresAfterItsTime() {
        assertFalse(one.expired(1_797_239_999)); assertTrue(one.expired(1_797_240_000)); assertTrue(one.expired(1_800_000_000))
    }

    @Test fun readingIsImpliedByEveryOtherRight() {
        assertEquals(setOf(Right.READ, Right.WRITE), normalized(setOf(Right.WRITE)))
        assertEquals(setOf(Right.READ, Right.PREVIEW), normalized(setOf(Right.PREVIEW)))
        assertEquals(emptySet<Right>(), normalized(emptySet()))
    }

    // --- short fingerprint
    @Test fun shortFingerprintIsTheFirst16BytesAndMatchesOnlyItsKey() {
        val full = fullFp(1)
        val s = FingerprintShort.of(full)!!
        assertEquals(22, s.length); assertTrue(FingerprintShort.matches(full, s))
        assertFalse(FingerprintShort.matches(fullFp(2), s)); assertFalse(FingerprintShort.matches(full, s.dropLast(1))); assertFalse(FingerprintShort.matches(full, ""))
        assertNull(FingerprintShort.of("SHA256:abc")); assertNull(FingerprintShort.of("nonsense!"))
    }

    // --- device id
    @Test fun deviceIdIsAShortFormOfTheKeyFingerprint() {
        val a = deviceIdOf(ByteArray(65) { it.toByte() })
        assertTrue(a, DEVICE_ID_FORMAT.matches(a))
        assertEquals(a, deviceIdOf(ByteArray(65) { it.toByte() }))
        assertNotEquals(a, deviceIdOf(ByteArray(65) { (it + 1).toByte() }))
    }

    @Test fun deviceIdOfKnownKeyIsTheStartOfItsSha256() {
        assertEquals("HC-E3B0-C442", deviceIdOf(ByteArray(0))) // SHA-256 of nothing starts e3b0c442 (RFC test vector)
    }

    // --- QR
    private fun version(m: com.google.zxing.common.BitMatrix) = (m.width - 4 - 17) / 4 // 17 + 4*version modules, plus the 2-module quiet border on both sides

    @Test fun theCodeOfOneOrTwoServersIsAtMostVersion10() {
        val v1 = version(Qr.encode(InviteLink.encode(one))); val v2 = version(Qr.encode(InviteLink.encode(two)))
        assertTrue("one server: version $v1", v1 <= 8); assertTrue("two servers: version $v2", v2 <= 10)
    }

    @Test fun qrRoundTripOfARealInviteLink() {
        val link = InviteLink.encode(two)
        val m = Qr.encode(link)
        val px = Qr.pixels(m, 6)
        assertEquals(link, Qr.decode(px, m.width * 6, m.height * 6))
        assertEquals(two, InviteLink.decode(Qr.decode(px, m.width * 6, m.height * 6)!!))
    }

    /** A screenshot of the code as it is sent around: smaller, then JPEG. */
    private fun screenshotOf(link: String, scale: Int, shrinkTo: Double, quality: Float): Triple<IntArray, Int, Int> {
        val m = Qr.encode(link); val w = m.width * scale; val h = m.height * scale
        val big = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { it.setRGB(0, 0, w, h, Qr.pixels(m, scale), 0, w) }
        val sw = (w * shrinkTo).toInt(); val sh = (h * shrinkTo).toInt()
        val small = BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB).also { g -> g.createGraphics().apply { setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR); drawImage(big, 0, 0, sw, sh, null); dispose() } }
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        writer.output = ImageIO.createImageOutputStream(out)
        val p = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality }
        writer.write(null, IIOImage(small, null, null), p); writer.dispose()
        val back = ImageIO.read(ByteArrayInputStream(out.toByteArray()))
        return Triple(back.getRGB(0, 0, back.width, back.height, null, 0, back.width), back.width, back.height)
    }

    @Test fun aScreenshotAtHalfSizeAndJpegQuality60IsStillRead() {
        for (inv in listOf(one, two)) {
            val link = InviteLink.encode(inv)
            for (scale in listOf(5, 8)) {
                val (px, w, h) = screenshotOf(link, scale, 0.5, 0.6f)
                assertEquals("${inv.servers.size} server(s), scale $scale", link, Qr.decode(px, w, h))
            }
        }
    }

    @Test fun aSlightlyDamagedCodeStillReads() {
        val link = InviteLink.encode(two)
        val m = Qr.encode(link)
        val s = 6; val w = m.width * s
        val px = Qr.pixels(m, s)
        for (y in w / 2 until w / 2 + 3 * s) for (x in w / 2 until w / 2 + 3 * s) px[y * w + x] = 0xFFFFFFFF.toInt() // a small blot
        assertEquals(link, Qr.decode(px, w, m.height * s))
    }

    @Test fun aCodeShownBigOnAScreenIsFoundToo() {
        val link = InviteLink.encode(two)
        val m = Qr.encode(link)
        for (scale in listOf(2, 4, 6, 8, 10)) assertEquals("scale $scale", link, Qr.decode(Qr.pixels(m, scale), m.width * scale, m.height * scale))
    }

    @Test fun aCameraFrameWithPaddedRowsIsRead() {
        val link = InviteLink.encode(two)
        val m = Qr.encode(link); val sc = 3; val w = m.width * sc; val h = m.height * sc; val stride = w + 16
        val px = Qr.pixels(m, sc)
        val y = ByteArray(stride * h) { 0x80.toByte() } // camera brightness plane: rows are longer than the picture is wide
        for (r in 0 until h) for (c in 0 until w) y[r * stride + c] = if (px[r * w + c] == 0xFF000000.toInt()) 0 else 0xFF.toByte()
        assertEquals(link, Qr.decodeLuma(y, stride, w, h))
        assertNull(Qr.decodeLuma(ByteArray(stride * h) { 0x80.toByte() }, stride, w, h))
    }

    @Test fun anImageWithoutACodeGivesNull() = assertNull(Qr.decode(IntArray(200 * 200) { 0xFF808080.toInt() }, 200, 200))
}
