package io.harnesscontrol.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.SettingsSection
import io.harnesscontrol.app.core.ClockStrength
import io.harnesscontrol.app.core.ThemeChoice

/** The texts of the section titles, by [SettingsSection.key]: resource ids cannot be looked up by name without a context. */
private fun title(s: SettingsSection) = when (s) {
    SettingsSection.VOICE -> R.string.fs_s_set_voice
    SettingsSection.LOCK -> R.string.fs_s_set_lock
    SettingsSection.BACKGROUND -> R.string.fs_s_set_background
    SettingsSection.DISPLAY -> R.string.fs_s_set_display
    SettingsSection.FUNCTIONS -> R.string.fs_s_set_functions
    SettingsSection.NOTIFICATIONS -> R.string.fs_s_set_notifications
    SettingsSection.BACKUP -> R.string.fs_s_set_backup
    SettingsSection.SECURITY -> R.string.fs_s_set_security
    SettingsSection.TERMINAL -> R.string.fs_s_set_terminal
    SettingsSection.ABOUT -> R.string.fs_s_set_about
}

/**
 * The one page for what was spread over the chat menu, the vault and the side menu. Each section only opens or shows what exists already: the voice dialog, the lock settings of the vault,
 * the background dialog, the push page, the backup page, the about dialog. New here: the look, the hidden preview and the terminal font.
 */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    var dialog by remember { mutableStateOf<SettingsSection?>(null) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.Chats })
        Text(stringResource(R.string.fs_s_settings_title), style = MaterialTheme.typography.headlineLarge)
        for (s in SettingsSection.entries) when (s) {
            SettingsSection.LOCK -> LockSettings() // has its own title card
            SettingsSection.DISPLAY -> Section(s) { ThemeRows(vm.display); ClockStrengthRows(vm.display) }
            SettingsSection.FUNCTIONS -> Section(s) { FunctionRows() }
            SettingsSection.SECURITY -> Section(s) { SwitchLine(R.string.fs_s_hide_preview, R.string.fs_s_hide_preview_hint, vm.display.hidePreview) { vm.display.chooseHidePreview(it) } }
            SettingsSection.TERMINAL -> Section(s) { FontRow(vm.display) }
            SettingsSection.NOTIFICATIONS -> Section(s) { NotifySettingsSection(); OpenRow(R.string.fs_s_set_notifications_open) { dialog = s } }
            SettingsSection.VOICE -> Section(s) { OpenRow(R.string.voice_settings) { dialog = s } }
            SettingsSection.BACKGROUND -> Section(s) { OpenRow(R.string.fs_s_set_background_open) { dialog = s } }
            SettingsSection.BACKUP -> Section(s) { OpenRow(R.string.list_backup) { vm.screen = Screen.Backup } }
            SettingsSection.ABOUT -> Section(s) { OpenRow(R.string.about_title) { dialog = s } }
        }
    }
    when (dialog) {
        SettingsSection.VOICE -> VoiceSettingsDialog(vm.voice) { dialog = null }
        SettingsSection.BACKGROUND -> BackgroundDialog(vm, null) { dialog = null }
        SettingsSection.NOTIFICATIONS -> PushDialog(vm) { dialog = null }
        SettingsSection.ABOUT -> AboutDialog { dialog = null }
        else -> Unit
    }
}

@Composable
private fun SectionTitle(s: SettingsSection) = Text(stringResource(title(s)), style = MaterialTheme.typography.titleMedium)

@Composable
private fun Section(s: SettingsSection, content: @Composable () -> Unit) {
    PremiumCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { SectionTitle(s); content() }
    }
}

@Composable
private fun OpenRow(label: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(label), Modifier.fillMaxWidth()) }
}

@Composable
private fun SwitchLine(label: Int, hint: Int, on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { change(!on) }.heightIn(min = 48.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = on, onCheckedChange = change)
    }
    Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ThemeRows(display: DisplaySettings) {
    val labels = mapOf(ThemeChoice.SYSTEM to R.string.fs_s_theme_system, ThemeChoice.LIGHT to R.string.fs_s_theme_light, ThemeChoice.DARK to R.string.fs_s_theme_dark)
    for (c in ThemeChoice.entries) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = display.theme == c, role = Role.RadioButton, onClick = { display.chooseTheme(c) }), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = display.theme == c, onClick = null)
        Text(stringResource(labels.getValue(c)), Modifier.padding(start = 12.dp))
    }
}

/** 0.9.5: how strong the clock shows behind messages: quiet (the draft, from the factory), medium, strong. */
@Composable
private fun ClockStrengthRows(display: DisplaySettings) {
    val labels = mapOf(ClockStrength.QUIET to R.string.clock_strength_quiet, ClockStrength.MEDIUM to R.string.clock_strength_medium, ClockStrength.STRONG to R.string.clock_strength_strong)
    Text(stringResource(R.string.clock_strength_title), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
    for (c in ClockStrength.entries) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = display.clockStrength == c, role = Role.RadioButton, onClick = { display.chooseClockStrength(c) }), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = display.clockStrength == c, onClick = null)
        Text(stringResource(labels.getValue(c)), Modifier.padding(start = 12.dp))
    }
    Text(stringResource(R.string.clock_strength_hint), style = MaterialTheme.typography.bodySmall)
}

/** Smaller / larger by one point, for those who do not pinch: the same value the two-finger pinch in the terminal sets. */
@Composable
private fun FontRow(display: DisplaySettings) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.fs_s_term_font_value, display.terminalFont.toString().removeSuffix(".0")), Modifier.weight(1f))
        OutlinedButton(onClick = { display.chooseTerminalFont(display.terminalFont - 1f) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.fs_s_term_font_smaller)) }
        OutlinedButton(onClick = { display.chooseTerminalFont(display.terminalFont + 1f) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.fs_s_term_font_larger)) }
    }
    Text(stringResource(R.string.fs_s_term_font_hint), style = MaterialTheme.typography.bodySmall)
}

/** 0.9.2: one switch for each extra function, from the lists of the packages (core/Funktionen.kt); all on from the factory. */
@Composable
private fun FunctionRows() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = remember { io.harnesscontrol.app.core.FunktionSchalterB.store(ctx) }
    Text(stringResource(R.string.fs_s_functions_hint), style = MaterialTheme.typography.bodySmall)
    for ((key, title, _) in io.harnesscontrol.app.core.Funktionen.alle) {
        var on by remember(key) { mutableStateOf(io.harnesscontrol.app.core.Funktionen.an(store, io.harnesscontrol.app.core.Funktionen.alle, key)) }
        Row(Modifier.fillMaxWidth().selectable(selected = on, role = Role.Switch, onClick = { on = !on; io.harnesscontrol.app.core.Funktionen.setze(store, key, on) }).heightIn(min = 48.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val res = remember(key) { ctx.resources.getIdentifier("fn_$key", "string", ctx.packageName) } // the label in the language of the device (res/values*/strings_fn.xml); the German title of the list only if one is missing
            Text(if (res != 0) stringResource(res) else title, Modifier.weight(1f).padding(end = 8.dp))
            Switch(checked = on, onCheckedChange = null)
        }
    }
}
