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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.Tints
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Port of 75/Views/Day/DayDetailView.swift — every journal field for one date (today or a backfilled day). */
@Composable
fun DayDetailScreen(vm: AppViewModel, g: SteadyGraph, date: LocalDate, open: (Overlay) -> Unit, close: () -> Unit) {
    val plan = g.plan!!
    val day = plan.dayLog(date) ?: DayLog(date = date)
    val t = vm.targets(g, date) ?: return
    var editing by remember { mutableStateOf<FoodLog?>(null) }
    val title = if (date == vm.today) "Today" else date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
    val e = editing
    if (e != null) { FoodEditor(vm, date, e) { editing = null }; return }
    Scaffold(topBar = { BackTopBar(title, close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SteadyCard {
                    Row { StatTile("Calories", "${day.totalCalories}", Modifier.weight(1f), Tints.food, "of ${t.calories}"); Spacer(Modifier.width(8.dp))
                        StatTile("Protein", "${day.totalProtein} g", Modifier.weight(1f), Tints.workout, "of ${t.proteinGrams} g") }
                    val f = day.totalFacts
                    Dim("${fmt(f.carbsGrams, 0)} g carbs · ${fmt(f.fatGrams, 0)} g fat · ${fmt(f.fiberGrams, 0)} g fiber · ${fmt(f.sodiumMg, 0)} mg sodium")
                    if (day.caloriesEaten > 0 || day.proteinGrams > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                        Dim("Quick-added: ${day.caloriesEaten} cal · ${day.proteinGrams} g", Modifier.weight(1f))
                        TextButton(onClick = { vm.mutatePlan { p, _ -> p.ensureDay(date).apply { caloriesEaten = 0; proteinGrams = 0 } } }) { Text("Clear") }
                    }
                }
            }
            item {
                SectionHeader("Food", Icons.Default.Restaurant, Tints.food, trailing = { TextButton(onClick = { open(Overlay.AddFood(date)) }) { Text("Add") } })
            }
            (Meal.entries.map { it as Meal? } + listOf(null)).forEach { m ->
                val foods = day.foods(m)
                if (foods.isNotEmpty()) item {
                    SteadyCard(tint = Tints.meal(m)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m?.label ?: "Other", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Dim("${day.calories(m)} cal")
                            var menu by remember { mutableStateOf(false) }
                            var naming by remember { mutableStateOf(false) }
                            if (naming) {
                                val dup = SavedMeals.duplicateOf(g, foods)
                                if (dup != null) AlertDialog(onDismissRequest = { naming = false }, title = { Text("Already saved") },
                                    text = { Text("These foods are already saved as \"${dup.name}\". Log it from Add food → Saved meals.") },
                                    confirmButton = { TextButton(onClick = { naming = false }) { Text("OK") } })
                                else NameDialog(title = "Save as meal", initial = SavedMeals.uniqueName(g, m?.label ?: "Meal"), confirm = "Save",
                                    detail = foods.joinToString(", ") { it.name }, onDismiss = { naming = false }) { name ->
                                    naming = false
                                    vm.mutate { graph ->
                                        if (SavedMeals.duplicateOf(graph, foods) != null) return@mutate
                                        val sm = SavedMeal(name = name, createdAt = vm.tc.now(), defaultMeal = m); sm.ensureUID()
                                        foods.forEachIndexed { i, f -> sm.items.add(SavedMealItem.of(f, i)) }; graph.savedMeals.add(sm)
                                    }
                                    vm.messages.post("Saved \"$name\" to Saved meals")
                                }
                            }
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
                        foods.forEach { f ->
                            Row(Modifier.fillMaxWidth().clickable { editing = f }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp)) { Surface(color = Tints.density(f.density), shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxSize()) {} }
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(f.name)
                                    Dim("${f.calories} cal · ${f.proteinGrams} g · ${f.minutesOfDay(vm.tc.zone).let(ClockText::format)}${if (f.timeWasAdjusted) " (adjusted)" else ""}" +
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

/** Edit a logged food in place: name, meal, portion (scales every nutrient), nutrients, eaten time, favorite, delete. */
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
    Scaffold(topBar = { BackTopBar("Edit food", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }) }
            item { ChoiceChips(Meal.entries, meal, { it.label }) { meal = it } }
            item {
                Text("Portion"); Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0.5, 0.75, 1.25, 1.5, 2.0).forEach { f -> OutlinedButton(onClick = {
                        cal = cal?.let { it * f }; protein = protein?.let { it * f }; grams = grams?.let { it * f }; facts = facts.scaled(f)
                    }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("×${fmt(f, 2)}") } }
                }
            }
            item { NumberField("Calories", cal, { cal = it }, decimals = false) }
            item { NumberField("Protein", protein, { protein = it }, suffix = "g") }
            item { NumberField("Portion", grams, { grams = it }, suffix = "g") }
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
                            f.grams = grams; f.facts = facts; f.favorite = favorite; f.density = FoodDensity.of(f.calories, f.grams)?.raw ?: f.density
                            if (timeChanged) f.setEatenTime(minutes, date, vm.tc)
                        }; close()
                    }, Modifier.weight(1f)) { Text("Save") }
                }
            }
        }
    }
}
