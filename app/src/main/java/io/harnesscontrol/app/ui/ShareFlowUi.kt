package io.harnesscontrol.app.ui

import androidx.compose.foundation.shape.CircleShape
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.chat.ChatStatus
import io.harnesscontrol.app.chat.OutboxRule
import io.harnesscontrol.app.chat.OutboxRunner
import io.harnesscontrol.app.chat.RunState
import io.harnesscontrol.app.chat.SendNote
import io.harnesscontrol.app.chat.SendOutcome
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem
import io.harnesscontrol.app.chat.Way
import io.harnesscontrol.app.chat.Wait
import io.harnesscontrol.app.chat.sendNote
import io.harnesscontrol.app.core.FunktionSchalterA
import io.harnesscontrol.app.core.ThemaWerte
import io.harnesscontrol.app.core.chatKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 0.9.5: the choice of chats for a share, drawn by [ChatsScreen] itself (its row, its order, its search): [chosen] are the keys of the ticked chats in the order of the choice,
 * a tap calls [onTap] (with the reason when the chat cannot be chosen), [onNext] is the button at the bottom, [toApp] the way on to another app (only for what was forwarded inside the app).
 */
class TargetPick(val title: String, val chosen: List<String>, val onTap: (key: String, why: TargetRules.Why?) -> Unit, val onBack: () -> Unit, val onNext: () -> Unit, val toApp: (() -> Unit)?)

/** The bottom of the choice (draft `teilen`): the names of the chosen chats in one line, under it the gold button "Next" with the number of chats chosen. [names]: see [TargetRules.namesLine]. */
@Composable
fun TargetPickBar(pick: TargetPick, names: String, modifier: Modifier = Modifier) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) { // look "Ruhe": no shadow, the gold pill over the whole width
        val n = pick.chosen.size
        Column(Modifier.padding(horizontal = ThemaWerte.RAND_BLOCK.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (names.isNotEmpty()) Text(names, Modifier.fillMaxWidth().padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = Hc.text3, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Button(onClick = pick.onNext, enabled = n > 0, shape = CircleShape, interactionSource = source, modifier = Modifier.fillMaxWidth().heightIn(min = ThemaWerte.KNOPF_HOEHE.dp).drueckt(source),
                colors = ButtonDefaults.buttonColors(containerColor = Hc.gold, contentColor = Hc.onGold, disabledContainerColor = Hc.field, disabledContentColor = Hc.text3.copy(alpha = ThemaWerte.GESPERRT_TEXT))) { // draft: blocked = field colour with the third text grade
                Text(if (n > 0) stringResource(R.string.sf_next_n, n) else stringResource(R.string.sf_next), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** The chats that can take something now: not ended, not a guest chat. By the key of the chat list. */
fun selectableChats(vm: AppViewModel): Map<String, ChatRef> {
    val out = LinkedHashMap<String, ChatRef>()
    for (s in vm.servers) {
        if (s.guest) continue
        val c = ChatHub.chats[s.id] ?: continue
        for ((name, inst) in c.state.instances) if (inst.state != RunState.ENDED) out[chatKey(s, name)] = ChatRef(s.id, name)
    }
    return out
}

private fun displayName(ctx: Context, uri: Uri): String? = runCatching {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull()

/** Deletes the pictures the preview made clean (they are files of the app's own cache and belong to nobody else). */
private fun discardFiles(ctx: Context, uris: List<Uri>) {
    for (u in uris) if (u.authority == ctx.packageName + ".files") runCatching { ctx.contentResolver.delete(u, null, null) }
}

/** How a refused send is told (the same words as the chat uses). */
private fun failTextOf(ctx: Context, reason: String): String = when {
    reason == "network" -> ctx.getString(R.string.chat_not_sent_network)
    reason == "nofiles" -> ctx.getString(R.string.chat_not_sent_files)
    reason.startsWith("refused:") -> ctx.getString(R.string.chat_not_sent_refused, reason.removePrefix("refused:"))
    reason.startsWith("file:") -> ctx.getString(R.string.chat_not_sent_file, reason.removePrefix("file:"))
    reason.startsWith("error:") -> ctx.getString(R.string.card_problem_other) + " (" + reason.removePrefix("error:") + ")"
    else -> ctx.getString(R.string.chat_not_sent_network)
}

/**
 * One running share: the place in the flow ([flow]), the pictures prepared for the preview ([drafts]), what goes to whom ([delivery]). It outlives the screen (turning the phone, another app in front),
 * and is thrown away by [discard] when the share is over. [touch] makes the screen draw again after a change of the plain fields.
 */
class ShareSession(app: Context, val shared: Shared, pictures: List<Uri>, val others: List<Uri>, val otherNames: List<String>, private var presetKey: String?) {
    private val appCtx = app.applicationContext
    val flow = FlowState(ShareRoute.Content(pictures.size, others.size, !shared.text.isNullOrBlank()), emptyList())
    val drafts = PictureDrafts()
    var rev by mutableIntStateOf(0)
        private set
    var busy by mutableStateOf(false)
    var running by mutableStateOf(false)
        private set
    var note by mutableStateOf<String?>(null)
    var delivery: Delivery? = null
        private set
    var refs: Map<String, ChatRef> = emptyMap()
        private set
    var captions: List<String> = emptyList()
    var text: String = shared.text.orEmpty() // after the guard
    var pictures: List<Uri> = pictures
        private set
    private var job: Job? = null

    /** Every file the preview made or changed on the way (cleaned up at the end, also those that were taken out of the list meanwhile). */
    private val prepared = LinkedHashSet<Uri>()
    fun notePrepared() { prepared.addAll(drafts.items.map { it.uri }) }

    fun touch() { rev++ }

    /** All pictures were taken out in the preview: they are gone for good (the prepared files are deleted, the share goes on without them). True: nothing is left to send. */
    fun dropPictures(): Boolean {
        notePrepared()
        discardFiles(appCtx, prepared.toList()) // also the ones taken out one by one: the preview does not delete what it removes
        prepared.clear()
        drafts.cancel()
        pictures = emptyList()
        flow.dropPictures()
        touch()
        return flow.content.isEmpty
    }

    /** The chat the share sheet of the system named starts as the choice, as soon as it can take it (right after a start of the app the chats are not connected yet) and as long as the user has not chosen himself. True: it was set. */
    fun applyPreset(selectable: Set<String>): Boolean {
        val chosen = TargetRules.preset(presetKey, selectable).firstOrNull() ?: return false
        presetKey = null
        if (flow.chosen.isEmpty()) flow.tap(chosen, null)
        return true
    }

    /** A tap of the user on a chat: from now on the choice is his. */
    fun tap(key: String, why: TargetRules.Why?) { presetKey = null; flow.tap(key, why); touch() }

    /** The pictures go into the app's own cache and into the preview (the permission to read them from the other app does not last). More than [MAX_PICTURES] do not fit in a message: the rest is said. */
    suspend fun preparePictures() {
        if (drafts.items.isNotEmpty() || drafts.busy > 0 || pictures.isEmpty()) return
        val over = (pictures.size - MAX_PICTURES).coerceAtLeast(0)
        note = if (over > 0) appCtx.getString(R.string.sf_too_many, MAX_PICTURES, over) else null
        drafts.add(appCtx, pictures, "") {}
    }

    /** Starts the sending (or takes it up again): to every chosen chat one after the other; a failure stops that chat only. */
    fun start(vm: AppViewModel, targets: Map<String, ChatRef>) {
        val keys = flow.chosen
        if (delivery == null) {
            refs = keys.mapNotNull { k -> targets[k]?.let { k to it } }.toMap()
            delivery = Delivery(keys, ShareRoute.items(flow.content, keys.size, pictures = drafts.items.size))
        } else delivery?.retry()
        val d = delivery ?: return
        if (running) return
        running = true; note = null; touch()
        job = vm.viewModelScope.launch {
            try { d.run(onStep = { touch() }) { key, item -> sendOne(vm, key, item) } } finally { running = false; touch() }
            if (d.allDone) allDone(vm)
        }
    }

    /** Everything went out. To one chat: that chat opens (a text goes into its field). To several: the result stays on the screen until the user closes it. */
    private fun allDone(vm: AppViewModel) {
        val keys = flow.chosen
        if (keys.size == 1) {
            val ref = refs[keys[0]] ?: return
            shared.text?.takeIf { it.isNotBlank() }?.let { ShareInbox.draft = ref to it }
            ShareInbox.finish()
            vm.screen = Screen.Chat(ref)
        }
    }

    fun cancelSending() { job?.cancel() }

    private suspend fun sendOne(vm: AppViewModel, key: String, item: String): Step {
        val ref = refs[key] ?: return Step.Failed(appCtx.getString(R.string.sf_gone))
        val at = item.drop(1).toIntOrNull() ?: 0
        val gone = Step.Failed(appCtx.getString(R.string.sf_gone))
        val cid = delivery?.cid(key, item) // 0.9.5: the same id on every try of this thing to this chat
        return when (item[0]) {
            't' -> withLook(ref, { it.text == text && it.sender == Sender.USER && it.attachment == null }) { sendText(vm, ref, text, cid) }
            'p' -> { val d = drafts.items.getOrNull(at) ?: return gone; fileStep(vm, ref, d.uri, captions.getOrElse(at) { "" }, true, cid) }
            else -> { val u = others.getOrNull(at) ?: return gone; fileStep(vm, ref, u, "", false, cid) }
        }
    }

    private suspend fun fileStep(vm: AppViewModel, ref: ChatRef, uri: Uri, caption: String, previewed: Boolean, cid: String?): Step {
        offline(ref)?.let { return Step.Failed(it) }
        val size = runCatching { appCtx.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1L
        return withLook(ref, { it.attachment?.let { a -> a.way == Way.UP && a.size == size } == true && it.sender == Sender.USER }) { uploadOne(vm, ref, uri, caption, previewed, cid) }
    }

    /**
     * Runs [send]; when it says "maybe" (the answer was lost) looks into the chat for a sure sign that it arrived: one more message of ours that [same] matches than before. The event of the
     * service may be a moment late, so it is looked for a few times. A sign found: done. Not found: it stays a "maybe" and the user decides; nothing is sent again by itself.
     */
    private suspend fun withLook(ref: ChatRef, same: (TextItem) -> Boolean, send: suspend () -> Step): Step {
        fun count() = ChatHub.chats[ref.serverId]?.state?.items(ref.session).orEmpty().count { it is TextItem && same(it) }
        val before = count()
        val r = send()
        if (r !is Step.Maybe) return r
        repeat(ARRIVAL_LOOKS) { if (Arrival.sure(before, count())) return Step.Ok; kotlinx.coroutines.delay(ARRIVAL_LOOK_MS) }
        return if (Arrival.sure(before, count())) Step.Ok else r
    }

    /** The user's word on a "maybe": it arrived, or send it again. */
    fun resolve(vm: AppViewModel, key: String, arrived: Boolean) {
        val d = delivery ?: return
        d.resolveUnsure(key, arrived)
        touch()
        if (d.allDone) allDone(vm)
    }

    /** Pictures and files cannot wait in the outbox (it keeps texts only): a chat without connection fails at once, with the reason, and can be tried again. */
    private fun offline(ref: ChatRef): String? = if (ChatHub.chats[ref.serverId]?.status == ChatStatus.Online) null else appCtx.getString(R.string.sf_offline)

    /** A text is sent like one typed in the chat: at once, or into the outbox when there is no connection or the tool is busy. */
    private suspend fun sendText(vm: AppViewModel, ref: ChatRef, body: String, cid: String?): Step {
        val chat = ChatHub.chats[ref.serverId]
        val key = vm.chatKeyOf(ref)
        val inst = chat?.state?.instances?.get(ref.session)
        val selfQueues = inst != null && inst.tool.lowercase().startsWith("claude") && inst.channel
        val wait = OutboxRule.waitFor(chat?.status == ChatStatus.Online, inst?.state == RunState.WORKING, selfQueues)
        if (wait != null && key != null) { OutboxRunner.add(appCtx, key, body, wait, cid = cid); return Step.Ok }
        return when (val out = vm.sendText(ref, body, cid)) {
            is SendOutcome.Sent -> Step.Ok
            is SendOutcome.Failed -> when {
                out.reason == "network" && !out.safeToRepeat -> Step.Maybe(failTextOf(appCtx, out.reason)) // the answer did not come and the service cannot tell a repeat: it may be there; the outbox would send it again
                key != null && sendNote(out.reason) == SendNote.BUSY -> { OutboxRunner.add(appCtx, key, body, Wait.BUSY, cid = cid); Step.Ok }
                else -> Step.Failed(failTextOf(appCtx, out.reason))
            }
        }
    }

    /** The share is over: sending stops, the pictures made for the preview are deleted. */
    fun discard() {
        job?.cancel()
        notePrepared()
        discardFiles(appCtx, prepared.toList())
        prepared.clear()
        drafts.cancel()
    }
}

/** After a "maybe" the chat is looked at this many times, this far apart, for the sign that it arrived. */
private const val ARRIVAL_LOOKS = 4
private const val ARRIVAL_LOOK_MS = 750L

/** A question of the guard (see [ConfirmAsk]) while its dialog is on the screen. */
private class AskState(val title: String, val text: String, val yes: String, val no: String, val answer: CompletableDeferred<Boolean>)

/**
 * The share of something into chats, as a whole screen over everything: the choice of chats (the chat list), for pictures the preview (text per picture, editing), a check of other files and of
 * a text for several chats, then the sending with the result per chat. Put it on every screen the user may be on when the share arrives.
 */
@Composable
fun ShareInboxHost(vm: AppViewModel) {
    val s = ShareInbox.pending ?: return
    val ctx = LocalContext.current
    val session = remember(s) {
        ShareInbox.session?.takeIf { it.shared === s } ?: run {
            val kinds = s.files.associateWith { u -> PictureGate.mimeOf(ctx.contentResolver.getType(u), displayName(ctx, u)) }
            val (pics, rest) = s.files.partition { PictureGate.isPicture(kinds[it]) }
            val presetKey = ShareInbox.target?.let { t -> vm.server(t.serverId)?.let { srv -> chatKey(srv, t.session) } }
            ShareSession(ctx, s, pics, rest, rest.map { displayName(ctx, it) ?: it.lastPathSegment.orEmpty() }, presetKey).also { ShareInbox.session = it }
        }
    }
    ShareFlowScreen(vm, session)
}

@Composable
private fun ShareFlowScreen(vm: AppViewModel, ss: ShareSession) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    ss.rev // read: the screen is drawn again when the flow changes
    val flow = ss.flow
    val selectable by remember { derivedStateOf { selectableChats(vm) } }
    val guard = remember { GuardFlow() }
    var ask by remember { mutableStateOf<AskState?>(null) }
    val confirmAsk = remember { ConfirmAsk { title, body, yes, no -> val d = CompletableDeferred<Boolean>(); ask = AskState(title, body, yes, no, d); try { d.await() } finally { ask = null } } }
    val motion = remember { ChatMotion.animated(FunktionSchalterA.an(ctx, FunktionSchalterA.ANIMATIONEN), animatorScale(ctx)) }
    val pickMore = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICTURES)) { uris -> scope.launch { ss.drafts.add(ctx, uris, "") {} } }
    LaunchedEffect(selectable.keys, flow.stage) { // a chat that ended or vanished while the choice is open leaves it; the chat of the share sheet is chosen as soon as it is there
        if (flow.stage == ShareRoute.Stage.PICK && flow.chosen.any { it !in selectable }) { flow.prune(selectable.keys); ss.touch() }
        if (flow.stage == ShareRoute.Stage.PICK && ss.applyPreset(selectable.keys)) ss.touch()
    }

    /** Looks at the texts like the chat does before it sends one (a key or a dangerous command asks first). Null: stopped, the screen says why. */
    suspend fun checked(texts: List<String>): List<String>? {
        val ref = flow.chosen.firstNotNullOfOrNull { selectable[it] } ?: return null
        val out = ArrayList<String>()
        for (t in texts) {
            var c = t
            if (c.isNotEmpty()) {
                val verdict = ChatSlots.sendGuard(ref, c, confirmAsk)
                if (verdict is GuardVerdict.Block) { ss.note = verdict.message; return null }
                c = guard.check(c) ?: return null
            }
            out.add(c)
        }
        ss.note = null
        return out
    }

    fun enter(stage: ShareRoute.Stage) {
        when (stage) {
            ShareRoute.Stage.PREVIEW -> scope.launch { ss.preparePictures() }
            ShareRoute.Stage.SEND -> ss.start(vm, selectable)
            else -> Unit
        }
    }

    LaunchedEffect(ss) { snapshotFlow { ss.drafts.items.map { it.uri } }.collect { ss.notePrepared() } }

    val next: () -> Unit = {
        if (!ss.busy) scope.launch {
            ss.busy = true
            try {
                flow.prune(selectable.keys)
                when (flow.stage) {
                    ShareRoute.Stage.PICK -> {}
                    ShareRoute.Stage.PREVIEW -> ss.captions = checked(ss.drafts.items.map { PictureRules.captionOf(it.text) }) ?: return@launch
                    ShareRoute.Stage.CONFIRM -> if (ShareRoute.textIsMessage(flow.chosen.size) && ss.shared.text != null) ss.text = checked(listOf(ss.shared.text.trim()))?.firstOrNull() ?: return@launch
                    ShareRoute.Stage.SEND -> return@launch
                }
                val to = flow.advance()
                ss.touch()
                if (to != null) enter(to)
            } finally { ss.busy = false; ss.touch() }
        }
    }
    val back: () -> Unit = { if (flow.back()) { ss.note = null; ss.touch() } else ShareInbox.finish() }
    // the preview: the way out with pictures still in it is a step back (they and their texts are kept); with none left (all taken out, or none could be read) they are gone for good
    val leavePreview: () -> Unit = { if (ss.drafts.items.isEmpty() && ss.drafts.busy == 0) { if (ss.dropPictures()) ShareInbox.finish() else ss.note = null } else back() }
    BackHandler(enabled = flow.stage != ShareRoute.Stage.PREVIEW) { if (flow.stage == ShareRoute.Stage.SEND) { if (!ss.running) ShareInbox.finish() } else back() }

    Surface(Modifier.fillMaxSize().swallowTouches(), color = MaterialTheme.colorScheme.background) {
        when (flow.stage) {
            ShareRoute.Stage.PICK -> ChatsScreen(
                vm, onHelp = {},
                pick = TargetPick(
                    if (flow.chosen.isEmpty()) stringResource(R.string.sf_pick_title) else stringResource(R.string.chats_selected, flow.chosen.size),
                    flow.chosen, { key, why -> ss.tap(key, why) }, back, next,
                    ss.shared.toApp?.let { toApp -> { toApp(); ShareInbox.finish() } },
                ),
            )
            ShareRoute.Stage.PREVIEW -> PicturePreview(
                ss.drafts, motion = motion, sending = ss.busy, note = ss.note,
                onAdd = { pickMore.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onSend = next, onCancel = leavePreview,
            )
            ShareRoute.Stage.CONFIRM -> ShareConfirm(vm, ss, selectable, back, next)
            ShareRoute.Stage.SEND -> ShareResult(vm, ss, { ss.start(vm, selectable) }, { ShareInbox.finish() }, { ss.cancelSending() }, { key, arrived -> ss.resolve(vm, key, arrived) })
        }
    }
    GuardDialogs(guard)
    ask?.let { c ->
        AlertDialog(
            onDismissRequest = { c.answer.complete(false) }, title = { Text(c.title) }, text = { Text(c.text) },
            confirmButton = { TextButton(onClick = { c.answer.complete(true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(c.yes) } },
            dismissButton = { TextButton(onClick = { c.answer.complete(false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(c.no) } },
        )
    }
}

/** The name of a chat as the list shows it. */
private fun chatTitle(vm: AppViewModel, ref: ChatRef): String = vm.instanceProfile(ref)?.name ?: ref.session

/** Other files and a text for several chats are shown and confirmed before they go (no editing for them). The pictures were seen in the preview. */
@Composable
private fun ShareConfirm(vm: AppViewModel, ss: ShareSession, selectable: Map<String, ChatRef>, onBack: () -> Unit, onSend: () -> Unit) {
    val flow = ss.flow
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenBar(stringResource(R.string.sf_confirm_title), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.sf_confirm_to, flow.chosen.joinToString(", ") { k -> selectable[k]?.let { chatTitle(vm, it) } ?: k.substringAfterLast('|') }), style = MaterialTheme.typography.titleMedium)
            if (ss.drafts.items.isNotEmpty()) {
                Text(pluralStringResource(R.plurals.sf_pictures, ss.drafts.items.size, ss.drafts.items.size), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.sf_confirm_pictures_done), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (ss.others.isNotEmpty()) {
                Text(pluralStringResource(R.plurals.e_share_files, ss.others.size, ss.others.size), style = MaterialTheme.typography.titleSmall)
                ss.otherNames.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (ShareRoute.textIsMessage(flow.chosen.size) && !ss.shared.text.isNullOrBlank()) {
                Text(stringResource(R.string.sf_confirm_text), style = MaterialTheme.typography.titleSmall)
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) { Text(ss.shared.text.trim(), Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodyMedium) }
            }
            ss.note?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
        Button(onClick = onSend, enabled = !ss.busy, modifier = Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 52.dp)) { Text(stringResource(R.string.e_share_send)) }
    }
}

/** The result while and after sending: one line per chat (waiting, sending, sent, or not sent with the reason); the failed ones can be sent again, and only what is missing goes. */
@Composable
private fun ShareResult(vm: AppViewModel, ss: ShareSession, onRetry: () -> Unit, onDone: () -> Unit, onCancel: () -> Unit, onResolve: (key: String, arrived: Boolean) -> Unit) {
    val d = ss.delivery
    val title = when { ss.running -> R.string.sf_result_sending; d?.allDone == true -> R.string.sf_result_done; else -> R.string.sf_result_partial }
    val current = if (ss.running) d?.next()?.first else null
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
        if (ss.running) {
            val t = vm.transfer
            LinearProgressIndicator(progress = { if (t != null && t.total > 0) t.done.toFloat() / t.total else 0f }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
            t?.let { Text(it.name, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        LazyColumn(Modifier.weight(1f).padding(top = 12.dp)) {
            items(d?.targets.orEmpty(), key = { it }) { key ->
                val ref = ss.refs[key]
                val state = d?.state(key) ?: Delivery.State.WAITING
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (ref != null) {
                        val prof = remember(vm.profileTick, ref) { vm.instanceProfile(ref) }
                        BotAvatar(prof?.name ?: ref.session, prof?.picture, ChatHub.chats[ref.serverId]?.state?.instances?.get(ref.session)?.tool.orEmpty(), 44)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(ref?.let { chatTitle(vm, it) } ?: key.substringAfterLast('|'), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when (state) {
                                Delivery.State.DONE -> stringResource(R.string.sf_state_done)
                                Delivery.State.FAILED -> stringResource(R.string.sf_state_failed, d?.reason(key).orEmpty())
                                Delivery.State.UNSURE -> stringResource(R.string.sf_state_unsure)
                                Delivery.State.WAITING -> stringResource(if (key == current) R.string.sf_state_sending else R.string.sf_state_waiting)
                            },
                            style = MaterialTheme.typography.bodyMedium, color = if (state == Delivery.State.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state == Delivery.State.UNSURE) Row { // the service cannot tell a repeat: the user decides, nothing goes twice by itself
                            TextButton(onClick = { onResolve(key, true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sf_arrived)) }
                            TextButton(onClick = { onResolve(key, false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sf_send_again)) }
                        }
                    }
                    if (state == Delivery.State.DONE) HcIcon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                    if (state == Delivery.State.FAILED || state == Delivery.State.UNSURE) HcIcon(Icons.Rounded.Warning, null, tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (ss.running) TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) }
        else {
            if (d != null && !d.allDone) Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.sf_retry_failed)) }
            TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.sf_done)) }
        }
    }
}
