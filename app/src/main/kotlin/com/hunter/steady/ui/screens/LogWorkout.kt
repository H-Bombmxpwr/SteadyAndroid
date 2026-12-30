package com.hunter.steady.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hunter.steady.data.DraftSet
import com.hunter.steady.data.WorkoutDraft
import com.hunter.steady.data.WorkoutDrafts
import com.hunter.steady.domain.*
import com.hunter.steady.platform.Reminders
import com.hunter.steady.platform.RestTimer
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.UndoCenter
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.Tints
import com.hunter.steady.ui.theme.readout
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Log a workout in full (or edit one), with progressive overload built in: pick a built workout (or open today's
 * scheduled one — it preloads automatically) and each exercise comes in at its suggested next step, with last time's
 * numbers and the coaching note beside it. Tick each set as it's done and the rest between sets times itself. Change
 * anything for today; if it differs from the built workout you can save today's numbers back to it as the new targets.
 */
@Composable
fun LogWorkoutScreen(vm: AppViewModel, g: SteadyGraph, date: LocalDate, editId: String?, close: () -> Unit, named: String? = null) {
    val plan = g.plan!!; val s by vm.settings.collectAsState(); val haptic = LocalHapticFeedback.current; val focus = LocalFocusManager.current
    val existing = editId?.let { id -> plan.dayLog(date)?.workouts?.firstOrNull { it.id == id } }
    // The session this is for (new log only): the one tapped, or today's first that matches a built workout.
    val scheduled = remember { if (existing != null) null else plan.allSessions(date, vm.tc.zone)
        .filter { !it.completed && plan.dayLog(date)?.isWorkoutSkipped(it.skipKey) != true }
        .let { all -> if (named != null) all.firstOrNull { it.name.equals(named, true) } else all.firstOrNull { WorkoutLogging.presetFor(it.name, plan) != null } } }
    val ctx = LocalContext.current
    // A workout in progress when Android killed the app comes back exactly as it was (see WorkoutDrafts).
    val draft = remember { WorkoutDrafts.load(ctx)?.takeIf { it.matches(date, editId) && (named == null || it.name.isBlank() || it.name.equals(named, true)) } }
    var name by remember { mutableStateOf(draft?.name ?: existing?.name ?: named ?: "") }
    var minutes by remember { mutableIntStateOf(draft?.minutes ?: existing?.minutes ?: 45) }
    var cat by remember { mutableStateOf(draft?.categoryValue ?: existing?.category ?: WorkoutCategory.STRENGTH) }
    var intensity by remember { mutableStateOf(draft?.intensityValue ?: existing?.intensity ?: WorkoutIntensity.MODERATE) }
    var start by remember { mutableIntStateOf(draft?.start ?: existing?.minutesOfDay(vm.tc.zone) ?: vm.tc.minutesOfDay(vm.tc.now())) }
    var outdoor by remember { mutableStateOf(draft?.outdoor ?: existing?.outdoor ?: false) }
    val sets = remember { mutableStateListOf<SetLog>().apply {
        if (draft != null) draft.sets.forEach { add(it.toSet()) } else existing?.sets?.sortedBy { it.setIndex }?.forEach { add(it) } } }
    /** Sets ticked off, by id, and exercises (lowercase) with a rest of their own. */
    val done = remember { mutableStateMapOf<String, Boolean>().apply { draft?.sets?.forEach { if (it.done) put(it.id, true) } } }
    val rests = remember { mutableStateMapOf<String, Int>().apply { draft?.rests?.let(::putAll) } }
    var presetId by remember { mutableStateOf(draft?.presetId) }
    var saveToPreset by remember { mutableStateOf(draft?.saveToPreset ?: false) }
    var picking by remember { mutableStateOf(false) }
    // Workout timer: starting a new workout today starts the clock; Length and Started follow it until you stop it
    // or set them by hand.
    val timeable = existing == null && date == vm.today
    var timerStartedAt by remember { mutableStateOf(if (draft != null) draft.timerStartedAt else if (timeable) System.currentTimeMillis() else null) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timerStartedAt) { while (timerStartedAt != null) { nowMs = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    val elapsedMs = timerStartedAt?.let { (nowMs - it).coerceAtLeast(0) }
    fun timedMinutes() = timerStartedAt?.let { (((System.currentTimeMillis() - it) / 60_000.0) + 0.5).toInt().coerceAtLeast(1) }
    fun timedStart() = timerStartedAt?.let { vm.tc.minutesOfDay(java.time.Instant.ofEpochMilli(it)) }
    var confirmDiscard by remember { mutableStateOf(false) }; var confirmUnticked by remember { mutableStateOf(false) }
    val finished = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    fun finish() { synchronized(WorkoutDrafts) { finished.set(true); WorkoutDrafts.clear(ctx) }; RestTimer.stop(ctx); close() }
    fun leave() { if (existing == null && timerStartedAt != null) confirmDiscard = true else finish() }
    if (confirmDiscard) AlertDialog(onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard this workout?") }, text = { Text("Your sets and timer won't be saved.") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; finish() }) { Text("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep logging") } })

    fun load(p: WorkoutPreset) {
        presetId = p.id; name = p.name; minutes = p.defaultMinutes; cat = p.category; outdoor = p.outdoor; saveToPreset = false
        sets.clear(); done.clear(); rests.clear(); p.exercises.forEach { e -> e.restSeconds?.let { rests[e.name.trim().lowercase()] = it } }
        sets.addAll(WorkoutLogging.plannedSets(p, plan, vm.exercises, vm.tc.now(), before = date))
    }
    LaunchedEffect(Unit) {
        RestTimer.restore(ctx)
        if (draft == null && presetId == null) {
            if (existing == null && scheduled != null) {
                WorkoutLogging.presetFor(scheduled.name, plan)?.let { load(it) }
                name = scheduled.name; cat = scheduled.category; start = scheduled.startMinutes; minutes = scheduled.minutes; intensity = scheduled.intensity
            } else if (existing != null) {
                val p = WorkoutLogging.presetFor(existing.name, plan)
                // A session checked off as "Done" from the day view has no sets yet — preload it so it can be filled in.
                if (p != null && existing.sets.isEmpty()) { val keepMinutes = existing.minutes; load(p); minutes = keepMinutes }
                else if (p != null) presetId = p.id
            } else if (named != null) WorkoutLogging.presetFor(named, plan)?.let { load(it) }
        }
        // Save the in-progress workout to disk on every change so it survives the app being killed.
        fun snapshot() = WorkoutDraft(date.toString(), editId, name, minutes, cat.name, intensity.name, start, outdoor, presetId,
            saveToPreset, timerStartedAt, sets.map { DraftSet.of(it, done[it.id] == true) }, rests.toMap())
        val initial = snapshot()
        snapshotFlow { snapshot() }.collect { d ->
            if (d != initial || d.timerStartedAt != null || draft != null)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { synchronized(WorkoutDrafts) { if (!finished.get()) WorkoutDrafts.save(ctx, d) } }
        }
    }
    if (picking) { ExercisePicker(vm, g, { picking = false }) { n -> sets.add(SetLog(exerciseName = n, setIndex = 0, reps = 10, createdAt = vm.tc.now())); picking = false }; return }

    val preset = presetId?.let { id -> plan.presets.firstOrNull { it.id == id } }
    val exerciseOrder = sets.map { it.exerciseName }.distinctBy { it.lowercase() }
    fun of(ex: String) = sets.filter { it.exerciseName.equals(ex, true) }
    val groups = exerciseOrder.map { of(it).firstOrNull()?.superset }; val labels = Superset.labels(groups)
    fun regroup(ids: List<String?>) { sets.forEachIndexed { i, x -> val id = ids[exerciseOrder.indexOfFirst { it.equals(x.exerciseName, true) }]; if (x.superset != id) sets[i] = x.copy(superset = id) } }
    val bests = remember { LiftHistory.all(plan, before = date).associate { it.name.lowercase() to it.best?.oneRepMax } }
    // Asked the first time a rest starts, which is when it makes sense.
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var asked by remember { mutableStateOf(false) }

    fun tick(set: SetLog, previous: Progression.LoggedSet?) {
        val i = sets.indexOfFirst { it.id == set.id }; if (i < 0) return
        if (done[set.id] == true) { done.remove(set.id); return }
        // An empty box shows last time's number, so ticking it means that.
        if (set.reps == 0) { if (previous == null) return; sets[i] = set.copy(reps = previous.reps, weightLbs = set.weightLbs ?: previous.weight) }
        focus.clearFocus(); done[set.id] = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val e = exerciseOrder.indexOfFirst { it.equals(set.exerciseName, true) }
        val all = exerciseOrder.mapIndexed { n, ex -> RestRules.Exercise(groups[n], of(ex).map { RestRules.DoneSet(it.type, done[it.id] == true) }) }
        val next = RestRules.after(of(set.exerciseName).indexOfFirst { it.id == set.id }, e, all)
        if (!next.rest || !s.restAuto || date != vm.today) { RestTimer.stop(ctx); return }
        RestTimer.start(ctx, rests[set.exerciseName.trim().lowercase()] ?: s.restSeconds, next.exercise?.let { n -> exerciseOrder[n] + (next.set?.let { " · set ${it + 1}" } ?: "") } ?: "")
        if (!asked && Build.VERSION.SDK_INT >= 33 && !Reminders.canPost(ctx)) { asked = true; askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    fun save(onlyTicked: Boolean) {
        // Renumber per exercise so set order matches what's on screen.
        val counters = mutableMapOf<String, Int>()
        val final = sets.filter { it.reps > 0 && (!onlyTicked || done[it.id] == true) }.map { x -> val k = x.exerciseName.lowercase(); val n = counters.getOrDefault(k, 0); counters[k] = n + 1; x.copy(setIndex = n) }
        val writeBack = saveToPreset && preset != null
        val length = timedMinutes() ?: minutes; val startedAt = timedStart() ?: start; val title = name.trim(); val ownRests = rests.toMap()
        val sessionKey = scheduled?.takeIf { title.equals(it.name.trim(), true) }?.skipKey
        val log = existing?.id ?: newId()
        vm.mutatePlan { p, _ ->
            val d = p.ensureDay(date)
            val w = d.workouts.firstOrNull { it.id == log } ?: WorkoutLog(id = log, name = title, minutes = length, createdAt = vm.tc.now()).also { d.workouts.add(it) }
            w.name = title; w.minutes = length; w.category = cat; w.intensity = intensity; w.outdoor = outdoor
            w.startHour = startedAt / 60; w.startMinute = startedAt % 60
            if (existing == null && sessionKey != null && !d.isCheckedOff(scheduled!!)) w.scheduledKey = sessionKey
            w.sets.clear(); w.sets.addAll(final)
            if (writeBack) p.presets.firstOrNull { it.id == preset!!.id }?.let { WorkoutLogging.saveToPreset(it, final, ownRests) }
        }
        if (existing == null) vm.undo.add(UndoCenter.Kind.WORKOUT, name = title) { gr -> gr.plan?.dayLog(date)?.workouts?.removeAll { it.id == log } }
        if (writeBack) vm.messages.post("Saved new targets to ${preset!!.name}")
        finish()
    }
    val unticked = sets.count { it.reps > 0 && done[it.id] != true }
    if (confirmUnticked) AlertDialog(onDismissRequest = { confirmUnticked = false }, title = { Text(if (unticked == 1) "1 set isn't ticked" else "$unticked sets aren't ticked") }, text = { Text("Log only the ones you ticked, or all of them?") },
        confirmButton = { TextButton(onClick = { confirmUnticked = false; save(true) }) { Text("Only ticked") } }, dismissButton = { TextButton(onClick = { confirmUnticked = false; save(false) }) { Text("All of them") } })

    SkyScaffold(topBar = { BackTopBar(if (existing == null) "Log workout" else "Edit workout", { leave() }) }, bottomBar = { RestBar() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                SteadyCard(tint = Tints.workout) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (elapsedMs != null) {
                            Column(Modifier.weight(1f)) { Text(elapsedText(elapsedMs), style = readout(30)); Dim("Started ${ClockText.format(timedStart() ?: start)} · saves as the workout's length") }
                            TextButton(onClick = { minutes = timedMinutes() ?: minutes; start = timedStart() ?: start; timerStartedAt = null }) { Text("Stop") }
                        } else {
                            Dim("Time this workout", Modifier.weight(1f))
                            TextButton(onClick = { timerStartedAt = System.currentTimeMillis() }) { Text("Start timer") }
                        }
                    }
                }
            }
            item { SteadyCard {
                val built = plan.presets.filter { !it.isRestDay }.sortedBy { it.name.lowercase() }
                if (built.isNotEmpty()) PickerRow("Your workouts", preset?.name ?: "Choose", built, { it.name }) { load(it) }
                if (scheduled != null && preset != null && preset.name.equals(scheduled.name, true)) Dim("Loaded from today's schedule.")
                else if (preset != null) Dim("Each exercise starts at its suggested next step. Change anything for today.")
                scheduled?.details?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
                ChoiceChips(WorkoutCategory.entries, cat, { it.label }) { cat = it }
            } }
            item { SteadyCard {
                Stepper("Length", "${timedMinutes() ?: minutes} min", { minutes = timedMinutes() ?: minutes; timerStartedAt = null; if (minutes > 5) minutes -= 5 }, { minutes = timedMinutes() ?: minutes; timerStartedAt = null; minutes += 5 })
                Stepper("Started", ClockText.format(timedStart() ?: start), { start = timedStart() ?: start; timerStartedAt = null; start = (start - 15).coerceAtLeast(0) }, { start = timedStart() ?: start; timerStartedAt = null; start = (start + 15).coerceAtMost(1439) })
                LabeledSwitch("Outdoors", outdoor, { outdoor = it })
                IntensityRows(intensity) { intensity = it }
            } }
            item { SectionHeader("Exercises", Icons.Default.FitnessCenter, trailing = { TextButton(onClick = { picking = true }) { Text("Add exercise") } }) }
            exerciseOrder.forEachIndexed { n, exName ->
                item(key = "ex-" + exName.lowercase()) {
                    val presetEx = preset?.exercises?.firstOrNull { it.name.equals(exName, true) }
                    val last = remember(exName) { Progression.lastSession(exName, plan, before = date) }; val key = exName.trim().lowercase()
                    var menu by remember { mutableStateOf(false) }; var restMenu by remember { mutableStateOf(false) }
                    SteadyCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            labels[n]?.let { SupersetBadge(it) }
                            Text(exName, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Box { IconButton(onClick = { menu = true }, Modifier.size(36.dp)) { Icon(Icons.Default.MoreVert, "Options for $exName") }
                                DropdownMenu(menu, { menu = false }) {
                                    if (n + 1 < exerciseOrder.size && (groups[n] == null || groups[n] != groups[n + 1])) DropdownMenuItem({ Text("Superset with ${exerciseOrder[n + 1]}") }, onClick = { menu = false; regroup(Superset.link(groups, n)) })
                                    if (groups[n] != null) DropdownMenuItem({ Text("Take out of superset") }, onClick = { menu = false; regroup(Superset.unlink(groups, n)) })
                                    DropdownMenuItem({ Text("Rest: ${restText(rests[key] ?: s.restSeconds)}") }, onClick = { menu = false; restMenu = true })
                                    DropdownMenuItem({ Text("Remove exercise", color = Tints.danger) }, onClick = { menu = false; val left = Superset.tidy(groups.filterIndexed { i, _ -> i != n }); val names = exerciseOrder.filterIndexed { i, _ -> i != n }
                                        sets.removeAll { it.exerciseName.equals(exName, true) }; sets.forEachIndexed { i, x -> val id = left[names.indexOfFirst { it.equals(x.exerciseName, true) }]; if (x.superset != id) sets[i] = x.copy(superset = id) } })
                                }
                                DropdownMenu(restMenu, { restMenu = false }) { (listOf<Int?>(null) + REST_CHOICES).forEach { c -> DropdownMenuItem({ Text(c?.let(::restText) ?: "Usual (${restText(s.restSeconds)})") }, onClick = { restMenu = false; if (c == null) rests.remove(key) else rests[key] = c }) } }
                            }
                        }
                        presetEx?.let { Dim("Target: ${it.targetText}") }
                        last?.let { l -> Dim("Last time · ${l.date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))}: " + l.sets.joinToString(", ") { setText(it) }) }
                        ExerciseSets(exName, sets, done, last, vm.tc.now(), ::tick)
                        val was = bests[exName.lowercase()]; val now = of(exName).filter { done[it.id] == true && it.type != SetType.WARMUP }.mapNotNull { OneRepMax.estimate(it.weightLbs, it.reps) }.maxOrNull()
                        if (was != null && now != null && now > was + 0.5) Text("New best: est. 1RM ${Units.weight(now, 0..0)}, was ${Units.weight(was, 0..0)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = LocalSteady.current.accent)
                        else presetEx?.let { val sg = Progression.suggest(it, plan, vm.exercises, before = date)
                            Text(sg.note, style = MaterialTheme.typography.bodySmall, color = if (sg.verdict == Progression.Verdict.Ready) Tints.workout else MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            item { Dim(if (exerciseOrder.isEmpty()) "Optional: add exercises to log sets, reps and weight." else "Tick a set when it's done to start your rest. Tap a set's number to mark it warm-up, drop set or to failure, or to remove it. Tap PREVIOUS to copy last time's numbers. Leave weight empty for bodyweight.", Modifier.padding(horizontal = 4.dp)) }
            if (preset != null) {
                val changes = WorkoutLogging.changes(preset, sets, rests)
                if (changes.isNotEmpty()) item {
                    SteadyCard(tint = Tints.workout) {
                        LabeledSwitch("Save today's numbers to ${preset.name}", saveToPreset, { saveToPreset = it }, detail = "Makes these the new targets next time.")
                        changes.forEach { Dim(it) }
                    }
                }
            }
            item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(if (existing == null) "Log workout" else "Save", enabled = name.isNotBlank()) { if (existing == null && unticked > 0 && done.values.any { it }) confirmUnticked = true else save(false) }
                if (existing != null) TextButton(onClick = { val gone = existing; vm.mutatePlan { p, _ -> p.dayLog(date)?.workouts?.removeAll { it.id == gone.id } }; vm.undo.add(UndoCenter.Kind.PLAN, name = "Deleted ${gone.name}") { gr -> gr.plan?.ensureDay(date)?.workouts?.let { l -> if (l.none { it.id == gone.id }) l.add(gone) } }; finish() }, Modifier.fillMaxWidth()) { Text("Delete workout", color = Tints.danger) }
            } }
        }
    }
}

/** 4:07 or 1:02:45 — time since the workout timer started. */
private fun elapsedText(ms: Long): String {
    val t = ms / 1000; val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** The rest countdown, along the bottom while a workout is being logged. */
@Composable
private fun RestBar() {
    val ctx = LocalContext.current; val look = LocalSteady.current; val haptic = LocalHapticFeedback.current; val rest = RestTimer.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(rest) { if (rest == null) return@LaunchedEffect; now = System.currentTimeMillis(); val waiting = rest.left(now) > 0
        while (rest.left(now) > 0) { kotlinx.coroutines.delay(200); now = System.currentTimeMillis() }
        if (waiting) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); kotlinx.coroutines.delay(250); haptic.performHapticFeedback(HapticFeedbackType.LongPress) } }
    AnimatedVisibility(rest != null) { val r = rest ?: return@AnimatedVisibility; val left = r.left(now); val secs = (left + 999) / 1000
        Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(look.surface2).border(1.dp, look.hairline, RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.weight(1f)) { Text(if (left > 0) "%d:%02d".format(secs / 60, secs % 60) else "Rest over", style = readout(26)) }
                if (left > 0) { TextButton(onClick = { RestTimer.add(ctx, -15) }) { Text("−15") }; TextButton(onClick = { RestTimer.add(ctx, 15) }) { Text("+15") } }
                TextButton(onClick = { RestTimer.stop(ctx) }) { Text(if (left > 0) "Skip" else "Done") }
            }
            if (r.next.isNotEmpty()) Text("Next: ${r.next}", style = MaterialTheme.typography.bodySmall, color = look.textDim)
            Bar(left / (r.seconds * 1000.0), look.accent, height = 4.dp)
        }
    }
}

/** "135×8", "W 95×10", "D 95×12", "8 (F)": a set in one short token. */
internal fun setText(s: Progression.LoggedSet): String {
    val w = s.weight?.takeIf { it > 0 }?.let { "${Units.weightValue(it, 0..2)}×" } ?: ""
    return (if (s.type == SetType.NORMAL || s.type == SetType.FAILURE) "" else s.type.badge + " ") + w + s.reps + if (s.type == SetType.FAILURE) " (F)" else ""
}

/**
 * One exercise's sets as a table — SET · PREVIOUS · LB · REPS · done. Tap the set label to mark it a warm-up, drop set or
 * set to failure (or remove it); warm-ups are lettered W and don't take a working-set number. PREVIOUS is the same
 * slot from last time (2nd warm-up ↔ 2nd warm-up, 3rd working set ↔ 3rd working set); tap it to copy those numbers in.
 */
@Composable
private fun ExerciseSets(exName: String, sets: SnapshotStateList<SetLog>, done: SnapshotStateMap<String, Boolean>, last: Progression.Session?, now: java.time.Instant, tick: (SetLog, Progression.LoggedSet?) -> Unit) {
    val mine = sets.withIndex().filter { it.value.exerciseName.equals(exName, true) }
    val types = mine.map { it.value.type }; val labels = Progression.setLabels(types); val ordinals = Progression.ordinals(types)
    val dim = MaterialTheme.colorScheme.onSurfaceVariant; val look = LocalSteady.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("SET" to 44.dp, "PREVIOUS" to null, Units.weightUnit.uppercase() to 76.dp, "REPS" to 58.dp, "" to 42.dp).forEach { (h, w) ->
            Text(h, style = MaterialTheme.typography.labelSmall, color = dim, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = if (w == null) Modifier.weight(1f) else Modifier.width(w).padding(horizontal = 2.dp))
        }
    }
    mine.forEachIndexed { n, (i, s) -> key(s.id) {
        val prev = last?.previous(s.type, ordinals[n]); val ticked = done[s.id] == true
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (ticked) look.accent.copy(alpha = .10f) else androidx.compose.ui.graphics.Color.Transparent).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            var menu by remember { mutableStateOf(false) }
            Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                val tint = when (s.type) { SetType.WARMUP -> Tints.warn; SetType.DROP -> Tints.water; SetType.FAILURE -> Tints.danger; SetType.NORMAL -> MaterialTheme.colorScheme.onSurface }
                Surface(onClick = { menu = true }, shape = RoundedCornerShape(8.dp), color = tint.copy(alpha = 0.14f),
                    modifier = Modifier.size(width = 38.dp, height = 34.dp).semantics { contentDescription = "Set ${labels[n]}, ${s.type.label}. Change set type" }) {
                    Box(contentAlignment = Alignment.Center) { Text(labels[n], fontWeight = FontWeight.Bold, color = tint) }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    SetType.entries.forEach { t ->
                        DropdownMenuItem(text = { Text(t.label) }, leadingIcon = { Text(t.badge.ifEmpty { "#" }, fontWeight = FontWeight.Bold) },
                            trailingIcon = { if (t == s.type) Icon(Icons.Default.Check, null) }, onClick = { sets[i] = s.copy(type = t); menu = false })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Remove set", color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) }, onClick = { sets.removeAt(i); menu = false })
                }
            }
            val prevText = prev?.let { p -> (p.weight?.takeIf { it > 0 }?.let { "${Units.weightValue(it, 0..2)} × " } ?: "") + p.reps + if (p.type == SetType.FAILURE) " F" else "" } ?: "—"
            Text(prevText, color = dim, style = MaterialTheme.typography.bodySmall, maxLines = 1, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).then(if (prev != null) Modifier.clickable(onClickLabel = "Copy last time's numbers") { sets[i] = s.copy(reps = prev.reps, weightLbs = prev.weight) } else Modifier).padding(vertical = 10.dp))
            SetCell(s.weightLbs?.let { numberShown(it) }, prev?.weight?.takeIf { it > 0 }?.let { numberShown(it) }, true, Modifier.width(76.dp), "Weight in ${Units.weightName}, set ${labels[n]}") { v -> sets[i] = s.copy(weightLbs = v?.let(Units::storedWeight)) }
            SetCell(s.reps.takeIf { it > 0 }?.toDouble(), prev?.reps?.toDouble(), false, Modifier.width(58.dp), "Reps, set ${labels[n]}") { v -> sets[i] = s.copy(reps = v?.toInt() ?: 0) }
            IconButton(onClick = { tick(s, prev) }, Modifier.size(42.dp)) { Icon(if (ticked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, if (ticked) "Set ${labels[n]} done" else "Mark set ${labels[n]} done", tint = if (ticked) look.accent else look.textDim) }
        }
    } }
    TextButton(onClick = {
        val prev = sets.lastOrNull { it.exerciseName.equals(exName, true) }; val idx = sets.indexOfLast { it.exerciseName.equals(exName, true) }
        sets.add(idx + 1, SetLog(exerciseName = exName, setIndex = mine.size, reps = prev?.reps ?: 10, weightLbs = prev?.weightLbs, createdAt = now, superset = prev?.superset,
            // A new set after warm-ups is a working set; after a drop set, another drop.
            type = if (prev?.type == SetType.DROP) SetType.DROP else SetType.NORMAL))
    }, Modifier.fillMaxWidth()) { Icon(Icons.Default.Add, null); Text(" Add set") }
}

/** Pounds as the number on screen, without conversion dust. */
private fun numberShown(lb: Double) = Math.round(Units.shownWeight(lb) * 100) / 100.0

/** A compact number box for the set table; shows last time's value as a faint hint while empty. */
@Composable
private fun SetCell(value: Double?, hint: Double?, decimals: Boolean, modifier: Modifier, description: String, onChange: (Double?) -> Unit) {
    var text by remember { mutableStateOf(numberText(value, decimals)) }
    fun parse(t: String) = t.replace(',', '.').toDoubleOrNull()
    val shown = if (parse(text) == value) text else numberText(value, decimals)
    val s = LocalSteady.current
    androidx.compose.foundation.text.BasicTextField(shown, { t -> text = t; onChange(parse(t)) },
        modifier.padding(horizontal = 2.dp).height(38.dp).clip(RoundedCornerShape(8.dp)).background(s.surface2).semantics { contentDescription = description },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (decimals) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Number, imeAction = androidx.compose.ui.text.input.ImeAction.Next),
        decorationBox = { inner ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (shown.isEmpty() && hint != null) Text(numberText(hint, decimals), color = s.textDim.copy(alpha = 0.6f), style = MaterialTheme.typography.bodyLarge)
                inner()
            }
        })
}
