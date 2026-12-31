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
import com.hunter.steady.friends.logFor
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.Tints
import com.hunter.steady.ui.UndoCenter
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.SteadyIcons
import com.hunter.steady.ui.theme.readout
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlin.math.abs
import java.time.format.DateTimeFormatter

/**
 * The day in the order it happens (75/Views/Fuel/DayPlanView.swift): meals and sessions share one timeline, with a line
 * where now is. Hold anything still to come and drag it to another time; the day re-plans around it. As a tab it keeps
 * its own date; [start] and [close] are for opening one day over another screen.
 */
@Composable
fun DayPlanScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit, start: java.time.LocalDate? = null, close: (() -> Unit)? = null) {
    val plan = g.plan!!; val profile = g.profile!!; val look = LocalSteady.current
    var date by rememberSaveable { mutableStateOf(start ?: vm.today) } // survives opening Add food / day detail
    var shape by remember { mutableStateOf(false) }; var foodMenu by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); tick++ } }
    val isToday = date == vm.today
    val t = vm.targets(g, date) ?: return
    val day = plan.dayLog(date) ?: DayLog(date = date)
    val dp = remember(g, date, tick) { MealPlanEngine.planFor(date, day, plan, profile, t, weather = if (isToday) vm.weatherNow() else null,
        cyclePhase = if (profile.cycleTracking) CycleEngine.status(plan.cycles, date)?.phase else null, now = vm.tc.now(), tc = vm.tc) }
    if (shape) { DayShape(vm, g, date) { shape = false }; return }
    val fueling = plan.showsFueling(profile)
    var fuelFor by remember { mutableStateOf<TrainingSession?>(null) }
    fuelFor?.let { WorkoutFuelSheet(vm, g, date, it) { fuelFor = null } }
    val dishes = g.assignments.filter { it.date == date && !it.occurrenceKey.startsWith("now-") }
    fun dish(m: MealPlanEngine.MealTarget): MealAssignment? { val key = if (m.isSynthetic) "${m.role.raw}-${m.meal.raw}" else FoodOccurrence.key(m.meal); return dishes.filter { it.occurrenceKey == key }.let { l -> l.firstOrNull { it.status == AssignmentStatus.PLANNED } ?: l.lastOrNull() } }
    val now = if (isToday) vm.tc.minutesOfDay(vm.tc.now()) else null
    val nowIndex = now?.let { n -> dp.items.indexOfFirst { it.minutesOfDay > n }.let { if (it < 0) dp.items.size else it } }
    val open_ = remember(date) { mutableStateListOf<String>() }
    fun move(item: MealPlanEngine.Item, to: Int) {
        var at = to.coerceIn(0, 23 * 60 + 45)
        when (item) {
            is MealPlanEngine.Item.MealItem -> { val m = item.meal
                if (m.hasLoggedFood && now != null) at = minOf(at, now) // food that's been eaten was eaten by now
                vm.mutatePlan { p, _ -> val d = p.ensureDay(date); if (m.hasLoggedFood) d.setMealTime(m.meal, at, vm.tc); d.setMovedTime(DayLog.moveKey(m.meal), at) }
                vm.undo.add(UndoCenter.Kind.PLAN, name = "Moved ${m.label.lowercase()} to ${ClockText.format(at)}") { gr -> gr.plan?.ensureDay(date)?.let { d -> if (m.hasLoggedFood) d.setMealTime(m.meal, m.minutesOfDay, vm.tc); d.setMovedTime(DayLog.moveKey(m.meal), null) } } }
            is MealPlanEngine.Item.SessionItem -> { val key = DayLog.moveKey(item.block.session.skipKey); val was = day.movedTime(key)
                vm.mutatePlan { p, _ -> p.ensureDay(date).setMovedTime(key, at) }
                vm.undo.add(UndoCenter.Kind.PLAN, name = "Moved ${item.block.session.name} to ${ClockText.format(at)}") { gr -> gr.plan?.ensureDay(date)?.setMovedTime(key, was) } }
        }
    }
    val list = rememberLazyListState()
    // Open on what's next rather than at breakfast; by lunchtime the top of the list is history.
    LaunchedEffect(date) { if (nowIndex != null && nowIndex > 1) list.scrollToItem(nowIndex - 1 + 1 + dp.advisories.size) else list.scrollToItem(0) }
    Column(Modifier.fillMaxSize().then(if (close != null) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (close != null) IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            TextButton(onClick = { shape = true }) { Icon(Icons.Default.Tune, null, Modifier.size(18.dp)); Text(" Adjust", fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.weight(1f))
            if (!date.isAfter(vm.today)) TextButton(onClick = { open(Overlay.Day(date)) }) { Icon(Icons.Default.EditNote, null, Modifier.size(20.dp)); Text(" Log", fontWeight = FontWeight.SemiBold) }
            Box {
                TextButton(onClick = { foodMenu = true }) { Icon(SteadyIcons.get("food"), null, Modifier.size(18.dp)); Text(" Food", fontWeight = FontWeight.SemiBold) }
                DropdownMenu(foodMenu, { foodMenu = false }) { PlanningTab.entries.forEach { p -> DropdownMenuItem({ Text(p.label) }, onClick = { foodMenu = false; open(Overlay.Planning(p)) }) } }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item("head") {
                SteadyCard(Modifier.padding(bottom = 14.dp), tint = Tints.food) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { date = date.minusDays(1) }) { Icon(Icons.Default.ChevronLeft, "Previous day") }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (isToday) "Today" else date.format(DateTimeFormatter.ofPattern("EEEE")), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            val md = date.format(DateTimeFormatter.ofPattern("MMM d"))
                            if (isToday) Dim(md) else Text("$md · Back to today", Modifier.clickable { date = vm.today }, style = MaterialTheme.typography.bodySmall, color = look.accent)
                        }
                        IconButton(onClick = { date = date.plusDays(1) }) { Icon(Icons.Default.ChevronRight, "Next day") }
                    }
                    Text(dp.headline, fontWeight = FontWeight.SemiBold, color = Tints.food); Dim(dp.subhead)
                    if (isToday) TrainingCoach.read(plan, profile, tc = vm.tc)?.advice?.takeIf { it.aboutToday }?.let { Text("${it.title}. ${it.line}", style = MaterialTheme.typography.bodySmall, color = Tints.sleep) }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = look.hairline)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        @Composable fun stat(n: Int, label: String, tint: Color) = Column { Text("$n", style = readout(19), color = tint); Dim(label) }
                        t.carbGrams?.let { stat(it, if (t.netCarbs) "g net carbs" else "g carbs", Tints.food) }
                        stat(t.proteinGrams, "g protein", Tints.workout)
                        t.fatGrams?.let { stat(it, "g fat", Tints.alcohol) }
                        if (dp.duringSessionCarbs > 0 && fueling) stat(dp.duringSessionCarbs, "g mid-session", Tints.water)
                    }
                    if (day.hasDayShapeChanges) TextButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).resetDayShape() } }, contentPadding = PaddingValues(0.dp)) { Icon(Icons.Default.Undo, null, Modifier.size(16.dp)); Text(" Back to the normal day") }
                }
            }
            val fuelNotes = if (fueling) emptySet() else dp.sessions.flatMap { it.fuel.advisories }.toSet()
            dp.advisories.forEachIndexed { i, a -> item("adv$i") { if (a !in fuelNotes) Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp)) { Icon(Icons.Default.Info, null, Modifier.size(16.dp), tint = Tints.warn); Spacer(Modifier.width(8.dp)); Text(a, style = MaterialTheme.typography.bodySmall) } } }
            dp.items.forEachIndexed { i, item ->
                item(item.id) {
                    if (i == nowIndex) NowLine(now!!)
                    val end = if (item is MealPlanEngine.Item.SessionItem) item.block.endMinutesOfDay else item.minutesOfDay
                    val past = now != null && end <= now && item.id !in open_
                    val movable = when (item) { is MealPlanEngine.Item.MealItem -> !item.meal.skipped && !item.meal.isSynthetic; is MealPlanEngine.Item.SessionItem -> !item.block.isSkipped && !item.block.session.completed }
                    TimelineRow(item, first = i == 0, last = i == dp.items.size - 1, past, movable, onMove = { move(item, it) }) { when (item) {
                        is MealPlanEngine.Item.MealItem -> MealRow(vm, g, day, item.meal, dish(item.meal), date, item.id in open_, { if (item.id in open_) open_.remove(item.id) else open_.add(item.id) }, open)
                        is MealPlanEngine.Item.SessionItem -> SessionRow(vm, g, item.block, date, fueling, open) { fuelFor = item.block.session }
                    } }
                    if (nowIndex == dp.items.size && i == dp.items.size - 1) NowLine(now!!)
                }
            }
            if (!date.isBefore(vm.today)) Bedtime.on(g, date, if (isToday) vm.sleepWeek() else SleepWeek(wakes = vm.sleepWeek().wakes), vm.tc)?.let { b -> item("bed") {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp).panel(Tints.sleep).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    SteadyIcon("moon", Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text("In bed by ${b.time}", fontWeight = FontWeight.SemiBold); Dim(b.line(plan.sleepGoalHours)) } }
            } }
            item("add") { TextButton(onClick = { open(Overlay.AddSession(date)) }, Modifier.padding(top = 6.dp)) { Icon(Icons.Default.AddCircleOutline, null, Modifier.size(18.dp)); Text(" Add session") } }
            item("sum") { Dim("Meals add up to ${dp.plannedCalories} cal${if (dp.duringSessionCarbs > 0 && fueling) "; the other ${dp.duringSessionCarbs * 4} goes in during training" else ""}. Hold a meal or session to drag it to another time.", Modifier.padding(horizontal = 4.dp)) }
            dp.iron?.takeIf { it.status.steersMeals }?.let { item("iron") { Spacer(Modifier.height(12.dp)); IronCard(plan, profile, vm.today) } }
        }
    }
}

@Composable
private fun NowLine(now: Int) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) { contentDescription = "Now, ${ClockText.format(now)}" }, verticalAlignment = Alignment.CenterVertically) {
    val c = LocalSteady.current.accent
    Text(ClockText.format(now), Modifier.width(62.dp), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = c)
    Box(Modifier.size(8.dp).background(c, CircleShape)); Box(Modifier.weight(1f).height(1.5.dp).background(c))
}

/** One stop on the day: the time, the spine, and what it is. Holding it picks it up; each [STEP] of travel is a quarter of an hour. */
@Composable
private fun TimelineRow(item: MealPlanEngine.Item, first: Boolean, last: Boolean, past: Boolean, movable: Boolean, onMove: (Int) -> Unit, content: @Composable () -> Unit) {
    val look = LocalSteady.current; val haptic = LocalHapticFeedback.current; val step = with(LocalDensity.current) { STEP.toPx() }
    var pulled by remember(item.id, item.minutesOfDay) { mutableStateOf<Float?>(null) }
    val drop by rememberUpdatedState(onMove); val at = item.minutesOfDay
    fun target() = ((Math.round(at / 15f) + Math.round((pulled ?: 0f) / step)) * 15).coerceIn(0, 23 * 60 + 45)
    val shown = if (pulled != null) target() else at
    val tint = if (item is MealPlanEngine.Item.MealItem) Tints.meal(item.meal.meal) else Tints.workout
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).zIndex(if (pulled != null) 1f else 0f).graphicsLayer { translationY = pulled ?: 0f; alpha = if (past && pulled == null) .55f else 1f }
        .then(if (!movable) Modifier else Modifier.pointerInput(item.id, at) {
            var last15 = 0
            detectDragGesturesAfterLongPress(onDragStart = { pulled = 0f; last15 = at; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }, onDragCancel = { pulled = null },
                onDragEnd = { val to = target(); val moved = abs(pulled ?: 0f) > step / 2; pulled = null; if (moved && to != at) drop(to) }) { change, by ->
                change.consume(); pulled = (pulled ?: 0f) + by.y; val n = target(); if (n != last15) { last15 = n; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
        }.semantics { customActions = listOf(CustomAccessibilityAction("Move 15 minutes earlier") { drop(at - 15); true }, CustomAccessibilityAction("Move 15 minutes later") { drop(at + 15); true }) })) {
        Text(ClockText.format(shown), Modifier.width(62.dp).padding(top = 14.dp), style = MaterialTheme.typography.labelMedium, fontWeight = if (pulled != null) FontWeight.Bold else FontWeight.Medium, color = if (pulled != null) look.accent else look.textDim)
        Box(Modifier.width(8.dp).fillMaxHeight()) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = if (first) 18.dp else 0.dp).width(1.5.dp).then(if (last) Modifier.height(18.dp) else Modifier.fillMaxHeight()).background(look.hairline))
            Box(Modifier.align(Alignment.TopCenter).padding(top = 18.dp).size(8.dp).background(tint, CircleShape))
        }
        Box(Modifier.weight(1f).padding(start = 10.dp, top = 4.dp, bottom = 6.dp)) { content() }
    }
}
private val STEP = 9.dp

@Composable
private fun MealRow(vm: AppViewModel, g: SteadyGraph, day: DayLog, m: MealPlanEngine.MealTarget, dish: MealAssignment?, date: java.time.LocalDate, expanded: Boolean, toggle: () -> Unit, open: (Overlay) -> Unit) {
    val look = LocalSteady.current; val planned = dish?.takeIf { it.status == AssignmentStatus.PLANNED }; val logged = day.foods(m.meal)
    Column(Modifier.fillMaxWidth().panel(radius = 14.dp).clickable(onClickLabel = if (expanded) "Show less" else "Show more", onClick = toggle).padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(dish?.title ?: m.label, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, false))
                    (m.role.badge ?: if (m.isBig) "BIG" else null)?.let { Text(it, Modifier.padding(start = 6.dp).clip(CircleShape).background(Tints.meal(m.meal).copy(alpha = .18f)).padding(horizontal = 7.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, color = Tints.meal(m.meal)) }
                }
                Dim(when { m.skipped -> "Skipped"; m.hasLoggedFood -> "${m.eatenCalories} cal eaten" + if (m.isLocked) "" else " of ${m.calories}"; dish != null -> "${m.label} · about ${m.calories} cal"; else -> "Aim for about ${m.calories} cal" })
            }
            if (m.hasLoggedFood) Icon(Icons.Default.CheckCircle, "Logged", Modifier.size(20.dp), tint = look.accent)
            else if (planned != null && !date.isAfter(vm.today)) TextButton(onClick = {
                vm.mutate { gr -> val s = FoodPlanningStore(gr, vm.tc); gr.assignments.firstOrNull { it.uid == planned.uid }?.let { a -> runCatching { s.log(a, a.servings) }.onFailure { vm.messages.post(it.message ?: "Couldn't log that.") } } }
            }) { Text("Ate it") }
            else if (!m.skipped) IconButton(onClick = { open(Overlay.AddFood(date, m.meal)) }, Modifier.size(32.dp)) { Icon(Icons.Default.AddCircle, "Log food for ${m.label}", tint = look.accent) }
        }
        if (!m.skipped && m.calories > 0 && m.hasLoggedFood) Bar(m.progress, Tints.meal(m.meal), height = 4.dp)
        if (expanded) {
            if (!m.skipped) Dim(m.macroLine); Dim(m.why); m.movedNote?.let { Dim(it) }; m.notes.forEach { Dim(it) }
            logged.forEach { f -> Row { Text(f.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1); Dim("${f.calories} cal") } }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!m.skipped) Text("Log food", Modifier.clickable { open(Overlay.AddFood(date, m.meal)) }.padding(vertical = 8.dp), color = look.accent, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                if (!m.isSynthetic && !m.hasLoggedFood) Text(if (m.skipped) "Unskip" else "Skip", Modifier.clickable { vm.mutatePlan { p, _ -> p.ensureDay(date).setSkipped(m.meal, !m.skipped) } }.padding(vertical = 8.dp), color = look.accent, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                if (day.movedTime(DayLog.moveKey(m.meal)) != null) Text("Usual time", Modifier.clickable { vm.mutatePlan { p, _ -> p.ensureDay(date).setMovedTime(DayLog.moveKey(m.meal), null) } }.padding(vertical = 8.dp), color = look.accent, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SessionRow(vm: AppViewModel, g: SteadyGraph, b: MealPlanEngine.SessionBlock, date: java.time.LocalDate, fueling: Boolean, open: (Overlay) -> Unit, fuel: () -> Unit) {
    val plan = g.plan!!; val s = b.session; val look = LocalSteady.current; val day = plan.dayLog(date); var menu by remember { mutableStateOf(false) }; var moving by remember { mutableStateOf(false) }
    val checked = day?.isCheckedOff(s) == true
    // As booked, not where an overdue session has slid to on the timeline.
    val booked = plan.bookedSessions(date).firstOrNull { it.skipKey == s.skipKey } ?: s
    fun start() = open(Overlay.LogWorkout(date, day?.workouts?.firstOrNull { w -> w.scheduledKey == s.skipKey || (s.completed && w.name.equals(s.name, true)) }?.id, s.name))
    if (moving) MoveSessionDialog(vm, date, booked) { moving = false }
    var feeling by remember { mutableStateOf(false) }; val done = if (s.fromCoach && s.completed) day?.logFor(s, vm.tc) else null; val coach = s.sourceName ?: "your coach"
    if (feeling && done != null) EffortDialog(coach, done.effort, done.effortNote, { feeling = false }) { n, words -> vm.mutatePlan { p, _ -> p.dayLog(date)?.workouts?.firstOrNull { it.id == done.id }?.let { it.effort = n; it.effortNote = words } } }
    Column(Modifier.fillMaxWidth().panel(Tints.workout, 14.dp).clickable(onClickLabel = "Open the workout") { start() }.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, fontWeight = FontWeight.SemiBold, textDecoration = if (b.isSkipped) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                Dim(if (b.isSkipped) "Skipped" else s.recorded?.let { "${s.minutes} min" + (it.calories?.let { c -> " · $c cal" } ?: "") + (it.distanceAndHeartRate?.let { d -> " · $d" } ?: "") } ?: "${s.minutes} min · ${s.intensity.label}")
            }
            if (s.completed && !checked) Icon(Icons.Default.CheckCircle, "Done", Modifier.size(22.dp), tint = look.accent)
            else if (!b.isSkipped && !date.isAfter(vm.today)) IconButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).setCheckedOff(booked, !checked, vm.tc.now()) } }, Modifier.size(36.dp)) {
                Icon(if (checked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, if (checked) "Not done" else "Mark ${s.name} done", tint = if (checked) look.accent else look.textDim) }
            Box { IconButton(onClick = { menu = true }, Modifier.size(32.dp)) { Icon(Icons.Default.MoreVert, "Session options", tint = look.textDim) }
                DropdownMenu(menu, { menu = false }) {
                    @Composable fun act(label: String, danger: Boolean = false, run: () -> Unit) = DropdownMenuItem({ Text(label, color = if (danger) Tints.danger else Color.Unspecified) }, onClick = { menu = false; run() })
                    act(if (s.completed) "Edit the log" else "Log it in full") { start() }
                    if (done != null) act(if (done.effort == null) "Say how it felt" else "Change how it felt") { feeling = true }
                    if (s.canBeSkipped && !s.completed) act(if (b.isSkipped) "Unskip" else "Skip today") { vm.mutatePlan { p, _ -> p.ensureDay(date).setWorkoutSkipped(s.skipKey, !b.isSkipped) } }
                    if (plan.canMove(booked)) act("Move to another day") { moving = true }
                    if (day?.movedTime(DayLog.moveKey(s.skipKey)) != null) act("Usual time") { vm.mutatePlan { p, _ -> p.ensureDay(date).setMovedTime(DayLog.moveKey(s.skipKey), null) } }
                    if (s.origin == TrainingSession.Origin.SCHEDULE) act("Delete every ${date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())}", true) {
                        vm.mutatePlan { p, _ -> p.removeScheduleEntries(p.schedule.filter { it.weekday == date.swiftWeekday && it.name == booked.name && it.hour == booked.hour && it.minute == booked.minute }) } }
                    if (s.origin == TrainingSession.Origin.PLANNED && !s.completed) act("Delete", true) { vm.mutatePlan { p, _ -> p.plannedWorkouts.firstOrNull { it.date == date && !it.isImported && it.name == booked.name && it.hour == booked.hour && it.minute == booked.minute }?.let { p.plannedWorkouts.remove(it) } } }
                } }
        }
        if (!b.isSkipped && fueling) { b.duringLine?.let { Text(it, style = MaterialTheme.typography.bodySmall) }; Dim(b.hydrationLine) }
        if (s.fromCoach) Text("From $coach" + if (done == null) "" else done.effort?.let { ", felt $it out of 10" } ?: ". Tap to say how it felt.", Modifier.then(if (done != null) Modifier.clickable { feeling = true } else Modifier), color = look.accent, style = MaterialTheme.typography.bodySmall)
        s.rescheduledFrom?.let { Dim("Planned for ${ClockText.format(it)}") }
        s.details?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = look.textDim, maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
        if (g.profile!!.mode == AppMode.ATHLETE && !b.isSkipped) FuelButton(vm, plan, day, s, b.fuel.duringCarbs, date, fuel)
    }
}

/** Which day to move a session to. A weekly session moves this once; the rest of its weeks stay. */
@Composable
fun MoveSessionDialog(vm: AppViewModel, from: java.time.LocalDate, s: TrainingSession, close: () -> Unit) {
    var to by remember { mutableStateOf(from.plusDays(1)) }
    AlertDialog(onDismissRequest = close, title = { Text("Move ${s.name}") }, text = { Column {
        Stepper("Day", if (to == vm.today) "Today" else to.format(DateTimeFormatter.ofPattern("EEE, MMM d")), { if (to > vm.today) to = to.minusDays(1) }, { to = to.plusDays(1) }); Dim("Only this one moves.") } },
        confirmButton = { TextButton(enabled = to != from, onClick = { moveSession(vm, s, from, to); close() }) { Text("Move") } }, dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}

fun moveSession(vm: AppViewModel, s: TrainingSession, from: java.time.LocalDate, to: java.time.LocalDate) {
    val before = vm.repo.graph?.plan?.let { TrainingRestore(it, listOf(from, to)) }
    vm.mutatePlan { p, _ -> p.move(s, from, to, vm.tc) }
    vm.undo.add(UndoCenter.Kind.PLAN, name = "Moved ${s.name} to ${to.format(DateTimeFormatter.ofPattern("EEE"))}") { g -> g.plan?.let { before?.restore(it) } }
}

/** DayShapeSheet: late wake, skipped meals, the big meal, reset. */
@Composable
private fun DayShape(vm: AppViewModel, g: SteadyGraph, date: java.time.LocalDate, close: () -> Unit) {
    val plan = g.plan!!; val day = plan.dayLog(date) ?: DayLog(date = date)
    SkyScaffold(topBar = { BackTopBar("Shape the day", close) }) { pad ->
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
