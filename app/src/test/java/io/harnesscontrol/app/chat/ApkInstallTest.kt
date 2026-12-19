package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkInstallTest {
    @Test fun apkByMimeOrByEnding() {
        assertTrue(ApkInstall.isApk("app.apk", "application/vnd.android.package-archive"))
        assertTrue(ApkInstall.isApk("app-debug.APK", "application/octet-stream")) // ending alone
        assertTrue(ApkInstall.isApk("download", ApkInstall.MIME)) // mime alone
        assertTrue(ApkInstall.isApk("app.apk", null))
    }

    @Test fun otherFilesAreNoApk() {
        assertFalse(ApkInstall.isApk("photo.png", "image/png"))
        assertFalse(ApkInstall.isApk("notes.apk.txt", "text/plain"))
        assertFalse(ApkInstall.isApk("apk", null))
    }

    @Test fun sha256OfAbc() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ApkInstall.sha256Hex("abc".byteInputStream()))
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", ApkInstall.sha256Hex(ByteArray(0).inputStream()))
    }

    @Test fun readableIsFourLinesOfSixteen() {
        val hex = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(listOf("ba7816bf8f01cfea", "414140de5dae2223", "b00361a396177a9c", "b410ff61f20015ad"), ApkInstall.readable(hex).lines())
        assertEquals("abc", ApkInstall.readable("abc"))
    }

    @Test fun theMimeTypeIsTheAndroidOneLetterForLetter() {
        assertEquals("application/vnd.android.package-archive", ApkInstall.MIME)
        assertTrue(ApkInstall.isApk("download", "application/vnd.android.package-archive")) // no ending, only the literal type
    }
}
