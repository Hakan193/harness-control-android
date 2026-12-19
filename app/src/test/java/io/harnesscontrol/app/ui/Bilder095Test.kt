package io.harnesscontrol.app.ui

import androidx.compose.ui.geometry.Rect
import io.harnesscontrol.app.chat.KanalFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.9.5: preview with a text per picture, the viewer that flies out of the bubble, the shape of a picture in the bubble. The rules are plain functions, so they run here. */
class Bilder095Test {
    private fun same(a: Rect, b: Rect) { assertEquals(a.left, b.left, 0.01f); assertEquals(a.top, b.top, 0.01f); assertEquals(a.right, b.right, 0.01f); assertEquals(a.bottom, b.bottom, 0.01f) }

    // --- point 1: what lies behind a picture of another shape
    @Test fun theRestOfTheAreaIsTheDarkenedColourOfThePicture() {
        assertEquals(0xFF103254.toInt(), PictureRules.backdropColor(0xFF3399FF.toInt())) // 51, 153, 255 at a third (0.33)
        assertEquals(0xFF000000.toInt(), PictureRules.backdropColor(0xFF000000.toInt()))
        assertEquals(0xFF545454.toInt(), PictureRules.backdropColor(0x00FFFFFF)) // opaque whatever the picture's alpha
    }

    @Test fun theBlurExistsFromAndroid12AndNotBelow() {
        assertFalse(PictureRules.blurWorks(30)); assertTrue(PictureRules.blurWorks(31)); assertTrue(PictureRules.blurWorks(34))
    }

    // --- point 2: each picture has its own text, nothing is cut off silently
    @Test fun aCaptionTakesNoMoreThanTheServiceKeeps() {
        assertEquals(2000, PictureRules.CAPTION_MAX); assertEquals(KanalFiles.CAPTION_MAX, PictureRules.CAPTION_MAX)
        assertFalse(PictureRules.showCounter(1799)); assertTrue(PictureRules.showCounter(1800)); assertTrue(PictureRules.showCounter(2000))
    }

    @Test fun theTextOfTheChatFieldBecomesTheFirstCaptionOnlyIfItFitsWhole() {
        assertEquals("Schau mal", PictureRules.seedOf("  Schau mal \n"))
        assertNull(PictureRules.seedOf("")); assertNull(PictureRules.seedOf("   "))
        assertEquals(2000, PictureRules.seedOf("x".repeat(2000))?.length)
        assertNull(PictureRules.seedOf("x".repeat(2001))) // stays in the chat field: nothing is lost
    }

    @Test fun theCaptionGoesOutTrimmedAndEmptyStaysEmpty() {
        assertEquals(listOf("eins", "", "drei"), PictureRules.uploadPlan(listOf(" eins ", "  ", "drei\n")))
    }

    // --- point 3: several pictures, order and own text
    @Test fun thePicturesOfOneMessageAreAtMostTen() {
        assertEquals(10, MAX_PICTURES)
        assertEquals(10, PictureRules.room(0)); assertEquals(1, PictureRules.room(9)); assertEquals(0, PictureRules.room(10)); assertEquals(0, PictureRules.room(14))
    }

    @Test fun afterTakingOnePictureOutTheNextOneIsShownOrTheLast() {
        assertEquals(2, PictureRules.pageAfterRemove(2, 4)); assertEquals(2, PictureRules.pageAfterRemove(3, 3)); assertEquals(0, PictureRules.pageAfterRemove(0, 1)); assertEquals(0, PictureRules.pageAfterRemove(0, 0))
    }

    @Test fun everyPictureGoesWithItsOwnTextInTheOrderOfThePreview() {
        val paths = listOf("eins", "", "drei & vier").map { KanalFiles.uploadPath("work", "bild.jpg", it) }
        assertEquals(listOf("/v1/upload?session=work&name=bild.jpg&text=eins", "/v1/upload?session=work&name=bild.jpg", "/v1/upload?session=work&name=bild.jpg&text=drei+%26+vier"), paths)
    }

    // --- point 5: the picture flies out of the bubble and back
    @Test fun aPictureFittedIntoTheScreenIsCentredAndKeepsItsShape() {
        val r = fitRect(2000f, 1000f, 1080f, 2340f) // wide picture, tall screen
        same(Rect(0f, 900f, 1080f, 1440f), r)
        val t = fitRect(1000f, 2000f, 1080f, 2340f) // tall picture: the width limits it (1080/1000 = 1.08 < 2340/2000 = 1.17)
        same(Rect(0f, 90f, 1080f, 2250f), t)
    }

    @Test fun theFlightStartsOnTheBubbleAndEndsAtRest() {
        val fit = Rect(0f, 900f, 1080f, 1440f); val origin = Rect(100f, 300f, 340f, 420f)
        val start = flightTransform(origin, fit, 0f)
        // the top left corner of the resting picture lands on the top left corner of the bubble, its width becomes the bubble's width
        assertEquals(origin.left, fit.left * start.scale + start.tx, 0.001f); assertEquals(origin.top, fit.top * start.scale + start.ty, 0.001f)
        assertEquals(origin.width, fit.width * start.scale, 0.001f)
        val end = flightTransform(origin, fit, 1f)
        assertEquals(1f, end.scale, 0f); assertEquals(0f, end.tx, 0f); assertEquals(0f, end.ty, 0f)
        val mid = flightTransform(origin, fit, 0.5f)
        assertEquals((origin.width + fit.width) / 2f, fit.width * mid.scale, 0.001f)
    }

    @Test fun theViewerKnowsWhereThePicturesAreAndForgetsThem() {
        ViewerOrigins.put("a1b2c3d4a1b2c3d4", Rect(1f, 2f, 3f, 4f))
        assertNotNull(ViewerOrigins.get("a1b2c3d4a1b2c3d4")); assertNull(ViewerOrigins.get(null)); assertNull(ViewerOrigins.get("ffffffffffffffff"))
        ViewerOrigins.remove("a1b2c3d4a1b2c3d4"); assertNull(ViewerOrigins.get("a1b2c3d4a1b2c3d4"))
        assertTrue(FLIGHT_CLOSE_MS < FLIGHT_OPEN_MS) // closing is shorter than opening (rule of the premium motion)
    }

    // --- point 6: the right shape from the first frame
    @Test fun theShapeOfAPictureIsItsRatioWithinWhatABubbleShowsWell() {
        assertEquals(1.5f, PictureShape.ratio(3000, 2000)!!, 0.001f)
        assertEquals(1f, PictureShape.ratio(500, 500)!!, 0.001f)
        assertEquals(0.6f, PictureShape.ratio(1000, 4000)!!, 0.001f) // a tall strip is cut at the sides, the bubble stays small
        assertEquals(1.8f, PictureShape.ratio(4000, 1000)!!, 0.001f)
        assertNull(PictureShape.ratio(0, 100)); assertNull(PictureShape.ratio(100, -1))
    }

    @Test fun theShapeIsKeptAsTextAndReadBackWhole() {
        assertEquals(PictureShape.ratio(1080, 1920), PictureShape.unpack(PictureShape.pack(1080, 1920)))
        assertNull(PictureShape.unpack(null)); assertNull(PictureShape.unpack("kaputt")); assertNull(PictureShape.unpack("10x")); assertNull(PictureShape.unpack("0x10"))
    }

    @Test fun onlyPicturesOfThisPhoneAreFoundByTheirNameBecauseOtherNamesRepeat() {
        assertEquals("name:bild-20261219-001234-567.jpg", PictureShape.nameKey("bild-20261219-001234-567.jpg"))
        assertNull(PictureShape.nameKey("screenshot.png")) // two screenshots of the assistant share a name and not a shape
        assertEquals("id:a1b2c3d4a1b2c3d4", PictureShape.idKey("a1b2c3d4a1b2c3d4"))
    }

    // --- point 4: the tools still overwrite and still strip
    @Test fun aPictureThatIsPreparedWithoutEditsKeepsEveryPixel() {
        val src = Pixels(8, 6, IntArray(48) { 0xFF000000.toInt() or ((it + 1) * 5231) })
        val out = ImageOps.render(src, emptyList(), null, 1) // what ImageFiles.prepare does to every picture on its way into the preview
        assertEquals(8, out.w); assertEquals(6, out.h)
        assertTrue(src.px.contentEquals(out.px))
    }
}
