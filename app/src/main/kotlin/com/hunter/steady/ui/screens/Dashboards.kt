package com.hunter.steady.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.platform.ProtectedArea
import com.hunter.steady.platform.TrainingFeed
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.LocalActivity
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.SteadyIcons
import com.hunter.steady.ui.theme.Tints
import com.hunter.steady.ui.theme.readout
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/** The cards a dashboard offers right now, in their default order. */
fun dashboardCards(g: SteadyGraph, fasting: Boolean, hasForm: Boolean, today: LocalDate, tc: TimeContext): List<DashCard> {
    val plan = g.plan!!; val profile = g.profile!!
    val out = mutableListOf<DashCard>()
    when (profile.mode) {
        AppMode.WEIGHT_LOSS -> {
            out += DashCard.TODAY; out += DashCard.WEIGHT
            if (plan.showsFueling(profile) && plan.sessions(today, tc.zone).isNotEmpty()) out += DashCard.SESSION_FUEL
            out += DashCard.SLEEP
            if (profile.cycleTracking) out += DashCard.CYCLE
            if (profile.showsGeneralHealth) out += DashCard.HEALTH
            if (fasting) out += DashCard.FASTING
            out += DashCard.WEEK
        }
        AppMode.ATHLETE -> {
            out += DashCard.TRAINING
            if (hasForm) out += DashCard.FORM
            out += listOf(DashCard.FUEL, DashCard.HYDRATION, DashCard.SLEEP)
            if (IronCoach.evaluate(plan.latestIronLabs, profile.sex, today)?.isActionable == true) out += DashCard.IRON
            if (profile.cycleTracking) out += DashCard.CYCLE
            if (fasting) out += DashCard.FASTING
            out += listOf(DashCard.WEEK_LOAD, DashCard.WEIGHT)
            if (profile.showsGeneralHealth) out += DashCard.HEALTH
        }
        AppMode.GENERAL_HEALTH -> {
            out += listOf(DashCard.TODAY, DashCard.HEALTH, DashCard.SLEEP, DashCard.MOVEMENT)
            if (profile.cycleTracking) out += DashCard.CYCLE
            if (fasting) out += DashCard.FASTING
            out += listOf(DashCard.WEIGHT, DashCard.WEEK)
        }
    }
    return out + DashCard.MILESTONES
}

/**
 * All three dashboards (75/Views/Dashboard/DashboardShell.swift): the greeting over the sky, quick logging, what's next,
 * and the person's own cards in their own order.
 */
@Composable
fun DashboardScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val profile = g.profile!!; val settings by vm.settings.collectAsState()
    val today = vm.today; val tc = vm.tc
    val t = vm.targets(g, today) ?: return; val book = vm.book(g) ?: return
    val day = plan.dayLog(today) ?: DayLog(date = today)
    val streak = remember(g) { CalorieEngine.streakStats(plan, book, tc) }
    val form = remember(g) { TrainingCoach.read(plan, profile, tc = tc) }
    val layout = remember(settings.dashboardLayouts, profile.mode) { DashboardLayout.load(settings.dashboardLayouts, profile.mode) }
    val cards = dashboardCards(g, settings.fastingEnabled, form != null, today, tc)
    var arranging by remember { mutableStateOf(false) }
    var weighing by remember { mutableStateOf(false) }
    if (arranging) { androidx.activity.compose.BackHandler { arranging = false }; ArrangeCards(vm, profile.mode, cards, layout) { arranging = false }; return }
    if (weighing) WeightQuickSheet(vm, plan, day) { weighing = false }
    val list = rememberLazyListState()
    val slim by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 220 } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { TextButton(onClick = { open(Overlay.Day(today)) }) { Icon(Icons.Default.EditNote, null, Modifier.size(20.dp)); Spacer(Modifier.width(4.dp)); Text("Today", fontWeight = FontWeight.SemiBold) } }
            AnimatedContent(slim && plan.tracks(DailyGoal.CALORIES), label = "pill") { if (it) CaloriesLeftPill(day.totalCalories, t.calories) else StreakPill(streak) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                val waiting = friendsWaiting(vm)
                IconButton(onClick = { open(Overlay.Friends()) }) { BadgedBox({ if (waiting > 0) Badge { Text("$waiting") } }) { Icon(SteadyIcons.get("friends"), if (waiting > 0) "Friends, $waiting new" else "Friends") } }
                IconButton(onClick = { open(Overlay.Settings()) }) { Icon(Icons.Default.Settings, "Settings") }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("greeting") {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp).graphicsLayer { if (list.firstVisibleItemIndex == 0) alpha = (1f - list.firstVisibleItemScrollOffset / (90 * density)).coerceIn(0f, 1f) }) {
                    Column(Modifier.weight(1f)) {
                        Text(greeting(tc.minutesOfDay(tc.now()) / 60), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                        Text("Day ${maxOf(0, plan.startDate.daysTo(today)) + 1} · ${today.format(DateTimeFormatter.ofPattern("EEEE, MMMM d"))}", style = MaterialTheme.typography.bodyMedium, color = LocalSteady.current.textDim)
                        Spacer(Modifier.height(3.dp))
                        Dim(if (profile.mode == AppMode.ATHLETE) AthleteEngine.summary(book.athlete(today)) else fact(plan, profile, streak, settings.hideWeight, today))
                    }
                    if (profile.mode == AppMode.ATHLETE) vm.weatherNow()?.let { WeatherChip(it) }
                }
            }
            if (plan.targetsMethod == TargetHistory.EXPLAIN) item("budget") { NewBudgetNote(vm) }
            if (settings.finishSetupOpen) item("finish") { FinishSetupCard(vm, g, open) }
            item("key") { KeySetupCard(vm) }
            item("quick") { QuickLogRow(vm, plan, { weighing = true }, open) }
            item("next") { UpNextRow(vm, g, open) }
            item("friends") { FriendsCard(vm, open) }
            layout.arranged(cards).filter { layout.shows(it) }.forEach { card -> item(card.raw) { when (card) {
                DashCard.TODAY -> TodayCard(plan, day, t, open)
                DashCard.TRAINING -> TodaysTrainingCard(vm, g, today, open)
                DashCard.FUEL -> FuelTodayCard(book.athlete(today), day, open)
                DashCard.WEIGHT -> HiddenWeight(vm) { if (profile.mode == AppMode.WEIGHT_LOSS) WeightCard(plan, today, open) else WeightTrendCard(plan, open) }
                DashCard.SLEEP -> SleepCard(vm, g)
                DashCard.HYDRATION -> HydrationCard(vm, plan, day, t.waterOunces, open)
                DashCard.SESSION_FUEL -> TrainingFuelCard(vm, g, today, open)
                DashCard.CYCLE -> CycleCard(vm, g, open)
                DashCard.HEALTH -> HealthMetricsCard(plan, day)
                DashCard.MOVEMENT -> MovementCard(plan, today)
                DashCard.FASTING -> FastingCard(vm, plan)
                DashCard.WEEK_LOAD -> WeekLoadCard(vm, plan, open)
                DashCard.MILESTONES -> MilestonesCard(vm, g, open)
                DashCard.WEEK -> InsightCard(CalorieEngine.weeklyInsight(plan, book, tc), !settings.hideWeight)
                DashCard.FORM -> form?.let { FormCard(it) }
                DashCard.IRON -> IronCard(plan, profile, today)
                DashCard.RACE -> {} // The race screens aren't here yet; see plan.md.
            } } }
            item("arrange") {
                TextButton(onClick = { arranging = true }, Modifier.fillMaxWidth()) { Icon(Icons.Default.Tune, null, Modifier.size(16.dp), tint = LocalSteady.current.textDim); Spacer(Modifier.width(6.dp)); Dim("Arrange cards") }
            }
        }
    }
}

private fun greeting(hour: Int) = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Up late" }

/** One line under the header, built from the actual numbers and rotated daily so it doesn't wear out its welcome. */
private fun fact(plan: Plan, profile: UserProfile, s: StreakStats, hideWeight: Boolean, today: LocalDate): String {
    val lines = mutableListOf<String>(); val losing = profile.mode == AppMode.WEIGHT_LOSS
    if (losing) {
        val delta = CalorieEngine.trendWeight(plan) - plan.startingWeight
        if (delta <= -1 && !hideWeight) { lines += "Down ${Units.weight(abs(delta), 1..1)} from day one."; lines += "The trend is ${Units.weight(abs(delta), 1..1)} lighter than when you started." }
    }
    if (s.current >= 3) lines += "${s.current} days in a row."
    if (s.consistency >= 0.7 && s.daysTracked >= 14) lines += "You've logged ${(s.consistency * 100).toInt()}% of days."
    if (losing && s.daysTracked < 14) lines += "After two weeks of food and weight logs, your budget adjusts to your results."
    if (lines.isEmpty()) lines += if (s.daysTracked == 0) "Log a meal to get started." else "${s.daysTracked} day${if (s.daysTracked == 1) "" else "s"} logged so far."
    return lines[today.dayOfYear % lines.size]
}

@Composable
fun StreakPill(s: StreakStats) {
    var detail by remember { mutableStateOf(false) }; val look = LocalSteady.current
    Box {
        Row(Modifier.clip(CircleShape).background(look.surface2.copy(alpha = 0.8f)).clickable { detail = true }.padding(horizontal = 12.dp, vertical = 5.dp).semantics(mergeDescendants = true) { contentDescription = "${s.current} day streak" }, verticalAlignment = Alignment.CenterVertically) {
            Icon(SteadyIcons.get("flame"), null, Modifier.size(18.dp), tint = if (s.current > 0) Tints.food else look.textDim)
            Spacer(Modifier.width(4.dp)); Text("${s.current}", style = readout(18))
        }
        DropdownMenu(detail, { detail = false }) { Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("${s.current}-day streak", fontWeight = FontWeight.SemiBold); Dim("${(s.consistency * 100).toInt()}% consistency since you started") } }
    }
}

@Composable
private fun WeatherChip(w: WeatherContext) {
    val tint = when (w.severity) { WeatherContext.Severity.EXTREME -> Tints.danger; WeatherContext.Severity.HOT -> Tints.warn; WeatherContext.Severity.COLD -> Tints.water; else -> LocalSteady.current.textDim }
    Row(Modifier.clip(CircleShape).background(tint.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(SteadyIcons.get("heat"), null, Modifier.size(16.dp), tint = tint); Spacer(Modifier.width(4.dp)); Text(Units.temperature(w.tempF), color = tint, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
    }
}

// Quick log ----------------------------------------------------------------------------------------------------------

/** Water, food, weight, workout: one tap from the top of the dashboard. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickLogRow(vm: AppViewModel, plan: Plan, weigh: () -> Unit, open: (Overlay) -> Unit) {
    val step = plan.waterStep; var sizes by remember { mutableStateOf(false) }; val haptic = LocalHapticFeedback.current
    @Composable fun RowScope.tile(label: String, icon: String, tint: Color, modifier: Modifier) = Column(modifier.padding(vertical = 11.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(SteadyIcons.get(icon), null, Modifier.size(20.dp), tint = tint); Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Tap logs your usual glass; hold for another size, or to take one back.
        Box(Modifier.weight(1f)) {
            Row { tile("+${Units.water(step)}", "water", Tints.water, Modifier.weight(1f).panel(radius = 14.dp).combinedClickable(onLongClickLabel = "Other sizes", onLongClick = { sizes = true }) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); vm.addWater(step) }.semantics(mergeDescendants = true) { contentDescription = "Log ${Units.water(step)} of water" }) }
            DropdownMenu(sizes, { sizes = false }) {
                waterSizes().filter { abs(it - step) > 0.1 }.forEach { oz -> DropdownMenuItem({ Text("Add ${Units.water(oz)}") }, onClick = { sizes = false; vm.addWater(oz) }) }
                DropdownMenuItem({ Text("Take back ${Units.water(step)}", color = Tints.danger) }, onClick = { sizes = false; vm.addWater(-step) })
            }
        }
        tile("Food", "food", Tints.food, Modifier.weight(1f).panel(radius = 14.dp).clickable(onClickLabel = "Log food") { open(Overlay.AddFood(vm.today)) })
        tile("Weight", "weight", Tints.weight, Modifier.weight(1f).panel(radius = 14.dp).clickable(onClickLabel = "Log weight", onClick = weigh))
        tile("Workout", "run", Tints.workout, Modifier.weight(1f).panel(radius = 14.dp).clickable(onClickLabel = "Log workout") { open(Overlay.LogWorkout(vm.today)) })
    }
}

fun waterSizes(): List<Double> = if (Units.isMetricWater) listOf(200.0, 250.0, 330.0, 500.0, 750.0, 1000.0).map { Units.storedWater(it) } else listOf(8.0, 12.0, 16.0, 20.0, 32.0)

/** Starts at your last weigh-in, nudged by tenths. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeightQuickSheet(vm: AppViewModel, plan: Plan, day: DayLog, close: () -> Unit) {
    val last = day.weight ?: plan.days.filter { it.weight != null }.maxByOrNull { it.date }?.weight ?: plan.startingWeight
    var text by remember { mutableStateOf(Units.weightField(last)) }
    fun value() = text.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    val stored = value()?.let { Units.storedWeight(it) }
    fun nudge(by: Double) { text = Units.field(maxOf(1.0, (value() ?: 0.0) + by), 1) }
    val look = LocalSteady.current
    ModalBottomSheet(onDismissRequest = close, containerColor = look.background) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(if (day.weight == null) "Today's weight" else "Update today's weight", fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Box(Modifier.size(48.dp).panel(radius = 14.dp).clickable { nudge(-0.1) }, contentAlignment = Alignment.Center) { Icon(Icons.Default.Remove, "Down a tenth") }
                Row(verticalAlignment = Alignment.Bottom) {
                    androidx.compose.foundation.text.BasicTextField(text, { new -> text = new.filter { it.isDigit() || it == '.' || it == ',' }.take(6) }, Modifier.widthIn(min = 90.dp, max = 170.dp).width(IntrinsicSize.Min),
                        textStyle = readout(54).copy(color = look.primary, textAlign = androidx.compose.ui.text.style.TextAlign.Center), singleLine = true, cursorBrush = androidx.compose.ui.graphics.SolidColor(look.accent),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                    Text(Units.weightUnit, Modifier.padding(start = 5.dp, bottom = 10.dp), color = look.textDim)
                }
                Box(Modifier.size(48.dp).panel(radius = 14.dp).clickable { nudge(0.1) }, contentAlignment = Alignment.Center) { Icon(Icons.Default.Add, "Up a tenth") }
            }
            PrimaryButton("Save", enabled = stored != null && stored in 50.0..800.0) { vm.mutatePlan { p, _ -> p.ensureDay(vm.today).weight = stored }; close() }
        }
    }
}

/** The next thing on the day plan, one tap from it, on every dashboard. */
@Composable
private fun UpNextRow(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(300_000); tick++ } }
    val next = remember(g, tick) { PlanStops.stops(g, vm.today, vm.tc.now(), vm.tc).firstOrNull() } ?: return
    val look = LocalSteady.current
    Row(Modifier.fillMaxWidth().panel().clickable(onClickLabel = "Open the day plan") { open(Overlay.DayPlan(vm.today)) }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(SteadyIcons.get(if (next.isWorkout) "run" else "food"), null, Modifier.size(22.dp), tint = if (next.isWorkout) Tints.workout else Tints.food); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(next.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1); Dim(next.detail) }
        Text(next.time, style = MaterialTheme.typography.bodyMedium, color = look.textDim); Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = look.textDim)
    }
}

/** Why the budget is lower than it was. Once, for people it changed for. */
@Composable
private fun NewBudgetNote(vm: AppViewModel) = SteadyCard {
    Text("Your calorie budget changed", fontWeight = FontWeight.SemiBold)
    Dim("Exercise was being counted twice: once in your everyday budget, and again for each workout. Now rest days are lower and each workout adds what it burns. Past days and your streak haven't changed.")
    TextButton(onClick = { vm.mutatePlan { p, _ -> p.targetsMethod = TargetHistory.CURRENT } }) { Text("Got it") }
}

/** What setup left for later. Only for someone who has just set up; gone once every row has been looked at or it's closed. */
@Composable
private fun FinishSetupCard(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val profile = g.profile!!; val s by vm.settings.collectAsState()
    data class Item(val id: String, val title: String, val detail: String, val icon: String, val tint: Color, val page: SettingsPageId)
    val items = buildList {
        if (profile.mode == AppMode.ATHLETE && !plan.hasTrainingFeed) add(Item("plan", "Your training plan", "From any app with a calendar link", "calendar", Tints.workout, SettingsPageId.CONNECTIONS))
        add(Item("targets", "Water, sleep and streak", "${Units.waterGoal(plan.waterGoalOunces)} and ${sleepText(plan.sleepGoalHours)} a night for now", "water", Tints.water, SettingsPageId.GOALS))
        if (profile.mode == AppMode.ATHLETE) add(Item("sweat", "Sweat and weather", "Sharper fluid and sodium targets", "heat", Tints.warn, SettingsPageId.TRAINING))
        if (profile.sex != BiologicalSex.MALE && !profile.cycleTracking) add(Item("cycle", "Cycle tracking", "Private, behind your screen lock", "cycle", Tints.alcohol, SettingsPageId.BODY))
        add(Item("labs", "Blood work", "Lets targets lean on your last panel", "lab", Tints.supplement, SettingsPageId.BODY))
        if (!vm.lock.hasPin) add(Item("pin", "Backup PIN", "For when your screen lock isn't available", "health", Tints.sleep, SettingsPageId.PRIVACY))
    }.filter { it.id !in s.finishSetupSeen.split(",") }
    if (items.isEmpty()) return
    SteadyCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Finish setting up", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            IconButton(onClick = { vm.updateSettings { it.copy(finishSetupOpen = false) } }, Modifier.size(28.dp)) { Icon(Icons.Default.Close, "Close", Modifier.size(16.dp), tint = LocalSteady.current.textDim) }
        }
        items.forEach { i ->
            Row(Modifier.fillMaxWidth().clickable { open(Overlay.Settings(i.page)); vm.updateSettings { it.copy(finishSetupSeen = it.finishSetupSeen + "," + i.id) } }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(SteadyIcons.get(i.icon), null, Modifier.size(22.dp), tint = i.tint); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text(i.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium); Dim(i.detail) }
                Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = LocalSteady.current.textDim)
            }
        }
    }
}

/** Move cards, and switch off what you don't use. */
@Composable
private fun ArrangeCards(vm: AppViewModel, mode: AppMode, cards: List<DashCard>, layout: DashboardLayout, close: () -> Unit) {
    fun save(l: DashboardLayout) = vm.updateSettings { it.copy(dashboardLayouts = DashboardLayout.save(it.dashboardLayouts, mode, l)) }
    val order = layout.arranged(cards)
    fun move(from: Int, to: Int) { val o = order.toMutableList(); o.add(to, o.removeAt(from)); save(layout.copy(order = o.map { it.raw } + layout.order.filter { r -> o.none { it.raw == r } })) }
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Arrange cards", close)
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(order.size, key = { order[it].raw }) { i ->
                val c = order[i]
                Row(Modifier.animateItem().fillMaxWidth().panel().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SteadyIcon(c.icon, Modifier.size(22.dp)); Spacer(Modifier.width(12.dp)); Text(c.label, Modifier.weight(1f))
                    IconButton(enabled = i > 0, onClick = { move(i, i - 1) }) { Icon(Icons.Default.KeyboardArrowUp, "Move ${c.label} up") }
                    IconButton(enabled = i < order.size - 1, onClick = { move(i, i + 1) }) { Icon(Icons.Default.KeyboardArrowDown, "Move ${c.label} down") }
                    Switch(layout.shows(c), { on -> save(layout.copy(hidden = if (on) layout.hidden - c.raw else layout.hidden + c.raw)) })
                }
            }
            item { Dim("Switched-off cards are only hidden; what you log still counts."); TextButton(enabled = layout != DashboardLayout(), onClick = { save(DashboardLayout()) }) { Text("Reset to default") } }
        }
    }
}

// Cards --------------------------------------------------------------------------------------------------------------

@Composable
private fun CheckRow(icon: String, text: String, done: Boolean) {
    val look = LocalSteady.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (done) Icon(Icons.Default.CheckCircle, "Done", Modifier.size(18.dp), tint = look.accent) else Icon(SteadyIcons.get(icon), null, Modifier.size(18.dp), tint = look.textDim)
        Spacer(Modifier.width(8.dp)); Text(text, style = MaterialTheme.typography.bodyMedium, color = if (done) look.primary else look.textDim)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodayCard(plan: Plan, day: DayLog, t: DailyTargets, open: (Overlay) -> Unit) {
    val look = LocalSteady.current
    val arcs = buildList {
        if (plan.tracks(DailyGoal.PROTEIN)) add(DialArc("Protein", day.totalProtein.toDouble(), t.proteinGrams.toDouble(), "${day.totalProtein}", "${t.proteinGrams} g", Tints.workout))
        if (plan.tracks(DailyGoal.WATER)) add(DialArc("Water", day.water, t.waterOunces.toDouble(), Units.waterTotalAmount(day.water), Units.waterGoal(t.waterOunces), Tints.water))
    }
    SteadyCard(tint = Tints.food, onClick = { open(Overlay.Day(day.date)) }) {
        SectionHeader("Today", Icons.Default.WbSunny, Tints.food, opens = true)
        if (plan.tracks(DailyGoal.CALORIES)) HeroDial(day.totalCalories, t.calories, arcs)
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { arcs.forEach { a -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Ring(a.share, a.tint, 92.dp, label = "${a.label}, ${a.haveText} of ${a.goalText}") { Text(a.haveText, style = readout(17)) }; Dim("${a.label} / ${a.goalText}") } } }
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = look.hairline)
        if (plan.tracks(DailyGoal.WORKOUT)) {
            val scheduled = plan.sessions(day.date, java.time.ZoneId.systemDefault()); val done = day.workouts.isNotEmpty()
            CheckRow("run", when { scheduled.isNotEmpty() && done -> "Workout done, ${day.workoutMinutes} min"; scheduled.isNotEmpty() -> "Planned: ${scheduled.joinToString(", ") { it.name }}"
                done -> "Bonus workout, ${day.workoutMinutes} min"; else -> "Rest day" }, done || scheduled.isEmpty())
        }
        if (plan.tracks(DailyGoal.PHOTO)) CheckRow("camera", "Progress photo", day.photos.isNotEmpty())
        val due = plan.supplementsDue(day.date)
        if (due.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { due.forEach { s ->
            val taken = s in day.takenSupplements
            Text(s, Modifier.clip(CircleShape).background(if (taken) look.accent.copy(alpha = .25f) else look.surface2).padding(horizontal = 9.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = if (taken) look.accent else look.textDim) } }
        if (day.standardDrinks > 0) Row(verticalAlignment = Alignment.CenterVertically) { Icon(SteadyIcons.get("wine"), null, Modifier.size(18.dp), tint = Tints.warn); Spacer(Modifier.width(8.dp))
            Text("${fmt(day.standardDrinks)} standard drink${if (day.standardDrinks == 1.0) "" else "s"} (~${day.alcoholCalories} cal counted)", style = MaterialTheme.typography.bodyMedium, color = Tints.warn) }
    }
}

/** Weight behind the screen lock (Settings → Privacy). Hides again when the app is left. */
@Composable
fun HiddenWeight(vm: AppViewModel, content: @Composable () -> Unit) {
    val s by vm.settings.collectAsState(); val unlocked by vm.lock.unlocked.collectAsState(); val activity = LocalActivity.current
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(unlocked) { if (ProtectedArea.WEIGHT !in unlocked && s.lockWeight) revealed = false }
    if (!s.hideWeight || revealed) { content(); return }
    SteadyCard(tint = Tints.weight) {
        SectionHeader("Weight", Icons.Default.MonitorWeight, Tints.weight)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("•••", Modifier.weight(1f), style = readout(32))
            TextButton(onClick = { if (s.lockWeight) vm.lock.authenticate(activity, ProtectedArea.WEIGHT) { ok, msg -> if (ok) revealed = true else msg?.let { vm.messages.post(it) } } else revealed = true }) { Text("Reveal") }
        }
    }
}

/** The trend, the change, and where it's headed. The full chart is a tap away in Weight history. */
@Composable
private fun WeightCard(plan: Plan, today: LocalDate, open: (Overlay) -> Unit) {
    val trend = remember(plan) { CalorieEngine.weightTrend(plan) }; val now = trend.lastOrNull()?.trend ?: plan.startingWeight; val delta = now - plan.startingWeight; val look = LocalSteady.current
    SteadyCard(tint = Tints.weight, onClick = { open(Overlay.WeightHistory) }) {
        SectionHeader("Weight", Icons.Default.MonitorWeight, Tints.weight, opens = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                Row(verticalAlignment = Alignment.Bottom) { Text(Units.weightValue(now, 1..1), style = readout(36)); Text(Units.weightUnit, Modifier.padding(start = 4.dp, bottom = 5.dp), color = look.textDim) }
                Text("${Units.weightChange(delta)} ${Units.weightUnit} since day one", style = MaterialTheme.typography.bodySmall, color = if (delta <= 0) look.accent else Tints.danger)
            }
            if (trend.size >= 2) { Spacer(Modifier.width(16.dp)); Sparkline(trend.takeLast(30), Tints.weight, Modifier.weight(1f).height(54.dp)) }
        }
        if (trend.size < 2) Dim("Weigh in a few days in a row and the trend appears here.")
        if (plan.goalWeight < plan.startingWeight) {
            Bar(maxOf(0.0, (plan.startingWeight - now) / (plan.startingWeight - plan.goalWeight)), look.accent, Modifier.padding(top = 6.dp))
            Row { Dim("Goal ${Units.weight(plan.goalWeight)}", Modifier.weight(1f)); plan.projectedGoalDate(today)?.let { Dim("Est. ${it.format(DateTimeFormatter.ofPattern("MMM d"))}") } ?: Text("Reached", style = MaterialTheme.typography.bodySmall, color = look.accent) }
        }
    }
}

/** Weight when it isn't the score: smaller, no goal line, framed as a trend to watch. */
@Composable
private fun WeightTrendCard(plan: Plan, open: (Overlay) -> Unit) {
    val trend = remember(plan) { CalorieEngine.weightTrend(plan) }; val look = LocalSteady.current
    val week = trend.lastOrNull()?.let { l -> trend.lastOrNull { it.date <= l.date.minusDays(7) }?.let { l.trend - it.trend } }
    SteadyCard(tint = Tints.weight, onClick = { open(Overlay.WeightHistory) }) {
        SectionHeader("Weight", Icons.Default.MonitorWeight, Tints.weight, opens = true)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(Units.weightValue(trend.lastOrNull()?.trend ?: plan.startingWeight, 1..1), style = readout(32)); Text("${Units.weightUnit} trend", Modifier.weight(1f).padding(start = 4.dp, bottom = 4.dp), color = look.textDim)
            week?.let { Text("${Units.weightChange(it)} ${Units.weightUnit} / 7d", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = if (abs(it) > 2) Tints.warn else look.textDim) }
        }
        if (trend.size >= 2) Sparkline(trend, look.accent, Modifier.fillMaxWidth().height(80.dp), minSpan = 4.0)
        if (week != null && week < -2) Text("Dropping fast for a training block. During hard training this often means you're not eating enough.", style = MaterialTheme.typography.bodySmall, color = Tints.warn)
    }
}

/** The centrepiece in athlete mode: today's plan, with the fuel for it one tap away. */
@Composable
private fun TodaysTrainingCard(vm: AppViewModel, g: SteadyGraph, date: LocalDate, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val look = LocalSteady.current; val scope = rememberCoroutineScope(); val zone = vm.tc.zone; val day = plan.dayLog(date)
    val sessions = plan.sessions(date, zone).filter { day?.isWorkoutSkipped(it.skipKey) != true } + plan.bonusWorkouts(date, zone).map { TrainingSession.of(it, zone) }
    var syncing by remember { mutableStateOf(false) }; var status by remember { mutableStateOf<String?>(null) }
    var fueling by remember { mutableStateOf<TrainingSession?>(null) }
    fueling?.let { WorkoutFuelSheet(vm, g, date, it) { fueling = null } }
    Folding(sessions.isNotEmpty() && sessions.all { it.completed }, "Today's Training", "${sessions.sumOf { it.minutes }} min", Tints.workout) {
        SteadyCard(tint = Tints.workout) {
            SectionHeader("Today's Training", Icons.Default.DirectionsRun, Tints.workout)
            if (sessions.isEmpty()) {
                Text("Rest day", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Dim(if (plan.hasTrainingFeed) "Nothing planned today." else "Nothing planned. Add a session, or link your training calendar in Settings → Connections to bring your week in.")
            }
            sessions.forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp), color = look.hairline)
                SessionSummary(s, sessionFuel(vm, g, s, date)) { open(Overlay.DayPlan(date)) }
                val fp = sessionFuel(vm, g, s, date)
                if (fp.needsInWorkoutFuel) FuelButton(vm, plan, day, s, fp.duringCarbs, date) { fueling = s }
            }
            vm.weatherNow()?.advisory?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Tints.warn) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { open(Overlay.AddSession(date)) }, contentPadding = PaddingValues(0.dp)) { Icon(Icons.Default.AddCircleOutline, null, Modifier.size(16.dp)); Text(" Add session", style = MaterialTheme.typography.bodySmall) }
                Spacer(Modifier.width(14.dp))
                if (plan.hasTrainingFeed) TextButton(enabled = !syncing, contentPadding = PaddingValues(0.dp), onClick = { syncing = true; scope.launch { status = TrainingFeed.sync(vm.repo, vm.tc, vm.exercises).fold({ if (it.isEmpty) null else it.summary }, { it.message }); syncing = false } }) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Text(if (syncing) " Syncing…" else " Sync", style = MaterialTheme.typography.bodySmall) }
                Spacer(Modifier.weight(1f)); status?.let { Dim(it) }
            }
        }
    }
}

fun sessionFuel(vm: AppViewModel, g: SteadyGraph, s: TrainingSession, date: LocalDate): FuelingPlan {
    val plan = g.plan!!
    return FuelingEngine.plan(s, plan.currentWeight, plan.sweatProfile(s.category, s.intensity, vm.tc.zone), if (plan.weatherAwareFueling && date == vm.today) vm.weatherNow() else null,
        if (g.profile!!.cycleTracking) CycleEngine.status(plan.cycles, date)?.phase else null)
}

fun categoryIcon(c: WorkoutCategory) = when (c) { WorkoutCategory.CARDIO -> "run"; WorkoutCategory.STRENGTH -> "lifting"; WorkoutCategory.MOBILITY -> "mobility"; WorkoutCategory.SPORTS -> "sports"; WorkoutCategory.OTHER -> "mixed" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionSummary(s: TrainingSession, fp: FuelingPlan, onClick: () -> Unit) {
    val look = LocalSteady.current
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open it on the day plan", onClick = onClick).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (s.completed) Icon(Icons.Default.CheckCircle, "Done", Modifier.size(20.dp), tint = look.accent) else Icon(SteadyIcons.get(categoryIcon(s.category)), "Planned", Modifier.size(20.dp), tint = Tints.workout)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) { Text(s.name, fontWeight = FontWeight.SemiBold); Dim(s.recorded?.let { r -> "${s.minutes} min" + (r.miles?.let { " · ${Units.distance(it)}" } ?: "") + (r.heartRate?.let { " · $it bpm" } ?: "") } ?: s.subtitle(ClockText.format(s.startMinutes))) }
            Column(horizontalAlignment = Alignment.End) {
                Text(if (fp.needsInWorkoutFuel) "${fp.carbsPerHour} g/hr" else "${fp.recoveryProtein} g", fontWeight = FontWeight.Bold); Dim(if (fp.needsInWorkoutFuel) "carbs during" else "protein after")
            }
            Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = look.textDim)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("water", Units.perHour(fp.fluidOzPerHour.toDouble()), Tints.water)
            if (fp.sodiumMgPerHour > 0) Pill("fuel", "${fp.sodiumMgPerHour} mg Na/hr", Tints.supplement)
            Pill("flame", "${if (fp.burnIsMeasured) "" else "~"}${fp.burnCalories} cal", Tints.food)
        }
        s.sourceName?.let { Dim("From $it") }
    }
}

@Composable
fun Pill(icon: String, text: String, tint: Color) = Row(Modifier.clip(CircleShape).background(tint.copy(alpha = .14f)).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(SteadyIcons.get(icon), null, Modifier.size(13.dp), tint = tint); Spacer(Modifier.width(4.dp)); Text(text, style = MaterialTheme.typography.labelSmall, color = tint)
}

/** The day's macros, set by the training load rather than a fixed split. */
@Composable
private fun FuelTodayCard(a: AthleteTargets, day: DayLog, open: (Overlay) -> Unit) {
    val f = day.totalFacts; val carbs = f.carbs(a.netCarbs)
    SteadyCard(tint = Tints.food, onClick = { open(Overlay.Day(day.date)) }) {
        SectionHeader("Fuel Today", Icons.Default.Restaurant, Tints.food, opens = true)
        HeroDial(day.totalCalories, a.calories, listOf(
            DialArc(if (a.netCarbs) "Net carbs" else "Carbs", carbs, a.carbGrams.toDouble(), "${carbs.roundToIntSwift()}", "${a.carbGrams} g", Tints.weight),
            DialArc("Protein", day.totalProtein.toDouble(), a.proteinGrams.toDouble(), "${day.totalProtein}", "${a.proteinGrams} g", Tints.workout),
            DialArc("Fat", f.fatGrams, a.fatGrams.toDouble(), "${f.fatGrams.roundToIntSwift()}", "${a.fatGrams} g", Tints.warn)))
        Text(a.load.label, fontWeight = FontWeight.SemiBold); Dim(a.load.detail)
        if (a.trainingBurn > 0) Dim("Includes ~${a.trainingBurn} cal for today's training.")
    }
}

@Composable
private fun TrainingFuelCard(vm: AppViewModel, g: SteadyGraph, date: LocalDate, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val sessions = plan.sessions(date, vm.tc.zone); if (sessions.isEmpty()) return
    var fueling by remember { mutableStateOf<TrainingSession?>(null) }
    fueling?.let { WorkoutFuelSheet(vm, g, date, it) { fueling = null } }
    SteadyCard(tint = Tints.supplement) {
        SectionHeader("Training Fuel", Icons.Default.Bolt, Tints.supplement, info = "What to eat and drink around today's training. General guidance, not a prescription.")
        sessions.forEach { s ->
            val f = sessionFuel(vm, g, s, date)
            SessionSummary(s, f) { open(Overlay.DayPlan(date)) }
            Dim("Before: ${f.preCarbs} g carbs. After: ${f.recoveryCarbs} g carbs and ${f.recoveryProtein} g protein.")
            f.advisories.forEach { Dim(it) }
            if (f.needsInWorkoutFuel) FuelButton(vm, plan, plan.dayLog(date), s, f.duringCarbs, date) { fueling = s }
        }
    }
}

@Composable
private fun HydrationCard(vm: AppViewModel, plan: Plan, day: DayLog, target: Int, open: (Overlay) -> Unit) {
    val sweat = plan.sweatProfile(zone = vm.tc.zone); val extra = maxOf(0, target - plan.waterGoalOunces); val look = LocalSteady.current
    Folding(day.water >= target, "Hydration", Units.waterTotal(day.water), Tints.water) {
        SteadyCard(tint = Tints.water) {
            SectionHeader("Hydration", Icons.Default.WaterDrop, Tints.water)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(Units.waterTotalAmount(day.water), style = readout(34)); Text("of ${Units.waterGoal(target)}", Modifier.weight(1f).padding(start = 6.dp, bottom = 5.dp), color = look.textDim)
                if (extra > 0) Text("+${Units.water(extra.toDouble())} for training", Modifier.padding(bottom = 5.dp), style = MaterialTheme.typography.bodySmall, color = Tints.water)
            }
            Bar(day.water / maxOf(1, target), Tints.water)
            Row(Modifier.fillMaxWidth().clickable { open(Overlay.SweatTest) }.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (sweat != null) "Your sweat rate: ${Units.perHour(sweat.ouncesPerHour)}" else "Run a sweat test", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Dim(if (sweat != null) "From ${sweat.testCount} test${if (sweat.testCount == 1) "" else "s"}" + (sweat.baselineTempF?.let { " at ~${Units.temperature(it)}" } ?: "") else "Based on averages. A 20-minute test with a scale gives your own rate.")
                }
                Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = look.textDim)
            }
        }
    }
}

@Composable
fun IronCard(plan: Plan, profile: UserProfile, today: LocalDate) {
    val f = IronCoach.evaluate(plan.latestIronLabs, profile.sex, today) ?: return
    if (!f.isActionable) return
    SteadyCard(tint = Tints.danger) {
        SectionHeader("Iron", SteadyIcons.get("lab"), Tints.danger)
        Text(f.headline, fontWeight = FontWeight.SemiBold); Text(f.explanation, style = MaterialTheme.typography.bodyMedium); f.actions.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        f.staleness?.let { Dim(it) }; Dim(IronCoach.DISCLAIMER)
    }
}

/** The training week at a glance: a bar per day, so a block's shape is visible and tomorrow is never a surprise. */
@Composable
private fun WeekLoadCard(vm: AppViewModel, plan: Plan, open: (Overlay) -> Unit) {
    val days = (0L..6L).map { d -> vm.today.plusDays(d).let { it to plan.sessions(it, vm.tc.zone) } }; val look = LocalSteady.current
    val most = maxOf(60, days.maxOf { (_, s) -> s.sumOf { it.minutes } })
    SteadyCard(tint = Tints.sleep) {
        SectionHeader("Week Ahead", Icons.Default.CalendarMonth, Tints.sleep)
        Row(Modifier.fillMaxWidth().height(100.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            days.forEach { (d, s) ->
                val m = s.sumOf { it.minutes }
                Column(Modifier.weight(1f).fillMaxHeight().clickable { open(Overlay.DayPlan(d)) }.semantics(mergeDescendants = true) { contentDescription = "${d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}: ${AthleteEngine.load(s).label}, $m minutes" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.Bottom)) {
                    Text(if (m > 0) "$m" else "–", style = MaterialTheme.typography.labelSmall, color = look.textDim)
                    Box(Modifier.fillMaxWidth().height(maxOf(6, 62 * m / most).dp).clip(RoundedCornerShape(5.dp)).then(if (m > 0) Modifier.background(look.gradient) else Modifier.background(look.surface2)))
                    Text(d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), style = MaterialTheme.typography.labelSmall, color = look.textDim)
                }
            }
        }
    }
}

@Composable
private fun InsightCard(w: WeeklyInsight, showsWeight: Boolean) {
    @Composable fun stat(value: String, label: String) = Column { Text(value, style = readout(20)); Dim(label) }
    SteadyCard(tint = Tints.sleep) {
        SectionHeader("This Week", Icons.Default.CalendarMonth, Tints.sleep)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            stat("${w.daysMet}/${w.daysApplicable}", "days on target")
            if (w.avgCalories > 0) stat("${w.avgCalories}", "avg cal (budget ${w.calorieBudget})")
            if (showsWeight) w.trendDelta7d?.let { stat(Units.weightChange(it), "trend ${Units.weightUnit}, 7d") }
        }
        Dim(w.suggestion)
    }
}

@Composable
fun FastingCard(vm: AppViewModel, plan: Plan) {
    val st = Fasting.status(plan, vm.tc) ?: return
    val target = vm.settings.value.fastingTargetHours; val hours = st.fastedHours(vm.tc.now())
    SteadyCard(tint = Tints.sleep) {
        SectionHeader("Fasting", Icons.Default.Timer, Tints.sleep)
        if (st.firstFoodToday == null) {
            Row(verticalAlignment = Alignment.Bottom) { Text(sleepText(hours), style = readout(30)); Text("fasted", Modifier.padding(start = 6.dp, bottom = 4.dp), color = LocalSteady.current.textDim) }
            Bar(hours / target, Tints.sleep); Dim("Target $target h, since your last food at ${ClockText.format(vm.tc.minutesOfDay(st.lastFood))}")
        } else Dim("Eating window opened at ${ClockText.format(vm.tc.minutesOfDay(st.firstFoodToday!!))}. Your fast starts after your last food.")
    }
}

@Composable
fun HealthMetricsCard(plan: Plan, day: DayLog) {
    val f = day.totalFacts; val look = LocalSteady.current
    @Composable fun RowScope.metric(label: String, value: String, target: String, good: Boolean) = Column(Modifier.weight(1f)) {
        Text(value, style = readout(20), color = if (good) look.accent else Tints.warn); Dim(label); Dim(target) }
    SteadyCard(tint = Tints.supplement) {
        SectionHeader("General Health", Icons.Default.HealthAndSafety, Tints.supplement)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            metric("Fiber", "${f.fiberGrams.roundToIntSwift()} g", "30 g", f.fiberGrams >= 25)
            metric("Sodium", "${f.sodiumMg.roundToIntSwift()} mg", "2300 mg", f.sodiumMg <= 2300)
            metric("Added sugar", "${f.addedSugarGrams.roundToIntSwift()} g", "under 36 g", f.addedSugarGrams <= 36)
        }
        plan.latestLabs?.let { Dim("Last panel ${it.date.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))}") }
    }
}

@Composable
private fun MovementCard(plan: Plan, today: LocalDate) {
    val week = (0..6L).map { plan.dayLog(today.minusDays(it))?.workoutMinutes ?: 0 }; val total = week.sum()
    @Composable fun RowScope.stat(v: String, l: String) = Column(Modifier.weight(1f)) { Text(v, style = readout(22)); Dim(l) }
    SteadyCard(tint = Tints.workout) {
        SectionHeader("Movement", Icons.Default.DirectionsWalk, Tints.workout)
        Row { stat("${week[0]}", "min today"); stat("$total", "min, 7 days"); stat("${week.count { it > 0 }}/7", "days active") }
        Dim(if (total >= 150) "Past 150 minutes this week, the usual weekly guideline for adults." else "${150 - total} minutes short of the 150-a-week guideline. Walking counts.")
    }
}

@Composable
fun CycleCard(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val unlocked by vm.lock.unlocked.collectAsState()
    val locked = vm.settings.value.lockCycle && ProtectedArea.CYCLE !in unlocked
    SteadyCard(tint = Tints.photo, onClick = { open(Overlay.Cycle) }) {
        SectionHeader("Cycle", SteadyIcons.get("cycle"), Tints.photo, opens = true)
        if (locked) Dim("Locked. Tap to open.") // Never shows phase or day while locked.
        else CycleEngine.status(g.plan!!.cycles, vm.today)?.let { st -> Text("Day ${st.dayOfCycle}, ${st.phase.label.lowercase()}", fontWeight = FontWeight.Bold); Dim(st.phase.shortNote) } ?: Dim("Log a period to see where you are.")
    }
}

/** What the training load means for today, and the six weeks behind it. */
@Composable
private fun FormCard(read: TrainingCoach.Reading) {
    val look = LocalSteady.current; val a = read.advice; val learning = a.mood == TrainingCoach.Mood.LEARNING
    val tint = when (a.mood) { TrainingCoach.Mood.FRESH -> Tints.water; TrainingCoach.Mood.LEARNING, TrainingCoach.Mood.STEADY -> Tints.sleep; TrainingCoach.Mood.BUILDING -> look.accent; TrainingCoach.Mood.TIRED -> Tints.warn }
    @Composable fun RowScope.reading(label: String, v: Double, c: Color, signed: Boolean = false) { val n = v.roundToIntSwift(); Column(Modifier.weight(1f)) { Text(if (signed && n > 0) "+$n" else "$n", style = readout(22), color = c); Dim(label) } }
    SteadyCard(tint = tint) {
        SectionHeader("Fitness & Form", Icons.Default.MonitorHeart, tint, info = "Fitness is your training averaged over six weeks, fatigue over one. Form is the gap: below zero means you're carrying fatigue. The dashed part is where your plan takes you. Worked out on this phone from how long and how hard your workouts were.")
        Text(a.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Dim(a.line)
        if (!learning) {
            val shown = read.days.takeLast(42); val n = shown.size + read.ahead.size
            fun points(d: List<LoadDay>, from: Int, v: (LoadDay) -> Double) = d.mapIndexed { i, x -> from + i to v(x) }
            val joined = shown.takeLast(1) + read.ahead
            LineChart(listOf(Series(points(shown, 0) { it.fitness }, look.accent, fill = true), Series(points(shown, 0) { it.fatigue }, Tints.warn),
                Series(points(joined, shown.size - 1) { it.fitness }, look.accent.copy(alpha = .7f), dashed = true), Series(points(joined, shown.size - 1) { it.fatigue }, Tints.warn.copy(alpha = .7f), dashed = true)),
                n, "Fitness and fatigue over time", height = 96.dp, zero = true)
            read.days.last().let { Row { reading("Fitness", it.fitness, look.accent); reading("Fatigue", it.fatigue, Tints.warn); reading("Form", it.form, tint, true) } }
        }
    }
}

/** Last night against the goal, the week behind it, and when to be in bed tonight. */
@Composable
private fun SleepCard(vm: AppViewModel, g: SteadyGraph) {
    val s by vm.settings.collectAsState(); val plan = g.plan!!; val goal = plan.sleepGoalHours; val today = vm.today; val look = LocalSteady.current
    val nights by vm.nights.collectAsState()
    LaunchedEffect(s.healthConnectEnabled) { vm.loadSleep() }
    val last = nights[today]; val bed = remember(g, s.sleepWeek) { Bedtime.on(g, today, vm.sleepWeek(), vm.tc) }
    val week = (6L downTo 0L).map { today.minusDays(it).let { d -> d to nights[d] } }; val known = week.mapNotNull { it.second }
    Folding((last ?: 0.0) >= goal - 0.05, "Sleep", last?.let { sleepText(it) } ?: "", Tints.sleep) {
        SteadyCard(tint = Tints.sleep) {
            SectionHeader("Sleep", Icons.Default.Hotel, Tints.sleep)
            if (last != null) Row(verticalAlignment = Alignment.Bottom) {
                Text(sleepText(last), style = readout(30)); Text("last night", Modifier.weight(1f).padding(start = 6.dp, bottom = 4.dp), color = look.textDim)
                Text(if (goal - last > .05) "${sleepText(goal - last)} short" else "Goal met", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = if (goal - last > .05) Tints.warn else look.accent)
            } else Dim(if (s.healthConnectEnabled) "No sleep recorded for last night yet." else "Turn on Health Connect in Settings → Connections to see your nights here.")
            if (known.isNotEmpty()) {
                val top = maxOf(goal, known.max()) * 1.05
                Row(Modifier.fillMaxWidth().height(64.dp).semantics(mergeDescendants = true) { contentDescription = week.joinToString(", ") { (d, h) -> "${d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${h?.let { sleepText(it) } ?: "not recorded"}" } }, verticalAlignment = Alignment.Bottom) {
                    week.forEach { (d, h) -> Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.width(12.dp).height(maxOf(12.0, 44 * (h ?: 0.0) / top).dp).clip(CircleShape).background(if (h == null) look.surface2 else Tints.sleep.copy(alpha = if (h >= goal - .05) 1f else .45f)))
                        Text(d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), style = MaterialTheme.typography.labelSmall, color = look.textDim) } }
                }
                if (known.size >= 3) Dim("${sleepText(known.average())} a night this week")
            }
            bed?.let { Dim("In bed by ${it.time}. ${it.line(goal)}") }
        }
    }
}
