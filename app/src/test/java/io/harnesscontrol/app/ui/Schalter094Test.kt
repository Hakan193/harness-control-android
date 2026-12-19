package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.FunktionSchalterA
import io.harnesscontrol.app.core.FunktionSchalterB
import io.harnesscontrol.app.core.FunktionSchalterC
import io.harnesscontrol.app.core.Funktionen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.9.4 (reviewer 0.9.2-int, M9 and M10 stayed green): each of the 13 switches of the page "Funktionen" is READ where it acts. The table names for every switch the file and the line that asks it;
 * a switch without a line here, or a line that no longer asks it (removed, or the condition cut away), makes the test red.
 */
class Schalter094Test {
    private class Wire(val key: String, val file: String, val line: String)

    private val wires = listOf(
        Wire(FunktionSchalterA.ANIMATIONEN, "ui/ChatScreens.kt", "FunktionSchalterA.an(ctx, FunktionSchalterA.ANIMATIONEN)"),
        Wire(FunktionSchalterA.NACHRICHTEN, "ui/ChatScreens.kt", "FunktionSchalterA.an(ctx, FunktionSchalterA.NACHRICHTEN)"),
        Wire(FunktionSchalterA.SPRACHE, "ui/ChatScreens.kt", "FunktionSchalterA.an(ctx, FunktionSchalterA.SPRACHE)"),
        Wire(FunktionSchalterA.DIFF_ZITAT, "ui/ChatScreens.kt", "FunktionSchalterA.an(ctx, FunktionSchalterA.DIFF_ZITAT)"),
        Wire(FunktionSchalterB.HAPTIK, "ui/ImageViewer.kt", "if (away && FunktionSchalterB.an(ctx, FunktionSchalterB.HAPTIK))"),
        Wire(FunktionSchalterB.UHRWERK, "ui/ChatBackdrop.kt", "val moving = theme.hasMovement && FunktionSchalterB.an(ctx, FunktionSchalterB.UHRWERK) &&"),
        Wire(FunktionSchalterB.EFFEKTE, "ui/ChatBackdrop.kt", "!effectsReduced(FunktionSchalterB.an(ctx, FunktionSchalterB.EFFEKTE), powerSave)"),
        Wire(FunktionSchalterB.UEBERGAENGE, "ui/NavStack.kt", "if (io.harnesscontrol.app.core.motionOn(ctx, io.harnesscontrol.app.core.FunktionSchalterB.UEBERGAENGE))"),
        Wire(FunktionSchalterC.W1, "ui/PaketCUi.kt", "if (!FunktionSchalterC.an(ctx, FunktionSchalterC.W1)) return"),
        Wire(FunktionSchalterC.W2, "chat/LiveStatus.kt", "if (!FunktionSchalterC.an(ctx, FunktionSchalterC.W2)) return"),
        Wire(FunktionSchalterC.W3, "ui/ChatScreens.kt", "FunktionSchalterC.an(appCtx, io.harnesscontrol.app.core.FunktionSchalterC.W3)"),
        Wire(FunktionSchalterC.W4, "chat/ConversationLinks.kt", "FunktionSchalterC.an(ctx, FunktionSchalterC.W4)"),
        Wire(FunktionSchalterC.W8, "ui/PaketCUi.kt", "if (!FunktionSchalterC.an(ctx, FunktionSchalterC.W8)) return"),
        Wire(FunktionSchalterC.W9, "ui/PaketCUi.kt", "FunktionSchalterC.an(ctx, FunktionSchalterC.W9)"),
    )

    @Test fun everySwitchOfThePageHasItsLineAndNoLineIsForAStrangeSwitch() {
        assertEquals(Funktionen.alle.map { it.first }.sorted(), wires.map { it.key }.sorted())
    }

    @Test fun everySwitchIsAskedWhereItActs() {
        for (w in wires) {
            val src = File("src/main/java/io/harnesscontrol/app/${w.file}").readText()
            assertTrue("${w.key}: ${w.file} no longer has `${w.line}`", src.contains(w.line))
        }
    }

    @Test fun theCostSwitchAlsoDecidesTheLineOfTheCostAtTheTopOfTheChat() { // 0.9.4: line 1 of the usage is the cost and is switched with W8
        val src = File("src/main/java/io/harnesscontrol/app/ui/UsageBar.kt").readText()
        assertTrue(src.contains("FunktionSchalterC.W8")); assertTrue(src.contains("if (costOn) FlowRow"))
    }

    @Test fun theApkCarriesOnlyTheAbisOfRealPhonesAndTheEmulator() { // reviewer 0.9.2-int: lib/armeabi, lib/mips, lib/mips64 (JNA) were in the APK
        val gradle = File("build.gradle.kts").readText()
        assertTrue(gradle.contains("""abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")"""))
    }
}
