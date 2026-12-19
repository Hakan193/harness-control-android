package io.harnesscontrol.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.core.ThemaWerte
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.harnesscontrol.app.R
import io.harnesscontrol.app.changes.DiffText
import io.harnesscontrol.app.changes.LineKind
import io.harnesscontrol.app.changes.Turn
import io.harnesscontrol.app.changes.TurnFile
import io.harnesscontrol.app.changes.chipTurn
import io.harnesscontrol.app.changes.gitMessage
import io.harnesscontrol.app.changes.lineKind
import io.harnesscontrol.app.changes.parseRoot
import io.harnesscontrol.app.changes.parseTurnDiff
import io.harnesscontrol.app.changes.parseTurnFiles
import io.harnesscontrol.app.changes.parseTurns
import io.harnesscontrol.app.changes.repoRootCommand
import io.harnesscontrol.app.changes.resetCommand
import io.harnesscontrol.app.changes.resetDone
import io.harnesscontrol.app.changes.turnDiffCommand
import io.harnesscontrol.app.changes.turnFilesCommand
import io.harnesscontrol.app.changes.turnRefSession
import io.harnesscontrol.app.changes.turnsCommand
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.RunState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the app knows about the turns of one chat: read over SSH from the refs the channel service writes (see TurnDiff.kt), kept while the process lives. Main thread only. */
class TurnEntry {
    var turns by mutableStateOf<List<Turn>>(emptyList())
    var root: String? = null
    private var have: String? = null
    private var want: String? = null
    private var running = false

    /**
     * Brings [turns] up to date for the situation [key] (instance state and number of entries). Runs in the process's own scope, not in the one of a screen element,
     * so scrolling or a new entry does not cancel it half way; asks again if the situation changed meanwhile; a failure is tried again with the next key.
     */
    fun refresh(key: String, ref: ChatRef, folder: String) {
        if (have == key) return
        want = key
        if (running) return
        running = true
        TurnStore.scope.launch {
            try {
                while (want != have) {
                    val k = want ?: break
                    val chat = ChatHub.chats[ref.serverId] ?: break
                    val svc = chat.sessionService()
                    val r = root ?: withContext(Dispatchers.IO) { svc.run(repoRootCommand(folder)) }?.let(::parseRoot) ?: break
                    val out = withContext(Dispatchers.IO) { svc.run(turnsCommand(r, ref.session)) } ?: break
                    root = r; turns = parseTurns(out); have = k
                }
            } finally { running = false }
        }
    }
}

object TurnStore {
    private val map = HashMap<ChatRef, TurnEntry>()
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    fun of(ref: ChatRef) = map.getOrPut(ref) { TurnEntry() }
}

/**
 * Under an answer of the assistant: "Changes (N files, +x −y)"; a tap opens the difference of that turn, from there the reset. Called for every entry of the chat, shows
 * something only under the last text of a turn that changed files. Reloads the list of turns when the instance is no longer working and something new happened.
 */
@Composable
fun TurnChangesSlot(ref: ChatRef, items: List<Item>, idx: Int, guest: Boolean, onQuote: ((String) -> Unit)? = null) {
    if (guest) return
    val chat = ChatHub.chats[ref.serverId] ?: return
    val inst = chat.state.instances[ref.session] ?: return
    val folder = inst.cwd ?: return
    val e = TurnStore.of(ref)
    val key = "${inst.state}:${items.size}"
    if (inst.state != RunState.WORKING) LaunchedEffect(key) { e.refresh(key, ref, folder) }
    val t = chipTurn(items, idx, e.turns) ?: return
    var open by remember(t.n) { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp).clockVeil()) {
        Text(if (t.files == 1) stringResource(R.string.t1b_chip_one, t.added, t.removed) else stringResource(R.string.t1b_chip, t.files, t.added, t.removed), style = MaterialTheme.typography.labelLarge)
    }
    if (open) TurnDiffDialog(ref, e.root ?: return, t, onQuote?.let { q -> { line: String -> open = false; q(line) } }) { open = false }
}

@Composable
private fun kindLabel(f: TurnFile) = stringResource(when (f.status) { 'A' -> R.string.changes_added; 'D' -> R.string.changes_deleted; 'M' -> R.string.changes_modified; else -> R.string.changes_other })

/** The difference of one turn, colored and scrollable, and "reset to the state before this answer" with a question first. */
@Composable
private fun TurnDiffDialog(ref: ChatRef, root: String, t: Turn, onQuote: ((String) -> Unit)?, onClose: () -> Unit) { // onQuote: a tap on a line of code hands it over as a quote
    val chat = ChatHub.chats[ref.serverId]
    var diff by remember { mutableStateOf<DiffText?>(null) }
    var files by remember { mutableStateOf<List<TurnFile>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    var removeNew by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var noteIsError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(t.n) {
        val svc = chat?.sessionService()
        val d = withContext(Dispatchers.IO) { svc?.run(turnDiffCommand(root, ref.session, t.n)) }
        val f = withContext(Dispatchers.IO) { svc?.run(turnFilesCommand(root, ref.session, t.n)) }
        if (d == null || f == null) failed = true else { diff = parseTurnDiff(d); files = parseTurnFiles(f) }
    }
    val add = LocalOk.current; val remove = MaterialTheme.colorScheme.error; val hunk = MaterialTheme.colorScheme.tertiary; val meta = MaterialTheme.colorScheme.onSurfaceVariant
    val back = files.orEmpty().filter { !it.isNew }; val fresh = files.orEmpty().filter { it.isNew }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = ThemaWerte.RAND_BLOCK.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.t1b_title), style = MaterialTheme.typography.titleMedium)
                        Text(if (t.files == 1) stringResource(R.string.t1b_chip_one, t.added, t.removed) else stringResource(R.string.t1b_chip, t.files, t.added, t.removed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) }
                }
                when {
                    failed -> Text(stringResource(R.string.t1b_unreadable), color = MaterialTheme.colorScheme.error)
                    diff == null -> Text(stringResource(R.string.t1b_loading))
                    else -> {
                        val d = diff!!
                        val lines = remember(d) { d.text.lines() }
                        SelectionContainer(Modifier.weight(1f)) {
                            LazyColumn(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                itemsIndexed(lines) { at, l ->
                                    val c = when (lineKind(l)) { LineKind.ADD -> add; LineKind.REMOVE -> remove; LineKind.HUNK -> hunk; LineKind.META -> meta; LineKind.CONTEXT -> androidx.compose.ui.graphics.Color.Unspecified }
                                    val quote = if (onQuote != null) DiffQuote.quote(lines, at) else null
                                    Text(l, if (quote != null) Modifier.clickable { onQuote?.invoke(quote) } else Modifier, color = c, fontFamily = HcMono, fontSize = 11.sp, softWrap = false)
                                }
                                if (d.truncated) item { Text(stringResource(R.string.changes_truncated), style = MaterialTheme.typography.labelSmall, color = meta) }
                            }
                        }
                    }
                }
                note?.let { Text(it, color = if (noteIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }
                Button(
                    onClick = { removeNew = false; ask = true }, enabled = files?.isNotEmpty() == true && !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                    modifier = Modifier.fillMaxWidth().heightIn(min = ThemaWerte.KNOPF_HOEHE.dp).padding(bottom = 6.dp),
                ) { Text(stringResource(R.string.t1b_reset)) }
            }
        }
    }
    if (ask) {
        AlertDialog(
            onDismissRequest = { ask = false },
            title = { Text(stringResource(R.string.t1b_reset_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (back.isEmpty()) Text(stringResource(R.string.t1b_reset_only_new))
                    else {
                        Text(stringResource(R.string.t1b_reset_text))
                        FileLines(back)
                        Text(stringResource(R.string.t1b_reset_safe, turnRefSession(ref.session), t.n), style = MaterialTheme.typography.bodySmall)
                    }
                    if (fresh.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = removeNew, onCheckedChange = { removeNew = it })
                            Text(stringResource(R.string.t1b_reset_new, fresh.size), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        }
                        FileLines(fresh)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        ask = false; busy = true; note = null
                        val cmd = resetCommand(root, ref.session, t.n, files.orEmpty(), removeNew)
                        scope.launch {
                            val out = if (cmd == null) null else withContext(Dispatchers.IO) { chat?.sessionService()?.run(cmd) }.orEmpty()
                            val ok = out != null && resetDone(out)
                            noteIsError = !ok
                            note = if (ok) ctx.getString(R.string.t1b_reset_done) else ctx.getString(R.string.t1b_reset_failed, out?.let(::gitMessage).orEmpty())
                            busy = false
                        }
                    },
                    enabled = back.isNotEmpty() || removeNew,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.t1b_reset_yes)) }
            },
            dismissButton = { TextButton(onClick = { ask = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun FileLines(fs: List<TurnFile>) {
    for (f in fs.take(20)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(kindLabel(f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(f.path, style = MaterialTheme.typography.bodySmall, fontFamily = HcMono, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (fs.size > 20) Text("+${fs.size - 20}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
