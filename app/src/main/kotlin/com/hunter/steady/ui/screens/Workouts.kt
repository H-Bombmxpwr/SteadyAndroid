package com.hunter.steady.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.data.DraftSet
import com.hunter.steady.data.WorkoutDraft
import com.hunter.steady.data.WorkoutDrafts
import com.hunter.steady.domain.*
import com.hunter.steady.platform.TrainingFeed
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.Tints
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private enum class WTab(val label: String) { LIBRARY("Workouts"), WEEK("Schedule"), PLAN("Dated plan"), EXERCISES("Exercises"), SWEAT("Sweat test") }

@Composable
fun WorkoutsScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    var tab by remember { mutableStateOf(WTab.LIBRARY) }
    var editing by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    val e = editing
    if (e != null || creating) { PresetEditor(vm, g, e) { editing = null; creating = false }; return }
    Column(Modifier.fillMaxSize()) {
        Text("Workouts", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
        ScrollableTabRow(tab.ordinal, edgePadding = 8.dp) { WTab.entries.forEach { t -> Tab(t == tab, { tab = t }, text = { Text(t.label) }) } }
        when (tab) {
            WTab.LIBRARY -> Library(vm, g, open, { editing = it }, { creating = true })
            WTab.WEEK -> WeekSchedule(vm, g)
            WTab.PLAN -> DatedPlan(vm, g)
            WTab.EXERCISES -> ExerciseBrowser(vm, g)
            WTab.SWEAT -> SweatTests(vm, g)
        }
    }
}

@Composable
private fun Library(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit, edit: (String) -> Unit, create: () -> Unit) {
    val plan = g.plan!!
    var query by remember { mutableStateOf("") }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { open(Overlay.LogWorkout(vm.today)) }, Modifier.weight(1f)) { Text("Log a workout") }
            OutlinedButton(onClick = create, Modifier.weight(1f)) { Text("Build workout") } } }
        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search all workouts") }, singleLine = true) }
        val presets = plan.presets.filter { query.isBlank() || it.name.contains(query, true) }.sortedBy { it.name.lowercase() }
        items(presets, key = { it.id }) { p ->
            SteadyCard(onClick = { if (!p.isRestDay) edit(p.id) }) {
                Text(p.name, fontWeight = FontWeight.Bold)
                Dim("${p.category.label} · ${p.defaultMinutes} min · ${p.exercises.size} exercises · built ${p.createdAt.atZone(vm.tc.zone).toLocalDate()}")
                p.orderedExercises.take(4).forEach { ex ->
                    val s = Progression.suggest(ex, plan, vm.exercises)
                    Dim("${ex.name} ${ex.targetText}" + if (s.verdict == Progression.Verdict.Ready) " → ready to level up" else "")
                }
            }
        }
        item { SectionHeader("Starter programs", Icons.Default.AutoAwesome) }
        WorkoutTemplates.programs.forEach { prog ->
            item {
                SteadyCard {
                    Text(prog.name, fontWeight = FontWeight.Bold); Dim(prog.summary)
                    prog.workouts.forEach { t -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${t.name} — ${t.summary}", Modifier.weight(1f))
                        TextButton(onClick = { vm.mutatePlan { pl, _ -> WorkoutTemplates.apply(t, pl, vm.tc.now()) }; vm.messages.post("Added ${t.name}") }) { Text("Add") }
                    } }
                }
            }
        }
    }
}

@Composable
private fun PresetEditor(vm: AppViewModel, g: SteadyGraph, id: String?, close: () -> Unit) {
    val plan = g.plan!!
    val existing = id?.let { pid -> plan.presets.firstOrNull { it.id == pid } }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var minutes by remember { mutableIntStateOf(existing?.defaultMinutes ?: 45) }
    var category by remember { mutableStateOf(existing?.category ?: WorkoutCategory.STRENGTH) }
    var outdoor by remember { mutableStateOf(existing?.outdoor ?: false) }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    val exercises = remember { mutableStateListOf<PresetExercise>().apply { existing?.orderedExercises?.forEach { add(PresetExercise(it.id, it.name, it.orderIndex, it.sets, it.reps, it.weightLbs, it.incrementLbs, it.repRangeLow, it.repRangeHigh, it.dropToBottomOnIncrease)) } } }
    var picking by remember { mutableStateOf(false) }
    if (picking) { ExercisePicker(vm, g, { picking = false }) { n -> exercises.add(PresetExercise(name = n, orderIndex = exercises.size)); picking = false }; return }
    Scaffold(topBar = { BackTopBar(if (existing == null) "Build workout" else "Edit workout", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true) }
            item { ChoiceChips(WorkoutCategory.entries, category, { it.label }) { category = it } }
            item { Stepper("Length", "$minutes min", { if (minutes > 5) minutes -= 5 }, { minutes += 5 }) }
            item { LabeledSwitch("Outdoor", outdoor, { outdoor = it }) }
            item { OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes") }) }
            item { SectionHeader("Exercises", Icons.Default.List, trailing = { TextButton(onClick = { picking = true }) { Text("Add") } }) }
            items(exercises.size) { i ->
                val ex = exercises[i]
                SteadyCard {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(ex.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        if (i > 0) IconButton(onClick = { val a = exercises[i - 1]; exercises[i - 1] = ex; exercises[i] = a }) { Icon(Icons.Default.ArrowUpward, "Move up") }
                        IconButton(onClick = { exercises.removeAt(i) }) { Icon(Icons.Default.Delete, "Remove") } }
                    Stepper("Sets", "${ex.sets}", { if (ex.sets > 1) exercises[i] = PresetExercise(ex.id, ex.name, i, ex.sets - 1, ex.reps, ex.weightLbs, ex.incrementLbs, ex.repRangeLow, ex.repRangeHigh, ex.dropToBottomOnIncrease) },
                        { exercises[i] = PresetExercise(ex.id, ex.name, i, ex.sets + 1, ex.reps, ex.weightLbs, ex.incrementLbs, ex.repRangeLow, ex.repRangeHigh, ex.dropToBottomOnIncrease) })
                    Stepper("Reps", "${ex.reps}", { if (ex.reps > 1) exercises[i] = PresetExercise(ex.id, ex.name, i, ex.sets, ex.reps - 1, ex.weightLbs, ex.incrementLbs, ex.repRangeLow, ex.repRangeHigh, ex.dropToBottomOnIncrease) },
                        { exercises[i] = PresetExercise(ex.id, ex.name, i, ex.sets, ex.reps + 1, ex.weightLbs, ex.incrementLbs, ex.repRangeLow, ex.repRangeHigh, ex.dropToBottomOnIncrease) })
                    NumberField("Weight (blank = bodyweight)", ex.weightLbs, { w -> exercises[i] = PresetExercise(ex.id, ex.name, i, ex.sets, ex.reps, w, ex.incrementLbs, ex.repRangeLow, ex.repRangeHigh, ex.dropToBottomOnIncrease) }, suffix = "lb")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField("Range low", ex.repRangeLow?.toDouble(), { v -> exercises[i] = PresetExercise(ex.id, ex.name, i, ex.sets, ex.reps, ex.weightLbs, ex.incrementLbs, v?.toInt(), ex.repRangeHigh, ex.dropToBottomOnIncrease) }, Modifier.weight(1f), decimals = false)
                        NumberField("Range high", ex.repRangeHigh?.toDouble(), { v -> exercises[i] = PresetExercise(ex.id, ex.name, i, ex.sets, ex.reps, ex.weightLbs, ex.incrementLbs, ex.repRangeLow, v?.toInt(), ex.dropToBottomOnIncrease) }, Modifier.weight(1f), decimals = false)
                    }
                    NumberField("Increment (blank = ${fmt(Progression.defaultIncrement(plan.exercise(ex.name, vm.exercises)))} lb)", ex.incrementLbs, { v -> exercises[i] = PresetExercise(ex.id, ex.name, i, ex.sets, ex.reps, ex.weightLbs, v, ex.repRangeLow, ex.repRangeHigh, ex.dropToBottomOnIncrease) }, suffix = "lb")
                    if (ex.repRange != null) LabeledSwitch("Drop reps to bottom when weight goes up", ex.dropToBottomOnIncrease, { v -> exercises[i] = PresetExercise(ex.id, ex.name, i, ex.sets, ex.reps, ex.weightLbs, ex.incrementLbs, ex.repRangeLow, ex.repRangeHigh, v) })
                    Dim(Progression.suggest(ex, plan, vm.exercises).note)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (existing != null) OutlinedButton(onClick = {
                        vm.mutatePlan { p, _ -> p.removeScheduleEntries(p.scheduleEntries(existing.name)); p.presets.removeAll { it.id == existing.id } }; close()
                    }, Modifier.weight(1f)) { Text("Delete") }
                    if (existing != null) OutlinedButton(onClick = {
                        vm.mutatePlan { p, _ -> val copy = WorkoutPreset(name = Progression.nextName(existing.name, p.presets.map { it.name }.toSet()), defaultMinutes = minutes, outdoor = outdoor, category = category, notes = notes, createdAt = vm.tc.now())
                            exercises.forEachIndexed { i, x -> copy.exercises.add(PresetExercise(name = x.name, orderIndex = i, sets = x.sets, reps = x.reps, weightLbs = x.weightLbs, incrementLbs = x.incrementLbs, repRangeLow = x.repRangeLow, repRangeHigh = x.repRangeHigh, dropToBottomOnIncrease = x.dropToBottomOnIncrease)) }
                            p.presets.add(copy) }; close()
                    }, Modifier.weight(1f)) { Text("Duplicate") }
                    Button(onClick = {
                        vm.mutatePlan { p, _ ->
                            val target = existing?.let { e -> p.presets.firstOrNull { it.id == e.id } } ?: WorkoutPreset(name = name.trim(), createdAt = vm.tc.now()).also { p.presets.add(it) }
                            if (existing != null) p.renameScheduleEntries(existing.name, name)
                            target.name = name.trim(); target.defaultMinutes = minutes; target.category = category; target.outdoor = outdoor; target.notes = notes.ifBlank { null }
                            target.exercises.clear(); exercises.forEachIndexed { i, x -> x.orderIndex = i; target.exercises.add(x) }
                        }; close()
                    }, Modifier.weight(1f), enabled = name.isNotBlank()) { Text("Save") }
                }
            }
        }
    }
}

@Composable
fun ExercisePicker(vm: AppViewModel, g: SteadyGraph, close: () -> Unit, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    var muscle by remember { mutableStateOf<String?>(null) }
    val extra = g.plan!!.customExercises.map { it.asExercise() }
    val results = remember(q, muscle, extra.size) { vm.exercises.search(q, muscle, extra = extra) }
    Scaffold(topBar = { BackTopBar("Choose exercise", close) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp)) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Search ${vm.exercises.exercises.size} exercises") }, singleLine = true)
            ChoiceChips(listOf<String?>(null) + vm.exercises.muscleGroups.take(12), muscle, { it ?: "All" }) { muscle = it }
            if (q.isNotBlank() && results.none { it.name.equals(q.trim(), true) }) TextButton(onClick = { onPick(q.trim()) }) { Text("Use \"${q.trim()}\" as a custom exercise") }
            LazyColumn { items(results) { ex -> Column(Modifier.fillMaxWidth().clickable { onPick(ex.name) }.padding(vertical = 8.dp)) { Text(ex.name); Dim(ex.detail) } } }
        }
    }
}

@Composable
private fun ExerciseBrowser(vm: AppViewModel, g: SteadyGraph) {
    var picked by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    val p = picked
    if (p != null) {
        val ex = g.plan!!.exercise(p, vm.exercises)
        val history = g.plan!!.days.sortedByDescending { it.date }.mapNotNull { d -> d.workouts.flatMap { it.sets }.filter { it.exerciseName.equals(p, true) }.takeIf { it.isNotEmpty() }?.let { d.date to it } }
        Scaffold(topBar = { BackTopBar(p, { picked = null }) }) { pad ->
            LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ex != null) {
                    item { Dim(ex.detail); Dim("Muscles: ${ex.muscles}") }
                    if (ex.photoURLs.isNotEmpty()) item { Dim("Photos: free-exercise-db (public domain) — ${ex.photoURLs.size} images online") }
                    items(ex.i) { step -> Text("• $step") }
                }
                item { SectionHeader("History", Icons.Default.History) }
                if (history.isEmpty()) item { Dim("Not logged yet.") }
                items(history) { (d, sets) -> Text("$d: " + sets.sortedBy { it.setIndex }.joinToString(", ") { "${it.reps}${it.weightLbs?.let { w -> "×${fmt(w)}" } ?: ""}" }) }
            }
        }
        return
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(newName, { newName = it }, Modifier.weight(1f), label = { Text("New custom exercise") }, singleLine = true)
            TextButton(enabled = newName.isNotBlank(), onClick = { val n = newName.trim(); vm.mutatePlan { pl, _ -> if (pl.customExercise(n) == null) pl.customExercises.add(CustomExercise(name = n, createdAt = vm.tc.now())) }; newName = "" }) { Text("Add") }
        }
        g.plan!!.customExercises.forEach { c -> Row { Text("★ ${c.name}", Modifier.weight(1f).clickable { picked = c.name }) } }
        ExercisePickerInline(vm, g) { picked = it }
    }
}

@Composable
private fun ExercisePickerInline(vm: AppViewModel, g: SteadyGraph, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val results = remember(q) { vm.exercises.search(q) }
    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Search exercises") }, singleLine = true)
    LazyColumn { items(results) { ex -> Column(Modifier.fillMaxWidth().clickable { onPick(ex.name) }.padding(vertical = 8.dp)) { Text(ex.name); Dim(ex.detail) } } }
}

@Composable
private fun WeekSchedule(vm: AppViewModel, g: SteadyGraph) {
    val plan = g.plan!!
    var adding by remember { mutableStateOf<Int?>(null) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Dim("Your recurring week. A dated plan (TrainingPeaks or hand-entered) overrides it for the days it covers.") }
        (1..7).forEach { wd ->
            item {
                SteadyCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(swiftWeekdayToDayOfWeek(wd).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        TextButton(onClick = { adding = wd }) { Text("Add") }
                    }
                    plan.schedule.filter { it.weekday == wd }.sortedBy { it.hour * 60 + it.minute }.forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${e.name} · ${e.minutes} min · ${ClockText.format(e.hour * 60 + e.minute)} · ${e.intensity.label}", Modifier.weight(1f))
                            IconButton(onClick = { vm.mutatePlan { p, _ -> p.removeScheduleEntries(p.schedule.filter { it.id == e.id }) } }) { Icon(Icons.Default.Delete, "Remove") }
                        }
                    }
                }
            }
        }
        item {
            SectionHeader("Push the schedule back", Icons.Default.Redo)
            ScheduleShift.entries.forEach { s -> OutlinedButton(onClick = { vm.mutatePlan { p, _ -> p.pushBack(vm.today, s, vm.tc) }; vm.messages.post("Pushed: ${s.label.lowercase()}") }, Modifier.fillMaxWidth()) { Text(s.label) } }
        }
    }
    val wd = adding
    if (wd != null) {
        var presetName by remember { mutableStateOf(plan.presets.firstOrNull()?.name ?: "") }
        var hour by remember { mutableIntStateOf(7) }
        var intensity by remember { mutableStateOf(WorkoutIntensity.MODERATE) }
        AlertDialog(onDismissRequest = { adding = null }, title = { Text("Add to the week") }, text = {
            Column {
                ChoiceChips(plan.presets.map { it.name }, presetName, { it }) { presetName = it }
                Stepper("Start", ClockText.format(hour * 60), { if (hour > 4) hour-- }, { if (hour < 22) hour++ })
                ChoiceChips(WorkoutIntensity.entries, intensity, { it.label }) { intensity = it }
            }
        }, confirmButton = { TextButton(onClick = {
            val preset = plan.presets.firstOrNull { it.name == presetName }
            vm.mutatePlan { p, _ -> p.schedule.add(WorkoutScheduleEntry(weekday = wd, name = presetName, minutes = preset?.defaultMinutes ?: 45, hour = hour,
                category = preset?.category ?: WorkoutCategory.CARDIO, intensity = intensity)) }
            adding = null
        }, enabled = presetName.isNotBlank()) { Text("Add") } }, dismissButton = { TextButton(onClick = { adding = null }) { Text("Cancel") } })
    }
}

@Composable
private fun DatedPlan(vm: AppViewModel, g: SteadyGraph) {
    val plan = g.plan!!; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var feed by remember { mutableStateOf(plan.trainingPeaksFeedURL ?: "") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val icsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            status = runCatching {
                val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                val events = ICSParser.parse(TrainingPeaksSync.decodeCalendar(bytes), vm.tc.zone)
                if (events.isEmpty()) error("That file has no events Steady can read.")
                vm.repo.mutate { gr -> TrainingPeaksSync.apply(events, gr.plan!!, vm.tc) }?.summary
            }.getOrElse { it.message }
        }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            SteadyCard {
                SectionHeader("TrainingPeaks", Icons.Default.CloudSync)
                OutlinedTextField(feed, { feed = it }, Modifier.fillMaxWidth(), label = { Text("Private calendar-sync link") }, singleLine = true)
                plan.trainingPeaksLastSync?.let { Dim("Last synced ${it.atZone(vm.tc.zone).toLocalDateTime().format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))}") }
                status?.let { Text(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy && TrainingPeaksSync.normalize(feed) != null, onClick = { busy = true; scope.launch {
                        vm.mutatePlan { p, _ -> p.trainingPeaksFeedURL = feed.trim() }
                        status = TrainingFeed.sync(vm.repo, vm.tc).fold({ it.summary }, { it.message }); busy = false } }) { Text(if (busy) "Syncing…" else "Sync now") }
                    OutlinedButton(onClick = { icsPicker.launch(arrayOf("text/calendar", "application/octet-stream", "*/*")) }) { Text("Import .ics") }
                }
                Dim("Read-only, one direction. Only sessions this sync imported are ever removed; hand-entered ones are never touched. Recurring (RRULE) events aren't expanded.")
            }
        }
        item { SectionHeader("Next 14 days", Icons.Default.Event) }
        (0 until 14).forEach { i ->
            val d = vm.today.plusDays(i.toLong()); val pw = plan.plannedWorkouts(d)
            if (pw.isNotEmpty()) item {
                SteadyCard { Text(d.format(DateTimeFormatter.ofPattern("EEE MMM d")), fontWeight = FontWeight.Bold)
                    pw.forEach { w -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(w.name + if (w.isImported) " · TrainingPeaks" else ""); if (!w.isRest) Dim("${w.minutes} min · ${w.intensity.label}${w.tss?.let { " · ${it.roundToIntSwift()} TSS" } ?: ""} · ${ClockText.format(w.hour * 60 + w.minute)}") }
                        if (!w.isImported) IconButton(onClick = { vm.mutatePlan { p, _ -> p.plannedWorkouts.removeAll { it.id == w.id } } }) { Icon(Icons.Default.Delete, "Delete") }
                    } } }
            }
        }
        item { AddPlannedWorkout(vm) }
    }
}

@Composable
private fun AddPlannedWorkout(vm: AppViewModel) {
    var name by remember { mutableStateOf("") }; var offset by remember { mutableIntStateOf(0) }
    var minutes by remember { mutableIntStateOf(60) }; var hour by remember { mutableIntStateOf(7) }
    var cat by remember { mutableStateOf(WorkoutCategory.CARDIO) }; var intensity by remember { mutableStateOf(WorkoutIntensity.MODERATE) }
    SteadyCard {
        SectionHeader("Add a dated session", Icons.Default.Add)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Session name") }, singleLine = true)
        Stepper("Date", vm.today.plusDays(offset.toLong()).format(DateTimeFormatter.ofPattern("EEE MMM d")), { if (offset > 0) offset-- }, { offset++ })
        Stepper("Start", ClockText.format(hour * 60), { if (hour > 4) hour-- }, { if (hour < 22) hour++ })
        Stepper("Length", "$minutes min", { if (minutes > 10) minutes -= 5 }, { minutes += 5 })
        ChoiceChips(WorkoutCategory.entries, cat, { it.label }) { cat = it }
        ChoiceChips(WorkoutIntensity.entries, intensity, { it.label }) { intensity = it }
        Button(enabled = name.isNotBlank(), onClick = {
            vm.mutatePlan { p, _ -> p.plannedWorkouts.add(PlannedWorkout(date = vm.today.plusDays(offset.toLong()), name = name.trim(), minutes = minutes, hour = hour, category = cat, intensity = intensity, createdAt = vm.tc.now())) }
            name = ""
        }) { Text("Add session") }
    }
}

@Composable
private fun SweatTests(vm: AppViewModel, g: SteadyGraph) {
    val plan = g.plan!!
    var pre by remember { mutableStateOf<Double?>(null) }; var post by remember { mutableStateOf<Double?>(null) }
    var fluid by remember { mutableStateOf<Double?>(null) }; var minutes by remember { mutableStateOf<Double?>(60.0) }
    var temp by remember { mutableStateOf<Double?>(null) }; var hum by remember { mutableStateOf<Double?>(null) }
    var cat by remember { mutableStateOf(WorkoutCategory.CARDIO) }; var intensity by remember { mutableStateOf(WorkoutIntensity.MODERATE) }
    val draft = if (pre != null && post != null && minutes != null) SweatTest(date = vm.tc.now(), preWeightLbs = pre!!, postWeightLbs = post!!, fluidOunces = fluid ?: 0.0,
        minutes = minutes!!.toInt(), category = cat, intensity = intensity, tempF = temp, humidityPercent = hum, createdAt = vm.tc.now()) else null
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Dim("Weigh in dry before, train, towel off, weigh again, and record everything you drank.") }
        item { NumberField("Weight before", pre, { pre = it }, suffix = "lb") }
        item { NumberField("Weight after", post, { post = it }, suffix = "lb") }
        item { NumberField("Fluid drunk", fluid, { fluid = it }, suffix = "oz") }
        item { NumberField("Session length", minutes, { minutes = it }, suffix = "min", decimals = false) }
        item { ChoiceChips(WorkoutCategory.entries, cat, { it.label }) { cat = it }; ChoiceChips(WorkoutIntensity.entries, intensity, { it.label }) { intensity = it } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { NumberField("Temp", temp, { temp = it }, Modifier.weight(1f), suffix = "°F"); NumberField("Humidity", hum, { hum = it }, Modifier.weight(1f), suffix = "%") } }
        if (draft != null) item {
            SteadyCard(tint = if (draft.isPlausible) Tints.water else Tints.danger) {
                Text("${fmt(draft.sweatRateOuncesPerHour)} oz/hr (${fmt(draft.sweatRateLitersPerHour, 2)} L/hr)", fontWeight = FontWeight.Bold)
                Dim("Lost ${fmt(draft.dehydrationPercent)}% of body mass" + if (draft.dehydrationPercent > 2) " — past the ~2% where performance falls off." else "")
                if (!draft.isPlausible) Text("That rate isn't physically plausible — check the weights and units. It won't be used.", color = MaterialTheme.colorScheme.error)
            }
        }
        item { Button(enabled = draft != null, onClick = { val d = draft ?: return@Button; vm.mutatePlan { p, _ -> p.sweatTests.add(d) }; pre = null; post = null; fluid = null }) { Text("Save test") } }
        item {
            Text("Salty sweat"); ChoiceChips(SaltLoss.entries, SaltLoss.from(vm.settings.value.saltLoss), { it.label }) { s -> vm.updateSettings { it.copy(saltLoss = s.raw) } }
        }
        item { SectionHeader("History", Icons.Default.History) }
        items(plan.sweatTests.sortedByDescending { it.date }) { t -> Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("${t.date.atZone(vm.tc.zone).toLocalDate()} · ${fmt(t.sweatRateOuncesPerHour)} oz/hr${if (!t.isPlausible) " (excluded)" else ""}"); t.conditionsText?.let { Dim(it) } }
            IconButton(onClick = { vm.mutatePlan { p, _ -> p.sweatTests.removeAll { it.id == t.id } } }) { Icon(Icons.Default.Delete, "Delete") } } }
    }
}

/**
 * Log a workout in full (or edit one), with progressive overload built in: pick a built workout (or open today's
 * scheduled one — it preloads automatically) and each exercise comes in at its suggested next step, with last time's
 * numbers and the coaching note beside it. Change anything for today; if it differs from the built workout you can
 * save today's numbers back to it as the new targets.
 */
@Composable
fun LogWorkoutScreen(vm: AppViewModel, g: SteadyGraph, date: LocalDate, editId: String?, close: () -> Unit) {
    val plan = g.plan!!
    val existing = editId?.let { id -> plan.dayLog(date)?.workouts?.firstOrNull { it.id == id } }
    // Today's scheduled session that matches a built workout (new log only), e.g. "Push Day" on the calendar.
    val scheduled = remember { if (existing != null) null else plan.allSessions(date, vm.tc.zone)
        .filter { !it.completed && plan.dayLog(date)?.isWorkoutSkipped(it.skipKey) != true }
        .firstOrNull { WorkoutLogging.presetFor(it.name, plan) != null } }
    val ctx = LocalContext.current
    // A workout in progress when Android killed the app comes back exactly as it was (see WorkoutDrafts).
    val draft = remember { WorkoutDrafts.load(ctx)?.takeIf { it.matches(date, editId) } }
    var name by remember { mutableStateOf(draft?.name ?: existing?.name ?: "") }
    var minutes by remember { mutableIntStateOf(draft?.minutes ?: existing?.minutes ?: 45) }
    var cat by remember { mutableStateOf(draft?.categoryValue ?: existing?.category ?: WorkoutCategory.STRENGTH) }
    var intensity by remember { mutableStateOf(draft?.intensityValue ?: existing?.intensity ?: WorkoutIntensity.MODERATE) }
    var start by remember { mutableIntStateOf(draft?.start ?: existing?.minutesOfDay(vm.tc.zone) ?: vm.tc.minutesOfDay(vm.tc.now())) }
    var outdoor by remember { mutableStateOf(draft?.outdoor ?: existing?.outdoor ?: false) }
    val sets = remember { mutableStateListOf<SetLog>().apply {
        if (draft != null) draft.sets.forEach { add(it.toSet()) } else existing?.sets?.sortedBy { it.setIndex }?.forEach { add(it) } } }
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
    var confirmDiscard by remember { mutableStateOf(false) }
    val finished = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    fun finish() { synchronized(WorkoutDrafts) { finished.set(true); WorkoutDrafts.clear(ctx) }; close() }
    fun leave() { if (existing == null && timerStartedAt != null) confirmDiscard = true else finish() }
    if (confirmDiscard) AlertDialog(onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard this workout?") }, text = { Text("Your sets and timer won't be saved.") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; finish() }) { Text("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep logging") } })

    fun load(p: WorkoutPreset) {
        presetId = p.id; name = p.name; minutes = p.defaultMinutes; cat = p.category; outdoor = p.outdoor; saveToPreset = false
        sets.clear(); sets.addAll(WorkoutLogging.plannedSets(p, plan, vm.exercises, vm.tc.now(), before = date))
    }
    LaunchedEffect(Unit) {
        if (draft == null && presetId == null) {
            if (existing == null && scheduled != null) {
                WorkoutLogging.presetFor(scheduled.name, plan)?.let { load(it) }
                start = scheduled.startMinutes; minutes = scheduled.minutes; intensity = scheduled.intensity
            } else if (existing != null) {
                val p = WorkoutLogging.presetFor(existing.name, plan)
                // A session checked off as "Done" from the day view has no sets yet — preload it so it can be filled in.
                if (p != null && existing.sets.isEmpty()) { val keepMinutes = existing.minutes; load(p); minutes = keepMinutes }
                else if (p != null) presetId = p.id
            }
        }
        // Save the in-progress workout to disk on every change so it survives the app being killed.
        fun snapshot() = WorkoutDraft(date.toString(), editId, name, minutes, cat.name, intensity.name, start, outdoor, presetId,
            saveToPreset, timerStartedAt, sets.map { DraftSet.of(it) })
        val initial = snapshot()
        snapshotFlow { snapshot() }.collect { d ->
            if (d != initial || d.timerStartedAt != null || draft != null)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { synchronized(WorkoutDrafts) { if (!finished.get()) WorkoutDrafts.save(ctx, d) } }
        }
    }
    if (picking) { ExercisePicker(vm, g, { picking = false }) { n -> sets.add(SetLog(exerciseName = n, setIndex = 0, reps = 10, createdAt = vm.tc.now())); picking = false }; return }

    val preset = presetId?.let { id -> plan.presets.firstOrNull { it.id == id } }
    val exerciseOrder = sets.map { it.exerciseName }.distinctBy { it.lowercase() }
    Scaffold(topBar = { BackTopBar(if (existing == null) "Log workout" else "Edit workout", { leave() }) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                SteadyCard(tint = Tints.workout) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Timer, null, tint = Tints.workout); Spacer(Modifier.width(8.dp))
                        if (elapsedMs != null) {
                            Column(Modifier.weight(1f)) {
                                Text(elapsedText(elapsedMs), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                Dim("Started ${ClockText.format(timedStart() ?: start)} · saves as the workout's length")
                            }
                            TextButton(onClick = { minutes = timedMinutes() ?: minutes; start = timedStart() ?: start; timerStartedAt = null }) { Text("Stop") }
                        } else {
                            Dim("Time this workout", Modifier.weight(1f))
                            TextButton(onClick = { timerStartedAt = System.currentTimeMillis() }) { Text("Start timer") }
                        }
                    }
                }
            }
            item {
                Text("From a built workout")
                ChoiceChips(plan.presets.filter { !it.isRestDay }, preset, { it.name }) { p -> load(p) }
                if (scheduled != null && preset != null && preset.name.equals(scheduled.name, true)) Dim("Loaded from today's schedule.")
                if (preset != null) Dim("Each exercise starts at its suggested next step. Change anything for today.")
            }
            item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true) }
            item { ChoiceChips(WorkoutCategory.entries, cat, { it.label }) { cat = it } }
            item { ChoiceChips(WorkoutIntensity.entries, intensity, { it.label }) { intensity = it }; Dim(intensity.cue) }
            item { Stepper("Length", "${timedMinutes() ?: minutes} min", { minutes = timedMinutes() ?: minutes; timerStartedAt = null; if (minutes > 5) minutes -= 5 },
                { minutes = timedMinutes() ?: minutes; timerStartedAt = null; minutes += 5 }) }
            item { Stepper("Started", ClockText.format(timedStart() ?: start), { start = timedStart() ?: start; timerStartedAt = null; start = (start - 15).coerceAtLeast(0) },
                { start = timedStart() ?: start; timerStartedAt = null; start = (start + 15).coerceAtMost(1439) }) }
            item { LabeledSwitch("Outdoor", outdoor, { outdoor = it }) }
            item { SectionHeader("Exercises", Icons.Default.FitnessCenter, trailing = { TextButton(onClick = { picking = true }) { Text("Add exercise") } }) }
            exerciseOrder.forEach { exName ->
                item(key = "ex-" + exName.lowercase()) {
                    val presetEx = preset?.exercises?.firstOrNull { it.name.equals(exName, true) }
                    val last = remember(exName) { Progression.lastSession(exName, plan, before = date) }
                    SteadyCard {
                        Text(exName, fontWeight = FontWeight.Bold)
                        presetEx?.let { Dim("Target: ${it.targetText}") }
                        last?.let { l -> Dim("Last time · ${l.date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))}: " + l.sets.joinToString(", ") { setText(it) }) }
                        presetEx?.let { val sg = Progression.suggest(it, plan, vm.exercises, before = date)
                            Text(sg.note, style = MaterialTheme.typography.bodySmall, color = if (sg.verdict == Progression.Verdict.Ready) Tints.workout else MaterialTheme.colorScheme.onSurfaceVariant) }
                        ExerciseSets(exName, sets, last, vm.tc.now())
                    }
                }
            }
            if (preset != null) {
                val changes = WorkoutLogging.changes(preset, sets)
                if (changes.isNotEmpty()) item {
                    SteadyCard(tint = Tints.workout) {
                        LabeledSwitch("Save today's numbers to ${preset.name}", saveToPreset, { saveToPreset = it },
                            detail = "Makes these the new targets next time.")
                        changes.forEach { Dim("• $it") }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (existing != null) OutlinedButton(onClick = { vm.mutatePlan { p, _ -> p.dayLog(date)?.workouts?.removeAll { it.id == existing.id } }; finish() }, Modifier.weight(1f)) { Text("Delete") }
                    Button(enabled = name.isNotBlank(), modifier = Modifier.weight(1f), onClick = {
                        // Renumber per exercise so set order matches what's on screen.
                        val counters = mutableMapOf<String, Int>()
                        val final = sets.filter { it.reps > 0 }.map { s -> val k = s.exerciseName.lowercase(); val n = counters.getOrDefault(k, 0); counters[k] = n + 1
                            s.copy(setIndex = n) }
                        val writeBack = saveToPreset && preset != null
                        val length = timedMinutes() ?: minutes; val startedAt = timedStart() ?: start
                        val sessionKey = scheduled?.takeIf { preset != null && it.name.equals(preset.name, true) && name.trim().equals(it.name.trim(), true) }?.skipKey
                        vm.mutatePlan { p, _ ->
                            val d = p.ensureDay(date)
                            val w = existing?.let { e -> d.workouts.firstOrNull { it.id == e.id } } ?: WorkoutLog(name = name.trim(), minutes = length, createdAt = vm.tc.now()).also { d.workouts.add(it) }
                            w.name = name.trim(); w.minutes = length; w.category = cat; w.intensity = intensity; w.outdoor = outdoor
                            w.startHour = startedAt / 60; w.startMinute = startedAt % 60
                            if (existing == null && sessionKey != null && !d.isCheckedOff(scheduled!!)) w.scheduledKey = sessionKey
                            w.sets.clear(); w.sets.addAll(final)
                            if (writeBack) p.presets.firstOrNull { it.id == preset!!.id }?.let { WorkoutLogging.saveToPreset(it, final) }
                        }
                        if (writeBack) vm.messages.post("Saved new targets to ${preset!!.name}")
                        finish()
                    }) { Text("Save") }
                }
            }
        }
    }
}

/** 4:07 or 1:02:45 — time since the workout timer started. */
private fun elapsedText(ms: Long): String {
    val t = ms / 1000; val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** "135×8", "W 95×10", "D 95×12", "8F" — a set in one short token. */
private fun setText(s: Progression.LoggedSet): String {
    val w = s.weight?.takeIf { it > 0 }?.let { "${fmt(it)}×" } ?: ""
    return (if (s.type == SetType.NORMAL || s.type == SetType.FAILURE) "" else s.type.badge + " ") + w + s.reps + if (s.type == SetType.FAILURE) " (F)" else ""
}

/**
 * One exercise's sets as a table — SET · PREVIOUS · LB · REPS. Tap the set label to mark it a warm-up, drop set or
 * set to failure (or remove it); warm-ups are lettered W and don't take a working-set number. PREVIOUS is the same
 * slot from last time (2nd warm-up ↔ 2nd warm-up, 3rd working set ↔ 3rd working set); tap it to copy those numbers in.
 */
@Composable
private fun ExerciseSets(exName: String, sets: androidx.compose.runtime.snapshots.SnapshotStateList<SetLog>, last: Progression.Session?, now: java.time.Instant) {
    val mine = sets.withIndex().filter { it.value.exerciseName.equals(exName, true) }
    val types = mine.map { it.value.type }
    val labels = Progression.setLabels(types)
    val ordinals = Progression.ordinals(types)
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("SET" to 44.dp, "PREVIOUS" to null, "LB" to 80.dp, "REPS" to 64.dp).forEach { (h, w) ->
            Text(h, style = MaterialTheme.typography.labelSmall, color = dim, fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = if (w == null) Modifier.weight(1f) else Modifier.width(w).padding(horizontal = 2.dp))
        }
    }
    mine.forEachIndexed { n, (i, s) -> key(s.id) {
        val prev = last?.previous(s.type, ordinals[n])
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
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
                            trailingIcon = { if (t == s.type) Icon(Icons.Default.Check, null) },
                            onClick = { sets[i] = s.copy(type = t); menu = false })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Remove set", color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { sets.removeAt(i); menu = false })
                }
            }
            val prevText = prev?.let { p -> (p.weight?.takeIf { it > 0 }?.let { "${fmt(it)} lb × " } ?: "") + p.reps + if (p.type == SetType.FAILURE) " F" else "" } ?: "—"
            Text(prevText, color = dim, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f).then(if (prev != null) Modifier.clickable(onClickLabel = "Copy last time's numbers") {
                    sets[i] = s.copy(reps = prev.reps, weightLbs = prev.weight) } else Modifier).padding(vertical = 10.dp))
            SetCell(s.weightLbs, prev?.weight?.takeIf { it > 0 }, true, Modifier.width(80.dp), "Weight in pounds, set ${labels[n]}") { v -> sets[i] = s.copy(weightLbs = v) }
            SetCell(s.reps.takeIf { it > 0 }?.toDouble(), prev?.reps?.toDouble(), false, Modifier.width(64.dp), "Reps, set ${labels[n]}") { v -> sets[i] = s.copy(reps = v?.toInt() ?: 0) }
        }
    } }
    TextButton(onClick = {
        val prev = sets.lastOrNull { it.exerciseName.equals(exName, true) }
        val idx = sets.indexOfLast { it.exerciseName.equals(exName, true) }
        sets.add(idx + 1, SetLog(exerciseName = exName, setIndex = mine.size, reps = prev?.reps ?: 10, weightLbs = prev?.weightLbs, createdAt = now,
            // A new set after warm-ups is a working set; after a drop set, another drop.
            type = if (prev?.type == SetType.DROP) SetType.DROP else SetType.NORMAL))
    }, Modifier.fillMaxWidth()) { Icon(Icons.Default.Add, null); Text(" Add set") }
}

/** A compact number box for the set table; shows last time's value as a faint hint while empty. */
@Composable
private fun SetCell(value: Double?, hint: Double?, decimals: Boolean, modifier: Modifier, description: String, onChange: (Double?) -> Unit) {
    var text by remember { mutableStateOf(numberText(value, decimals)) }
    fun parse(t: String) = t.replace(',', '.').toDoubleOrNull()
    val shown = if (parse(text) == value) text else numberText(value, decimals)
    val s = com.hunter.steady.ui.theme.LocalSteady.current
    androidx.compose.foundation.text.BasicTextField(shown, { t -> text = t; onChange(parse(t)) },
        modifier.padding(horizontal = 2.dp).height(38.dp).clip(RoundedCornerShape(8.dp)).background(s.surface2).semantics { contentDescription = description },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (decimals) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Number),
        decorationBox = { inner ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (shown.isEmpty() && hint != null) Text(numberText(hint, decimals), color = s.textDim.copy(alpha = 0.6f), style = MaterialTheme.typography.bodyLarge)
                inner()
            }
        })
}
