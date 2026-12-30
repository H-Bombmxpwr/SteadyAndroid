package com.hunter.steady.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Every planning write goes through FoodPlanningStore inside one repository transaction. */
private fun AppViewModel.food(block: (FoodPlanningStore) -> Unit) = mutate { g -> block(FoodPlanningStore(g, tc)) }

/** Manual multi-day planning: pick days and meals, choose a recipe/leftover/saved meal for each. Planning never counts as eating. */
@Composable
fun PlanMeals(vm: AppViewModel, g: SteadyGraph) {
    val store = FoodPlanningStore(g, vm.tc)
    var picking by remember { mutableStateOf<Pair<LocalDate, Meal>?>(null) }
    val p = picking
    if (p != null) { ChooseFood(vm, g, p.first, p.second) { picking = null }; return }
    val meals = g.plan!!.activeMealSlots.map { it.meal }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Dim("Plan any meals for the next two weeks. Planned food never counts as eaten until you tap Log. Household portions change shopping and cooking, never your intake.") }
        item {
            val hh = g.plan!!.foodPlanning.householdPortions
            Stepper("Also cooking for", if (hh == 0.0) "just me" else "+${fmt(hh)} portions", { vm.mutatePlan { pl, _ -> pl.updateFoodPlanning { it.copy(householdPortions = maxOf(0.0, it.householdPortions - 1)) } } },
                { vm.mutatePlan { pl, _ -> pl.updateFoodPlanning { it.copy(householdPortions = minOf(8.0, it.householdPortions + 1)) } } })
        }
        (0 until 14).forEach { i ->
            val d = vm.today.plusDays(i.toLong())
            item {
                SteadyCard {
                    Text(if (i == 0) "Today" else d.format(DateTimeFormatter.ofPattern("EEE, MMM d")), fontWeight = FontWeight.Bold)
                    meals.forEach { m ->
                        val a = store.assignments(d).firstOrNull { it.occurrenceKey == FoodOccurrence.key(m) }
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(m.label, Modifier.width(110.dp), style = MaterialTheme.typography.labelLarge)
                            if (a == null) { TextButton(onClick = { picking = d to m }) { Text("Choose") }; return@Row }
                            Column(Modifier.weight(1f)) {
                                Text(a.title + if (a.servings != 1.0) " × ${fmt(a.servings, 2)}" else "")
                                Dim("${a.portionNutrition.calories} cal · ${store.readiness(a).line}")
                                a.notes?.let { Dim(it) }
                            }
                            when (a.status) {
                                AssignmentStatus.PLANNED -> {
                                    TextButton(onClick = { vm.food { s -> s.assignments(d).firstOrNull { it.uid == a.uid }?.let { s.log(it) } }; vm.messages.post("Logged ${a.title}") }) { Text("Log") }
                                    var menu by remember { mutableStateOf(false) }
                                    Box { IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                                        DropdownMenu(menu, { menu = false }) {
                                            DropdownMenuItem({ Text("Ate something else") }, onClick = { menu = false; vm.food { s -> s.assignments(d).firstOrNull { it.uid == a.uid }?.let { s.release(it, AssignmentStatus.ATE_ELSE) } } })
                                            DropdownMenuItem({ Text("Someone else ate it") }, onClick = { menu = false; vm.food { s -> s.assignments(d).firstOrNull { it.uid == a.uid }?.let { s.release(it, AssignmentStatus.ATE_ELSE, someoneElseAte = true) } } })
                                            DropdownMenuItem({ Text("Skip") }, onClick = { menu = false; vm.food { s -> s.assignments(d).firstOrNull { it.uid == a.uid }?.let { s.release(it, AssignmentStatus.SKIPPED) } } })
                                            DropdownMenuItem({ Text("Change") }, onClick = { menu = false; picking = d to m })
                                            DropdownMenuItem({ Text("Remove") }, onClick = { menu = false; vm.food { s -> s.assignments(d).firstOrNull { it.uid == a.uid }?.let { s.remove(it) } } })
                                        }
                                    }
                                }
                                AssignmentStatus.LOGGED -> TextButton(onClick = { vm.food { s -> s.assignments(d).firstOrNull { it.uid == a.uid }?.let { s.undoLog(it) } } }) { Text("Undo") }
                                else -> TextButton(onClick = { vm.food { s -> s.assignments(d).firstOrNull { it.uid == a.uid }?.let { s.reopen(it) } } }) { Text("Reopen") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChooseFood(vm: AppViewModel, g: SteadyGraph, date: LocalDate, meal: Meal, close: () -> Unit) {
    val store = FoodPlanningStore(g, vm.tc)
    val exclusions = FoodPreferences.of(g.plan!!)
    var servings by remember { mutableDoubleStateOf(1.0) }
    SkyScaffold(topBar = { BackTopBar("${meal.label}, ${date.format(DateTimeFormatter.ofPattern("EEE MMM d"))}", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Stepper("Your portion", "${fmt(servings, 2)} serving${if (servings == 1.0) "" else "s"}", { servings = maxOf(0.25, servings - 0.25) }, { servings = minOf(6.0, servings + 0.25) }) }
            val ready = store.batches().filter { store.freePortions(it) >= servings - 0.001 }
            if (ready.isNotEmpty()) { item { SectionHeader("Ready (leftovers)", Icons.Default.Kitchen) }
                items(ready) { b -> SteadyCard(onClick = { vm.food { s -> s.batch(b.uid)?.let { bb -> s.assign(s.choice(bb, servings).also { it.servings = servings }, date, meal, FoodOccurrence.key(meal), meal.label) } }; close() }) {
                    Text(b.title, fontWeight = FontWeight.Bold); Dim("${fmt(store.freePortions(b))} free portions · ${b.perServing.calories} cal each · cooked ${b.daysOld(vm.tc.now(), vm.tc.zone)} days ago") } } }
            item { SectionHeader("Cook or saved", Icons.Default.MenuBook) }
            val library = g.savedMeals.filter { it.inLibrary }
            if (library.isEmpty()) item { Dim("No saved meals or recipes yet — add one under Saved & recipes, or import a recipe link in Add Food.") }
            items(library) { r ->
                // Local enforcement of exclusions/allergies (spec §3.5): a conflict blocks, it doesn't just warn.
                val conflict = exclusions.excludes(r.name + " " + r.ingredients.joinToString(" ") { it.name })
                val unknownIngredients = r.ingredients.isEmpty() && exclusions.dislikes.isNotEmpty()
                SteadyCard(onClick = if (conflict) null else ({ vm.food { s -> s.recipe(r.uidRaw ?: r.ensureUID())?.let { rr -> s.assign(s.choice(rr, servings).also { it.servings = servings }, date, meal, FoodOccurrence.key(meal), meal.label) } ?: run {
                    // Older saved meals without a uid get one first, in the same transaction.
                    s.g.savedMeals.firstOrNull { it.id == r.id }?.let { rr -> rr.ensureUID(); s.assign(s.choice(rr, servings).also { it.servings = servings }, date, meal, FoodOccurrence.key(meal), meal.label) } } }; close() })) {
                    Text(r.name, fontWeight = FontWeight.Bold)
                    Dim("${(r.caloriesPerServing * servings).roundToIntSwift()} cal · ${if (r.hasRecipeDetails) "Cook — adds groceries and a prep session" else "Saved meal — logs as is"}")
                    if (conflict) Text("Contains something on your exclusion/allergy list — blocked.", color = MaterialTheme.colorScheme.error)
                    else if (unknownIngredients) Dim("Ingredients unknown — Steady can't check this against your exclusions.")
                }
            }
        }
    }
}

@Composable
fun Groceries(vm: AppViewModel, g: SteadyGraph) {
    val store = FoodPlanningStore(g, vm.tc)
    val lines = store.groceryLines(); val trip = store.trip(lines); val system = g.plan!!.foodPlanning.unitSystem
    var extra by remember { mutableStateOf("") }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(extra, { extra = it }, Modifier.weight(1f), label = { Text("Add something (coffee, foil…)") }, singleLine = true)
                TextButton(enabled = extra.isNotBlank(), onClick = { val n = extra; vm.food { it.addExtra(n, 1.0, GroceryCategory.OTHER) }; extra = "" }) { Text("Add") }
            }
            if (lines.isNotEmpty()) TextButton(onClick = {
                ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, GroceryPlanner.shareText(trip, system)), "Share list"))
            }) { Text("Share list") }
            if (trip.stops.isNotEmpty()) Dim("Trip: " + trip.stops.joinToString(" → ") { it.store } + if (trip.knownTotal > 0) " · ~$${"%.2f".format(trip.knownTotal)}${if (!trip.isPriceComplete) " (incomplete — ${trip.unpricedCount} unpriced)" else ""}" else "")
            if (trip.forcedStops.isNotEmpty()) Dim("Pinned beyond your stop limit: ${trip.forcedStops.joinToString()}")
        }
        if (lines.isEmpty()) item { EmptyState("Nothing to buy", "Plan meals that need cooking and their ingredients show up here, minus what you have and what you've bought.") }
        lines.groupBy { it.category }.forEach { (cat, ls) ->
            item { SectionHeader(cat.label) }
            items(ls, key = { it.key }) { l ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(l.isCovered && !l.haveAll, { on -> vm.food { s -> s.groceryLines().firstOrNull { it.key == l.key }?.let { cur -> if (on) s.markBought(cur, null) else s.unmarkBought(cur) } } }, enabled = !l.haveAll)
                    Column(Modifier.weight(1f)) {
                        Text(l.name, textDecoration = if (l.isCovered) TextDecoration.LineThrough else null)
                        Dim(listOfNotNull(l.toBuyText(system).ifEmpty { null }?.let { "Buy $it" }, if (l.haveAll) (if (l.isStaple) "Staple — always have" else "Have enough") else null,
                            if (l.hasSurplus) "Surplus from a changed plan: ${l.text(l.surplus, system)}" else null, l.usedIn.joinToString().ifEmpty { null }).joinToString(" · "))
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box { IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Options for ${l.name}") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Have enough") }, onClick = { menu = false; vm.food { s -> s.setHave(l, null, null) } })
                            DropdownMenuItem({ Text("Always have (staple)") }, onClick = { menu = false; vm.food { s -> s.setStaple(l, true) } })
                            if (l.haveAll) DropdownMenuItem({ Text("Don't have it") }, onClick = { menu = false; vm.food { s -> s.clearHave(l) } })
                            if (l.hasSurplus) DropdownMenuItem({ Text("Surplus is gone") }, onClick = { menu = false; vm.food { s -> s.discardSurplus(l) } })
                            if (l.isExtra) DropdownMenuItem({ Text("Remove") }, onClick = { menu = false; vm.food { s -> s.removeExtra(l) } })
                        }
                    }
                }
            }
        }
        item { Dim("Prices you enter are marked as actual; estimates are never shown as live stock or checkout totals.") }
    }
}

@Composable
fun PrepAndLeftovers(vm: AppViewModel, g: SteadyGraph) {
    val store = FoodPlanningStore(g, vm.tc)
    var cooking by remember { mutableStateOf<PrepSession?>(null) }
    val c = cooking
    if (c != null) {
        var made by remember(c.uid) { mutableDoubleStateOf(c.portions) }
        AlertDialog(onDismissRequest = { cooking = null }, title = { Text("Finished cooking ${c.title}") }, text = {
            Column { Dim("How many portions did it actually make?"); Stepper("Made", fmt(made, 2), { made = maxOf(0.0, made - 1) }, { made += 1 }) }
        }, confirmButton = { TextButton(onClick = { val m = made; vm.food { s -> s.openSessions().firstOrNull { it.uid == c.uid }?.let { s.completeSession(it, m) } }; cooking = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { cooking = null }) { Text("Cancel") } })
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val agenda = store.agenda()
        item { SectionHeader("To do", Icons.Default.Checklist) }
        if (agenda.isEmpty()) item { Dim("Nothing due. Cooking, thawing and packing reminders appear here as they come up.") }
        items(agenda) { a -> SteadyCard(tint = if (a.kind == PrepAgendaItem.Kind.ATTENTION) MaterialTheme.colorScheme.error else null) { Text(a.title, fontWeight = FontWeight.Bold); Dim(a.detail)
            if (a.kind == PrepAgendaItem.Kind.THAW && a.targetID != null) TextButton(onClick = { vm.food { s -> s.allAssignments().firstOrNull { it.uid == a.targetID }?.let { s.thaw(it) } } }) { Text("Moved to fridge") }
            if (a.kind == PrepAgendaItem.Kind.PACK && a.targetID != null) TextButton(onClick = { vm.food { s -> s.allAssignments().firstOrNull { it.uid == a.targetID }?.let { s.pack(it) } } }) { Text("Packed") }
        } }
        item { SectionHeader("Cooking sessions", Icons.Default.SoupKitchen) }
        val open = store.openSessions()
        if (open.isEmpty()) item { Dim("Sessions come from meals you plan to cook.") }
        items(open) { s ->
            val r = store.recipe(s.recipeUID)
            SteadyCard {
                Text("${s.title} · ${QuantityFormatter.servings(s.portions)} portions", fontWeight = FontWeight.Bold)
                Dim("Planned ${s.plannedDate.format(DateTimeFormatter.ofPattern("EEE MMM d"))}" + (r?.let { " · ~${it.activeMinutesValue} min hands-on" } ?: ""))
                r?.steps?.forEachIndexed { i, step -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(i in s.stepsDone, { vm.food { st -> st.openSessions().firstOrNull { it.uid == s.uid }?.let { st.toggleStep(i, it) } } }); Text(step) } }
                Row {
                    Button(onClick = { cooking = s }) { Text("Finished cooking") }
                    TextButton(onClick = { vm.food { st -> st.openSessions().firstOrNull { it.uid == s.uid }?.let { st.reschedule(it, it.plannedDate.plusDays(1)) } } }) { Text("Move a day") }
                }
            }
        }
        item { SectionHeader("In the fridge & freezer", Icons.Default.Kitchen) }
        val batches = store.batches()
        if (batches.isEmpty()) item { Dim("Cooked food shows up here — inventory, not intake.") }
        items(batches) { b ->
            SteadyCard {
                Text(b.title, fontWeight = FontWeight.Bold)
                Dim("${fmt(b.fridgePortions)} in fridge · ${fmt(b.freezerPortions)} frozen · ${fmt(store.reserved(b))} reserved · cooked ${b.daysOld(vm.tc.now(), vm.tc.zone)} days ago")
                Row {
                    if (b.fridgePortions > 0 && b.freezes) TextButton(onClick = { vm.food { s -> s.batch(b.uid)?.let { s.freeze(1.0, it) } } }) { Text("Freeze 1") }
                    if (b.freezerPortions > 0) TextButton(onClick = { vm.food { s -> s.batch(b.uid)?.let { s.thaw(1.0, it) } } }) { Text("Thaw 1") }
                    TextButton(onClick = { vm.food { s -> s.batch(b.uid)?.let { s.remove(1.0, it, BatchEvent.Kind.GIVEN_AWAY) } } }) { Text("Gave 1 away") }
                    TextButton(onClick = { vm.food { s -> s.batch(b.uid)?.let { s.remove(it.remaining, it, BatchEvent.Kind.DISCARDED) } } }) { Text("Threw out") }
                }
            }
        }
        item { Dim("Leftovers are best within 3–4 days in the fridge; freeze what you won't eat by then. That's convenience guidance, not a food-safety guarantee.") }
    }
}
