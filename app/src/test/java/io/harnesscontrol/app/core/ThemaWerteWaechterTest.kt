package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.9.5, Schritt 1: Festwerte des Aussehens stehen nur in core/ThemaWerte.kt. Wer im Bildschirmcode ein neues `Color(0x..)`,
 * `RoundedCornerShape(<Zahl>.dp)` oder `.copy(alpha = <Zahl>)` schreibt, macht diesen Test rot. Erlaubt sind nur die Uhr-Zeichnung und die Bildbetrachter (eigene Bildflaechen).
 */
class ThemaWerteWaechterTest {
    private val root = File("src/main/java/io/harnesscontrol/app")

    /** Dateien, in denen Festwerte bleiben duerfen (Begruendung: gezeichnete Uhr, Bildflaechen von Editor, Betrachter und Vorschau). */
    private val erlaubt = setOf("ui/UhrwerkDraw.kt", "ui/ChatBackdrop.kt", "ui/ImageEditor.kt", "ui/ImageViewer.kt", "core/ThemaWerte.kt")

    private val muster = listOf(
        Regex("""Color\(0x"""),
        Regex("""RoundedCornerShape\(\s*[0-9]"""),
        Regex("""\.copy\(alpha\s*=\s*[0-9]"""),
    )

    internal fun treffer(zeile: String): Boolean = muster.any { it.containsMatchIn(zeile) }

    private fun verstoesse(): List<String> = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList().flatMap { f ->
        val rel = f.relativeTo(root).path.replace(File.separatorChar, '/')
        if (rel in erlaubt) emptyList() else f.readLines().withIndex().filter { treffer(it.value) }.map { "$rel:${it.index + 1}" }
    }

    @Test fun keineFestwerteImBildschirmcode() = assertEquals("Festwerte ausserhalb ThemaWerte: " + verstoesse().joinToString(), emptyList<String>(), verstoesse())

    @Test fun derWaechterErkenntDieDreiArten() {
        assertTrue(treffer("val a = Color(0xFF123456)"))
        assertTrue(treffer("shape = RoundedCornerShape(12.dp)"))
        assertTrue(treffer("c.copy(alpha = 0.5f)"))
        assertTrue(!treffer("RoundedCornerShape(ThemaWerte.ECKE_BANNER.dp)"))
        assertTrue(!treffer("c.copy(alpha = ThemaWerte.NEBENTEXT)"))
    }

    @Test fun dieErlaubtenDateienGibtEs() { for (e in erlaubt) assertTrue(e, File(root, e).isFile) }
}
