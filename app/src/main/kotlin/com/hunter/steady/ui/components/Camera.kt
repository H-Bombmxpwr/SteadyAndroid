package com.hunter.steady.ui.components

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/**
 * Take a full-size photo with the system camera app.
 *
 * Steady declares CAMERA in its manifest (for the barcode scanner), and Android then requires that permission to be
 * GRANTED before any ACTION_IMAGE_CAPTURE intent is launched — otherwise `launch` throws SecurityException and the app
 * crashes. This helper requests it first. The pending file path is saveable, so a capture still lands if Android kills
 * Steady while the camera app is in front.
 */
@Composable
fun rememberCameraCapture(onError: (String) -> Unit, onCaptured: (File) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    val captured by rememberUpdatedState(onCaptured)
    val error by rememberUpdatedState(onError)
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingPath?.let(::File); pendingPath = null
        if (ok && f != null && f.exists() && f.length() > 0) captured(f) else f?.delete()
    }
    fun launchCamera() {
        val f = File(File(ctx.cacheDir, "capture").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
        pendingPath = f.absolutePath
        try { take.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)) }
        catch (e: ActivityNotFoundException) { pendingPath = null; error("No camera app found on this phone.") }
        catch (e: Exception) { pendingPath = null; error("Couldn't open the camera: ${e.message ?: e.javaClass.simpleName}") }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else error("Camera access is off. Allow it in Settings → Apps → Steady → Permissions, or choose a photo instead.")
    }
    return {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
        else ask.launch(Manifest.permission.CAMERA)
    }
}

/**
 * Decode a photo downscaled to at most [maxSide] px (EXIF rotation applied). Full-resolution phone photos (50 MP+)
 * are 200 MB as bitmaps — enough to run out of memory or trip Compose's "bitmap too large to draw" crash.
 */
fun decodeScaledBitmap(source: ImageDecoder.Source, maxSide: Int = 1600): Bitmap = ImageDecoder.decodeBitmap(source) { d, info, _ ->
    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    val w = info.size.width; val h = info.size.height
    val s = minOf(1f, maxSide.toFloat() / maxOf(1, maxOf(w, h)))
    if (s < 1f) d.setTargetSize((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1))
}

fun decodeScaledBitmap(ctx: Context, uri: android.net.Uri, maxSide: Int = 1600): Bitmap? =
    runCatching { decodeScaledBitmap(ImageDecoder.createSource(ctx.contentResolver, uri), maxSide) }.getOrNull()

fun decodeScaledBitmap(file: File, maxSide: Int = 1600): Bitmap? =
    runCatching { decodeScaledBitmap(ImageDecoder.createSource(file), maxSide) }.getOrNull()
