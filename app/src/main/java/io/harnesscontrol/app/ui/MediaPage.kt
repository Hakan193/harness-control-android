package io.harnesscontrol.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.ThemaWerte
import io.harnesscontrol.app.chat.Attachment
import io.harnesscontrol.app.chat.ExtCount
import io.harnesscontrol.app.chat.FileFetch
import io.harnesscontrol.app.chat.FileKind
import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.LinkEntry
import io.harnesscontrol.app.chat.MediaData
import io.harnesscontrol.app.chat.MediaIndex
import io.harnesscontrol.app.chat.MediaItem
import io.harnesscontrol.app.chat.MediaTab
import io.harnesscontrol.app.chat.MediaView
import io.harnesscontrol.app.chat.MediaViewRules
import io.harnesscontrol.app.chat.MediaViewStore
import io.harnesscontrol.app.chat.MonthGroup
import io.harnesscontrol.app.chat.NO_EXT
import io.harnesscontrol.app.chat.PlaceKeeper
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.commonMime
import io.harnesscontrol.app.chat.durationText
import io.harnesscontrol.app.chat.fileKind
import io.harnesscontrol.app.chat.mediaDate
import io.harnesscontrol.app.chat.monthLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.time.YearMonth
import java.util.Locale

/**
 * 0.9.5 package "Medien" (pictures and files could not be seen together in one place): one page per chat with the tabs Bilder, Videos, Dateien and Links. Pictures, videos and files can be shown as big tiles (2 side by side),
 * small tiles (4 or more) or a list (Nachtrag 01:08); the choice is kept per tab ([views]). Files can be filtered by their ending and searched by name (01:10); the filter is for this visit only.
 * It is drawn over the chat and made from [items], the whole history of the chat on the phone (decrypted in memory by the chat anyway; no copy of it is made here); the work is done off the main thread.
 * [fetch] gets the file of a picture or file (from the phone, else from the service) and says whether it is gone; [probe] asks the service whether it still has a file; [localFile] is the file if it is on the phone already
 * (previews of PDFs and videos use only these, nothing is fetched for them); [who] names the sender (null = you).
 * Colours and shapes come from the theme only. Long press selects (share, save to a folder); "Im Chat zeigen" ([onShow]) takes the chat to the message. The same in every view.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaPage(
    title: String,
    items: List<Item>,
    start: MediaTab,
    online: Boolean,
    who: (Sender, String?) -> String?,
    views: MediaViewStore,
    fetch: suspend (Attachment) -> FileFetch,
    probe: suspend (Attachment) -> Boolean?,
    localFile: (Attachment) -> File?,
    onOpenFile: (Attachment) -> Unit,
    onShow: (String) -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0]
    val data by produceState<MediaData?>(null, items) { value = withContext(Dispatchers.Default) { MediaIndex.of(items) } }
    var tab by remember { mutableStateOf(start) }
    val viewOf = remember { mutableStateMapOf<MediaTab, MediaView>().also { m -> MediaTab.entries.forEach { m[it] = views.get(it) } } }
    var extSel by remember { mutableStateOf<Set<String>>(emptySet()) } // the endings chosen in the file filter: for this visit only, never kept
    val picked = remember { mutableStateListOf<String>() }
    val gone = remember { mutableStateMapOf<String, Boolean>() } // file id -> the service has dropped it
    val gridImages = rememberLazyGridState(); val gridVideos = rememberLazyGridState(); val gridFiles = rememberLazyGridState()
    var viewerAt by remember { mutableStateOf<Int?>(null) }
    var viewMenu by remember { mutableStateOf(false) }
    var pendingLink by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var toSave by remember { mutableStateOf<List<Pair<MediaItem, File>>>(emptyList()) }
    LaunchedEffect(note) { if (note != null) { delay(4000); note = null } }
    LaunchedEffect(tab) { picked.clear() }
    BackHandler(true) { onClose() }
    BackHandler(picked.isNotEmpty()) { picked.clear() }
    BackHandler(viewerAt != null) { viewerAt = null }
    BackHandler(viewMenu) { viewMenu = false }
    val you = stringResource(R.string.media_you)
    val whoText: (Sender, String?) -> String = { s, id -> who(s, id) ?: you }

    suspend fun fetchPicked(d: MediaData): Pair<List<Pair<MediaItem, File>>, Int> {
        val ok = ArrayList<Pair<MediaItem, File>>(); var missing = 0
        for (m in (d.images + d.videos + d.files).filter { it.itemId in picked }) {
            val r = fetch(m.att)
            if (r is FileFetch.Ok) ok += m to r.file else { missing++; if (r === FileFetch.Gone) m.att.fileId?.let { gone[it] = true } }
        }
        return ok to missing
    }
    fun share(d: MediaData) = scope.launch {
        busy = true; val (ok, missing) = fetchPicked(d); busy = false
        if (missing > 0) note = ctx.getString(R.string.media_some_missing, missing)
        if (ok.isNotEmpty()) runCatching { shareMany(ctx, ok.map { it.second }, ok.map { it.first.att.mime }) }
    }
    val saveTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val list = toSave; toSave = emptyList()
        if (tree != null && list.isNotEmpty()) scope.launch {
            busy = true
            val n = withContext(Dispatchers.IO) { saveInto(ctx, tree, list.map { it.second to it.first.att }) }
            busy = false
            note = if (n == 0) ctx.getString(R.string.media_save_failed) else ctx.getString(R.string.media_saved, n)
            if (n > 0) picked.clear()
        }
    }
    fun save(d: MediaData) = scope.launch {
        busy = true; val (ok, missing) = fetchPicked(d); busy = false
        if (missing > 0) note = ctx.getString(R.string.media_some_missing, missing)
        if (ok.isNotEmpty()) { toSave = ok; saveTree.launch(null) }
    }

    val pickView: (MediaView) -> Unit = { v -> viewOf[tab] = v; views.set(tab, v) }
    Box(Modifier.fillMaxSize()) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                val d = data
                val viewSwitch: @Composable () -> Unit = { if (tab != MediaTab.LINKS) HcIconButton(viewIcon(viewOf.getValue(tab)), stringResource(R.string.media_view_button), { viewMenu = true }, tint = Hc.text2) }
                if (picked.isEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) { // the kicker line of the look "Ruhe": the chat in capitals, then the big serif title
                        HcIconButton(BackIcon, stringResource(R.string.back), onClose, tint = Hc.text2)
                        Text(title.uppercase(locale), Modifier.weight(1f).padding(end = 12.dp), style = kickerStyle(), color = Hc.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        viewSwitch()
                    }
                    Text(stringResource(R.string.media_title), Modifier.padding(horizontal = ThemaWerte.RAND_SEITE.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge, maxLines = 1)
                } else Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    HcIconButton(Icons.Rounded.Close, stringResource(R.string.media_select_clear), { picked.clear() })
                    Text(stringResource(R.string.media_selected, picked.size), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (picked.size == 1) HcIconButton(Icons.Rounded.ChatBubbleOutline, stringResource(R.string.media_show_in_chat), { onShow(picked[0]) })
                    if (d != null) {
                        HcIconButton(Icons.Rounded.Share, stringResource(R.string.media_share), { share(d) }, enabled = !busy)
                        HcIconButton(Icons.Rounded.Download, stringResource(R.string.media_save), { save(d) }, enabled = !busy)
                    }
                    viewSwitch() // the view can be changed with something selected; the selection stays
                }
                MediaTabs(tab, listOf(d?.images?.size ?: 0, d?.videos?.size ?: 0, d?.files?.size ?: 0, d?.links?.size ?: 0)) { tab = it }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                note?.let { Text(it, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (d == null) Loading() else {
                        val imageAt = remember(d) { d.images.withIndex().associate { it.value.itemId to it.index } }
                        val env = MediaEnv(online, picked, gone, fetch, probe, localFile, locale, whoText, imageAt, { viewerAt = it }, onOpenFile, onShow) { id -> if (id in picked) picked.remove(id) else picked.add(id) }
                        val v = viewOf.getValue(tab); val headers = v != MediaView.BIG // big tiles carry the day under each picture, the others are sorted under month headers
                        when (tab) {
                            MediaTab.IMAGES -> if (d.images.isEmpty()) Empty(R.string.media_empty_images) else MediaGrid(remember(d, headers) { cellsOf(d.months, headers) }, tab, v, env, gridImages)
                            MediaTab.VIDEOS -> if (d.videos.isEmpty()) Empty(R.string.media_empty_videos) else MediaGrid(remember(d, headers) { cellsOf(d.videoMonths, headers) }, tab, v, env, gridVideos)
                            MediaTab.FILES -> FilesTab(d, extSel, { extSel = it }, v, env, gridFiles)
                            MediaTab.LINKS -> LinksTab(d.links, online, locale, whoText, { pendingLink = it }, onShow)
                        }
                    }
                }
            }
        }
        data?.let { d -> viewerAt?.let { i -> ImageViewer(d.images.map { it.att }, i, { a -> (fetch(a) as? FileFetch.Ok)?.file }) { viewerAt = null } } }
        ViewMenu(viewMenu, viewOf.getValue(tab), viewIcon(viewOf.getValue(tab)), { viewMenu = false }) { v -> viewMenu = false; pickView(v) }
    }
    pendingLink?.let { LinkConfirmDialog(it) { pendingLink = null } }
}

/** Everything the cells of the grid need, so that the many functions below do not each take a dozen parameters. */
private class MediaEnv(
    val online: Boolean, val picked: List<String>, val gone: MutableMap<String, Boolean>,
    val fetch: suspend (Attachment) -> FileFetch, val probe: suspend (Attachment) -> Boolean?, val localFile: (Attachment) -> File?,
    val locale: Locale, val who: (Sender, String?) -> String, val imageAt: Map<String, Int>,
    val onOpenImage: (Int) -> Unit, val onOpenFile: (Attachment) -> Unit, val onShow: (String) -> Unit, val onToggle: (String) -> Unit,
)

/** The small capital line of the look "Ruhe" (kicker): chat name above the title, the month headers. */
@Composable
private fun kickerStyle() = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = TextUnit(ThemaWerte.KICKER_LAUFWEITE_EM, TextUnitType.Em))

/** "Bilder 64": the number in the second grade of text, the word in the colour of the state of the tab. */
private fun withCount(text: String, n: Int, word: Color, count: Color): AnnotatedString {
    val at = text.lastIndexOf(n.toString())
    return buildAnnotatedString {
        append(text)
        if (at > 0) addStyle(SpanStyle(color = word), 0, at)
        if (at >= 0) addStyle(SpanStyle(color = count), at, text.length)
    }
}

/**
 * The four tabs of the look "Ruhe": 48 dp high, the active one in the main colour with a 2 dp gold line under it and its number in the second grade, the others in the third; side margin 24, spread over the width without a gap of fixed size.
 * When the labels are wider (big system font) the row scrolls sideways and nothing is cut.
 */
@Composable
private fun MediaTabs(tab: MediaTab, counts: List<Int>, onPick: (MediaTab) -> Unit) {
    val edge = ThemaWerte.RAND_SEITE.dp
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = edge).widthIn(min = maxWidth - edge * 2), horizontalArrangement = Arrangement.SpaceBetween) {
            MediaTab.entries.forEachIndexed { i, t ->
                val on = t == tab
                val label = when (t) {
                    MediaTab.IMAGES -> stringResource(R.string.media_tab_images, counts[i])
                    MediaTab.VIDEOS -> stringResource(R.string.media_tab_videos, counts[i])
                    MediaTab.FILES -> stringResource(R.string.media_tab_files, counts[i])
                    MediaTab.LINKS -> stringResource(R.string.media_tab_links, counts[i])
                }
                val gold = Hc.gold
                Box(
                    Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).selectable(selected = on, onClick = { onPick(t) }, role = Role.Tab).drawBehind {
                        if (on) drawRect(gold, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx()))
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        withCount(label, counts[i], if (on) MaterialTheme.colorScheme.onSurface else Hc.text3, if (on) Hc.text2 else Hc.text3),
                        style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = edge))
}

private fun viewIcon(v: MediaView) = when (v) { MediaView.BIG -> Icons.Rounded.GridView; MediaView.SMALL -> Icons.Rounded.Apps; MediaView.LIST -> Icons.AutoMirrored.Rounded.ViewList }

private fun viewLabel(v: MediaView) = when (v) { MediaView.BIG -> R.string.media_view_big; MediaView.SMALL -> R.string.media_view_small; MediaView.LIST -> R.string.media_view_list }

/**
 * The menu at the button of the view: everything behind it is darkened by 55 %, the button stays bright on a round plate, the menu is 260 dp wide, top edge 56 dp below the status bar, 12 from the right;
 * the three views as rows of 52 dp, the one in use on the raised plate with a gold tick and marked as selected for the screen reader. A tap on a row chooses and closes, a tap outside closes. In and out as fast as the other menus (160 / 120 ms).
 */
@Composable
private fun ViewMenu(open: Boolean, current: MediaView, buttonIcon: ImageVector, onClose: () -> Unit, onPick: (MediaView) -> Unit) {
    val moves = rememberBewegung()
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(open, enter = fadeIn(tween(if (moves) ThemaWerte.MENUE_EIN_MS else 0)), exit = fadeOut(tween(if (moves) ThemaWerte.MENUE_AUS_MS else 0))) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = ThemaWerte.MEDIA_MENUE_ABDUNKELN)).pointerInput(Unit) { detectTapGestures { onClose() } })
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Surface(
                        Modifier.align(Alignment.TopEnd).padding(top = 56.dp, end = 12.dp).width(260.dp), shape = RoundedCornerShape(ThemaWerte.ECKE_MENUE.dp),
                        color = Hc.field, border = BorderStroke(ThemaWerte.HAARLINIE_DP.dp, Hc.line),
                    ) {
                        Column(Modifier.padding(8.dp)) {
                            Text(stringResource(R.string.media_view_header).uppercase(), Modifier.padding(start = 10.dp, top = 12.dp, bottom = 6.dp), style = kickerStyle(), color = Hc.text3)
                            MediaView.entries.forEach { v ->
                                val on = v == current
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_MENUEZEILE.dp)).background(if (on) Hc.ownBubble else Color.Transparent)
                                        .selectable(selected = on, role = Role.RadioButton, onClick = { onPick(v) }).padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    HcIcon(viewIcon(v), null, tint = Hc.text2, size = 22.dp)
                                    Text(stringResource(viewLabel(v)), Modifier.weight(1f).padding(start = 14.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = if (on) FontWeight.SemiBold else null)
                                    if (on) HcIcon(Icons.Rounded.Check, null, tint = Hc.gold, size = 22.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (open) Box(Modifier.fillMaxSize().safeDrawingPadding()) { // the button of the view stays above the darkening, on its round plate
            Box(Modifier.align(Alignment.TopEnd).padding(top = 2.dp).size(48.dp).clip(CircleShape).background(Hc.field)) {
                HcIconButton(buttonIcon, stringResource(R.string.media_view_button), onClose, tint = Hc.text2)
            }
        }
    }
}

@Composable
private fun Loading() {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Text(stringResource(R.string.media_loading), Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Empty(text: Int) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------------- the grid (tiles and list)

private sealed interface Cell { val key: String }
private class MonthCell(val month: YearMonth?, override val key: String) : Cell
private class ItemCell(val m: MediaItem) : Cell { override val key: String get() = m.itemId }

/** The cells of a tab: with the month headers (small tiles, list) or without (big tiles: the day stands under each picture). */
private fun cellsOf(groups: List<MonthGroup>, headers: Boolean): List<Cell> =
    if (headers) groups.flatMapIndexed { gi, g -> listOf<Cell>(MonthCell(g.month, "month$gi")) + g.images.map { ItemCell(it) } } else groups.flatMap { g -> g.images.map { ItemCell(it) } }

/** The air around the tiles: 16 dp at the sides, big tiles 8 across and 12 down (12 above the first), small ones 6; the list runs edge to edge, its rows keep the margin of 24 themselves. */
/** Height of a month header with its air (14 above, 18 line, 8 below): what the header that stays on top covers. */
private const val STICKY_MONTH_DP = 40

private class GridGaps(val side: Dp, val across: Dp, val down: Dp, val top: Dp)

private fun gapsOf(v: MediaView) = when (v) {
    MediaView.BIG -> GridGaps(16.dp, 8.dp, 12.dp, 12.dp)
    MediaView.SMALL -> GridGaps(16.dp, 6.dp, 6.dp, 0.dp)
    MediaView.LIST -> GridGaps(0.dp, 0.dp, 0.dp, 0.dp)
}

private fun tileShape(v: MediaView) = RoundedCornerShape((if (v == MediaView.SMALL) ThemaWerte.ECKE_KACHEL_KLEIN else ThemaWerte.ECKE_KACHEL_GROSS).dp)

/**
 * One grid for all three views: the list is a grid of one column. A month header takes a whole line and stays on top while its month is scrolled ([StickyMonth]).
 * When the number of columns changes (another view, a turn of the phone) the entry that stood at the top stays at the top ([PlaceKeeper]).
 */
@Composable
private fun MediaGrid(cells: List<Cell>, tab: MediaTab, view: MediaView, env: MediaEnv, state: LazyGridState) {
    val keys = remember(cells) { cells.map { it.key } }
    val headers = remember(cells) { cells.map { it is MonthCell } }
    val anchors = remember(cells) { MediaViewRules.anchorKeys(keys, headers) }
    val keeper = remember { PlaceKeeper() }
    val g = gapsOf(view)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cols = MediaViewRules.columns(view, maxWidth.value.toInt())
        keeper.columns(cols)
        LaunchedEffect(state, anchors) { snapshotFlow { state.firstVisibleItemIndex }.collect { keeper.seen(it, anchors) } }
        val stickyPx = with(LocalDensity.current) { STICKY_MONTH_DP.dp.roundToPx() }
        LaunchedEffect(cols) { // an entry (not a header) is put below the header that stays on top, else the header would cover it
            if (keeper.settling) { keeper.restoreIndex(anchors)?.let { state.scrollToItem(it, if (headers[it]) 0 else -stickyPx) }; withFrameNanos { }; keeper.done() }
        }
        LazyVerticalGrid(
            GridCells.Fixed(cols), Modifier.fillMaxSize(), state, contentPadding = PaddingValues(start = g.side, end = g.side, top = g.top, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(g.down), horizontalArrangement = Arrangement.spacedBy(g.across),
        ) {
            items(cells, key = { it.key }, span = { c -> if (c is ItemCell && view != MediaView.LIST) GridItemSpan(1) else GridItemSpan(maxLineSpan) }) { c ->
                when (c) {
                    is MonthCell -> MonthLabel(c.month, env.locale, ThemaWerte.RAND_SEITE.dp - g.side, maxOf(0.dp, 8.dp - g.down), Modifier.semantics { heading() })
                    is ItemCell -> if (tab == MediaTab.IMAGES) ImageCell(c.m, view, env, c.key == keys.last()) else FileCell(c.m, tab == MediaTab.VIDEOS, view, env, c.key == keys.last())
                }
            }
        }
        if (true in headers) StickyMonth(cells, headers, state, env.locale)
    }
}

/** A month header: the month in capitals in the third grade (14 dp above, 8 below with the gap of the grid counted in). */
@Composable
private fun MonthLabel(m: YearMonth?, locale: Locale, start: Dp, bottom: Dp, modifier: Modifier = Modifier) {
    Text(
        (if (m == null) stringResource(R.string.media_no_date) else monthLabel(m, locale)).uppercase(locale),
        modifier.fillMaxWidth().padding(start = start, top = 14.dp, bottom = bottom), style = kickerStyle(), color = Hc.text3, maxLines = 1,
    )
}

/**
 * The header of the month that is at the top of the grid, drawn over it (a grid has no sticky headers of its own). Which one it is changes only when a new header reaches the top, so scrolling does not recompose anything here between two headers;
 * it has the exact place of the header in the grid, so at the start the two lie on each other, and it has no semantics (the header in the grid is the one the screen reader reads).
 */
@Composable
private fun StickyMonth(cells: List<Cell>, headers: List<Boolean>, state: LazyGridState, locale: Locale) {
    val at by remember(cells) {
        derivedStateOf { MediaViewRules.stickyHeader(headers, state.layoutInfo.visibleItemsInfo.lastOrNull { it.offset.y <= 0 }?.index ?: state.firstVisibleItemIndex) }
    }
    (at?.let { cells[it] } as? MonthCell)?.let { c ->
        MonthLabel(c.month, locale, ThemaWerte.RAND_SEITE.dp, 8.dp, Modifier.background(MaterialTheme.colorScheme.background).clearAndSetSemantics { })
    }
}

/** What every cell does the same in every view: a tap opens (or, while something is selected, selects), a long press selects. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Frame(m: MediaItem, env: MediaEnv, modifier: Modifier, desc: String?, canOpen: Boolean, onOpen: () -> Unit, content: @Composable BoxScope.(Boolean) -> Unit) {
    val on = m.itemId in env.picked
    Box(
        modifier.combinedClickable(onClick = { if (env.picked.isNotEmpty()) env.onToggle(m.itemId) else if (canOpen) onOpen() }, onLongClick = { env.onToggle(m.itemId) })
            .semantics { if (desc != null) contentDescription = desc; this.selected = on },
    ) { content(on) }
}

@Composable
private fun BoxScope.SelectMark() {
    Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.primary.copy(alpha = ThemaWerte.MEDIA_AUSWAHL_SCHLEIER)))
    Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
        HcIcon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, size = ICON_SMALL)
    }
}

/** A line of the list view: the preview, the name with the day at its right, below it the sender and the size; a hairline from the text edge to 24 dp from the right unless it is the last line; and the button "Im Chat zeigen". */
@Composable
private fun ListRow(m: MediaItem, env: MediaEnv, on: Boolean, isGone: Boolean, name: String, date: String, sub: String, last: Boolean, thumb: @Composable BoxScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 76.dp).background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = ThemaWerte.MEDIA_ZEILE_GEWAEHLT) else Color.Transparent).padding(start = ThemaWerte.RAND_SEITE.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(52.dp), contentAlignment = Alignment.Center, content = thumb)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, lineHeight = 24.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (date.isNotEmpty()) Text(date, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = Hc.text3, maxLines = 1, softWrap = false)
                }
                Text(sub, style = MaterialTheme.typography.bodyMedium, color = Hc.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (isGone) Text(stringResource(R.string.media_gone), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            }
            HcIconButton(Icons.Rounded.ChatBubbleOutline, stringResource(R.string.media_show_in_chat), { env.onShow(m.itemId) }, tint = Hc.text2)
        }
        if (!last) Box(Modifier.fillMaxWidth().padding(start = 90.dp, end = ThemaWerte.RAND_SEITE.dp).height(ThemaWerte.HAARLINIE_DP.dp).background(Hc.line))
    }
}

private fun subOf(parts: List<String>) = parts.filter { it.isNotEmpty() }.joinToString(" \u00b7 ")

/** "Name · day" under a big tile: one line, the name gives way (ellipsis), the day does not. */
@Composable
private fun TileCaption(name: String, date: String) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, color = Hc.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (date.isNotEmpty()) Text(" \u00b7 $date", style = MaterialTheme.typography.bodySmall, color = Hc.text2, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ImageCell(m: MediaItem, view: MediaView, env: MediaEnv, last: Boolean) {
    val att = m.att; val isGone = env.gone[att.fileId.orEmpty()] == true
    val date = mediaDate(m.ts, locale = env.locale)
    val open = { env.onImageAt(m) }
    val ground = MaterialTheme.colorScheme.onSurface.copy(alpha = ThemaWerte.MEDIA_KACHEL_GRUND)
    if (view == MediaView.LIST) {
        val sub = subOf(listOf(env.who(m.sender, m.senderId), sizeText(att.size)))
        Frame(m, env, Modifier.fillMaxWidth(), null, true, open) { on -> ListRow(m, env, on, isGone, att.name, date, sub, last) { Box(Modifier.size(52.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_VORSCHAU.dp)).background(ground)) { TileImage(att, env, isGone) } } }
    } else {
        val desc = stringResource(R.string.media_image_desc, att.name, date) + if (isGone) ". " + stringResource(R.string.media_gone) else ""
        if (view == MediaView.SMALL) Frame(m, env, Modifier.aspectRatio(1f).clip(tileShape(view)).background(ground), desc, true, open) { on -> TileImage(att, env, isGone); if (on) SelectMark() }
        else Frame(m, env, Modifier.fillMaxWidth(), desc, true, open) { on ->
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(tileShape(view)).background(ground)) { TileImage(att, env, isGone); if (on) SelectMark() }
                TileCaption(att.name, date)
            }
        }
    }
}

private fun MediaEnv.onImageAt(m: MediaItem) = onOpenImage(imageAt.getValue(m.itemId))

/** The small picture of a tile: from the memory of the grid, else fetched (three at a time) and read small. A file the service has dropped says so; no answer shows the plain plate (it is tried again when the connection returns). */
@Composable
private fun TileImage(att: Attachment, env: MediaEnv, isGone: Boolean) {
    val id = att.fileId
    var bmp by remember(id) { mutableStateOf(id?.let { MediaThumbs.cached(it) }) }
    var failed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, env.online) {
        if (id == null || bmp != null || isGone) return@LaunchedEffect
        failed = false
        MediaThumbs.gate.withPermit {
            when (val r = env.fetch(att)) {
                is FileFetch.Ok -> { val b = withContext(Dispatchers.IO) { MediaThumbs.decode(r.file) }; if (b != null) { MediaThumbs.put(id, b); bmp = b } else failed = true }
                FileFetch.Gone -> env.gone[id] = true
                FileFetch.Offline -> failed = true
            }
            Unit
        }
    }
    val b = bmp
    when {
        b != null -> Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        isGone -> Column(Modifier.fillMaxSize().padding(4.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            HcIcon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.media_gone), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { HcIcon(Icons.Rounded.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        else -> Unit
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------------- files and videos

@Composable
private fun kindText(k: FileKind): String = stringResource(
    when (k) {
        FileKind.PDF -> R.string.media_kind_pdf
        FileKind.DOCUMENT -> R.string.media_kind_document
        FileKind.SHEET -> R.string.media_kind_sheet
        FileKind.SLIDES -> R.string.media_kind_slides
        FileKind.ARCHIVE -> R.string.media_kind_archive
        FileKind.AUDIO -> R.string.media_kind_audio
        FileKind.VIDEO -> R.string.media_kind_video
        FileKind.CODE -> R.string.media_kind_code
        FileKind.TEXT -> R.string.media_kind_text
        FileKind.APK -> R.string.media_kind_app
        FileKind.OTHER -> R.string.media_kind_other
    },
)

/** Asks the service about a file the phone does not have (three at a time), so that a dropped file says so. */
@Composable
private fun ProbeEffect(att: Attachment, id: String, env: MediaEnv) {
    LaunchedEffect(id, env.online) {
        if (!env.online || id.isEmpty() || env.gone[id] != null) return@LaunchedEffect
        if (withContext(Dispatchers.IO) { env.localFile(att) } != null) return@LaunchedEffect
        MediaThumbs.gate.withPermit { if (env.probe(att) == false) env.gone[id] = true }
    }
}

/** A file or a video as a tile or as a line of the list. Videos are tiles of 16:10 with the still picture, the sign and the length; files are tiles with preview or sign, name in two lines and size. */
@Composable
private fun FileCell(m: MediaItem, video: Boolean, view: MediaView, env: MediaEnv, last: Boolean) {
    val att = m.att; val id = att.fileId.orEmpty(); val isGone = env.gone[id] == true
    ProbeEffect(att, id, env)
    val kind = if (video) FileKind.VIDEO else fileKind(att.name, att.mime)
    val date = mediaDate(m.ts, locale = env.locale)
    val open = { env.onOpenFile(att) }
    val ground = MaterialTheme.colorScheme.onSurface.copy(alpha = ThemaWerte.MEDIA_KACHEL_GRUND)
    when {
        view == MediaView.LIST -> {
            val sub = subOf(listOf(env.who(m.sender, m.senderId), if (video) "" else kindText(kind), sizeText(att.size)))
            Frame(m, env, Modifier.fillMaxWidth(), null, !isGone, open) { on -> ListRow(m, env, on, isGone, att.name, date, sub, last) { FilePreview(att, kind, video, isGone, env, row = true, big = false) } }
        }
        video -> Frame(m, env, Modifier.fillMaxWidth(), null, !isGone, open) { on ->
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(1.6f).clip(tileShape(view)).background(ground)) { FilePreview(att, kind, true, isGone, env, row = false, big = view == MediaView.BIG); if (on) SelectMark() }
                if (view == MediaView.BIG) TileCaption(att.name, date)
                else Text(att.name, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Hc.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        else -> Frame(m, env, Modifier.aspectRatio(0.8f).clip(tileShape(view)).background(ground), null, !isGone, open) { on ->
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { FilePreview(att, kind, false, isGone, env, row = false, big = true) }
                Text(att.name, Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(sizeText(att.size), Modifier.padding(start = 6.dp, end = 6.dp, bottom = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (on) SelectMark()
        }
    }
}

/**
 * The preview of a file: the first page of a PDF or the first frame of a video, but only from a file that is on the phone already (nothing is fetched for it); one at a time in the background ([MediaPreviews]).
 * Everything else, a broken or protected file, a file not loaded yet, a dropped one, shows its sign: the kind of file. [row]: in the list (a PDF as a sheet of 44 x 58, everything else on a square of 52); [big]: the sign of a video and its length on the still picture.
 */
@Composable
private fun FilePreview(att: Attachment, kind: FileKind, video: Boolean, isGone: Boolean, env: MediaEnv, row: Boolean, big: Boolean) {
    val id = att.fileId
    val wants = video || kind == FileKind.PDF
    var pv by remember(id) { mutableStateOf(if (wants && id != null) MediaPreviews.cached(id) else null) }
    LaunchedEffect(id) {
        if (!wants || id == null || pv != null || MediaPreviews.isBroken(id)) return@LaunchedEffect
        val f = withContext(Dispatchers.IO) { env.localFile(att) } ?: return@LaunchedEffect
        pv = if (video) MediaPreviews.video(id, f) else MediaPreviews.pdf(id, f)
    }
    val p = pv
    val sign = if (isGone) Icons.Rounded.CloudOff else if (video) Icons.Rounded.PlayArrow else Icons.Rounded.InsertDriveFile
    when {
        p != null && row && !video -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Image(p.bitmap.asImageBitmap(), null, Modifier.size(44.dp, 58.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_PDF_SEITE.dp)), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        }
        p != null && row -> Image(p.bitmap.asImageBitmap(), null, Modifier.size(52.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_VORSCHAU.dp)), contentScale = ContentScale.Crop)
        p != null -> Box(Modifier.fillMaxSize()) {
            Image(p.bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            if (video) Box(Modifier.align(Alignment.Center).size(if (big) 44.dp else 32.dp).background(MaterialTheme.colorScheme.background, CircleShape), contentAlignment = Alignment.Center) { HcIcon(Icons.Rounded.PlayArrow, null, size = 20.dp) } // the sign of a video on its still picture
            if (video && big && p.durationMs > 0) Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).heightIn(min = 24.dp).background(MaterialTheme.colorScheme.background, CircleShape).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(durationText(p.durationMs), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            }
        }
        row -> Box(Modifier.size(52.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_VORSCHAU.dp)).background(Hc.field), contentAlignment = Alignment.Center) { HcIcon(sign, null, tint = Hc.text2) }
        else -> Column(Modifier.fillMaxSize().padding(4.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            HcIcon(sign, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!video || big) Text(if (isGone) stringResource(R.string.media_gone) else kindText(kind), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The files: search by name and the filter by ending work together; the filter is for this visit only. */
@Composable
private fun FilesTab(d: MediaData, selected: Set<String>, onSelected: (Set<String>) -> Unit, view: MediaView, env: MediaEnv, state: LazyGridState) {
    val files = d.files
    if (files.isEmpty()) { Empty(R.string.media_empty_files); return }
    var query by remember { mutableStateOf("") }
    val active = remember(selected, d.extCounts) { MediaIndex.pruneSelection(selected, d.extCounts) } // an ending that is gone from the chat falls out
    LaunchedEffect(active) { if (active != selected) onSelected(active) }
    val shown by produceState(files, files, query, active) { value = withContext(Dispatchers.Default) { MediaIndex.filterFiles(files, query, active) } }
    val cells = remember(shown) { shown.map<MediaItem, Cell> { ItemCell(it) } }
    Column(Modifier.fillMaxSize()) {
        SearchField(query) { query = it }
        ExtFilterRow(d.extCounts, active, onSelected)
        if (shown.isEmpty()) {
            if (active.isEmpty()) Empty(R.string.media_empty_search) else Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(stringResource(R.string.media_empty_filter), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                TextButton(onClick = { onSelected(emptySet()) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.media_filter_clear)) }
            }
        } else MediaGrid(cells, MediaTab.FILES, view, env, state)
    }
}

/** The search field of the chat list: 48 dp, round, on the raised plate, 24 dp from the sides, 8 below the tabs; no focus of its own, the keyboard comes only with a tap into it. */
@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val hint = stringResource(R.string.media_search)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ThemaWerte.RAND_SEITE.dp).padding(top = 8.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_KARTE.dp)).background(Hc.field).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HcIcon(Icons.Rounded.Search, null, tint = Hc.text3); Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp), color = Hc.text3)
            BasicTextField(
                query, onQuery, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(Hc.gold), modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
            )
        }
        if (query.isNotEmpty()) HcIconButton(Icons.Rounded.Close, stringResource(R.string.media_search_clear), { onQuery("") }) else Spacer(Modifier.width(16.dp))
    }
}

/**
 * The filter by ending, quiet: no line, no frame, no gold. "Alle" and one entry per ending with its number (the most frequent first) between small dots; several can be on, "Alle" switches them off.
 * Each entry is 48 dp high and at least 48 wide, only the plate of the chosen one is 32 high. Sideways scrollable.
 */
@Composable
private fun ExtFilterRow(counts: List<ExtCount>, active: Set<String>, onSelected: (Set<String>) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterEntry(AnnotatedString(stringResource(R.string.media_filter_all)), active.isEmpty()) { onSelected(emptySet()) }
        counts.forEach { c ->
            val name = if (c.ext == NO_EXT) stringResource(R.string.media_filter_none) else c.ext.uppercase()
            val on = c.ext in active
            Text("\u00b7", color = Hc.text3, style = MaterialTheme.typography.labelMedium)
            FilterEntry(withCount(stringResource(R.string.media_filter_chip, name, c.count), c.count, if (on) MaterialTheme.colorScheme.onSurface else Hc.text3, if (on) Hc.text2 else Hc.text3), on) { onSelected(if (on) active - c.ext else active + c.ext) }
        }
    }
}

@Composable
private fun FilterEntry(label: AnnotatedString, on: Boolean, onToggle: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle() }), contentAlignment = Alignment.Center) {
        Box(Modifier.height(32.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_FILTER.dp)).background(if (on) Hc.field else Color.Transparent).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (on) FontWeight.SemiBold else null, color = if (on) MaterialTheme.colorScheme.onSurface else Hc.text3, maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------------- links

@Composable
private fun LinksTab(links: List<LinkEntry>, online: Boolean, locale: Locale, who: (Sender, String?) -> String, onOpen: (String) -> Unit, onShow: (String) -> Unit) {
    if (links.isEmpty()) { Empty(R.string.media_empty_links); return }
    LazyColumn(Modifier.fillMaxSize()) {
        items(links, key = { it.itemId + "|" + it.url }) { l ->
            val sub = listOf(l.host, mediaDate(l.ts, locale = locale), who(l.sender, l.senderId)).filter { it.isNotEmpty() }.joinToString(" · ")
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = ThemaWerte.RAND_SEITE.dp), verticalAlignment = Alignment.CenterVertically) {
                val open = stringResource(R.string.media_link_open, l.host)
                Row(Modifier.weight(1f).heightIn(min = 64.dp).clip(MaterialTheme.shapes.small).clickable(onClickLabel = open, role = Role.Button) { onOpen(l.url) }, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = ThemaWerte.MEDIA_SYMBOL_GRUND), CircleShape), contentAlignment = Alignment.Center) { HcIcon(Icons.Rounded.Link, null, tint = MaterialTheme.colorScheme.primary) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Text(l.url, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = Hc.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                HcIconButton(Icons.Rounded.ChatBubbleOutline, stringResource(R.string.media_show_in_chat), { onShow(l.itemId) }, tint = Hc.text2)
            }
        }
    }
}

/** The same question as in the bubble before an address is opened: the browser gets only what the user has seen and confirmed. */
@Composable
private fun LinkConfirmDialog(url: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.md_open_link)) },
        text = { Column { Text(stringResource(R.string.md_open_link_text)); Text(url, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, fontFamily = HcMono) } },
        confirmButton = {
            TextButton(
                onClick = { onClose(); try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) } catch (_: android.content.ActivityNotFoundException) { } },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.md_open)) }
        },
        dismissButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

// ---------------------------------------------------------------------------------------------------------------------------------------- sharing and saving several files

/** One chooser for all [files] (ACTION_SEND for one, ACTION_SEND_MULTIPLE for more); the files are read through the app's own file provider like everywhere in the chat. */
private fun shareMany(ctx: Context, files: List<File>, mimes: List<String?>) {
    val uris = ArrayList(files.map { androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", it) })
    val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType(commonMime(mimes)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (uris.size == 1) send.putExtra(Intent.EXTRA_STREAM, uris[0]) else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Writes each file into the folder the user picked (their own names; the provider makes a name free if it is taken). Returns how many were written. */
private fun saveInto(ctx: Context, tree: Uri, files: List<Pair<File, Attachment>>): Int {
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    var n = 0
    for ((f, att) in files) runCatching {
        val doc = DocumentsContract.createDocument(ctx.contentResolver, parent, att.mime ?: "application/octet-stream", att.name) ?: return@runCatching
        ctx.contentResolver.openOutputStream(doc)?.use { o -> f.inputStream().use { it.copyTo(o) } }
        n++
    }
    return n
}
