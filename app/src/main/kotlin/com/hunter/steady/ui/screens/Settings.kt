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
import com.hunter.steady.ui.theme.ThemePalette
import kotlinx.coroutines.launch

private enum class SPage(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    MODE("Mode & profile", Icons.Default.Person), TARGETS("Daily targets", Icons.Default.Flag), GOALS("Daily goals & streak", Icons.Default.TaskAlt),
    MEALS("Meal schedule", Icons.Default.Schedule), FOOD("Food preferences", Icons.Default.Restaurant), AI("AI & estimates", Icons.Default.AutoAwesome),
    TRAINING("Training, weather & sweat", Icons.Default.DirectionsBike), HEALTH("Health Connect", Icons.Default.Favorite),
    TRACKING("Supplements, measurements, labs", Icons.Default.Medication), FASTING("Fasting", Icons.Default.Timer),
    REMINDERS("Reminders & status", Icons.Default.Notifications), APPEARANCE("Appearance & widgets", Icons.Default.Palette),
    PRIVACY("Privacy & locks", Icons.Default.Lock), DATA("Backup, import & erase", Icons.Default.Storage), ABOUT("About & attributions", Icons.Default.Info)
}

@Composable
fun SettingsScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit, close: () -> Unit) {
    var page by remember { mutableStateOf<SPage?>(null) }
    val p = page
    if (p != null) {
        androidx.activity.compose.BackHandler { page = null }
        Scaffold(topBar = { BackTopBar(p.label, { page = null }) }) { pad ->
            LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { SettingsPage(vm, g, p, open) }
            }
        }
        return
    }
    Scaffold(topBar = { BackTopBar("Settings", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp)) {
            SPage.entries.forEach { s -> item {
                Row(Modifier.fillMaxWidth().clickable { page = s }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(s.icon, null); Spacer(Modifier.width(12.dp)); Text(s.label, Modifier.weight(1f)); Icon(Icons.Default.ChevronRight, null)
                }
            } }
        }
    }
}

@Composable
private fun SettingsPage(vm: AppViewModel, g: SteadyGraph, page: SPage, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val profile = g.profile!!; val s by vm.settings.collectAsState(); val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { when (page) {
        SPage.MODE -> {
            Text("Mode"); ChoiceChips(AppMode.entries, profile.mode, { it.label }) { m -> vm.mutate { it.profile?.mode = m } }
            Dim("Switching keeps all history, recipes, photos and schedules. Only weight loss runs a deficit.")
            if (!profile.mode.includesGeneralHealth) LabeledSwitch("Also show general health", profile.generalHealth, { on -> vm.mutate { it.profile?.generalHealth = on } })
            Text("Sex"); ChoiceChips(BiologicalSex.entries, profile.sex, { it.label }) { x -> vm.mutate { it.profile?.sex = x } }
            Stepper("Birth year", "${profile.birthDate.year}", { vm.mutate { it.profile?.let { p -> p.birthDate = p.birthDate.minusYears(1) } } }, { vm.mutate { it.profile?.let { p -> p.birthDate = p.birthDate.plusYears(1) } } })
            Stepper("Height", "${(profile.heightInches / 12).toInt()} ft ${(profile.heightInches % 12).toInt()} in", { vm.mutate { it.profile?.let { p -> p.heightInches -= 1 } } }, { vm.mutate { it.profile?.let { p -> p.heightInches += 1 } } })
            Text("Activity"); ChoiceChips(ActivityLevel.entries, profile.activityLevel, { it.label }) { a -> vm.mutate { it.profile?.activityLevel = a } }
        }
        SPage.TARGETS -> {
            val adaptive = CalorieEngine.adaptiveTDEE(profile, plan, vm.tc)
            NumberField("Starting weight", plan.startingWeight, { v -> v?.let { w -> vm.mutatePlan { p, _ -> p.startingWeight = w } } }, suffix = "lb")
            if (profile.mode.tracksGoalWeight || (profile.mode == AppMode.ATHLETE && !plan.eatAtMaintenance)) {
                NumberField("Goal weight", plan.goalWeight, { v -> v?.let { w -> vm.mutatePlan { p, _ -> p.goalWeight = w } } }, suffix = "lb")
                Text("Pace"); ChoiceChips(listOf(0.5, 1.0, 1.5, 2.0), plan.paceLbsPerWeek, { "${fmt(it)} lb/wk" }) { v -> vm.mutatePlan { p, _ -> p.paceLbsPerWeek = v } }
            } else Dim("No deficit in this mode — targets sit at maintenance.")
            if (profile.mode == AppMode.ATHLETE) {
                LabeledSwitch("Eat at maintenance + training", plan.eatAtMaintenance, { on -> vm.mutatePlan { p, _ -> p.eatAtMaintenance = on } }, "Off: body-composition block, capped at 1 lb/week.")
                LabeledSwitch("Protein at 1 g per lb", plan.proteinPerPoundTarget, { on -> vm.mutatePlan { p, _ -> p.proteinPerPoundTarget = on } })
            }
            LabeledSwitch("Adaptive budget", plan.adaptiveBudget, { on -> vm.mutatePlan { p, _ -> p.adaptiveBudget = on } }, "Learns your real burn from intake vs weight trend once there's enough history.")
            if (adaptive != null) Dim("Learned ${adaptive.observed.roundToIntSwift()} vs formula ${adaptive.formula.roundToIntSwift()} → using ${adaptive.blended.roundToIntSwift()} (${adaptive.loggedDays} logged days, ${adaptive.spanDays}-day weigh-in span)")
            else Dim("Needs 14+ food-logged days and weigh-ins spanning 14+ days in the last 28.")
            LabeledSwitch("Add training to the budget", plan.fuelTrainingDays, { on -> vm.mutatePlan { p, _ -> p.fuelTrainingDays = on } })
            NumberField("Calorie override (blank = computed)", plan.calorieBudgetOverride?.toDouble(), { v -> vm.mutatePlan { p, _ -> p.calorieBudgetOverride = v?.roundToIntSwift()?.takeIf { it in 800..8000 } } }, decimals = false)
            Dim(if (profile.mode == AppMode.ATHLETE) "Athlete mode: the override replaces the day's calorie total; macros still follow the training load." else "The override is your base; training days still add their burn when that's on.")
            Stepper("Protein target", "${plan.proteinTargetGrams} g", { vm.mutatePlan { p, _ -> p.proteinTargetGrams = maxOf(20, p.proteinTargetGrams - 5) } }, { vm.mutatePlan { p, _ -> p.proteinTargetGrams += 5 } })
            Stepper("Water goal", "${plan.waterGoalOunces} oz", { vm.mutatePlan { p, _ -> p.waterGoalOunces = maxOf(32, p.waterGoalOunces - 8) } }, { vm.mutatePlan { p, _ -> p.waterGoalOunces += 8 } })
            Stepper("Water button", "${plan.waterStepOunces} oz", { vm.mutatePlan { p, _ -> p.waterStepOunces = maxOf(1, p.waterStepOunces - 1) } }, { vm.mutatePlan { p, _ -> p.waterStepOunces += 1 } })
            Stepper("Sleep goal", "${fmt(plan.sleepGoalHours)} h", { vm.mutatePlan { p, _ -> p.sleepGoalHours = maxOf(5.0, p.sleepGoalHours - 0.5) } }, { vm.mutatePlan { p, _ -> p.sleepGoalHours = minOf(11.0, p.sleepGoalHours + 0.5) } })
        }
        SPage.GOALS -> {
            DailyGoal.entries.forEach { goal -> LabeledSwitch(goal.label, plan.tracks(goal), { on -> vm.mutatePlan { p, _ -> p.setTracking(goal, on) } }, goal.detail) }
            Dim("The last goal can't be switched off.")
            Text("Streak style"); StreakMode.entries.forEach { m -> SteadyCard(tint = if (m == plan.streakMode) androidx.compose.material3.MaterialTheme.colorScheme.primary else null, onClick = { vm.mutatePlan { p, _ -> p.streakMode = m } }) { Text(m.label); Dim(m.detail) } }
        }
        SPage.MEALS -> {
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
        SPage.FOOD -> {
            var store by remember { mutableStateOf("") }; var dislike by remember { mutableStateOf("") }; var allergy by remember { mutableStateOf("") }
            Text("Stores you shop at"); ChoiceChips(FoodPreferences.COMMON_STORES, null, { (if (it in plan.preferredStores) "✓ " else "") + it }) { st -> vm.mutatePlan { p, _ -> if (st in p.preferredStores) p.preferredStores.remove(st) else p.preferredStores.add(st) } }
            Row { OutlinedTextField(store, { store = it }, Modifier.weight(1f), label = { Text("Other store") }, singleLine = true); TextButton(onClick = { val v = store.trim(); if (v.isNotEmpty()) vm.mutatePlan { p, _ -> p.preferredStores.add(v) }; store = "" }) { Text("Add") } }
            Text("Never suggest (exclusions)"); ChoiceChips(FoodPreferences.COMMON_DISLIKES, null, { (if (it in plan.dislikedFoods) "✓ " else "") + it }) { d -> vm.mutatePlan { p, _ -> if (d in p.dislikedFoods) p.dislikedFoods.remove(d) else p.dislikedFoods.add(d) } }
            Row { OutlinedTextField(dislike, { dislike = it }, Modifier.weight(1f), label = { Text("Other food") }, singleLine = true); TextButton(onClick = { val v = dislike.trim(); if (v.isNotEmpty()) vm.mutatePlan { p, _ -> p.dislikedFoods.add(v) }; dislike = "" }) { Text("Add") } }
            Text("Allergies (blocking, checked locally)"); plan.foodPlanning.allergies.forEach { a -> Row { Text(a, Modifier.weight(1f)); TextButton(onClick = { vm.mutatePlan { p, _ -> p.updateFoodPlanning { it.copy(allergies = it.allergies - a) } } }) { Text("Remove") } } }
            Row { OutlinedTextField(allergy, { allergy = it }, Modifier.weight(1f), label = { Text("Add allergy") }, singleLine = true); TextButton(onClick = { val v = allergy.trim(); if (v.isNotEmpty()) vm.mutatePlan { p, _ -> p.updateFoodPlanning { it.copy(allergies = it.allergies + v) } }; allergy = "" }) { Text("Add") } }
            Dim("Steady checks names and listed ingredients against these. It can't certify a dish safe when ingredients or cross-contact aren't known.")
        }
        SPage.AI -> {
            val gemini = remember { Gemini(ctx) { vm.settings.value } }
            var key by remember { mutableStateOf("") }; var check by remember { mutableStateOf<String?>(null) }
            Text(if (gemini.userKey != null) "Your key is saved (encrypted on this phone)." else if (gemini.proxy != null) "Using this build's Steady AI service." else "No key yet — AI features show a setup screen.")
            if (gemini.userKey == null) KeySetup(vm)
            OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("Gemini API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = key.isNotBlank(), onClick = { gemini.setKey(key); key = ""; check = null }) { Text("Save key") }
                OutlinedButton(enabled = gemini.isConfigured, onClick = { scope.launch { check = gemini.checkKey() } }) { Text("Test") }
                if (gemini.userKey != null) TextButton(onClick = { gemini.setKey(null) }) { Text("Remove") }
            }
            check?.let { Text(it) }
            Dim("Get a free key: aistudio.google.com → Get API key → Create. Paste the whole key.")
            LabeledSwitch("Fast estimates", s.aiFast, { on -> vm.updateSettings { it.copy(aiFast = on) } }, "Off uses the fuller model — slower, sometimes more accurate.")
            LabeledSwitch("Lab-aware coaching", s.labAwareCoaching, { on -> vm.updateSettings { it.copy(labAwareCoaching = on) } }, "Sends only bare lab numbers with day reviews.")
            if (gemini.groundingCoolingDown) { Dim("Web lookups are paused after a quota limit."); TextButton(onClick = { gemini.resumeGrounding() }) { Text("Resume web lookups") } }
            Text("What's sent", fontWeight = FontWeight.SemiBold)
            Dim("Only the food text, food photo, or link you submit (plus, for reviews, the day's food list and targets). Never your weight, profile, cycle, progress photos, or Health Connect records. Requests go to Google's Gemini API under your key.")
            Text("Prompt: describe", fontWeight = FontWeight.SemiBold); Dim(Prompts.describe("‹your meal›"))
            Text("Prompt: photo", fontWeight = FontWeight.SemiBold); Dim(Prompts.photo("‹your notes›"))
            Text("Prompt: recipe link", fontWeight = FontWeight.SemiBold); Dim(Prompts.recipe("‹link›"))
        }
        SPage.TRAINING -> {
            LabeledSwitch("Weather-aware fueling", plan.weatherAwareFueling, { on -> vm.mutatePlan { p, _ -> p.weatherAwareFueling = on } })
            Text("Manual conditions (used when set)")
            NumberField("Temperature", s.weatherManualTempF?.toDouble(), { v -> vm.updateSettings { it.copy(weatherManualTempF = v?.toInt()) } }, suffix = "°F", decimals = false)
            NumberField("Humidity", s.weatherManualHumidity?.toDouble(), { v -> vm.updateSettings { it.copy(weatherManualHumidity = v?.toInt()?.coerceIn(0, 100)) } }, suffix = "%", decimals = false)
            WeatherFetch(vm)
            Text("Salty sweat"); ChoiceChips(SaltLoss.entries, SaltLoss.from(s.saltLoss), { it.label }) { x -> vm.updateSettings { it.copy(saltLoss = x.raw) } }
            Dim("TrainingPeaks and .ics import live in Workouts → Dated plan.")
        }
        SPage.HEALTH -> HealthConnectSettings(vm)
        SPage.TRACKING -> TrackingSettings(vm, g)
        SPage.FASTING -> {
            LabeledSwitch("Track eating window", s.fastingEnabled, { on -> vm.updateSettings { it.copy(fastingEnabled = on) } })
            ChoiceChips(listOf(12, 14, 16, 18, 20), s.fastingTargetHours, { "$it h" }) { h -> vm.updateSettings { it.copy(fastingTargetHours = h) } }
            Dim("Derived from when foods were eaten — no extra logging.")
        }
        SPage.REMINDERS -> ReminderSettings(vm, g)
        SPage.APPEARANCE -> {
            Text("Palette"); ChoiceChips(ThemePalette.entries, ThemePalette.from(s.palette), { it.label }) { x -> vm.updateSettings { it.copy(palette = x.raw) } }
            Text("Appearance"); ChoiceChips(listOf("system", "light", "dark"), s.appearance, { it.replaceFirstChar(Char::uppercase) }) { x -> vm.updateSettings { it.copy(appearance = x) } }
            LabeledSwitch("24-hour time", s.use24Hour, { on -> vm.updateSettings { it.copy(use24Hour = on) } })
            Text("Today widget (medium) metrics"); ChoiceChips(WidgetMetric.entries, null, { m -> (if (m.raw in s.widgetLayoutMedium.split(",")) "✓ " else "") + m.label }) { m ->
                vm.updateSettings { st -> val cur = st.widgetLayoutMedium.split(",").filter { it.isNotBlank() }.toMutableList(); if (m.raw in cur) cur.remove(m.raw) else if (cur.size < 3) cur.add(m.raw); st.copy(widgetLayoutMedium = cur.joinToString(",")) } }
            Text("Widget buttons"); ChoiceChips(WidgetAction.entries, null, { a -> (if (a.raw in s.widgetButtons.split(",")) "✓ " else "") + a.label }) { a ->
                vm.updateSettings { st -> val cur = st.widgetButtons.split(",").filter { it.isNotBlank() }.toMutableList(); if (a.raw in cur) cur.remove(a.raw) else if (cur.size < 3) cur.add(a.raw); st.copy(widgetButtons = cur.joinToString(",")) } }
            Text("Protein widget tap opens"); ChoiceChips(WidgetLayout.proteinTapChoices, WidgetLayout.proteinTap(s.proteinTap), { it.label }) { a -> vm.updateSettings { it.copy(proteinTap = a.raw) } }
            Dim("Add widgets from your launcher's widget picker (long-press the home screen). Lock-screen widgets depend on your phone.")
        }
        SPage.PRIVACY -> {
            LabeledSwitch("Lock progress photos", s.lockPhotos, { on -> vm.updateSettings { it.copy(lockPhotos = on) } })
            LabeledSwitch("Lock cycle log", s.lockCycle, { on -> vm.updateSettings { it.copy(lockCycle = on) } })
            LabeledSwitch("Hide weight", s.hideWeight, { on -> vm.updateSettings { it.copy(hideWeight = on) } }, "Shows ••• until you tap Reveal; re-hides when you leave the app.")
            if (s.hideWeight) LabeledSwitch("Require unlock to reveal weight", s.lockWeight, { on -> vm.updateSettings { it.copy(lockWeight = on) } })
            var pin by remember { mutableStateOf("") }
            Text(if (vm.lock.hasPin) "A backup PIN is set." else "No backup PIN.")
            OutlinedTextField(pin, { if (it.length <= 8 && it.all(Char::isDigit)) pin = it }, label = { Text("New PIN (4–8 digits)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            Row { Button(enabled = pin.length >= 4, onClick = { vm.lock.setPin(pin); pin = ""; vm.messages.post("PIN saved") }) { Text("Set PIN") }
                if (vm.lock.hasPin) TextButton(onClick = { vm.lock.clearPin() }) { Text("Remove PIN") } }
            Dim("Locks are an access gate using your phone's screen lock or this PIN. Photos are stored in Steady's private storage, which other apps can't read; they aren't separately encrypted with the PIN. Forgotten PINs can't be recovered — remove and set a new one after unlocking with your screen lock.")
        }
        SPage.DATA -> DataSettings(vm, g)
        SPage.ABOUT -> {
            Text("Steady for Android ${com.hunter.steady.BuildConfig.VERSION_NAME}")
            Dim("Food data: Open Food Facts contributors (ODbL). Exercises: free-exercise-db (public domain). Weather: Open-Meteo (CC BY 4.0). Icons: Material Symbols (Apache 2.0). Recipe catalog entries link to their original sources.")
            Dim("Guidance in Steady is general nutrition and training information, not medical advice.")
        }
    } }
}

@Composable
private fun WeatherFetch(vm: AppViewModel) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) { status = "Location not allowed — manual conditions still work."; return@rememberLauncherForActivityResult }
        scope.launch { status = Location.coarse(ctx)?.let { (lat, lon) -> (ctx.applicationContext as SteadyApp).container.weather.fetch(lat, lon).fold({ "Now ${it.tempF.roundToIntSwift()}°F, ${it.humidityPercent.roundToIntSwift()}% RH (heat index ${it.heatIndexF.roundToIntSwift()}°F)" }, { it.message }) } ?: "Couldn't get a location fix." }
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
    SectionHeader("Body measurements (inches)", Icons.Default.Straighten)
    var waist by remember { mutableStateOf<Double?>(null) }; var hips by remember { mutableStateOf<Double?>(null) }; var chest by remember { mutableStateOf<Double?>(null) }
    var arm by remember { mutableStateOf<Double?>(null) }; var thigh by remember { mutableStateOf<Double?>(null) }
    NumberField("Waist", waist, { waist = it }); NumberField("Hips", hips, { hips = it }); NumberField("Chest", chest, { chest = it }); NumberField("Arm", arm, { arm = it }); NumberField("Thigh", thigh, { thigh = it })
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
