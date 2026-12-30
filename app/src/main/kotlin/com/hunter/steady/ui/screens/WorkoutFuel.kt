package com.hunter.steady.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.SteadyIcons
import com.hunter.steady.ui.theme.Tints
import com.hunter.steady.ui.theme.readout
import java.time.LocalDate

/** "Add fuel", or what's been taken so far, under a session. */
@Composable
fun FuelButton(vm: AppViewModel, plan: Plan, day: DayLog?, session: TrainingSession, target: Int, date: LocalDate, open: () -> Unit) {
    val foods = day?.takeIf { it.workoutFuel.isNotEmpty() }?.fuel(session, plan.trainedSessions(date, vm.tc.zone), vm.tc).orEmpty()
    Row(Modifier.clickable(onClick = open).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(SteadyIcons.get("fuel"), null, Modifier.size(16.dp), tint = Tints.food); Spacer(Modifier.width(6.dp))
        Text(if (foods.isEmpty()) "Add fuel" else "${FuelTaken(foods).line(target)}. Add more", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = Tints.food)
    }
}

/** Logging what was taken during a workout: one tap for a gel, chews or a drink mix, or anything used before. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutFuelSheet(vm: AppViewModel, g: SteadyGraph, date: LocalDate, session: TrainingSession, close: () -> Unit) {
    val plan = g.plan!!; val look = LocalSteady.current; val target = sessionFuel(vm, g, session, date)
    val foods = plan.dayLog(date)?.fuel(session, plan.trainedSessions(date, vm.tc.zone), vm.tc).orEmpty(); val taken = FuelTaken(foods)
    val earlier = plan.recentFuel(60); val quick = QuickFuel.entries.map { it.label }.toSet()
    val recent = earlier.filter { it.name !in quick }.distinctBy { it.name }.take(5)
    var editing by remember { mutableStateOf<FoodLog?>(null) }
    fun add(f: FoodLog) {
        vm.mutatePlan { p, _ -> p.ensureDay(date).addFuel(f, session, vm.tc) }
        vm.undo.add(com.hunter.steady.ui.UndoCenter.Kind.FOOD, name = f.name) { gr -> gr.plan?.dayLog(date)?.removeFood(f.id) }
    }
    @Composable fun line(f: FoodLog, modifier: Modifier = Modifier) = Row(modifier) { Text(f.name, Modifier.weight(1f), maxLines = 1); Dim("${f.facts.carbsGrams.roundToIntSwift()} g carbs · ${f.calories} cal") }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = look.background) {
        val e = editing
        if (e != null) { FuelEditor(e, save = { f -> if (foods.none { it.id == f.id }) add(f) else vm.mutatePlan { p, _ -> p.dayLog(date)?.foods?.firstOrNull { it.id == f.id }?.let { it.name = f.name; it.calories = f.calories; it.facts = f.facts } } }) { editing = null }; return@ModalBottomSheet }
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { SteadyCard(tint = Tints.workout) {
                SectionHeader(session.name, SteadyIcons.get(categoryIcon(session.category)), Tints.workout)
                Row(verticalAlignment = Alignment.Bottom) { Text("${taken.carbs}", style = readout(44)); Text(if (target.duringCarbs > 0) "of ${target.duringCarbs} g carbs" else "g carbs", Modifier.padding(start = 6.dp, bottom = 8.dp), color = look.textDim) }
                if (target.duringCarbs > 0) Bar(taken.carbs.toDouble() / target.duringCarbs, Tints.food)
                Dim("${taken.sodium} mg sodium · ${taken.calories} cal")
                if (target.needsInWorkoutFuel) Dim("Aim for ${target.carbsPerHour} g of carbs an hour over ${session.minutes} minutes.")
            } }
            item { SteadyCard {
                SectionHeader("Add")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { QuickFuel.entries.forEach { q ->
                    val next = q.log(earlier, vm.tc.now()); val grams = next.facts.carbsGrams.roundToIntSwift()
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Tints.food.copy(alpha = .16f)).clickable { add(next) }.padding(vertical = 12.dp).semantics(mergeDescendants = true) { contentDescription = "Add ${q.label}, $grams grams of carbs" }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(q.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold); Dim("$grams g") }
                } }
                recent.forEach { f -> Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Add it again") { add(f.copyLog().also { it.createdAt = vm.tc.now(); it.eatenAt = null; it.workoutKey = null }) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { line(f, Modifier.weight(1f)); Spacer(Modifier.width(8.dp)); Icon(Icons.Default.AddCircle, "Add", tint = look.accent) } }
                TextButton(onClick = { editing = FoodLog(name = "", calories = 0, proteinGrams = 0, createdAt = vm.tc.now()) }, contentPadding = PaddingValues(0.dp)) { Text("Type in something else") }
                Dim("Gel, Chews and Drink mix start with typical numbers for one serving. Change one below to match its label, and the button uses your numbers from then on.")
            } }
            if (foods.isNotEmpty()) item { SteadyCard(tint = Tints.food) {
                SectionHeader("Taken", SteadyIcons.get("fuel"), Tints.food)
                foods.forEach { f -> Row(verticalAlignment = Alignment.CenterVertically) { line(f, Modifier.weight(1f).clickable { editing = f }.padding(vertical = 10.dp)); IconButton(onClick = { vm.mutatePlan { p, _ -> p.dayLog(date)?.removeFood(f.id) } }) { Icon(Icons.Default.Close, "Remove ${f.name}", Modifier.size(16.dp), tint = look.textDim) } } }
                Dim("These count in the day's calories, carbs and sodium. Tap one to change it.")
            } }
        }
    }
}

@Composable
private fun FuelEditor(food: FoodLog, save: (FoodLog) -> Unit, close: () -> Unit) {
    var name by remember { mutableStateOf(food.name) }; var carbs by remember { mutableStateOf(food.facts.carbsGrams.takeIf { it > 0 }) }
    var sodium by remember { mutableStateOf(food.facts.sodiumMg.takeIf { it > 0 }) }; var cal by remember { mutableStateOf(food.calories.takeIf { it > 0 }?.toDouble()) }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        NumberField("Carbs", carbs, { carbs = it }, suffix = "g"); NumberField("Sodium", sodium, { sodium = it }, suffix = "mg"); NumberField("Calories (blank: from the carbs)", cal, { cal = it }, decimals = false)
        PrimaryButton("Save", enabled = name.isNotBlank() && carbs != null) {
            save(food.copyLog(food.id).also { it.name = name.trim(); it.calories = (cal ?: (carbs!! * 4)).roundToIntSwift(); it.facts = food.facts.copy(carbsGrams = carbs!!, sodiumMg = sodium ?: 0.0) }); close()
        }
        TextButton(onClick = close, Modifier.fillMaxWidth()) { Text("Cancel") }
    }
}
