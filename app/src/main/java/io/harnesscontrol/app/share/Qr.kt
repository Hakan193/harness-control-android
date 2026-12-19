package io.harnesscontrol.app.share

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR codes, made and read on the phone. */
object Qr {
    /** The dark modules of [text] with a quiet border of 2 modules. Error correction M: robust enough for a screenshot or a photo of a screen. */
    fun encode(text: String): BitMatrix = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 2),
    )

    /** ARGB pixels of [m], [scale] pixels per module. */
    fun pixels(m: BitMatrix, scale: Int): IntArray {
        val w = m.width * scale
        return IntArray(w * m.height * scale) { i -> if (m.get(i % w / scale, i / w / scale)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    }

    /**
     * The text of the QR code in [argb] (width [w], height [h]), or null if there is none. A picture with big, clean modules (a screenshot of a code
     * shown on a screen) is not found by the detector at full size, so smaller copies are tried too.
     */
    fun decode(argb: IntArray, w: Int, h: Int): String? {
        for (f in listOf(1, 2, 3, 4, 6, 8)) {
            val (px, pw, ph) = if (f == 1) Triple(argb, w, h) else shrink(argb, w, h, f)
            if (pw < 40 || ph < 40) break
            try { return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(pw, ph, px)))).text } catch (_: Exception) { }
        }
        return null
    }

    /** [argb] reduced by [f] in each direction (average of each f x f block). */
    private fun shrink(argb: IntArray, w: Int, h: Int, f: Int): Triple<IntArray, Int, Int> {
        val nw = w / f; val nh = h / f
        val out = IntArray(nw * nh) { i ->
            val x0 = i % nw * f; val y0 = i / nw * f
            var r = 0; var g = 0; var b = 0
            for (y in y0 until y0 + f) for (x in x0 until x0 + f) { val c = argb[y * w + x]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255 }
            val n = f * f
            (0xFF shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
        }
        return Triple(out, nw, nh)
    }

    /** Same for a frame of the camera: [y] is the brightness plane (row stride [stride]) as the camera gives it. */
    fun decodeLuma(y: ByteArray, stride: Int, w: Int, h: Int): String? = try {
        val src = com.google.zxing.PlanarYUVLuminanceSource(y, stride, h, 0, 0, w, h, false)
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(src))).text
    } catch (_: Exception) {
        null
    }
}
