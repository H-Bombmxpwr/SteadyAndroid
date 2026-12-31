package com.hunter.steady.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * The square kept out of a [width] by [height] photo: centered on [x], [y] in the photo's own pixels, and as big as fits
 * at [zoom] 1. Always inside the photo. Moves are in widths of the square, so how big it's drawn doesn't matter.
 */
data class Crop(val width: Int, val height: Int, val zoom: Float = 1f, val x: Float = width / 2f, val y: Float = height / 2f) {
    val side get() = minOf(width, height) / zoom
    val left get() = x - side / 2
    val top get() = y - side / 2

    /** The photo follows the finger, so the square goes the other way. */
    fun dragged(dx: Float, dy: Float) = copy(x = x - dx * side, y = y - dy * side).inside()
    /** Keeps what's at [atX], [atY] from the middle where it is, as under two fingers. */
    fun zoomed(to: Float, atX: Float = 0f, atY: Float = 0f): Crop {
        val new = copy(zoom = to.coerceIn(1f, MAX))
        return new.copy(x = x + atX * (side - new.side), y = y + atY * (side - new.side)).inside()
    }
    private fun inside(): Crop { val half = side / 2; return copy(x = x.coerceIn(half, maxOf(half, width - half)), y = y.coerceIn(half, maxOf(half, height - half))) }

    companion object { const val MAX = 5f }
}

/** Cut out and brought down to [size] pixels a side, by halves so small photos stay smooth. */
fun Bitmap.cropped(crop: Crop, size: Int): Bitmap {
    val side = crop.side.toInt().coerceIn(1, minOf(width, height))
    var b = Bitmap.createBitmap(this, crop.left.toInt().coerceIn(0, width - side), crop.top.toInt().coerceIn(0, height - side), side, side)
    while (b.width >= size * 2) b = Bitmap.createScaledBitmap(b, b.width / 2, b.width / 2, true)
    return Bitmap.createScaledBitmap(b, size, size, true)
}

/** Choosing which part of a photo is the face friends see. Drag it, and pinch or slide to zoom. */
@Composable
fun CropPhoto(photo: Bitmap, onCancel: () -> Unit, onDone: (Crop) -> Unit) {
    var crop by remember(photo) { mutableStateOf(Crop(photo.width, photo.height)) }; val image = remember(photo) { photo.asImageBitmap() }
    Dialog(onCancel, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Move and zoom", Modifier.padding(top = 20.dp), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Friends see what's in the circle.", Modifier.padding(4.dp), color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.bodyMedium)
            Canvas(Modifier.weight(1f).fillMaxWidth().clipToBounds().semantics { contentDescription = "Your photo. Drag to move it." }.pointerInput(photo) {
                detectTransformGestures { at, pan, by, _ -> val d = circle(Size(size.width.toFloat(), size.height.toFloat())).width
                    crop = crop.dragged(pan.x / d, pan.y / d).let { it.zoomed(it.zoom * by, (at.x - size.width / 2f) / d, (at.y - size.height / 2f) / d) } }
            }) {
                val hole = circle(size); val scale = hole.width / crop.side
                withTransform({ translate(hole.left - crop.left * scale, hole.top - crop.top * scale); scale(scale, scale, Offset.Zero) }) { drawImage(image, filterQuality = FilterQuality.Medium) }
                drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, size)); addOval(hole) }, Color.Black.copy(alpha = .6f))
                drawOval(Color.White, hole.topLeft, hole.size, style = Stroke(2.dp.toPx()))
            }
            Slider(crop.zoom, { crop = crop.zoomed(it) }, Modifier.padding(horizontal = 32.dp, vertical = 8.dp).semantics { contentDescription = "Zoom" }, valueRange = 1f..Crop.MAX)
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onCancel) { Text("Cancel", color = Color.White) }; Button({ onDone(crop) }) { Text("Use photo") }
            }
        }
    }
}
/** Where the circle goes: as big as fits, with a little room around it. */
private fun circle(area: Size): Rect { val d = minOf(area.width, area.height) * .88f; return Rect(Offset((area.width - d) / 2, (area.height - d) / 2), Size(d, d)) }
