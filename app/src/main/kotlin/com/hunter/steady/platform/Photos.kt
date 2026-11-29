package com.hunter.steady.platform

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Private progress photos: `noBackupFilesDir/photos` — app-sandboxed, never in MediaStore, excluded from cloud
 * backup and device transfer. Filenames are generated (never trusted from a backup). Thumbnails are decoded with
 * sampling and cached in a small bounded LRU that is cleared when the photos area re-locks.
 */
class PhotoStore(private val context: Context) {
    val dir = File(context.noBackupFilesDir, "photos").apply { mkdirs() }
    fun file(name: String) = File(dir, File(name).name) // strip any path component
    fun save(bytes: ByteArray): String {
        require(bytes.size in 1..(30 * 1024 * 1024)) { "Photo is empty or too large" }
        val name = "${UUID.randomUUID()}.jpg"; File(dir, name).writeBytes(bytes); return name
    }
    fun delete(name: String) { file(name).delete(); cache.remove(name) }
    fun tempCaptureFile(): File = File(File(context.cacheDir, "capture").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")

    fun load(name: String, maxDim: Int): Bitmap? {
        val f = file(name); if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1; while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
    fun thumbnail(name: String): Bitmap? = cache.get(name) ?: load(name, 320)?.also { cache.put(name, it) }

    /** Explicit export only: a temporary copy in cache shared through a scoped, read-only FileProvider grant. */
    fun share(ctx: Context, name: String) {
        val out = File(File(ctx.cacheDir, "share").apply { mkdirs() }, "steady-photo.jpg"); file(name).copyTo(out, overwrite = true)
        shareFile(ctx, out, "image/jpeg")
    }
    fun shareFile(ctx: Context, f: File, mime: String) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Export").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    companion object { val cache = LruCache<String, Bitmap>(24); fun clearCache() = cache.evictAll() }
}

/** Local MP4 timelapse with Media3 Transformer: ordered stills, normalised size, progress, cancel, cleanup on failure. */
object Timelapse {
    suspend fun make(context: Context, files: List<File>, onProgress: (Float) -> Unit): Result<File> = withContext(Dispatchers.Main) {
        val out = File(File(context.cacheDir, "share").apply { mkdirs() }, "steady-timelapse.mp4"); out.delete()
        val present = Presentation.createForWidthAndHeight(1080, 1440, Presentation.LAYOUT_SCALE_TO_FIT)
        val items = files.filter { it.exists() }.map { f ->
            EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(f)).setImageDurationMs(400).build())
                .setFrameRate(30).setEffects(Effects(emptyList(), listOf(present))).build()
        }
        if (items.size < 2) return@withContext Result.failure(IllegalStateException("Need at least two photos"))
        val composition = Composition.Builder(EditedMediaItemSequence.Builder(items).build()).build()
        val handler = Handler(Looper.getMainLooper())
        suspendCancellableCoroutine { cont ->
            lateinit var transformer: Transformer
            val holder = ProgressHolder()
            val poll = object : Runnable { override fun run() {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                handler.postDelayed(this, 250)
            } }
            transformer = Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264).addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { handler.removeCallbacks(poll); if (cont.isActive) cont.resume(Result.success(out)) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacks(poll); out.delete(); if (cont.isActive) cont.resume(Result.failure(exportException))
                }
            }).build()
            cont.invokeOnCancellation { handler.post { transformer.cancel(); handler.removeCallbacks(poll); out.delete() } }
            transformer.start(composition, out.path); handler.post(poll)
        }
    }
}
