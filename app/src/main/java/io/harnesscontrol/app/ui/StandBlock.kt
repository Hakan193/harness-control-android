package io.harnesscontrol.app.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.core.ThemaWerte

/**
 * 0.9.5, drafts `beendet` and `getrennt`: a state that stops the chat. The title in serif, one sentence, [note] (what the last try said, in the error colour), the gold button over the whole width.
 * [busy]: the button stays gold, shows a small ring and is not tapped twice. The block is the same for "Disconnected" and "Session ended"; what the button does is the caller's business.
 */
@Composable
fun StandBlock(title: String, sentence: String, button: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, note: String? = null, busy: Boolean = false) {
    val source = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth().padding(horizontal = ThemaWerte.RAND_BLOCK.dp, vertical = ThemaWerte.RAND_BLOCK.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(sentence, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal), color = Hc.text2, textAlign = TextAlign.Center)
        if (note != null) Text(note, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        Spacer(Modifier.size(8.dp))
        Button(
            onClick, Modifier.fillMaxWidth().heightIn(min = ThemaWerte.KNOPF_HOEHE.dp).drueckt(source), enabled = !busy, shape = CircleShape, interactionSource = source,
            colors = ButtonDefaults.buttonColors(containerColor = Hc.gold, contentColor = Hc.onGold, disabledContainerColor = Hc.gold, disabledContentColor = Hc.onGold),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Hc.onGold) else HcIcon(icon, null)
            Spacer(Modifier.width(12.dp))
            Text(button, style = MaterialTheme.typography.labelLarge)
        }
    }
}
