package io.harnesscontrol.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.harnesscontrol.app.chat.VideoCapture
import java.io.File

/**
 * "Record video" of the attach menu: returns the function that starts the camera app (it asks for the camera permission first, which the app declares and so has to hold). A clip that comes
 * back is handed to [onClip] and goes the way of any file; an empty or cancelled one is dropped.
 */
@Composable
fun rememberVideoCapture(onClip: (Uri) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    var clip by remember { mutableStateOf<File?>(null) }
    val record = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val f = clip; clip = null
        if (f != null) {
            if (VideoCapture.usable(r.resultCode == Activity.RESULT_OK, f.length())) onClip(androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)) else f.delete()
        }
    }
    val start = {
        val f = File(File(ctx.cacheDir, "camera").also { it.mkdirs() }, VideoCapture.fileName(java.time.LocalDateTime.now()))
        clip = f
        val out = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val i = Intent(MediaStore.ACTION_VIDEO_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, out)
            .putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 0).putExtra(MediaStore.EXTRA_SIZE_LIMIT, VideoCapture.SIZE_LIMIT_BYTES).putExtra(MediaStore.EXTRA_DURATION_LIMIT, VideoCapture.DURATION_LIMIT_S)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { record.launch(i) } catch (_: android.content.ActivityNotFoundException) { clip = null }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) start() }
    return { if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) start() else ask.launch(android.Manifest.permission.CAMERA) }
}
