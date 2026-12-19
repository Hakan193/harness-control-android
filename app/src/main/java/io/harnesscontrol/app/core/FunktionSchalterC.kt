package io.harnesscontrol.app.core

import android.content.Context
import android.content.SharedPreferences

/**
 * The switches of package C (0.9.2). Every extra function can be switched off, all are on from the factory ("everything, but switchable, the app must not be overloaded").
 * Stored like the page "Funktionen" does it (preferences file "hc", name `fn_<key>`, text "1" / "0").
 */
object FunktionSchalterC {
    const val W1 = "c_w1_taetigkeit"
    const val W2 = "c_w2_statusleiste"
    const val W3 = "c_w3_liste"
    const val W4 = "c_w4_android"
    const val W8 = "c_w8_kosten"
    const val W9 = "c_w9_planen"

    /** key, German title, on from the factory */
    val alle: List<Triple<String, String, Boolean>> = listOf(
        Triple(W1, "Was der Agent gerade tut (Werkzeug-Zeile im Chat und in der Liste)", true),
        Triple(W2, "Live-Anzeige in der Statusleiste mit Stopp-Knopf", true),
        Triple(W3, "Chatliste: wartet auf dich, Filter, Archiv, ungelesen, Suche in allen Chats", true),
        Triple(W4, "Android-Anbindung: Unterhaltungen, Teilen-Ziel, Widget, Blasen", true),
        Triple(W8, "Kosten und Dauer je Sitzung", true),
        Triple(W9, "Nachrichten planen (zeitversetzt senden)", true),
    )

    /** The pure rule: [stored] is what the preferences hold for `fn_<key>` (null = never set), else the factory value; an unknown key is off. */
    fun an(stored: String?, schluessel: String): Boolean = stored?.let { it == "1" } ?: alle.firstOrNull { it.first == schluessel }?.third ?: false

    fun an(p: SharedPreferences, schluessel: String): Boolean = an(p.getString("fn_$schluessel", null), schluessel)

    fun an(ctx: Context, schluessel: String): Boolean = an(ctx.getSharedPreferences("hc", Context.MODE_PRIVATE), schluessel)
}
