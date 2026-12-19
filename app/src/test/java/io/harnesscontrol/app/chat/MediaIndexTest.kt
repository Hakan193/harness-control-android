package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale

/**
 * 0.9.5 package "Medien" (pictures and files are nowhere together): what the page shows, made from the whole chat. Points of the order: 2 pictures by month, 3 files with search,
 * 4 links, 5 "Im Chat zeigen", 7 the source and what the service no longer has.
 */
class MediaIndexTest {
    private fun at(iso: String) = Instant.parse(iso).epochSecond.toDouble()
    private fun pic(fid: String, ts: Double, sender: Sender = Sender.USER, name: String = "$fid.jpg") =
        TextItem("f:$fid", ts, sender, name, Attachment(name, "", 1000, Way.DOWN, fid, "image/jpeg"))
    private fun file(fid: String, ts: Double, name: String, mime: String = "application/octet-stream", sender: Sender = Sender.ASSISTANT) =
        TextItem("f:$fid", ts, sender, name, Attachment(name, "", 5000, Way.DOWN, fid, mime))
    private fun text(id: String, ts: Double, t: String, sender: Sender = Sender.ASSISTANT) = TextItem(id, ts, sender, t)

    // --- point 2: pictures, newest first, grouped by month
    @Test fun picturesAreNewestFirstAndOnlyThoseThePhoneCanFetch() {
        val old = TextItem("f:old", 5.0, Sender.USER, "old.jpg", Attachment("old.jpg", "/srv/old.jpg", 10, Way.UP, null, "image/jpeg")) // the old way: no id, no fetch
        val items = listOf(text("t1", 1.0, "hi"), pic("a", 10.0), old, file("b", 20.0, "x.pdf"), pic("c", 30.0))
        val d = MediaIndex.of(items)
        assertEquals(listOf("f:c", "f:a"), d.images.map { it.itemId })
        assertEquals(listOf("f:b"), d.files.map { it.itemId })
    }

    @Test fun picturesFormGroupsByMonthNewestFirst() {
        val items = listOf(pic("n", at("2026-11-30T12:00:00Z")), pic("d1", at("2026-12-02T12:00:00Z")), pic("d2", at("2026-12-15T12:00:00Z")))
        val g = MediaIndex.of(items, ZoneOffset.UTC).months
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11)), g.map { it.month })
        assertEquals(listOf(listOf("f:d2", "f:d1"), listOf("f:n")), g.map { grp -> grp.images.map { it.itemId } })
    }

    @Test fun aPictureWithoutTimeTakesTheMonthOfItsOlderNeighbour() {
        val items = listOf(pic("n", at("2026-11-30T12:00:00Z")), pic("u", 0.0), pic("d", at("2026-12-15T12:00:00Z")))
        val g = MediaIndex.months(MediaIndex.of(items).images, ZoneOffset.UTC)
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11)), g.map { it.month }) // newest first: d | u, n -> u sits with n
        assertEquals(listOf("f:u", "f:n"), g[1].images.map { it.itemId })
        assertEquals(listOf(null), MediaIndex.months(MediaIndex.of(listOf(pic("x", 0.0))).images, ZoneOffset.UTC).map { it.month })
        assertTrue(MediaIndex.months(emptyList(), ZoneOffset.UTC).isEmpty())
    }

    @Test fun theMonthHeaderIsWrittenInTheLanguageOfThePhone() {
        assertEquals("Dezember 2026", monthLabel(YearMonth.of(2026, 12), Locale.GERMAN))
        assertEquals("December 2026", monthLabel(YearMonth.of(2026, 12), Locale.ENGLISH))
        assertEquals("", mediaDate(0.0)); assertEquals("15.12.2026", mediaDate(at("2026-12-15T12:00:00Z"), ZoneOffset.UTC, Locale.GERMANY))
    }

    // --- point 3: files with search
    @Test fun filesAreFoundByEveryWordOfTheirNameCaseIgnored() {
        val files = MediaIndex.of(listOf(file("1", 1.0, "Report.pdf"), file("2", 2.0, "report_new.docx"), file("3", 3.0, "Foto.zip"))).files
        assertEquals(listOf("f:2", "f:1"), MediaIndex.filterFiles(files, "REPORT").map { it.itemId })
        assertEquals(listOf("f:2"), MediaIndex.filterFiles(files, "report docx").map { it.itemId })
        assertEquals(3, MediaIndex.filterFiles(files, "  ").size)
        assertTrue(MediaIndex.filterFiles(files, "xyz").isEmpty())
    }

    @Test fun theKindOfAFileComesFromItsEndingElseFromItsType() {
        assertEquals(FileKind.PDF, fileKind("Plan.PDF", null)); assertEquals(FileKind.PDF, fileKind("plan", "application/pdf"))
        assertEquals(FileKind.APK, fileKind("app.apk", "application/octet-stream")); assertEquals(FileKind.VIDEO, fileKind("clip.bin", "video/mp4"))
        assertEquals(FileKind.ARCHIVE, fileKind("a.tar.gz", null)); assertEquals(FileKind.SHEET, fileKind("z.xlsx", null)); assertEquals(FileKind.OTHER, fileKind("x", null))
    }

    // --- point 6: sharing several files at once
    @Test fun severalFilesAreSharedWithTheirCommonType() {
        assertEquals("image/jpeg", commonMime(listOf("image/jpeg", "image/jpeg")))
        assertEquals("image/*", commonMime(listOf("image/jpeg", "image/png")))
        assertEquals("*/*", commonMime(listOf("image/jpeg", "application/pdf"))); assertEquals("*/*", commonMime(listOf("image/jpeg", null)))
    }

    // --- point 4: links
    @Test fun linksAreTakenFromTheTextNotFromQuotesOrCode() {
        val t = text("m1", 1.0, "> https://quoted.example.com/q\n\nSiehe https://example.com/a. Und [Doku](https://example.org/b) sowie `https://code.example.net/c` und\n```\nhttps://fence.example.net/d\n```")
        val l = MediaIndex.of(listOf(t)).links
        assertEquals(listOf("https://example.com/a", "https://example.org/b"), l.map { it.url })
        assertEquals(listOf("example.com", "example.org"), l.map { it.host }); assertTrue(l.all { it.itemId == "m1" })
    }

    @Test fun theCaptionOfAFileCountsAsTextButItsNameDoesNot() {
        val f = TextItem("f:p", 2.0, Sender.USER, "https://name.example.com.pdf", Attachment("https://name.example.com.pdf", "", 1, Way.UP, "p", "application/pdf", "Schau https://example.com/cap"))
        assertEquals(listOf("https://example.com/cap"), MediaIndex.of(listOf(f)).links.map { it.url })
    }

    @Test fun linksAreNewestFirstAndOncePerMessage() {
        val l = MediaIndex.of(listOf(text("a", 1.0, "https://example.com/1 https://example.com/1"), text("b", 2.0, "https://example.com/2"))).links
        assertEquals(listOf("b", "a"), l.map { it.itemId }); assertEquals(2, l.size)
    }

    @Test fun addressesOfThisPhoneAndOfInnerNetworksAreNotOffered() {
        val bad = listOf(
            "http://localhost:8080/", "http://127.0.0.1/", "http://127.1.2.3/x", "http://10.0.0.2/", "http://192.168.1.5/x", "http://172.16.0.1/", "http://172.31.255.1/", "http://169.254.169.254/latest",
            "http://100.64.0.1/", "http://0.0.0.0/", "http://224.0.0.1/", "http://nas.local/x", "http://printer.lan/", "https://intranet/x", "https://server.internal/x", "http://app.localhost/",
            "https://user@example.com/", "https://bank.example.com@evil.example.org/", "http://[::1]/", "http://2130706433/", "http://0x7f.0.0.1/", "http://010.0.0.1/", "https://xn--pple-43d.com/",
            "javascript:alert(1)", "file:///etc/passwd", "ftp://example.com/x", "intent://x#Intent;end", "http://example.com:80abc/", "http://256.1.1.1/", "https://example/", "http://1.2.3/",
        )
        for (u in bad) assertFalse("$u must not be offered", LinkRules.offerable(u))
    }

    @Test fun webAddressesOfTheOpenInternetAreOffered() {
        for (u in listOf("https://example.com/a", "http://8.8.8.8/x", "https://sub.example.co.uk:8443/p?q=1#f", "http://172.32.0.1/", "http://100.63.0.1/", "https://github.com/example/x")) assertTrue("$u should be offered", LinkRules.offerable(u))
        assertEquals("example.com", LinkRules.hostOf("https://Example.COM.:443/x")); assertNull(LinkRules.hostOf("https://u@example.com/"))
    }

    // --- point 5: "Im Chat zeigen"
    @Test fun everyEntryOfThePageIsFoundAgainInTheChatEvenFarUp() {
        val items = listOf(pic("far", 1.0)) + (0 until 3000).map { text("t$it", it + 2.0, "x") } + pic("p", 9000.0)
        assertEquals(listOf("f:p", "f:far"), MediaIndex.of(items).images.map { it.itemId })
        assertEquals(0, MediaIndex.chatIndexOf(items, "f:far")); assertEquals(3001, MediaIndex.chatIndexOf(items, "f:p")); assertNull(MediaIndex.chatIndexOf(items, "gone"))
        assertTrue("the mark is short but long enough to see", MediaIndex.FLASH_MS in 800..4000)
    }

    // --- point 7: what the service no longer has, and how the page keeps the pictures
    @Test fun onlyAnAnswerOf404MeansGoneEverythingElseIsNoAnswer() {
        assertSame(FileFetch.Gone, fetchFailure("http404"))
        for (w in listOf("http500", "http401", "length", "checksum", "path", "nofiles")) assertSame(w, FileFetch.Offline, fetchFailure(w))
    }

    @Test fun aLongPictureIsReadSmallInStepsOfTwo() {
        assertEquals(16, thumbSample(4000, 3000, 360)); assertEquals(1, thumbSample(300, 200, 360)); assertEquals(2, thumbSample(720, 100, 360)); assertEquals(1, thumbSample(0, 0, 360))
    }

    @Test fun theMemoryOfTheGridIsABoundedShareOfTheApp() {
        assertEquals(16L shl 20, thumbBudget(256L shl 20)); assertEquals(4L shl 20, thumbBudget(16L shl 20)); assertEquals(32L shl 20, thumbBudget(8L shl 30))
    }

    @Test fun theCacheDropsTheOneUsedLongestAgoAndKeepsWithinItsBound() {
        val c = ByteLru<String, Int>(10) { it.toLong() }
        c.put("a", 4); c.put("b", 4); c.get("a"); c.put("c", 4)
        assertNull(c.get("b")); assertEquals(4, c.get("a")); assertEquals(4, c.get("c")); assertEquals(8L, c.usedBytes)
        c.put("big", 11); assertNull(c.get("big")); assertEquals(2, c.size)
        c.put("a", 6); assertEquals(6, c.get("a")); assertEquals(10L, c.usedBytes) // replaced, not added
    }

    // --- Nachtrag B: videos extra, files by ending
    private fun media(fid: String, name: String, mime: String) = TextItem("f:$fid", 1.0, Sender.ASSISTANT, name, Attachment(name, "", 100, Way.DOWN, fid, mime))

    @Test fun aVideoIsOnlyUnderVideosNotUnderPicturesNorFiles() {
        val d = MediaIndex.of(listOf(media("v1", "clip.mp4", "video/mp4"), media("p", "a.jpg", "image/jpeg"), media("f", "x.pdf", "application/pdf")))
        assertEquals(listOf("f:v1"), d.videos.map { it.itemId }); assertEquals(listOf("f:p"), d.images.map { it.itemId }); assertEquals(listOf("f:f"), d.files.map { it.itemId })
    }

    @Test fun theEndingDecidesWhenTheTypeIsWrongOrMissingAndCapitalsDoNotMatter() {
        val d = MediaIndex.of(listOf(media("a", "FILM.MP4", "application/octet-stream"), media("b", "x.mov", ""), media("c", "y.Mkv", "text/plain"), media("d", "z.WEBM", "*/*"), media("e", "f.JPG", "application/octet-stream")))
        assertEquals(setOf("f:a", "f:b", "f:c", "f:d"), d.videos.map { it.itemId }.toSet()); assertEquals(listOf("f:e"), d.images.map { it.itemId }); assertTrue(d.files.isEmpty())
    }

    @Test fun aTypeOfVideoWinsOverANameThatSaysOtherwiseAndNothingIsInTwoPlaces() {
        val items = listOf(media("a", "weird.bin", "video/quicktime"), media("b", "doc.pdf", "image/png"), media("c", "ohne", ""))
        val d = MediaIndex.of(items)
        assertEquals(listOf("f:a"), d.videos.map { it.itemId }); assertEquals(listOf("f:b"), d.images.map { it.itemId }); assertEquals(listOf("f:c"), d.files.map { it.itemId })
        assertEquals(items.size, d.images.size + d.videos.size + d.files.size)
    }

    @Test fun videosAreGroupedByMonthNewestFirst() {
        val d = MediaIndex.of(listOf(
            TextItem("f:n", at("2026-11-30T12:00:00Z"), Sender.USER, "n.mp4", Attachment("n.mp4", "", 1, Way.UP, "n", "video/mp4")),
            TextItem("f:d", at("2026-12-02T12:00:00Z"), Sender.USER, "d.mp4", Attachment("d.mp4", "", 1, Way.UP, "d", "video/mp4"))), ZoneOffset.UTC)
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11)), d.videoMonths.map { it.month })
    }

    @Test fun theEndingOfAName() {
        assertEquals("pdf", fileExt("Plan.PDF")); assertEquals("jpg", fileExt("a.jpeg")); assertEquals("jpg", fileExt("a.JPG"))
        assertEquals("tar.gz", fileExt("backup.tar.gz")); assertEquals("gz", fileExt("single.gz")); assertEquals("xz", fileExt("x.tar.foo.xz"))
        assertNull(fileExt("Makefile")); assertNull(fileExt(".env")); assertNull(fileExt("ends.")); assertNull(fileExt("a.b c")); assertNull(fileExt("a.waytoolongending"))
    }

    @Test fun theEndingsAreCountedTheMostFrequentFirstAndAlphabeticalOnATie() {
        val fs = listOf("a.pdf", "b.pdf", "c.PDF", "d.xlsx", "e.xlsx", "f.doc", "g.zip", "h.jpeg", "i.jpg", "j", "k.tar.gz").mapIndexed { i, n -> MediaItem("m$i", 1.0, Sender.USER, null, Attachment(n, "", 1, Way.DOWN, "f$i", "")) }
        assertEquals(listOf("pdf" to 3, "jpg" to 2, "xlsx" to 2, "doc" to 1, "tar.gz" to 1, "zip" to 1, NO_EXT to 1), MediaIndex.extCounts(fs).map { it.ext to it.count })
    }

    private val fs = listOf("Report.pdf", "Plan.PDF", "Zahlen.xlsx", "ohne", "Foto.jpeg").mapIndexed { i, n -> MediaItem("m$i", 1.0, Sender.USER, null, Attachment(n, "", 1, Way.DOWN, "f$i", "")) }

    @Test fun theFilterTakesSeveralEndingsAndNoEndingsMeansAll() {
        assertEquals(5, MediaIndex.filterFiles(fs, "", emptySet()).size)
        assertEquals(listOf("Report.pdf", "Plan.PDF", "Zahlen.xlsx"), MediaIndex.filterFiles(fs, "", setOf("pdf", "xlsx")).map { it.att.name })
        assertEquals(listOf("ohne"), MediaIndex.filterFiles(fs, "", setOf(NO_EXT)).map { it.att.name })
        assertEquals(listOf("Foto.jpeg"), MediaIndex.filterFiles(fs, "", setOf("jpg")).map { it.att.name })
    }

    @Test fun searchAndFilterWorkTogether() {
        assertEquals(listOf("Plan.PDF"), MediaIndex.filterFiles(fs, "plan", setOf("pdf")).map { it.att.name })
        assertTrue(MediaIndex.filterFiles(fs, "plan", setOf("xlsx")).isEmpty())
        assertEquals(listOf("Plan.PDF"), MediaIndex.filterFiles(fs, "plan").map { it.att.name })
    }

    @Test fun anEndingThatIsGoneFallsOutOfTheSelection() {
        val counts = MediaIndex.extCounts(fs)
        assertEquals(setOf("pdf"), MediaIndex.pruneSelection(setOf("pdf", "zip", "tar.gz"), counts))
        assertEquals(emptySet<String>(), MediaIndex.pruneSelection(setOf("zip"), counts))
    }
}
