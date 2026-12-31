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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hunter.steady.data.AndroidBackup
import com.hunter.steady.data.db.GraphMapper
import com.hunter.steady.domain.LegacyBackup
import com.hunter.steady.domain.SteadyGraph
import com.hunter.steady.platform.PhotoStore
import com.hunter.steady.platform.ProtectedArea
import com.hunter.steady.platform.Reminders
import com.hunter.steady.platform.SecretStore
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.LocalActivity
import com.hunter.steady.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

@Composable
fun DataSettings(vm: AppViewModel, g: SteadyGraph) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val activity = LocalActivity.current
    var includeCycle by remember { mutableStateOf(false) }; var includePhotos by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }; var status by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var legacyZone by remember { mutableStateOf(ZoneId.systemDefault().id) }
    var confirmErase by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch { status = runCatching { withContext(Dispatchers.IO) { val bytes = AndroidBackup.export(ctx, vm.repo.graph!!, includeCycle, includePhotos, password.ifBlank { null }, vm.social.forBackup())
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) } }; "Backup saved." }.getOrElse { "Export failed: ${it.message}" } }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
            val head = bytes.decodeToString(0, minOf(bytes.size, 4000))
            if (head.contains("\"steady-android\"")) {
                when (val r = AndroidBackup.read(bytes, password.ifBlank { null })) {
                    AndroidBackup.Read.NeedsPassword -> status = "This backup is password-protected. Type the password above and import again."
                    is AndroidBackup.Read.Bad -> status = r.why
                    is AndroidBackup.Read.Ok -> {
                        val c = r.archive.manifest.counts.filterValues { it > 0 }.entries.joinToString(", ") { "${it.value} ${it.key}" }
                        pendingImport = "Replace everything on this phone with this backup?\n$c" to {
                            scope.launch {
                                val store = PhotoStore(ctx)
                                r.archive.photos.forEach { (name, b64) -> runCatching { store.file(name).writeBytes(java.util.Base64.getDecoder().decode(b64)) } }
                                val graph = GraphMapper.toGraph(r.archive.rows)
                                vm.repo.mutate { cur -> cur.profile = graph.profile; cur.plan = graph.plan
                                    listOf(cur.savedMeals to graph.savedMeals).forEach { (a, b) -> a.clear(); a.addAll(b) }
                                    cur.assignments.clear(); cur.assignments.addAll(graph.assignments); cur.prepSessions.clear(); cur.prepSessions.addAll(graph.prepSessions)
                                    cur.batches.clear(); cur.batches.addAll(graph.batches); cur.purchases.clear(); cur.purchases.addAll(graph.purchases)
                                    cur.extras.clear(); cur.extras.addAll(graph.extras); cur.windows.clear(); cur.windows.addAll(graph.windows) }
                                // The same person on this phone, so friends don't have to add them again.
                                val friends = r.archive.friends?.let { kept -> try { if (vm.social.fromBackup(kept)) " Your friends are back too." else "" } catch (e: Exception) { " Friends couldn't come back: ${com.hunter.steady.platform.Social.words(e)} Import again to retry." } }.orEmpty()
                                status = "Restored.$friends Your AI key, PIN, Health Connect and reminders never travel in a backup, so set those again."
                            }
                        }
                    }
                }
            } else {
                runCatching { LegacyBackup.parse(bytes, ZoneId.of(legacyZone), vm.tc.now()) }.fold({ res ->
                    val rp = res.report
                    pendingImport = buildString {
                        appendLine("iPhone backup v${rp.version}: ${rp.days} days, ${rp.foods} foods, ${rp.workouts} workouts, ${rp.photos} photos, ${rp.presets} workouts, ${rp.schedule} schedule slots, ${rp.supplements} supplements.")
                        if (g.plan?.days?.isNotEmpty() == true) appendLine("This REPLACES the journal on this phone.")
                        appendLine("Not in this file (set up again):"); rp.missing.forEach { appendLine("• $it") }
                        rp.warnings.forEach { appendLine("⚠ $it") }
                    } to {
                        scope.launch {
                            val store = PhotoStore(ctx); res.photos.forEach { (n, b) -> store.file(n).writeBytes(b) }
                            vm.repo.mutate { cur -> cur.profile = res.graph.profile; cur.plan = res.graph.plan }
                            status = "Imported from iPhone. Your mode, daily targets and privacy settings weren't in the file, so check those."
                        }
                    }
                }, { status = it.message })
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Back up and restore")
        Text("Export", fontWeight = FontWeight.SemiBold)
        LabeledSwitch("Include progress photos", includePhotos, { on -> if (on) vm.lock.authenticate(activity, ProtectedArea.PHOTOS) { ok, _ -> if (ok) includePhotos = true } else includePhotos = false })
        LabeledSwitch("Include cycle log", includeCycle, { on -> if (on) vm.lock.authenticate(activity, ProtectedArea.CYCLE) { ok, _ -> if (ok) includeCycle = true } else includeCycle = false }, "Off by default, since the cycle log is meant to stay on this phone.")
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password (optional, recommended)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        Dim("A lost password can't be recovered. Without one the file is readable by anyone who gets it." + if (vm.social.state.collectAsState().value.on) " Your friends come back on a new phone only from a file with a password." else "")
        Button(onClick = { exportLauncher.launch("steady-backup-${vm.today}.json") }) { Text("Export backup") }
        Text("Import", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(legacyZone, { legacyZone = it }, Modifier.fillMaxWidth(), label = { Text("iPhone backup time zone (e.g. America/Chicago)") }, singleLine = true)
        Dim("Steady for iPhone backups (.75-backup.json) record days as midnight in the phone's zone. Pick the zone it was in so no day shifts.")
        OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }) { Text("Import a backup…") }
        status?.let { Text(it) }
        Text("Erase", fontWeight = FontWeight.SemiBold)
        OutlinedButton(onClick = { confirmErase = true }) { Text("Erase everything on this phone") }
    }
    pendingImport?.let { (msg, go) -> AlertDialog(onDismissRequest = { pendingImport = null }, title = { Text("Import preview") }, text = { Text(msg) },
        confirmButton = { TextButton(onClick = { pendingImport = null; go() }) { Text("Import") } }, dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } }) }
    if (confirmErase) AlertDialog(onDismissRequest = { confirmErase = false }, title = { Text("Erase everything?") },
        text = { Text("Deletes the journal, photos, recipes, plans, reminders, settings, AI key and PIN from this phone. It can't be undone. Export first if you might want it back." + if (vm.social.state.value.on) "\n\nThis phone also leaves Friends. If it's your only phone, that deletes your messages and posts from the server, and friends would have to add you again." else "") },
        confirmButton = { TextButton(onClick = { confirmErase = false; scope.launch {
            vm.social.forget(); Reminders.cancelAll(ctx); PhotoStore(ctx).dir.deleteRecursively(); com.hunter.steady.platform.AutoBackup(ctx).stop(); SecretStore(ctx).clearAll(); vm.lock.clearPin(); vm.settingsStore.clear(); vm.repo.eraseAll()
            ctx.cacheDir.deleteRecursively() } }) { Text("Erase") } }, dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Cancel") } })
}

/** One a day, locked, to a folder you pick. */
@Composable
fun DailyBackup(vm: AppViewModel) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val auto = remember { com.hunter.steady.platform.AutoBackup(ctx) }
    var state by remember { mutableStateOf(auto.state()) }; var password by remember { mutableStateOf("") }; var note by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    fun now() { busy = true; scope.launch { vm.repo.graph?.let { auto.run(it, vm.today) }; state = auto.state(); busy = false } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        if (runCatching { auto.choose(uri, password) }.getOrDefault(false)) { password = ""; note = null; now() } else note = "This phone couldn't keep the password, so daily backups weren't turned on." }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Daily backup")
        if (state.folder == null) {
            Dim("Once a day, when you open Steady, a locked backup goes to a folder you pick. A folder that syncs keeps it safe if you lose this phone.")
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password for these backups") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            OutlinedButton(onClick = { pick.launch(null) }, enabled = password.length >= 4) { Text("Choose a folder") }
            Dim("Write the password down. Without it, nobody can open these backups, including you.")
        } else {
            Text("Going to ${state.folder}"); Dim(if (state.last == 0L) "No backup yet." else "Last one " + java.time.Instant.ofEpochMilli(state.last).atZone(ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a")) + ". Steady keeps the newest five.")
            Row { TextButton(onClick = ::now, enabled = !busy) { Text(if (busy) "Backing up…" else "Back up now") }; TextButton(onClick = { auto.stop(); state = auto.state() }) { Text("Turn off") } }
            Dim("The cycle log and progress photos aren't in these. To keep those too, export a backup below.")
        }
        (note ?: state.problem)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}
