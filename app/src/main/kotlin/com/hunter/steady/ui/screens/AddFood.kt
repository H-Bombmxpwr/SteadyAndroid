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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.platform.AIError
import com.hunter.steady.platform.Gemini
import com.hunter.steady.platform.MealItem
import com.hunter.steady.platform.OpenFoodFacts
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.Tints
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(title = { Text(title) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        actions = actions, colors = TopAppBarDefaults.topAppBarColors(containerColor = LocalSteady.current.background))
}

private enum class FoodPath(val label: String) { SEARCH("Search"), SCAN("Scan"), DESCRIBE("Describe"), PHOTO("Photo"), RECIPE("Recipe link"),
    SAVED("Saved & recent"), CUSTOM("Custom"), QUICK("Quick add") }

@Composable
fun AddFoodScreen(vm: AppViewModel, g: SteadyGraph, date: LocalDate, initialMeal: Meal?, close: () -> Unit) {
    val plan = g.plan!!
    val suggested = remember { initialMeal ?: plan.suggestedMeal(plan.dayLog(date), vm.tc.now(), vm.tc) }
    var meal by remember { mutableStateOf<Meal?>(suggested) }
    var path by remember { mutableStateOf(FoodPath.SEARCH) }
    var review by remember { mutableStateOf<List<MealItem>?>(null) }
    var reviewNote by remember { mutableStateOf<String?>(null) }
    var reviewGrounded by remember { mutableStateOf<Boolean?>(null) }

    fun log(foods: List<FoodLog>) {
        vm.mutatePlan { p, _ -> p.ensureDay(date).appendFoods(foods, meal, null, vm.tc) }
        vm.messages.post("Logged ${foods.size} item${if (foods.size == 1) "" else "s"}")
        close()
    }

    Scaffold(topBar = { BackTopBar("Add food", close) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp)) {
            Text("Meal", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(Meal.entries, meal, { it.label }) { meal = it }
            Spacer(Modifier.height(8.dp))
            val r = review
            if (r != null) {
                ReviewItems(r, reviewNote, reviewGrounded, onChange = { review = it }, onLog = { items -> log(items.map { it.toLog(meal, vm.tc.now()) }) },
                    onCancel = { review = null })
                return@Column
            }
            ScrollableTabRow(selectedTabIndex = path.ordinal, edgePadding = 0.dp) {
                FoodPath.entries.forEach { p -> Tab(selected = p == path, onClick = { path = p }, text = { Text(p.label) }) }
            }
            Spacer(Modifier.height(8.dp))
            val onItems: (List<MealItem>, String?, Boolean?) -> Unit = { items, note, grounded -> review = items; reviewNote = note; reviewGrounded = grounded }
            when (path) {
                FoodPath.SEARCH -> SearchPath(vm) { item, grams -> log(listOf(item.toLog(grams, meal, "off", vm.tc.now()))) }
                FoodPath.SCAN -> BarcodePath(vm) { item, grams -> log(listOf(item.toLog(grams, meal, "barcode", vm.tc.now()))) }
                FoodPath.DESCRIBE -> DescribePath(vm, onItems)
                FoodPath.PHOTO -> PhotoPath(vm, onItems)
                FoodPath.RECIPE -> RecipePath(vm, g, onItems)
                FoodPath.SAVED -> SavedPath(vm, g, meal) { foods -> log(foods) }
                FoodPath.CUSTOM -> CustomPath(vm) { log(listOf(it)) }
                FoodPath.QUICK -> QuickAddPath { cal, protein ->
                    vm.mutatePlan { p, _ -> val d = p.ensureDay(date); d.caloriesEaten += cal; d.proteinGrams += protein }; close()
                }
            }
        }
    }
}

@Composable
private fun ReviewItems(items: List<MealItem>, note: String?, grounded: Boolean?, onChange: (List<MealItem>) -> Unit, onLog: (List<MealItem>) -> Unit, onCancel: () -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            if (grounded != null) AssistChip(onClick = {}, label = { Text(if (grounded) "Looked up" else "Best guess") },
                leadingIcon = { Icon(if (grounded) Icons.Default.Verified else Icons.Default.Psychology, null, tint = if (grounded) Tints.supplement else Tints.warn) })
            note?.takeIf { it.isNotBlank() }?.let { Dim(it) }
            Dim("Review before logging — edit any number, or remove an item.")
        }
        items(items.size) { i ->
            val it = items[i]
            SteadyCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(it.name, fontWeight = FontWeight.SemiBold)
                        if (it.assumed.isNotBlank()) Dim(it.assumed)
                    }
                    IconButton(onClick = { onChange(items.filterIndexed { j, _ -> j != i }) }) { Icon(Icons.Default.Delete, "Remove ${it.name}") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Calories", it.calories.toDouble(), { v -> v?.let { c -> onChange(items.toMutableList().also { l -> l[i] = it.copy(calories = c.roundToIntSwift()) }) } }, Modifier.weight(1f), decimals = false)
                    NumberField("Protein g", it.protein.toDouble(), { v -> v?.let { p -> onChange(items.toMutableList().also { l -> l[i] = it.copy(protein = p.roundToIntSwift()) }) } }, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(0.5, 0.75, 1.25, 1.5).forEach { f ->
                        TextButton(onClick = { onChange(items.toMutableList().also { l -> l[i] = it.copy(calories = (it.calories * f).roundToIntSwift(),
                            protein = (it.protein * f).roundToIntSwift(), grams = it.grams?.let { g -> g * f }, facts = it.facts.scaled(f)) }) }) { Text("×${fmt(f, 2)}") }
                    }
                }
                Dim("${fmt(it.facts.carbsGrams, 0)} g carbs · ${fmt(it.facts.fatGrams, 0)} g fat · ${fmt(it.facts.fiberGrams, 0)} g fiber · ${fmt(it.facts.sodiumMg, 0)} mg sodium")
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCancel, Modifier.weight(1f)) { Text("Discard") }
                Button(onClick = { onLog(items) }, Modifier.weight(1f), enabled = items.isNotEmpty()) { Text("Log ${items.sumOf { it.calories }} cal") }
            }
        }
    }
}

@Composable
private fun SearchPath(vm: AppViewModel, onLog: (FoodItem, Double) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<FoodItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<FoodItem?>(null) }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = emptyList(); error = null; return@LaunchedEffect }
        kotlinx.coroutines.delay(450) // debounce; a newer keystroke cancels this effect
        loading = true; error = null
        try { results = OpenFoodFacts.search(query.trim()) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; error = e.message }
        loading = false
    }
    val p = picked
    if (p != null) { PortionPicker(p, onCancel = { picked = null }) { grams -> onLog(p, grams) }; return }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search foods") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true)
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(it, color = MaterialTheme.colorScheme.error); TextButton(onClick = { val q = query; query = ""; query = q }) { Text("Retry") } }
    Dim("Data © Open Food Facts contributors, ODbL.")
    LazyColumn { items(results) { item -> FoodRow(item) { picked = item } } }
}

@Composable
private fun FoodRow(item: FoodItem, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).padding(end = 0.dp)) { Surface(color = Tints.density(item.density?.raw), shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxSize()) {} }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, maxLines = 2)
            Dim("${item.kcal100.roundToIntSwift()} cal · ${if (item.proteinUnknown) "protein not listed" else "${fmt(item.protein100)} g protein"} per 100 g" + (item.portionDescription?.let { " · serving $it" } ?: ""))
        }
    }
}

@Composable
fun PortionPicker(item: FoodItem, onCancel: () -> Unit, onLog: (Double) -> Unit) {
    var grams by remember { mutableStateOf<Double?>(item.portionGrams ?: 100.0) }
    SteadyCard {
        Text(item.name, fontWeight = FontWeight.Bold)
        NumberField("Portion", grams, { grams = it }, suffix = "g")
        ChoiceChips(listOf(30.0, 50.0, 100.0, 150.0, 200.0, 250.0), grams, { "${fmt(it)} g" }) { grams = it }
        val g = grams ?: 0.0
        Text("${item.calories(g)} cal · ${item.protein(g)} g protein", fontWeight = FontWeight.SemiBold)
        val f = item.facts(g)
        Dim("${fmt(f.carbsGrams, 0)} g carbs · ${fmt(f.fatGrams, 0)} g fat · ${fmt(f.sodiumMg, 0)} mg sodium")
        if (item.proteinUnknown) Dim("This product doesn't list protein — it's logged as unknown, not zero.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCancel, Modifier.weight(1f)) { Text("Back") }
            Button(onClick = { onLog(g) }, Modifier.weight(1f), enabled = g > 0) { Text("Log") }
        }
    }
}

@Composable
private fun AIGate(vm: AppViewModel, content: @Composable (Gemini) -> Unit) {
    val ctx = LocalContext.current
    val gemini = remember { Gemini(ctx) { vm.settings.value } }
    if (!gemini.isConfigured) {
        var ok by remember { mutableStateOf(false) }
        if (!ok) { KeySetup(vm) { ok = true }; Dim("Search, Scan, Saved, Custom and Quick add all work without a key."); return }
    }
    content(gemini)
}

@Composable
private fun DescribePath(vm: AppViewModel, onItems: (List<MealItem>, String?, Boolean?) -> Unit) = AIGate(vm) { gemini ->
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp), label = { Text("Describe your meal") },
        placeholder = { Text("e.g. two scrambled eggs, a slice of sourdough with butter, black coffee") })
    Dim("Tip: use your keyboard's microphone to dictate. Only this text is sent to Google Gemini.")
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = { busy = true; error = null; scope.launch {
        try { val r = gemini.mealBreakdown(text.trim()); onItems(r.items, r.assumed, r.grounded) } catch (e: AIError) { error = e.message }
        busy = false } }, enabled = text.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Estimating…" else "Estimate") }
}

@Composable
private fun PhotoPath(vm: AppViewModel, onItems: (List<MealItem>, String?, Boolean?) -> Unit) = AIGate(vm) { gemini ->
    val ctx = LocalContext.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var notes by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // Food photos for estimation are a separate, transient path from private progress photos (spec §9.1).
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { bitmap = runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, it)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE } }.getOrNull() }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { b -> if (b != null) bitmap = b }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { camera.launch(null) }, Modifier.weight(1f)) { Icon(Icons.Default.PhotoCamera, null); Text(" Camera") }
        OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.weight(1f)) { Icon(Icons.Default.Image, null); Text(" Choose") }
    }
    bitmap?.let { androidx.compose.foundation.Image(it.asImageBitmap(), "Selected food photo", Modifier.fillMaxWidth().height(200.dp)) }
    OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Anything the photo can't show (optional)") })
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = { val b = bitmap ?: return@Button; busy = true; error = null; scope.launch {
        try { val r = gemini.mealBreakdown(b, notes); onItems(r.items, r.assumed, r.grounded) }
        catch (e: AIError) { error = if (e is AIError.BadResponse) "Steady couldn't find food in that photo. Try another angle, or describe it instead." else e.message }
        busy = false } }, enabled = bitmap != null && !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Reading the plate…" else "Estimate") }
}


@Composable
private fun RecipePath(vm: AppViewModel, g: SteadyGraph, onItems: (List<MealItem>, String?, Boolean?) -> Unit) = AIGate(vm) { gemini ->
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
            Stepper("Servings you ate", fmt(servings, 2), { if (servings > 0.25) servings -= 0.25 }, { servings += 0.25 })
            val f = servings / r.servings
            Text("${(r.items.sumOf { it.calories } * f).roundToIntSwift()} cal for your portion")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    // Save the whole recipe to the library (batch total stored once; per-serving derived).
                    vm.mutate { graph ->
                        val m = SavedMeal(name = r.name, createdAt = vm.tc.now(), servings = r.servings, sourceURL = url.trim(), origin = RecipeOrigin.IMPORTED)
                        m.ensureUID(); r.items.forEachIndexed { i, it -> m.items.add(SavedMealItem(name = it.name, orderIndex = i, calories = it.calories, proteinGrams = it.protein, grams = it.grams, source = "ai", density = it.density, facts = it.facts)) }
                        graph.savedMeals.add(m)
                    }; vm.messages.post("Saved to your library")
                }, Modifier.weight(1f)) { Text("Save recipe") }
                Button(onClick = { onItems(r.items.map { it.copy(calories = (it.calories * f).roundToIntSwift(), protein = (it.protein * f).roundToIntSwift(), grams = it.grams?.let { g -> g * f }, facts = it.facts.scaled(f)) }, r.assumed, null) }, Modifier.weight(1f)) { Text("Review & log") }
            }
        }
        return@AIGate
    }
    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Recipe website or YouTube link") }, singleLine = true)
    Dim("The link is sent to Google Gemini, which reads the page. The recipe's yield is used to scale to what you ate.")
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = { busy = true; error = null; scope.launch {
        try { val b = gemini.recipeBreakdown(url); result = b; servings = 1.0 } catch (e: AIError) { error = e.message }
        busy = false } }, enabled = Gemini.validLink(url) != null && !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Reading the recipe…" else "Import") }
}

@Composable
private fun SavedPath(vm: AppViewModel, g: SteadyGraph, meal: Meal?, onLog: (List<FoodLog>) -> Unit) {
    val plan = g.plan!!
    val now = vm.tc.now()
    val recents = plan.days.sortedByDescending { it.date }.take(30).flatMap { it.foods }.distinctBy { it.name.lowercase() }
    val favorites = recents.filter { it.favorite }
    var servingsFor by remember { mutableStateOf<SavedMeal?>(null) }
    val sm = servingsFor
    if (sm != null) {
        var servings by remember(sm) { mutableDoubleStateOf(1.0) }
        SteadyCard {
            Text(sm.name, fontWeight = FontWeight.Bold); Dim(sm.servingSummary)
            Stepper("Servings", fmt(servings, 2), { if (servings > 0.25) servings -= 0.25 }, { servings += 0.25 })
            Dim("${fmt(sm.percent(servings), 0)}% of the batch · ${(sm.caloriesPerServing * servings).roundToIntSwift()} cal")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { servingsFor = null }, Modifier.weight(1f)) { Text("Back") }
                Button(onClick = { onLog(sm.makeLogs(servings, meal, now)) }, Modifier.weight(1f)) { Text("Log") }
            }
        }
        return
    }
    LazyColumn {
        if (favorites.isNotEmpty()) { item { SectionHeader("Favorites", Icons.Default.Star) }
            items(favorites) { f -> RecentRow(f) { onLog(listOf(f.copyLog().also { it.createdAt = now; it.eatenAt = null; it.planningOpID = null; it.favorite = false })) } } }
        val library = g.savedMeals.filter { it.inLibrary }
        item { SectionHeader("Saved meals & recipes", Icons.Default.Bookmark) }
        if (library.isEmpty()) item { Dim("Save a meal from any day's log to re-log it in one tap.") }
        items(library) { m -> Row(Modifier.fillMaxWidth().clickable { servingsFor = m }.padding(vertical = 10.dp)) { Column { Text(m.name); Dim(m.servingSummary) } } }
        item { SectionHeader("Recent", Icons.Default.History) }
        items(recents) { f -> RecentRow(f) { onLog(listOf(f.copyLog().also { it.createdAt = now; it.eatenAt = null; it.planningOpID = null; it.favorite = false })) } }
    }
}

@Composable
private fun RecentRow(f: FoodLog, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        Column { Text(f.name); Dim("${f.calories} cal · ${f.proteinGrams} g protein" + (f.grams?.let { " · ${fmt(it, 0)} g" } ?: "")) }
    }
}

@Composable
private fun CustomPath(vm: AppViewModel, onLog: (FoodLog) -> Unit) {
    var name by remember { mutableStateOf("") }
    var cal by remember { mutableStateOf<Double?>(null) }; var protein by remember { mutableStateOf<Double?>(null) }
    var grams by remember { mutableStateOf<Double?>(null) }; var carbs by remember { mutableStateOf<Double?>(null) }
    var fat by remember { mutableStateOf<Double?>(null) }; var fiber by remember { mutableStateOf<Double?>(null) }
    var sodium by remember { mutableStateOf<Double?>(null) }; var sugar by remember { mutableStateOf<Double?>(null) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        NumberField("Calories", cal, { cal = it }, decimals = false); NumberField("Protein", protein, { protein = it }, suffix = "g")
        NumberField("Portion (optional)", grams, { grams = it }, suffix = "g")
        NumberField("Carbs (optional)", carbs, { carbs = it }, suffix = "g"); NumberField("Fat (optional)", fat, { fat = it }, suffix = "g")
        NumberField("Fiber (optional)", fiber, { fiber = it }, suffix = "g"); NumberField("Sugar (optional)", sugar, { sugar = it }, suffix = "g")
        NumberField("Sodium (optional)", sodium, { sodium = it }, suffix = "mg")
        val anyMissing = listOf(carbs, fat, fiber, sodium, sugar).any { it == null }
        Button(onClick = {
            val c = (cal ?: 0.0).roundToIntSwift()
            onLog(FoodLog(name = name.trim(), calories = c, proteinGrams = (protein ?: 0.0).roundToIntSwift(), grams = grams, source = "custom",
                density = FoodDensity.of(c, grams)?.raw, createdAt = vm.tc.now(), partialNutrition = anyMissing,
                facts = NutritionFacts(carbsGrams = carbs ?: 0.0, fatGrams = fat ?: 0.0, fiberGrams = fiber ?: 0.0, sodiumMg = sodium ?: 0.0, sugarGrams = sugar ?: 0.0)))
        }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && cal != null) { Text("Log") }
    }
}

@Composable
private fun QuickAddPath(onAdd: (Int, Int) -> Unit) {
    var cal by remember { mutableStateOf<Double?>(null) }; var protein by remember { mutableStateOf<Double?>(null) }
    Dim("Adds to the day's totals without a food entry — for when you only know the numbers.")
    NumberField("Calories", cal, { cal = it }, decimals = false); NumberField("Protein", protein, { protein = it }, suffix = "g")
    Button(onClick = { onAdd((cal ?: 0.0).roundToIntSwift(), (protein ?: 0.0).roundToIntSwift()) }, Modifier.fillMaxWidth(), enabled = (cal ?: 0.0) > 0 || (protein ?: 0.0) > 0) { Text("Add") }
}
