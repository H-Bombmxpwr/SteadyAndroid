package com.hunter.steady.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.Tints
import java.time.LocalDate

enum class StatRange(val label: String) { TODAY("Today"), D7("7D"), D30("30D"), D90("90D"), YTD("YTD"), ALL("All") }

/** Port of 75/Views/Stats/StatsView.swift + NutritionViews (report) + EatingRhythm. */
@Composable
fun StatsScreen(vm: AppViewModel, g: SteadyGraph, open: (com.hunter.steady.ui.Overlay) -> Unit = {}) {
    val plan = g.plan!!; val profile = g.profile!!; val today = vm.today; val zone = vm.tc.zone
    var range by remember { mutableStateOf(StatRange.D30) }
    var hideGoal by remember { mutableStateOf(false) }
    val start = when (range) {
        StatRange.TODAY -> today; StatRange.D7 -> today.minusDays(6); StatRange.D30 -> today.minusDays(29); StatRange.D90 -> today.minusDays(89)
        StatRange.YTD -> LocalDate.of(today.year, 1, 1); StatRange.ALL -> plan.historyStart
    }
    val n = start.daysTo(today) + 1
    val days = plan.days.filter { it.date in start..today }.sortedBy { it.date }
    fun idx(d: LocalDate) = start.daysTo(d)
    val t = vm.targets(g, today) ?: return
    val hidden = vm.settings.value.hideWeight
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Stats", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
        item { ChoiceChips(StatRange.entries, range, { it.label }) { range = it } }
        if (!hidden) item {
            val trend = CalorieEngine.weightTrend(plan).filter { it.date in start..today }
            // Tap the graph for every weigh-in with its progress photos.
            SteadyCard(onClick = { open(com.hunter.steady.ui.Overlay.WeightHistory) }) {
                SectionHeader("Weight", Icons.Default.MonitorWeight, Tints.weight, trailing = { Row {
                    if (profile.mode.tracksGoalWeight) TextButton(onClick = { hideGoal = !hideGoal }) { Text(if (hideGoal) "Show goal" else "Hide goal") }
                    TextButton(onClick = { open(com.hunter.steady.ui.Overlay.WeightHistory) }) { Text("History") }
                } })
                LineChart(listOf(Series(trend.mapNotNull { p -> p.raw?.let { idx(p.date) to it } }, Tints.weight.copy(alpha = 0.5f), dots = true),
                    Series(trend.map { idx(it.date) to it.trend }, Tints.weight)), n,
                    "Weight trend ${trend.firstOrNull()?.trend?.let { fmt(it) } ?: "—"} to ${trend.lastOrNull()?.trend?.let { fmt(it) } ?: "—"} pounds",
                    goal = if (profile.mode.tracksGoalWeight && !hideGoal) plan.goalWeight else null, goalColor = Tints.supplement)
                plan.projectedGoalDate(today)?.let { if (profile.mode.tracksGoalWeight) Dim("At your pace: goal around $it") }
            }
        } else item { SteadyCard { Dim("Weight is hidden (Settings → Privacy).") } }
        item {
            SteadyCard {
                SectionHeader("Calories vs budget", Icons.Default.LocalFireDepartment, Tints.food)
                val pts = days.filter { it.totalCalories > 0 }.map { idx(it.date) to it.totalCalories.toDouble() }
                LineChart(listOf(Series(pts, Tints.food)), n, "Average ${if (pts.isEmpty()) 0 else pts.map { it.second }.average().roundToIntSwift()} calories a logged day", goal = t.calories.toDouble(), bars = true)
                Dim("Today is partial and counted as logged so far.")
            }
        }
        item { MetricChart("Protein", days, n, ::idx, Tints.workout, t.proteinGrams.toDouble(), "g") { it.totalProtein.toDouble() } }
        item { MetricChart("Carbs", days, n, ::idx, Tints.supplement, t.carbGrams?.toDouble(), "g") { it.totalFacts.carbsGrams } }
        item { MetricChart("Fat", days, n, ::idx, Tints.alcohol, t.fatGrams?.toDouble(), "g") { it.totalFacts.fatGrams } }
        item { MetricChart("Water", days, n, ::idx, Tints.water, t.waterOunces.toDouble(), "oz") { it.waterOunces.toDouble() } }
        item { MetricChart("Fiber", days, n, ::idx, Tints.supplement, 28.0, "g") { it.totalFacts.fiberGrams } }
        item { MetricChart("Sodium", days, n, ::idx, Tints.warn, 2300.0, "mg") { it.totalFacts.sodiumMg } }
        item { MetricChart("Alcohol", days, n, ::idx, Tints.alcohol, null, "drinks") { it.standardDrinks } }
        item { MetricChart("Workout minutes", days, n, ::idx, Tints.workout, null, "min") { it.workoutMinutes.toDouble() } }
        item {
            SteadyCard {
                SectionHeader("Workouts by type", Icons.Default.FitnessCenter, Tints.workout)
                val byCat = days.flatMap { it.workouts }.groupBy { it.category }
                if (byCat.isEmpty()) Dim("No workouts in this range.")
                byCat.forEach { (c, ws) -> Text("${c.label}: ${ws.size} sessions · ${ws.sumOf { it.minutes }} min") }
            }
        }
        item {
            SteadyCard {
                SectionHeader("Calorie density mix", Icons.Default.PieChart)
                val foods = days.flatMap { it.foods }
                val by = foods.groupBy { it.density }.mapValues { it.value.sumOf { f -> f.calories } }
                val total = by.values.sum().coerceAtLeast(1)
                listOf("green" to "Low (<1 cal/g)", "orange" to "Moderate (1–2.4)", "red" to "High (>2.4)", null to "Unknown").forEach { (k, label) ->
                    val v = by[k] ?: 0; if (v > 0) { Text("$label: ${v * 100 / total}%"); Bar(v.toDouble() / total, Tints.density(k)) }
                }
            }
        }
        item {
            val w = EatingRhythm.window(days, zone); val timings = EatingRhythm.timings(days, zone)
            SteadyCard {
                SectionHeader("Eating rhythm", Icons.Default.Schedule, Tints.sleep)
                if (w == null) Dim("Log food to see when you eat.")
                else Text("Window ${ClockText.format(w.averageFirstMinutes)}–${ClockText.format(w.averageLastMinutes)} · ${fmt(w.hours)} h over ${w.daysCounted} days")
                timings.forEach { m -> Dim("${m.meal.label}: ${ClockText.format(m.averageMinutesOfDay)}${m.swingString?.let { " ($it)" } ?: ""} · ${m.averageCalories} cal on ${m.daysLogged} days") }
                EatingRhythm.shareAfter(20, days, zone)?.let { Dim("${(it * 100).roundToIntSwift()}% of calories after 8 PM") }
                val windows = Fasting.eatingWindows(days)
                if (windows.size > 1) LineChart(listOf(Series(windows.map { idx(it.first) to it.second }, Tints.sleep)), n, "Eating window hours per day")
            }
        }
        item {
            SteadyCard {
                SectionHeader("Measurements", Icons.Default.Straighten)
                val ms = plan.measurements.filter { it.date in start..today }.sortedBy { it.date }
                if (ms.isEmpty()) Dim("Add measurements in Settings → Body measurements.")
                else LineChart(listOf(Series(ms.mapNotNull { m -> m.waist?.let { idx(m.date) to it } }, Tints.weight), Series(ms.mapNotNull { m -> m.hips?.let { idx(m.date) to it } }, Tints.photo)), n, "Waist and hips in inches")
            }
        }
        if (profile.showsGeneralHealth) item {
            SteadyCard {
                SectionHeader("Labs", Icons.Default.Bloodtype, Tints.danger)
                val labs = plan.labs.filter { !it.isEmpty }.sortedBy { it.date }
                if (labs.isEmpty()) Dim("No panels yet.")
                labs.forEach { l -> Dim("${l.date}: " + listOfNotNull(l.ldl?.let { "LDL ${fmt(it, 0)} mg/dL" }, l.hdl?.let { "HDL ${fmt(it, 0)} mg/dL" }, l.triglycerides?.let { "TG ${fmt(it, 0)} mg/dL" },
                    l.fastingGlucose?.let { "glucose ${fmt(it, 0)} mg/dL" }, l.a1c?.let { "A1C ${fmt(it)}%" }, l.ferritin?.let { "ferritin ${fmt(it, 0)} ng/mL" },
                    l.hemoglobin?.let { "Hgb ${fmt(it)} g/dL" }, l.transferrinSaturation?.let { "TSAT ${fmt(it, 0)}%" }).joinToString(" · ")) }
            }
        }
        item { NutritionReport(days.lastOrNull { it.date == today }) }
        item { InsightsCard(plan, today) }
    }
}

@Composable
private fun MetricChart(title: String, days: List<DayLog>, n: Int, idx: (LocalDate) -> Int, color: androidx.compose.ui.graphics.Color, goal: Double?, unit: String, value: (DayLog) -> Double) {
    val pts = days.map { idx(it.date) to value(it) }.filter { it.second > 0 }
    SteadyCard {
        SectionHeader(title)
        LineChart(listOf(Series(pts, color)), n, "$title averages ${if (pts.isEmpty()) "0" else fmt(pts.map { it.second }.average())} $unit on logged days", goal = goal, bars = true)
    }
}

/** Nutrition report for a day (NutritionViews.swift): macro split, keep-under limits, get-enough goals. Guidance, not medical advice. */
@Composable
fun NutritionReport(day: DayLog?) {
    SteadyCard {
        SectionHeader("Nutrition report (today)", Icons.Default.Assessment)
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
        if (day.foods.any { it.partialNutrition }) Dim("Some foods only listed macros — those micronutrients are unknown, not zero.")
        Dim("FDA Daily Value references. Guidance, not a medical assessment.")
    }
}

@Composable
fun InsightsCard(plan: Plan, today: LocalDate, sleep: Map<LocalDate, Double> = emptyMap()) {
    val ps = InsightsEngine.patterns(plan, sleep, today)
    SteadyCard {
        SectionHeader("Patterns (on-device, last 90 days)", Icons.Default.Lightbulb)
        if (ps.isEmpty()) Dim("Nothing stands out yet — patterns need a few weeks of logging.")
        ps.forEach { Text(it.title, fontWeight = FontWeight.SemiBold); Dim(it.detail); Spacer(Modifier.height(6.dp)) }
    }
}
