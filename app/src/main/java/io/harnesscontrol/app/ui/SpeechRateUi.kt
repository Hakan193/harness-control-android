package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.voice.SpeechRate
import io.harnesscontrol.app.voice.VoiceHub
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** The reading speed: a slider from half to double speed in quarter steps; applies to the phone's voice and to the voice of a provider. */
@Composable
fun SpeechRateRow(hub: VoiceHub) {
    val label = stringResource(R.string.fs_s_rate_title)
    val shown = DecimalFormat("0.##", DecimalFormatSymbols(Locale.getDefault())).format(hub.speechRate)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row { Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f)); Text(stringResource(R.string.fs_s_rate_value, shown), style = MaterialTheme.typography.bodyMedium) }
        Slider(hub.speechRate, { hub.chooseRate(it) }, valueRange = SpeechRate.MIN..SpeechRate.MAX, steps = SpeechRate.STEPS, modifier = Modifier.semantics { contentDescription = label })
    }
}
