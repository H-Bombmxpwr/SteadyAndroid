package com.hunter.steady.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hunter.steady.domain.*
import com.hunter.steady.platform.ProtectedArea
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.LocalActivity
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.Tints
import java.time.format.DateTimeFormatter

@Composable
fun DashboardTopBar(title: String, open: (Overlay) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        IconButton(onClick = { open(Overlay.Friends) }) { Icon(Icons.Default.Group, "Friends") }
        IconButton(onClick = { open(Overlay.Settings) }) { Icon(Icons.Default.Settings, "Settings") }
    }
}

/** Weight-loss dashboard: weight trend + budget lead (DashboardView.swift). */
@Composable
fun DashboardScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val profile = g.profile!!
    val today = vm.today; val tc = vm.tc
    val t = vm.targets(g, today) ?: return
    val day = plan.dayLog(today)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { DashboardTopBar("Today", open) }
        item { KeySetupCard(vm) }
        item { WeightCard(vm, g, open) }
        item { BudgetCard(vm, g, t, day, open) }
        item { GoalRingsCard(vm, g, t, day, open) }
        item { QuickActions(vm, g, open) }
        item { TrainingFuelCard(vm, g, today) }
        item { InsightCard(plan, t, tc) }
        item { StreakCard(plan, t, tc) }
        if (vm.settings.value.fastingEnabled) item { FastingCard(vm, plan) }
        if (profile.showsGeneralHealth) item { HealthMetricsCard(vm, g, day) }
        if (profile.cycleTracking) item { CycleCard(vm, g, open) }
    }
}

/** Athlete dashboard: today's training and its fuel lead (AthleteDashboardView.swift). */
@Composable
fun AthleteDashboardScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val profile = g.profile!!; val today = vm.today; val tc = vm.tc
    val weather = vm.weatherNow()
    val phase = if (profile.cycleTracking) CycleEngine.status(plan.cycles, today)?.phase else null
    plan.saltLoss = SaltLoss.from(vm.settings.value.saltLoss) ?: SaltLoss.TYPICAL
    val a = CalorieEngine.athleteTargets(profile, plan, today, tc, weather = weather, cyclePhase = phase)
    val t = vm.targets(g, today) ?: return
    val day = plan.dayLog(today)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { DashboardTopBar("Training", open) }
        item { KeySetupCard(vm) }
        item {
            SteadyCard(tint = MaterialTheme.colorScheme.primary) {
                Text("${a.load.label} day", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(AthleteEngine.summary(a)); Dim(a.load.detail)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Calories", "${t.calories}", Modifier.weight(1f), Tints.food)
                    StatTile("Carbs", "${a.carbGrams} g", Modifier.weight(1f), Tints.supplement)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Protein", "${a.proteinGrams} g", Modifier.weight(1f), Tints.workout)
                    StatTile("Fat", "${a.fatGrams} g", Modifier.weight(1f), Tints.alcohol)
                }
                if (plan.calorieBudgetOverride != null) Dim("Calorie override in effect: the total is yours; the macro split still follows the day's load.")
            }
        }
        item { TodaySessionsCard(vm, g, today, open) }
        item { TrainingFuelCard(vm, g, today) }
        item { GoalRingsCard(vm, g, t, day, open) }
        item { QuickActions(vm, g, open) }
        item { HydrationCard(vm, g, t) }
        item { IronCard(plan, profile, today) }
        item { WeekFuelCard(vm, g) }
        item { StreakCard(plan, t, tc) }
        if (profile.showsGeneralHealth) item { HealthMetricsCard(vm, g, day) }
        if (profile.cycleTracking) item { CycleCard(vm, g, open) }
        item { WeightCard(vm, g, open) }
    }
}

/** General-health dashboard: food quality and movement lead (GeneralHealthDashboardView.swift). */
@Composable
fun GeneralHealthDashboardScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val profile = g.profile!!; val today = vm.today; val tc = vm.tc
    val t = vm.targets(g, today) ?: return
    val day = plan.dayLog(today)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { DashboardTopBar("Today", open) }
        item { KeySetupCard(vm) }
        item { GoalRingsCard(vm, g, t, day, open) }
        item { HealthMetricsCard(vm, g, day) }
        item { MovementCard(plan, today) }
        item { QuickActions(vm, g, open) }
        if (vm.settings.value.fastingEnabled) item { FastingCard(vm, plan) }
        if (profile.cycleTracking) item { CycleCard(vm, g, open) }
        item { WeightCard(vm, g, open) }
        item { StreakCard(plan, t, tc) }
    }
}

@Composable
fun WeightCard(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit = {}) {
    val plan = g.plan!!; val profile = g.profile!!; val s by vm.settings.collectAsState()
    val unlocked by vm.lock.unlocked.collectAsState()
    var revealed by remember { mutableStateOf(false) }
    // Hidden weight resets when the app backgrounds: AppLock.lockAll clears WEIGHT; mirror it here.
    LaunchedEffect(unlocked) { if (ProtectedArea.WEIGHT !in unlocked && s.lockWeight) revealed = false }
    val hidden = s.hideWeight && !revealed
    val activity = LocalActivity.current
    val trend = CalorieEngine.trendWeight(plan)
    SteadyCard(tint = Tints.weight) {
        SectionHeader("Weight", Icons.Default.MonitorWeight, Tints.weight, trailing = { TextButton(onClick = { open(Overlay.WeightHistory) }) { Text("History") } })
        if (hidden) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("•••", fontSize = 32.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    if (s.lockWeight) vm.lock.authenticate(activity, ProtectedArea.WEIGHT) { ok, msg -> if (ok) revealed = true else msg?.let { vm.messages.post(it) } }
                    else revealed = true
                }) { Text("Reveal") }
            }
        } else {
            Row(Modifier.clickable { open(Overlay.WeightHistory) }, verticalAlignment = Alignment.Bottom) {
                Text("${fmt(trend)} lb", fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp)); Dim("trend · last ${fmt(plan.currentWeight)} lb")
            }
            val change = trend - plan.startingWeight
            Dim("${if (change <= 0) "" else "+"}${fmt(change)} lb since you started")
            if (profile.mode.tracksGoalWeight) {
                val toGo = trend - plan.goalWeight
                Dim(if (toGo > 0) "${fmt(toGo)} lb to ${fmt(plan.goalWeight)} lb" + (plan.projectedGoalDate(vm.today)?.let { " · around ${it.format(DateTimeFormatter.ofPattern("MMM d"))}" } ?: "") else "Goal reached")
            }
        }
        var w by remember { mutableStateOf<Double?>(null) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            NumberField("Log today's weight", w, { w = it }, Modifier.weight(1f), suffix = "lb")
            Spacer(Modifier.width(8.dp))
            Button(enabled = (w ?: 0.0) in 50.0..800.0, onClick = { val v = w; vm.mutatePlan { p, _ -> p.ensureDay(vm.today).weight = v }; w = null }) { Text("Save") }
        }
    }
}

@Composable
fun BudgetCard(vm: AppViewModel, g: SteadyGraph, t: DailyTargets, day: DayLog?, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val eaten = day?.totalCalories ?: 0
    val left = t.calories - eaten
    val burn = CalorieEngine.trainingBurn(plan, vm.today, vm.tc)
    SteadyCard(tint = Tints.food, onClick = { open(Overlay.Day(vm.today)) }) {
        SectionHeader("Calorie budget", Icons.Default.LocalFireDepartment, Tints.food)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(if (left >= 0) "$left" else "${-left}", fontSize = 36.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(6.dp)); Text(if (left >= 0) "cal left" else "cal over", color = if (left >= 0) LocalSteady.current.textDim else Tints.danger)
        }
        Bar(eaten.toDouble() / maxOf(1, t.calories), if (left >= 0) Tints.food else Tints.danger)
        Dim("$eaten eaten of ${t.calories}" + if (plan.fuelTrainingDays && burn > 0) " · includes +$burn for today's training" else "")
    }
}

@Composable
fun GoalRingsCard(vm: AppViewModel, g: SteadyGraph, t: DailyTargets, day: DayLog?, open: (Overlay) -> Unit) {
    val plan = g.plan!!
    val d = day ?: DayLog(date = vm.today)
    val progress = CalorieEngine.goalProgress(d, plan, t, vm.tc)
    val fraction = CalorieEngine.completionFraction(d, plan, t, vm.tc)
    SteadyCard(onClick = { open(Overlay.Day(vm.today)) }) {
        SectionHeader("Daily goals", Icons.Default.TaskAlt, trailing = { Text("${(fraction * 100).roundToIntSwift()}%", fontWeight = FontWeight.Bold) })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            progress.forEach { gp ->
                val color = when (gp.goal) {
                    DailyGoal.CALORIES -> Tints.food; DailyGoal.PROTEIN -> Tints.workout; DailyGoal.WATER -> Tints.water
                    DailyGoal.PHOTO -> Tints.photo; DailyGoal.WORKOUT -> Tints.workout; DailyGoal.SUPPLEMENTS -> Tints.supplement
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Ring(gp.progress, color, 52.dp, 6.dp, "${gp.goal.label} ${(gp.progress * 100).roundToIntSwift()} percent${if (gp.met) ", met" else ""}") {
                        if (gp.met) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = color)
                    }
                    Text(gp.goal.label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Dim("Protein ${d.totalProtein}/${t.proteinGrams} g · Water ${d.waterOunces}/${t.waterOunces} oz")
    }
}

@Composable
fun QuickActions(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val plan = g.plan!!
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(vm.today).waterOunces += maxOf(1, p.waterStepOunces) } }, Modifier.weight(1f)) {
            Icon(Icons.Default.WaterDrop, null); Spacer(Modifier.width(4.dp)); Text("+${plan.waterStepOunces} oz")
        }
        FilledTonalButton(onClick = { open(Overlay.AddFood(vm.today)) }, Modifier.weight(1f)) { Icon(Icons.Default.Restaurant, null); Spacer(Modifier.width(4.dp)); Text("Food") }
        FilledTonalButton(onClick = { open(Overlay.LogWorkout(vm.today)) }, Modifier.weight(1f)) { Icon(Icons.Default.DirectionsRun, null); Spacer(Modifier.width(4.dp)); Text("Train", maxLines = 1) }
    }
}

@Composable
fun TodaySessionsCard(vm: AppViewModel, g: SteadyGraph, date: java.time.LocalDate, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val day = plan.dayLog(date)
    val sessions = plan.allSessions(date, vm.tc.zone)
    SteadyCard(tint = Tints.workout) {
        SectionHeader("Today's sessions", Icons.Default.DirectionsBike, Tints.workout)
        if (sessions.isEmpty()) Dim(if (plan.isRestDay(date, vm.tc.zone)) "Rest day." else "Nothing planned today.")
        sessions.forEach { s ->
            val skipped = day?.isWorkoutSkipped(s.skipKey) == true && !s.completed
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.name + if (skipped) " (skipped)" else "", fontWeight = FontWeight.SemiBold)
                    Dim(s.subtitle(ClockText.format(s.startMinutes)))
                }
                if (s.completed) Icon(Icons.Default.CheckCircle, "Done", tint = Tints.workout)
                else TextButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).setCheckedOff(s, true, vm.tc.now()) } }) { Text("Done") }
            }
        }
    }
}

@Composable
fun TrainingFuelCard(vm: AppViewModel, g: SteadyGraph, date: java.time.LocalDate) {
    val plan = g.plan!!; val profile = g.profile!!
    val weather = vm.weatherNow()
    val plans = CalorieEngine.fuelingPlans(plan, date, vm.tc, weather, if (profile.cycleTracking) CycleEngine.status(plan.cycles, date)?.phase else null)
    if (plans.isEmpty()) return
    SteadyCard(tint = Tints.supplement) {
        SectionHeader("Today's fuel", Icons.Default.Bolt, Tints.supplement)
        plans.forEach { f ->
            Text("${f.category.label} · ${f.minutes} min · ${f.intensity.label}", fontWeight = FontWeight.SemiBold)
            Text(f.headline)
            Dim("Before: ${f.preCarbs} g carbs · After: ${f.recoveryCarbs} g carbs + ${f.recoveryProtein} g protein")
            Dim("Fluid ${f.fluidOzPerHour} oz/hr" + (if (f.sodiumMgPerHour > 0) " · ${f.sodiumMgPerHour} mg sodium/hr" else "") + (if (f.fluidIsMeasured) " · from your sweat tests" else "") + " · ~${f.burnCalories} cal")
            Dim(f.carbRationale)
            f.advisories.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(6.dp))
        }
        Dim("Guidance, not a prescription.")
    }
}

@Composable
fun HydrationCard(vm: AppViewModel, g: SteadyGraph, t: DailyTargets) {
    val plan = g.plan!!; val profile = plan.sweatProfile(zone = vm.tc.zone)
    SteadyCard(tint = Tints.water) {
        SectionHeader("Hydration", Icons.Default.WaterDrop, Tints.water)
        Text("Today's water target: ${t.waterOunces} oz")
        if (profile != null) Dim("Sweat rate ${fmt(profile.ouncesPerHour)} oz/hr from ${profile.testCount} test${if (profile.testCount == 1) "" else "s"}" + (profile.baselineTempF?.let { " · measured around ${it.roundToIntSwift()}°F" } ?: ""))
        else Dim("No sweat test yet — fluid guidance uses population averages. Log one from Workouts → Sweat test.")
    }
}

@Composable
fun IronCard(plan: Plan, profile: UserProfile, today: java.time.LocalDate) {
    val f = IronCoach.evaluate(plan.latestIronLabs, profile.sex, today) ?: return
    if (!f.isActionable) return
    SteadyCard(tint = Tints.danger) {
        SectionHeader(f.headline, Icons.Default.Bloodtype, Tints.danger)
        Text(f.explanation); f.actions.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        f.staleness?.let { Dim(it) }; Dim(IronCoach.DISCLAIMER)
    }
}

@Composable
fun WeekFuelCard(vm: AppViewModel, g: SteadyGraph) {
    val plan = g.plan!!
    SteadyCard {
        SectionHeader("Week's fuel", Icons.Default.DateRange)
        (0 until 7).forEach { i ->
            val d = vm.today.plusDays(i.toLong())
            val ss = plan.sessions(d, vm.tc.zone)
            val burn = CalorieEngine.trainingBurn(plan, d, vm.tc)
            Row { Text(d.format(DateTimeFormatter.ofPattern("EEE")), Modifier.width(48.dp), fontWeight = FontWeight.SemiBold)
                Text(if (ss.isEmpty()) "Rest" else ss.joinToString(", ") { "${it.name} ${it.minutes}m" }, Modifier.weight(1f))
                if (burn > 0) Dim("+$burn") }
        }
    }
}

@Composable
fun InsightCard(plan: Plan, t: DailyTargets, tc: TimeContext) {
    val w = CalorieEngine.weeklyInsight(plan, t, tc)
    SteadyCard {
        SectionHeader("This week", Icons.Default.Insights)
        Text(w.suggestion)
        Dim("Avg ${w.avgCalories} cal vs ${w.calorieBudget} · ${w.daysMet}/${w.daysApplicable} days on target" + (w.trendDelta7d?.let { " · trend ${if (it > 0) "+" else ""}${fmt(it)} lb" } ?: ""))
    }
}

@Composable
fun StreakCard(plan: Plan, t: DailyTargets, tc: TimeContext) {
    val s = CalorieEngine.streakStats(plan, t, tc)
    SteadyCard(tint = Tints.alcohol) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Whatshot, null, tint = Tints.warn, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${s.current}-day streak", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Dim("${(s.consistency * 100).roundToIntSwift()}% consistency · ${plan.streakMode.label}")
            }
        }
        // Milestones (MilestonesCard.swift)
        val next = listOf(3, 7, 14, 21, 30, 50, 75, 100, 150, 200, 365).firstOrNull { it > s.current }
        if (next != null) Dim("Next milestone: $next days")
    }
}

@Composable
fun FastingCard(vm: AppViewModel, plan: Plan) {
    val st = Fasting.status(plan, vm.tc) ?: return
    val target = vm.settings.value.fastingTargetHours
    val hours = st.fastedHours(vm.tc.now())
    SteadyCard(tint = Tints.sleep) {
        SectionHeader("Fasting", Icons.Default.Timer, Tints.sleep)
        if (st.firstFoodToday == null) {
            Text("${fmt(hours)} h fasted", fontWeight = FontWeight.Bold, fontSize = 22.sp)
            Bar(hours / target, Tints.sleep); Dim("Target $target h · since your last food at ${ClockText.format(vm.tc.minutesOfDay(st.lastFood))}")
        } else Dim("Eating window opened at ${ClockText.format(vm.tc.minutesOfDay(st.firstFoodToday!!))}. Your fast starts after your last food.")
    }
}

@Composable
fun HealthMetricsCard(vm: AppViewModel, g: SteadyGraph, day: DayLog?) {
    val f = day?.totalFacts ?: NutritionFacts(); val plan = g.plan!!
    SteadyCard(tint = Tints.supplement) {
        SectionHeader("Food quality", Icons.Default.Spa, Tints.supplement)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Fiber", "${fmt(f.fiberGrams, 0)} g", Modifier.weight(1f), sub = "goal 28 g")
            StatTile("Sodium", "${fmt(f.sodiumMg, 0)} mg", Modifier.weight(1f), sub = "under 2300")
            StatTile("Added sugar", "${fmt(f.addedSugarGrams, 0)} g", Modifier.weight(1f), sub = "under 50 g")
        }
        plan.latestLabs?.let { l ->
            Spacer(Modifier.height(6.dp))
            Dim("Latest labs ${l.date}: " + listOfNotNull(l.ldl?.let { "LDL ${fmt(it, 0)}" }, l.hdl?.let { "HDL ${fmt(it, 0)}" },
                l.triglycerides?.let { "TG ${fmt(it, 0)}" }, l.fastingGlucose?.let { "Glucose ${fmt(it, 0)}" }, l.a1c?.let { "A1C ${fmt(it)}%" }).joinToString(" · "))
        }
    }
}

@Composable
fun MovementCard(plan: Plan, today: java.time.LocalDate) {
    val todayMin = plan.dayLog(today)?.workoutMinutes ?: 0
    val week = (0..6).map { today.minusDays(it.toLong()) }.map { plan.dayLog(it)?.workoutMinutes ?: 0 }
    SteadyCard(tint = Tints.workout) {
        SectionHeader("Movement", Icons.Default.DirectionsWalk, Tints.workout)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Today", "$todayMin min", Modifier.weight(1f))
            StatTile("Last 7 days", "${week.sum()} min", Modifier.weight(1f))
            StatTile("Active days", "${week.count { it > 0 }}/7", Modifier.weight(1f))
        }
        Bar(week.sum() / 150.0, Tints.workout)
        Dim("150 minutes a week is the common guideline — context, not a target.")
    }
}

@Composable
fun CycleCard(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val unlocked by vm.lock.unlocked.collectAsState()
    val locked = vm.settings.value.lockCycle && ProtectedArea.CYCLE !in unlocked
    SteadyCard(tint = Tints.photo, onClick = { open(Overlay.Cycle) }) {
        SectionHeader("Cycle", Icons.Default.Lock, Tints.photo)
        if (locked) Dim("Locked. Tap to open.") // Never shows phase or day while locked.
        else {
            val st = CycleEngine.status(g.plan!!.cycles, vm.today)
            if (st == null) Dim("Log a period to see where you are.")
            else { Text("Day ${st.dayOfCycle} · ${st.phase.label}", fontWeight = FontWeight.Bold); Dim(st.phase.shortNote) }
        }
    }
}
