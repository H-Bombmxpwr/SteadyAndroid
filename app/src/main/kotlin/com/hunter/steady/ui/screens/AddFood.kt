package com.hunter.steady.ui.screens

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.platform.AIError
import com.hunter.steady.platform.Gemini
import com.hunter.steady.platform.LabelReader
import com.hunter.steady.platform.MealEstimates
import com.hunter.steady.platform.MealItem
import com.hunter.steady.platform.FoodSearchService
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.Tints
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    // The system back button / gesture does exactly what the on-screen arrow does, on every screen that shows one.
    androidx.activity.compose.BackHandler(onBack = onBack)
    TopAppBar(title = { Text(title) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        actions = actions, colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent, scrolledContainerColor = androidx.compose.ui.graphics.Color.Transparent))
}

private enum class FoodPath(val label: String) { SEARCH("Search"), SCAN("Scan"), DESCRIBE("Describe"), PHOTO("Photo"), RECIPE("Recipe link"),
    SAVED("Saved"), CUSTOM("Custom"), QUICK("Quick add") }

@Composable
fun AddFoodScreen(vm: AppViewModel, g: SteadyGraph, date: LocalDate, initialMeal: Meal?, close: () -> Unit) {
    val plan = g.plan!!
    val suggested = remember { initialMeal ?: plan.suggestedMeal(plan.dayLog(date), vm.tc.now(), vm.tc) }
    var meal by remember { mutableStateOf<Meal?>(suggested) }
    var path by remember { mutableStateOf(FoodPath.SEARCH) }
    var review by remember { mutableStateOf<Estimate?>(null) }
    var describing by remember { mutableStateOf("") }
    /** A scanned product nobody had: its barcode goes with the food you enter for it. */
    var custom by remember { mutableStateOf(CustomStart()) }

    // Building a meal is search → add → search again, so logging keeps you here. Each add resets the current tab
    // (empty search box, closed portion picker) and the running total below shows what's in the meal so far.
    var added by remember { mutableStateOf<String?>(null) }
    var resetKey by remember { mutableIntStateOf(0) }
    fun confirm(text: String) { added = text; review = null; resetKey++ }
    fun log(foods: List<FoodLog>) {
        vm.mutatePlan { p, _ -> p.ensureDay(date).appendFoods(foods, meal, null, vm.tc) }
        confirm(if (foods.size == 1) "Added ${foods.first().name}" else "Added ${foods.size} items")
    }

    val title = if (date == vm.today) "Add food" else "Add food · " + date.format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d"))
    SkyScaffold(topBar = { BackTopBar(title, close) { TextButton(onClick = close) { Text("Done", fontWeight = FontWeight.Bold) } } }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp)) {
            // While the keyboard is up, the meal picker and running total step aside so the field you're typing in
            // (search, amount…) stays on screen instead of being squeezed out under the keyboard.
            @OptIn(ExperimentalLayoutApi::class) val typing = WindowInsets.isImeVisible
            if (!typing) {
                Text("Meal", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(Meal.entries, meal, { it.label }) { meal = it }
                MealSoFar(plan.dayLog(date)?.foods(meal).orEmpty(), meal, added)
            }
            Spacer(Modifier.height(8.dp))
            val r = review
            if (r != null) {
                ReviewItems(vm, r, onChange = { review = it }, onLog = { items -> log(items.map { it.toLog(meal, vm.tc.now()) }) }, onCancel = { review = null })
                return@Column
            }
            TextTabs(FoodPath.entries, path, { it.label }) { path = it; describing = ""; custom = CustomStart() }
            Spacer(Modifier.height(8.dp))
            val onItems: (Estimate) -> Unit = { review = it }
            key(path, resetKey) { when (path) {
                FoodPath.SEARCH -> SearchPath(vm, g, onItems = onItems, onDescribe = { describing = it; path = FoodPath.DESCRIBE },
                    onLogSaved = { sm, servings -> log(sm.makeLogs(servings, meal, vm.tc.now())) }, onRelog = { f -> log(listOf(f.copyLog().also { it.createdAt = vm.tc.now(); it.eatenAt = null; it.planningOpID = null; it.favorite = false })) }) { item, grams, unit ->
                    log(listOf(item.toLog(grams, meal, "off", vm.tc.now(), unit))) }
                FoodPath.SCAN -> BarcodePath(vm, g, onEnter = { code, camera, name -> custom = CustomStart(code, camera, name); path = FoodPath.CUSTOM }) { item, grams, unit -> log(listOf(item.toLog(grams, meal, "barcode", vm.tc.now(), unit))) }
                FoodPath.DESCRIBE -> DescribePath(vm, g, describing, onItems)
                FoodPath.PHOTO -> PhotoPath(vm, g, onItems)
                FoodPath.RECIPE -> RecipePath(vm, g, onItems)
                FoodPath.SAVED -> SavedPath(vm, g, meal) { foods -> log(foods) }
                FoodPath.CUSTOM -> CustomPath(vm, g, custom) { food, saveAs ->
                    // Auto-save the custom food (by name, no duplicates) and log it in one mutation.
                    vm.mutate { graph -> saveAs(graph); graph.plan?.ensureDay(date)?.appendFoods(listOf(food), meal, null, vm.tc) }
                    custom = CustomStart(); confirm("Added ${food.name} and saved it to My foods")
                }
                FoodPath.QUICK -> QuickAddPath { cal, protein ->
                    vm.mutatePlan { p, _ -> val d = p.ensureDay(date); d.caloriesEaten += cal; d.proteinGrams += protein }
                    confirm("Added $cal cal and $protein g protein")
                }
            } }
        }
    }
}

/** What's already in this meal on this day, plus a confirmation of the last add. */
@Composable
private fun MealSoFar(foods: List<FoodLog>, meal: Meal?, added: String?) {
    if (foods.isEmpty() && added == null) return
    SteadyCard(Modifier.padding(top = 6.dp), tint = Tints.food) {
        added?.let { Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CheckCircle, null, tint = Tints.supplement, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text(it, fontWeight = FontWeight.SemiBold, maxLines = 1)
        } }
        if (foods.isNotEmpty()) {
            Text("${meal?.label ?: "This meal"} so far: ${foods.size} item${if (foods.size == 1) "" else "s"} · ${foods.sumOf { it.calories }} cal · ${foods.sumOf { it.proteinGrams }} g protein",
                style = MaterialTheme.typography.bodyMedium)
            Dim(foods.joinToString(", ") { it.name }, Modifier.padding(top = 2.dp))
        }
    }
}

/** An estimate waiting for you to check it. [asked] is the words it came from, when Gemini could be asked again. */
private data class Estimate(val items: List<MealItem>, val assumed: String? = null, val note: String? = null, val grounded: Boolean? = null, val missing: List<String> = emptyList(), val asked: String? = null) {
    constructor(r: MealEstimates.Result, asked: String? = null) : this(r.items, r.assumed, r.note, r.grounded, r.missing, asked)
}
private data class CustomStart(val barcode: String? = null, val camera: Boolean = false, val name: String = "")

@Composable
private fun ReviewItems(vm: AppViewModel, est: Estimate, onChange: (Estimate) -> Unit, onLog: (List<MealItem>) -> Unit, onCancel: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onCancel)
    val items = est.items; fun set(l: List<MealItem>) { onChange(est.copy(items = l)) }
    val scope = rememberCoroutineScope(); var asking by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (est.grounded == true) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Verified, null, Modifier.size(18.dp), tint = Tints.supplement); Text("Published nutrition, looked up", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge) }
            est.note?.takeIf { it.isNotBlank() }?.let { Dim(it) }; est.assumed?.takeIf { it.isNotBlank() }?.let { Dim(it) }
            if (est.missing.isNotEmpty()) Text("Not found: ${est.missing.joinToString(", ")}. Search for ${if (est.missing.size == 1) "it" else "them"} after logging the rest.", color = Tints.warn, style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            est.asked?.takeIf { vm.gemini.isConfigured }?.let { q -> TextButton(enabled = !asking, contentPadding = PaddingValues(0.dp), onClick = { asking = true; error = null; scope.launch {
                try { val b = vm.gemini.mealBreakdown(q, again = true); onChange(Estimate(b.items, b.assumed, "Gemini worked this out from your words.", b.grounded, asked = q)) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = Gemini.userMessage(e) }
                asking = false } }) { Text(if (asking) "Asking Gemini…" else "Ask Gemini again") } }
        } }
        items(items.size) { i ->
            val it = items[i]
            SteadyCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(it.name, fontWeight = FontWeight.SemiBold)
                        if (it.assumed.isNotBlank()) Dim(it.assumed)
                    }
                    IconButton(onClick = { set(items.filterIndexed { j, _ -> j != i }) }) { Icon(Icons.Default.Delete, "Remove ${it.name}") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Calories", it.calories.toDouble(), { v -> v?.let { c -> set(items.toMutableList().also { l -> l[i] = it.copy(calories = c.roundToIntSwift()) }) } }, Modifier.weight(1f), decimals = false)
                    NumberField("Protein g", it.protein.toDouble(), { v -> v?.let { p -> set(items.toMutableList().also { l -> l[i] = it.copy(protein = p.roundToIntSwift()) }) } }, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(0.5, 0.75, 1.25, 1.5).forEach { f ->
                        TextButton(onClick = { set(items.toMutableList().also { l -> l[i] = it.copy(calories = (it.calories * f).roundToIntSwift(),
                            protein = (it.protein * f).roundToIntSwift(), grams = it.grams?.let { g -> g * f }, facts = it.facts.scaled(f)) }) }) { Text("×${fmt(f, 2)}") }
                    }
                }
                Dim("${fmt(it.facts.carbsGrams, 0)} g carbs, ${fmt(it.facts.fatGrams, 0)} g fat, ${fmt(it.facts.fiberGrams, 0)} g fiber, ${fmt(it.facts.sodiumMg, 0)} mg sodium")
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCancel, Modifier.weight(1f)) { Text("Discard") }
                PrimaryButton("Log ${items.sumOf { it.calories }} cal", Modifier.weight(1f), items.isNotEmpty()) { onLog(items) }
            }
        }
    }
}

@Composable
private fun SearchPath(vm: AppViewModel, g: SteadyGraph, onItems: (Estimate) -> Unit, onDescribe: (String) -> Unit,
                       onLogSaved: (SavedMeal, Double) -> Unit, onRelog: (FoodLog) -> Unit, onLog: (FoodItem, Double, Portions.LoggedUnit?) -> Unit) {
    val plan = g.plan!!
    val scope = rememberCoroutineScope()
    val gemini = vm.gemini
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<FoodItem>>(emptyList()) }
    var cursor by remember { mutableStateOf<FoodSearchService.Cursor?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var looking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<FoodItem?>(null) }
    var pickedMeal by remember { mutableStateOf<SavedMeal?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, attempt) {
        results = emptyList(); cursor = null; loadingMore = false
        if (query.trim().length < 2) { error = null; loading = false; return@LaunchedEffect }
        kotlinx.coroutines.delay(450) // debounce; a newer keystroke cancels this effect
        loading = true; error = null
        try { val page = FoodSearchService.first(query.trim()); results = page.items; cursor = page.next }
        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; error = e.message }
        loading = false
    }
    fun loadMore() {
        val c = cursor ?: return
        if (loadingMore) return
        loadingMore = true
        scope.launch {
            try { val page = FoodSearchService.more(c, results); if (c.query == query.trim()) { results = results + page.items; cursor = page.next } }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; error = e.message }
            loadingMore = false
        }
    }
    /** Restaurant and chain foods aren't in the open databases: Gemini looks up the chain's published numbers. */
    fun lookUp() {
        if (!gemini.isConfigured) { onDescribe(query.trim()); return }
        looking = true; error = null
        scope.launch {
            try { val r = gemini.mealBreakdown(query.trim()); onItems(Estimate(r.items, r.assumed, null, r.grounded, asked = query.trim())) }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; error = Gemini.userMessage(e) }
            looking = false
        }
    }
    val p = picked
    if (p != null) { PortionPicker(p, plan.lastLogged(p.name), onCancel = { picked = null }) { grams, unit -> onLog(p, grams, unit) }; return }
    val pm = pickedMeal
    if (pm != null) { SavedMealPortion(pm, onBack = { pickedMeal = null }) { servings -> onLogSaved(pm, servings) }; return }

    // Your own foods first: custom foods, favorites, and the last 30 days of logs (newest first, one per name).
    val myFoods = MyFoods.all(g)
    val recents = plan.days.sortedByDescending { it.date }.take(30)
        .flatMap { d -> d.foods.sortedByDescending { it.occurredAt } }.distinctBy { it.name.trim().lowercase() }
    val favorites = recents.filter { it.favorite }
    val q = query.trim()
    // Same matching as online search: punctuation, plurals and synonyms forgiven ("hebrew national hot dog" finds "Hebrew National, Beef Franks").
    fun matches(name: String) = q.isEmpty() || FoodSearch.matches(name, q)
    val myMatches = myFoods.filter { matches(it.name) }
    // Saved meals and recipes (the Saved meals tab's library) match by name or by any food in them.
    val savedMatches = g.savedMeals.filter { it.inLibrary && !MyFoods.isCustomFood(it) && it.items.isNotEmpty() }
        .filter { m -> matches(m.name) || (q.isNotEmpty() && m.items.any { FoodSearch.matches(it.name, q) }) }
        .sortedBy { it.name.lowercase() }
    val customNames = myFoods.map { it.name.lowercase() }.toSet()
    val favMatches = favorites.filter { matches(it.name) && it.name.lowercase() !in customNames }
    val recentMatches = recents.filter { matches(it.name) && !it.favorite && it.name.lowercase() !in customNames }.take(if (q.isEmpty()) 40 else 10)

    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search foods & brands") }, leadingIcon = { Icon(Icons.Default.Search, null) },
        singleLine = true, trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear search") } })
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    // Retry bumps a key so the search really re-runs (it used to set the same text back, which did nothing).
    error?.let { Row(verticalAlignment = Alignment.CenterVertically) {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        TextButton(onClick = { attempt++ }) { Text("Retry") }
    } }
    LazyColumn {
        if (myMatches.isNotEmpty()) {
            item { SectionHeader("My foods", Icons.Default.Kitchen) }
            items(myMatches, key = { "my-" + it.id }) { m ->
                val fi = remember(m.id, m.revision) { MyFoods.toFoodItem(m) }
                if (fi != null) Row(Modifier.fillMaxWidth().clickable { picked = fi }.padding(vertical = 10.dp)) {
                    Column { Text(m.name); Dim("${m.items.first().calories} cal · ${m.items.first().proteinGrams} g protein per ${m.notes ?: "serving"}") }
                }
            }
        }
        if (savedMatches.isNotEmpty()) {
            item { SectionHeader("Saved meals", Icons.Default.RestaurantMenu) }
            items(savedMatches, key = { "saved-" + it.id }) { m ->
                Column(Modifier.fillMaxWidth().clickable { pickedMeal = m }.padding(vertical = 10.dp)) {
                    Text(m.name); Dim(m.servingSummary)
                    if (m.items.size > 1) Dim(m.orderedItems.joinToString(", ") { it.name })
                }
            }
        }
        if (favMatches.isNotEmpty()) {
            item { SectionHeader("Favorites", Icons.Default.Star) }
            items(favMatches, key = { "fav-" + it.id }) { f -> RecentRow(f, onPick = { picked = FoodItem.from(f) }, onRelog = { onRelog(f) }) }
        }
        if (recentMatches.isNotEmpty()) {
            item { SectionHeader("Recent", Icons.Default.History) }
            items(recentMatches, key = { "rec-" + it.id }) { f -> RecentRow(f, onPick = { picked = FoodItem.from(f) }, onRelog = { onRelog(f) }) }
        }
        if (q.isEmpty() && myMatches.isEmpty() && savedMatches.isEmpty() && favMatches.isEmpty() && recentMatches.isEmpty()) item {
            EmptyState("Nothing logged yet", "Search above, scan a barcode or add a custom food. What you log shows up here, one tap from logging again.")
        }
        // When nothing (or little) matches every word, offer the web lookup up top — that's the restaurant case.
        val complete = results.count { FoodSearch.matchesAll(it.name, q, it.brand) }
        val lookupFirst = q.length >= 2 && !loading && complete < 3
        if (lookupFirst) item { LookUpRow(q, looking, gemini.isConfigured, gemini.isOn, ::lookUp) }
        if (results.isNotEmpty()) {
            item { SectionHeader("Search results", Icons.Default.Public) }
            items(results) { item -> FoodRow(item) { picked = item } }
            item {
                if (cursor != null) OutlinedButton(onClick = ::loadMore, enabled = !loadingMore, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    if (loadingMore) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Text("  Loading more…") }
                    else Text("Load more results")
                } else Dim("End of results", Modifier.padding(vertical = 8.dp))
            }
        } else if (q.length >= 2 && !loading && error == null) item { Dim("No database matches for “$q”.", Modifier.padding(vertical = 8.dp)) }
        if (q.length >= 2 && !lookupFirst) item { LookUpRow(q, looking, gemini.isConfigured, gemini.isOn, ::lookUp) }
        if (q.length >= 2) item { Dim("Data: Open Food Facts contributors (ODbL) and USDA FoodData Central.", Modifier.padding(vertical = 8.dp)) }
    }
}

/** "Look up “daves hot chicken slider” online" — sends just the search text to Gemini, which reads the chain's published nutrition. */
@Composable
private fun LookUpRow(q: String, busy: Boolean, configured: Boolean, on: Boolean, onClick: () -> Unit) {
    if (!on) return // AI is off, so there is nothing to offer
    SteadyCard(Modifier.padding(vertical = 6.dp), tint = Tints.workout, onClick = if (busy) null else onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Default.TravelExplore, null, tint = Tints.workout)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (busy) "Looking up “$q”…" else "Look up “$q” online", fontWeight = FontWeight.SemiBold, maxLines = 2)
                Dim(if (configured) "For restaurants and chains. Uses their published nutrition. Only this text goes to Google Gemini."
                    else "Restaurants and chains need a free Gemini key.")
            }
        }
    }
}

@Composable
private fun FoodRow(item: FoodItem, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).padding(end = 0.dp)) { Surface(color = Tints.density(item.density?.raw), shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxSize()) {} }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, maxLines = 2)
            val pg = item.portionGrams
            val line = if (pg != null) "${item.calories(pg)} cal · ${if (item.proteinUnknown) "protein not listed" else "${item.protein(pg)} g protein"} per ${item.portionDescription ?: "${fmt(pg, 0)} g serving"}"
                else "${item.kcal100.roundToIntSwift()} cal · ${if (item.proteinUnknown) "protein not listed" else "${fmt(item.protein100)} g protein"} per 100 g" + (item.portionDescription?.let { " · serving $it" } ?: "")
            Dim(line + if (item.source == "usda") " · USDA" else "")
        }
    }
}

/** ¼ ⅓ ½ ⅔ ¾ for the common fractions; plain numbers otherwise. */
fun fmtAmount(v: Double): String {
    val whole = kotlin.math.floor(v + 1e-9).toLong()
    val frac = v - whole
    val glyph = listOf(0.25 to "¼", 1.0 / 3 to "⅓", 0.5 to "½", 2.0 / 3 to "⅔", 0.75 to "¾").firstOrNull { kotlin.math.abs(it.first - frac) < 0.01 }?.second
    return when {
        frac < 0.01 -> whole.toString()
        glyph != null -> (if (whole > 0) "$whole" else "") + glyph
        else -> numberText(v) // 0.8, not 0.80
    }
}

/**
 * Portion picker with units. Opens on the portion you logged [last] time. For a new food: ONE SERVING when the food has one ("1 tortilla (45 g)"), otherwise in the unit
 * you used last time for this food (meat in oz, rice in cups…). Switching units converts the amount. Always logs grams.
 */
@Composable
fun PortionPicker(item: FoodItem, last: FoodLog?, onCancel: () -> Unit, onFix: (() -> Unit)? = null, onLog: (grams: Double, unit: Portions.LoggedUnit?) -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onCancel)
    val ctx = LocalContext.current
    val memory = remember { UnitMemory(ctx) }
    val serving = remember(item) { item.serving }
    val units = remember(item) { Portions.units(serving, item.servingOnly) }
    val start = remember(item) {
        val remembered = memory.get(item.name)
        last?.let { Portions.lastPortion(it, units, serving, remembered) }
            ?: Portions.defaultUnit(item.name, units, remembered).let { it to Portions.defaultAmount(it) }
    }
    var unit by remember(item) { mutableStateOf(start.first) }
    var amount by remember(item) { mutableStateOf<Double?>(start.second) }
    // Scrolls on its own so the Amount field can always be brought into view above the keyboard.
    SteadyCard(Modifier.verticalScroll(rememberScrollState())) {
        Text(item.name, fontWeight = FontWeight.Bold)
        val sg = serving?.grams
        if (sg != null && !item.servingOnly) Dim("1 serving = ${item.portionDescription ?: "${fmt(sg, 0)} g"}")
        if (units.size > 1) ChoiceChips(units, unit, { Portions.unitLabel(it, serving) }) { u ->
            if (u != unit) { amount = Portions.convert(amount ?: 0.0, unit, u, serving); unit = u }
        }
        val label = Portions.unitLabel(unit, serving)
        NumberField("Amount", amount, { amount = it }, suffix = label)
        ChoiceChips(Portions.quickAmounts(unit), amount, { fmtAmount(it) }) { amount = it }
        val g = Portions.grams(amount ?: 0.0, unit, serving) ?: 0.0
        Text("${item.calories(g)} cal · ${item.protein(g)} g protein" + if (!item.servingOnly && unit != PortionUnit.GRAM && g > 0) " · ${fmt(g, 0)} g" else "", fontWeight = FontWeight.SemiBold)
        val f = item.facts(g)
        Dim("${fmt(f.carbsGrams, 0)} g carbs · ${fmt(f.fatGrams, 0)} g fat · ${fmt(f.sodiumMg, 0)} mg sodium")
        if (item.proteinUnknown) Dim("This product doesn't list protein, so it's logged as unknown, not zero.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCancel, Modifier.weight(1f)) { Text("Back") }
            Button(onClick = { memory.set(item.name, unit); onLog(g, Portions.loggedUnit(unit, serving)) }, Modifier.weight(1f), enabled = g > 0) { Text("Log") }
        }
        onFix?.let { TextButton(onClick = it) { Text("Doesn't match the package? Photograph the label") } }
    }
}

/** Remembers the unit you last logged each food in (device-local convenience, not journal data). */
class UnitMemory(context: android.content.Context) {
    private val prefs = context.getSharedPreferences("steady_portion_units", android.content.Context.MODE_PRIVATE)
    private fun key(name: String) = name.trim().lowercase()
    fun get(name: String) = PortionUnit.from(prefs.getString(key(name), null))
    fun set(name: String, unit: PortionUnit) { prefs.edit().putString(key(name), unit.raw).apply() }
}

@Composable
private fun AIGate(vm: AppViewModel, content: @Composable (Gemini) -> Unit) {
    val gemini = vm.gemini; val s by vm.settings.collectAsState()
    if (!s.useAI) { EmptyState("AI is off", "Reading photos and recipe links needs Gemini. Everything else here works without it.", "Turn it on" to { vm.updateSettings { it.copy(useAI = true) } }); return }
    if (!gemini.isConfigured) {
        var ok by remember { mutableStateOf(false) }
        if (!ok) { Column(Modifier.verticalScroll(rememberScrollState())) { KeySetup(vm) { ok = true }; Dim("Everything else here works without a key.") }; return }
    }
    content(gemini)
}

/** Works without a key too: then the numbers come from your own foods and public databases. */
@Composable
private fun DescribePath(vm: AppViewModel, g: SteadyGraph, start: String, onItems: (Estimate) -> Unit) {
    var text by rememberSaveable { mutableStateOf(start) }; var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }; var setup by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope(); val s by vm.settings.collectAsState(); val ready = remember(s.useAI, setup) { vm.gemini.isConfigured }
    if (setup) { Column(Modifier.verticalScroll(rememberScrollState())) { KeySetup(vm) { setup = false }; TextButton(onClick = { setup = false }) { Text("Back") } }; return }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp), label = { Text("What did you eat?") }, placeholder = { Text("Two scrambled eggs, a slice of sourdough with butter, black coffee") })
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        PrimaryButton(if (busy) "Working it out…" else "Estimate", Modifier.fillMaxWidth(), text.isNotBlank() && !busy) { busy = true; error = null; scope.launch {
            try { onItems(Estimate(MealEstimates.describe(vm.gemini, text.trim(), MealEstimates.history(g)), text.trim())) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: MealEstimates.NoMatch) { error = e.message } catch (e: Exception) { error = Gemini.userMessage(e) }
            busy = false } }
        Dim(if (ready) "Your keyboard's microphone works here. Only this text goes to Google Gemini." else "The numbers come from your own foods and public databases. Only the names of the foods are looked up.")
        if (!ready && s.useAI) TextButton(onClick = { setup = true }, contentPadding = PaddingValues(0.dp)) { Text("Set up Gemini for restaurant meals and photos") }
    }
}

@Composable
private fun PhotoPath(vm: AppViewModel, g: SteadyGraph, onItems: (Estimate) -> Unit) = AIGate(vm) { gemini ->
    val ctx = LocalContext.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var notes by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // Food photos for estimation are a separate, transient path from private progress photos (spec §9.1).
    // Decoded downscaled: a full-resolution photo can be 200 MB as a bitmap and crash the screen.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { bitmap = decodeScaledBitmap(ctx, it) ?: run { error = "Couldn't open that photo."; null } }
    }
    // Requests camera permission first — launching the camera without it threw SecurityException (the crash).
    val takePhoto = rememberCameraCapture(onError = { error = it }) { f -> bitmap = decodeScaledBitmap(f); f.delete(); if (bitmap == null) error = "Couldn't read that photo." }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = takePhoto, Modifier.weight(1f)) { Icon(Icons.Default.PhotoCamera, null); Text(" Camera") }
        OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.weight(1f)) { Icon(Icons.Default.Image, null); Text(" Choose") }
    }
    bitmap?.let { androidx.compose.foundation.Image(it.asImageBitmap(), "Selected food photo", Modifier.fillMaxWidth().height(200.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit) }
    OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Anything the photo can't show (optional)") })
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = { val b = bitmap ?: return@Button; busy = true; error = null; scope.launch {
        try { onItems(Estimate(MealEstimates.describe(gemini, notes.trim(), MealEstimates.history(g), photo = b))) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = if (e is AIError.BadResponse) "Steady couldn't find food in that photo. Try another angle, or describe it instead." else if (e is MealEstimates.NoMatch) e.message else Gemini.userMessage(e) }
        busy = false } }, enabled = bitmap != null && !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Reading the plate…" else "Estimate") }
}


@Composable
private fun RecipePath(vm: AppViewModel, g: SteadyGraph, onItems: (Estimate) -> Unit) = AIGate(vm) { gemini ->
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<com.hunter.steady.platform.RecipeBreakdown?>(null) }
    var servings by remember { mutableDoubleStateOf(1.0) }
    val scope = rememberCoroutineScope()
    val r = result
    if (r != null) {
        SteadyCard {
            Text(r.name, fontWeight = FontWeight.Bold)
            Dim("Makes ${fmt(r.servings)} servings · ${r.items.sumOf { it.calories }} cal total")
            val ingredients = remember(r) { r.items.map { Kitchen.ingredient(it.name, it.assumed, it.grams) } }
            IngredientRows(ingredients)
            Stepper("Servings you ate", fmt(servings, 2), { if (servings > 0.25) servings -= 0.25 }, { servings += 0.25 })
            val f = servings / r.servings
            Text("${(r.items.sumOf { it.calories } * f).roundToIntSwift()} cal for your portion")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    // Save the whole recipe to the library (batch total stored once; per-serving derived).
                    vm.mutate { graph ->
                        // Already saved. One from before amounts were kept gains them.
                        graph.savedMeals.firstOrNull { it.inLibrary && it.sourceURL == url.trim() }?.let { old -> if (old.ingredients.isEmpty()) { old.ingredients = ingredients; old.noteEdited() }; return@mutate }
                        val m = SavedMeal(name = r.name, createdAt = vm.tc.now(), servings = r.servings, sourceURL = url.trim(), origin = RecipeOrigin.IMPORTED)
                        m.ensureUID(); m.ingredients = ingredients; r.items.forEachIndexed { i, it -> m.items.add(SavedMealItem(name = it.name, orderIndex = i, calories = it.calories, proteinGrams = it.protein, grams = it.grams, source = "ai", density = it.density, facts = it.facts)) }
                        graph.savedMeals.add(m)
                    }; vm.messages.post("Saved to your library")
                }, Modifier.weight(1f)) { Text("Save recipe") }
                Button(onClick = { onItems(Estimate(r.items.map { it.copy(calories = (it.calories * f).roundToIntSwift(), protein = (it.protein * f).roundToIntSwift(), grams = it.grams?.let { g -> g * f }, facts = it.facts.scaled(f)) }, r.assumed)) }, Modifier.weight(1f)) { Text("Review & log") }
            }
        }
        return@AIGate
    }
    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Recipe website or YouTube link") }, singleLine = true)
    Dim("The link goes to Google Gemini, which reads the page. How many servings it makes sets your portion.")
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = { busy = true; error = null; scope.launch {
        try { val b = gemini.recipeBreakdown(url); result = b; servings = 1.0 }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = Gemini.userMessage(e) }
        busy = false } }, enabled = Gemini.validLink(url) != null && !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Reading the recipe…" else "Import") }
}

@Composable
private fun SavedPath(vm: AppViewModel, g: SteadyGraph, meal: Meal?, onLog: (List<FoodLog>) -> Unit) {
    val now = vm.tc.now()
    var portionFor by remember { mutableStateOf<SavedMeal?>(null) }
    var renaming by remember { mutableStateOf<SavedMeal?>(null) }
    var deleting by remember { mutableStateOf<SavedMeal?>(null) }
    val sm = portionFor
    if (sm != null) { SavedMealPortion(sm, onBack = { portionFor = null }) { servings -> onLog(sm.makeLogs(servings, meal, now)) }; return }
    val library = g.savedMeals.filter { it.inLibrary }.sortedBy { it.name.lowercase() }
    LazyColumn {
        if (library.isEmpty()) item { EmptyState("No saved meals yet", "On any day, open a meal's menu and choose Save as meal. Then log all or part of it from here.") }
        items(library, key = { it.id }) { m ->
            Row(Modifier.fillMaxWidth().clickable { portionFor = m }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.name, fontWeight = FontWeight.SemiBold)
                    Dim(m.servingSummary)
                    if (m.items.size > 1) Dim(m.orderedItems.joinToString(", ") { it.name }, Modifier.padding(end = 8.dp))
                }
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Options for ${m.name}") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Rename") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; renaming = m })
                        DropdownMenuItem({ Text("Delete") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { menu = false; deleting = m })
                    }
                }
            }
        }
    }
    renaming?.let { m ->
        NameDialog(title = "Rename meal", initial = m.name, confirm = "Save", onDismiss = { renaming = null }) { name ->
            vm.mutate { gr -> gr.savedMeals.firstOrNull { it.id == m.id }?.let { it.name = name; it.noteEdited() } }; renaming = null
        }
    }
    deleting?.let { m ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete \"${m.name}\"?") },
            text = { Text("It's removed from Saved meals. Days you already logged it on keep their entries.") },
            confirmButton = { TextButton(onClick = { vm.mutate { gr -> gr.savedMeals.removeAll { it.id == m.id } }; deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}

/**
 * How much of a saved meal you ate. For a plain saved meal (1 serving) the choices are fractions of the whole meal —
 * eat half, log ½. For a batch recipe they're servings of the batch.
 */
@Composable
private fun SavedMealPortion(sm: SavedMeal, onBack: () -> Unit, onLog: (Double) -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    val batch = sm.servings > 1
    var amount by remember(sm.id) { mutableStateOf<Double?>(1.0) }
    SteadyCard(Modifier.verticalScroll(rememberScrollState())) {
        Text(sm.name, fontWeight = FontWeight.Bold); Dim(sm.servingSummary)
        Text(if (batch) "Servings you ate" else "How much of it did you eat?")
        val chips = if (batch) listOf(0.5, 1.0, 1.5, 2.0, 3.0) else listOf(0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75, 1.0, 1.5, 2.0)
        ChoiceChips(chips, amount, { if (!batch && it == 1.0) "All of it" else fmtAmount(it) }) { amount = it }
        NumberField(if (batch) "Servings" else "Portion of the meal (1 = all of it)", amount, { amount = it })
        val a = amount ?: 0.0
        Text("${(sm.caloriesPerServing * a).roundToIntSwift()} cal · ${(sm.proteinPerServing * a).roundToIntSwift()} g protein", fontWeight = FontWeight.SemiBold)
        if (batch) Dim("${fmt(sm.percent(a), 0)}% of the batch")
        if (sm.items.size > 1) Dim("Logs each item at ${fmtAmount(a)}×: " + sm.orderedItems.joinToString(", ") { it.name })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack, Modifier.weight(1f)) { Text("Back") }
            Button(onClick = { onLog(a) }, Modifier.weight(1f), enabled = a > 0) { Text("Log") }
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, detail: String? = null, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column {
            detail?.let { Dim(it); Spacer(Modifier.height(8.dp)) }
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        }
    }, confirmButton = { TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun RecentRow(f: FoodLog, onPick: () -> Unit, onRelog: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onPick).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(f.name); Dim("${f.calories} cal · ${f.proteinGrams} g protein" + (f.grams?.let { " · ${fmt(it, 0)} g" } ?: "")) }
        IconButton(onClick = onRelog) { Icon(Icons.Default.AddCircleOutline, "Log ${f.name} again, same portion") }
    }
}

/**
 * Custom food: nutrition is per serving ("1 tortilla"), optionally with that serving's weight so it can also be logged
 * by grams/oz later. Logging auto-saves it to My foods (updating, not duplicating, a food with the same name).
 */
@Composable
private fun CustomPath(vm: AppViewModel, g: SteadyGraph, start: CustomStart, onLog: (FoodLog, (SteadyGraph) -> Unit) -> Unit) {
    var name by remember { mutableStateOf(start.name) }
    var servingLabel by remember { mutableStateOf("") }
    var cal by remember { mutableStateOf<Double?>(null) }; var protein by remember { mutableStateOf<Double?>(null) }
    var grams by remember { mutableStateOf<Double?>(null) }; var carbs by remember { mutableStateOf<Double?>(null) }
    var fat by remember { mutableStateOf<Double?>(null) }; var fiber by remember { mutableStateOf<Double?>(null) }
    var sodium by remember { mutableStateOf<Double?>(null) }; var sugar by remember { mutableStateOf<Double?>(null) }
    var eaten by remember { mutableStateOf<Double?>(1.0) }
    // What a label lists beyond the fields shown here is kept with the food.
    var rest by remember { mutableStateOf(NutritionFacts()) }
    var reading by remember { mutableStateOf(false) }; var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    fun read(b: Bitmap?) { if (b == null) { status = "Couldn't open that photo."; return }; reading = true; status = null; scope.launch {
        val l = try { LabelReader.read(b) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        reading = false
        if (l == null) { status = "Couldn't read a nutrition label there. Fill the frame with the panel, hold it flat, and try again."; return@launch }
        cal = l.calories.toDouble(); protein = l.protein; grams = l.grams; carbs = l.facts.carbsGrams; fat = l.facts.fatGrams; fiber = l.facts.fiberGrams; sodium = l.facts.sodiumMg; sugar = l.facts.sugarGrams; rest = l.facts
        if (l.per100g) servingLabel = "100 g"
        status = if (l.looksOff) "Some of these don't add up. Check them against the label." else if (l.per100g) "Read from the label, per 100 g. Check it, then name it." else "Read from the label. Check it, then name it."
    } }
    val snap = rememberCameraCapture(onError = { status = it }) { f -> val b = decodeScaledBitmap(f, 2000); f.delete(); read(b) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { read(decodeScaledBitmap(ctx, it, 2000)) } }
    LaunchedEffect(Unit) { if (start.camera) snap() }
    val mine = MyFoods.all(g)
    fun load(m: SavedMeal) {
        val it = m.items.firstOrNull() ?: return
        name = m.name; servingLabel = m.notes?.removePrefix("1 ")?.takeIf { s -> s != "serving" } ?: ""
        cal = it.calories.toDouble(); protein = it.proteinGrams.toDouble(); grams = it.grams
        carbs = it.facts.carbsGrams; fat = it.facts.fatGrams; fiber = it.facts.fiberGrams; sodium = it.facts.sodiumMg; sugar = it.facts.sugarGrams; rest = it.facts
        eaten = 1.0
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = snap, Modifier.weight(1f), enabled = !reading) { Icon(Icons.Default.PhotoCamera, null, Modifier.size(18.dp)); Text(if (reading) "  Reading…" else "  Scan the label") }
            OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.weight(1f), enabled = !reading) { Text("Choose a photo") }
        }
        Dim("Fills in the numbers from a Nutrition Facts panel. It's read on this phone and not kept.")
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Tints.warn) }
        if (start.barcode != null) Dim("Steady will know barcode ${start.barcode} next time.")
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        val existing = mine.firstOrNull { it.name.equals(name.trim(), true) }
        if (existing != null) Dim("Updates \"${existing.name}\" in My foods.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(servingLabel, { servingLabel = it }, Modifier.weight(1f), label = { Text("Serving") }, placeholder = { Text("tortilla, scoop, bar…") }, singleLine = true)
            NumberField("Weighs (optional)", grams, { grams = it }, Modifier.weight(1f), suffix = "g")
        }
        Dim("The numbers below are for one serving. With its weight, you can log it in grams or ounces later.")
        NumberField("Calories", cal, { cal = it }, decimals = false); NumberField("Protein", protein, { protein = it }, suffix = "g")
        NumberField("Carbs (optional)", carbs, { carbs = it }, suffix = "g"); NumberField("Fat (optional)", fat, { fat = it }, suffix = "g")
        NumberField("Fiber (optional)", fiber, { fiber = it }, suffix = "g"); NumberField("Sugar (optional)", sugar, { sugar = it }, suffix = "g")
        NumberField("Sodium (optional)", sodium, { sodium = it }, suffix = "mg")
        NumberField("Servings you ate", eaten, { eaten = it })
        ChoiceChips(listOf(0.5, 1.0, 1.5, 2.0, 3.0), eaten, { fmtAmount(it) }) { eaten = it }
        val anyMissing = listOf(carbs, fat, fiber, sodium, sugar).any { it == null }
        Button(onClick = {
            val perCal = (cal ?: 0.0).roundToIntSwift(); val perProtein = (protein ?: 0.0).roundToIntSwift()
            val facts = rest.copy(carbsGrams = carbs ?: 0.0, fatGrams = fat ?: 0.0, fiberGrams = fiber ?: 0.0, sodiumMg = sodium ?: 0.0, sugarGrams = sugar ?: 0.0)
            val n = name.trim(); val x = eaten ?: 1.0; val gr = grams?.takeIf { it > 0 }; val label = servingLabel.trim()
            val food = FoodLog(name = n, calories = (perCal * x).roundToIntSwift(), proteinGrams = (perProtein * x).roundToIntSwift(), grams = gr?.let { it * x },
                source = "custom", density = FoodDensity.of(perCal, gr)?.raw, createdAt = vm.tc.now(), partialNutrition = anyMissing, facts = facts.scaled(x))
            onLog(food) { graph -> MyFoods.save(graph, n, label, gr, perCal, perProtein, facts, anyMissing, vm.tc.now(), start.barcode) }
        }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && cal != null && (eaten ?: 0.0) > 0) { Text("Save & log") }
        if (mine.isNotEmpty()) {
            SectionHeader("My foods", Icons.Default.Kitchen)
            Dim("Tap one to edit it. They also come up in Search.")
            mine.forEach { m ->
                Row(Modifier.fillMaxWidth().clickable { load(m) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(m.name); Dim("${m.items.first().calories} cal per ${m.notes ?: "serving"}") }
                    IconButton(onClick = { vm.mutate { gr -> gr.savedMeals.removeAll { it.id == m.id } } }) { Icon(Icons.Default.Delete, "Delete ${m.name} from My foods") }
                }
            }
        }
    }
}

@Composable
private fun QuickAddPath(onAdd: (Int, Int) -> Unit) {
    var cal by remember { mutableStateOf<Double?>(null) }; var protein by remember { mutableStateOf<Double?>(null) }
    Dim("Adds to the day's totals without a food entry, for when you only know the numbers.")
    NumberField("Calories", cal, { cal = it }, decimals = false); NumberField("Protein", protein, { protein = it }, suffix = "g")
    Button(onClick = { onAdd((cal ?: 0.0).roundToIntSwift(), (protein ?: 0.0).roundToIntSwift()) }, Modifier.fillMaxWidth(), enabled = (cal ?: 0.0) > 0 || (protein ?: 0.0) > 0) { Text("Add") }
}
