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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.hunter.steady.domain.FoodItem
import com.hunter.steady.platform.OpenFoodFacts
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.Dim
import com.hunter.steady.ui.components.EmptyState
import java.util.concurrent.Executors

/**
 * Port of BarcodeScannerView.swift: reads only codes whose bounding box sits inside the central reticle,
 * throttles analysis (latest frame only), and suppresses repeats of the same code.
 */
@Composable
fun BarcodePath(vm: AppViewModel, onLog: (FoodItem, Double) -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var code by remember { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf("") }
    var item by remember { mutableStateOf<FoodItem?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(code) {
        val c = code ?: return@LaunchedEffect
        status = "Looking up $c…"
        status = try { OpenFoodFacts.lookup(c)?.let { item = it; null } ?: "No product found for $c. Try search or Custom." } catch (e: Exception) { e.message }
    }
    val found = item
    if (found != null) { PortionPicker(found, onCancel = { item = null; code = null }) { onLog(found, it) }; return }
    if (!granted) {
        EmptyState("Camera access needed to scan", "Steady uses the camera only while this screen is open. You can also type the barcode number.", "Allow camera" to { ask.launch(Manifest.permission.CAMERA) })
    } else {
        Box(Modifier.fillMaxWidth().height(260.dp)) {
            CameraScanner { if (it != code) code = it }
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width * 0.75f; val h = size.height * 0.4f
                drawRoundRect(Color.White, Offset((size.width - w) / 2, (size.height - h) / 2), Size(w, h), CornerRadius(24f), style = Stroke(6f))
            }
        }
    }
    status?.let { Text(it) }
    OutlinedTextField(manual, { if (it.all(Char::isDigit) && it.length <= 14) manual = it }, Modifier.fillMaxWidth(), label = { Text("Or type the barcode") }, singleLine = true)
    Button(onClick = { code = manual }, enabled = manual.length in 6..14) { Text("Look up") }
    Dim("Product data © Open Food Facts contributors, ODbL.")
}

@Composable
private fun CameraScanner(onCode: (String) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8,
            Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E).build())
    }
    var lastValue by remember { mutableStateOf<String?>(null) }
    var lastAt by remember { mutableLongStateOf(0L) }
    DisposableEffect(Unit) { onDispose { scanner.close(); executor.shutdown() } }
    AndroidView(factory = { c ->
        val view = PreviewView(c)
        val providerFuture = ProcessCameraProvider.getInstance(c)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (media == null) { proxy.close(); return@setAnalyzer }
                val rotation = proxy.imageInfo.rotationDegrees
                val image = InputImage.fromMediaImage(media, rotation)
                // Reticle in image coordinates (upright): central 75% × 40%.
                val upW = if (rotation % 180 == 0) proxy.width else proxy.height
                val upH = if (rotation % 180 == 0) proxy.height else proxy.width
                val rx0 = upW * 0.125f; val rx1 = upW * 0.875f; val ry0 = upH * 0.3f; val ry1 = upH * 0.7f
                scanner.process(image).addOnSuccessListener { codes ->
                    val inside = codes.firstOrNull { b -> b.boundingBox?.let { it.centerX() in rx0.toInt()..rx1.toInt() && it.centerY() in ry0.toInt()..ry1.toInt() } == true }
                    val v = inside?.rawValue
                    val now = System.currentTimeMillis()
                    if (v != null && (v != lastValue || now - lastAt > 3000)) { lastValue = v; lastAt = now; ContextCompat.getMainExecutor(c).execute { onCode(v) } }
                }.addOnCompleteListener { proxy.close() }
            }
            provider.unbindAll()
            runCatching { provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis) }
        }, ContextCompat.getMainExecutor(c))
        view
    }, modifier = Modifier.fillMaxSize())
}
