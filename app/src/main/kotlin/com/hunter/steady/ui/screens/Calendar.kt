package com.hunter.steady.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.UndoCenter
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.SteadyIcons
import com.hunter.steady.ui.theme.Tints
import com.hunter.steady.ui.theme.readout
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** One color per type of workout, wherever training is drawn on a calendar. */
val WorkoutCategory.tint get() = when (this) { WorkoutCategory.CARDIO -> Tints.water; WorkoutCategory.STRENGTH -> Tints.workout; WorkoutCategory.MOBILITY -> Tints.supplement; WorkoutCategory.SPORTS -> Tints.alcohol; WorkoutCategory.OTHER -> Tints.weight }

/** A session being carried from one day to another, and the day it's over. */
private class SessionDrag(val today: LocalDate) {
    var session by mutableStateOf<TrainingSession?>(null); var from by mutableStateOf<LocalDate?>(null)
    var at by mutableStateOf(Offset.Zero); var target by mutableStateOf<LocalDate?>(null)
    var area: LayoutCoordinates? = null
    val days = mutableMapOf<LocalDate, Rect>()
    fun end() { session = null; target = null }
}

/**
 * The calendar, by month or by week (75/Views/Calendar/CalendarScreen.swift). Past days show how much of their goals was
 * met; training shows by type. Sessions can be dragged to another day, and each day can take a new one.
 */
@Composable
fun CalendarScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val profile = g.profile!!; val today = vm.today; val look = LocalSteady.current
    var selected by rememberSaveable { mutableStateOf(today) }; var byWeek by rememberSaveable { mutableStateOf(false) }
    val book = remember(g, today) { vm.book(g)!! }; val horizon = today.plusDays(120); val earliest = minOf(plan.historyStart, today.minusYears(Plan.BACKFILL_YEARS.toLong()))
    val drag = remember(today) { SessionDrag(today) }
    var moving by remember { mutableStateOf<Pair<TrainingSession, LocalDate>?>(null) }
    moving?.let { (s, d) -> MoveSessionDialog(vm, d, s) { moving = null } }
    fun build(dates: List<LocalDate>) = CalendarDay.build(dates, plan, profile, vm.tc, book)
    fun openSession(s: TrainingSession, d: LocalDate) = if (d <= today) open(Overlay.LogWorkout(d, plan.dayLog(d)?.workouts?.firstOrNull { it.scheduledKey == s.skipKey || (s.completed && it.name.equals(s.name, true)) }?.id, s.name)) else open(Overlay.DayPlan(d))
    fun change(name: String, d: LocalDate, run: (Plan) -> Unit) { val before = TrainingRestore(plan, listOf(d)); vm.mutatePlan { p, _ -> run(p) }; vm.undo.add(UndoCenter.Kind.PLAN, name = name) { gr -> gr.plan?.let(before::restore) } }
    val actions = DayActions(
        add = { open(Overlay.AddSession(it)) }, open = ::openSession, move = { s, d -> moving = s to d }, drop = { s, a, b -> moveSession(vm, s, a, b); selected = b },
        skip = { s, d -> change("Skipped ${s.name}", d) { it.ensureDay(d).setWorkoutSkipped(s.skipKey, true) } }, canMove = { plan.canMove(it) },
        isRestPlanned = { d -> plan.plannedWorkouts(d).any { it.isRest } },
        rest = { d, on -> change(if (on) "${d.format(DateTimeFormatter.ofPattern("EEEE"))} is a rest day" else "Rest day removed", d) { if (on) it.makeRestDay(d, vm.tc) else it.clearRestDay(d, vm.tc) } })
    Box(Modifier.fillMaxSize().onGloballyPositioned { drag.area = it }) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Calendar", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (selected != today) TextButton(onClick = { selected = today }) { Text("Today") }
                IconButton(onClick = { open(Overlay.Photos) }) { Icon(Icons.Default.PhotoLibrary, "Progress photos") }
            } }
            item { TextTabs(listOf(false, true), byWeek, { if (it) "Week" else "Month" }) { byWeek = it } }
            if (byWeek) {
                val start = selected.minusDays(((selected.dayOfWeek.value - vm.tc.firstDayOfWeek.value) + 7L) % 7); val days = build((0L..6L).map { start.plusDays(it) })
                val f = DateTimeFormatter.ofPattern("MMM d")
                fun step(n: Long) { val s = start.plusWeeks(n); selected = if (today in s..s.plusDays(6)) today else s }
                item { Period("${start.format(f)} – ${start.plusDays(6).format(f)}", start > earliest, start.plusDays(6) < horizon, "week") { step(it) } }
                item { val t = TrainingTotals(days, today); Row(Modifier.fillMaxWidth()) {
                    listOf("${t.workouts}" to if (t.workouts == 1) "workout" else "workouts", TrainingTotals.text(t.minutesDone) to "done", TrainingTotals.text(t.minutesAhead) to "to go").forEach { (v, l) ->
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) { Text(v, style = readout(19)); Dim(l) } }
                } }
                days.forEach { d -> item(d.date.toString()) { WeekDay(d, today, drag, actions) { if (d.date <= today) open(Overlay.Day(d.date)) else open(Overlay.DayPlan(d.date)) } } }
            } else {
                val first = selected.withDayOfMonth(1); val days = build((0 until first.lengthOfMonth()).map { first.plusDays(it.toLong()) })
                fun step(n: Long) { val m = first.plusMonths(n); selected = if (m.year == today.year && m.month == today.month) today else m }
                item { Period(first.format(DateTimeFormatter.ofPattern("MMMM yyyy")), first > earliest, first.plusMonths(1) <= horizon, "month") { step(it) } }
                item { MonthGrid(vm, first, days, selected, today, horizon, drag) { selected = it } }
                item {
                    val info = days.first { it.date == selected }; val ahead = selected > today; val n = plan.startDate.daysTo(selected)
                    SteadyCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text(selected.format(DateTimeFormatter.ofPattern("EEEE, MMM d")), fontWeight = FontWeight.SemiBold)
                                Dim((if (n < 0) "Before you started" else "Day ${n + 1}") + if (ahead) "" else " · ${((info.fraction ?: 0.0) * 100).toInt()}% of goals") }
                            plan.dayLog(selected)?.weight?.let { if (!vm.settings.value.hideWeight) Text(Units.weight(it), color = look.textDim) }
                            AddMenu(selected, today, actions)
                        }
                        if (!ahead) Bar(info.fraction ?: 0.0, look.accent)
                        info.sessions.forEach { SessionLine(it, selected, drag, actions) }; info.extras.forEach { ExtraLine(it, vm) { open(Overlay.LogWorkout(selected, it.id)) } }
                        if (info.sessions.isEmpty() && info.extras.isEmpty() && info.isRest) Dim("Rest day")
                        PrimaryButton(if (ahead) "Open day plan" else "Open day") { open(if (ahead) Overlay.DayPlan(selected) else Overlay.Day(selected)) }
                    }
                }
            }
            item { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                @OptIn(ExperimentalLayoutApi::class) FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) { WorkoutCategory.entries.forEach { c -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(7.dp).background(c.tint, CircleShape)); Spacer(Modifier.width(5.dp)); Dim(c.label) } } }
                Dim((if (byWeek) "The ring is how much of the day's goals you met." else "The ring is how much of the day's goals you met. A hollow dot is planned, a filled one is done.") + " Hold a workout and drag it to another day.")
            } }
        }
        // The session under the finger.
        drag.session?.let { s -> Row(Modifier.offset { IntOffset((drag.at.x - 110.dp.toPx()).toInt(), (drag.at.y - 64.dp.toPx()).toInt()) }.width(220.dp).background(look.surface2, RoundedCornerShape(10.dp)).border(1.dp, look.accent, RoundedCornerShape(10.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(s.category.tint, CircleShape)); Spacer(Modifier.width(8.dp)); Text(s.name, maxLines = 1) } }
    }
}

private class DayActions(val add: (LocalDate) -> Unit, val open: (TrainingSession, LocalDate) -> Unit, val move: (TrainingSession, LocalDate) -> Unit, val drop: (TrainingSession, LocalDate, LocalDate) -> Unit,
                         val skip: (TrainingSession, LocalDate) -> Unit, val canMove: (TrainingSession) -> Boolean, val isRestPlanned: (LocalDate) -> Boolean, val rest: (LocalDate, Boolean) -> Unit)

@Composable
private fun Period(title: String, back: Boolean, forward: Boolean, unit: String, step: (Long) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    IconButton(enabled = back, onClick = { step(-1) }) { Icon(Icons.Default.ChevronLeft, "Previous $unit") }
    Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    IconButton(enabled = forward, onClick = { step(1) }) { Icon(Icons.Default.ChevronRight, "Next $unit") }
}

@Composable
private fun AddMenu(date: LocalDate, today: LocalDate, a: DayActions) {
    var menu by remember { mutableStateOf(false) }; val planned = a.isRestPlanned(date)
    Box { IconButton(onClick = { menu = true }) { Icon(Icons.Default.AddCircle, "Add to ${date.format(DateTimeFormatter.ofPattern("EEEE, MMM d"))}", tint = LocalSteady.current.accent) }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text("Add a workout") }, onClick = { menu = false; a.add(date) })
            if (date >= today) DropdownMenuItem({ Text(if (planned) "Remove rest day" else "Make it a rest day") }, onClick = { menu = false; a.rest(date, !planned) })
        } }
}

/** A day's goals as a ring around whatever it's drawn over. */
@Composable
private fun Modifier.dayRing(fraction: Double?): Modifier { val c = LocalSteady.current.accent
    return if (fraction == null) this else drawBehind { val st = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round); val i = st.width / 2; val box = Size(size.width - 2 * i, size.height - 2 * i)
        drawArc(c.copy(alpha = .16f), 0f, 360f, false, Offset(i, i), box, style = st); if (fraction > 0) drawArc(c, -90f, 360f * fraction.coerceAtMost(1.0).toFloat(), false, Offset(i, i), box, style = st) } }

@Composable
private fun MonthGrid(vm: AppViewModel, first: LocalDate, days: List<CalendarDay>, selected: LocalDate, today: LocalDate, horizon: LocalDate, drag: SessionDrag, select: (LocalDate) -> Unit) {
    val look = LocalSteady.current; val start = vm.tc.firstDayOfWeek
    DisposableEffect(first) { onDispose { drag.days.clear() } }
    SteadyCard {
        Row { (0L..6L).forEach { Text(start.plus(it).getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = look.textDim) }
            Icon(SteadyIcons.get("timer"), "Training time each week", Modifier.width(36.dp).height(14.dp), tint = look.textDim) }
        val lead = ((first.dayOfWeek.value - start.value) + 7) % 7
        (List<CalendarDay?>(lead) { null } + days).chunked(7).forEach { week -> Row(verticalAlignment = Alignment.CenterVertically) {
            (0 until 7).forEach { i -> val d = week.getOrNull(i)
                if (d == null) Spacer(Modifier.weight(1f)) else {
                    val on = d.date == selected; val over = drag.target == d.date; val enabled = d.date <= horizon
                    Column(Modifier.weight(1f).onGloballyPositioned { drag.days[d.date] = it.boundsInRoot() }.clip(RoundedCornerShape(10.dp)).background(if (over) look.accent.copy(alpha = .3f) else if (on) look.accent.copy(alpha = .14f) else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable(enabled) { select(d.date) }.semantics(mergeDescendants = true) { this.selected = on
                            contentDescription = d.date.format(DateTimeFormatter.ofPattern("EEEE, MMM d")) + (d.fraction?.let { ", ${(it * 100).toInt()} percent of goals" } ?: "") + if (d.marks.isEmpty()) "" else ", ${d.marks.size} workout${if (d.marks.size == 1) "" else "s"}" }
                        .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(34.dp).dayRing(d.fraction), contentAlignment = Alignment.Center) {
                            Text("${d.date.dayOfMonth}", fontWeight = if (d.date == today) FontWeight.Bold else FontWeight.Normal, color = if (d.date == today) look.accent else if (!enabled) look.textDim else look.primary) }
                        Row(Modifier.height(8.dp).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) { d.marks.take(4).forEach { m -> Box(Modifier.size(5.dp).then(if (m.done) Modifier.background(m.category.tint, CircleShape) else Modifier.border(1.dp, m.category.tint, CircleShape))) } }
                    }
                }
            }
            val total = TrainingTotals(week.filterNotNull(), today).minutes
            Text(if (total == 0) "" else if (total < 60) "${total}m" else "%d:%02d".format(total / 60, total % 60), Modifier.width(36.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = look.textDim)
        } }
    }
}

@Composable
private fun WeekDay(d: CalendarDay, today: LocalDate, drag: SessionDrag, a: DayActions, openDay: () -> Unit) {
    val look = LocalSteady.current
    DisposableEffect(d.date) { onDispose { drag.days.remove(d.date) } }
    Row(Modifier.fillMaxWidth().onGloballyPositioned { drag.days[d.date] = it.boundsInRoot() }.panel().background(if (drag.target == d.date) look.accent.copy(alpha = .25f) else androidx.compose.ui.graphics.Color.Transparent).padding(start = 10.dp, top = 8.dp, bottom = 8.dp)) {
        Column(Modifier.width(46.dp).clickable(onClickLabel = "Open the day", onClick = openDay), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelSmall, color = if (d.date == today) look.accent else look.textDim)
            Box(Modifier.size(34.dp).dayRing(d.fraction), contentAlignment = Alignment.Center) { Text("${d.date.dayOfMonth}", fontWeight = FontWeight.SemiBold, color = if (d.date == today) look.accent else look.primary) }
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            d.sessions.forEach { SessionLine(it, d.date, drag, a) }
            d.extras.forEach { ExtraLine(it, null, openDay) }
            if (d.sessions.isEmpty() && d.extras.isEmpty()) Dim(if (d.isRest) "Rest day" else "Nothing planned", Modifier.padding(vertical = 14.dp))
        }
        AddMenu(d.date, today, a)
    }
}

@Composable
private fun SessionLine(s: TrainingSession, date: LocalDate, drag: SessionDrag, a: DayActions) {
    val look = LocalSteady.current; val haptic = LocalHapticFeedback.current; var menu by remember { mutableStateOf(false) }; var here by remember { mutableStateOf(Offset.Zero) }
    Row(Modifier.fillMaxWidth().onGloballyPositioned { here = it.positionInRoot() }.clickable(onClickLabel = "Open") { a.open(s, date) }
        .then(if (!a.canMove(s)) Modifier else Modifier.pointerInput(s.id, date) {
            fun over(p: Offset): LocalDate? { val root = here + p; return drag.days.entries.firstOrNull { it.value.contains(root) }?.key?.takeIf { it >= drag.today && it != date } }
            detectDragGesturesAfterLongPress(onDragStart = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); drag.at = here + it - (drag.area?.positionInRoot() ?: Offset.Zero); drag.session = s; drag.from = date },
                onDragEnd = { val to = drag.target; drag.end(); if (to != null) a.drop(s, date, to) }, onDragCancel = { drag.end() }) { change, _ ->
                change.consume(); drag.at = here + change.position - (drag.area?.positionInRoot() ?: Offset.Zero); val t = over(change.position); if (t != drag.target) { drag.target = t; if (t != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
        }).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).then(if (s.completed) Modifier.background(s.category.tint, CircleShape) else Modifier.border(1.5.dp, s.category.tint, CircleShape))); Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) { Text(s.name, maxLines = 1); Dim("${s.minutes} min · ${ClockText.format(s.startMinutes)}" + if (s.completed) " · done" else "") }
        Box { IconButton(onClick = { menu = true }, Modifier.size(32.dp)) { Icon(Icons.Default.MoreVert, "${s.name} options", tint = look.textDim) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Open") }, onClick = { menu = false; a.open(s, date) })
                if (a.canMove(s)) DropdownMenuItem({ Text("Move to another day") }, onClick = { menu = false; a.move(s, date) })
                if (!s.completed) DropdownMenuItem({ Text("Skip it") }, onClick = { menu = false; a.skip(s, date) })
            } }
    }
}

@Composable
private fun ExtraLine(w: WorkoutLog, vm: AppViewModel?, open: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(9.dp).background(w.category.tint, CircleShape)); Spacer(Modifier.width(9.dp)); Column { Text(w.name, maxLines = 1); Dim("${w.minutes} min · done") }
}

/** Put a session on a day, or on that weekday every week. */
@Composable
fun AddSessionScreen(vm: AppViewModel, g: SteadyGraph, date: LocalDate, close: () -> Unit) {
    val plan = g.plan!!; val past = date < vm.today; val weekday = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
    var name by rememberSaveable { mutableStateOf("") }; var minutes by rememberSaveable { mutableIntStateOf(45) }; var at by rememberSaveable { mutableIntStateOf(7 * 60) }
    var cat by rememberSaveable { mutableStateOf(WorkoutCategory.STRENGTH) }; var hard by rememberSaveable { mutableStateOf(WorkoutIntensity.MODERATE) }; var weekly by rememberSaveable { mutableStateOf(past) }
    val built = plan.presets.filter { !it.isRestDay }.sortedBy { it.name.lowercase() }
    SkyScaffold(topBar = { BackTopBar("Add a workout", close) }) { pad -> LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { SteadyCard {
            Dim(date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")))
            if (built.isNotEmpty()) { Text("Your workouts"); ChoiceChips(built, built.firstOrNull { it.name == name }, { it.name }) { p -> name = p.name; minutes = p.defaultMinutes; cat = p.category } }
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            ChoiceChips(WorkoutCategory.entries, cat, { it.label }) { cat = it }
        } }
        item { SteadyCard {
            Stepper("Start", ClockText.format(at), { at = maxOf(0, at - 15) }, { at = minOf(23 * 60 + 45, at + 15) })
            Stepper("Length", "$minutes min", { minutes = maxOf(5, minutes - 5) }, { minutes = minOf(600, minutes + 5) })
            IntensityRows(hard) { hard = it }
        } }
        item { SteadyCard { if (past) Dim("Repeats every $weekday from now on.") else LabeledSwitch("Every $weekday", weekly, { weekly = it }) } }
        item { PrimaryButton("Add", enabled = name.isNotBlank()) {
            val n = name.trim(); val before = TrainingRestore(plan, listOf(date))
            vm.mutatePlan { p, _ -> p.addSession(n, minutes, at / 60, at % 60, cat, hard, date, weekly, vm.tc) }
            vm.undo.add(UndoCenter.Kind.PLAN, name = "Added $n") { gr -> gr.plan?.let(before::restore) }; close()
        } }
    } }
}
