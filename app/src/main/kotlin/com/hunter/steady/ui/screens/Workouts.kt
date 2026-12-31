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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.Tints
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private enum class WTab(val label: String) { LIBRARY("Workouts"), LIFTS("Lifts"), WEEK("Week"), PLAN("Upcoming"), EXERCISES("Exercises") }

@Composable
fun WorkoutsScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(WTab.LIBRARY) }
    var editing by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    val e = editing
    if (e != null || creating) { PresetEditor(vm, g, e) { editing = null; creating = false }; return }
    Column(Modifier.fillMaxSize()) {
        Text("Workouts", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
        TextTabs(WTab.entries, tab, { it.label }, Modifier.padding(horizontal = 16.dp)) { tab = it }
        when (tab) {
            WTab.LIBRARY -> Library(vm, g, open, { editing = it }, { creating = true })
            WTab.WEEK -> WeekSchedule(vm, g)
            WTab.LIFTS -> Lifts(g)
            WTab.PLAN -> DatedPlan(vm, g, open)
            WTab.EXERCISES -> ExerciseBrowser(vm, g)
        }
    }
}

@Composable
private fun Library(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit, edit: (String) -> Unit, create: () -> Unit) {
    val plan = g.plan!!
    var query by remember { mutableStateOf("") }; val friends by vm.social.state.collectAsState()
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { open(Overlay.LogWorkout(vm.today)) }, Modifier.weight(1f)) { Text("Log a workout") }
            OutlinedButton(onClick = create, Modifier.weight(1f)) { Text("Build workout") } } }
        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search all workouts") }, singleLine = true) }
        val presets = plan.presets.filter { query.isBlank() || it.name.contains(query, true) }.sortedBy { it.name.lowercase() }
        items(presets, key = { it.id }) { p ->
            SteadyCard(onClick = { if (!p.isRestDay) edit(p.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) { Text(p.name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    if (!p.isRestDay && friends.on && friends.friends.isNotEmpty()) IconButton(onClick = { open(Overlay.Friends("send/${p.id}")) }, Modifier.size(32.dp)) { Icon(Icons.AutoMirrored.Filled.Send, "Send ${p.name} to a friend", Modifier.size(18.dp), tint = LocalSteady.current.accent) } }
                Dim("${p.category.label} · ${p.defaultMinutes} min · ${p.exercises.size} exercises · ${if (p.isImported) "from your calendar" else "built ${p.createdAt.atZone(vm.tc.zone).toLocalDate().format(DateTimeFormatter.ofPattern("MMM d, yyyy"))}"}")
                p.orderedExercises.take(4).forEach { ex ->
                    val s = Progression.suggest(ex, plan, vm.exercises)
                    Dim("${ex.name} ${ex.targetText}" + if (s.verdict == Progression.Verdict.Ready) " · ready to go up" else "")
                }
            }
        }
        item { SectionHeader("Starter programs", Icons.Default.AutoAwesome) }
        WorkoutTemplates.programs.forEach { prog ->
            item {
                SteadyCard {
                    Text(prog.name, fontWeight = FontWeight.Bold); Dim(prog.summary)
                    prog.workouts.forEach { t -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${t.name}: ${t.summary}", Modifier.weight(1f))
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
    val exercises = remember { mutableStateListOf<PresetExercise>().apply { existing?.orderedExercises?.forEach { add(it.copy()) } } }
    var picking by remember { mutableStateOf(false) }
    if (picking) { ExercisePicker(vm, g, { picking = false }) { n -> exercises.add(PresetExercise(name = n, orderIndex = exercises.size)); picking = false }; return }
    SkyScaffold(topBar = { BackTopBar(if (existing == null) "Build workout" else "Edit workout", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true) }
            item { ChoiceChips(WorkoutCategory.entries, category, { it.label }) { category = it } }
            item { Stepper("Length", "$minutes min", { if (minutes > 5) minutes -= 5 }, { minutes += 5 }) }
            item { LabeledSwitch("Outdoor", outdoor, { outdoor = it }) }
            item { OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes") }) }
            item { SectionHeader("Exercises", Icons.Default.List, trailing = { TextButton(onClick = { picking = true }) { Text("Add") } }) }
            val labels = Superset.labels(exercises.map { it.superset })
            fun group(ids: List<String?>) = ids.forEachIndexed { n, id -> if (exercises[n].superset != id) exercises[n] = exercises[n].copy(superset = id) }
            items(exercises.size) { i ->
                val ex = exercises[i]
                fun set(x: PresetExercise) { exercises[i] = x }
                SteadyCard {
                    Row(verticalAlignment = Alignment.CenterVertically) { labels[i]?.let { SupersetBadge(it) }; Text(ex.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        if (i > 0) IconButton(onClick = { val a = exercises[i - 1]; exercises[i - 1] = ex; exercises[i] = a; group(Superset.tidy(exercises.map { it.superset })) }) { Icon(Icons.Default.ArrowUpward, "Move ${ex.name} up") }
                        IconButton(onClick = { exercises.removeAt(i); group(Superset.tidy(exercises.map { it.superset })) }) { Icon(Icons.Default.Delete, "Remove ${ex.name}") } }
                    Stepper("Sets", "${ex.sets}", { if (ex.sets > 1) set(ex.copy(sets = ex.sets - 1)) }, { set(ex.copy(sets = ex.sets + 1)) })
                    Stepper("Reps", "${ex.reps}", { if (ex.reps > 1) set(ex.copy(reps = ex.reps - 1)) }, { set(ex.copy(reps = ex.reps + 1)) })
                    WeightField("Weight (blank: bodyweight)", ex.weightLbs, { w -> set(ex.copy(weightLbs = w)) })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField("Range low", ex.repRangeLow?.toDouble(), { v -> set(ex.copy(repRangeLow = v?.toInt())) }, Modifier.weight(1f), decimals = false)
                        NumberField("Range high", ex.repRangeHigh?.toDouble(), { v -> set(ex.copy(repRangeHigh = v?.toInt())) }, Modifier.weight(1f), decimals = false)
                    }
                    WeightField("Goes up by (blank: ${Units.lift(Progression.defaultIncrement(plan.exercise(ex.name, vm.exercises)))})", ex.incrementLbs, { v -> set(ex.copy(incrementLbs = v)) })
                    if (ex.repRange != null) LabeledSwitch("Drop reps to bottom when weight goes up", ex.dropToBottomOnIncrease, { v -> set(ex.copy(dropToBottomOnIncrease = v)) })
                    RestPicker(ex.restSeconds, vm.settings.value.restSeconds) { v -> set(ex.copy(restSeconds = v)) }
                    val ids = exercises.map { it.superset }
                    if (i + 1 < exercises.size && (ids[i] == null || ids[i] != ids[i + 1])) TextButton(onClick = { group(Superset.link(ids, i)) }, contentPadding = PaddingValues(0.dp)) { Text("Superset with ${exercises[i + 1].name}") }
                    if (ids[i] != null) TextButton(onClick = { group(Superset.unlink(ids, i)) }, contentPadding = PaddingValues(0.dp)) { Text("Take out of superset") }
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
                            exercises.forEachIndexed { i, x -> copy.exercises.add(x.copy(id = newId(), orderIndex = i)) }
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
    SkyScaffold(topBar = { BackTopBar("Choose exercise", close) }) { pad ->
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
        SkyScaffold(topBar = { BackTopBar(p, { picked = null }) }) { pad ->
            LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ex != null) {
                    item { Dim(ex.detail); Dim("Muscles: ${ex.muscles}") }
                    if (ex.photoURLs.isNotEmpty()) item { Dim("Photos: free-exercise-db (public domain), ${ex.photoURLs.size} online") }
                    items(ex.i) { step -> Text("• $step") }
                }
                item { LiftProgress(g.plan!!, p) }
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
        item { Dim("What repeats every week. A workout planned for one date takes over that day.") }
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
private fun DatedPlan(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val plan = g.plan!!; var moving by remember { mutableStateOf<Pair<TrainingSession, LocalDate>?>(null) }
    moving?.let { (s, d) -> MoveSessionDialog(vm, d, s) { moving = null } }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { open(Overlay.AddSession(vm.today)) }, Modifier.weight(1f)) { Text("Add a workout") }
            OutlinedButton(onClick = { open(Overlay.Settings(SettingsPageId.CONNECTIONS)) }, Modifier.weight(1f)) { Text(if (plan.hasTrainingFeed) "Calendars" else "Link a calendar") } } }
        item { SectionHeader("Next two weeks", Icons.Default.Event) }
        val days = (0L until 14L).map { vm.today.plusDays(it) }.map { it to plan.sessions(it, vm.tc.zone) }.filter { it.second.isNotEmpty() }
        if (days.isEmpty()) item { EmptyState("Nothing planned", "Add a workout here or on the calendar, or link your training app's calendar.") }
        items(days, key = { it.first.toString() }) { (d, sessions) ->
            SteadyCard { Text(if (d == vm.today) "Today" else d.format(DateTimeFormatter.ofPattern("EEEE, MMM d")), fontWeight = FontWeight.Bold)
                sessions.forEach { s -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { open(if (d == vm.today) Overlay.LogWorkout(d, null, s.name) else Overlay.DayPlan(d)) }.padding(vertical = 4.dp)) { Text(s.name)
                        Dim(listOfNotNull("${s.minutes} min", ClockText.format(s.startMinutes), s.intensity.label, s.sourceName?.let { "from $it" }, "done".takeIf { s.completed }).joinToString(" · ")) }
                    if (plan.canMove(s)) TextButton(onClick = { moving = s to d }) { Text("Move") }
                } } }
        }
    }
}

/** Weigh in before and after to learn how much you sweat (Settings, Training). */
@Composable
fun SweatTestScreen(vm: AppViewModel, g: SteadyGraph, close: () -> Unit) {
    val plan = g.plan!!
    var pre by remember { mutableStateOf<Double?>(null) }; var post by remember { mutableStateOf<Double?>(null) }
    var fluid by remember { mutableStateOf<Double?>(null) }; var minutes by remember { mutableStateOf<Double?>(60.0) }
    var temp by remember { mutableStateOf<Double?>(null) }; var hum by remember { mutableStateOf<Double?>(null) }
    var cat by remember { mutableStateOf(WorkoutCategory.CARDIO) }; var intensity by remember { mutableStateOf(WorkoutIntensity.MODERATE) }
    val draft = if (pre != null && post != null && minutes != null) SweatTest(date = vm.tc.now(), preWeightLbs = pre!!, postWeightLbs = post!!, fluidOunces = fluid ?: 0.0,
        minutes = minutes!!.toInt(), category = cat, intensity = intensity, tempF = temp, humidityPercent = hum, createdAt = vm.tc.now()) else null
    SkyScaffold(topBar = { BackTopBar("Sweat tests", close) }) { pad -> LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Dim("Weigh in dry before, train, towel off, weigh again, and record everything you drank.") }
        item { WeightField("Weight before", pre, { pre = it }) }
        item { WeightField("Weight after", post, { post = it }) }
        item { FluidField("Fluid drunk", fluid, { fluid = it }) }
        item { NumberField("Session length", minutes, { minutes = it }, suffix = "min", decimals = false) }
        item { ChoiceChips(WorkoutCategory.entries, cat, { it.label }) { cat = it }; ChoiceChips(WorkoutIntensity.entries, intensity, { it.label }) { intensity = it } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TemperatureField("Temperature", temp, { temp = it }, Modifier.weight(1f)); NumberField("Humidity", hum, { hum = it }, Modifier.weight(1f), suffix = "%") } }
        if (draft != null) item {
            SteadyCard(tint = if (draft.isPlausible) Tints.water else Tints.danger) {
                Text("You sweat about ${Units.perHour(draft.sweatRateOuncesPerHour)}", fontWeight = FontWeight.Bold)
                Dim("Lost ${fmt(draft.dehydrationPercent)}% of body mass" + if (draft.dehydrationPercent > 2) ". Past about 2%, performance falls off." else "")
                if (!draft.isPlausible) Text("That's more than anyone sweats. Check the two weights. It won't be used.", color = MaterialTheme.colorScheme.error)
            }
        }
        item { Button(enabled = draft != null, onClick = { val d = draft ?: return@Button; vm.mutatePlan { p, _ -> p.sweatTests.add(d) }; pre = null; post = null; fluid = null }) { Text("Save test") } }
        item { SectionHeader("History", Icons.Default.History) }
        items(plan.sweatTests.sortedByDescending { it.date }) { t -> Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("${t.date.atZone(vm.tc.zone).toLocalDate().format(DateTimeFormatter.ofPattern("MMM d, yyyy"))} · ${Units.perHour(t.sweatRateOuncesPerHour)}${if (!t.isPlausible) " (not used)" else ""}"); t.conditionsText?.let { Dim(it) } }
            IconButton(onClick = { vm.mutatePlan { p, _ -> p.sweatTests.removeAll { it.id == t.id } } }) { Icon(Icons.Default.Delete, "Delete") } } }
    }} }

/** Every exercise ever logged, latest first. */
@Composable
private fun Lifts(g: SteadyGraph) {
    val plan = g.plan!!; val all = remember(g) { LiftHistory.all(plan) }; var q by rememberSaveable { mutableStateOf("") }; var picked by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (all.isEmpty()) { item { EmptyState("No lifts yet", "Exercises show up here once you've logged sets of them.") }; return@LazyColumn }
        item { OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Search your exercises") }, singleLine = true) }
        items(all.filter { q.isBlank() || it.name.contains(q.trim(), true) }, key = { it.name.lowercase() }) { lift ->
            val last = lift.sessions.last(); val on = picked == lift.name; val max = lift.best?.oneRepMax
            SteadyCard(onClick = { picked = if (on) null else lift.name }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(lift.name, fontWeight = FontWeight.SemiBold); Dim("${last.date.format(DateTimeFormatter.ofPattern("MMM d"))} · ${lift.sessions.size} session${if (lift.sessions.size == 1) "" else "s"}") }
                    Column(horizontalAlignment = Alignment.End) { Text(if (max != null) Units.weight(max, 0..0) else "${lift.sessions.maxOf { it.mostReps }} reps", style = com.hunter.steady.ui.theme.readout(18)); Dim(if (max != null) "est. 1RM" else "best set") }
                }
                if (on) LiftProgress(plan, lift.name)
            }
        }
    }
}

private enum class LiftMeasure(val label: String, val of: (LiftHistory.Session) -> Double?) { MAX("Est. 1RM", { it.oneRepMax }), TOP("Top set", { it.topWeight }), VOLUME("Volume", { s -> s.volume.takeIf { it > 0 } }) }

/** How an exercise has gone: a chart, the bests, and every session. */
@Composable
fun LiftProgress(plan: Plan, name: String) {
    val h = remember(plan, name) { LiftHistory.of(name, plan) } ?: run { Dim("Not logged yet."); return }
    var measure by remember { mutableStateOf(LiftMeasure.MAX) }; val year = LocalDate.now().year
    fun day(d: LocalDate) = d.format(DateTimeFormatter.ofPattern(if (d.year == year) "MMM d" else "MMM d, yyyy"))
    @Composable fun line(label: String, value: String) = Row(Modifier.fillMaxWidth()) { Text(label, Modifier.weight(1f)); Text(value, color = com.hunter.steady.ui.theme.LocalSteady.current.textDim) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (h.isWeighted && h.sessions.size >= 2) {
            TextTabs(LiftMeasure.entries, measure, { it.label }) { measure = it }
            val first = h.sessions.first().date; val pts = h.sessions.mapNotNull { s -> measure.of(s)?.let { first.daysTo(s.date) to Units.shownWeight(it) } }
            if (pts.size < 2) Dim("No sets of ${OneRepMax.MOST_REPS} reps or fewer to estimate from.")
            else LineChart(listOf(Series(pts, Tints.workout, dots = true, fill = true)), first.daysTo(h.sessions.last().date) + 1, "$name, ${measure.label}, from ${fmt(pts.first().second)} to ${fmt(pts.last().second)} ${Units.weightName}")
        }
        h.best?.let { b -> line("Best est. 1RM", "${Units.weight(b.oneRepMax!!, 0..0)} · ${day(b.date)}") }
        h.heaviest?.let { line("Heaviest set", "${Units.lift(it.topWeight!!)} · ${day(it.date)}") } ?: h.sessions.maxByOrNull { it.mostReps }?.let { line("Most reps in a set", "${it.mostReps} · ${day(it.date)}") }
        if (h.best != null) Dim("Estimated one-rep max: weight × (1 + reps ÷ 30), from sets of ${OneRepMax.MOST_REPS} reps or fewer. Use it to compare sessions.")
        h.sessions.asReversed().take(12).forEach { s -> Text("${day(s.date)}: " + s.sets.joinToString(", ") { setText(it) }, style = MaterialTheme.typography.bodySmall) }
    }
}

/** "A1", "A2": which superset an exercise is in, and its place there. */
@Composable
fun SupersetBadge(label: String) = Text(label, Modifier.padding(end = 8.dp).clip(RoundedCornerShape(6.dp)).background(Tints.sleep.copy(alpha = .22f)).padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Tints.sleep)

@Composable
fun RestPicker(own: Int?, usual: Int, pick: (Int?) -> Unit) = PickerRow("Rest", own?.let(::restText) ?: "Usual (${restText(usual)})", listOf<Int?>(null) + REST_CHOICES, { it?.let(::restText) ?: "Usual (${restText(usual)})" }, pick)
val REST_CHOICES = listOf(30, 45, 60, 90, 120, 150, 180, 240, 300)
