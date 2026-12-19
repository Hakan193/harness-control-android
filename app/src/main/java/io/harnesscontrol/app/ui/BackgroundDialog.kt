package io.harnesscontrol.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.BgKind
import io.harnesscontrol.app.core.ChatBg
import io.harnesscontrol.app.core.ChatBgStore
import io.harnesscontrol.app.core.ClockTheme

/** The background of one chat or of all chats: the clock, a slow gradient, one colour, a pattern, or an own picture. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BackgroundDialog(vm: AppViewModel, chatKey: String?, onClose: () -> Unit) {
    var forAll by remember { mutableStateOf(chatKey == null || !vm.hasOwnBg(chatKey)) }
    val key = if (forAll) null else chatKey
    val current = vm.chatBg(key)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.saveBackgroundImage(key, uri, ChatBg(BgKind.IMAGE)) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.bg_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (chatKey != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!forAll, { forAll = false }, label = { Text(stringResource(R.string.bg_this_chat)) }, modifier = Modifier.heightIn(min = 48.dp))
                    FilterChip(forAll, { forAll = true }, label = { Text(stringResource(R.string.bg_all_chats)) }, modifier = Modifier.heightIn(min = 48.dp))
                }
                Text(stringResource(R.string.bg_clock_theme), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ClockTheme.GOLD to R.string.bg_theme_gold, ClockTheme.COPPER to R.string.bg_theme_copper, ClockTheme.MINIMAL to R.string.bg_theme_minimal, ClockTheme.CLASSIC to R.string.bg_theme_classic).forEach { (t, name) ->
                        val on = current.kind == BgKind.CLOCK && current.clock == t
                        Column(Modifier.width(64.dp).clickable { vm.setChatBg(key, current.copy(kind = BgKind.CLOCK, clock = t)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            ClockPreview(t, Modifier.size(56.dp).border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape))
                            Text(stringResource(name), style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                if (current.kind == BgKind.CLOCK) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(current.digital, { vm.setChatBg(key, current.copy(digital = it)) })
                    Text(stringResource(R.string.bg_digital), Modifier.weight(1f))
                }
                Text(stringResource(R.string.bg_animated), style = MaterialTheme.typography.titleSmall)
                FilterChip(current.kind == BgKind.GRADIENT, { vm.setChatBg(key, ChatBg(BgKind.GRADIENT)) }, label = { Text(stringResource(R.string.bg_gradient)) }, modifier = Modifier.heightIn(min = 48.dp))
                Text(stringResource(R.string.bg_colour), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChatBg.SWATCHES.forEach { c ->
                        val on = (current.kind == BgKind.SOLID) && current.color == c
                        androidx.compose.foundation.layout.Box(Modifier.size(44.dp).background(Color(c), CircleShape).border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape).clickable { vm.setChatBg(key, ChatBg(BgKind.SOLID, c)) })
                    }
                }
                Text(stringResource(R.string.bg_pattern), style = MaterialTheme.typography.titleSmall)
                val base = if (current.kind == BgKind.PATTERN || current.kind == BgKind.SOLID) current.color else ChatBg.SWATCHES[1]
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.bg_dots, R.string.bg_lines, R.string.bg_grid, R.string.bg_zigzag).forEachIndexed { i, name ->
                        FilterChip(current.kind == BgKind.PATTERN && current.pattern == i, { vm.setChatBg(key, ChatBg(BgKind.PATTERN, base, i)) }, label = { Text(stringResource(name)) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                Text(stringResource(R.string.bg_picture), style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pick.launch("image/*") }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.bg_choose_picture)) }
                    if (current.kind == BgKind.IMAGE) Text(stringResource(R.string.bg_picture_set), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!forAll && vm.hasOwnBg(chatKey)) TextButton(onClick = { vm.setChatBg(chatKey, null); forAll = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.bg_follow_all)) }
                Text(stringResource(R.string.bg_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}
