package com.hunter.steady.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.platform.AppIcon
import com.hunter.steady.platform.TrainingFeed
import com.hunter.steady.platform.Widgets
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.SteadyIcons
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

// The longer sections of Settings.

private fun weekdayName(wd: Int) = swiftWeekdayToDayOfWeek(wd).getDisplayName(TextStyle.FULL, Locale.getDefault())
private fun signed(n: Int) = if (n > 0) "+$n" else "$n"

/** Your own carbs and fat, and days of the week that differ (75/Views/Settings/MacroGoalsView.swift). */
@Composable
fun MacroGoalsSettings(vm: AppViewModel, g: SteadyGraph) {
    val plan = g.plan!!; val profile = g.profile!!; val goals = plan.macroGoals; val t = vm.targets(g, vm.today) ?: return
    fun save(change: (MacroGoals) -> MacroGoals) = vm.mutatePlan { p, _ -> p.macroGoals = change(p.macroGoals) }
    // What the usual split comes to, as somewhere to start.
    val left = maxOf(0, t.calories - t.proteinGrams * 4)
    val startCarbs = ((t.carbGrams ?: (left / 2 / 4)) / 5 * 5).coerceIn(0, 800); val startFat = ((t.fatGrams ?: (left / 2 / 9)) / 5 * 5).coerceIn(0, 400)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SteadyCard {
            SectionHeader("Every day", SteadyIcons.get("pie"))
            LabeledSwitch("Set my own carbs", goals.carbs != null, { on -> save { it.copy(carbs = if (on) startCarbs else null) } })
            goals.carbs?.let { c -> Stepper("Carbs", "$c g", { save { it.copy(carbs = maxOf(0, c - 5)) } }, { save { it.copy(carbs = minOf(800, c + 5)) } }) }
            LabeledSwitch("Set my own fat", goals.fat != null, { on -> save { it.copy(fat = if (on) startFat else null) } })
            goals.fat?.let { f -> Stepper("Fat", "$f g", { save { it.copy(fat = maxOf(0, f - 5)) } }, { save { it.copy(fat = minOf(400, f + 5)) } }) }
            val c = goals.carbs; val f = goals.fat; val athlete = profile.mode == AppMode.ATHLETE
            Dim(when {
                c == null && f == null -> if (athlete) "Off, carbs and fat follow each day's training." else "Off, Steady splits what protein leaves."
                c != null && f != null -> "With ${plan.proteinTargetGrams} g protein that's ${"%,d".format(plan.proteinTargetGrams * 4 + c * 4 + f * 9)} of your ${"%,d".format(t.calories)} calories."
                c != null -> "Fat takes the calories that are left."
                else -> "Carbs take the calories that are left."
            } + if (athlete && (c != null || f != null)) " These replace the amounts worked out from your training." else "")
            if (goals.hasCarbGoal) {
                LabeledSwitch("Count net carbs", goals.netCarbs == true, { on -> save { it.copy(netCarbs = if (on) true else null) } })
                if (goals.netCarbs == true) Dim("Net carbs are carbs less fiber. European labels already leave fiber out, so those foods can read a little low.")
            }
        }
        SteadyCard {
            SectionHeader("Days that differ", SteadyIcons.get("calendar"))
            var openDay by remember { mutableStateOf<Int?>(null) }
            (0 until 7).map { vm.tc.firstDayOfWeek.plus(it.toLong()).value % 7 + 1 }.forEach { wd ->
                val d = goals.day(wd); val on = openDay == wd
                Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable { openDay = if (on) null else wd }, verticalAlignment = Alignment.CenterVertically) {
                    Text(weekdayName(wd), Modifier.weight(1f), fontWeight = if (on) FontWeight.SemiBold else null)
                    Dim(if (d.isEmpty) "Usual" else listOfNotNull(d.calorieShift?.takeIf { it != 0 }?.let { "${signed(it)} cal" }, d.protein?.let { "${it}P" }, d.carbs?.let { "${it}C" }, d.fat?.let { "${it}F" }).joinToString(" · "))
                    Icon(if (on) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = LocalSteady.current.textDim)
                }
                if (on) DayGoals(d, plan.proteinTargetGrams, goals.carbs ?: startCarbs, goals.fat ?: startFat, wd, { n -> save { it.set(n, wd) } }) { to -> save { it.set(d, to) }; vm.messages.post("Copied to ${weekdayName(to)}") }
            }
            val shift = goals.averageShift
            if (shift != 0) Dim("Across the week that averages ${kotlin.math.abs(shift)} calories a day ${if (shift > 0) "over" else "under"} your usual budget.")
            Dim("Calories move up or down from your usual budget, so it can keep learning. They count in streaks, stats, widgets and the Day Plan. Changing a goal also changes how past days score.")
        }
    }
}

@Composable
private fun DayGoals(d: MacroGoals.Day, protein: Int, carbs: Int, fat: Int, wd: Int, set: (MacroGoals.Day) -> Unit, copyTo: (Int) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 12.dp, bottom = 8.dp)) {
        val s = d.calorieShift ?: 0
        Stepper("Calories", if (s == 0) "Usual" else signed(s), { set(d.copy(calorieShift = maxOf(-1000, s - 50))) }, { set(d.copy(calorieShift = minOf(1500, s + 50))) })
        @Composable fun own(label: String, v: Int?, start: Int, range: IntRange, put: (Int?) -> Unit) {
            LabeledSwitch(label, v != null, { put(if (it) start else null) })
            v?.let { n -> Stepper("", "$n g", { put(maxOf(range.first, n - 5)) }, { put(minOf(range.last, n + 5)) }) }
        }
        own("Different protein", d.protein, protein, 40..400) { set(d.copy(protein = it)) }
        own("Different carbs", d.carbs, carbs, 0..800) { set(d.copy(carbs = it)) }
        own("Different fat", d.fat, fat, 0..400) { set(d.copy(fat = it)) }
        Dim("Anything off uses your everyday goal. Training still adds its calories on top, and a cut stops at a safe minimum.")
        if (!d.isEmpty) Row {
            Box { TextButton(onClick = { menu = true }) { Text("Copy to another day") }
                DropdownMenu(menu, { menu = false }) { (1..7).filter { it != wd }.forEach { o -> DropdownMenuItem({ Text(weekdayName(o)) }, onClick = { menu = false; copyTo(o) }) } } }
            TextButton(onClick = { set(MacroGoals.Day()) }) { Text("Back to usual") }
        }
    }
}

/** Private calendar links from TrainingPeaks and other training apps. Read-only, one way. */
@Composable
fun CalendarFeeds(vm: AppViewModel, g: SteadyGraph) {
    val plan = g.plan!!; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var tp by remember { mutableStateOf("") }; var name by remember { mutableStateOf("") }; var url by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }; var dropping by remember { mutableStateOf<Pair<String, String>?>(null) }
    suspend fun sync() { busy = true; status = TrainingFeed.sync(vm.repo, vm.tc, vm.exercises).fold({ it.summary }, { it.message }); busy = false }
    val ics = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch {
        status = runCatching {
            val events = ICSParser.parse(TrainingPeaksSync.decodeCalendar(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }), vm.tc.zone)
            if (events.isEmpty()) error("That file has no events Steady can read.")
            vm.repo.mutate { gr -> val p = gr.plan!!; TrainingPeaksSync.apply(events, p, vm.tc, "file", vm.exercises).also { p.buildImportedWorkouts(vm.tc.today(), vm.tc.now(), vm.exercises) } }?.summary
        }.getOrElse { it.message }
    } }
    val stamp = DateTimeFormatter.ofPattern("MMM d, h:mm a")
    @Composable fun linked(title: String, source: String, last: java.time.Instant?) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Dim(last?.let { "Last synced ${it.atZone(vm.tc.zone).format(stamp)}" } ?: "Not synced yet") }
        TextButton(onClick = { dropping = title to source }) { Text("Disconnect") }
    }
    dropping?.let { (title, source) -> AlertDialog(onDismissRequest = { dropping = null }, title = { Text("Disconnect $title?") }, text = { Text("Its sessions from today on are removed. Past ones, and anything you added yourself, stay.") },
        confirmButton = { TextButton(onClick = { vm.mutatePlan { p, _ -> p.disconnectCalendar(source, vm.today) }; dropping = null }) { Text("Disconnect") } }, dismissButton = { TextButton(onClick = { dropping = null }) { Text("Cancel") } }) }
    SteadyCard {
        SectionHeader("Training calendars", SteadyIcons.get("link"))
        Dim("Brings planned workouts from your training app onto your calendar. Steady only reads it.")
        if (plan.trainingPeaksConnected) linked("TrainingPeaks", "trainingpeaks", plan.trainingPeaksLastSync)
        plan.trainingFeeds.forEach { f -> linked(f.name, f.source, f.lastSync?.let { java.time.Instant.ofEpochMilli(it) }) }
        if (plan.hasTrainingFeed) OutlinedButton(enabled = !busy, onClick = { scope.launch { sync() } }) { Text(if (busy) "Syncing…" else "Sync now") }
        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (!plan.trainingPeaksConnected) {
            OutlinedTextField(tp, { tp = it }, Modifier.fillMaxWidth(), label = { Text("TrainingPeaks calendar link") }, singleLine = true)
            Button(enabled = !busy && TrainingPeaksSync.normalize(tp) != null, onClick = { val link = tp.trim(); scope.launch { vm.repo.mutate { it.plan?.trainingPeaksFeedURL = link }; tp = ""; sync() } }) { Text("Connect TrainingPeaks") }
            Dim("On trainingpeaks.com: Account Settings, then Calendar, then copy the calendar link. Planned workouts need a Premium account there.")
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = LocalSteady.current.hairline)
        Text("Another calendar", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name, like Intervals.icu") }, singleLine = true)
        OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Calendar (iCal) link") }, singleLine = true)
        val taken = plan.trainingFeeds.any { it.name.equals(name.trim(), true) }
        if (taken) Dim("You already have a calendar with that name.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && !taken && name.isNotBlank() && TrainingPeaksSync.normalize(url) != null, onClick = { val f = TrainingFeedLink(name.trim(), url.trim()); scope.launch { vm.repo.mutate { gr -> gr.plan?.let { p -> p.trainingFeeds = p.trainingFeeds + f } }; name = ""; url = ""; sync() } }) { Text("Add calendar") }
            OutlinedButton(onClick = { ics.launch(arrayOf("text/calendar", "application/octet-stream", "*/*")) }) { Text("Import .ics file") }
        }
        Dim("Synced when you open Steady, if it's been a few hours. Only sessions a calendar brought in are ever removed by it. Events that repeat by a rule aren't expanded.")
    }
}

/** Ten icons: each color, dark and light. */
@Composable
fun AppIconPicker(vm: AppViewModel, appIcon: String) {
    val ctx = LocalContext.current; val look = LocalSteady.current; val chosen = AppIcon.from(appIcon)
    SteadyCard {
        SectionHeader("App icon", SteadyIcons.get("patterns"))
        AppIcon.entries.chunked(5).forEach { row -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { i -> val on = i == chosen; val shape = RoundedCornerShape(14.dp)
                Image(painterResource(i.art), null, Modifier.weight(1f).aspectRatio(1f).border(if (on) 2.5.dp else 1.dp, if (on) look.accent else look.hairline, shape).padding(if (on) 4.dp else 0.dp).clip(RoundedCornerShape(11.dp))
                    .clickable { vm.updateSettings { it.copy(appIcon = i.raw) }; AppIcon.apply(ctx, i) }.semantics { contentDescription = "${i.label} icon"; selected = on }) }
        } }
        Dim("Your home screen can take a few seconds to change, and some launchers move the icon back to the app drawer.")
    }
}

@Composable
fun UnitsSection(vm: AppViewModel, units: UnitSettings) {
    val ctx = LocalContext.current.applicationContext
    fun set(u: UnitSettings) { vm.launch { vm.settingsStore.update { it.copy(units = u.encode()) }; vm.repo.graph?.let { Widgets.publish(ctx, it) } }
        if (u.volume != units.volume) { Units.use = u; vm.mutatePlan { p, _ -> p.waterStep = roundedWaterStep(p.waterStep) } } }
    SteadyCard {
        SectionHeader("Units", SteadyIcons.get("ruler"))
        ChoiceChips(listOf(UnitSettings.US to "US", UnitSettings.METRIC to "Metric"), listOf(UnitSettings.US to "US", UnitSettings.METRIC to "Metric").firstOrNull { it.first == units }, { it.second }) { set(it.first) }
        @Composable fun <T> pick(label: String, options: List<T>, now: T, name: (T) -> String, choose: (T) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); ChoiceChips(options, now, name, choose) }
        Dim("Sets everything below, and you can still change any one.")
        pick("Recipes and groceries", FoodUnitSystem.entries, units.food, { if (it == FoodUnitSystem.US) "cups, oz" else "g, ml" }) { set(units.copy(food = it)) }
        pick("Weight", WeightUnit.entries, units.weight, { it.raw }) { set(units.copy(weight = it)) }
        pick("Height and body", LengthUnit.entries, units.length, { it.raw }) { set(units.copy(length = it)) }
        pick("Distance", DistanceUnit.entries, units.distance, { it.raw }) { set(units.copy(distance = it)) }
        pick("Water", VolumeUnit.entries, units.volume, { it.raw }) { set(units.copy(volume = it)) }
        pick("Temperature", TemperatureUnit.entries, units.temperature, { "°" + it.raw.uppercase() }) { set(units.copy(temperature = it)) }
        Dim("Changes how amounts are shown and typed. What you've logged stays the same, and saved recipes change with it. Food you log has its own units where you log it.")
    }
}

private fun widgetName(m: WidgetMetric) = if (m == WidgetMetric.WEIGHT) "Streak" else m.label

/** What each size of the Today widget shows, and its buttons. */
@Composable
fun WidgetSettings(vm: AppViewModel, g: SteadyGraph) {
    val s by vm.settings.collectAsState(); val ctx = LocalContext.current; val tracked = g.plan!!.enabledGoals.map { it.raw }
    fun List<String>.packed() = joinToString(",")
    fun String.parts() = split(",").filter { it.isNotBlank() }
    fun save(change: (com.hunter.steady.data.AppSettings) -> com.hunter.steady.data.AppSettings) = vm.launch { vm.settingsStore.update(change); vm.repo.graph?.let { Widgets.publish(ctx.applicationContext, it) } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        @Composable fun size(title: String, size: WidgetSize, custom: String, put: (String) -> Unit) {
            val now = WidgetLayout.metrics(size, custom.parts(), tracked)
            SteadyCard {
                SectionHeader(title, SteadyIcons.get("layers"))
                now.forEachIndexed { i, m -> PickerRow(if (now.size == 1) "Shows" else "Spot ${i + 1}", widgetName(m), WidgetMetric.entries, ::widgetName) { new -> put(WidgetLayout.placing(new, i, now).map { it.raw }.packed()) } }
                if (custom.isNotBlank()) TextButton(onClick = { put("") }, contentPadding = PaddingValues(0.dp)) { Text("Back to standard") }
            }
        }
        size("Small", WidgetSize.SMALL, s.widgetLayoutSmall) { v -> save { it.copy(widgetLayoutSmall = v) } }
        size("Medium", WidgetSize.MEDIUM, s.widgetLayoutMedium) { v -> save { it.copy(widgetLayoutMedium = v) } }
        size("Large", WidgetSize.LARGE, s.widgetLayoutLarge) { v -> save { it.copy(widgetLayoutLarge = v) } }
        SteadyCard {
            SectionHeader("Buttons")
            val now = WidgetLayout.buttons(WidgetSize.MEDIUM, s.widgetButtons.parts())
            now.forEachIndexed { i, a -> PickerRow("Button ${i + 1}", a.label, WidgetAction.entries, { it.label }) { new ->
                val out = now.toMutableList(); val was = out.indexOf(new); if (was >= 0) out[was] = out[i]; out[i] = new; save { it.copy(widgetButtons = out.map { b -> b.raw }.packed()) } } }
            PickerRow("Tapping the protein widget", WidgetLayout.proteinTap(s.proteinTap).label, WidgetLayout.proteinTapChoices, { it.label }) { a -> save { it.copy(proteinTap = a.raw) } }
        }
        Dim("Add one from your home screen: hold an empty spot, tap Widgets, then Steady. Your weight is never shown on a widget.", Modifier.padding(horizontal = 4.dp))
    }
}

/** A labelled row whose value opens a menu. */
@Composable
fun <T> PickerRow(label: String, value: String, options: List<T>, name: (T) -> String, pick: (T) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { menu = true }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box { Text(value, color = LocalSteady.current.accent, fontWeight = FontWeight.SemiBold)
            DropdownMenu(menu, { menu = false }) { options.forEach { o -> DropdownMenuItem({ Text(name(o)) }, onClick = { menu = false; pick(o) }) } } }
        Icon(Icons.Default.UnfoldMore, null, Modifier.padding(start = 4.dp).size(18.dp), tint = LocalSteady.current.textDim)
    }
}
