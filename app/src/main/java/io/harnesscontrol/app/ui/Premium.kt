package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Look "Ruhe" (0.9.5): one language of forms (ThemaWerte.ECKE_*), a hairline in the line colour round every card, no shadow, gold only for what the owner can or must act on. */
object Premium {
    const val RADIUS_SMALL = ThemaWerte.ECKE_CODE
    const val RADIUS_CARD = ThemaWerte.ECKE_KARTE
    const val RADIUS_BIG = ThemaWerte.ECKE_SEITE
    const val HAIRLINE_DP = ThemaWerte.HAARLINIE_DP
    const val CARD_ELEVATION_DP = ThemaWerte.KARTE_SCHATTEN_DP
    const val LABEL_TRACKING_EM = ThemaWerte.ETIKETT_LAUFWEITE_EM // the small labels: a little air, as premium type has it
}

/** A card with a hairline round it on the calm field s1: the card of the settings, lists and dialogs pages. */
@Composable
fun PremiumCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier, shape = RoundedCornerShape(Premium.RADIUS_CARD.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = Premium.CARD_ELEVATION_DP.dp),
        border = BorderStroke(Premium.HAIRLINE_DP.dp, Hc.line),
        content = content,
    )
}
