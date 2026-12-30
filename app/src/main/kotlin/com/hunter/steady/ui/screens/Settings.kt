package com.hunter.steady.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hunter.steady.SteadyApp
import com.hunter.steady.domain.*
import com.hunter.steady.platform.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.data.AppSettings
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.SteadyIcons
import com.hunter.steady.ui.theme.ThemePalette
import com.hunter.steady.ui.theme.Tints
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch

/** The rows of the Settings menu, and the pages under them. */
enum class SettingsPageId(val label: String, val icon: String, val tint: Color) {
    PROFILE("Profile", "person", Tints.weight), GOALS("Goals & Targets", "target", Tints.food), FOOD("Food", "food", Tints.food), CONNECTIONS("Connections", "link", Tints.supplement),
    TRAINING("Training", "lifting", Tints.workout), BODY("Body & Health", "heart", Tints.photo), APPEARANCE("Appearance", "palette", Tints.weight),
    NOTIFICATIONS("Notifications", "bell", Tints.warn), PRIVACY("Privacy & Data", "health", Tints.water), ABOUT("About", "list", Tints.sleep),
    // Under one of the others.
    MACROS("Macros by Day", "pie", Tints.food), MEALS("Meal Schedule", "recent", Tints.food), ESTIMATES("Estimates & AI", "patterns", Tints.photo), WIDGETS("Widgets", "layers", Tints.sleep);
    companion object { val menu = listOf(PROFILE, GOALS, FOOD, CONNECTIONS, TRAINING, BODY, APPEARANCE, NOTIFICATIONS, PRIVACY, ABOUT) }
}

@Composable
fun SettingsScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit, close: () -> Unit, page: SettingsPageId? = null) {
    // Opened straight onto a page, back leaves; from the menu, back returns to it.
    var path by rememberSaveable { mutableStateOf(listOfNotNull(page?.name)) }
    val p = path.lastOrNull()?.let { SettingsPageId.valueOf(it) }
    fun back() { if (path.size <= (if (page != null) 1 else 0)) close() else path = path.dropLast(1) }
    if (p != null) {
        SkyScaffold(topBar = { BackTopBar(p.label, { back() }) }) { pad ->
            key(p) { LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { SettingsPage(vm, g, p, open) { path = path + it.name } }
            } }
        }
        return
    }
    val profile = g.profile!!; val plan = g.plan!!; val s by vm.settings.collectAsState()
    SkyScaffold(topBar = { BackTopBar("Settings", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { SteadyCard {
                SectionHeader("Mode")
                ChoiceRows(AppMode.entries, profile.mode, { it.label }, { if (it == profile.mode) it.pitch else null }) { m -> vm.mutatePlan { p, gr -> gr.profile?.let { p.switchMode(it, m, vm.tc) } } }
                plan.calorieBudgetOverride?.let { Dim("Using your own budget of $it cal. Change it in Goals & Targets.") }
                if (!profile.mode.includesGeneralHealth) LabeledSwitch("Track general health", profile.generalHealth, { on -> vm.mutate { it.profile?.generalHealth = on } })
                Dim("Switching changes your dashboard and how your targets are worked out from today. Finished days keep the targets they had, and each mode remembers its own pace and budget.")
            } }
            item { SteadyCard { SettingsPageId.menu.forEach { r -> MenuRow(r, summary(r, vm, g, s)) { path = path + r.name } } } }
        }
    }
}

@Composable
private fun MenuRow(page: SettingsPageId, detail: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        SteadyIcon(page.icon, Modifier.size(24.dp)); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(page.label); detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = LocalSteady.current.textDim, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) } }
        Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = LocalSteady.current.textDim)
    }
}

/** What's set now, so you can often check without opening the page. */
private fun summary(page: SettingsPageId, vm: AppViewModel, g: SteadyGraph, s: AppSettings): String? { val plan = g.plan!!; val profile = g.profile!!; return when (page) {
    SettingsPageId.PROFILE -> "${profile.birthDate.year} · ${heightText(profile.heightInches)} · ${profile.activityLevel.label}"
    SettingsPageId.GOALS -> vm.targets(g, vm.today)?.let { "${it.calories} cal · ${it.proteinGrams} g protein · ${plan.enabledGoals.size} goal${if (plan.enabledGoals.size == 1) "" else "s"}" }
    SettingsPageId.FOOD -> "Meals, preferences, estimates"
    SettingsPageId.CONNECTIONS -> listOfNotNull("Health Connect".takeIf { s.healthConnectEnabled }, "training calendar".takeIf { plan.hasTrainingFeed }).ifEmpty { listOf("Health Connect, training calendars") }.joinToString(", ")
    SettingsPageId.TRAINING -> "Sweat, weather, lifting"
    SettingsPageId.BODY -> "Supplements, blood work, cycle, fasting"
    SettingsPageId.APPEARANCE -> "${ThemePalette.from(s.palette).label} · ${s.appearance.replaceFirstChar(Char::uppercase)} · units"
    SettingsPageId.NOTIFICATIONS -> listOf(s.remindersWeighIn, s.remindersWater, s.remindersWorkouts, s.remindersBedtime, s.remindersSupplements, s.remindersStreak).count { it }.let { if (it == 0) "All reminders off" else "$it of 6 reminders on" }
    SettingsPageId.PRIVACY -> "Locks, import, backup, erase"
    else -> null
} }

fun heightText(inches: Double) = if (Units.use.length == LengthUnit.CM) Units.length(inches) else "${(inches / 12).toInt()} ft ${(inches % 12).toInt()} in"

@Composable
private fun SettingsPage(vm: AppViewModel, g: SteadyGraph, page: SettingsPageId, open: (Overlay) -> Unit, go: (SettingsPageId) -> Unit) {
    val plan = g.plan!!; val profile = g.profile!!; val s by vm.settings.collectAsState(); val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    fun edit(change: (Plan) -> Unit) = vm.mutatePlan { p, _ -> change(p) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { when (page) {
        SettingsPageId.PROFILE -> SteadyCard {
            SectionHeader("About you")
            Text("Sex"); ChoiceChips(BiologicalSex.entries, profile.sex, { it.label }) { x -> vm.mutate { it.profile?.sex = x } }
            Stepper("Birth year", "${profile.birthDate.year}", { vm.mutate { it.profile?.let { p -> p.birthDate = p.birthDate.minusYears(1) } } }, { vm.mutate { it.profile?.let { p -> p.birthDate = p.birthDate.plusYears(1) } } })
            val inch = if (Units.use.length == LengthUnit.CM) 1 / 2.54 else 1.0
            Stepper("Height", heightText(profile.heightInches), { vm.mutate { it.profile?.let { p -> p.heightInches -= inch } } }, { vm.mutate { it.profile?.let { p -> p.heightInches += inch } } })
            Text("Activity"); ChoiceRows(ActivityLevel.entries, profile.activityLevel, { it.label }, { it.detail }) { a -> vm.mutate { it.profile?.activityLevel = a } }
        }
        SettingsPageId.GOALS -> {
            val adaptive = CalorieEngine.adaptiveTDEE(profile, plan, vm.tc)
            SteadyCard {
                SectionHeader(if (profile.mode.includesGeneralHealth) "Baseline" else "Goal")
                Typed(plan.startingWeight, { v -> v?.takeIf { it in 50.0..800.0 }?.let { w -> edit { it.startingWeight = w } } }) { v, set -> WeightField("Starting weight", v, set) }
                if (profile.mode.tracksGoalWeight || (profile.mode == AppMode.ATHLETE && !plan.eatAtMaintenance)) {
                    Typed(plan.goalWeight, { v -> v?.takeIf { it in 50.0..800.0 }?.let { w -> edit { it.goalWeight = w } } }) { v, set -> WeightField("Goal weight", v, set) }
                    Text("Pace"); ChoiceChips(if (profile.mode == AppMode.ATHLETE) listOf(0.5, 1.0) else listOf(0.5, 1.0, 1.5, 2.0), plan.paceLbsPerWeek, { Units.pace(it) }) { v -> edit { it.paceLbsPerWeek = v } }
                    if (profile.mode == AppMode.ATHLETE) Dim("Capped at ${Units.weight(1.0)} a week in athlete mode to protect performance and muscle.")
                } else Dim("No deficit in this mode. Your calorie target sits at maintenance, with training-day fuel added on top.")
                if (profile.mode == AppMode.ATHLETE) {
                    LabeledSwitch("Eat at maintenance", plan.eatAtMaintenance, { on -> edit { it.eatAtMaintenance = on; if (!on && it.paceLbsPerWeek !in listOf(0.5, 1.0)) it.paceLbsPerWeek = 0.5 } })
                    LabeledSwitch("Protein at 1 g per lb", plan.proteinPerPoundTarget, { on -> edit { it.proteinPerPoundTarget = on } })
                }
                Text("Streak counts when", Modifier.padding(top = 6.dp)); ChoiceRows(StreakMode.entries, plan.streakMode, { it.label }, { it.detail }) { m -> edit { it.streakMode = m } }
            }
            SteadyCard {
                SectionHeader("Daily goals")
                DailyGoal.entries.forEach { goal -> LabeledSwitch(goal.label, plan.tracks(goal), { on -> edit { it.setTracking(goal, on) } }, goal.detail) }
                Dim("Your daily score and streak count only the goals that are on. The last one stays on.")
            }
            SteadyCard {
                SectionHeader("Daily targets")
                if (profile.mode != AppMode.ATHLETE && plan.fuelTrainingDays) Row { Text("On a rest day", Modifier.weight(1f)); Text("${CalorieEngine.targets(profile, plan, vm.tc).calories} cal", color = LocalSteady.current.textDim) }
                vm.targets(g, vm.today)?.let { t -> Row { Text("Calories today", Modifier.weight(1f)); Text("${t.calories} cal", color = LocalSteady.current.textDim) } }
                LabeledSwitch("Adaptive budget", plan.adaptiveBudget, { on -> edit { it.adaptiveBudget = on } })
                if (plan.adaptiveBudget) Dim(if (adaptive != null) "Learned burn rate: ${adaptive.blended.roundToIntSwift()} cal a day, from ${adaptive.loggedDays} logged days and ${adaptive.spanDays} days of weigh-ins (formula says ${adaptive.formula.roundToIntSwift()})."
                    else "Learning. Needs about two weeks of food logs and weigh-ins.")
                LabeledSwitch("Add training to the budget", plan.fuelTrainingDays, { on -> edit { it.fuelTrainingDays = on } }, "Each workout adds what it burns to its day. Off, your usual exercise is averaged into every day.")
                Typed(plan.calorieBudgetOverride?.toDouble(), { v -> if (v == null || v in 800.0..8000.0) edit { it.calorieBudgetOverride = v?.roundToIntSwift() } }) { v, set -> NumberField("Your own budget (blank: worked out for you)", v, set, suffix = "cal", decimals = false) }
                Stepper("Protein", "${plan.proteinTargetGrams} g", { edit { it.proteinTargetGrams = maxOf(20, it.proteinTargetGrams - 5) } }, { edit { it.proteinTargetGrams += 5 } })
                Stepper("Water", Units.waterGoal(plan.waterGoalOunces), { edit { it.waterGoalOunces = steppedWaterGoal(it.waterGoalOunces, false) } }, { edit { it.waterGoalOunces = steppedWaterGoal(it.waterGoalOunces, true) } })
                Stepper("Water button adds", Units.water(plan.waterStep), { edit { it.waterStep = steppedWaterStep(it.waterStep, false) } }, { edit { it.waterStep = steppedWaterStep(it.waterStep, true) } })
                Stepper("Sleep", sleepText(plan.sleepGoalHours), { edit { it.sleepGoalHours = maxOf(5.0, it.sleepGoalHours - 0.5) } }, { edit { it.sleepGoalHours = minOf(11.0, it.sleepGoalHours + 0.5) } })
                MenuRow(SettingsPageId.MACROS, "Your own carbs and fat, and days that differ") { go(SettingsPageId.MACROS) }
            }
        }
        SettingsPageId.MACROS -> MacroGoalsSettings(vm, g)
        SettingsPageId.MEALS -> SteadyCard {
            plan.orderedMealSlots.forEach { slot ->
                SteadyCard {
                    LabeledSwitch(slot.label, slot.enabled, { on -> vm.mutatePlan { p, _ -> p.mealSlots.firstOrNull { it.id == slot.id }?.enabled = on } })
                    Stepper("Time", ClockText.format(slot.minutesOfDay), { vm.mutatePlan { p, _ -> p.mealSlots.firstOrNull { it.id == slot.id }?.let { val m = maxOf(0, it.minutesOfDay - 15); it.hour = m / 60; it.minute = m % 60 } } },
                        { vm.mutatePlan { p, _ -> p.mealSlots.firstOrNull { it.id == slot.id }?.let { val m = minOf(1439, it.minutesOfDay + 15); it.hour = m / 60; it.minute = m % 60 } } })
                    Stepper("Size (relative)", fmt(slot.share, 2), { vm.mutatePlan { p, _ -> p.mealSlots.firstOrNull { it.id == slot.id }?.let { it.share = maxOf(0.1, it.share - 0.1) } } }, { vm.mutatePlan { p, _ -> p.mealSlots.firstOrNull { it.id == slot.id }?.let { it.share += 0.1 } } })
                }
            }
            Stepper("Pre-session lead", "${plan.preSessionLeadMinutes} min", { vm.mutatePlan { p, _ -> p.preSessionLeadMinutes = maxOf(15, p.preSessionLeadMinutes - 15) } }, { vm.mutatePlan { p, _ -> p.preSessionLeadMinutes = minOf(240, p.preSessionLeadMinutes + 15) } })
        }
        SettingsPageId.FOOD -> {
            SteadyCard { MenuRow(SettingsPageId.MEALS, "When you usually eat, and how big") { go(SettingsPageId.MEALS) }; MenuRow(SettingsPageId.ESTIMATES, if (s.useAI) "On" else "Off") { go(SettingsPageId.ESTIMATES) } }
            SteadyCard {
                var store by remember { mutableStateOf("") }; var dislike by remember { mutableStateOf("") }; var allergy by remember { mutableStateOf("") }
                Text("Stores you shop at"); ChoiceChips(FoodPreferences.COMMON_STORES, null, { (if (it in plan.preferredStores) "✓ " else "") + it }) { st -> vm.mutatePlan { p, _ -> if (st in p.preferredStores) p.preferredStores.remove(st) else p.preferredStores.add(st) } }
                Row { OutlinedTextField(store, { store = it }, Modifier.weight(1f), label = { Text("Other store") }, singleLine = true); TextButton(onClick = { val v = store.trim(); if (v.isNotEmpty()) vm.mutatePlan { p, _ -> p.preferredStores.add(v) }; store = "" }) { Text("Add") } }
                Text("Never suggest (exclusions)"); ChoiceChips(FoodPreferences.COMMON_DISLIKES, null, { (if (it in plan.dislikedFoods) "✓ " else "") + it }) { d -> vm.mutatePlan { p, _ -> if (d in p.dislikedFoods) p.dislikedFoods.remove(d) else p.dislikedFoods.add(d) } }
                Row { OutlinedTextField(dislike, { dislike = it }, Modifier.weight(1f), label = { Text("Other food") }, singleLine = true); TextButton(onClick = { val v = dislike.trim(); if (v.isNotEmpty()) vm.mutatePlan { p, _ -> p.dislikedFoods.add(v) }; dislike = "" }) { Text("Add") } }
                Text("Allergies (blocking, checked locally)"); plan.foodPlanning.allergies.forEach { a -> Row { Text(a, Modifier.weight(1f)); TextButton(onClick = { vm.mutatePlan { p, _ -> p.updateFoodPlanning { it.copy(allergies = it.allergies - a) } } }) { Text("Remove") } } }
                Row { OutlinedTextField(allergy, { allergy = it }, Modifier.weight(1f), label = { Text("Add allergy") }, singleLine = true); TextButton(onClick = { val v = allergy.trim(); if (v.isNotEmpty()) vm.mutatePlan { p, _ -> p.updateFoodPlanning { it.copy(allergies = it.allergies + v) } }; allergy = "" }) { Text("Add") } }
                Dim("Steady checks names and listed ingredients against these. It can't certify a dish safe when ingredients or cross-contact aren't known.")
            }
        }
        SettingsPageId.ESTIMATES -> SteadyCard {
            LabeledSwitch("Use AI", s.useAI, { on -> vm.updateSettings { it.copy(useAI = on) } }, "Photo and description estimates, meal ideas and reviews. Off, nothing is sent to Google; search, barcodes and labels still work.")
            if (s.useAI) {
                val gemini = vm.gemini
                var key by remember { mutableStateOf("") }; var check by remember { mutableStateOf<String?>(null) }
                Text(if (gemini.userKey != null) "Your key is saved (encrypted on this phone)." else if (gemini.proxy != null) "Using this build's Steady AI service." else "No key yet. Descriptions still work from public food databases; photos and recipe links need one.")
                if (gemini.userKey == null) KeySetup(vm)
                OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("Gemini API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = key.isNotBlank(), onClick = { gemini.setKey(key); key = ""; check = null }) { Text("Save key") }
                    OutlinedButton(enabled = gemini.isConfigured, onClick = { scope.launch { check = gemini.checkKey() } }) { Text("Test") }
                    if (gemini.userKey != null) TextButton(onClick = { gemini.setKey(null) }) { Text("Remove") }
                }
                check?.let { Text(it) }
                Dim("Get a free key: aistudio.google.com → Get API key → Create. Paste the whole key.")
                LabeledSwitch("Higher accuracy", !s.aiFast, { on -> vm.updateSettings { it.copy(aiFast = !on) } }, "Asks the fuller model first. Slower, and busy more often. When a model is busy, Steady asks the next one.")
                LabeledSwitch("Lab-aware coaching", s.labAwareCoaching, { on -> vm.updateSettings { it.copy(labAwareCoaching = on) } }, "Sends only bare lab numbers with day reviews.")
                if (gemini.groundingCoolingDown) { Dim("Web lookups are paused after a quota limit."); TextButton(onClick = { gemini.resumeGrounding() }) { Text("Resume web lookups") } }
                Text("What's sent", fontWeight = FontWeight.SemiBold)
                Dim("Only the food text, food photo, or link you submit (plus, for reviews, the day's food list and targets). Never your weight, profile, cycle, progress photos, or Health Connect records. Requests go to Google's Gemini API under your key.")
                Text("Prompt: describe", fontWeight = FontWeight.SemiBold); Dim(Prompts.describe("‹your meal›"))
                Text("Prompt: photo", fontWeight = FontWeight.SemiBold); Dim(Prompts.photo("‹your notes›"))
                Text("Prompt: recipe link", fontWeight = FontWeight.SemiBold); Dim(Prompts.recipe("‹link›"))
            }
        }
        SettingsPageId.CONNECTIONS -> {
            CalendarFeeds(vm, g)
            SteadyCard { SectionHeader("Health Connect", Icons.Default.Favorite); HealthConnectSettings(vm) }
        }
        SettingsPageId.TRAINING -> {
            SteadyCard {
                SectionHeader("Lifting", Icons.Default.FitnessCenter)
                LabeledSwitch("Start rest when I tick a set", s.restAuto, { on -> vm.updateSettings { it.copy(restAuto = on) } })
                Text("Usual rest"); ChoiceChips(REST_CHOICES, s.restSeconds, { restText(it) }) { r -> vm.updateSettings { it.copy(restSeconds = r) } }
                Dim("An exercise in a built workout can have its own rest.")
            }
            SteadyCard {
                SectionHeader("Sweat", SteadyIcons.get("heat"))
                Text("How salty is your sweat?"); ChoiceRows(SaltLoss.entries, SaltLoss.from(s.saltLoss), { it.label }, { it.cue }) { x -> vm.updateSettings { it.copy(saltLoss = x.raw) } }
                TextButton(onClick = { open(Overlay.SweatTest) }, contentPadding = PaddingValues(0.dp)) { Text("Sweat tests") }
            }
            SteadyCard {
                SectionHeader("Weather", SteadyIcons.get("heat"))
                LabeledSwitch("Adjust fluid and sodium for the heat", plan.weatherAwareFueling, { on -> edit { it.weatherAwareFueling = on } })
                WeatherFetch(vm)
                Text("Or type it in"); Typed(s.weatherManualTempF?.toDouble(), { v -> vm.updateSettings { it.copy(weatherManualTempF = v?.roundToIntSwift()) } }) { v, set -> TemperatureField("Temperature", v, set) }
                Typed(s.weatherManualHumidity?.toDouble(), { v -> vm.updateSettings { it.copy(weatherManualHumidity = v?.toInt()?.coerceIn(0, 100)) } }) { v, set -> NumberField("Humidity", v, set, suffix = "%", decimals = false) }
                Dim("Used until you clear them.")
            }
        }
        SettingsPageId.BODY -> {
            SteadyCard {
                SectionHeader("Cycle", SteadyIcons.get("cycle"), Tints.photo)
                LabeledSwitch("Cycle tracking", profile.cycleTracking, { on -> vm.mutate { it.profile?.cycleTracking = on } }, "Stays on this phone, behind your screen lock.")
                if (profile.cycleTracking) TextButton(onClick = { open(Overlay.Cycle) }, contentPadding = PaddingValues(0.dp)) { Text("Open the cycle log") }
            }
            SteadyCard {
                SectionHeader("Fasting", Icons.Default.Timer, Tints.sleep)
                LabeledSwitch("Track fasting", s.fastingEnabled, { on -> vm.updateSettings { it.copy(fastingEnabled = on) } }, "Worked out from when you logged food.")
                if (s.fastingEnabled) ChoiceChips(listOf(12, 14, 16, 18, 20), s.fastingTargetHours, { "$it h" }) { h -> vm.updateSettings { it.copy(fastingTargetHours = h) } }
            }
            SteadyCard { TrackingSettings(vm, g) }
        }
        SettingsPageId.NOTIFICATIONS -> SteadyCard { ReminderSettings(vm, g) }
        SettingsPageId.APPEARANCE -> {
            SteadyCard {
                SectionHeader("Theme", Icons.Default.Palette)
                Text("Color"); ChoiceChips(ThemePalette.entries, ThemePalette.from(s.palette), { it.label }) { x -> vm.updateSettings { it.copy(palette = x.raw) } }
                Text("Light or dark"); ChoiceChips(listOf("dark", "light", "system"), s.appearance, { if (it == "system") "Match the phone" else it.replaceFirstChar(Char::uppercase) }) { x -> vm.updateSettings { it.copy(appearance = x) } }
                Text("Star movement"); ChoiceChips(StarMovement.entries, StarMovement.from(s.starMovement), { it.label }) { x -> vm.updateSettings { it.copy(starMovement = x.raw) } }
                LabeledSwitch("24-hour time", s.use24Hour, { on -> vm.updateSettings { it.copy(use24Hour = on) } })
            }
            AppIconPicker(vm, s.appIcon)
            UnitsSection(vm, s.unitSettings ?: UnitSettings.US)
            SteadyCard { MenuRow(SettingsPageId.WIDGETS, "What they show, and their buttons") { go(SettingsPageId.WIDGETS) } }
        }
        SettingsPageId.WIDGETS -> WidgetSettings(vm, g)
        SettingsPageId.PRIVACY -> {
            SteadyCard {
                SectionHeader("Locks", Icons.Default.Lock)
                LabeledSwitch("Lock progress photos", s.lockPhotos, { on -> vm.updateSettings { it.copy(lockPhotos = on) } })
                LabeledSwitch("Lock cycle log", s.lockCycle, { on -> vm.updateSettings { it.copy(lockCycle = on) } })
                LabeledSwitch("Hide weight", s.hideWeight, { on -> vm.updateSettings { it.copy(hideWeight = on) } }, "Shows ••• until you tap Reveal, and hides again when you leave the app.")
                if (s.hideWeight) LabeledSwitch("Unlock to reveal weight", s.lockWeight, { on -> vm.updateSettings { it.copy(lockWeight = on) } })
                var pin by remember { mutableStateOf("") }; var has by remember { mutableStateOf(vm.lock.hasPin) }
                Text(if (has) "A backup PIN is set." else "No backup PIN.")
                OutlinedTextField(pin, { if (it.length <= 8 && it.all(Char::isDigit)) pin = it }, label = { Text("New PIN (4–8 digits)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                Row { Button(enabled = pin.length >= 4, onClick = { vm.lock.setPin(pin); pin = ""; has = true; vm.messages.post("PIN saved") }) { Text("Set PIN") }
                    if (has) TextButton(onClick = { vm.lock.clearPin(); has = false }) { Text("Remove PIN") } }
                Dim("Locks use your phone's screen lock, or this PIN. Photos stay in Steady's private storage, where other apps can't read them; the PIN doesn't encrypt them. A forgotten PIN can't be recovered: unlock with your screen lock and set a new one.")
            }
            SteadyCard { OtherAppImportCard(vm) }
            SteadyCard { DailyBackup(vm) }
            SteadyCard { DataSettings(vm, g) }
        }
        SettingsPageId.ABOUT -> SteadyCard {
            Text("Steady for Android ${com.hunter.steady.BuildConfig.VERSION_NAME}")
            Dim("Food data: Open Food Facts contributors (ODbL) and USDA FoodData Central. Exercises: free-exercise-db (public domain). Weather: Open-Meteo (CC BY 4.0). Some icons: Material Symbols (Apache 2.0). Recipe catalog entries link to their original sources.")
            Dim("Guidance in Steady is general nutrition and training information, not medical advice.")
        }
    } }
}

fun restText(seconds: Int) = if (seconds < 60) "$seconds s" else if (seconds % 60 == 0) "${seconds / 60} min" else "${seconds / 60}:%02d".format(seconds % 60)

@Composable
private fun WeatherFetch(vm: AppViewModel) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) { status = "Location not allowed — manual conditions still work."; return@rememberLauncherForActivityResult }
        scope.launch { status = Location.coarse(ctx)?.let { (lat, lon) -> (ctx.applicationContext as SteadyApp).container.weather.fetch(lat, lon).fold({ "Now ${Units.temperature(it.tempF)}, ${it.humidityPercent.roundToIntSwift()}% humidity (feels like ${Units.temperature(it.heatIndexF)})" }, { it.message }) } ?: "Couldn't get a location fix." }
    }
    OutlinedButton(onClick = { perm.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION) }) { Text("Fetch current conditions") }
    status?.let { Dim(it) }
    Dim("Uses approximate location once, rounded to ~1 km, sent to Open-Meteo. Never stored, never in the background.")
}

@Composable
private fun TrackingSettings(vm: AppViewModel, g: SteadyGraph) {
    val plan = g.plan!!
    var name by remember { mutableStateOf("") }; var weekly by remember { mutableStateOf(false) }; var hour by remember { mutableIntStateOf(8) }
    SectionHeader("Supplements", Icons.Default.Medication)
    plan.supplements.forEach { s -> Row(verticalAlignment = Alignment.CenterVertically) { Text("${s.name} · ${if (s.frequency == SupplementFrequency.WEEKLY) swiftWeekdayToDayOfWeek(s.weekday).name.lowercase().replaceFirstChar(Char::uppercase) + " " else ""}${ClockText.format(s.hour * 60 + s.minute)}", Modifier.weight(1f))
        IconButton(onClick = { vm.mutatePlan { p, _ -> p.supplements.removeAll { it.id == s.id } } }) { Icon(Icons.Default.Delete, "Delete") } } }
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Supplement name") }, singleLine = true)
    LabeledSwitch("Weekly (on today's weekday)", weekly, { weekly = it })
    Stepper("Reminder", ClockText.format(hour * 60), { if (hour > 0) hour-- }, { if (hour < 23) hour++ })
    Button(enabled = name.isNotBlank(), onClick = { vm.mutatePlan { p, _ -> p.supplements.add(Supplement(name = name.trim(), hour = hour, frequency = if (weekly) SupplementFrequency.WEEKLY else SupplementFrequency.DAILY, weekday = vm.today.swiftWeekday, createdAt = vm.tc.now())) }; name = "" }) { Text("Add supplement") }
    SectionHeader("Body measurements", Icons.Default.Straighten)
    var waist by remember { mutableStateOf<Double?>(null) }; var hips by remember { mutableStateOf<Double?>(null) }; var chest by remember { mutableStateOf<Double?>(null) }
    var arm by remember { mutableStateOf<Double?>(null) }; var thigh by remember { mutableStateOf<Double?>(null) }
    LengthField("Waist", waist, { waist = it }); LengthField("Hips", hips, { hips = it }); LengthField("Chest", chest, { chest = it }); LengthField("Arm", arm, { arm = it }); LengthField("Thigh", thigh, { thigh = it })
    Button(onClick = { val m = MeasurementLog(date = vm.today, waist = waist, hips = hips, chest = chest, arm = arm, thigh = thigh); if (!m.isEmpty) vm.mutatePlan { p, _ -> p.measurements.removeAll { it.date == vm.today }; p.measurements.add(m) } }) { Text("Save today's measurements") }
    SectionHeader("Blood work", Icons.Default.Bloodtype)
    var ldl by remember { mutableStateOf<Double?>(null) }; var hdl by remember { mutableStateOf<Double?>(null) }; var tg by remember { mutableStateOf<Double?>(null) }
    var glu by remember { mutableStateOf<Double?>(null) }; var a1c by remember { mutableStateOf<Double?>(null) }; var fer by remember { mutableStateOf<Double?>(null) }
    var hgb by remember { mutableStateOf<Double?>(null) }; var tsat by remember { mutableStateOf<Double?>(null) }
    NumberField("LDL", ldl, { ldl = it }, suffix = "mg/dL"); NumberField("HDL", hdl, { hdl = it }, suffix = "mg/dL"); NumberField("Triglycerides", tg, { tg = it }, suffix = "mg/dL")
    NumberField("Fasting glucose", glu, { glu = it }, suffix = "mg/dL"); NumberField("A1C", a1c, { a1c = it }, suffix = "%"); NumberField("Ferritin", fer, { fer = it }, suffix = "ng/mL")
    NumberField("Hemoglobin", hgb, { hgb = it }, suffix = "g/dL"); NumberField("Transferrin saturation", tsat, { tsat = it }, suffix = "%")
    Button(onClick = { val l = LabResult(date = vm.today, ldl = ldl, hdl = hdl, triglycerides = tg, fastingGlucose = glu, a1c = a1c, ferritin = fer, hemoglobin = hgb, transferrinSaturation = tsat)
        if (!l.isEmpty) vm.mutatePlan { p, _ -> p.labs.add(l) } }) { Text("Save panel (dated today)") }
    Dim("Values stay on this phone. Iron guidance is dietary only — never a supplement recommendation or a diagnosis.")
}
