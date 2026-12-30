package com.hunter.steady.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady

/** Port of 75/Views/Onboarding/OnboardingView.swift: step list depends on mode and profile; back keeps entries. */
private enum class Step(val title: String) {
    MODE("How You'll Use It"), PROFILE("About You"), GOAL("Your Goal"), BUDGET("Your Budget"), BASELINE("Where You're At"),
    TRAINING("Your Training"), TRAINING_PEAKS("TrainingPeaks"), SWEAT("Sweat & Weather"), HYDRATION("Hydration"),
    CYCLE("Cycle Tracking"), LABS("Blood Work"), AI("AI Assist"), PRIVACY("Privacy")
}

@Composable
fun OnboardingScreen(vm: AppViewModel) {
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var mode by rememberSaveable { mutableStateOf(AppMode.WEIGHT_LOSS) }
    var generalHealth by rememberSaveable { mutableStateOf(false) }
    var streakMode by rememberSaveable { mutableStateOf(StreakMode.ONE_GOAL) }
    var birthYear by rememberSaveable { mutableIntStateOf(vm.today.year - 30) }
    var sex by rememberSaveable { mutableStateOf(BiologicalSex.MALE) }
    var feet by rememberSaveable { mutableIntStateOf(5) }
    var inches by rememberSaveable { mutableIntStateOf(10) }
    var heightCm by rememberSaveable { mutableIntStateOf(178) }
    var units by rememberSaveable { mutableStateOf(Units.use.encode()) }
    var activity by rememberSaveable { mutableStateOf(ActivityLevel.MODERATE) }
    var currentWeight by rememberSaveable { mutableStateOf<Double?>(null) }
    var goalWeight by rememberSaveable { mutableStateOf<Double?>(null) }
    var pace by rememberSaveable { mutableDoubleStateOf(1.0) }
    var eatAtMaintenance by rememberSaveable { mutableStateOf(true) }
    var feedURL by rememberSaveable { mutableStateOf("") }
    var salt by rememberSaveable { mutableStateOf(SaltLoss.TYPICAL) }
    var autoWeather by rememberSaveable { mutableStateOf(true) }
    var waterGoal by rememberSaveable { mutableIntStateOf(96) }
    var waterStep by rememberSaveable { mutableDoubleStateOf(8.0) }
    var sleepGoal by rememberSaveable { mutableDoubleStateOf(8.0) }
    var cycleTracking by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var labsEnabled by rememberSaveable { mutableStateOf(false) }
    var ldl by rememberSaveable { mutableStateOf<Double?>(null) }
    var hdl by rememberSaveable { mutableStateOf<Double?>(null) }
    var trig by rememberSaveable { mutableStateOf<Double?>(null) }
    var glucose by rememberSaveable { mutableStateOf<Double?>(null) }
    var a1c by rememberSaveable { mutableStateOf<Double?>(null) }
    var pin by rememberSaveable { mutableStateOf("") }
    var pinConfirm by rememberSaveable { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }

    val cycleRelevant = sex == BiologicalSex.FEMALE || sex == BiologicalSex.UNSPECIFIED
    LaunchedEffect(sex) { if (cycleTracking == null && sex == BiologicalSex.FEMALE) cycleTracking = true }
    val steps = buildList {
        add(Step.MODE); add(Step.PROFILE)
        when (mode) {
            AppMode.WEIGHT_LOSS -> { add(Step.GOAL); add(Step.BUDGET); add(Step.HYDRATION) }
            AppMode.ATHLETE -> { add(Step.TRAINING); add(Step.TRAINING_PEAKS); add(Step.SWEAT); add(Step.HYDRATION) }
            AppMode.GENERAL_HEALTH -> { add(Step.BASELINE); add(Step.HYDRATION) }
        }
        if (cycleRelevant) add(Step.CYCLE)
        add(Step.LABS); add(Step.AI); add(Step.PRIVACY)
    }
    val step = steps[minOf(stepIndex, steps.size - 1)]
    val heightIn = if (Units.use.length == LengthUnit.CM) heightCm / 2.54 else (feet * 12 + inches).toDouble()
    fun toCm() { heightCm = ((feet * 12 + inches) * 2.54).roundToIntSwift() }
    fun fromCm() { val t = (heightCm / 2.54).roundToIntSwift(); feet = t / 12; inches = t % 12 }
    val age = vm.today.year - birthYear
    val plannedPace = when (mode) { AppMode.WEIGHT_LOSS -> pace; AppMode.ATHLETE -> if (eatAtMaintenance) 0.0 else pace; AppMode.GENERAL_HEALTH -> 0.0 }
    val goalsValid = run {
        val c = currentWeight ?: return@run false
        if (c <= 50 || c >= 800) return@run false
        if (mode == AppMode.GENERAL_HEALTH || (mode == AppMode.ATHLETE && eatAtMaintenance)) return@run true
        val g = goalWeight ?: return@run false
        g > 50 && g <= c
    }
    val canContinue = when (step) {
        Step.GOAL, Step.BASELINE, Step.TRAINING -> goalsValid
        Step.CYCLE -> sex != BiologicalSex.UNSPECIFIED || cycleTracking != null
        Step.PRIVACY -> pin.isEmpty() || (pin.length >= 4 && pin == pinConfirm)
        else -> true
    }

    fun finish() {
        val c = currentWeight ?: return
        creating = true
        val g = goalWeight ?: c
        val now = vm.tc.now()
        if (pin.length >= 4 && pin == pinConfirm) vm.lock.setPin(pin)
        vm.updateSettings { it.copy(saltLoss = salt.raw, finishSetupOpen = true, finishSetupSeen = "") }
        vm.mutate { graph ->
            val profile = UserProfile(createdAt = now, birthDate = java.time.LocalDate.of(birthYear, 6, 15), heightInches = heightIn, sex = sex,
                activityLevel = activity, mode = mode, generalHealth = generalHealth)
            profile.cycleTracking = cycleTracking == true
            profile.cycleTrackingOffered = cycleRelevant
            val plan = Plan(createdAt = now, startDate = vm.today, startingWeight = c, goalWeight = g, paceLbsPerWeek = plannedPace,
                waterGoalOunces = waterGoal, proteinTargetGrams = CalorieEngine.proteinTargetGrams(g))
            plan.waterStep = roundedWaterStep(waterStep); plan.streakMode = streakMode; plan.eatAtMaintenance = eatAtMaintenance; plan.weatherAwareFueling = autoWeather
            plan.sleepGoalHours = sleepGoal
            if (mode == AppMode.ATHLETE && feedURL.isNotBlank()) plan.trainingPeaksFeedURL = feedURL.trim()
            if (labsEnabled || profile.showsGeneralHealth) {
                val l = LabResult(date = vm.today, ldl = ldl, hdl = hdl, triglycerides = trig, fastingGlucose = glucose, a1c = a1c)
                if (!l.isEmpty) plan.labs.add(l)
            }
            plan.ensureMealSchedule(); plan.ensureRestDayPreset(now)
            plan.days.add(DayLog(date = vm.today, weight = c))
            graph.profile = profile; graph.plan = plan
        }
    }

    androidx.activity.compose.BackHandler(enabled = stepIndex > 0) { stepIndex-- }
    SkyScaffold { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 20.dp)) {
            LinearProgressIndicator(progress = { (stepIndex + 1f) / steps.size }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
            Text(step.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 16.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (step) {
                    Step.MODE -> {
                        Text("What are you here for?", style = MaterialTheme.typography.titleMedium)
                        AppMode.entries.forEach { m ->
                            SteadyCard(tint = if (m == mode) MaterialTheme.colorScheme.primary else null, onClick = { mode = m }) {
                                Text(m.label, fontWeight = FontWeight.Bold); Text(m.pitch); Dim(m.detail)
                            }
                        }
                        if (!mode.includesGeneralHealth) LabeledSwitch("Also track general health", generalHealth, { generalHealth = it },
                            "Adds fiber, sodium, and added sugar to your day, and turns on blood-work tracking.")
                    }
                    Step.PROFILE -> {
                        Dim("Used only to estimate your daily calorie burn. Everything stays on this device.")
                        Stepper("Birth year", "$birthYear", { birthYear-- }, { if (birthYear < vm.today.year - 13) birthYear++ })
                        Text("Sex"); ChoiceChips(BiologicalSex.entries, sex, { it.label }) { sex = it }
                        Text("Units"); ChoiceChips(listOf(UnitSettings.US, UnitSettings.METRIC), Units.use.takeIf { it.isUS || it.isMetric }, { if (it.isUS) "US (lb, oz, ft)" else "Metric (kg, ml, cm)" }) { u -> units = u.encode(); Units.use = u; vm.updateSettings { it.copy(units = u.encode()) } }
                        if (Units.use.length == LengthUnit.CM) Stepper("Height", "$heightCm cm", { if (heightCm > 100) { heightCm--; fromCm() } }, { if (heightCm < 230) { heightCm++; fromCm() } })
                        else {
                            Stepper("Height (ft)", "$feet ft", { if (feet > 3) { feet--; toCm() } }, { if (feet < 7) { feet++; toCm() } })
                            Stepper("Height (in)", "$inches in", { if (inches > 0) { inches--; toCm() } }, { if (inches < 11) { inches++; toCm() } })
                        }
                        Text("Activity level")
                        if (mode == AppMode.ATHLETE) Dim("Describe life outside training: your job and your daily moving around. Your sessions are counted on their own.")
                        ActivityLevel.entries.forEach { a ->
                            SteadyCard(tint = if (a == activity) MaterialTheme.colorScheme.primary else null, onClick = { activity = a }) { Text(a.label); Dim(a.detail) }
                        }
                    }
                    Step.GOAL -> {
                        WeightField("Current weight", currentWeight, { currentWeight = it })
                        WeightField("Goal weight", goalWeight, { goalWeight = it })
                        Text("Pace"); ChoiceChips(listOf(0.5, 1.0, 1.5, 2.0), pace, { Units.pace(it) }) { pace = it }
                        Dim("${Units.pace(1.0).substringBefore(" ")} to ${Units.pace(2.0)} is the widely recommended range.")
                        Text("Streak style"); ChoiceChips(StreakMode.entries, streakMode, { it.shortLabel }) { streakMode = it }
                        Dim("${streakMode.detail} Changeable anytime in Settings.")
                    }
                    Step.BUDGET -> {
                        val c = currentWeight ?: 0.0; val g = goalWeight ?: c
                        val tdee = CalorieEngine.bmr(sex, c, heightIn, age) * activity.nonExerciseFactor
                        val budget = CalorieEngine.dailyBudget(tdee, pace, sex)
                        val weeks = if (pace > 0) (c - g) / pace else 0.0
                        SteadyCard {
                            Row { Text("Maintenance on a rest day", Modifier.weight(1f)); Text("${tdee.roundToIntSwift()} cal", fontWeight = FontWeight.Bold) }
                            Row { Text("Daily budget", Modifier.weight(1f)); Text("$budget cal", fontWeight = FontWeight.Bold) }
                            Row { Text("Protein target", Modifier.weight(1f)); Text("${CalorieEngine.proteinTargetGrams(g)} g", fontWeight = FontWeight.Bold) }
                            Row { Text("Time to goal", Modifier.weight(1f)); Text("about ${weeks.roundToIntSwift()} weeks", fontWeight = FontWeight.Bold) }
                        }
                        Dim("Each workout adds what it burns to that day. The budget also adjusts as your weight changes, and you can set your own later in Settings.")
                    }
                    Step.BASELINE -> {
                        WeightField("Current weight", currentWeight, { currentWeight = it })
                        Dim("Only used to work out what maintenance looks like for you. There's no goal weight in this mode and nothing counts down.")
                        Text("Streak style"); ChoiceChips(StreakMode.entries, streakMode, { it.shortLabel }) { streakMode = it }
                    }
                    Step.TRAINING -> {
                        WeightField("Current weight", currentWeight, { currentWeight = it })
                        LabeledSwitch("Eat at maintenance + training", eatAtMaintenance, { eatAtMaintenance = it },
                            "Off runs a small body-composition deficit, capped at ${Units.pace(1.0)}.")
                        if (!eatAtMaintenance) {
                            WeightField("Goal weight", goalWeight, { goalWeight = it })
                            ChoiceChips(listOf(0.5, 1.0), pace, { Units.pace(it) }) { pace = it }
                        }
                        Text("Streak style"); ChoiceChips(StreakMode.entries, streakMode, { it.shortLabel }) { streakMode = it }
                    }
                    Step.TRAINING_PEAKS -> {
                        Text("If you train from a plan in TrainingPeaks, Steady can read it. Today's session lands on your dashboard, and the fueling is built from its type, length, and intensity.")
                        OutlinedTextField(feedURL, { feedURL = it }, Modifier.fillMaxWidth(), label = { Text("Calendar sync link (optional)") }, singleLine = true)
                        if (feedURL.isNotBlank() && TrainingPeaksSync.normalize(feedURL) == null) Text("That doesn't look like a calendar URL.", color = MaterialTheme.colorScheme.error)
                        Dim("In TrainingPeaks: Account Settings → Calendar Sync. It's a private link, so treat it like a password. Steady reads it, stores it encrypted on this phone, and never writes back.")
                    }
                    Step.SWEAT -> {
                        Text("How salty is your sweat?")
                        SaltLoss.entries.forEach { s -> SteadyCard(tint = if (s == salt) MaterialTheme.colorScheme.primary else null, onClick = { salt = s }) { Text(s.label); Dim(s.cue) } }
                        LabeledSwitch("Weather-aware fueling", autoWeather, { autoWeather = it },
                            "Scales fluid and sodium to the day's heat and humidity. Location is asked for only when you tap to fetch conditions; you can always type them in instead.")
                    }
                    Step.HYDRATION -> {
                        Stepper("Daily water goal", Units.waterGoal(waterGoal), { waterGoal = steppedWaterGoal(waterGoal, false).coerceAtLeast(32) }, { waterGoal = steppedWaterGoal(waterGoal, true).coerceAtMost(256) })
                        Stepper("One tap of water adds", Units.water(waterStep), { waterStep = steppedWaterStep(waterStep, false) }, { waterStep = steppedWaterStep(waterStep, true) })
                        Stepper("Sleep goal", "${fmt(sleepGoal)} h", { if (sleepGoal > 5) sleepGoal -= 0.5 }, { if (sleepGoal < 11) sleepGoal += 0.5 })
                        Dim("Most adults do best with 7–9 hours of sleep.")
                    }
                    Step.CYCLE -> {
                        Text(if (sex == BiologicalSex.FEMALE) "Track your cycle alongside training and food?" else "Would cycle tracking be useful to you?")
                        ChoiceChips(listOf(true, false), cycleTracking, { if (it) "Yes, track it" else "No thanks" }) { cycleTracking = it }
                        Dim("Cycle data sits behind the same lock as your progress photos, never goes to Health Connect, and is never included in anything sent for a nutrition estimate. You can switch this off and erase all of it any time in Settings.")
                    }
                    Step.LABS -> {
                        LabeledSwitch("Use blood work", labsEnabled || mode.includesGeneralHealth || generalHealth, { labsEnabled = it })
                        Dim("Optional. Values stay on this device. They're framed as things to raise with your doctor, never medical advice.")
                        if (labsEnabled || mode.includesGeneralHealth || generalHealth) {
                            NumberField("LDL", ldl, { ldl = it }, suffix = "mg/dL"); NumberField("HDL", hdl, { hdl = it }, suffix = "mg/dL")
                            NumberField("Triglycerides", trig, { trig = it }, suffix = "mg/dL"); NumberField("Fasting glucose", glucose, { glucose = it }, suffix = "mg/dL")
                            NumberField("A1C", a1c, { a1c = it }, suffix = "%")
                        }
                    }
                    Step.AI -> {
                        KeySetup(vm) { stepIndex++ }
                        Dim("You can skip this and set it up later from the dashboard or Settings → AI & estimates.")
                    }
                    Step.PRIVACY -> {
                        Text("Your journal lives only on this phone. Progress photos, your cycle log and (if you choose) your weight sit behind your screen lock.")
                        Text("Backup PIN (optional)", fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(pin, { if (it.length <= 8 && it.all(Char::isDigit)) pin = it }, Modifier.fillMaxWidth(), label = { Text("PIN (4–8 digits)") },
                            singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                        OutlinedTextField(pinConfirm, { if (it.length <= 8 && it.all(Char::isDigit)) pinConfirm = it }, Modifier.fillMaxWidth(), label = { Text("Confirm PIN") },
                            singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                        if (pin.isNotEmpty() && pinConfirm.isNotEmpty() && pin != pinConfirm) Text("PINs don't match.", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                if (stepIndex > 0) TextButton(onClick = { stepIndex-- }) { Text("Back") }
                PrimaryButton(if (step == Step.PRIVACY) "Start tracking" else "Continue", Modifier.weight(1f), enabled = canContinue && !creating) { if (step == Step.PRIVACY) finish() else stepIndex++ }
            }
        }
    }
}
