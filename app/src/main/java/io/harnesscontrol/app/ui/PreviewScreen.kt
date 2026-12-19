package io.harnesscontrol.app.ui

import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.Icons
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.chat.ServerChat
import io.harnesscontrol.app.preview.Listening
import io.harnesscontrol.app.preview.SecretDoor
import java.io.File

/** Asks which port of the server to show: the ones the user's programs listen on, or a typed number. */
@Composable
fun PreviewDialog(vm: AppViewModel, ref: ChatRef, chat: ServerChat, onClose: () -> Unit) {
    var ports by remember { mutableStateOf<List<Listening>?>(null) }
    var typed by remember { mutableStateOf("") }
    LaunchedEffect(ref) { ports = runCatching { chat.listeningPorts() }.getOrDefault(emptyList()) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.preview_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.preview_text), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.preview_ports), style = MaterialTheme.typography.titleSmall)
                val l = ports
                if (l != null && l.isEmpty()) Text(stringResource(R.string.preview_none), style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.heightIn(max = 200.dp)) {
                    items(l.orEmpty(), key = { it.port }) { p ->
                        TextButton(onClick = { onClose(); vm.openPreview(ref, p.port) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("${p.port}  ·  ${p.process}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(typed, { typed = it.filter(Char::isDigit).take(5) }, label = { Text(stringResource(R.string.preview_port)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    Button(onClick = { onClose(); vm.openPreview(ref, typed.toInt()) }, enabled = typed.toIntOrNull()?.let { it in 1..65535 } == true, modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.preview_open)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}

/**
 * The built-in browser. It talks only to the door ([SecretDoor]) of this preview: links to anything else are blocked, no file or location access,
 * no mixed content, no file chooser, no downloads. JavaScript is on, because pages under development need it, and only here.
 */
@Composable
fun PreviewScreen(vm: AppViewModel, ref: ChatRef, port: Int, proxy: SecretDoor, onHelp: () -> Unit) {
    val ctx = LocalContext.current
    var url by remember { mutableStateOf("") }
    var canBack by remember { mutableStateOf(false) }
    val web = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.setGeolocationEnabled(false)
            settings.setSupportMultipleWindows(false)
            settings.javaScriptCanOpenWindowsAutomatically = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.host != "${proxy.token}.localhost" // only this preview
                override fun onPageStarted(view: WebView, u: String, f: Bitmap?) { url = u; canBack = view.canGoBack() }
                override fun onPageFinished(view: WebView, u: String) { url = u; canBack = view.canGoBack() }
            }
        }
    }
    DisposableEffect(web) {
        web.loadUrl(proxy.origin + "/")
        onDispose {
            web.stopLoading(); web.clearCache(true); web.clearHistory()
            WebStorage.getInstance().deleteAllData(); CookieManager.getInstance().removeAllCookies(null)
            web.destroy()
        }
    }
    val leave = { vm.closePreview(ref) }
    BackHandler { if (web.canGoBack()) web.goBack() else leave() }
    val shown = "localhost:$port" + url.substringAfter(proxy.origin, "").ifEmpty { "/" }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        val tight = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
        val btn = Modifier.heightIn(min = 48.dp).defaultMinSize(minWidth = 48.dp)
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val back = stringResource(R.string.preview_back); val reload = stringResource(R.string.preview_reload); val share = stringResource(R.string.preview_share)
            HcIconButton(BackIcon, back, { web.goBack() }, enabled = canBack)
            HcIconButton(Icons.Rounded.Refresh, reload, { web.reload() })
            HcIconButton(Icons.Rounded.Share, share, { share(ctx, web) })
            // what the user sees as the address: the name on the server, never the secret door
            Text(shown, Modifier.weight(1f).padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp)
            Button(onClick = leave, contentPadding = tight, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.preview_close)) }
        }
        AndroidView(factory = { web }, modifier = Modifier.weight(1f).fillMaxWidth())
    }
}

/** A picture of what the browser shows, to the share sheet. Only the last one is kept in the cache. */
private fun share(ctx: android.content.Context, web: WebView) {
    if (web.width <= 0 || web.height <= 0) return
    val bmp = Bitmap.createBitmap(web.width, web.height, Bitmap.Config.ARGB_8888)
    web.draw(Canvas(bmp))
    val dir = File(ctx.cacheDir, "preview").also { it.mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    val f = File(dir, "vorschau-${System.currentTimeMillis() / 1000}.png")
    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    ctx.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            null,
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
