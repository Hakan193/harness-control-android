package io.harnesscontrol.app.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** The picture editor's rules: blacked-out areas lose their pixels for good, crops are real, and no metadata leaves with the picture. */
class ImageEditorTest {
    private val BLACK = 0xFF000000.toInt()
    private val RED = 0xFFFF0000.toInt()

    /** Every pixel has its own value (and is not black), so a surviving original pixel is always recognised. */
    private fun picture(w: Int = 20, h: Int = 16, alpha: Int = 0xFF) =
        Pixels(w, h, IntArray(w * h) { (alpha shl 24) or (((it + 1) * 7919) and 0xFFFFFF).coerceAtLeast(0x010101) })

    @Test fun redactOverwritesEveryPixelOfTheAreaAndNothingElse() {
        val src = picture()
        val out = ImageOps.render(src, listOf(Mark.Redact(3, 4, 9, 11)), null, 3)
        for (y in 0 until src.h) for (x in 0 until src.w) {
            if (x in 3 until 9 && y in 4 until 11) assertEquals("($x,$y) must be black", BLACK, out[x, y])
            else assertEquals("($x,$y) must be untouched", src[x, y], out[x, y])
        }
    }

    @Test fun redactIsOpaqueEvenOnTransparentPixels() {
        val out = ImageOps.render(picture(alpha = 0x40), listOf(Mark.Redact(0, 0, 5, 5)), null, 3)
        assertEquals(BLACK, out[2, 2])
    }

    @Test fun redactDragFromBottomRightAndOutsideTheEdgeStillBlacksOutTheVisiblePart() {
        val src = picture()
        val out = ImageOps.render(src, listOf(Mark.Redact(30, 30, 15, 12)), null, 3)
        assertEquals(BLACK, out[15, 12]); assertEquals(BLACK, out[19, 15])
        assertEquals(src[14, 12], out[14, 12]); assertEquals(src[15, 11], out[15, 11])
    }

    @Test fun redactStaysBlackWhenAnArrowWasDrawnThereBefore() {
        val out = ImageOps.render(picture(), listOf(Mark.Arrow(1, 1, 18, 14, RED), Mark.Redact(0, 0, 20, 16)), null, 3)
        assertTrue(out.px.all { it == BLACK })
    }

    @Test fun sourceIsNeverChanged() {
        val src = picture(); val copy = src.px.copyOf()
        ImageOps.render(src, listOf(Mark.Redact(0, 0, 20, 16), Mark.Frame(1, 1, 5, 5, RED)), CropBox(2, 2, 10, 10), 3)
        assertArrayEquals(copy, src.px)
    }

    @Test fun cropKeepsExactlyTheChosenPartAndDropsTheRest() {
        val src = picture()
        val out = ImageOps.render(src, emptyList(), CropBox(4, 2, 12, 9), 3)
        assertEquals(8, out.w); assertEquals(7, out.h)
        for (y in 0 until out.h) for (x in 0 until out.w) assertEquals(src[x + 4, y + 2], out[x, y])
    }

    @Test fun cropIsClippedAndAnEmptyCropMeansWholePicture() {
        val src = picture()
        val clipped = ImageOps.render(src, emptyList(), CropBox(-5, -5, 100, 100), 3)
        assertEquals(20, clipped.w); assertEquals(16, clipped.h)
        val empty = ImageOps.render(src, emptyList(), CropBox(5, 5, 5, 9), 3)
        assertEquals(20, empty.w); assertEquals(16, empty.h)
    }

    @Test fun marksAreInPictureCoordinatesAndCropComesLast() {
        val src = picture()
        val out = ImageOps.render(src, listOf(Mark.Redact(10, 10, 14, 14)), CropBox(8, 8, 16, 16), 3)
        assertEquals(BLACK, out[2, 2]); assertEquals(BLACK, out[5, 5]); assertEquals(src[14, 14], out[6, 6])
    }

    @Test fun frameDrawsTheEdgesNotTheInside() {
        val src = picture(40, 40)
        val out = ImageOps.render(src, listOf(Mark.Frame(5, 5, 30, 30, RED)), null, 1)
        assertEquals(RED, out[5, 15]); assertEquals(RED, out[30, 15]); assertEquals(RED, out[15, 5]); assertEquals(RED, out[15, 30])
        assertEquals(src[15, 15], out[15, 15])
    }

    @Test fun arrowReachesBothEndsAndHasAHead() {
        val src = picture(60, 40)
        val out = ImageOps.render(src, listOf(Mark.Arrow(5, 20, 50, 20, RED)), null, 1)
        assertEquals(RED, out[5, 20]); assertEquals(RED, out[50, 20]); assertEquals(RED, out[27, 20])
        assertTrue("arrow head: red pixels beside the shaft near the tip", (38..49).any { x -> (0 until 40).any { y -> y != 20 && out[x, y] == RED } })
    }

    @Test fun freehandJoinsItsPoints() {
        val src = picture(40, 40)
        val out = ImageOps.render(src, listOf(Mark.Free(listOf(5 to 5, 5 to 30, 30 to 30), RED)), null, 1)
        assertEquals(RED, out[5, 18]); assertEquals(RED, out[18, 30]); assertEquals(src[18, 18], out[18, 18])
    }

    // --- metadata: what the saved JPEG may still contain

    private fun segment(marker: Int, body: ByteArray): ByteArray {
        val len = body.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (len shr 8).toByte(), len.toByte()) + body
    }

    private fun jpegWithMetadata(): Pair<ByteArray, ByteArray> {
        val img = BufferedImage(33, 21, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 21) for (x in 0 until 33) img.setRGB(x, y, (x * 7 shl 16) or (y * 11 shl 8) or (x + y))
        val plain = ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
        assertTrue(plain[0] == 0xFF.toByte() && plain[1] == 0xD8.toByte())
        val exif = segment(0xE1, "Exif\u0000\u0000GPSLatitude=48.137154;GPSLongitude=11.576124;Make=SecretPhone".toByteArray(Charsets.ISO_8859_1))
        val xmp = segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta>photographer</x:xmpmeta>".toByteArray(Charsets.ISO_8859_1))
        val iptc = segment(0xED, "Photoshop 3.0\u0000IPTC-Name".toByteArray(Charsets.ISO_8859_1))
        val com = segment(0xFE, "comment-with-address".toByteArray(Charsets.ISO_8859_1))
        val trailing = "TRAILER-SECOND-IMAGE".toByteArray(Charsets.ISO_8859_1)
        // after SOI: metadata segments; at the end: data behind EOI (some phones append a second picture there)
        return (plain.copyOfRange(0, 2) + exif + xmp + iptc + com + plain.copyOfRange(2, plain.size) + trailing) to plain
    }

    private fun decode(b: ByteArray) = ImageIO.read(ByteArrayInputStream(b))

    @Test fun jpegLosesExifGpsXmpIptcCommentsAndTrailingData() {
        val (dirty, _) = jpegWithMetadata()
        val clean = ImageOps.stripJpeg(dirty)
        val text = String(clean, Charsets.ISO_8859_1)
        for (s in listOf("Exif", "GPSLatitude", "GPSLongitude", "SecretPhone", "xmpmeta", "Photoshop", "IPTC", "comment-with-address", "TRAILER")) assertFalse("'$s' must be gone", text.contains(s))
        assertTrue(clean.size < dirty.size)
    }

    @Test fun strippedJpegLooksTheSame() {
        val (dirty, plain) = jpegWithMetadata()
        val a = decode(plain); val b = decode(ImageOps.stripJpeg(dirty))
        assertEquals(a.width, b.width); assertEquals(a.height, b.height)
        for (y in 0 until a.height) for (x in 0 until a.width) assertEquals(a.getRGB(x, y), b.getRGB(x, y))
    }

    @Test fun jfifHeaderWithAnEmbeddedThumbnailIsDropped() {
        val (dirty, _) = jpegWithMetadata()
        // JFIF APP0: version 1.1, no units, density 1:1, thumbnail 5x1 pixels (15 bytes RGB)
        val thumb = "JFIF\u0000".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(1, 1, 0, 0, 1, 0, 1, 5, 1) + "THUMBNAILPIXELS".toByteArray(Charsets.ISO_8859_1)
        val withThumb = dirty.copyOfRange(0, 2) + segment(0xE0, thumb) + dirty.copyOfRange(2, dirty.size)
        val clean = ImageOps.stripJpeg(withThumb)
        assertFalse(String(clean, Charsets.ISO_8859_1).contains("THUMBNAILPIXELS"))
        assertEquals(33, decode(clean).width)
    }

    @Test fun nonJpegBytesPassUnchanged() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2, 3)
        assertArrayEquals(png, ImageOps.stripJpeg(png))
    }
}
