package io.harnesscontrol.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.Server
import io.harnesscontrol.app.core.endpoints
import io.harnesscontrol.app.core.SmartPaste
import java.util.UUID

@Composable
fun ServerListScreen(vm: AppViewModel, onHelp: () -> Unit) {
    val snack = remember { SnackbarHostState() }
    val msg = stringResource(R.string.deleted_snack)
    val undo = stringResource(R.string.undo)
    val gone = vm.deleted
    LaunchedEffect(gone) {
        if (gone != null) {
            val r = snack.showSnackbar("$msg: ${gone.name}", actionLabel = undo, duration = androidx.compose.material3.SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.undoDelete() else vm.deleteShown()
        }
    }
    LaunchedEffect(vm.servers) { // look at all servers now and then while the list is on screen
        while (true) {
            vm.refreshReach()
            kotlinx.coroutines.delay(20_000)
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
        ScreenBar(stringResource(R.string.tab_servers), onBack = { vm.screen = Screen.Chats }) { HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp) }
        if (vm.batteryHint) BatteryCard(onDismiss = { vm.dismissBatteryHint() })
        if (vm.servers.isEmpty()) {
            Text(stringResource(R.string.list_empty), modifier = Modifier.weight(1f).padding(24.dp), style = MaterialTheme.typography.bodyLarge)
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(vm.servers, key = { it.id }) { s ->
                    PremiumCard(Modifier.fillMaxWidth().clickable { if (s.guest) { vm.startChat(s); vm.screen = Screen.Chats } else vm.connect(s) }) {
                        Row(Modifier.padding(start = 16.dp).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.name + if (s.guest) "  (" + stringResource(R.string.share_guest_label) + ")" else "", style = MaterialTheme.typography.titleMedium)
                                Text("${s.user}@${s.host}:${s.port}", style = MaterialTheme.typography.bodySmall)
                                // state in a symbol and in words, never only in colour: filled = answers, hollow = does not
                                val r = vm.reach[s.id]
                                val ok = LocalOk.current
                                val (dot, text, color) = when (r) {
                                    Reach.UP -> Triple(Icons.Rounded.Circle, R.string.reach_up, ok)
                                    Reach.UP_SECOND -> Triple(Icons.Rounded.Circle, R.string.reach_up_second, ok)
                                    Reach.DOWN -> Triple(Icons.Rounded.RadioButtonUnchecked, R.string.reach_down, MaterialTheme.colorScheme.onSurfaceVariant)
                                    null -> Triple(Icons.Rounded.RadioButtonUnchecked, R.string.reach_check, MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) { HcIcon(dot, null, tint = color, size = ICON_SMALL); Spacer(Modifier.width(4.dp)); Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = color) }
                                // which way is in use (only if the server has more than one)
                                io.harnesscontrol.app.ssh.Routes.memory?.active?.get(s.id)?.takeIf { r != Reach.DOWN && s.endpoints().size > 1 }?.let { Text(stringResource(R.string.route_active, "${it.host}:${it.port}"), style = MaterialTheme.typography.bodySmall) }
                            }
                            TextButton(onClick = { vm.screen = Screen.Edit(s) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.edit)) }
                        }
                    }
                }
            }
        }
        SnackbarHost(snack)
        Button(onClick = { vm.screen = Screen.Edit(null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(bottom = 8.dp)) {
            Text(stringResource(R.string.add_server))
        }
    }
}

@Composable
fun ServerEditScreen(vm: AppViewModel, existing: Server?, onHelp: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var host by remember { mutableStateOf(existing?.host.orEmpty()) }
    var port by remember { mutableStateOf((existing?.port ?: 22).toString()) }
    var user by remember { mutableStateOf(existing?.user.orEmpty()) }
    var keyId by remember { mutableStateOf(existing?.keyId) }
    var altHost by remember { mutableStateOf(existing?.altHost.orEmpty()) }
    var altPort by remember { mutableStateOf((existing?.altPort ?: 22).toString()) }
    var tmux by remember { mutableStateOf(existing?.tmux ?: false) }
    var bypassAuto by remember { mutableStateOf(existing?.bypassAuto ?: false) }
    var routesText by remember { mutableStateOf(io.harnesscontrol.app.ssh.formatRoutes(existing?.routes.orEmpty())) }
    var nameTouched by remember { mutableStateOf(existing != null) }

    fun apply(text: String): Boolean {
        val p = SmartPaste.parse(text) ?: return false
        host = p.host
        p.user?.let { user = it }
        p.port?.let { port = it.toString() }
        if (!nameTouched) name = p.host
        return true
    }
    fun pasteFromClipboard() {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.let { apply(it) }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.List })
            HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp)
        }
        Text(stringResource(if (existing == null) R.string.add_server else R.string.edit_server), style = MaterialTheme.typography.headlineLarge)
        OutlinedTextField(
            host,
            { new ->
                // Several characters at once = pasted text such as `ssh me@server -p 2222`: fill the whole form.
                if (kotlin.math.abs(new.length - host.length) > 1 && apply(new)) Unit else host = new.trim()
            },
            label = { Text(stringResource(R.string.field_address)) },
            supportingText = { Text(stringResource(R.string.field_address_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { pasteFromClipboard() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.paste)) }
        OutlinedTextField(name, { name = it; nameTouched = true }, label = { Text(stringResource(R.string.field_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(user, { user = it.trim() }, label = { Text(stringResource(R.string.field_user)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text(stringResource(R.string.field_port)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(altHost, { altHost = it.trim() }, label = { Text(stringResource(R.string.field_alt)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (altHost.isNotEmpty()) {
            OutlinedTextField(altPort, { altPort = it.filter(Char::isDigit).take(5) }, label = { Text(stringResource(R.string.field_alt_port)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        }
        val routes1 = io.harnesscontrol.app.ssh.parseRoutes(routesText) // begin
        RoutesEditor(routesText, routes1 == null) { routesText = it } // end
        Text(stringResource(R.string.field_login), style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().clickable { keyId = null }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = keyId == null, onClick = { keyId = null })
            Text(stringResource(R.string.login_password))
        }
        vm.keys.forEach { k ->
            Row(Modifier.fillMaxWidth().clickable { keyId = k.id }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = keyId == k.id, onClick = { keyId = k.id })
                Text(stringResource(R.string.login_key, k.label))
            }
        }
        TextButton(onClick = { vm.screen = Screen.Keys }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.keys_manage)) }
        Row(Modifier.fillMaxWidth().clickable { tmux = !tmux }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.field_tmux))
                Text(stringResource(R.string.field_tmux_hint), style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = tmux, onCheckedChange = { tmux = it })
        }
        Row(Modifier.fillMaxWidth().clickable { bypassAuto = !bypassAuto }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) { // begin
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.field_bypass_auto))
                Text(stringResource(R.string.field_bypass_auto_hint), style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = bypassAuto, onCheckedChange = { bypassAuto = it })
        } // end
        val port1 = port.toIntOrNull()
        val altPort1 = altPort.toIntOrNull()
        val (addr, login) = SmartPaste.addressAndUser(host.trim(), user.trim()) // `user@host` typed by hand: the login is in front of the @
        val valid = addr.isNotEmpty() && login.isNotEmpty() && port1 != null && port1 in 1..65535 && (altHost.isEmpty() || (altPort1 != null && altPort1 in 1..65535)) && routes1 != null
        Button(
            onClick = {
                vm.saveServer(Server(existing?.id ?: UUID.randomUUID().toString(), name.ifBlank { addr }, addr, port1!!, login, keyId, tmux, existing?.offerKey ?: true, altHost.ifEmpty { null }, altPort1 ?: 22, routes = routes1.orEmpty(), bypassAuto = bypassAuto))
                vm.screen = Screen.List
            },
            enabled = valid,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(stringResource(R.string.save)) }
        if (existing != null) {
            TextButton(
                onClick = { vm.deleteServer(existing); vm.screen = Screen.List },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.delete_server), color = MaterialTheme.colorScheme.error) }
        }
    }
}

internal fun copyToClipboard(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("public key", text))
}
