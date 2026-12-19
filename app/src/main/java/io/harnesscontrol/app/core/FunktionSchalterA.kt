package io.harnesscontrol.app.core

import android.content.Context
import android.content.SharedPreferences
import io.harnesscontrol.app.keys.PrefsText

/**
 * The switches of the extra functions of the chat view ("ein- und ausschaltbar, ab Werk an"). The list is what the "Funktionen" settings page shows
 * (key, German title, on from the factory); the value lives in the app's preferences file "hc" under "fn_<key>" as text "1" / "0" (what the page writes through [Funktionen.setze]).
 */
object FunktionSchalterA {
    const val ANIMATIONEN = "a_f5_animationen"
    const val NACHRICHTEN = "a_w5_nachrichten"
    const val SPRACHE = "a_w6_sprachnachricht"
    const val DIFF_ZITAT = "a_w10_diff_zitat"

    val alle: List<Triple<String, String, Boolean>> = listOf(
        Triple(ANIMATIONEN, "Einblend-Animationen im Chat", true),
        Triple(NACHRICHTEN, "Nachrichten: Zitat springt zum Original, Anheften, Datumsleiste", true),
        Triple(SPRACHE, "Sprachnachricht: halten, nach oben sperren, nach links abbrechen", true),
        Triple(DIFF_ZITAT, "Änderungen: Codezeile antippen übernimmt sie als Zitat", true),
    )

    fun prefKey(key: String) = "fn_$key"

    fun an(prefs: SharedPreferences, schluessel: String): Boolean = Funktionen.an(PrefsText(prefs), alle, schluessel)

    fun an(ctx: Context, schluessel: String): Boolean = an(ctx.getSharedPreferences("hc", Context.MODE_PRIVATE), schluessel)
}
