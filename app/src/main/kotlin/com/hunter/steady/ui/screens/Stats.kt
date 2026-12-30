package com.hunter.steady.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.SteadyIcons
import com.hunter.steady.ui.theme.Tints
import com.hunter.steady.ui.theme.readout
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** [phrase] finishes a sentence: "Down 3 lb this month". [review] names the period to the coach. */
enum class StatRange(val label: String, val phrase: String, val title: String, val review: String) {
    TODAY("Today", "today", "Today in review", "DAY"), D7("7D", "this week", "Week in review", "WEEK"), D30("30D", "this month", "Month in review", "MONTH"),
    D90("90D", "these 90 days", "90 days in review", "90 DAYS"), YTD("YTD", "this year", "Year so far in review", "YEAR SO FAR"), ALL("All", "all time", "All time in review", "FULL HISTORY"),
    CUSTOM("Custom", "in this range", "Your range in review", "PERIOD")
}

private enum class StatsTab(val label: String) { BODY("Body"), FOOD("Food") }

private fun hm(minutes: Int) = if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
private fun of(hits: Int, all: Int, unit: String = "day") = "$hits of $all $unit${if (all == 1) "" else "s"}"
private fun List<Double>.mean() = if (isEmpty()) 0.0 else average()
private fun count(v: Double) = "%,d".format(v.roundToIntSwift())

/** Port of 75/Views/Stats/StatsView.swift: two tabs over one range, each chart led by its answer in words. */
@Composable
fun StatsScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit = {}) {
    val plan = g.plan!!; val profile = g.profile!!; val today = vm.today; val zone = vm.tc.zone; val look = LocalSteady.current
    val s by vm.settings.collectAsState(); val nights by vm.nights.collectAsState()
    var tab by rememberSaveable { mutableStateOf(StatsTab.BODY) }
    var range by rememberSaveable { mutableStateOf(StatRange.D30) }
    var from by rememberSaveable { mutableStateOf(today.minusDays(14)) }; var to by rememberSaveable { mutableStateOf(today) }
    var showGoal by rememberSaveable { mutableStateOf(true) }
    val start = when (range) {
        StatRange.TODAY -> today; StatRange.D7 -> today.minusDays(6); StatRange.D30 -> today.minusDays(29); StatRange.D90 -> today.minusDays(89)
        StatRange.YTD -> LocalDate.of(today.year, 1, 1); StatRange.ALL -> plan.historyStart; StatRange.CUSTOM -> from
    }
    val end = if (range == StatRange.CUSTOM) to else today
    val days = remember(g, start, end) { plan.days.filter { it.date in start..end }.sortedBy { it.date } }
    val book = remember(g) { vm.book(g)!! }; val trend = remember(g, start, end) { CalorieEngine.weightTrend(plan).filter { it.date in start..end } }
    fun idx(d: LocalDate) = start.daysTo(d)
    var reviewing by remember { mutableStateOf(false) }
    if (reviewing) CoachReviewDialog(vm, g, range.title, range.review, days) { reviewing = false }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Stats", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
        item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextTabs(StatsTab.entries, tab, { it.label }) { tab = it }
            TextTabs(StatRange.entries, range, { it.label }, spread = true) { range = it }
            if (range == StatRange.CUSTOM) Row(verticalAlignment = Alignment.CenterVertically) {
                DateButton(from, plan.historyStart, today) { from = it; if (to < it) to = it }; Text("to", color = look.textDim); DateButton(to, from, today) { to = it }
            }
        } }
        if (tab == StatsTab.BODY) {
            val delta = if (trend.size >= 2) trend.last().trend - trend.first().trend else 0.0
            item { Tiles(listOfNotNull(
                if (s.hideWeight) null else Triple(Units.weightChange(delta), "${Units.weightUnit} trend", Tints.weight),
                Triple(hm(days.sumOf { it.workoutMinutes }), "exercise", Tints.workout),
                Triple(Units.waterTotalAmount(days.sumOf { it.water } / maxOf(1, days.size)), "avg ${Units.waterUnit} water", Tints.water))) }
            item { InsightsCard(plan, today, nights) }
            item {
                if (s.hideWeight) SteadyCard { Dim("Weight is hidden (Settings → Privacy).") }
                else SteadyCard(tint = Tints.weight, onClick = { open(Overlay.WeightHistory) }) {
                    val goal = profile.mode.tracksGoalWeight
                    SectionHeader("Weight", Icons.Default.MonitorWeight, Tints.weight, opens = true)
                    if (trend.isEmpty()) Dim("No weigh-ins in this range yet.") else {
                        if (trend.size > 1) Headline(if (abs(Units.shownWeight(delta)) < 0.05) "Holding steady" else "${if (delta < 0) "Down" else "Up"} ${Units.weightValue(abs(delta), 1..1)} ${Units.weightUnit}", "${range.phrase}, by the smoothed trend")
                        DayChart(start, end, "Weight trend from ${Units.weight(trend.first().trend)} to ${Units.weight(trend.last().trend)}",
                            lines = listOf(Series(trend.mapNotNull { p -> p.raw?.let { idx(p.date) to Units.shownWeight(it) } }, Tints.weight.copy(alpha = .35f), dots = true), Series(trend.map { idx(it.date) to Units.shownWeight(it.trend) }, Tints.weight)),
                            goal = if (goal && showGoal) Units.shownWeight(plan.goalWeight) else null)
                        if (goal) Row(verticalAlignment = Alignment.CenterVertically) {
                            Dim(plan.projectedGoalDate(today)?.let { "At your pace, goal around ${it.format(DateTimeFormatter.ofPattern(if (it.year == today.year) "MMM d" else "MMM d, yyyy"))}" } ?: "", Modifier.weight(1f))
                            TextButton(onClick = { showGoal = !showGoal }) { Text(if (showGoal) "Hide goal" else "Show goal") }
                        }
                    }
                }
            }
            item { val d = days.filter { it.water > 0 }
                ChartCard("Water", Icons.Default.WaterDrop, Tints.water, "Full-strength bars reached that day's water goal, the dashed line.", "${Units.waterTotal(d.map { it.water }.mean())} a day", "Goal reached ${of(d.count { it.waterOunces >= book.targets(it.date).waterOunces }, d.size)}", d.isEmpty(), "Water logs appear here.") {
                    fun shown(oz: Double) = if (Units.isMetricWater) Units.shownSmall(oz) / 1000 else oz
                    DayChart(start, end, "Water by day", d.map { DayBar(it.date, shown(it.water), Tints.water.met(it.waterOunces >= book.targets(it.date).waterOunces)) }, target = { shown(book.targets(it).waterOunces.toDouble()) })
                } }
            item { val d = days.filter { it.workoutMinutes > 0 }; val all = days.flatMap { it.workouts }; val kinds = all.map { it.category }.distinct().sortedBy { it.ordinal }
                ChartCard("Workouts", SteadyIcons.get("run"), Tints.workout, "Minutes per day, split by the type of workout.", hm(all.sumOf { it.minutes }), "${all.size} workout${if (all.size == 1) "" else "s"} ${range.phrase}", d.isEmpty(), "Logged workouts stack up here by type.") {
                    DayChart(start, end, "Workout minutes by day", d.map { x -> DayBar(x.date, kinds.map { k -> x.workouts.filter { it.category == k }.sumOf { it.minutes }.toDouble() to k.tint }) }); Legend(kinds.map { it.label to it.tint })
                } }
            val slept = nights.filter { it.key in start..end }.toSortedMap()
            if (slept.isNotEmpty()) item { ChartCard("Sleep", SteadyIcons.get("sleep"), Tints.sleep, "Hours a night, from Health Connect. It keeps the last two weeks here.", "${sleepText(slept.values.average())} a night", "Goal met ${of(slept.values.count { it >= plan.sleepGoalHours - .05 }, slept.size, "night")}", false, "") {
                DayChart(start, end, "Hours of sleep by night", slept.map { DayBar(it.key, it.value, Tints.sleep.met(it.value >= plan.sleepGoalHours - .05)) }, goal = plan.sleepGoalHours) } }
            if (profile.mode == AppMode.ATHLETE) item {
                val load = remember(g) { TrainingCoach.history(plan, today) }; val d = load.filter { it.date in start..end }; val gain = if (d.isEmpty()) 0 else (d.last().fitness - d.first().fitness).roundToIntSwift()
                ChartCard("Fitness & Form", Icons.Default.MonitorHeart, look.accent, "Fitness is your training averaged over six weeks, fatigue over one. Form is the gap between them.", if (gain == 0) "Fitness is level" else "Fitness ${if (gain > 0) "up" else "down"} ${abs(gain)}", d.lastOrNull()?.let { "Now ${it.fitness.roundToIntSwift()}, with form at ${it.form.roundToIntSwift()}" } ?: "", d.size < 2 || load.size < 21, "Three weeks of workouts and this fills in.") {
                    DayChart(start, end, "Fitness and fatigue over time", lines = listOf(Series(d.map { idx(it.date) to it.fitness }, look.accent), Series(d.map { idx(it.date) to it.fatigue }, Tints.warn))); Legend(listOf("Fitness" to look.accent, "Fatigue" to Tints.warn)) }
            }
            item {
                val ms = plan.measurements.filter { it.date in start..end }.sortedBy { it.date }
                val parts = listOf<Triple<String, Color, (MeasurementLog) -> Double?>>(Triple("Waist", Tints.weight, { it.waist }), Triple("Hips", Tints.photo, { it.hips }), Triple("Chest", Tints.water, { it.chest }), Triple("Arm", Tints.workout, { it.arm }), Triple("Thigh", Tints.food, { it.thigh }))
                    .map { (l, c, get) -> l to Series(ms.mapNotNull { m -> get(m)?.let { idx(m.date) to Units.shownLength(it) } }, c, dots = true) }.filter { it.second.points.isNotEmpty() }
                SteadyCard(tint = Tints.weight) {
                    SectionHeader("Measurements", SteadyIcons.get("ruler"), Tints.weight)
                    if (parts.isEmpty()) Dim("Track waist, hips, chest, arm and thigh.") else { DayChart(start, end, "Body measurements over time", lines = parts.map { it.second }); Legend(parts.map { it.first to it.second.color }) }
                    TextButton(onClick = { open(Overlay.Settings(SettingsPageId.BODY)) }, contentPadding = PaddingValues(0.dp)) { Text("Log measurements") }
                }
            }
        } else {
            val logged = days.filter { it.totalCalories > 0 }; val facts = days.map { it.date to it.totalFacts }
            item { SteadyCard(tint = look.accent, onClick = { reviewing = true }) { Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, null, tint = look.accent); Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(range.title, fontWeight = FontWeight.SemiBold); Dim("Eating patterns from ${range.phrase}, with suggested swaps") }
                Icon(Icons.Default.ChevronRight, null, tint = look.textDim) } } }
            item { Tiles(listOf(Triple(count(logged.map { it.totalCalories.toDouble() }.mean()), "avg cal", Tints.food), Triple(count(logged.map { it.totalProtein.toDouble() }.mean()), "avg g protein", Tints.workout),
                Triple(count(logged.map { it.totalFacts.fiberGrams }.mean()), "avg g fiber", GREEN), Triple(count(logged.map { it.totalFacts.sodiumMg }.mean()), "avg mg sodium", Tints.sleep),
                Triple(fmt(days.sumOf { it.standardDrinks }), "drinks", Tints.alcohol), Triple("${logged.size}/${maxOf(1, days.size)}", "days logged", Tints.supplement))) }
            item { ChartCard("Calories", Icons.Default.LocalFireDepartment, Tints.food, "Each bar is a day. Red days went over that day's budget, the dashed line.", "${count(logged.map { it.totalCalories.toDouble() }.mean())} cal a day", "On budget ${of(logged.count { it.totalCalories <= book.targets(it.date).calories }, logged.size)}", logged.isEmpty(), "Log food to see calories here.") {
                DayChart(start, end, "Calories by day", logged.map { DayBar(it.date, it.totalCalories.toDouble(), if (it.totalCalories <= book.targets(it.date).calories) Tints.food else Tints.danger) }, target = { book.targets(it).calories.toDouble() }) } }
            item { val d = days.filter { it.totalProtein > 0 }
                ChartCard("Protein", SteadyIcons.get("fish"), Tints.workout, "Full-strength bars reached that day's protein target, the dashed line.", "${count(d.map { it.totalProtein.toDouble() }.mean())} g a day", "Target reached ${of(d.count { it.totalProtein >= book.targets(it.date).proteinGrams }, d.size)}", d.isEmpty(), "Protein shows up once you log food.") {
                    DayChart(start, end, "Protein by day", d.map { DayBar(it.date, it.totalProtein.toDouble(), Tints.workout.met(it.totalProtein >= book.targets(it.date).proteinGrams)) }, target = { book.targets(it).proteinGrams.toDouble() }) } }
            for ((name, tint, get) in listOf<Triple<String, Color, (NutritionFacts) -> Double>>(Triple("Carbs", Tints.food, { it.carbsGrams }), Triple("Fat", Tints.alcohol, { it.fatGrams }))) item { val d = facts.map { it.first to get(it.second) }.filter { it.second > 0 }
                ChartCard(name, null, tint, "Grams per day.", "${count(d.map { it.second }.mean())} g a day", "Logged ${of(d.size, days.size)}", d.isEmpty(), "$name shows up once foods carry detailed nutrition.") {
                    DayChart(start, end, "$name by day", d.map { DayBar(it.first, it.second, tint) }, target = if (vm.targets(g, today)?.carbGrams == null) null else { x -> book.targets(x).let { if (name == "Carbs") it.carbGrams else it.fatGrams }?.toDouble() }) } }
            item { WhenYouEat(days, zone) }
            item { MealTimes(days, zone) }
            item {
                val foods = days.flatMap { it.foods }; val kinds = listOf("green" to "Green", "orange" to "Orange", "red" to "Red", null to "Unrated"); val rated = foods.filter { it.density != null }.sumOf { it.calories }
                ChartCard("Calorie density", SteadyIcons.get("density"), GREEN, "Green foods are under 1 calorie per gram, orange 1 to 2.4, red over 2.4. Unrated foods, such as quick adds, are grey.", "${if (rated == 0) 0 else foods.filter { it.density == "green" }.sumOf { it.calories } * 100 / rated}% green", "Share of rated calories ${range.phrase}", foods.sumOf { it.calories } == 0, "Log foods to see how much of what you eat is green or red.") {
                    DayChart(start, end, "Calories by density", days.filter { it.foods.isNotEmpty() }.map { d -> DayBar(d.date, kinds.map { (k, _) -> d.foods.filter { it.density == k }.sumOf { it.calories }.toDouble() to Tints.density(k) }) }); Legend(kinds.map { it.second to Tints.density(it.first) }) }
            }
            item { val d = facts.map { it.first to it.second.fiberGrams }.filter { it.second > 0 }
                ChartCard("Fiber", SteadyIcons.get("leaf"), GREEN, "Grams per day. Full-strength bars reached 28 g.", "${count(d.map { it.second }.mean())} g a day", "28 g or more ${of(d.count { it.second >= 28 }, d.size)}", d.isEmpty(), "Fiber shows up once foods carry detailed nutrition.") {
                    DayChart(start, end, "Fiber by day", d.map { DayBar(it.first, it.second, GREEN.met(it.second >= 28)) }, goal = 28.0) } }
            item { val d = facts.map { it.first to it.second.sodiumMg }.filter { it.second > 0 }
                ChartCard("Sodium", null, Tints.sleep, "Milligrams per day. Red bars went over 2,300 mg, the dashed line.", "${count(d.map { it.second }.mean())} mg a day", "Over 2,300 mg ${of(d.count { it.second > 2300 }, d.size)}", d.isEmpty(), "Sodium shows up once foods carry detailed nutrition.") {
                    DayChart(start, end, "Sodium by day", d.map { DayBar(it.first, it.second, if (it.second > 2300) Tints.danger else Tints.sleep) }, goal = 2300.0) } }
            if (s.fastingEnabled) item { val d = Fasting.eatingWindows(days); val goal = maxOf(1, 24 - Fasting.targetHours(s.fastingTargetHours)).toDouble()
                ChartCard("Eating window", Icons.Default.Timer, Tints.food, "Hours from the first food of the day to the last. Shorter bars are longer fasts. The dashed line is your ${goal.toInt()}-hour target.", "${fmt(d.map { it.second }.mean())} hours", "Within target ${of(d.count { it.second <= goal }, d.size)}", d.isEmpty(), "Log meals and each day's first-to-last-food window shows up here.") {
                    DayChart(start, end, "Eating window by day", d.map { DayBar(it.first, it.second, if (it.second <= goal) look.accent else Tints.warn) }, goal = goal) } }
            item { val d = days.filter { it.standardDrinks > 0 }
                ChartCard("Alcohol", SteadyIcons.get("wine"), Tints.alcohol, "Standard drinks per day.", "${fmt(d.sumOf { it.standardDrinks })} drinks", "On ${of(d.size, days.size)}", d.isEmpty(), "No drinks logged in this range.") { DayChart(start, end, "Drinks by day", d.map { DayBar(it.date, it.standardDrinks, Tints.alcohol) }) } }
            val labs = plan.labs.filter { !it.isEmpty && it.date in start..end }.sortedBy { it.date }
            if (labs.isNotEmpty()) item {
                val lines = listOf<Triple<String, Color, (LabResult) -> Double?>>(Triple("LDL", Tints.danger, { it.ldl }), Triple("HDL", Tints.supplement, { it.hdl }), Triple("Triglycerides", Tints.food, { it.triglycerides }), Triple("Glucose", Tints.water, { it.fastingGlucose }))
                    .map { (l, c, get) -> l to Series(labs.mapNotNull { x -> get(x)?.let { idx(x.date) to it } }, c, dots = true) }.filter { it.second.points.isNotEmpty() }
                SteadyCard(tint = Tints.supplement) { SectionHeader("Lab panels", SteadyIcons.get("lab"), Tints.supplement, info = "Your logged panels in mg/dL. Worth taking to your doctor; not medical advice.")
                    if (lines.isNotEmpty()) { DayChart(start, end, "Lab panels over time", lines = lines.map { it.second }); Legend(lines.map { it.first to it.second.color }) }
                    labs.forEach { l -> Dim("${l.date.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))}: " + listOfNotNull(l.ldl?.let { "LDL ${fmt(it, 0)}" }, l.hdl?.let { "HDL ${fmt(it, 0)}" }, l.triglycerides?.let { "triglycerides ${fmt(it, 0)}" }, l.fastingGlucose?.let { "glucose ${fmt(it, 0)}" }, l.a1c?.let { "A1C ${fmt(it)}%" },
                        l.ferritin?.let { "ferritin ${fmt(it, 0)} ng/mL" }, l.hemoglobin?.let { "hemoglobin ${fmt(it)} g/dL" }, l.transferrinSaturation?.let { "TSAT ${fmt(it, 0)}%" }).joinToString(" · ")) } }
            }
            if (end == today) item { NutritionReport(days.lastOrNull { it.date == today }) }
        }
    }
}

private val GREEN get() = Tints.density("green")
private fun Color.met(yes: Boolean) = if (yes) this else copy(alpha = .3f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateButton(date: LocalDate, first: LocalDate, last: LocalDate, pick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }; val utc = java.time.ZoneOffset.UTC
    TextButton(onClick = { open = true }) { Text(date.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))) }
    if (open) { val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(utc).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { open = false }, confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { pick(java.time.Instant.ofEpochMilli(it).atZone(utc).toLocalDate().coerceIn(minOf(first, last), last)) }; open = false }) { Text("Done") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }) { DatePicker(state) } }
}

/** Three to a row: the number, then what it is. */
@Composable
private fun Tiles(tiles: List<Triple<String, String, Color>>) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    tiles.chunked(3).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { row.forEach { (v, l, c) ->
        Column(Modifier.weight(1f).panel(radius = 14.dp).padding(vertical = 10.dp, horizontal = 4.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(v, style = readout(22), maxLines = 1); Row(verticalAlignment = Alignment.CenterVertically) { androidx.compose.foundation.Canvas(Modifier.size(5.dp)) { drawCircle(c) }; Text(l, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelSmall, color = LocalSteady.current.textDim, maxLines = 1) } } } } }
}

@Composable
private fun Headline(value: String, note: String) = Column(Modifier.semantics(mergeDescendants = true) {}) { Text(value, style = readout(26)); if (note.isNotEmpty()) Dim(note) }

/** A chart led by its answer in large type. */
@Composable
private fun ChartCard(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, tint: Color, info: String, value: String, note: String, empty: Boolean, emptyText: String, chart: @Composable () -> Unit) =
    SteadyCard(tint = tint) { SectionHeader(title, icon, tint, info = info); if (empty) Dim(emptyText) else { Headline(value, note); Spacer(Modifier.height(4.dp)); chart() } }

/** Calories across the clock, by macro, averaged per day logged so a week and a quarter read the same. */
@Composable
private fun WhenYouEat(days: List<DayLog>, zone: java.time.ZoneId) {
    val buckets = EatingRhythm.byTimeOfDay(days, zone); val late = EatingRhythm.shareAfter(20, days, zone); val look = LocalSteady.current
    SteadyCard(tint = Tints.food) {
        SectionHeader("When you eat", Icons.Default.Schedule, Tints.food, info = "Calories in each two hours of an average day, by the time each food was eaten.")
        if (buckets.none { it.totalCalories > 0 }) { Dim("Log a few meals to see this. It uses the time each food was eaten."); return@SteadyCard }
        late?.let { Headline("${(it * 100).roundToIntSwift()}% after 8 PM", "Share of the day's calories") }
        val macros = listOf<Triple<String, Color, (EatingRhythm.Bucket) -> Double>>(Triple("Carbs", Tints.food, { it.carbCalories }), Triple("Protein", Tints.workout, { it.proteinCalories }), Triple("Fat", Tints.alcohol, { it.fatCalories }), Triple("Unlabelled", look.textDim, { it.unattributedCalories }))
        val top = buckets.maxOf { it.totalCalories }
        Row(Modifier.fillMaxWidth().height(130.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) { buckets.forEach { b -> Column(Modifier.weight(1f)) {
            macros.reversed().forEach { (_, c, get) -> val h = 126 * get(b) / top; if (h > 0) Box(Modifier.fillMaxWidth().height(h.dp).background(c)) } } } }
        Row(Modifier.fillMaxWidth()) { listOf("12 AM", "6 AM", "12 PM", "6 PM").forEach { Dim(it, Modifier.weight(1f)) } }
        Legend(macros.map { it.first to it.second })
    }
}

/** When each meal really happens, and how big it is. */
@Composable
private fun MealTimes(days: List<DayLog>, zone: java.time.ZoneId) {
    val timings = EatingRhythm.timings(days, zone); val w = EatingRhythm.window(days, zone)
    SteadyCard(tint = Tints.food) {
        SectionHeader("Meal times", Icons.Default.AccessTime, Tints.food)
        if (timings.isEmpty()) { Dim("Once meals are logged with their times, each one's usual hour and size shows up here."); return@SteadyCard }
        w?.let { Dim("First food around ${ClockText.format(it.averageFirstMinutes)}, last around ${ClockText.format(it.averageLastMinutes)}: a ${fmt(it.hours)}-hour window across ${it.daysCounted} day${if (it.daysCounted == 1) "" else "s"}.") }
        timings.forEach { m -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(m.meal.label, fontWeight = FontWeight.Medium); Dim("${m.daysLogged} day${if (m.daysLogged == 1) "" else "s"} · ${m.averageCalories} cal · ${m.averageProtein} g protein") }
            Column(horizontalAlignment = Alignment.End) { Text(ClockText.format(m.averageMinutesOfDay), fontWeight = FontWeight.SemiBold, color = Tints.meal(m.meal)); m.swingString?.let { Dim(it) } } } }
    }
}

/** Nutrition report for a day (NutritionViews.swift): macro split, keep-under limits, get-enough goals. Guidance, not medical advice. */
@Composable
fun NutritionReport(day: DayLog?) {
    SteadyCard {
        SectionHeader("Today's nutrition", Icons.Default.Assessment)
        if (day == null || day.foods.isEmpty()) { Dim("Log food to see today's report."); return@SteadyCard }
        val f = day.totalFacts; val p = day.foodProtein.toDouble()
        val kc = (f.carbsGrams * 4 + p * 4 + f.fatGrams * 9).coerceAtLeast(1.0)
        Text("Split: carbs ${(f.carbsGrams * 4 / kc * 100).roundToIntSwift()}% · protein ${(p * 4 / kc * 100).roundToIntSwift()}% · fat ${(f.fatGrams * 9 / kc * 100).roundToIntSwift()}%")
        Text("Keep under", fontWeight = FontWeight.SemiBold)
        listOf(Triple("Saturated fat", f.saturatedFatGrams, 20.0), Triple("Sodium (mg)", f.sodiumMg, 2300.0), Triple("Added sugar", f.addedSugarGrams, 50.0), Triple("Cholesterol (mg)", f.cholesterolMg, 300.0))
            .forEach { (l, v, lim) -> Text("$l: ${fmt(v, 0)} / ${fmt(lim, 0)}"); Bar(v / lim, if (v > lim) Tints.danger else Tints.supplement) }
        Text("Get enough", fontWeight = FontWeight.SemiBold)
        listOf(Triple("Fiber", f.fiberGrams, 28.0), Triple("Potassium (mg)", f.potassiumMg, 4700.0), Triple("Calcium (mg)", f.calciumMg, 1300.0), Triple("Iron (mg)", f.ironMg, 18.0))
            .forEach { (l, v, goal) -> Text("$l: ${fmt(v, 0)} / ${fmt(goal, 0)}"); Bar(v / goal, Tints.water) }
        if (day.foods.any { it.partialNutrition }) Dim("Some foods only listed macros. What they left out is unknown, not zero.")
        Dim("FDA Daily Value references. Guidance, not a medical assessment.")
    }
}

/** What Steady has noticed, worked out on this phone. */
@Composable
fun InsightsCard(plan: Plan, today: LocalDate, sleep: Map<LocalDate, Double> = emptyMap()) {
    val ps = remember(plan, today, sleep) { InsightsEngine.patterns(plan, sleep, today) }
    SteadyCard(tint = Tints.sleep) {
        SectionHeader("Patterns", SteadyIcons.get("patterns"), Tints.sleep)
        if (ps.isEmpty()) { Dim("No patterns yet. Steady compares alcohol and weight, sleep and appetite, and weekends and weekdays as you log more."); return@SteadyCard }
        ps.forEach { Column(Modifier.padding(vertical = 4.dp)) { Text(it.title, fontWeight = FontWeight.SemiBold); Dim(it.detail) } }
        Dim("From your last 90 days.")
    }
}

/** The coach's read of a stretch of eating: what went well, and swaps worth trying. */
@Composable
fun CoachReviewDialog(vm: AppViewModel, g: SteadyGraph, title: String, period: String, days: List<DayLog>, close: () -> Unit) {
    var review by remember { mutableStateOf<com.hunter.steady.platform.Coach.Review?>(null) }; var error by remember { mutableStateOf<String?>(null) }; var lap by remember { mutableIntStateOf(0) }
    LaunchedEffect(lap) {
        error = null; review = null; val t = vm.targets(g, vm.today) ?: return@LaunchedEffect
        try { review = vm.coach.reviewWeek(days, t, if (vm.settings.value.labAwareCoaching) com.hunter.steady.platform.Coach.Labs.of(g.plan!!, g.profile!!.sex, vm.today) else null, FoodPreferences.of(g.plan!!), period) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "The review didn't come back. Try again." }
    }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, confirmButton = { TextButton(onClick = close) { Text("Done") } }, dismissButton = { if (error != null) TextButton(onClick = { lap++ }) { Text("Try again") } }, text = {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) { item { when {
            error != null -> Text(error!!); review == null -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp)); Text("Reading what you ate…", Modifier.padding(start = 12.dp)) }
            else -> review!!.let { r -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(r.headline, fontWeight = FontWeight.SemiBold); r.wins.forEach { Row { Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = Tints.supplement); Text(it, Modifier.padding(start = 8.dp)) } }
                r.suggestions.forEach { (issue, swap) -> Column { Text(issue, fontWeight = FontWeight.Medium); Dim(swap) } }; Dim("Written by Gemini from your food log. Not medical advice.") } }
        } } }
    })
}
