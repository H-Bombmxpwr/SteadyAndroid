package com.hunter.steady.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.Tints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The tables in a picked file: the file itself, or the ones inside a ZIP. */
internal fun tables(bytes: ByteArray): List<ByteArray> {
    if (bytes.size < 4 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) return listOf(bytes)
    val out = mutableListOf<ByteArray>(); var room = 200L * 1024 * 1024 // no export is near this; a ZIP that unpacks past it isn't one
    java.util.zip.ZipInputStream(bytes.inputStream()).use { z ->
        while (true) { val e = z.nextEntry ?: break
            if (e.isDirectory || !e.name.endsWith(".csv", true)) continue
            val b = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
            while (true) { val n = z.read(buf); if (n < 0) break; room -= n; require(room > 0) { "That ZIP is too large to be an export." }; b.write(buf, 0, n) }
            out += b.toByteArray() }
    }
    return out
}

/** Pick another app's export, see what's in it, then add it. */
@Composable
fun OtherAppImportCard(vm: AppViewModel) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<OtherAppImport?>(null) }; var receipt by remember { mutableStateOf<OtherAppImport.Receipt?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }; var unit by remember { mutableStateOf(Units.use.weight) }; var busy by remember { mutableStateOf(false) }; var undoing by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true; problem = null; scope.launch {
            try { val (all, bad) = withContext(Dispatchers.IO) {
                    val files = uris.flatMap { u -> tables(ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() }) }; val read = files.mapNotNull { OtherAppImport.read(it) }
                    OtherAppImport().also { a -> read.forEach(a::add) } to files.size - read.size }
                if (all.isEmpty) problem = "That isn't an export Steady can read. It reads the files from Strong, Hevy and MyFitnessPal."
                else { found = all; if (bad > 0) problem = "$bad of the files couldn't be read and ${if (bad == 1) "was" else "were"} left out." }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { problem = "Couldn't open that file. ${e.message ?: ""}".trim() }
            busy = false }
    }
    @Composable fun line(label: String, value: String) = Row(Modifier.fillMaxWidth()) { Text(label, Modifier.weight(1f)); Text(value, fontWeight = FontWeight.Medium) }
    val f = found; val r = receipt
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("From another app")
        when {
            r != null -> {
                Text("Added", fontWeight = FontWeight.SemiBold)
                if (r.workouts > 0) line("Workouts", count(r.workouts)); if (r.sets > 0) line("Sets", count(r.sets)); if (r.foods > 0) line("Food entries", count(r.foods)); if (r.weights > 0) line("Weigh-ins", count(r.weights))
                if (r.isEmpty) Text("Nothing new to add."); if (r.alreadyThere > 0) line("Already here", count(r.alreadyThere))
                Row { if (!r.isEmpty) TextButton(onClick = { undoing = true }) { Text("Undo this import", color = Tints.danger) }; TextButton(onClick = { receipt = null; found = null; problem = null }) { Text("Import something else") } }
                if (!r.isEmpty) Dim("You can undo it until you leave this page.")
            }
            f != null -> {
                Text("From ${f.sources.joinToString(" and ") { it.label }}", fontWeight = FontWeight.SemiBold)
                if (f.workouts.isNotEmpty()) line("Workouts", count(f.workouts.size)); if (f.setCount > 0) line("Sets", count(f.setCount)); if (f.foods.isNotEmpty()) line("Food entries", count(f.foods.size)); if (f.weights.isNotEmpty()) line("Weigh-ins", count(f.weights.size))
                val d = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM); f.dates?.let { line("Dates", if (it.first == it.second) it.first.format(d) else "${it.first.format(d)} to ${it.second.format(d)}") }
                if (f.skipped > 0) line("Rows that couldn't be read", count(f.skipped))
                f.workouts.lastOrNull { it.lifts.isNotEmpty() }?.let { w -> Dim("For example, ${w.name} on ${w.start.toLocalDate().format(d)}: " + w.lifts.take(3).joinToString(", ") { l -> "${l.exercise} ${l.reps} reps" + (l.weight?.let { " × ${fmt(it)} ${(f.unit ?: unit).raw}" } ?: "") }) }
                if (f.hasWeights && f.unit == null) { Text("Weights are in"); ChoiceChips(WeightUnit.entries, unit, { if (it == WeightUnit.LB) "Pounds" else "Kilograms" }) { unit = it }; Dim("The file doesn't say, so check this against the numbers above.") }
                PrimaryButton(if (busy) "Adding…" else "Add to Steady", Modifier.fillMaxWidth(), !busy) { busy = true; scope.launch {
                    try { receipt = vm.repo.mutate { g -> f.apply(g.plan!!, unit, vm.tc, vm.exercises.exercises.map { it.n }) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { problem = "Nothing was added. ${e.message ?: ""}".trim() }
                    busy = false } }
                TextButton(onClick = { found = null; problem = null }) { Text("Choose different files") }
                Dim("A workout, meal or weigh-in you've already logged isn't added again.")
            }
            else -> {
                Dim("Bring your history from Strong, Hevy or MyFitnessPal. Files are read on this phone, and you'll see what's in them before anything is added.")
                OutlinedButton(onClick = { pick.launch(arrayOf("text/*", "application/zip", "application/octet-stream", "*/*")) }, enabled = !busy) { Text(if (busy) "Reading…" else "Choose files") }
                Dim("Strong: Settings, then Export Strong Data.\nHevy: Profile, Settings, Export & Import Data.\nMyFitnessPal: the ZIP its export page emails you, a Premium feature.")
            }
        }
        problem?.let { Text(it, color = Tints.warn, style = MaterialTheme.typography.bodySmall) }
    }
    if (undoing) AlertDialog(onDismissRequest = { undoing = false }, title = { Text("Undo this import?") }, text = { Text("Everything it added is taken out again.") },
        confirmButton = { TextButton(onClick = { undoing = false; val x = receipt; vm.mutatePlan { p, _ -> x?.takeBack(p) }; receipt = null; found = null }) { Text("Undo import") } }, dismissButton = { TextButton(onClick = { undoing = false }) { Text("Keep it") } })
}

private fun count(n: Int) = "%,d".format(n)
