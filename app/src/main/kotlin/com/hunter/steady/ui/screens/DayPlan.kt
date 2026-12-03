package com.hunter.steady.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.Tints
import java.time.format.DateTimeFormatter

/** Port of 75/Views/Fuel/DayPlanView.swift + DayShapeSheet: the day's meals around its training. No settings gear here. */
@Composable
fun DayPlanScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val profile = g.profile!!
    var date by rememberSaveable { mutableStateOf(vm.today) } // survives opening Add food / day detail
    var shape by remember { mutableStateOf(false) }
    var foodMenu by remember { mutableStateOf(false) }
    val t = vm.targets(g, date) ?: return
    val day = plan.dayLog(date) ?: DayLog(date = date)
    plan.saltLoss = SaltLoss.from(vm.settings.value.saltLoss) ?: SaltLoss.TYPICAL
    val dp = MealPlanEngine.planFor(date, day, plan, profile, t, cyclePhase = if (profile.cycleTracking) CycleEngine.status(plan.cycles, date)?.phase else null, now = vm.tc.now(), tc = vm.tc)
    if (shape) { DayShape(vm, g, date) { shape = false }; return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Day Plan", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Box {
                    TextButton(onClick = { foodMenu = true }) { Icon(Icons.Default.Restaurant, null); Text(" Food") }
                    DropdownMenu(foodMenu, { foodMenu = false }) {
                        DropdownMenuItem({ Text("Plan meals") }, onClick = { foodMenu = false; open(Overlay.Planning) })
                        DropdownMenuItem({ Text("Groceries") }, onClick = { foodMenu = false; open(Overlay.Planning) })
                        DropdownMenuItem({ Text("Prep & leftovers") }, onClick = { foodMenu = false; open(Overlay.Planning) })
                        DropdownMenuItem({ Text("Saved meals & recipes") }, onClick = { foodMenu = false; open(Overlay.Planning) })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { date = date.minusDays(1) }) { Icon(Icons.Default.ChevronLeft, "Previous day") }
                Text(if (date == vm.today) "Today" else date.format(DateTimeFormatter.ofPattern("EEE, MMM d")), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { date = date.plusDays(1) }) { Icon(Icons.Default.ChevronRight, "Next day") }
            }
        }
        item {
            SteadyCard(tint = MaterialTheme.colorScheme.primary) {
                Text(dp.headline, fontWeight = FontWeight.Bold); Dim(dp.subhead)
                Dim("${t.proteinGrams} g protein" + (t.carbGrams?.let { " · $it g carbs" } ?: "") + (t.fatGrams?.let { " · $it g fat" } ?: "") +
                    if (dp.duringSessionCarbs > 0) " · ${dp.duringSessionCarbs} g carbs during sessions" else "")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { shape = true }) { Text("Shape the day") }
                    OutlinedButton(onClick = { open(Overlay.Day(date)) }) { Text("Edit the day") }
                }
            }
        }
        dp.advisories.forEach { a -> item { SteadyCard(tint = Tints.warn) { Text(a, style = MaterialTheme.typography.bodyMedium) } } }
        dp.items.forEach { item ->
            item(key = item.id) {
                when (item) {
                    is MealPlanEngine.Item.MealItem -> MealRow(item.meal) { open(Overlay.AddFood(date, item.meal.meal)) }
                    is MealPlanEngine.Item.SessionItem -> SessionRow(vm, plan, item.block, date, open)
                }
            }
        }
        dp.iron?.takeIf { it.status.steersMeals }?.let { f -> item { SteadyCard(tint = Tints.danger) { Text(f.headline, fontWeight = FontWeight.Bold); Dim(IronCoach.DISCLAIMER) } } }
    }
}

@Composable
private fun MealRow(m: MealPlanEngine.MealTarget, onLog: () -> Unit) {
    SteadyCard(tint = Tints.meal(m.meal), onClick = if (m.skipped) null else onLog) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.timeString, Modifier.width(76.dp), fontWeight = FontWeight.SemiBold)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.label, fontWeight = FontWeight.Bold)
                    m.role.badge?.let { Spacer(Modifier.width(6.dp)); AssistChip(onClick = {}, label = { Text(it) }) }
                    if (m.isBig) { Spacer(Modifier.width(6.dp)); AssistChip(onClick = {}, label = { Text("BIG") }) }
                    if (m.isLocked) { Spacer(Modifier.width(6.dp)); Icon(Icons.Default.Lock, "Eaten", Modifier.size(14.dp)) }
                }
                Text(m.aim); if (!m.skipped) Dim(m.macroLine)
            }
        }
        if (!m.skipped && m.calories > 0) Bar(m.progress, Tints.meal(m.meal))
        if (m.hasLoggedFood) Dim("Logged ${m.eatenCalories} cal · ${m.eatenProtein} g protein")
        Dim(m.why); m.movedNote?.let { Dim(it) }; m.notes.forEach { Dim("• $it") }
    }
}

@Composable
private fun SessionRow(vm: AppViewModel, plan: Plan, b: MealPlanEngine.SessionBlock, date: java.time.LocalDate, open: (Overlay) -> Unit) {
    SteadyCard(tint = Tints.workout, onClick = { open(Overlay.Day(date)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ClockText.format(b.minutesOfDay), Modifier.width(76.dp), fontWeight = FontWeight.SemiBold)
            Column(Modifier.weight(1f)) {
                Text(b.session.name + if (b.isSkipped) " — skipped" else if (b.session.completed) " — done" else "", fontWeight = FontWeight.Bold)
                Dim(b.subtitle)
                if (!b.isSkipped) { b.duringLine?.let { Text(it) }; Dim(b.hydrationLine) }
                b.session.rescheduledFrom?.let { Dim("Planned for ${ClockText.format(it)}") }
            }
            if (b.session.canBeSkipped && !b.session.completed) TextButton(onClick = {
                vm.mutatePlan { p, _ -> val d = p.ensureDay(date); d.setWorkoutSkipped(b.session.skipKey, !d.isWorkoutSkipped(b.session.skipKey)) }
            }) { Text(if (b.isSkipped) "Unskip" else "Skip") }
        }
    }
}

/** DayShapeSheet: late wake, skipped meals, the big meal, reset. */
@Composable
private fun DayShape(vm: AppViewModel, g: SteadyGraph, date: java.time.LocalDate, close: () -> Unit) {
    val plan = g.plan!!; val day = plan.dayLog(date) ?: DayLog(date = date)
    Scaffold(topBar = { BackTopBar("Shape the day", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                SectionHeader("Late start", Icons.Default.Bedtime)
                val wake = day.wakeMinutesOfDay
                Stepper("Woke at", wake?.let { ClockText.format(it) } ?: "usual time",
                    { vm.mutatePlan { p, _ -> val d = p.ensureDay(date); val w = (d.wakeMinutesOfDay ?: 9 * 60) - 30; d.setWake(w / 60, w % 60) } },
                    { vm.mutatePlan { p, _ -> val d = p.ensureDay(date); val w = minOf(23 * 60, (d.wakeMinutesOfDay ?: 8 * 60) + 30); d.setWake(w / 60, w % 60) } })
                if (wake != null) TextButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).setWake(null, null) } }) { Text("Usual start") }
            }
            item { SectionHeader("Skip a meal", Icons.Default.NoMeals) }
            plan.activeMealSlots.forEach { s -> item { LabeledSwitch(s.label, day.isSkipped(s.meal), { on -> vm.mutatePlan { p, _ -> p.ensureDay(date).setSkipped(s.meal, on) } }) } }
            item { SectionHeader("Planning around", Icons.Default.Celebration); ChoiceChips(listOf<Meal?>(null) + plan.activeMealSlots.map { it.meal }, day.bigMeal, { it?.label ?: "None" }) { m -> vm.mutatePlan { p, _ -> p.ensureDay(date).setBigMealChoice(m) } } }
            item { SectionHeader("Pre-session lead", Icons.Default.Timer); Stepper("Finish eating", "${plan.preSessionLeadMinutes} min before", { vm.mutatePlan { p, _ -> p.preSessionLeadMinutes = maxOf(15, p.preSessionLeadMinutes - 15) } }, { vm.mutatePlan { p, _ -> p.preSessionLeadMinutes = minOf(240, p.preSessionLeadMinutes + 15) } }) }
            item { OutlinedButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).resetDayShape() } }, Modifier.fillMaxWidth(), enabled = day.hasDayShapeChanges) { Text("Back to the standard shape") } }
            item { SectionHeader("Skip the day's training", Icons.Default.EventBusy)
                LabeledSwitch("I'm skipping today", plan.isSkippingDay(date, vm.tc.zone), { on -> vm.mutatePlan { p, _ -> p.setSkippingDay(date, on, p.ensureDay(date), vm.tc.zone) } }) }
        }
    }
}
