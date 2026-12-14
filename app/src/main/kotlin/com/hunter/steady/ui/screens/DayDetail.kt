package com.hunter.steady.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.zIndex
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.Tints
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private const val DAY_PAGES = 7301 // ±10 years around the day the screen was opened
private const val DAY_ANCHOR = DAY_PAGES / 2

/**
 * Port of 75/Views/Day/DayDetailView.swift — every journal field for one date, now swipeable day to day
 * (MyFitnessPal-style): a week strip on top with a check on every day that has food logged; swipe left/right or
 * tap a day to move. State is saveable, so coming back from Add food / Edit food lands on the same day.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayDetailScreen(vm: AppViewModel, g: SteadyGraph, date: LocalDate, open: (Overlay) -> Unit, close: () -> Unit) {
    val plan = g.plan!!
    val today = vm.today
    val anchor = rememberSaveable { date } // page DAY_ANCHOR is the date this screen was opened on
    fun dateOf(page: Int): LocalDate = anchor.plusDays((page - DAY_ANCHOR).toLong())
    fun pageOf(d: LocalDate): Int = (DAY_ANCHOR + java.time.temporal.ChronoUnit.DAYS.between(anchor, d)).toInt().coerceIn(0, DAY_PAGES - 1)
    val pager = rememberPagerState(initialPage = DAY_ANCHOR) { DAY_PAGES }
    val scope = rememberCoroutineScope()
    val selected = dateOf(pager.currentPage)
    fun go(d: LocalDate) { scope.launch { val target = pageOf(d); if (kotlin.math.abs(target - pager.currentPage) > 7) pager.scrollToPage(target) else pager.animateScrollToPage(target) } }
    var editing by remember { mutableStateOf<Pair<LocalDate, FoodLog>?>(null) }
    var picking by remember { mutableStateOf(false) }

    val e = editing
    if (e != null) { FoodEditor(vm, e.first, e.second) { editing = null }; return }
    val title = when (selected) {
        today -> "Today"; today.minusDays(1) -> "Yesterday"; today.plusDays(1) -> "Tomorrow"
        else -> selected.format(DateTimeFormatter.ofPattern(if (selected.year == today.year) "EEE, MMM d" else "EEE, MMM d, yyyy"))
    }
    Scaffold(topBar = { BackTopBar(title, close) {
        if (selected != today) TextButton(onClick = { go(today) }) { Text("Today") }
        IconButton(onClick = { picking = true }) { Icon(Icons.Default.CalendarMonth, "Pick a date") }
    } }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            WeekStrip(plan, selected, today, vm.tc.firstDayOfWeek) { go(it) }
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page -> DayPage(vm, g, dateOf(page), open) { f -> editing = dateOf(page) to f } }
        }
    }
    if (picking) {
        val zoneUtc = java.time.ZoneOffset.UTC
        val state = rememberDatePickerState(initialSelectedDateMillis = selected.atStartOfDay(zoneUtc).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { picking = false }, confirmButton = { TextButton(onClick = {
            state.selectedDateMillis?.let { go(java.time.Instant.ofEpochMilli(it).atZone(zoneUtc).toLocalDate()) }; picking = false
        }) { Text("Go") } }, dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } }) { DatePicker(state) }
    }
}

/** S M T W T F S for the selected day's week; ✓ = food logged that day, dot = today, ring = the day you're on. */
@Composable
private fun WeekStrip(plan: Plan, selected: LocalDate, today: LocalDate, firstDay: java.time.DayOfWeek, onPick: (LocalDate) -> Unit) {
    val start = selected.with(java.time.temporal.TemporalAdjusters.previousOrSame(firstDay))
    val accent = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        (0L until 7L).forEach { i ->
            val d = start.plusDays(i)
            val log = plan.dayLog(d)
            val logged = log != null && (log.foods.isNotEmpty() || log.caloriesEaten > 0)
            val isSel = d == selected
            val label = d.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, java.util.Locale.getDefault())
            Column(Modifier.weight(1f).clickable { onPick(d) }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(5.dp).background(if (d == today) accent else Color.Transparent, CircleShape))
                Spacer(Modifier.height(2.dp))
                Text(label, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                    color = if (isSel) accent else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                val ring = if (isSel) accent else MaterialTheme.colorScheme.outline
                Box(Modifier.size(34.dp).border(if (isSel) 2.dp else 1.dp, ring, CircleShape)
                    .background(if (logged) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f) else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (logged) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(20.dp))
                    else Text("${d.dayOfMonth}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(2.dp))
                Text(if (logged) "${log!!.totalCalories}" else " ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/** One day's journal (food by meal, water, weight, supplements, workouts, notes, photos). */
@Composable
private fun DayPage(vm: AppViewModel, g: SteadyGraph, date: LocalDate, open: (Overlay) -> Unit, onEdit: (FoodLog) -> Unit) {
    val plan = g.plan!!
    val day = plan.dayLog(date) ?: DayLog(date = date)
    val t = vm.targets(g, date) ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val units = remember { UnitMemory(ctx) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    // Multi-select delete: long-press checks a food, then taps check/uncheck more (any meal), then delete just those.
    val selected = remember(date) { mutableStateListOf<String>() }
    val selecting = selected.isNotEmpty()
    var confirmDelete by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = selecting) { selected.clear() }
    fun toggle(f: FoodLog) { if (f.id in selected) selected.remove(f.id) else selected.add(f.id) }
    /** Select every food in a meal, or clear them all when they're already all selected. */
    fun toggleAll(foods: List<FoodLog>) {
        if (foods.all { it.id in selected }) selected.removeAll(foods.map { it.id }.toSet())
        else foods.forEach { if (it.id !in selected) selected.add(it.id) }
    }
    var transfer by remember { mutableStateOf<Boolean?>(null) } // true = copy, false = move
    transfer?.let { copy ->
        val picked = day.foods.filter { it.id in selected }
        TransferDialog(copy, picked, date, vm.today, onDismiss = { transfer = null }) { toDate, meal ->
            val ids = selected.toSet()
            vm.mutatePlan { p, _ -> p.transferFoods(date, ids, toDate, meal, copy, vm.tc) }
            val where = meal.label + if (toDate != date) " on " + toDate.format(DateTimeFormatter.ofPattern("EEE, MMM d")) else ""
            vm.messages.post("${if (copy) "Copied" else "Moved"} ${ids.size} to $where")
            selected.clear(); transfer = null
        }
    }
    var savingMeal by remember { mutableStateOf(false) }
    if (savingMeal) {
        // Only the checked foods, in the order they were eaten; files under their meal when they all share one.
        val picked = day.foods.filter { it.id in selected }.sortedBy { it.occurredAt }
        val meals = picked.map { it.meal }.distinct()
        SaveMealDialog(vm, g, picked, meals.singleOrNull()) { saved -> savingMeal = false; if (saved) selected.clear() }
    }
    if (confirmDelete) {
        val picked = day.foods.filter { it.id in selected }
        AlertDialog(onDismissRequest = { confirmDelete = false },
            title = { Text(if (picked.size == 1) "Delete ${picked.first().name}?" else "Delete ${picked.size} foods?") },
            text = { Text(picked.joinToString("\n") { "• ${it.name} — ${it.calories} cal" } + "\n\n${picked.sumOf { it.calories }} cal total") },
            confirmButton = { TextButton(onClick = {
                val ids = selected.toSet()
                vm.mutatePlan { p, _ -> p.dayLog(date)?.let { d -> ids.forEach { id -> d.removeFood(id) } } }
                selected.clear(); confirmDelete = false
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
    }
    Box(Modifier.fillMaxSize()) {
        if (selecting) Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().zIndex(1f), tonalElevation = 6.dp, shadowElevation = 8.dp) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                val picked = day.foods.filter { it.id in selected }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${picked.size} selected · ${picked.sumOf { it.calories }} cal", fontWeight = FontWeight.Bold)
                        Dim("Tap foods, or a meal name for all of it")
                    }
                    TextButton(onClick = { selected.clear() }) { Text("Cancel") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    @Composable fun RowScope.Action(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, danger: Boolean = false, onClick: () -> Unit) {
                        val pad = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                        val body: @Composable RowScope.() -> Unit = { Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, null, Modifier.size(20.dp)); Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) } }
                        if (danger) Button(onClick, Modifier.weight(1f), contentPadding = pad,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error), content = body)
                        else OutlinedButton(onClick, Modifier.weight(1f), contentPadding = pad, content = body)
                    }
                    Action("Move", Icons.Default.DriveFileMove) { transfer = false }
                    Action("Copy", Icons.Default.ContentCopy) { transfer = true }
                    Action("Save meal", Icons.Default.BookmarkAdd) { savingMeal = true }
                    Action("Delete", Icons.Default.Delete, danger = true) { confirmDelete = true }
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = if (selecting) 150.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                // Tap anywhere on the summary to open the full day breakdown (like a meal card's macros); tap again to fold it.
                var open by rememberSaveable(date.toString()) { mutableStateOf(false) }
                SteadyCard(onClick = { open = !open }) {
                    Row { StatTile("Calories", "${day.totalCalories}", Modifier.weight(1f), Tints.food, "of ${t.calories}"); Spacer(Modifier.width(8.dp))
                        StatTile("Protein", "${day.totalProtein} g", Modifier.weight(1f), Tints.workout, "of ${t.proteinGrams} g") }
                    val f = day.totalFacts
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dim("${fmt(f.carbsGrams, 0)} g carbs · ${fmt(f.fatGrams, 0)} g fat · ${fmt(f.fiberGrams, 0)} g fiber", Modifier.weight(1f))
                        val turn by animateFloatAsState(if (open) 180f else 0f, label = "summaryChevron")
                        Icon(Icons.Default.ExpandMore, if (open) "Hide nutrition details" else "Show nutrition details", Modifier.size(20.dp).rotate(turn),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { DayBreakdown(day, t) }
                    if (day.caloriesEaten > 0 || day.proteinGrams > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                        Dim("Quick-added: ${day.caloriesEaten} cal · ${day.proteinGrams} g", Modifier.weight(1f))
                        TextButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).apply { caloriesEaten = 0; proteinGrams = 0 } } }) { Text("Clear") }
                    }
                }
            }
            item {
                SectionHeader("Food", Icons.Default.Restaurant, Tints.food, trailing = { TextButton(onClick = { open(Overlay.AddFood(date)) }) { Text("Add") } })
            }
            // Every meal in your meal schedule gets a card (even when empty), plus any other meal with food.
            // Tapping a card opens Add food for that meal on this day.
            val scheduled = plan.activeMealSlots.map { it.meal }.toSet()
            (Meal.entries.map { it as Meal? } + listOf(null)).forEach { m ->
                val foods = day.foods(m)
                if (foods.isNotEmpty() || (m != null && m in scheduled)) item {
                    var macrosOpen by rememberSaveable(m?.raw ?: "other") { mutableStateOf(false) }
                    SteadyCard(tint = Tints.meal(m), onClick = { if (!selecting) open(Overlay.AddFood(date, m)) }) {
                        // The whole header (name → calories) is the tap target: add to this meal, or — while selecting —
                        // select every food in it (tap again to clear them).
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !selecting || foods.isNotEmpty()) {
                                if (selecting) toggleAll(foods) else open(Overlay.AddFood(date, m)) },
                            verticalAlignment = Alignment.CenterVertically) {
                            if (selecting && foods.isNotEmpty()) {
                                val n = foods.count { it.id in selected }
                                TriStateCheckbox(when (n) { 0 -> androidx.compose.ui.state.ToggleableState.Off; foods.size -> androidx.compose.ui.state.ToggleableState.On
                                    else -> androidx.compose.ui.state.ToggleableState.Indeterminate }, onClick = { toggleAll(foods) }, modifier = Modifier.size(32.dp))
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(m?.label ?: "Other", fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(6.dp))
                            if (!selecting) Icon(Icons.Default.AddCircleOutline, "Add food to ${m?.label ?: "this meal"}", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.weight(1f))
                            if (foods.isEmpty()) { Dim("Tap to add"); return@Row }
                            // Calories are their own tap target: expand/collapse this meal's macros in place.
                            Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable { macrosOpen = !macrosOpen }.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Dim("${day.calories(m)} cal")
                                val turn by animateFloatAsState(if (macrosOpen) 180f else 0f, label = "chevron")
                                Icon(Icons.Default.ExpandMore, if (macrosOpen) "Hide macros" else "Show macros", Modifier.size(18.dp).rotate(turn),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            var menu by remember { mutableStateOf(false) }
                            var naming by remember { mutableStateOf(false) }
                            if (naming) SaveMealDialog(vm, g, foods, m) { naming = false }
                            Box { IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Meal options") }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem({ Text("Save as meal") }, onClick = { menu = false; naming = true })
                                    listOf(-60, -30, 30, 60).forEach { delta -> DropdownMenuItem({ Text("Move meal ${if (delta > 0) "+" else ""}$delta min") }, onClick = { menu = false
                                        val start = foods.first().minutesOfDay(vm.tc.zone) + delta
                                        vm.mutatePlan { p, _ -> p.ensureDay(date).setMealTime(m, start.coerceIn(0, 1439), vm.tc) } }) }
                                    DropdownMenuItem({ Text("Delete meal") }, onClick = { menu = false; vm.mutatePlan { p, _ -> p.ensureDay(date).removeMeal(m) } })
                                }
                            }
                        }
                        AnimatedVisibility(macrosOpen && foods.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            MealMacros(foods)
                        }
                        foods.forEach { f ->
                            // Tap = edit; long-press = delete (with confirm).
                            Row(Modifier.fillMaxWidth().combinedClickable(
                                    onClick = { if (selecting) toggle(f) else onEdit(f) },
                                    onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); toggle(f) })
                                .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (selecting) Checkbox(checked = f.id in selected, onCheckedChange = { toggle(f) }, modifier = Modifier.size(32.dp))
                                else Box(Modifier.size(8.dp)) { Surface(color = Tints.density(f.density), shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxSize()) {} }
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(f.name)
                                    // Amount eaten first (in the unit you log it in), then calories and protein — "20 g" alone read as the portion.
                                    val amount = amountText(f, units)
                                    Dim((amount?.let { "$it · " } ?: "") + "${f.calories} cal · ${f.proteinGrams} g protein · ${f.minutesOfDay(vm.tc.zone).let(ClockText::format)}${if (f.timeWasAdjusted) " (adjusted)" else ""}" +
                                        (if (f.source == "ai") " · AI estimate" else "") + (if (f.partialNutrition) " · partial nutrition" else ""))
                                }
                                if (f.favorite) Icon(Icons.Default.Star, "Favorite", tint = Tints.warn, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
            item { WaterAndDrinks(vm, plan, day, date, t) }
            item { WeightRow(vm, day, date) }
            item { SupplementsRow(vm, plan, day, date) }
            item { WorkoutsRow(vm, g, day, date, open) }
            item { NotesRow(vm, day, date) }
            item {
                SteadyCard(onClick = { open(Overlay.Photos) }) { Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PhotoCamera, null, tint = Tints.photo); Spacer(Modifier.width(8.dp))
                    Text("Progress photos (${day.photos.size} this day)", Modifier.weight(1f)); Icon(Icons.Default.Lock, "Private")
                } }
            }
        }
    }
}

@Composable
private fun WaterAndDrinks(vm: AppViewModel, plan: Plan, day: DayLog, date: LocalDate, t: DailyTargets) {
    SteadyCard(tint = Tints.water) {
        SectionHeader("Water", Icons.Default.WaterDrop, Tints.water)
        Stepper("${day.waterOunces} / ${t.waterOunces} oz", "", { vm.mutatePlan { p, _ -> val d = p.ensureDay(date); d.waterOunces = maxOf(0, d.waterOunces - p.waterStepOunces) } },
            { vm.mutatePlan { p, _ -> p.ensureDay(date).waterOunces += p.waterStepOunces } })
        Bar(day.waterOunces.toDouble() / maxOf(1, t.waterOunces), Tints.water)
        Stepper("Alcohol: ${fmt(day.standardDrinks)} drinks (${day.alcoholCalories} cal)", "", { vm.mutatePlan { p, _ -> val d = p.ensureDay(date); d.standardDrinks = maxOf(0.0, d.standardDrinks - 0.5) } },
            { vm.mutatePlan { p, _ -> p.ensureDay(date).standardDrinks += 0.5 } })
        Dim("1 standard drink = 14 g alcohol: 12 oz beer, 5 oz wine or 1.5 oz spirits. Its calories count toward the day.")
    }
}

@Composable
private fun WeightRow(vm: AppViewModel, day: DayLog, date: LocalDate) {
    var w by remember(day.weight) { mutableStateOf(day.weight) }
    SteadyCard(tint = Tints.weight) {
        SectionHeader("Weight", Icons.Default.MonitorWeight, Tints.weight)
        Row(verticalAlignment = Alignment.CenterVertically) {
            NumberField("Weight", w, { w = it }, Modifier.weight(1f), suffix = "lb")
            TextButton(onClick = { val v = w; vm.mutatePlan { p, _ -> p.ensureDay(date).weight = v?.takeIf { it in 50.0..800.0 } } }) { Text("Save") }
        }
    }
}

@Composable
private fun SupplementsRow(vm: AppViewModel, plan: Plan, day: DayLog, date: LocalDate) {
    val due = plan.supplementsDue(date)
    if (plan.supplements.isEmpty()) return
    SteadyCard(tint = Tints.supplement) {
        SectionHeader("Supplements", Icons.Default.Medication, Tints.supplement)
        if (due.isEmpty()) Dim("Nothing due today.")
        due.forEach { name ->
            LabeledSwitch(name, name in day.takenSupplements, { on -> vm.mutatePlan { p, _ -> val d = p.ensureDay(date)
                if (on) { if (name !in d.takenSupplements) d.takenSupplements.add(name) } else d.takenSupplements.remove(name) } })
        }
    }
}

@Composable
private fun WorkoutsRow(vm: AppViewModel, g: SteadyGraph, day: DayLog, date: LocalDate, open: (Overlay) -> Unit) {
    val plan = g.plan!!
    SteadyCard(tint = Tints.workout) {
        SectionHeader("Workouts", Icons.Default.FitnessCenter, Tints.workout, trailing = { TextButton(onClick = { open(Overlay.LogWorkout(date)) }) { Text("Log") } })
        plan.allSessions(date, vm.tc.zone).filter { !it.completed }.forEach { s ->
            val skipped = day.isWorkoutSkipped(s.skipKey)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(s.name + if (skipped) " — skipped" else ""); Dim(s.subtitle(ClockText.format(s.startMinutes))) }
                TextButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).setWorkoutSkipped(s.skipKey, !skipped) } }) { Text(if (skipped) "Unskip" else "Skip") }
                TextButton(enabled = !skipped, onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).setCheckedOff(s, true, vm.tc.now()) } }) { Text("Done") }
            }
        }
        day.workouts.forEach { w ->
            Row(Modifier.fillMaxWidth().clickable { open(Overlay.LogWorkout(date, w.id)) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(w.name, fontWeight = FontWeight.SemiBold)
                    Dim("${w.minutes} min · ${w.category.label} · ${w.intensity.label} · ${ClockText.format(w.minutesOfDay(vm.tc.zone))}" + (if (w.healthKitID != null) " · from Health Connect" else "") + (if (w.sets.isNotEmpty()) " · ${w.sets.size} sets" else ""))
                }
                if (w.scheduledKey != null) TextButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).workouts.removeAll { it.id == w.id } } }) { Text("Uncheck") }
            }
        }
        if (day.workouts.isEmpty() && plan.allSessions(date, vm.tc.zone).isEmpty()) Dim("Nothing logged.")
    }
}

@Composable
private fun NotesRow(vm: AppViewModel, day: DayLog, date: LocalDate) {
    var text by remember(day.notes) { mutableStateOf(day.notes ?: "") }
    SteadyCard {
        SectionHeader("Notes", Icons.Default.EditNote)
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 2)
        if (text != (day.notes ?: "")) TextButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).notes = text.ifBlank { null } } }) { Text("Save note") }
    }
}

/**
 * Edit a logged food in place. The top of the screen is HOW MUCH YOU ATE, in the unit you logged it in (⅓ cup, 8 oz,
 * 1 tortilla…), and changing it scales calories, protein and every nutrient with it. Below that, the nutrition for that
 * amount can still be corrected by hand. Also: name, meal, eaten time, favorite, delete.
 */
@Composable
fun FoodEditor(vm: AppViewModel, date: LocalDate, food: FoodLog, close: () -> Unit) {
    var name by remember { mutableStateOf(food.name) }
    var meal by remember { mutableStateOf(food.meal) }
    var cal by remember { mutableStateOf<Double?>(food.calories.toDouble()) }
    var protein by remember { mutableStateOf<Double?>(food.proteinGrams.toDouble()) }
    var facts by remember { mutableStateOf(food.facts.copy()) }
    var grams by remember { mutableStateOf(food.grams) }
    var minutes by remember { mutableIntStateOf(food.minutesOfDay(vm.tc.zone)) }
    var timeChanged by remember { mutableStateOf(false) }
    var favorite by remember { mutableStateOf(food.favorite) }

    // Units on offer: the one it was logged in, plus grams and ounces whenever the entry has a weight.
    val hasWeight = (food.grams ?: 0.0) > 0
    val ounce = Portions.LoggedUnit(PortionUnit.OUNCE.short, Portions.GRAMS_PER_OUNCE)
    val logged = food.portionUnit?.let { l -> food.portionUnitGrams?.takeIf { it > 0 }?.let { Portions.LoggedUnit(l, it) } }
    val units: List<Portions.LoggedUnit?> = buildList { if (logged != null && logged.label != ounce.label) add(logged); add(null); add(ounce) }
    var unit by remember { mutableStateOf(if (logged?.label == ounce.label) ounce else logged) } // null = grams
    fun gramsPer(u: Portions.LoggedUnit?) = u?.grams ?: 1.0
    // Entries without a weight (quick estimates, serving-only foods) are edited as a multiple of what was logged.
    var servingsBasis by remember { mutableStateOf(1.0) }
    var amount by remember { mutableStateOf<Double?>(if (hasWeight) food.grams!! / gramsPer(unit) else 1.0) }

    fun scale(f: Double) { cal = cal?.let { it * f }; protein = protein?.let { it * f }; facts = facts.scaled(f) }
    fun changeAmount(a: Double?) {
        amount = a
        if (a == null || a <= 0) return // half-typed or cleared: keep the last good numbers
        if (hasWeight) { val old = grams ?: return; val new = a * gramsPer(unit); if (old > 0) scale(new / old); grams = new }
        else { scale(a / servingsBasis); servingsBasis = a }
    }

    Scaffold(topBar = { BackTopBar("Edit food", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }) }
            item { ChoiceChips(Meal.entries, meal, { it.label }) { meal = it } }
            item {
                SectionHeader("How much you ate", Icons.Default.Scale)
                if (hasWeight) {
                    ChoiceChips(units, unit, { it?.label ?: PortionUnit.GRAM.short }) { u ->
                        if (u != unit) { unit = u; amount = (grams ?: 0.0) / gramsPer(u) }
                    }
                    NumberField("Amount", amount, ::changeAmount, suffix = unit?.label ?: PortionUnit.GRAM.short)
                    ChoiceChips(Portions.quickAmounts(unit?.label ?: PortionUnit.GRAM.short), amount, { fmtAmount(it) }) { changeAmount(it) }
                    if (unit != null) Dim("= ${fmt(grams ?: 0.0, 0)} g")
                } else {
                    NumberField("Servings (1 = as logged)", amount, ::changeAmount)
                    ChoiceChips(listOf(0.5, 1.0, 1.5, 2.0, 3.0), amount, { "${fmtAmount(it)}×" }) { changeAmount(it) }
                }
            }
            item {
                SectionHeader("Nutrition for this amount", Icons.Default.Restaurant)
                Dim("Follows the amount above. Edit a number only to correct it.")
            }
            item { NumberField("Calories", cal, { cal = it }, decimals = false) }
            item { NumberField("Protein", protein, { protein = it }, suffix = "g") }
            item { NumberField("Carbs", facts.carbsGrams, { facts = facts.copy(carbsGrams = it ?: 0.0) }, suffix = "g") }
            item { NumberField("Fat", facts.fatGrams, { facts = facts.copy(fatGrams = it ?: 0.0) }, suffix = "g") }
            item { NumberField("Saturated fat", facts.saturatedFatGrams, { facts = facts.copy(saturatedFatGrams = it ?: 0.0) }, suffix = "g") }
            item { NumberField("Fiber", facts.fiberGrams, { facts = facts.copy(fiberGrams = it ?: 0.0) }, suffix = "g") }
            item { NumberField("Sugar", facts.sugarGrams, { facts = facts.copy(sugarGrams = it ?: 0.0) }, suffix = "g") }
            item { NumberField("Added sugar", facts.addedSugarGrams, { facts = facts.copy(addedSugarGrams = it ?: 0.0) }, suffix = "g") }
            item { NumberField("Sodium", facts.sodiumMg, { facts = facts.copy(sodiumMg = it ?: 0.0) }, suffix = "mg") }
            item { NumberField("Cholesterol", facts.cholesterolMg, { facts = facts.copy(cholesterolMg = it ?: 0.0) }, suffix = "mg") }
            item { NumberField("Potassium", facts.potassiumMg, { facts = facts.copy(potassiumMg = it ?: 0.0) }, suffix = "mg") }
            item { NumberField("Calcium", facts.calciumMg, { facts = facts.copy(calciumMg = it ?: 0.0) }, suffix = "mg") }
            item { NumberField("Iron", facts.ironMg, { facts = facts.copy(ironMg = it ?: 0.0) }, suffix = "mg") }
            item {
                Stepper("Eaten at ${ClockText.format(minutes)}", "", { minutes = (minutes - 15).coerceAtLeast(0); timeChanged = true }, { minutes = (minutes + 15).coerceAtMost(1439); timeChanged = true })
                if (food.timeWasAdjusted) TextButton(onClick = { vm.mutatePlan { p, _ -> p.dayLog(date)?.foods?.firstOrNull { it.id == food.id }?.eatenAt = null }; close() }) { Text("Clear time correction") }
            }
            item { LabeledSwitch("Favorite (Quick Log)", favorite, { favorite = it }) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.mutatePlan { p, _ -> p.dayLog(date)?.removeFood(food.id) }; close() }, Modifier.weight(1f)) { Text("Delete") }
                    Button(onClick = {
                        vm.mutatePlan { p, _ ->
                            val f = p.dayLog(date)?.foods?.firstOrNull { it.id == food.id } ?: return@mutatePlan
                            f.name = name.trim().ifEmpty { f.name }; f.meal = meal; f.calories = (cal ?: 0.0).roundToIntSwift(); f.proteinGrams = (protein ?: 0.0).roundToIntSwift()
                            f.grams = grams; f.facts = facts
                            if (hasWeight) { f.portionUnit = unit?.label; f.portionUnitGrams = unit?.grams }; f.favorite = favorite; f.density = FoodDensity.of(f.calories, f.grams)?.raw ?: f.density
                            if (timeChanged) f.setEatenTime(minutes, date, vm.tc)
                        }; close()
                    }, Modifier.weight(1f)) { Text("Save") }
                }
            }
        }
    }
}

/** "⅓ cup", "8 oz", "2 tortillas" in the unit it was logged in, else "100 g"; null when the entry has no weight (e.g. a quick estimate). */
private fun amountText(f: FoodLog, units: UnitMemory): String? {
    val g = f.grams?.takeIf { it > 0 } ?: return null
    val unit = f.portionUnit
    f.portionAmount?.let { a -> if (unit != null) return unitText(a, unit) }
    // Logged before units were stored: ounces if that's how you log this food, else grams.
    return if (units.get(f.name) == PortionUnit.OUNCE) "${fmt(g / Portions.GRAMS_PER_OUNCE, 1)} oz" else "${fmt(Math.round(g).toDouble(), 0)} g"
}

/** "½ cup", "1½ cups", "2 tortillas", "8 oz" — plural for countable words, never for abbreviations. */
fun unitText(amount: Double, label: String): String {
    val plural = amount > 1.01 && label !in setOf("g", "oz", "ml", "tbsp", "tsp") && !label.endsWith("s") && ' ' !in label
    return "${fmtAmount(amount)} $label${if (plural) "s" else ""}"
}

/** Pick where selected foods go: a meal (required) and a day (this one by default; ‹ › to change). */
@Composable
private fun TransferDialog(copy: Boolean, foods: List<FoodLog>, from: LocalDate, today: LocalDate, onDismiss: () -> Unit, onConfirm: (LocalDate, Meal) -> Unit) {
    var meal by remember { mutableStateOf<Meal?>(null) }
    var day by remember { mutableStateOf(from) }
    val onlyFrom = foods.map { it.meal }.distinct().singleOrNull()
    val sameSpot = !copy && day == from && meal != null && meal == onlyFrom
    val verb = if (copy) "Copy" else "Move"
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("$verb ${if (foods.size == 1) foods.first().name else "${foods.size} foods"}") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("To meal", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(Meal.entries, meal, { it.label }) { meal = it }
            val dayLabel = when (day) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; today.minusDays(1) -> "Yesterday"
                else -> day.format(DateTimeFormatter.ofPattern("EEE, MMM d")) }
            Stepper("Day", dayLabel, { day = day.minusDays(1) }, { day = day.plusDays(1) })
            Text(dayLabel + (if (day == from) " (same day)" else ""), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (sameSpot) Dim("They're already in ${meal!!.label}.")
        } },
        confirmButton = { TextButton(enabled = meal != null && !sameSpot, onClick = { onConfirm(day, meal!!) }) { Text(verb) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

/** A meal's macros: grams and share of the meal's calories, plus the minor nutrients in one line. */
@Composable
private fun MealMacros(foods: List<FoodLog>) {
    val f = NutritionFacts().also { n -> foods.forEach { n.add(it.facts) } }
    val protein = foods.sumOf { it.proteinGrams }.toDouble()
    val kcal = maxOf(1, foods.sumOf { it.calories }).toDouble()
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Triple("Protein", protein, 4.0), Triple("Carbs", f.carbsGrams, 4.0), Triple("Fat", f.fatGrams, 9.0)).forEach { (label, g, perG) ->
                val pct = (g * perG / kcal * 100).coerceIn(0.0, 100.0)
                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)).padding(10.dp)) {
                    Dim(label)
                    Text("${fmt(g, 0)} g", fontWeight = FontWeight.Bold)
                    LinearProgressIndicator(progress = { (pct / 100).toFloat() }, Modifier.fillMaxWidth().padding(vertical = 4.dp).height(4.dp))
                    Dim("${fmt(pct, 0)}% of cal")
                }
            }
        }
        Dim("${fmt(f.fiberGrams, 0)} g fiber · ${fmt(f.sugarGrams, 0)} g sugar · ${fmt(f.saturatedFatGrams, 0)} g sat fat · ${fmt(f.sodiumMg, 0)} mg sodium",
            Modifier.padding(top = 6.dp))
    }
}

/**
 * The whole day's nutrition, opened from the summary card: calories left, protein / carbs / fat against their targets
 * with each one's share of calories, then the minor nutrients with the daily limits/goals used in Stats.
 */
@Composable
private fun DayBreakdown(day: DayLog, t: DailyTargets) {
    val f = day.totalFacts
    val kcal = day.totalCalories
    val left = t.calories - kcal
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(if (left >= 0) "$left" else "${-left}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge,
                color = if (left >= 0) MaterialTheme.colorScheme.onSurface else Tints.danger)
            Spacer(Modifier.width(6.dp)); Dim(if (left >= 0) "cal left" else "cal over")
        }
        val parts = listOfNotNull("${t.calories} goal", "${day.foodCalories} food",
            day.alcoholCalories.takeIf { it > 0 }?.let { "$it alcohol" }, day.caloriesEaten.takeIf { it > 0 }?.let { "$it quick-added" })
        Dim(parts.joinToString(" · "))
        Spacer(Modifier.height(12.dp))
        val total = maxOf(1, kcal).toDouble()
        listOf(Triple("Protein", day.totalProtein.toDouble() to t.proteinGrams, 4.0 to Tints.workout),
            Triple("Carbs", f.carbsGrams to t.carbGrams, 4.0 to Tints.supplement),
            Triple("Fat", f.fatGrams to t.fatGrams, 9.0 to Tints.alcohol)).forEach { (label, amounts, k) ->
            val (grams, target) = amounts; val (perG, color) = k
            val pct = (grams * perG / total * 100).coerceIn(0.0, 100.0)
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${fmt(grams, 0)}" + (target?.let { " / $it" } ?: "") + " g", fontWeight = FontWeight.SemiBold)
                    Dim("  ${fmt(pct, 0)}% of cal")
                }
                val progress = if (target != null && target > 0) grams / target else pct / 100
                LinearProgressIndicator(progress = { progress.toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = if (target != null && grams > target * 1.1 && label != "Protein") Tints.warn else color, trackColor = color.copy(alpha = 0.15f))
            }
        }
        Spacer(Modifier.height(10.dp))
        val rows = listOf("Fiber" to "${fmt(f.fiberGrams, 0)} / 28 g", "Sugar" to "${fmt(f.sugarGrams, 0)} g",
            "Saturated fat" to "${fmt(f.saturatedFatGrams, 0)} g", "Trans fat" to "${fmt(f.transFatGrams, 1)} g",
            "Cholesterol" to "${fmt(f.cholesterolMg, 0)} mg", "Sodium" to "${fmt(f.sodiumMg, 0)} / 2300 mg",
            "Potassium" to "${fmt(f.potassiumMg, 0)} mg", "Calcium" to "${fmt(f.calciumMg, 0)} mg", "Iron" to "${fmt(f.ironMg, 1)} mg")
        rows.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                pair.forEach { (k, v) -> Row(Modifier.weight(1f)) { Dim(k, Modifier.weight(1f)); Text(v, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (day.foods.any { it.partialNutrition }) Dim("Some foods didn't list every nutrient, so these totals may run low.", Modifier.padding(top = 6.dp))
    }
}

/** Name and save [foods] as a reusable Saved meal (or point at the one that already has exactly these foods). */
@Composable
private fun SaveMealDialog(vm: AppViewModel, g: SteadyGraph, foods: List<FoodLog>, meal: Meal?, done: (saved: Boolean) -> Unit) {
    val dup = SavedMeals.duplicateOf(g, foods)
    if (dup != null) AlertDialog(onDismissRequest = { done(false) }, title = { Text("Already saved") },
        text = { Text("These foods are already saved as \"${dup.name}\". Log it from Add food → Saved meals.") },
        confirmButton = { TextButton(onClick = { done(false) }) { Text("OK") } })
    else NameDialog(title = "Save as meal", initial = SavedMeals.uniqueName(g, meal?.label ?: "Meal"), confirm = "Save",
        detail = foods.joinToString(", ") { it.name } + " · ${foods.sumOf { it.calories }} cal", onDismiss = { done(false) }) { name ->
        vm.mutate { graph ->
            if (SavedMeals.duplicateOf(graph, foods) != null) return@mutate
            val sm = SavedMeal(name = name, createdAt = vm.tc.now(), defaultMeal = meal); sm.ensureUID()
            foods.forEachIndexed { i, f -> sm.items.add(SavedMealItem.of(f, i)) }; graph.savedMeals.add(sm)
        }
        vm.messages.post("Saved \"$name\" to Saved meals")
        done(true)
    }
}
