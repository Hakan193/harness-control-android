package io.harnesscontrol.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A picture as plain ARGB pixels, row by row. */
class Pixels(val w: Int, val h: Int, val px: IntArray) {
    init { require(px.size == w * h) }
    operator fun get(x: Int, y: Int) = px[y * w + x]
}

/** What the user drew, in picture coordinates. [Redact] is not a layer: [ImageOps.render] overwrites the pixels. */
sealed interface Mark {
    data class Arrow(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val color: Int) : Mark
    data class Frame(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val color: Int) : Mark
    data class Free(val points: List<Pair<Int, Int>>, val color: Int) : Mark
    data class Redact(val x1: Int, val y1: Int, val x2: Int, val y2: Int) : Mark
}

data class CropBox(val x1: Int, val y1: Int, val x2: Int, val y2: Int)

/** The editing rules on plain pixels (no Android classes, so they run in the unit tests). */
object ImageOps {
    private const val BLACK = 0xFF000000.toInt()

    /**
     * The picture with all [marks] burned in, then cut to [crop] (picture coordinates; marks and crop use the same ones, so the crop comes last).
     * [src] is not changed. A redaction overwrites the pixels with opaque black, nothing of them is left to be found under it.
     */
    fun render(src: Pixels, marks: List<Mark>, crop: CropBox?, stroke: Int): Pixels {
        val px = src.px.copyOf()
        val w = src.w; val h = src.h
        val s = max(1, stroke)
        fun dot(cx: Int, cy: Int, color: Int) {
            for (y in cy - (s - 1) / 2..cy + s / 2) for (x in cx - (s - 1) / 2..cx + s / 2) if (x in 0 until w && y in 0 until h) px[y * w + x] = color
        }
        fun line(x1: Int, y1: Int, x2: Int, y2: Int, color: Int) {
            var x = x1; var y = y1
            val dx = abs(x2 - x1); val dy = -abs(y2 - y1)
            val sx = if (x1 < x2) 1 else -1; val sy = if (y1 < y2) 1 else -1
            var err = dx + dy
            while (true) {
                dot(x, y, color)
                if (x == x2 && y == y2) break
                val e2 = 2 * err
                if (e2 >= dy) { err += dy; x += sx }
                if (e2 <= dx) { err += dx; y += sy }
            }
        }
        for (m in marks) when (m) {
            is Mark.Arrow -> {
                line(m.x1, m.y1, m.x2, m.y2, m.color)
                val a = atan2((m.y2 - m.y1).toDouble(), (m.x2 - m.x1).toDouble())
                val len = max(12, 6 * s)
                for (d in doubleArrayOf(0.44, -0.44)) line(m.x2, m.y2, m.x2 - (len * cos(a + d)).roundToInt(), m.y2 - (len * sin(a + d)).roundToInt(), m.color)
            }
            is Mark.Frame -> {
                val l = min(m.x1, m.x2); val r = max(m.x1, m.x2); val t = min(m.y1, m.y2); val b = max(m.y1, m.y2)
                line(l, t, r, t, m.color); line(r, t, r, b, m.color); line(r, b, l, b, m.color); line(l, b, l, t, m.color)
            }
            is Mark.Free -> {
                m.points.firstOrNull()?.let { dot(it.first, it.second, m.color) }
                m.points.zipWithNext { a, b -> line(a.first, a.second, b.first, b.second, m.color) }
            }
            is Mark.Redact -> {
                val l = min(m.x1, m.x2).coerceAtLeast(0); val r = max(m.x1, m.x2).coerceAtMost(w)
                val t = min(m.y1, m.y2).coerceAtLeast(0); val b = max(m.y1, m.y2).coerceAtMost(h)
                for (y in t until b) for (x in l until r) px[y * w + x] = BLACK
            }
        }
        val c = crop ?: return Pixels(w, h, px)
        val l = min(c.x1, c.x2).coerceAtLeast(0); val r = max(c.x1, c.x2).coerceAtMost(w)
        val t = min(c.y1, c.y2).coerceAtLeast(0); val b = max(c.y1, c.y2).coerceAtMost(h)
        if (r <= l || b <= t) return Pixels(w, h, px)
        val out = IntArray((r - l) * (b - t))
        for (y in t until b) System.arraycopy(px, y * w + l, out, (y - t) * (r - l), r - l)
        return Pixels(r - l, b - t, out)
    }

    /**
     * A JPEG with only what draws the picture: tables, frame, scans, and the colour profile. Everything else is dropped: EXIF (GPS, device, time, the small
     * preview picture inside it), XMP, IPTC, comments, thumbnails, and whatever follows the end marker (some phones append a second picture there).
     * Throws on a file that is not a well-formed JPEG: better no picture than one with its data.
     */
    fun stripJpeg(jpeg: ByteArray): ByteArray {
        if (jpeg.size < 4 || jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()) return jpeg // not a JPEG (PNG has no such metadata block)
        fun u(i: Int) = jpeg[i].toInt() and 0xFF
        fun starts(at: Int, s: String) = at + s.length <= jpeg.size && s.indices.all { jpeg[at + it] == s[it].code.toByte() }
        val out = ByteArrayOutputStream(jpeg.size)
        out.write(jpeg, 0, 2)
        var i = 2
        while (true) {
            require(i + 1 < jpeg.size && u(i) == 0xFF) { "no marker at $i" }
            while (i + 1 < jpeg.size && u(i + 1) == 0xFF) i++ // fill bytes
            require(i + 1 < jpeg.size) { "cut off" }
            val m = u(i + 1)
            if (m == 0xD9) { out.write(0xFF); out.write(0xD9); return out.toByteArray() }
            require(m != 0x00 && m !in 0xD0..0xD8 && m != 0x01) { "unexpected marker $m" }
            require(i + 3 < jpeg.size) { "cut off" }
            val len = (u(i + 2) shl 8) or u(i + 3)
            require(len >= 2 && i + 2 + len <= jpeg.size) { "bad length" }
            val body = i + 4
            val keep = when (m) {
                0xDB, 0xDD, 0xDC, 0xDA -> true
                in 0xC0..0xCF -> true
                0xE2 -> starts(body, "ICC_PROFILE\u0000")
                0xEE -> starts(body, "Adobe")
                0xE0 -> starts(body, "JFIF\u0000") && len >= 16 && u(body + 12) == 0 && u(body + 13) == 0 // only without an embedded thumbnail
                else -> false
            }
            if (keep) out.write(jpeg, i, 2 + len)
            i += 2 + len
            if (m == 0xDA) { // scan data: runs up to the next marker that is not a stuffed 00 or a restart
                val s = i
                while (true) {
                    require(i + 1 < jpeg.size) { "cut off in scan" }
                    if (u(i) == 0xFF && u(i + 1) != 0x00 && u(i + 1) !in 0xD0..0xD7 && u(i + 1) != 0xFF) break
                    i++
                }
                out.write(jpeg, s, i - s)
            }
        }
    }
}

/** Loading and saving of the picture on the phone. The saved file has no metadata at all: the pixels are decoded, edited and written anew. */
object ImageFiles {
    /** Longest side kept (a 12 MP photo shrinks to about 5 MP): three copies of the pixels are in memory while editing. */
    const val MAX_SIDE = 2560

    class Loaded(val pixels: Pixels, val png: Boolean)

    fun load(ctx: Context, uri: Uri): Loaded? = runCatching {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val long = max(bmp.width, bmp.height)
        if (long > MAX_SIDE) bmp = Bitmap.createScaledBitmap(bmp, bmp.width * MAX_SIDE / long, bmp.height * MAX_SIDE / long, true)
        val orientation = cr.openInputStream(uri)?.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) } ?: 1
        val m = Matrix()
        when (orientation) {
            2 -> m.postScale(-1f, 1f); 3 -> m.postRotate(180f); 4 -> m.postScale(1f, -1f)
            5 -> { m.postRotate(90f); m.postScale(-1f, 1f) }; 6 -> m.postRotate(90f)
            7 -> { m.postRotate(270f); m.postScale(-1f, 1f) }; 8 -> m.postRotate(270f)
        }
        if (!m.isIdentity) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        Loaded(Pixels(bmp.width, bmp.height, px), png = (cr.getType(uri) ?: "") == "image/png")
    }.getOrNull()

    /**
     * A picture made clean for sending (0.9.5): decoded, turned upright, written anew without any metadata (no EXIF, no GPS), as a file of the app's own folder; null if it cannot be read.
     * The same way a finished edit is saved, so that a picture that was not edited leaves the phone exactly as clean as one that was.
     */
    fun prepare(ctx: Context, uri: Uri): Uri? {
        val l = load(ctx, uri) ?: return null
        return runCatching { save(ctx, ImageOps.render(l.pixels, emptyList(), null, 1), l.png) }.getOrNull()
    }

    fun toBitmap(p: Pixels): Bitmap = Bitmap.createBitmap(p.px, p.w, p.h, Bitmap.Config.ARGB_8888)

    /** Name of a finished picture; the milliseconds keep two edits in the same second apart (several pictures wait for one message). */
    fun pictureName(stamp: java.time.LocalDateTime, png: Boolean): String =
        "bild-" + stamp.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")) + if (png) ".png" else ".jpg"

    /** Finished pictures stay for a day (they may still wait for their message); every other file in the camera folder (the original with its GPS data) goes after saving [keep]. */
    fun staleNames(files: Map<String, Long>, keep: String, now: Long): List<String> =
        files.filter { (n, changed) -> n != keep && (!n.startsWith("bild-") || now - changed > KEEP_FINISHED_MS) }.keys.toList()

    private const val KEEP_FINISHED_MS = 24 * 3_600_000L

    /** Writes [p] into the folder the file provider shares (cache/camera) and returns the address; the original photo with its GPS data is deleted, earlier finished pictures stay (see [staleNames]). */
    fun save(ctx: Context, p: Pixels, png: Boolean): Uri {
        val dir = File(ctx.cacheDir, "camera").also { it.mkdirs() }
        val f = File(dir, pictureName(java.time.LocalDateTime.now(), png))
        val bmp = toBitmap(p)
        val bytes = ByteArrayOutputStream().also { bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
        f.writeBytes(if (png) bytes else ImageOps.stripJpeg(bytes))
        PictureDims.put(ctx, PictureShape.nameKey(f.name), p.w, p.h) // the bubble knows the shape of this picture before it arrives
        val all = dir.listFiles().orEmpty()
        staleNames(all.associate { it.name to it.lastModified() }, f.name, System.currentTimeMillis()).forEach { n -> File(dir, n).delete() }
        return androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    }
}

private enum class Tool { CROP, ARROW, FRAME, FREE, REDACT }

private val PALETTE = listOf(0xFFE53935.toInt(), 0xFFFDD835.toInt(), 0xFF1E88E5.toInt(), 0xFFFFFFFF.toInt())
private val PALETTE_NAMES = listOf(R.string.pp_color_red, R.string.pp_color_yellow, R.string.pp_color_blue, R.string.pp_color_white)

/**
 * Edit a picture before it is sent: crop, mark (arrow, frame, freehand), black out areas. [onSend] gets the address of the finished file (no EXIF, no GPS),
 * also when nothing was edited. [onCancel] throws everything away; nothing was sent or written before.
 * 0.9.5: no dialog with black blocks above and below any more. The layer reaches under both system bars; the rest of the area behind the picture is its own blurred, darkened self ([PictureBackdrop]);
 * the controls are icons on soft gradients, the picture sits between them, so that no finger touches a control by drawing.
 */
@Composable
fun ImageEditor(uri: Uri, onSend: (Uri) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var loaded by remember(uri) { mutableStateOf<ImageFiles.Loaded?>(null) }
    var failed by remember(uri) { mutableStateOf(false) }
    LaunchedEffect(uri) { withContext(Dispatchers.IO) { ImageFiles.load(ctx, uri) }.let { if (it == null) failed = true else loaded = it } }
    val marks = remember(uri) { mutableStateListOf<Mark>() }
    var crop by remember(uri) { mutableStateOf<CropBox?>(null) }
    var tool by remember { mutableStateOf(Tool.ARROW) }
    var color by remember { mutableStateOf(PALETTE[0]) }
    var drag by remember { mutableStateOf<Pair<Offset, Offset>?>(null) } // picture coordinates
    var path by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var topH by remember { mutableIntStateOf(0) }
    var bottomH by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    BackHandler(onBack = onCancel)
    LightSystemBarIcons()
    val l = loaded
    val bmp = remember(l) { l?.let { ImageFiles.toBitmap(it.pixels).asImageBitmap() } }
    val bars = WindowInsets.safeDrawing
    Box(Modifier.fillMaxSize().swallowTouches()) {
        PictureBackdrop(bmp)
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(bars.only(WindowInsetsSides.Horizontal)).padding(top = with(density) { topH.toDp() }, bottom = with(density) { bottomH.toDp() }),
            contentAlignment = Alignment.Center,
        ) {
            when {
                failed -> Text(stringResource(R.string.editor_failed), color = Color.White)
                l == null || bmp == null -> Text(stringResource(R.string.editor_loading), color = Color.White)
                else -> EditorCanvas(l, bmp, tool, color, marks, crop, drag, path, { drag = it }, { path = it }, { crop = it })
            }
        }
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                .onSizeChanged { topH = it.height }.windowInsetsPadding(bars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(start = 4.dp, end = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HcIconButton(Icons.Rounded.Close, stringResource(R.string.editor_cancel), onCancel, tint = Color.White)
            HcIconButton(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.editor_undo), { if (marks.isNotEmpty()) marks.removeAt(marks.lastIndex) else crop = null }, enabled = l != null && !busy && (marks.isNotEmpty() || crop != null), tint = Color.White)
            Spacer(Modifier.weight(1f))
            if (error) Text(stringResource(R.string.editor_save_failed), Modifier.weight(3f).padding(horizontal = 8.dp), color = Color.White, style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                val src = l ?: return@Button
                busy = true; error = false
                scope.launch {
                    val r = runCatching {
                        withContext(Dispatchers.IO) {
                            val stroke = max(3, max(src.pixels.w, src.pixels.h) / 250)
                            ImageFiles.save(ctx, ImageOps.render(src.pixels, marks.toList(), crop, stroke), src.png)
                        }
                    }
                    busy = false
                    r.onSuccess(onSend).onFailure { error = true }
                }
            }, enabled = l != null && !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.editor_send)) }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                .onSizeChanged { bottomH = it.height }.windowInsetsPadding(bars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(top = 12.dp, bottom = 4.dp),
        ) {
            if (tool == Tool.REDACT) Text(stringResource(R.string.editor_redact_hint), Modifier.padding(horizontal = 16.dp), color = Color.White, style = MaterialTheme.typography.bodySmall)
            else if (tool != Tool.CROP) Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                for ((i, c) in PALETTE.withIndex()) {
                    val name = stringResource(PALETTE_NAMES[i])
                    Box(Modifier.size(48.dp).selectable(c == color, onClick = { color = c }, role = Role.RadioButton).semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(30.dp).background(Color(c), CircleShape).border(if (c == color) 3.dp else 1.dp, if (c == color) Color.White else Color.Gray, CircleShape))
                    }
                }
            }
            val group = stringResource(R.string.pp_tool_group)
            Row(Modifier.fillMaxWidth().semantics { contentDescription = group }, Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                for ((t, icon, label) in listOf(
                    Triple(Tool.CROP, Icons.Rounded.Crop, R.string.editor_crop), Triple(Tool.ARROW, Icons.Rounded.NorthEast, R.string.editor_arrow), Triple(Tool.FRAME, Icons.Rounded.CropSquare, R.string.editor_frame),
                    Triple(Tool.FREE, Icons.Rounded.Draw, R.string.editor_free), Triple(Tool.REDACT, Icons.Rounded.VisibilityOff, R.string.editor_redact),
                )) {
                    val name = stringResource(label)
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(if (tool == t) Color.White.copy(alpha = 0.28f) else Color.Transparent)
                            .selectable(tool == t, onClick = { tool = t }, role = Role.RadioButton).semantics { contentDescription = name },
                        contentAlignment = Alignment.Center,
                    ) { HcIcon(icon, null, tint = Color.White) }
                }
            }
        }
    }
}

/** The picture with its marks, crop and the finger: what the editor draws and listens to between the two bars. */
@Composable
private fun EditorCanvas(
    l: ImageFiles.Loaded, bmp: androidx.compose.ui.graphics.ImageBitmap, tool: Tool, color: Int, marks: MutableList<Mark>, crop: CropBox?,
    drag: Pair<Offset, Offset>?, path: List<Offset>, setDrag: (Pair<Offset, Offset>?) -> Unit, setPath: (List<Offset>) -> Unit, setCrop: (CropBox?) -> Unit,
) {
    val stroke = max(3, max(l.pixels.w, l.pixels.h) / 250)
    BoxWithScale(l.pixels, tool, onDrag = setDrag, onPath = setPath,
        onDone = { a, b ->
            val x1 = a.x.roundToInt(); val y1 = a.y.roundToInt(); val x2 = b.x.roundToInt(); val y2 = b.y.roundToInt()
            when (tool) {
                Tool.CROP -> if (abs(x2 - x1) > 8 && abs(y2 - y1) > 8) setCrop(CropBox(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2)))
                Tool.ARROW -> if (abs(x2 - x1) + abs(y2 - y1) > 6) marks.add(Mark.Arrow(x1, y1, x2, y2, color))
                Tool.FRAME -> if (abs(x2 - x1) > 3 && abs(y2 - y1) > 3) marks.add(Mark.Frame(x1, y1, x2, y2, color))
                Tool.REDACT -> if (abs(x2 - x1) > 2 && abs(y2 - y1) > 2) marks.add(Mark.Redact(min(x1, x2), min(y1, y2), max(x1, x2) + 1, max(y1, y2) + 1))
                Tool.FREE -> Unit
            }
            setDrag(null)
        },
        onFreeDone = { pts -> if (pts.isNotEmpty()) marks.add(Mark.Free(pts.map { it.x.roundToInt() to it.y.roundToInt() }, color)); setPath(emptyList()) },
    ) { scale, off ->
        drawImage(bmp, dstOffset = androidx.compose.ui.unit.IntOffset(off.x.roundToInt(), off.y.roundToInt()), dstSize = androidx.compose.ui.unit.IntSize((l.pixels.w * scale).roundToInt(), (l.pixels.h * scale).roundToInt()))
        fun p(x: Int, y: Int) = Offset(off.x + x * scale, off.y + y * scale)
        val sw = stroke * scale
        fun draw(m: Mark) {
            when (m) {
                is Mark.Redact -> drawRect(Color.Black, p(min(m.x1, m.x2), min(m.y1, m.y2)), Size(abs(m.x2 - m.x1) * scale, abs(m.y2 - m.y1) * scale))
                is Mark.Frame -> drawRect(Color(m.color), p(min(m.x1, m.x2), min(m.y1, m.y2)), Size(abs(m.x2 - m.x1) * scale, abs(m.y2 - m.y1) * scale), style = Stroke(sw))
                is Mark.Arrow -> {
                    drawLine(Color(m.color), p(m.x1, m.y1), p(m.x2, m.y2), sw, StrokeCap.Round)
                    val a = atan2((m.y2 - m.y1).toDouble(), (m.x2 - m.x1).toDouble()); val len = max(12, 6 * stroke)
                    for (d in doubleArrayOf(0.44, -0.44)) drawLine(Color(m.color), p(m.x2, m.y2), p(m.x2 - (len * cos(a + d)).roundToInt(), m.y2 - (len * sin(a + d)).roundToInt()), sw, StrokeCap.Round)
                }
                is Mark.Free -> m.points.zipWithNext { a, b -> drawLine(Color(m.color), p(a.first, a.second), p(b.first, b.second), sw, StrokeCap.Round) }
            }
        }
        marks.forEach { draw(it) }
        drag?.let { (a, b) ->
            val x1 = a.x.roundToInt(); val y1 = a.y.roundToInt(); val x2 = b.x.roundToInt(); val y2 = b.y.roundToInt()
            when (tool) {
                Tool.ARROW -> draw(Mark.Arrow(x1, y1, x2, y2, color)); Tool.FRAME -> draw(Mark.Frame(x1, y1, x2, y2, color))
                Tool.REDACT -> drawRect(Color.Red.copy(alpha = 0.5f), p(min(x1, x2), min(y1, y2)), Size(abs(x2 - x1) * scale, abs(y2 - y1) * scale))
                Tool.CROP -> drawRect(Color.White, p(min(x1, x2), min(y1, y2)), Size(abs(x2 - x1) * scale, abs(y2 - y1) * scale), style = Stroke(2f))
                Tool.FREE -> Unit
            }
        }
        if (path.size > 1) path.map { p(it.x.roundToInt(), it.y.roundToInt()) }.zipWithNext { a, b -> drawLine(Color(color), a, b, sw, StrokeCap.Round) }
        crop?.let { c -> // dim what the crop will cut away
            val dim = Color.Black.copy(alpha = 0.6f)
            val tl = p(c.x1, c.y1); val br = p(c.x2, c.y2)
            val w = l.pixels.w * scale; val h = l.pixels.h * scale
            drawRect(dim, off, Size(w, tl.y - off.y)); drawRect(dim, Offset(off.x, br.y), Size(w, off.y + h - br.y))
            drawRect(dim, Offset(off.x, tl.y), Size(tl.x - off.x, br.y - tl.y)); drawRect(dim, Offset(br.x, tl.y), Size(off.x + w - br.x, br.y - tl.y))
            drawRect(Color.White, tl, Size(br.x - tl.x, br.y - tl.y), style = Stroke(2f))
        }
    }
}

/** The area the picture is drawn in: fits it, turns finger positions into picture coordinates and reports drags. */
@Composable
private fun BoxWithScale(
    p: Pixels, tool: Tool,
    onDrag: (Pair<Offset, Offset>?) -> Unit, onPath: (List<Offset>) -> Unit,
    onDone: (Offset, Offset) -> Unit, onFreeDone: (List<Offset>) -> Unit,
    draw: DrawScope.(Float, Offset) -> Unit,
) {
    var area by remember { mutableStateOf(Size.Zero) }
    val scale = if (area.width > 0) min(area.width / p.w, area.height / p.h) else 1f
    val off = Offset((area.width - p.w * scale) / 2, (area.height - p.h * scale) / 2)
    fun pos(o: Offset) = Offset(((o.x - off.x) / scale).coerceIn(0f, p.w - 1f), ((o.y - off.y) / scale).coerceIn(0f, p.h - 1f))
    Canvas(Modifier.fillMaxSize().pointerInput(tool, scale, off) {
        // The drag starts where the finger touched down, not where the touch slop was passed: an area to black out must begin exactly where the finger began.
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = pos(down.position); var cur = start; val pts = mutableListOf(start)
            onDrag(start to cur); onPath(emptyList())
            val ended = drag(down.id) { change ->
                change.consume()
                cur = pos(change.position)
                if (tool == Tool.FREE) { pts.add(cur); onPath(pts.toList()) } else onDrag(start to cur)
            }
            if (!ended) { onDrag(null); onPath(emptyList()); return@awaitEachGesture }
            if (tool == Tool.FREE) { onFreeDone(pts.toList()); onDrag(null) } else onDone(start, cur)
        }
    }) {
        area = size
        draw(scale, off)
    }
}
