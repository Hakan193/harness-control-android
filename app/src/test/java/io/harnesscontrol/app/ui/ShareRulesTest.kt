package io.harnesscontrol.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareRulesTest {
    @Test fun whatWasSharedDecidesWhatTheDialogOffers() {
        assertEquals(ShareRules.Kind.TEXT, ShareRules.kindOf("hello", 0))
        assertEquals(ShareRules.Kind.FILES, ShareRules.kindOf(null, 2))
        assertEquals(ShareRules.Kind.BOTH, ShareRules.kindOf("caption", 1))
        assertEquals(ShareRules.Kind.NOTHING, ShareRules.kindOf("   ", 0))
        assertEquals(ShareRules.Kind.NOTHING, ShareRules.kindOf(null, 0))
    }

    @Test fun sharedTextIsAppendedToADraftAfterABlankLine() {
        assertEquals("hello", ShareRules.intoDraft("", "hello"))
        assertEquals("note\n\nhello", ShareRules.intoDraft("note", "hello"))
        assertEquals("note\n\nhello", ShareRules.intoDraft("note\n", "hello"))
    }

    @Test fun aFileWithoutAUsableNameGetsOneFromItsTypeAndPosition() {
        assertEquals("foto.jpg", ShareRules.fileName("foto.jpg", "image/jpeg", 0))
        assertEquals("freigabe-2.jpg", ShareRules.fileName(null, "image/jpeg", 1))
        assertEquals("freigabe-1.png", ShareRules.fileName("", "image/png", 0))
        assertEquals("freigabe-1", ShareRules.fileName("  ", "application/x-unknown-thing", 0))
        assertEquals("freigabe-3.mp4", ShareRules.fileName("../../x", "video/mp4", 2)) // a name with a path is not taken over
        assertEquals("freigabe-1.txt", ShareRules.fileName(null, "text/plain", 0))
        assertEquals("freigabe-1.png", ShareRules.fileName("a/b.png", "image/png", 0)) // a slash in the name
        assertEquals("freigabe-1.png", ShareRules.fileName("a\\b.png", "image/png", 0)) // a backslash in the name
    }

    @Test fun moreThanTheLimitOfFilesIsCutOff() {
        assertEquals(5, ShareRules.limit(5)); assertEquals(ShareRules.MAX_FILES, ShareRules.limit(500)); assertEquals(0, ShareRules.limit(-1))
    }
}
