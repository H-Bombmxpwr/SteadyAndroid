package com.hunter.steady.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.hunter.steady.domain.FoodItem
import com.hunter.steady.domain.SteadyGraph
import com.hunter.steady.domain.Portions
import com.hunter.steady.platform.BarcodeLookup
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.Dim
import com.hunter.steady.ui.components.EmptyState
import com.hunter.steady.ui.components.PrimaryButton
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Port of BarcodeScannerView.swift: reads only codes whose bounding box sits inside the central reticle,
 * throttles analysis (latest frame only), and suppresses repeats of the same code.
 */
@Composable
fun BarcodePath(vm: AppViewModel, g: SteadyGraph, onEnter: (code: String, camera: Boolean, name: String) -> Unit, onLog: (FoodItem, Double, Portions.LoggedUnit?) -> Unit) {
    val ctx = LocalContext.current; val plan = g.plan!!
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var code by remember { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf("") }
    var item by remember { mutableStateOf<FoodItem?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var missed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(code) {
        val c = code ?: return@LaunchedEffect
        status = "Looking up $c…"
        missed = null
        status = try { BarcodeLookup.find(c, g)?.let { item = it; null } ?: "It isn't in Open Food Facts or USDA's list. Photograph the label once and Steady will know it next time.".also { missed = c } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { missed = c; "Couldn't reach the food databases. Photographing the label works without a connection." }
    }
    val found = item
    if (found != null) { PortionPicker(found, plan.lastLogged(found.name), onCancel = { item = null; code = null }, onFix = code?.let { c -> { onEnter(c, true, found.name) } }) { grams, unit -> onLog(found, grams, unit) }; return }
    if (!granted) {
        EmptyState("Camera access needed to scan", "Steady uses the camera only while this screen is open. You can also type the barcode number.", "Allow camera" to { ask.launch(Manifest.permission.CAMERA) })
    } else {
        Box(Modifier.fillMaxWidth().height(260.dp)) {
            CameraScanner(onCode = { if (it != code) code = it }, onError = { status = it })
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width * 0.75f; val h = size.height * 0.4f
                drawRoundRect(Color.White, Offset((size.width - w) / 2, (size.height - h) / 2), Size(w, h), CornerRadius(24f), style = Stroke(6f))
            }
        }
    }
    status?.let { Text(it) }
    missed?.let { c -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PrimaryButton("Photograph the label", Modifier.weight(1f)) { onEnter(c, true, "") }; OutlinedButton(onClick = { onEnter(c, false, "") }) { Text("Type it in") } } }
    OutlinedTextField(manual, { if (it.all(Char::isDigit) && it.length <= 14) manual = it }, Modifier.fillMaxWidth(), label = { Text("Or type the barcode") }, singleLine = true)
    Button(onClick = { code = manual }, enabled = manual.length in 6..14) { Text("Look up") }
    Dim("Product data from Open Food Facts contributors (ODbL) and USDA FoodData Central.")
}

/**
 * Live scanner. The camera is bound to this composable's lifecycle and unbound in onDispose BEFORE the analysis
 * executor and ML Kit client are shut down. Previously it stayed bound to the Activity after the scanner left the
 * screen (e.g. right after a code was found), so CameraX kept posting frames to a shut-down executor / closed
 * scanner and the app crashed.
 */
@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
fun CameraScanner(onCode: (String) -> Unit, onError: (String) -> Unit, qr: Boolean = false) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latestOnCode by rememberUpdatedState(onCode)
    val latestOnError by rememberUpdatedState(onError)
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().run { if (qr) setBarcodeFormats(Barcode.FORMAT_QR_CODE) else setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8,
            Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E) }.build())
    }
    val active = remember { AtomicBoolean(true) }
    val provider = remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val analysis = remember { ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build() }
    val preview = remember { Preview.Builder().build() }
    val last = remember { object { var value: String? = null; var at = 0L } }
    DisposableEffect(Unit) {
        onDispose {
            active.set(false)
            analysis.clearAnalyzer()
            runCatching { provider.value?.unbind(preview, analysis) }
            runCatching { scanner.close() }
            executor.shutdown()
        }
    }
    AndroidView(factory = { c ->
        val view = PreviewView(c)
        preview.surfaceProvider = view.surfaceProvider
        analysis.setAnalyzer(executor) { proxy ->
            val media = proxy.image
            if (media == null || !active.get()) { proxy.close(); return@setAnalyzer }
            val rotation = proxy.imageInfo.rotationDegrees
            val image = try { InputImage.fromMediaImage(media, rotation) } catch (e: Exception) { proxy.close(); return@setAnalyzer }
            // Reticle in image coordinates (upright): central 75% × 40%.
            val upW = if (rotation % 180 == 0) proxy.width else proxy.height
            val upH = if (rotation % 180 == 0) proxy.height else proxy.width
            val rx0 = (upW * 0.125f).toInt(); val rx1 = (upW * 0.875f).toInt(); val ry0 = (upH * 0.3f).toInt(); val ry1 = (upH * 0.7f).toInt()
            try {
                scanner.process(image).addOnSuccessListener { codes -> // main thread
                    if (!active.get()) return@addOnSuccessListener
                    val inside = codes.firstOrNull { b -> qr || b.boundingBox?.let { it.centerX() in rx0..rx1 && it.centerY() in ry0..ry1 } == true }
                    val v = inside?.rawValue
                    val now = System.currentTimeMillis()
                    if (v != null && (v != last.value || now - last.at > 3000)) { last.value = v; last.at = now; latestOnCode(v) }
                }.addOnCompleteListener { proxy.close() }
            } catch (e: Exception) { proxy.close() } // scanner already closed while leaving the screen
        }
        val future = ProcessCameraProvider.getInstance(c)
        future.addListener({
            if (!active.get()) return@addListener
            val p = runCatching { future.get() }.getOrElse { latestOnError("Couldn't start the camera. Type the barcode number instead."); return@addListener }
            provider.value = p
            try {
                p.unbind(preview, analysis)
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) {
                latestOnError("Couldn't start the camera (${e.message ?: "unavailable"}). Type the barcode number instead.")
            }
        }, ContextCompat.getMainExecutor(c))
        view
    }, modifier = Modifier.fillMaxSize())
}
