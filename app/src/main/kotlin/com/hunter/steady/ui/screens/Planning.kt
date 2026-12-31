package com.hunter.steady.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import kotlinx.serialization.json.*

enum class PlanningTab(val label: String) { PLAN("Plan meals"), GROCERIES("Groceries"), PREP("Prep & leftovers"), LIBRARY("Saved meals & recipes"), DISCOVER("Discover") }

/** Food menu hub (Day Plan → Food). Recipe library and bundled Discover catalog. */
@Composable
fun PlanningScreen(vm: AppViewModel, g: SteadyGraph, close: () -> Unit, start: PlanningTab = PlanningTab.PLAN) {
    var tab by rememberSaveable { mutableStateOf(start) }
    var editing by remember { mutableStateOf<SavedMeal?>(null) }
    val e = editing
    if (e != null) { RecipeEditor(vm, e) { editing = null }; return }
    SkyScaffold(topBar = { BackTopBar("Meals & recipes", close) }) { pad ->
        Column(Modifier.padding(pad)) {
            TextTabs(PlanningTab.entries, tab, { it.label }, Modifier.padding(horizontal = 16.dp)) { tab = it }
            when (tab) {
                PlanningTab.PLAN -> PlanMeals(vm, g)
                PlanningTab.GROCERIES -> Groceries(vm, g)
                PlanningTab.PREP -> PrepAndLeftovers(vm, g)
                PlanningTab.LIBRARY -> Library(vm, g) { editing = it }
                PlanningTab.DISCOVER -> Discover(vm)
            }
        }
    }
}

@Composable
private fun Library(vm: AppViewModel, g: SteadyGraph, edit: (SavedMeal) -> Unit) {
    val meals = g.savedMeals.filter { it.inLibrary }.sortedBy { it.name.lowercase() }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { OutlinedButton(onClick = { edit(SavedMeal(name = "", createdAt = vm.tc.now(), origin = RecipeOrigin.MANUAL)) }) { Text("New recipe") } }
        if (meals.isEmpty()) item { EmptyState("Nothing saved yet", "Save a meal from a day's log, import a recipe link in Add Food, or write one here.") }
        items(meals, key = { it.id }) { m ->
            SteadyCard(onClick = { edit(m) }) {
                Text(m.name, fontWeight = FontWeight.Bold); Dim(m.servingSummary); Dim(m.sourceLabel)
                if (m.partialNutrition) Dim("Macros only — other nutrients not provided.")
            }
        }
    }
}

/** Each ingredient and how much, in the units picked in Settings. */
@Composable
fun IngredientRows(ingredients: List<RecipeIngredient>) = Column { ingredients.forEach { i ->
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Text(i.name, Modifier.weight(1f)); Dim(Kitchen.amount(i, Units.use.food), Modifier.widthIn(max = 200.dp)) } } }

@Composable
private fun RecipeEditor(vm: AppViewModel, m: SavedMeal, close: () -> Unit) {
    var name by remember { mutableStateOf(m.name) }
    var servings by remember { mutableDoubleStateOf(m.servings) }
    var steps by remember { mutableStateOf(m.steps.joinToString("\n")) }
    var calPer by remember { mutableStateOf<Double?>(if (m.items.isEmpty()) null else m.caloriesPerServing.toDouble()) }
    var proteinPer by remember { mutableStateOf<Double?>(if (m.items.isEmpty()) null else m.proteinPerServing.toDouble()) }
    var carbsPer by remember { mutableStateOf<Double?>(m.factsPerServing.carbsGrams.takeIf { m.items.isNotEmpty() }) }
    var fatPer by remember { mutableStateOf<Double?>(m.factsPerServing.fatGrams.takeIf { m.items.isNotEmpty() }) }
    var freezes by remember { mutableStateOf(m.freezes ?: false) }
    val isNew = m.items.isEmpty() && m.name.isEmpty()
    SkyScaffold(topBar = { BackTopBar(if (isNew) "New recipe" else "Recipe", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }) }
            item { Stepper("Makes", "${fmt(servings, 2)} servings", { servings = maxOf(0.25, servings - 1) }, { servings = minOf(48.0, servings + 1) }) }
            val ingredients = m.shownIngredients
            if (ingredients.isNotEmpty()) item { SteadyCard { SectionHeader("Ingredients"); Dim("For the whole recipe."); IngredientRows(ingredients) } }
            item { NumberField("Calories per serving", calPer, { calPer = it }, decimals = false) }
            item { NumberField("Protein per serving", proteinPer, { proteinPer = it }, suffix = "g") }
            item { NumberField("Carbs per serving", carbsPer, { carbsPer = it }, suffix = "g") }
            item { NumberField("Fat per serving", fatPer, { fatPer = it }, suffix = "g") }
            item { LabeledSwitch("Freezes well", freezes, { freezes = it }) }
            item { OutlinedTextField(steps, { steps = it }, Modifier.fillMaxWidth(), label = { Text("Steps (one per line)") }, minLines = 3) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isNew) OutlinedButton(onClick = { vm.mutate { gr -> gr.savedMeals.removeAll { it.id == m.id } }; close() }, Modifier.weight(1f)) { Text("Delete") }
                    Button(enabled = name.isNotBlank() && (m.items.isNotEmpty() || calPer != null), modifier = Modifier.weight(1f), onClick = {
                        vm.mutate { gr ->
                            val target = gr.savedMeals.firstOrNull { it.id == m.id } ?: m.also { gr.savedMeals.add(it) }
                            target.name = name.trim(); target.steps = steps.lines().map { it.trim() }.filter { it.isNotEmpty() }; target.freezes = freezes
                            target.ensureUID()
                            val per = calPer
                            if (per != null && (target.items.size <= 1)) {
                                target.correctYield(servings)
                                target.setPerPortion(ServingNutrition(per.roundToIntSwift(), (proteinPer ?: 0.0).roundToIntSwift(),
                                    nutritionMacros(carbsPer ?: 0.0, fatPer ?: 0.0, 0.0), partial = true))
                            } else target.correctYield(servings)
                            target.noteEdited()
                        }; close()
                    }) { Text("Save") }
                }
            }
        }
    }
}

@Composable
private fun Discover(vm: AppViewModel) {
    val ctx = LocalContext.current
    val ideas = remember {
        runCatching {
            val root = Json.parseToJsonElement(ctx.assets.open("RecipeCatalog.json").bufferedReader().readText()).jsonObject
            (root["ideas"] as JsonArray).map { it.jsonObject }
        }.getOrDefault(emptyList())
    }
    var list by remember { mutableStateOf("trending") }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { ChoiceChips(listOf("trending", "allTime", "crockPot"), list, { mapOf("trending" to "Trending", "allTime" to "All-time", "crockPot" to "Crock pot")[it]!! }) { list = it } }
        item { Dim("A bundled catalog of real recipes with links to their sources. Open one to read it; import it with Add Food → Recipe link.") }
        items(ideas.filter { (it["list"] as? JsonPrimitive)?.content == list }) { i ->
            val title = (i["title"] as? JsonPrimitive)?.content ?: ""
            val url = (i["sourceURL"] as? JsonPrimitive)?.contentOrNull
            SteadyCard(onClick = url?.let { u -> { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }) {
                Text(title, fontWeight = FontWeight.Bold)
                (i["why"] as? JsonPrimitive)?.contentOrNull?.let { Dim(it) }
                Dim(listOfNotNull((i["approxCalories"] as? JsonPrimitive)?.intOrNull?.let { "~$it cal" }, (i["sourceName"] as? JsonPrimitive)?.contentOrNull).joinToString(" · "))
            }
        }
    }
}
