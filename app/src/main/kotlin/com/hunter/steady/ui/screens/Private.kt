package com.hunter.steady.ui.screens

import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.hunter.steady.domain.*
import com.hunter.steady.platform.PhotoStore
import com.hunter.steady.platform.ProtectedArea
import com.hunter.steady.platform.Timelapse
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.LocalActivity
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.Tints
import kotlinx.coroutines.launch

/** Blocks screenshots and blanks the Recents thumbnail while a private area is on screen. */
@Composable
fun SecureWindow() {
    val activity = LocalActivity.current
    DisposableEffect(Unit) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** A protected area's gate: device auth (biometric/credential) or the backup PIN. Deep links can't skip it. */
@Composable
fun LockGate(vm: AppViewModel, area: ProtectedArea, enabled: Boolean, title: String, close: () -> Unit, content: @Composable () -> Unit) {
    SecureWindow()
    val unlocked by vm.lock.unlocked.collectAsState()
    if (!enabled || area in unlocked) { content(); return }
    val activity = LocalActivity.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (vm.lock.deviceAuthAvailable()) vm.lock.authenticate(activity, area) { ok, m -> if (!ok) error = m } }
    Scaffold(topBar = { BackTopBar(title, close) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Default.Lock, null, Modifier.size(48.dp)); Spacer(Modifier.height(12.dp))
            Text("$title is locked", style = MaterialTheme.typography.titleLarge)
            error?.let { Dim(it) }
            if (vm.lock.deviceAuthAvailable()) Button(onClick = { vm.lock.authenticate(activity, area) { ok, m -> if (!ok) error = m } }) { Text("Unlock") }
            if (vm.lock.hasPin) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(pin, { if (it.length <= 8 && it.all(Char::isDigit)) pin = it }, label = { Text("Steady PIN") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                val wait = vm.lock.throttleSeconds()
                TextButton(enabled = pin.length >= 4 && wait == 0L, onClick = { if (!vm.lock.verifyPin(pin, area)) { error = "Wrong PIN."; pin = "" } }) {
                    Text(if (wait > 0) "Try again in ${wait}s" else "Unlock with PIN")
                }
            }
            if (!vm.lock.deviceAuthAvailable() && !vm.lock.hasPin) Dim("This phone has no screen lock and no Steady PIN. Set one in Settings → Privacy, or turn this lock off there.")
        }
    }
}

@Composable
fun PhotosScreen(vm: AppViewModel, g: SteadyGraph, close: () -> Unit) = LockGate(vm, ProtectedArea.PHOTOS, vm.settings.value.lockPhotos, "Photos", close) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val store = remember { PhotoStore(ctx) }
    val entries = g.plan!!.days.flatMap { d -> d.photos.map { d.date to it } }.sortedByDescending { it.second.createdAt }
    var detail by remember { mutableStateOf<PhotoEntry?>(null) }
    val compare = remember { mutableStateListOf<String>() }
    var comparing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val pendingFile = remember { mutableStateOf<java.io.File?>(null) }
    fun add(bytes: ByteArray) { val name = store.save(bytes); vm.mutatePlan { p, _ -> p.ensureDay(vm.today).photos.add(PhotoEntry(filename = name, createdAt = vm.tc.now())) } }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingFile.value; if (ok && f != null) add(f.readBytes()); f?.delete()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { u -> ctx.contentResolver.openInputStream(u)?.use { add(it.readBytes()) } } }
    val d = detail
    if (d != null) {
        Scaffold(topBar = {
            BackTopBar("Photo", { detail = null }) {
                IconButton(onClick = { store.delete(d.filename); vm.mutatePlan { p, _ -> p.days.forEach { it.photos.removeAll { x -> x.id == d.id } } }; detail = null }) { Icon(Icons.Default.Delete, "Delete photo") }
                IconButton(onClick = { store.share(ctx, d.filename) }) { Icon(Icons.Default.Share, "Export photo") }
            }
        }) { pad ->
            store.load(d.filename, 2048)?.let { Image(it.asImageBitmap(), "Progress photo", Modifier.padding(pad).fillMaxSize()) }
        }
        return@LockGate
    }
    if (comparing && compare.size == 2) {
        Scaffold(topBar = { BackTopBar("Compare", { comparing = false; compare.clear() }) }) { pad ->
            Row(Modifier.padding(pad).fillMaxSize()) { compare.forEach { f -> store.load(f, 1024)?.let { Image(it.asImageBitmap(), "Comparison photo", Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Fit) } } }
        }
        return@LockGate
    }
    Scaffold(topBar = { BackTopBar("Progress photos", close) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { val f = store.tempCaptureFile(); pendingFile.value = f; camera.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)) }) { Icon(Icons.Default.PhotoCamera, null); Text(" Take") }
                OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Import") }
                OutlinedButton(enabled = compare.size == 2, onClick = { comparing = true }) { Text("Compare") }
            }
            Dim("Stored only inside Steady — never added to your gallery. Excluded from Android backup.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                val p = progress
                if (p == null) OutlinedButton(enabled = entries.size >= 2, onClick = {
                    job = scope.launch {
                        progress = 0f
                        val r = Timelapse.make(ctx, entries.map { it.second }.sortedBy { it.createdAt }.map { store.file(it.filename) }) { progress = it }
                        progress = null
                        r.onSuccess { store.shareFile(ctx, it, "video/mp4") }.onFailure { vm.messages.post("Timelapse failed: ${it.message}") }
                    }
                }) { Text("Make timelapse") }
                else { LinearProgressIndicator(progress = { p }, Modifier.weight(1f)); TextButton(onClick = { job?.cancel(); progress = null }) { Text("Cancel") } }
            }
            if (entries.isEmpty()) EmptyState("No photos yet", "Take one today to start your timeline.")
            LazyVerticalGrid(GridCells.Adaptive(110.dp)) {
                items(entries, key = { it.second.id }) { (date, e) ->
                    val selected = e.filename in compare
                    Box(Modifier.padding(4.dp).aspectRatio(0.75f).clickable { detail = e }) {
                        store.thumbnail(e.filename)?.let { Image(it.asImageBitmap(), "Photo from $date", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        Checkbox(selected, { on -> if (on) { if (compare.size >= 2) compare.removeAt(0); compare.add(e.filename) } else compare.remove(e.filename) }, Modifier.align(Alignment.TopEnd))
                        Text("$date", Modifier.align(Alignment.BottomStart).padding(4.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
fun CycleScreen(vm: AppViewModel, g: SteadyGraph, close: () -> Unit) = LockGate(vm, ProtectedArea.CYCLE, vm.settings.value.lockCycle, "Cycle", close) {
    val plan = g.plan!!; val status = CycleEngine.status(plan.cycles, vm.today)
    var confirmErase by remember { mutableStateOf(false) }
    Scaffold(topBar = { BackTopBar("Cycle", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                SteadyCard(tint = Tints.photo) {
                    if (status == null) Text("Log your last period to see where you are.")
                    else {
                        Text("Day ${status.dayOfCycle} · ${status.phase.label}", fontWeight = FontWeight.Bold)
                        Text(status.phase.note)
                        status.daysUntilNext(vm.today)?.let { Dim("Next period predicted in about $it days" + if (status.isEstimate) " (estimate — using a 28-day default until there's more history)" else " · ${status.cycleLength}-day average") }
                        if (status.phase == CyclePhase.LUTEAL) Dim("Fluid guidance is nudged up 5% this phase.")
                    }
                }
            }
            val ongoing = plan.cycles.firstOrNull { it.isOngoing }
            item {
                if (ongoing == null) Button(onClick = { vm.mutatePlan { p, _ -> p.cycles.add(CycleEntry(startDate = vm.today, createdAt = vm.tc.now())) } }, Modifier.fillMaxWidth()) { Text("Period started today") }
                else Button(onClick = { vm.mutatePlan { p, _ -> p.cycles.firstOrNull { it.id == ongoing.id }?.endDate = vm.today } }, Modifier.fillMaxWidth()) { Text("Period ended today") }
            }
            if (ongoing != null) item {
                Text("Flow"); ChoiceChips(CycleFlow.entries, ongoing.flow, { it.label }) { f -> vm.mutatePlan { p, _ -> p.cycles.firstOrNull { it.id == ongoing.id }?.flow = f } }
                Text("Symptoms"); CycleSymptom.all.forEach { s -> LabeledSwitch(s, s in ongoing.symptoms, { on -> vm.mutatePlan { p, _ -> p.cycles.firstOrNull { it.id == ongoing.id }?.symptoms?.let { l -> if (on) l.add(s) else l.remove(s) } } }) }
            }
            item { SectionHeader("History", Icons.Default.History) }
            plan.cycles.sortedByDescending { it.startDate }.forEach { c -> item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${c.startDate}" + (c.periodLength?.let { " · $it days" } ?: " · ongoing") + " · ${c.flow.label}", Modifier.weight(1f))
                    IconButton(onClick = { vm.mutatePlan { p, _ -> p.cycles.removeAll { it.id == c.id } } }) { Icon(Icons.Default.Delete, "Delete") }
                }
            } }
            item { Dim("Stored only on this phone. Never sent to AI, Friends, Health Connect or weather services, and excluded from backups.") }
            item { OutlinedButton(onClick = { confirmErase = true }, Modifier.fillMaxWidth()) { Text("Erase all cycle data") } }
        }
    }
    if (confirmErase) AlertDialog(onDismissRequest = { confirmErase = false }, title = { Text("Erase cycle data?") }, text = { Text("Every logged period is deleted from this phone. This can't be undone.") },
        confirmButton = { TextButton(onClick = { vm.mutatePlan { p, _ -> p.cycles.clear() }; confirmErase = false }) { Text("Erase") } }, dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Cancel") } })
}
