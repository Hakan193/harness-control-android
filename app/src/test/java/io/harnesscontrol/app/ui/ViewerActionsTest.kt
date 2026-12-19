package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import io.harnesscontrol.app.chat.Attachment
import io.harnesscontrol.app.chat.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** 0.9.5 delivery check: in the picture viewer the "Öffnen mit" label (open with) wrapped into two lines at 384 dp. Einzeilig, nicht abgeschnitten, Tippfläche mindestens 48 dp, auch bei Schrift 1,3. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-w384dp-h832dp-450dpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ViewerActionsTest {
    @get:Rule val rule = createComposeRule()
    private val att = Attachment("b.png", "", 10, Way.DOWN, "0000000000000001", "image/png")

    private fun show(fontScale: Float) = rule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { Box(Modifier.fillMaxWidth()) { ViewerActions(att) { null } } }
    }

    private fun layout(n: SemanticsNodeInteraction): TextLayoutResult { val l = mutableListOf<TextLayoutResult>(); n.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(l); return l[0] }

    private fun check(fontScale: Float) {
        show(fontScale)
        val min = with(rule.density) { 48.dp.roundToPx() }
        for (label in listOf("Teilen", "Speichern", "Öffnen mit")) {
            val text = layout(rule.onNodeWithText(label))
            assertEquals("$label einzeilig bei Schrift $fontScale", 1, text.lineCount)
            assertTrue("$label nicht abgeschnitten bei Schrift $fontScale", !text.isLineEllipsized(0) && text.getLineEnd(0, true) == label.length)
            val button = rule.onNodeWithText(label).fetchSemanticsNode()
            val size = generateSequence(button) { it.parent }.first { it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Role) }.size
            assertTrue("$label Tippfläche ${size.height} px bei Schrift $fontScale", size.height >= min)
            assertTrue("$label Tippfläche breit genug", size.width >= min)
        }
    }

    @Test fun atNormalFontEachActionIsOneLineAndAtLeast48Dp() = check(1f)
    @Test fun atFontScale130EachActionIsOneLineNotCutAndAtLeast48Dp() = check(1.3f)
}
