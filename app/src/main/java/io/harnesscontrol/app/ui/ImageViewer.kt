package io.harnesscontrol.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.toSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import io.harnesscontrol.app.core.FunktionSchalterA
import io.harnesscontrol.app.core.FunktionSchalterB
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.Attachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Feinschliff 8, rebuilt in 0.9.2 (F1): a picture of the chat shown large, over the whole chat. A tap hides or shows the bars; buttons for sharing, saving and opening in another app.
 * [load] fetches the file of a picture (from the phone if it is there already), [decode] makes the picture of it. The rules (values, thresholds) are in ImageViewerLogic.kt.
 * 0.9.5: reaches under both system bars, bars of the viewer lie on the picture as soft gradients; the picture flies out of its place in the bubble and back there ([ViewerOrigins]; no flight with "Reduce motion");
 * the text that went with the picture stands at the bottom and opens up when it is long.
 * 0.9.5: ALL gestures are in PictureZoom.kt, in one place: two fingers always zoom, one finger moves a zoomed picture and only at its edge turns the page, double tap zooms to the tapped point and back,
 * a picture that is not zoomed turns the page sideways and closes by a pull down. The pager does not scroll by itself ([userScrollEnabled] is off); [probe] is for the tests.
 */
@Composable
fun ImageViewer(
    images: List<Attachment>, start: Int, load: suspend (Attachment) -> File?,
    decode: suspend (File) -> ImageBitmap? = { f -> withContext(Dispatchers.IO) { decodeBig(f, 2048) } },
    probe: ViewerProbe? = null, onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val motion = remember { ChatMotion.animated(FunktionSchalterA.an(ctx, FunktionSchalterA.ANIMATIONEN), animatorScale(ctx)) }
    val first = start.coerceIn(0, (images.size - 1).coerceAtLeast(0))
    val pager = rememberPagerState(initialPage = first) { images.size }
    val list by rememberUpdatedState(images)
    val closeNow by rememberUpdatedState(onClose)
    var bars by remember { mutableStateOf(true) }
    var pull by remember { mutableFloatStateOf(0f) }
    var viewH by remember { mutableFloatStateOf(0f) }
    var flight by remember { mutableFloatStateOf(if (motion && ViewerOrigins.get(images.getOrNull(first)?.fileId) != null) 0f else 1f) }
    var closing by remember { mutableStateOf(false) }
    val close: () -> Unit = { if (motion && !closing && ViewerOrigins.get(images.getOrNull(pager.currentPage)?.fileId) != null) { closing = true } else { onClose() } }
    BackHandler { close() } // after the one of the chat (it is composed later): Back flies the picture back as well
    LightSystemBarIcons()
    val zooms = remember { HashMap<String, PictureZoomState>() }
    val scope = rememberCoroutineScope()
    val feel = LocalHapticFeedback.current
    val dens = LocalDensity.current.density
    val gestures = remember(pager) {
        PictureGestures(
            zoom = { list.getOrNull(pager.currentPage)?.let { a -> zooms.getOrPut(a.fileId ?: a.name) { PictureZoomState() } } ?: PictureZoomState() },
            pager = pager, scope = scope, onTap = { bars = !bars }, onPull = { pull = it },
            onPullEnd = { dy, v ->
                scope.launch {
                    val away = shouldDismiss(dy, v, viewH, dens)
                    if (away && FunktionSchalterB.an(ctx, FunktionSchalterB.HAPTIK)) feel.performHapticFeedback(HapticFeedbackType.GestureEnd)
                    animate(dy, if (away) viewH else 0f, animationSpec = tween(if (away) 160 else 200)) { value, _ -> pull = value }
                    if (away) closeNow()
                }
            },
        )
    }
    probe?.let { it.zooms = zooms; it.pager = pager }
    LaunchedEffect(pager.settledPage) { // another picture came to rest: the ones left behind are shown whole again
        val keep = list.getOrNull(pager.settledPage)?.let { it.fileId ?: it.name }
        zooms.forEach { (k, z) -> if (k != keep) z.reset() }
    }
    val alpha = backdropAlpha(pull, viewH) * flight
    val insets = WindowInsets.safeDrawing
    val att = images.getOrNull(pager.currentPage)
    val next = stringResource(R.string.pp_next_picture); val previous = stringResource(R.string.pp_previous_picture)
    Box(Modifier.fillMaxSize().onSizeChanged { viewH = it.height.toFloat() }.background(Color.Black.copy(alpha = alpha)).swallowTouches()) { // nothing of the chat below reacts
        Box(
            Modifier.fillMaxSize().pointerInput(gestures) { detectPictureGestures(gestures) }.semantics { // the pager does not scroll by itself, so TalkBack gets the two turns as actions
                customActions = listOf(
                    CustomAccessibilityAction(next) { scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(pager.pageCount - 1)) }; true },
                    CustomAccessibilityAction(previous) { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) }; true },
                )
            },
        ) {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = false, key = { images[it].fileId ?: it }) { page ->
                val a = images[page]
                ZoomPage(
                    a, load, decode, zooms.getOrPut(a.fileId ?: a.name) { PictureZoomState() }, { if (page == pager.currentPage) pull else 0f }, motion,
                    firstPage = page == first, closing = closing && page == pager.currentPage, onFlight = { flight = it }, onClose = onClose,
                )
            }
        }
        LaunchedEffect(pager.currentPage) { pull = 0f }
        AnimatedVisibility(bars, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) { Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) { // a hidden bar is not there: its buttons cannot be tapped
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HcIconButton(Icons.Rounded.Close, stringResource(R.string.fs_c_viewer_close), close, tint = Color.White)
                Text(att?.name.orEmpty(), Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                if (images.size > 1) Text(stringResource(R.string.fs_c_viewer_page, pager.currentPage + 1, images.size), Modifier.padding(end = 12.dp), color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(top = 24.dp),
            ) {
                att?.caption?.takeIf { it.isNotBlank() }?.let { ViewerCaption(it) }
                att?.let { ViewerActions(it, load) }
            }
        } }
    }
}

/** For the tests: what the viewer shows of its gestures (the zoom of each picture by its file id, the pager). */
class ViewerProbe {
    var zooms: Map<String, PictureZoomState> = emptyMap()
    var pager: PagerState? = null
}

/** The text that went with the picture: three lines, and when there is more, a tap (or the line "Show more") opens all of it; opened, it scrolls inside a limited height. */
@Composable
private fun ViewerCaption(text: String) {
    var open by remember(text) { mutableStateOf(false) }
    var over by remember(text) { mutableStateOf(false) }
    val label = stringResource(if (open) R.string.pp_caption_less else R.string.pp_caption_more)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 48.dp)
            .then(if (over || open) Modifier.clickable(onClickLabel = label) { open = !open } else Modifier),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text, Modifier.then(if (open) Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()) else Modifier), color = Color.White, style = MaterialTheme.typography.bodyLarge,
            maxLines = if (open) Int.MAX_VALUE else 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            onTextLayout = { if (!open) over = it.hasVisualOverflow },
        )
        if (over || open) Text(label, Modifier.padding(top = 2.dp), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun ViewerActions(att: Attachment, load: suspend (Attachment) -> File?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val mime = att.mime ?: "image/*"
    var toSave by remember { mutableStateOf<File?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        val f = toSave; toSave = null
        if (uri != null && f != null) runCatching { ctx.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } } }
    }
    fun uriOf(f: File) = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    fun withFile(then: (File) -> Unit) { scope.launch { load(att)?.let(then) } }
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        ViewerButton(Icons.Rounded.Share, R.string.fs_c_viewer_share) {
            withFile { f -> val plan = io.harnesscontrol.app.chat.ForwardPlan("", listOf(att)); ShareInbox.offer(Shared(null, listOf(uriOf(f)), toApp = { shareToOtherApp(ctx, plan, listOf(uriOf(f))) })) } // 0.9.5: the choice of chats first (several, with the preview), "other app" is there too
        }
        ViewerButton(Icons.Rounded.Download, R.string.fs_c_viewer_save) { withFile { f -> toSave = f; save.launch(att.name) } }
        ViewerButton(Icons.Rounded.OpenInNew, R.string.fs_c_viewer_open) { withFile { f -> runCatching { ctx.startActivity(openWithoutUs(ctx, uriOf(f), mime)) } } }
    }
}

@Composable
private fun RowScope.ViewerButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, onClick: () -> Unit) {
    // 0.9.5: icon above the label, a third of the row each: "Öffnen mit" stays on one line at 384 dp and at font scale 1.3
    TextButton(onClick, Modifier.weight(1f).padding(horizontal = 4.dp).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            HcIcon(icon, null, tint = Color.White)
            Text(stringResource(label), color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/**
 * One page: the picture fitted into the window; it is fetched, then shown, scaled and shifted by [zoom] (the gestures are not here, see [detectPictureGestures]) and pulled down by [pull] while the viewer is pulled to close.
 * The first page flies in from its place in the bubble ([firstPage]); with [closing] the shown page flies back there and then calls [onClose]; [onFlight] tells the viewer how far it is (the backdrop follows).
 */
@Composable
private fun ZoomPage(
    att: Attachment, load: suspend (Attachment) -> File?, decode: suspend (File) -> ImageBitmap?, zoom: PictureZoomState, pull: () -> Float, motion: Boolean,
    firstPage: Boolean, closing: Boolean, onFlight: (Float) -> Unit, onClose: () -> Unit,
) {
    var failed by remember(att.fileId) { mutableStateOf(false) }
    val bmp by produceState<ImageBitmap?>(null, att.fileId) {
        val f = load(att)
        value = f?.let { decode(it) }
        if (value == null) failed = true
    }
    var area by remember { mutableStateOf(Rect.Zero) } // this page in the window
    var from by remember(att.fileId) { mutableStateOf(if (firstPage && motion) ViewerOrigins.get(att.fileId) else null) } // where the flight starts or ends
    val fly = remember(att.fileId) { Animatable(if (from != null) 0f else 1f) }
    if (firstPage) LaunchedEffect(fly) { snapshotFlow { fly.value }.collect { onFlight(it) } }
    LaunchedEffect(bmp) {
        bmp?.let { zoom.content = Size(it.width.toFloat(), it.height.toFloat()) } // from now on the picture can be zoomed and moved
        if (bmp != null && from != null && fly.value < 1f) fly.animateTo(1f, tween(FLIGHT_OPEN_MS))
    }
    LaunchedEffect(closing) {
        if (!closing) return@LaunchedEffect
        val place = ViewerOrigins.get(att.fileId)
        if (place != null && bmp != null && !zoom.zoomed) { from = place; fly.animateTo(0f, tween(FLIGHT_CLOSE_MS)) }
        onClose()
    }
    Box(Modifier.fillMaxSize().onSizeChanged { zoom.area = it.toSize() }.onGloballyPositioned { area = it.boundsInWindow() }) {
        val b = bmp
        if (b == null) {
            val text = stringResource(if (failed) R.string.fs_c_viewer_failed else R.string.fs_c_viewer_loading)
            Column(Modifier.align(Alignment.Center).semantics { contentDescription = text }, horizontalAlignment = Alignment.CenterHorizontally) {
                if (!failed) CircularProgressIndicator(color = Color.White)
                Text(text, Modifier.padding(top = 12.dp), color = Color.White)
            }
        } else {
            Image(
                b, att.name,
                Modifier.fillMaxSize().graphicsLayer {
                    translationY = pull()
                    val o = from
                    if (o != null && fly.value < 1f && size.width > 0f) { // on its way between the bubble and the full view
                        val f = flightTransform(Rect(o.left - area.left, o.top - area.top, o.right - area.left, o.bottom - area.top), fitRect(b.width.toFloat(), b.height.toFloat(), size.width, size.height), fly.value)
                        transformOrigin = TransformOrigin(0f, 0f); scaleX = f.scale; scaleY = f.scale; translationX = f.tx; translationY = pull() + f.ty
                    }
                }.graphicsLayer { scaleX = zoom.scale; scaleY = zoom.scale; translationX = zoom.offset.x; translationY = zoom.offset.y },
                contentScale = ContentScale.Fit,
            )
        }
    }
}

/** The picture of [f] with at most [maxPx] on its long side; null if it is not a picture. */
private fun decodeBig(f: File, maxPx: Int): ImageBitmap? {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(f.path, o)
    if (o.outWidth <= 0) return null
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / sample > maxPx) sample *= 2
    return android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}
