package io.harnesscontrol.app.ui

import android.content.Context
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import io.harnesscontrol.app.core.ThemaWerte
import androidx.core.content.FileProvider
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.share.Grant
import io.harnesscontrol.app.share.JoinOutcome
import io.harnesscontrol.app.share.JoinRequest
import io.harnesscontrol.app.share.Member
import io.harnesscontrol.app.share.Picture
import io.harnesscontrol.app.share.Qr
import io.harnesscontrol.app.share.Right
import io.harnesscontrol.app.share.normalized
import java.io.File
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.Surface
import androidx.core.content.ContextCompat
import androidx.compose.ui.viewinterop.AndroidView
import java.text.DateFormat
import java.util.Date

/** A QR code of [text] as an image, black on white, with the quiet border the scanners need. */
@Composable
fun QrImage(text: String, size: Int = 240) {
    val bmp = remember(text) {
        val m = Qr.encode(text)
        val scale = 8
        Bitmap.createBitmap(Qr.pixels(m, scale), m.width * scale, m.height * scale, Bitmap.Config.ARGB_8888)
    }
    Image(bmp.asImageBitmap(), contentDescription = stringResource(R.string.share_qr), modifier = Modifier.size(size.dp), contentScale = ContentScale.Fit)
}

/** The contact picture if there is one, else the first letter on a colour made from the name. */
@Composable
fun ProfileAvatar(name: String, picture: ByteArray?, size: Int = 44) {
    val bmp = remember(picture) { Picture.bitmap(picture) }
    if (bmp != null) Image(bmp.asImageBitmap(), contentDescription = name, modifier = Modifier.size(size.dp).clip(CircleShape), contentScale = ContentScale.Crop) else Avatar(name, size)
}

internal fun shareText(ctx: Context, text: String) {
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** The QR code as a picture to the share sheet (the cache folder "preview", one file at a time). */
internal fun shareQr(ctx: Context, text: String) {
    val m = Qr.encode(text)
    val bmp = Bitmap.createBitmap(Qr.pixels(m, 10), m.width * 10, m.height * 10, Bitmap.Config.ARGB_8888)
    val dir = File(ctx.cacheDir, "preview").also { it.mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    val f = File(dir, "einladung-${System.currentTimeMillis() / 1000}.png")
    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
fun ShareScreen(vm: AppViewModel, onHelp: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadDevice() }
    var editProfile by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
        ScreenBar(stringResource(R.string.tab_share), onBack = { vm.screen = Screen.Chats }) { HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            vm.sharingNote?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (vm.requests.isNotEmpty()) Text(stringResource(R.string.share_requests), style = MaterialTheme.typography.titleMedium)
            vm.requests.forEach { (sid, r) -> RequestCard(vm, sid, r) }
            if (vm.guests.isNotEmpty()) Text(stringResource(R.string.share_guests), style = MaterialTheme.typography.titleMedium)
            vm.guests.forEach { (key, members) -> GuestsCard(vm, key.first, key.second, members) }
            PremiumCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ProfileAvatar(vm.myName, vm.myPicture, 56)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(vm.myName, style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.share_device_title), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { editProfile = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.edit)) }
                    }
                    val d = vm.device
                    if (d == null) Text(stringResource(R.string.share_device_making), style = MaterialTheme.typography.bodyMedium) else {
                        SelectionContainer { Text(d.id, style = MaterialTheme.typography.headlineSmall, fontFamily = HcMono) }
                        QrImage(d.id, 200)
                        Text(stringResource(if (d.strongBox) R.string.share_device_strongbox else R.string.share_device_keystore), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Button(onClick = { vm.inviteState = null; vm.screen = Screen.InviteCreate }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.share_invite)) }
            JoinCard(vm)
        }
    }
    LaunchedEffect(Unit) { while (true) { vm.refreshSharing(); kotlinx.coroutines.delay(6_000) } } // who asks to join, who is a guest: looked at while this tab is open
    vm.offered?.let { OfferDialog(vm, it) }
    vm.joinState?.let { JoinStateDialog(vm, it) }
    vm.offerError?.let { e -> AlertDialog(onDismissRequest = { vm.offerError = null }, text = { Text(stringResource(e)) }, confirmButton = { TextButton(onClick = { vm.offerError = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) } }) }
    if (editProfile) ProfileDialog(title = stringResource(R.string.share_my_profile), name = vm.myName, picture = vm.myPicture, withDescription = false, description = null, onDismiss = { editProfile = false }) { n, _, p -> vm.saveMyProfile(n, p); editProfile = false }
}

/** Name, (optional) short text and picture. [onSave] gets the name, the text and the picture already fitted to 128 px / 20 KB. */
@Composable
fun ProfileDialog(title: String, name: String, picture: ByteArray?, withDescription: Boolean, description: String?, onDismiss: () -> Unit, onSave: (String, String?, ByteArray?) -> Unit) {
    val ctx = LocalContext.current
    var n by remember { mutableStateOf(name) }
    var desc by remember { mutableStateOf(description.orEmpty()) }
    var pic by remember { mutableStateOf(picture) }
    var bad by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val fitted = ctx.contentResolver.openInputStream(uri)?.use { Picture.fit(it.readBytes()) }
            if (fitted != null) { pic = fitted; bad = false } else bad = true
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(n.ifEmpty { "?" }, pic, 64)
                    TextButton(onClick = { pick.launch("image/*") }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.share_pick_picture)) }
                    if (pic != null) TextButton(onClick = { pic = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.share_remove_picture)) }
                }
                if (bad) Text(stringResource(R.string.share_picture_bad), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(n, { n = it.take(io.harnesscontrol.app.share.Profile.MAX_NAME) }, label = { Text(stringResource(R.string.field_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (withDescription) OutlinedTextField(desc, { desc = it.take(io.harnesscontrol.app.share.Profile.MAX_DESCRIPTION) }, label = { Text(stringResource(R.string.share_description)) }, maxLines = 3, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(onClick = { onSave(n.trim(), desc.trim().ifEmpty { null }, pic) }, enabled = n.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun InviteCreateScreen(vm: AppViewModel) {
    BackHandler { vm.screen = Screen.Share }
    val ctx = LocalContext.current
    val picked = remember { mutableStateMapOf<Pair<String, String>, Set<Right>>() }
    val state = vm.inviteState
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.Share })
        }
        Text(stringResource(R.string.share_invite), style = MaterialTheme.typography.headlineLarge)
        if (state is AppViewModel.InviteState.Ready) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                QrImage(state.link, 280)
                Text(stringResource(R.string.share_invite_until, io.harnesscontrol.app.core.TimeFormat.dateTime(state.invite.expires * 1000)), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.share_invite_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.summary.forEach { (name, instances) -> Text(name + ": " + instances.joinToString(), style = MaterialTheme.typography.bodySmall) }
                Button(onClick = { shareText(ctx, state.link) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.share_send_link)) }
                OutlinedButton(onClick = { shareQr(ctx, state.link) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.share_send_qr)) }
                TextButton(onClick = { vm.inviteState = null; vm.screen = Screen.Share }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) }
            }
        } else {
            Text(stringResource(R.string.share_invite_pick), style = MaterialTheme.typography.bodySmall)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val chats = vm.servers.mapNotNull { s -> ChatHub.chats[s.id]?.takeIf { it.status == io.harnesscontrol.app.chat.ChatStatus.Online }?.let { s to it } }
                if (chats.isEmpty()) Text(stringResource(R.string.share_invite_none), style = MaterialTheme.typography.bodyMedium)
                for ((s, chat) in chats) {
                    Text(s.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    for (name in chat.state.instances.keys.sorted()) {
                        val key = s.id to name
                        val rights = picked[key]
                        Row(Modifier.fillMaxWidth().clickable { if (rights == null) picked[key] = setOf(Right.READ, Right.WRITE) else picked.remove(key) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = rights != null, onCheckedChange = { if (it) picked[key] = setOf(Right.READ, Right.WRITE) else picked.remove(key) })
                            Text(name, Modifier.weight(1f))
                        }
                        if (rights != null) Row(Modifier.padding(start = 40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((r, label) in listOf(Right.READ to R.string.right_read, Right.WRITE to R.string.right_write, Right.APPROVE to R.string.right_approve, Right.PREVIEW to R.string.right_preview)) {
                                FilterChip(
                                    selected = r in rights, enabled = r != Right.READ,
                                    onClick = { picked[key] = if (r in rights) rights - r else normalized(rights + r) },
                                    label = { Text(stringResource(label)) }, modifier = Modifier.heightIn(min = 40.dp),
                                )
                            }
                        }
                    }
                }
            }
            if (state is AppViewModel.InviteState.Failed) Text(stringResource(when (state.code) { "na" -> R.string.share_err_na; "nofp" -> R.string.share_err_nofp; "network" -> R.string.chat_not_sent_network; else -> R.string.card_problem_other }), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = { vm.createInvite(picked.entries.groupBy({ it.key.first }, { Grant(it.key.second, it.value) })) },
                enabled = picked.isNotEmpty() && state !is AppViewModel.InviteState.Working,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.share_invite_make)) }
        }
    }
}

@Composable
private fun rightsNames(): Map<Right, String> = mapOf(Right.READ to stringResource(R.string.right_read), Right.WRITE to stringResource(R.string.right_write), Right.APPROVE to stringResource(R.string.right_approve), Right.PREVIEW to stringResource(R.string.right_preview))

private fun rightsText(names: Map<Right, String>, r: Set<Right>): String = Right.entries.filter { it in r }.joinToString(", ") { names.getValue(it) }

@Composable
private fun rightsText(r: Set<Right>): String = rightsText(rightsNames(), r)

/** Join with an invitation: scan the QR code, pick a picture of it (a screenshot someone sent), or paste the link. */
@Composable
private fun JoinCard(vm: AppViewModel) {
    val ctx = LocalContext.current
    var paste by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            val text = bmp?.let { b -> val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); Qr.decode(px, b.width, b.height) }
            if (text != null) vm.offerInvite(text) else vm.offerError = R.string.join_err_nocode
        }
    }
    PremiumCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.join_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.join_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { vm.screen = Screen.Scan }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp), modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.join_scan)) }
                OutlinedButton(onClick = { pick.launch("image/*") }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp), modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.join_picture)) }
                OutlinedButton(onClick = { paste = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp), modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.join_link)) }
            }
        }
    }
    if (paste) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { paste = false },
            title = { Text(stringResource(R.string.join_link)) },
            text = { OutlinedTextField(text, { text = it }, maxLines = 4, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { Button(onClick = { paste = false; vm.offerInvite(text) }, enabled = text.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton(onClick = { paste = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun OfferDialog(vm: AppViewModel, inv: io.harnesscontrol.app.share.Invite) {
    AlertDialog(
        onDismissRequest = { vm.offered = null },
        title = { Text(stringResource(R.string.join_offer_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.join_offer_text), style = MaterialTheme.typography.bodySmall)
                inv.servers.forEach { s -> Text("${s.host}:${s.port}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp)) }
                Text(stringResource(R.string.share_invite_until, io.harnesscontrol.app.core.TimeFormat.dateTime(inv.expires * 1000)), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { vm.acceptInvite(inv) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.join_do)) } },
        dismissButton = { TextButton(onClick = { vm.offered = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun JoinStateDialog(vm: AppViewModel, st: AppViewModel.JoinState) {
    AlertDialog(
        onDismissRequest = { if (st is AppViewModel.JoinState.Done) vm.joinState = null },
        title = { Text(stringResource(R.string.join_offer_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (st is AppViewModel.JoinState.Working) Text(stringResource(R.string.connecting))
                val rn = rightsNames()
                if (st is AppViewModel.JoinState.Done) st.results.forEach { (name, o) ->
                    if (o is JoinOutcome.Pending) Text(name + ": " + stringResource(R.string.join_waiting) + o.info.instances.joinToString("") { "\n  " + (it.title ?: it.session) + ": " + rightsText(rn, it.rights) }, style = MaterialTheme.typography.bodyMedium) else Text(
                        name + ": " + stringResource(
                            when (o) {
                                is JoinOutcome.Pending -> R.string.join_waiting
                                JoinOutcome.FingerprintMismatch -> R.string.join_err_fingerprint
                                is JoinOutcome.Refused -> if (o.code == "invite_expired") R.string.join_err_expired else R.string.join_err_used
                                JoinOutcome.Unreachable -> R.string.join_err_unreachable
                                JoinOutcome.NotAvailable -> R.string.share_err_na
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = { if (st is AppViewModel.JoinState.Done) TextButton(onClick = { vm.joinState = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) } },
    )
}

/** "Anna (HC-7F3A-91C2) wants to join" with Allow and Refuse. */
@Composable
private fun RequestCard(vm: AppViewModel, serverId: String, r: JoinRequest) {
    PremiumCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProfileAvatar(r.name.ifEmpty { r.deviceId }, r.picture, 44)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.share_wants_to_join, r.name, r.deviceId), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            }
            r.grants.forEach { g -> Text(g.session + ": " + rightsText(g.rights), style = MaterialTheme.typography.bodyMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.resolveRequest(serverId, r, true) }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(stringResource(R.string.share_allow)) }
                OutlinedButton(onClick = { vm.resolveRequest(serverId, r, false) }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(stringResource(R.string.share_refuse)) }
            }
        }
    }
}

/** The guests of one instance, each with a button that takes the access away. */
@Composable
private fun GuestsCard(vm: AppViewModel, serverId: String, session: String, members: List<Member>) {
    PremiumCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(session + " · " + (vm.server(serverId)?.name ?: ""), style = MaterialTheme.typography.titleSmall)
            members.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(m.name.ifEmpty { m.deviceId }, m.picture, 40)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${m.name} (${m.deviceId})", style = MaterialTheme.typography.bodyMedium)
                        Text(rightsText(m.rights), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { vm.revokeGuest(serverId, session, m.deviceId) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.share_revoke), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

/** Live camera view that reads QR codes; the first one that reads is handed over and the scan ends. Nothing is recorded or kept. */
@Composable
fun ScanScreen(vm: AppViewModel) {
    BackHandler { vm.screen = Screen.Share }
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(ThemaWerte.RAND_BLOCK.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.Share })
        Text(stringResource(R.string.join_scan_hint), style = MaterialTheme.typography.bodyLarge, color = Hc.text2)
        if (granted) CameraScan(onText = { vm.offerInvite(it) }, modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(ThemaWerte.ECKE_BILD.dp))) // the picture of the camera has the rounded corners of the other pictures
        else Text(stringResource(R.string.join_scan_nopermission), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun CameraScan(onText: (String) -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val owner = ctx as androidx.lifecycle.LifecycleOwner
    var provider by remember { mutableStateOf<androidx.camera.lifecycle.ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) { onDispose { provider?.unbindAll() } }
    AndroidView(
        modifier = modifier,
        factory = { c ->
            val view = androidx.camera.view.PreviewView(c)
            val future = androidx.camera.lifecycle.ProcessCameraProvider.getInstance(c)
            future.addListener({
                val p = future.get(); provider = p
                val preview = androidx.camera.core.Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                val analysis = androidx.camera.core.ImageAnalysis.Builder().setBackpressureStrategy(androidx.camera.core.ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                var done = false
                analysis.setAnalyzer(ContextCompat.getMainExecutor(c).let { java.util.concurrent.Executors.newSingleThreadExecutor() }) { img ->
                    try {
                        val y = img.planes[0]
                        val buf = y.buffer; val bytes = ByteArray(buf.remaining()); buf.get(bytes)
                        val t = if (done) null else Qr.decodeLuma(bytes, y.rowStride, img.width, img.height)
                        if (t != null) { done = true; android.os.Handler(android.os.Looper.getMainLooper()).post { onText(t) } }
                    } finally { img.close() }
                }
                p.unbindAll()
                p.bindToLifecycle(owner, androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }, ContextCompat.getMainExecutor(c))
            view
        },
    )
}
