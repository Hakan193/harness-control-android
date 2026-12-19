package io.harnesscontrol.app.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.9.5 package "Medien", point 9 (small find): the 13 switches of the page "Funktionen" were not in the backup, so after a restore they stood on the factory value.
 * They are kept in the file "hc" as "fn_<key>" = "1" / "0" (Funktionen.setze); the backup lists each as "hc.fn_<key>".
 */
class BackupSwitchesTest {
    @Test fun everySwitchOfThePageIsInTheListOfSavedSettings() {
        assertTrue("13 switches at least", Funktionen.alle.size >= 13)
        for (f in Funktionen.alle) assertTrue(f.first, "hc.fn_" + f.first in BackupSettings.keys)
    }

    @Test fun theSwitchesTheUserSetAreTakenAlongAndTheUntouchedOnesAreNot() {
        val files = mapOf("hc" to mapOf("fn_" + FunktionSchalterA.ANIMATIONEN to "0", "fn_" + FunktionSchalterC.W9 to "1", "fn_" + FunktionSchalterB.HAPTIK to "0", "my_name" to "Phone"))
        val got = BackupSettings.collect { files[it].orEmpty() }
        assertEquals(mapOf("hc.fn_a_f5_animationen" to "0", "hc.fn_c_w9_planen" to "1", "hc.fn_b_haptik" to "0"), got)
    }

    @Test fun onlyOneAndZeroAreAcceptedFromAFile() {
        val o = JSONObject().put("hc.fn_a_f5_animationen", "0").put("hc.fn_b_haptik", "2").put("hc.fn_c_w9_planen", true).put("hc.fn_gibt_es_nicht", "1").put("hc.fn_b_uhrwerk", "")
        assertEquals(mapOf("hc.fn_a_f5_animationen" to "0"), BackupSettings.clean(o))
    }

    @Test fun aSwitchGoesThroughTheFileAndComesBack() {
        val saved = BackupExtras(settings = mapOf("hc.fn_a_f5_animationen" to "0", "hc.voice_rate" to "1.25"))
        val back = BackupExtras.fromJson(JSONObject(saved.toJson().toString()))
        assertEquals(saved.settings, back.settings)
    }

    @Test fun anOlderBackupWithoutSwitchesStillReads() {
        val old = JSONObject().put("settings", JSONObject().put("hc.voice_rate", "1.5").put("hc_lock.lock_app", true))
        assertEquals(mapOf("hc.voice_rate" to "1.5", "hc_lock.lock_app" to true), BackupExtras.fromJson(old).settings)
        assertTrue(BackupExtras.fromJson(JSONObject()).settings.isEmpty())
    }

    @Test fun onlyListedSwitchesAreWrittenBackToThePreferences() {
        assertEquals("fn_a_f5_animationen", BackupSettings.prefOf("hc.fn_a_f5_animationen"))
        assertNull(BackupSettings.prefOf("hc.fn_evil")); assertNull(BackupSettings.prefOf("hc.voice_rate")); assertNull(BackupSettings.prefOf("hc_lock.fn_a_f5_animationen"))
        assertFalse(BackupSettings.prefOf("hc.fn_b_haptik") == null)
    }

    // --- 0.9.5 Nachtrag (01:08): the view of the media page per tab is taken along
    @Test fun theViewsAreInTheListAndOnlyTheNamesOfAViewAreAccepted() {
        for (k in listOf("hc.media_view_images", "hc.media_view_videos", "hc.media_view_files")) assertTrue(k, k in BackupSettings.keys)
        assertFalse("hc.media_view_links" in BackupSettings.keys)
        val o = JSONObject().put("hc.media_view_images", "BIG").put("hc.media_view_files", "HUGE").put("hc.media_view_videos", true).put("hc.media_view_links", "LIST")
        assertEquals(mapOf("hc.media_view_images" to "BIG"), BackupSettings.clean(o))
    }

    @Test fun aViewGoesThroughTheFileAndComesBackAndAnOlderBackupWithoutViewsStillReads() {
        val files = mapOf("hc" to mapOf("media_view_images" to "LIST", "media_view_files" to "SMALL", "media_view_videos" to "broken"))
        val got = BackupSettings.collect { files[it].orEmpty() }
        assertEquals(mapOf("hc.media_view_images" to "LIST", "hc.media_view_files" to "SMALL"), got) // a damaged value is not written into the backup
        assertEquals(got, BackupSettings.clean(JSONObject(got)))
        assertEquals(emptyMap<String, Any>(), BackupSettings.clean(JSONObject().put("hc.display_theme_choice", "x").also { it.remove("hc.display_theme_choice") }))
        assertEquals("media_view_images", BackupSettings.prefOf("hc.media_view_images")); assertNull(BackupSettings.prefOf("hc.media_view_links")); assertNull(BackupSettings.prefOf("hc.media_view_x"))
    }
}
