package io.harnesscontrol.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import io.harnesscontrol.app.core.FunktionSchalterA
import io.harnesscontrol.app.core.FunktionSchalterB
import io.harnesscontrol.app.core.Staffel
import io.harnesscontrol.app.core.Takt
import io.harnesscontrol.app.core.ThemaWerte
import io.harnesscontrol.app.core.effectsReduced

/** 0.9.5 Aussehen: ob Bewegung gezeigt wird: Schalter "Einblend-Animationen" an und die Systemeinstellung "Animationen entfernen" nicht gesetzt (wie ChatMotion.animated). */
@Composable
fun rememberBewegung(): Boolean {
    val ctx = LocalContext.current
    return remember { ChatMotion.animated(FunktionSchalterA.an(ctx, FunktionSchalterA.ANIMATIONEN), animatorScale(ctx)) }
}

/** Dazu "Effekte reduzieren": was nur schmueckt (Atmen, Punktelauf) steht im Energiesparmodus, wenn der Schalter an ist. */
@Composable
fun rememberZierde(): Boolean {
    val ctx = LocalContext.current
    val bewegt = rememberBewegung()
    val sparen = effectsReduced(FunktionSchalterB.an(ctx, FunktionSchalterB.EFFEKTE), rememberPowerSave())
    return bewegt && !sparen
}

/** das Element wird beim Druecken kleiner (0,97 in 120 ms) und kommt zurueck. Liest den Wert beim Zeichnen, loest also keine Neuzusammensetzung je Bild aus. */
@Composable
fun Modifier.drueckt(source: InteractionSource): Modifier {
    val bewegt = rememberBewegung()
    val gedrueckt by source.collectIsPressedAsState()
    val k by animateFloatAsState(if (bewegt && gedrueckt) ThemaWerte.DRUECK_SKALA else 1f, tween(ThemaWerte.DRUECK_MS), label = "drueckt")
    return graphicsLayer { scaleX = k; scaleY = k }
}

/** 0.9.5: die Zahl der Stellen auf dem Bildschirm, die den gemeinsamen Takt lesen. Nur solange sie > 0 ist, laeuft die Bildschleife von [TaktHost]; eine Stelle, die aus der Liste gescrollt oder verlassen ist, meldet sich ab. */
private val taktNutzer = mutableIntStateOf(0)
private val taktJetzt = mutableLongStateOf(0L)

/** Meldet die Stelle am gemeinsamen Takt an, solange sie im Bild ist; gibt die Zeit des Takts zurueck (nur im Zeichnen lesen). */
@Composable
private fun taktLesen(): State<Long> {
    DisposableEffect(Unit) { taktNutzer.intValue++; onDispose { taktNutzer.intValue-- } }
    return taktJetzt
}

/** Der eine Takt fuer alles, was nur schmueckt (Punkte "arbeitet", atmender Platzhalter): eine Bildschleife statt je Stelle eine Uebergangsuhr. Einmal an der Wurzel (MainActivity); steht, wenn niemand ihn liest, und mit der App im Hintergrund (kein Bildtakt). */
@Composable
fun TaktHost() {
    if (taktNutzer.intValue > 0) LaunchedEffect(Unit) { while (true) withFrameNanos { taktJetzt.longValue = it / 1_000_000L } }
}

/** ruhiges Atmen der Deckkraft (1 -> [ThemaWerte.ATMEN_TIEF] -> 1) fuer Ladeplatzhalter; ohne Zierde konstant 1. Gibt den Zustand zurueck: wer ihn nur im Zeichnen liest (graphicsLayer), loest keine Neuzusammensetzung je Bild aus. */
@Composable
fun atmen(): State<Float> {
    val zierde = rememberZierde()
    val still = remember { mutableFloatStateOf(1f) }
    if (!zierde) return still
    val jetzt = taktLesen()
    return remember(jetzt) { derivedStateOf { Takt.breath(jetzt.value) } }
}

/** "arbeitet": die Phase 0..1 des Laufs ueber die drei Punkte in [ThemaWerte.PUNKTE_MS]; ohne Zierde steht sie auf -1 (alle Punkte gleich). Nur im Zeichnen lesen. */
@Composable
fun punktPhase(): State<Float> {
    val zierde = rememberZierde()
    val still = remember { mutableFloatStateOf(-1f) }
    if (!zierde) return still
    val jetzt = taktLesen()
    return remember(jetzt) { derivedStateOf { Takt.phase(jetzt.value, ThemaWerte.PUNKTE_MS) } }
}

fun punktDeckkraft(i: Int, phase: Float): Float = ThemaWerte.punktDeckkraft(i, phase)

/** Eintrag Nr. [index] eines Menues blendet nacheinander ein ([Staffel], 30 ms Versatz); ohne Bewegung ist er sofort da. Das Menue baut seine Eintraege bei jedem Oeffnen neu, die Staffel laeuft also jedes Mal. */
@Composable
fun Modifier.staffel(index: Int): Modifier {
    if (!rememberBewegung()) return this
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(ThemaWerte.MENUE_EIN_MS, delayMillis = Staffel.verzoegerungMs(index))) }
    return graphicsLayer { alpha = a.value }
}
