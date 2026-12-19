package io.harnesscontrol.app.core

import android.content.Context
import io.harnesscontrol.app.keys.PrefsText

/** The switches of package B (0.9.2): motion and feel. All on from the factory (everything, but switchable). */
object FunktionSchalterB {
    const val UEBERGAENGE = "b_uebergaenge"
    const val UHRWERK = "b_uhrwerk"
    const val HAPTIK = "b_haptik"
    const val EFFEKTE = "b_effekte_reduzieren"

    val alle: List<Funktion> = listOf(
        Triple(UEBERGAENGE, "Übergänge zwischen den Seiten (Schieben, Zurück-Vorschau)", true),
        Triple(UHRWERK, "Uhrwerk im Chat-Hintergrund bewegen", true),
        Triple(HAPTIK, "Haptische Rückmeldung bei Zurück-Wisch, Bild schließen und Auswahlkästchen", true),
        Triple(EFFEKTE, "Effekte reduzieren: im Energiesparmodus des Handys steht das Uhrwerk und die Uhr rückt einmal je Minute", true),
    )

    fun store(ctx: Context) = PrefsText(ctx.getSharedPreferences("hc", Context.MODE_PRIVATE))

    fun an(ctx: Context, schluessel: String): Boolean = Funktionen.an(store(ctx), alle, schluessel)
}
