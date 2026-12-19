package io.harnesscontrol.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.harnesscontrol.app.R

/** Whether the three introduction screens were shown (or skipped) once; they come once, at the first start, and never again. */
internal fun tourSeen(ctx: Context): Boolean = ctx.getSharedPreferences("hc", Context.MODE_PRIVATE).getBoolean("tour_seen", false)

/** The three screens at the first start: add a server, chat, hands free. A tap on "Skip" or "Done" ends it for good; the "?" on every screen stays for later. */
@Composable
fun TourHost() {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(!tourSeen(ctx)) }
    var page by remember { mutableIntStateOf(0) }
    if (!open) return
    val finish = { ctx.getSharedPreferences("hc", Context.MODE_PRIVATE).edit().putBoolean("tour_seen", true).apply(); open = false }
    val titles = listOf(R.string.e_tour1_title, R.string.e_tour2_title, R.string.e_tour3_title)
    val texts = listOf(R.string.e_tour1_text, R.string.e_tour2_text, R.string.e_tour3_text)
    Dialog(onDismissRequest = finish, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(R.string.e_tour_step, page + 1, titles.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(titles[page]), style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(texts[page]), style = MaterialTheme.typography.bodyLarge)
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center) {
                    titles.indices.forEach { i -> Spacer(Modifier.padding(4.dp).size(10.dp).background(if (i == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = finish, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.e_tour_skip)) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { if (page < titles.lastIndex) page++ else finish() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(if (page < titles.lastIndex) R.string.e_tour_next else R.string.e_tour_done)) }
                }
            }
        }
    }
}
