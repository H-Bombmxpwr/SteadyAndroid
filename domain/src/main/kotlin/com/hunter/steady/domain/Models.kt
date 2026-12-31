package com.hunter.steady.domain

import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId

// Port of Shared/Profile.swift, AppMode.swift, Plan.swift, DayLog.swift,
// Cycle.swift (model), MealSchedule.swift, CustomExercise.swift, Sweat.swift (model),
// PlannedWorkout.swift (model). Raw values are kept identical to Swift so
// interchange codecs and backups round-trip.

enum class BiologicalSex(val raw: String, val label: String) {
    MALE("male", "Male"), FEMALE("female", "Female"), UNSPECIFIED("unspecified", "Prefer not to say");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: UNSPECIFIED }
}

enum class ActivityLevel(val raw: String, val factor: Double, val nonExerciseFactor: Double, val label: String, val detail: String) {
    SEDENTARY("sedentary", 1.2, 1.2, "Sedentary", "Desk job, little exercise"),
    LIGHT("light", 1.375, 1.25, "Lightly active", "Exercise 1–3 days/week"),
    MODERATE("moderate", 1.55, 1.3, "Moderately active", "Exercise 3–5 days/week"),
    ACTIVE("active", 1.725, 1.35, "Active", "Exercise 6–7 days/week"),
    VERY_ACTIVE("veryActive", 1.9, 1.45, "Very active", "Hard training or physical job");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: MODERATE }
}

enum class AppMode(val raw: String, val label: String, val pitch: String, val detail: String) {
    WEIGHT_LOSS("weightLoss", "Weight Loss",
        "A calorie budget, a weight trend, and a streak. Everything points at the goal weight.",
        "Best if the goal is losing weight and keeping it off. Sets a daily deficit from your pace and adapts it as the scale moves."),
    ATHLETE("athlete", "Athlete",
        "Today's session up top, fuel built around it. Carbs by workout type, hydration by your own sweat rate.",
        "Best if you're training for something. Imports planned workouts from TrainingPeaks, eats at maintenance plus training, and fuels each session by type, length, and intensity."),
    GENERAL_HEALTH("generalHealth", "General Health",
        "Eat at maintenance and keep an eye on the rest — fiber, sodium, movement, cycle, blood work. No deficit, no training plan.",
        "Best if you're not chasing a number in either direction. Targets sit at maintenance, and the day is scored on what you actually did — food quality, water, movement, and whatever else you've switched on.");

    val deficitByDefault get() = this == WEIGHT_LOSS
    val tracksGoalWeight get() = this == WEIGHT_LOSS
    val includesGeneralHealth get() = this == GENERAL_HEALTH
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: WEIGHT_LOSS }
}

class UserProfile(
    var id: String = newId(),
    var createdAt: Instant,
    var birthDate: LocalDate,
    var heightInches: Double,
    var sex: BiologicalSex,
    var activityLevel: ActivityLevel,
    var mode: AppMode = AppMode.WEIGHT_LOSS,
    var generalHealth: Boolean = false,
    var cycleTracking: Boolean = false,
    var cycleTrackingOffered: Boolean = false,
) {
    val showsGeneralHealth get() = mode.includesGeneralHealth || generalHealth
    val cycleTrackingRelevant get() = sex == BiologicalSex.FEMALE || sex == BiologicalSex.UNSPECIFIED
    val cycleTrackingSuggested get() = sex == BiologicalSex.FEMALE
    /** `Calendar.dateComponents([.year], from: birthDate, to: Date()).year` */
    fun ageYears(today: LocalDate): Int = Period.between(birthDate, today).years
}

enum class WorkoutCategory(val raw: String, val label: String, val metEstimate: Double) {
    CARDIO("cardio", "Cardio", 8.5), STRENGTH("strength", "Strength", 5.0),
    MOBILITY("mobility", "Mobility", 2.8), SPORTS("sports", "Sports", 7.5), OTHER("other", "Other", 6.0);
    companion object { fun from(raw: String?, default: WorkoutCategory = OTHER) = entries.firstOrNull { it.raw == raw } ?: default }
}

enum class WorkoutIntensity(val raw: String, val label: String, val cue: String, val burnFactor: Double) {
    EASY("easy", "Easy", "Zone 2, can hold a conversation", 0.85),
    MODERATE("moderate", "Moderate", "Steady, breathing up, short sentences", 1.0),
    HARD("hard", "Hard", "Threshold or intervals, hard to talk", 1.2);
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: MODERATE }
}

enum class Meal(val raw: String, val label: String, val typicalMinutesOfDay: Int) {
    BREAKFAST("breakfast", "Breakfast", 7 * 60 + 30),
    MORNING_SNACK("morning_snack", "Morning Snack", 10 * 60),
    LUNCH("lunch", "Lunch", 12 * 60 + 30),
    AFTERNOON_SNACK("afternoon_snack", "Afternoon Snack", 15 * 60 + 30),
    DINNER("dinner", "Dinner", 18 * 60 + 30),
    DESSERT("dessert", "Dessert", 20 * 60 + 30);

    companion object {
        fun from(raw: String?): Meal? = entries.firstOrNull { it.raw == raw }
        /** `Meal.suggested(at:)` */
        fun suggested(minutesOfDay: Int): Meal = when {
            minutesOfDay < 10 * 60 -> BREAKFAST
            minutesOfDay < 11 * 60 + 30 -> MORNING_SNACK
            minutesOfDay < 14 * 60 + 30 -> LUNCH
            minutesOfDay < 17 * 60 -> AFTERNOON_SNACK
            minutesOfDay < 20 * 60 + 30 -> DINNER
            else -> DESSERT
        }
    }
}

data class NutritionFacts(
    var carbsGrams: Double = 0.0,
    var fatGrams: Double = 0.0,
    var saturatedFatGrams: Double = 0.0,
    var transFatGrams: Double = 0.0,
    var cholesterolMg: Double = 0.0,
    var sodiumMg: Double = 0.0,
    var fiberGrams: Double = 0.0,
    var sugarGrams: Double = 0.0,
    var addedSugarGrams: Double = 0.0,
    var potassiumMg: Double = 0.0,
    var calciumMg: Double = 0.0,
    var ironMg: Double = 0.0,
) {
    fun add(o: NutritionFacts) {
        carbsGrams += o.carbsGrams; fatGrams += o.fatGrams; saturatedFatGrams += o.saturatedFatGrams
        transFatGrams += o.transFatGrams; cholesterolMg += o.cholesterolMg; sodiumMg += o.sodiumMg
        fiberGrams += o.fiberGrams; sugarGrams += o.sugarGrams; addedSugarGrams += o.addedSugarGrams
        potassiumMg += o.potassiumMg; calciumMg += o.calciumMg; ironMg += o.ironMg
    }
    fun scaled(f: Double) = NutritionFacts(
        carbsGrams * f, fatGrams * f, saturatedFatGrams * f, transFatGrams * f, cholesterolMg * f,
        sodiumMg * f, fiberGrams * f, sugarGrams * f, addedSugarGrams * f, potassiumMg * f, calciumMg * f, ironMg * f,
    )
    fun plus(o: NutritionFacts) = copy().also { it.add(o) }
}

class FoodLog(
    var id: String = newId(),
    var name: String,
    var calories: Int,
    var proteinGrams: Int,
    var grams: Double? = null,
    /** "off" | "barcode" | "custom" | "ai" (+ "saved", "planned", "quick" etc. as source uses) */
    var source: String = "custom",
    /** "green" | "orange" | "red" */
    var density: String? = null,
    var meal: Meal? = null,
    var favorite: Boolean = false,
    var createdAt: Instant,
    var eatenAt: Instant? = null,
    var planningOpID: String? = null,
    var partialNutrition: Boolean = false,
    var facts: NutritionFacts = NutritionFacts(),
    /**
     * The unit the portion was entered in ("cup", "oz", "tortilla"…) and how many grams ONE of it weighs, so the day
     * view shows "⅓ cup" and the editor reopens in cups. Null = grams (or no weight at all). [grams] stays the truth.
     */
    var portionUnit: String? = null,
    var portionUnitGrams: Double? = null,
    /** The session this was taken during ([TrainingSession.skipKey]), for workout fuel. Such a food belongs to no meal. */
    var workoutKey: String? = null,
) {
    /** Put it in a meal. Workout fuel moved to a meal stops being fuel. */
    fun assignMeal(to: Meal?) { meal = to; if (to != null) workoutKey = null }

    /** Amount eaten in [portionUnit], when the log has both a weight and a unit. */
    val portionAmount: Double? get() {
        val g = grams?.takeIf { it > 0 } ?: return null
        val per = portionUnitGrams?.takeIf { it > 0 && portionUnit != null } ?: return null
        return g / per
    }
    val occurredAt: Instant get() = eatenAt ?: createdAt
    val timeWasAdjusted get() = eatenAt != null
    fun minutesOfDay(zone: ZoneId): Int {
        val t = occurredAt.atZone(zone); return t.hour * 60 + t.minute
    }
    /** Move to a clock time on the day it belongs to (only hour/minute of [time] matter). */
    fun setEatenTime(minutesOfDay: Int, day: LocalDate, tc: TimeContext) {
        eatenAt = tc.at(day, minutesOfDay)
    }
    fun copyLog(id: String = newId()) = FoodLog(id, name, calories, proteinGrams, grams, source, density, meal,
        favorite, createdAt, eatenAt, planningOpID, partialNutrition, facts.copy(), portionUnit, portionUnitGrams, workoutKey)
}

/**
 * What kind of set this was. Warm-ups and drop sets are logged but don't count toward progression ("hit 3×8 at 135")
 * or a workout's targets; a set to failure is a working set that also records you went all out.
 */
enum class SetType(val raw: String, val label: String, val badge: String) {
    NORMAL("normal", "Working set", ""), WARMUP("warmup", "Warm-up", "W"), DROP("drop", "Drop set", "D"), FAILURE("failure", "To failure", "F");
    /** Counts toward progression and targets. */
    val isWorking get() = this == NORMAL || this == FAILURE
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: NORMAL }
}

class SetLog(
    var id: String = newId(),
    var exerciseName: String,
    var setIndex: Int = 0,
    var reps: Int = 0,
    var weightLbs: Double? = null,
    var createdAt: Instant,
    var type: SetType = SetType.NORMAL,
    /** Shared by the exercises done back to back with this one. */
    var superset: String? = null,
) {
    fun copy(reps: Int = this.reps, weightLbs: Double? = this.weightLbs, setIndex: Int = this.setIndex, type: SetType = this.type, superset: String? = this.superset) =
        SetLog(id, exerciseName, setIndex, reps, weightLbs, createdAt, type, superset)
}

/** What a watch measured during a workout, as far as the health provider passed it on. */
data class RecordedStats(val calories: Int? = null, val miles: Double? = null, val heartRate: Int? = null) {
    /** "5.2 mi · 148 bpm avg"; null when there's neither. */
    val distanceAndHeartRate: String? get() {
        val parts = mutableListOf<String>()
        miles?.let { if (it > 0) parts.add(Units.distance(it)) }
        heartRate?.let { if (it > 0) parts.add("$it bpm avg") }
        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }
}

class WorkoutLog(
    var id: String = newId(),
    var name: String,
    var minutes: Int,
    var outdoor: Boolean = false,
    var category: WorkoutCategory = WorkoutCategory.OTHER,
    var intensity: WorkoutIntensity = WorkoutIntensity.MODERATE,
    var startHour: Int? = null,
    var startMinute: Int? = null,
    var createdAt: Instant,
    /** Health-provider record ID (HealthKit UUID on iOS, Health Connect id on Android). Dedupe key. */
    var healthKitID: String? = null,
    var scheduledKey: String? = null,
    val sets: MutableList<SetLog> = mutableListOf(),
    /** What the watch measured, for logs that came from the health provider. */
    var recordedCalories: Int? = null,
    var recordedMiles: Double? = null,
    var recordedHeartRate: Int? = null,
    /** How it felt, 1 to 10, and a line about it. */
    var effort: Int? = null,
    var effortNote: String? = null,
) {
    /** Null unless a device recorded this. */
    val recorded: RecordedStats? get() = if (healthKitID == null) null else RecordedStats(recordedCalories, recordedMiles, recordedHeartRate)

    /** "52 min · outdoors · 480 cal · 5.2 mi · 148 bpm avg" */
    val summary: String get() {
        val parts = mutableListOf("$minutes min")
        if (outdoor) parts.add("outdoors")
        recordedCalories?.let { parts.add("$it cal") }
        recorded?.distanceAndHeartRate?.let { parts.add(it) }
        return parts.joinToString(" · ")
    }

    /** Take on what a device measured, keeping anything it didn't. Returns whether that changed anything. */
    fun fill(from: RecordedStats): Boolean {
        val before = Triple(recordedCalories, recordedMiles, recordedHeartRate)
        recordedCalories = recordedCalories ?: from.calories
        recordedMiles = recordedMiles ?: from.miles
        recordedHeartRate = recordedHeartRate ?: from.heartRate
        return before != Triple(recordedCalories, recordedMiles, recordedHeartRate)
    }

    fun minutesOfDay(zone: ZoneId): Int {
        startHour?.let { return it * 60 + (startMinute ?: 0) }
        val t = createdAt.atZone(zone); return t.hour * 60 + t.minute
    }
}

class PhotoEntry(var id: String = newId(), var filename: String, var createdAt: Instant)

class DayLog(
    var id: String = newId(),
    var date: LocalDate,
    var weight: Double? = null,
    var waterOunces: Int = 0,
    var caloriesEaten: Int = 0,
    var proteinGrams: Int = 0,
    var standardDrinks: Double = 0.0,
    var takenSupplements: MutableList<String> = mutableListOf(),
    var notes: String? = null,
    var wakeHour: Int? = null,
    var wakeMinute: Int? = null,
    var skippedMealsRaw: MutableList<String> = mutableListOf(),
    var bigMealRaw: String? = null,
    var skippedWorkoutsRaw: MutableList<String> = mutableListOf(),
    val workouts: MutableList<WorkoutLog> = mutableListOf(),
    val foods: MutableList<FoodLog> = mutableListOf(),
    val photos: MutableList<PhotoEntry> = mutableListOf(),
    /** The part of an ounce [waterOunces] can't hold, so 250 ml stays 250 ml. */
    var waterExtra: Double = 0.0,
    /** Meals and sessions dragged to another time today: "meal:lunch=780", "session:<skipKey>=1020". Read through [movedTime]. */
    var movedTimesRaw: MutableList<String> = mutableListOf(),
    /** The targets this day finished with ([SavedTargets]), as JSON. */
    var targetsData: String? = null,
) {
    /** Everything drunk, in ounces. */
    val water: Double get() = waterOunces + waterExtra

    /** Less than nothing takes some back. */
    fun addWater(ounces: Double) {
        val total = maxOf(0.0, water + ounces)
        // Eight 250 ml glasses are 67.628 oz however they were added up.
        waterOunces = kotlin.math.floor(total + 0.0001).toInt()
        val rest = total - waterOunces
        waterExtra = if (rest < 0.001) 0.0 else rest
    }

    /** Where a meal or session was dragged to, in minutes of the day. */
    fun movedTime(key: String): Int? = movedTimesRaw.lastOrNull { it.startsWith("$key=") }?.drop(key.length + 1)?.toIntOrNull()

    /** Move it for this day only; null puts it back. */
    fun setMovedTime(key: String, to: Int?) {
        movedTimesRaw.removeAll { it.startsWith("$key=") }
        if (to != null) movedTimesRaw.add("$key=${to.coerceIn(0, 23 * 60 + 45)}")
    }

    /**
     * Nothing at all recorded: no food, water, weight, workouts, photos, supplements, drinks, notes, quick-adds,
     * or changes to the day's shape.
     */
    val isBlank: Boolean get() = !hasActivity && !hasDayShapeChanges && proteinGrams == 0 && caloriesEaten == 0 && wakeMinute == null

    val workoutMinutes get() = workouts.sumOf { it.minutes }
    val alcoholCalories get() = (standardDrinks * 98).roundToIntSwift()
    val foodCalories get() = foods.sumOf { it.calories }
    val foodProtein get() = foods.sumOf { it.proteinGrams }
    val totalCalories get() = caloriesEaten + foodCalories + alcoholCalories
    val totalProtein get() = proteinGrams + foodProtein

    val hasActivity: Boolean
        get() = weight != null || water > 0 || totalCalories > 0 || foods.isNotEmpty() ||
            workouts.isNotEmpty() || photos.isNotEmpty() || takenSupplements.isNotEmpty() ||
            standardDrinks > 0 || !(notes ?: "").isEmpty()

    val totalFacts: NutritionFacts get() = NutritionFacts().also { f -> foods.forEach { f.add(it.facts) } }

    fun foods(meal: Meal?): List<FoodLog> = foods.filter { it.meal == meal && it.workoutKey == null }.sortedBy { it.occurredAt }
    fun calories(meal: Meal?) = foods(meal).sumOf { it.calories }
    fun protein(meal: Meal?) = foods(meal).sumOf { it.proteinGrams }
    fun facts(meal: Meal?) = NutritionFacts().also { f -> foods(meal).forEach { f.add(it.facts) } }

    val wakeMinutesOfDay: Int? get() = wakeHour?.let { it * 60 + (wakeMinute ?: 0) }
    val skippedMeals: Set<Meal> get() = skippedMealsRaw.mapNotNull { Meal.from(it) }.toSet()
    var bigMeal: Meal?
        get() = Meal.from(bigMealRaw)
        set(v) { bigMealRaw = v?.raw }

    fun isSkipped(meal: Meal) = skippedMealsRaw.contains(meal.raw)
    fun isWorkoutSkipped(key: String) = skippedWorkoutsRaw.contains(key)

    fun setWorkoutSkipped(key: String, skipped: Boolean) {
        if (skipped) { if (!skippedWorkoutsRaw.contains(key)) skippedWorkoutsRaw.add(key) }
        else skippedWorkoutsRaw.removeAll { it == key }
    }

    fun setSkipped(meal: Meal, skipped: Boolean) {
        if (skipped) {
            if (skippedMealsRaw.contains(meal.raw)) return
            skippedMealsRaw.add(meal.raw)
            if (bigMealRaw == meal.raw) bigMealRaw = null
        } else skippedMealsRaw.removeAll { it == meal.raw }
    }

    fun setBigMealChoice(meal: Meal?) {
        bigMealRaw = meal?.raw
        if (meal != null) skippedMealsRaw.removeAll { it == meal.raw }
    }

    fun setWake(hour: Int?, minute: Int?) { wakeHour = hour; wakeMinute = minute }

    fun resetDayShape() {
        wakeHour = null; wakeMinute = null; skippedMealsRaw.clear(); bigMealRaw = null; skippedWorkoutsRaw.clear(); movedTimesRaw.clear()
    }

    val hasDayShapeChanges get() = wakeHour != null || skippedMealsRaw.isNotEmpty() || bigMealRaw != null || skippedWorkoutsRaw.isNotEmpty() || movedTimesRaw.isNotEmpty()

    /**
     * `addFood(_:meal:at:)`. [atMinutes] is when it was actually eaten. A
     * backfilled day (not today) lands at the meal's usual time on its own day.
     */
    fun addFood(log: FoodLog, meal: Meal?, atMinutes: Int? = null, tc: TimeContext) {
        if (meal != null) log.assignMeal(meal)
        if (atMinutes != null) log.setEatenTime(atMinutes, date, tc)
        else if (date != tc.today()) {
            val typical = (log.meal ?: Meal.LUNCH).typicalMinutesOfDay
            log.eatenAt = tc.at(date, typical)
        }
        foods.add(log)
    }

    /** `appendFoods` — several foods, a minute apart, committed by the caller in one transaction. */
    fun appendFoods(logs: List<FoodLog>, meal: Meal?, atMinutes: Int? = null, tc: TimeContext) {
        logs.forEachIndexed { offset, log ->
            if (meal != null) log.assignMeal(meal)
            if (atMinutes != null) log.setEatenTime(atMinutes + offset, date, tc)
            else if (date != tc.today()) {
                val typical = (log.meal ?: Meal.LUNCH).typicalMinutesOfDay + offset
                log.eatenAt = tc.at(date, typical)
            }
            foods.add(log)
        }
    }

    fun detachFoods(logs: List<FoodLog>) {
        val ids = logs.map { it.id }.toSet(); foods.removeAll { it.id in ids }
    }

    /** Move a whole meal to a clock time, items kept in order a minute apart. */
    fun setMealTime(meal: Meal?, minutesOfDay: Int, tc: TimeContext) {
        foods(meal).forEachIndexed { offset, food -> food.setEatenTime(minutesOfDay + offset, date, tc) }
    }

    /**
     * Move foods to another meal. They keep their order and get that meal's time: right after its existing items,
     * or [mealStartMinutes] (the meal's scheduled time) when it's empty — so breakfast moved to dinner isn't left at 7:30 AM.
     */
    fun moveFoods(ids: Set<String>, to: Meal, mealStartMinutes: Int, tc: TimeContext) {
        val moving = foods.filter { it.id in ids }.sortedBy { it.occurredAt }
        val staying = foods(to).filter { it.id !in ids }
        val start = staying.lastOrNull()?.let { it.minutesOfDay(tc.zone) + 1 } ?: mealStartMinutes
        moving.forEachIndexed { i, f -> f.assignMeal(to); f.setEatenTime((start + i).coerceIn(0, 1439), date, tc) }
    }

    fun removeFood(id: String) { foods.removeAll { it.id == id } }
    fun removeMeal(meal: Meal?) { val doomed = foods(meal).map { it.id }.toSet(); foods.removeAll { it.id in doomed } }

    fun isCheckedOff(session: TrainingSession) = workouts.any { it.scheduledKey == session.skipKey }

    fun setCheckedOff(session: TrainingSession, done: Boolean, now: Instant) {
        if (done) {
            if (isCheckedOff(session)) return
            val log = WorkoutLog(name = session.name, minutes = session.minutes, category = session.category,
                intensity = session.intensity, startHour = session.hour, startMinute = session.minute, createdAt = now)
            log.scheduledKey = session.skipKey
            workouts.add(log)
            setWorkoutSkipped(session.skipKey, false)
        } else workouts.removeAll { it.scheduledKey == session.skipKey }
    }

    companion object {
        fun moveKey(meal: Meal) = "meal:${meal.raw}"
        fun moveKey(sessionSkipKey: String) = "session:$sessionSkipKey"
    }
}

class PresetExercise(
    var id: String = newId(),
    var name: String,
    var orderIndex: Int = 0,
    var sets: Int = 3,
    var reps: Int = 10,
    var weightLbs: Double? = null,
    var incrementLbs: Double? = null,
    var repRangeLow: Int? = null,
    var repRangeHigh: Int? = null,
    var dropToBottomOnIncrease: Boolean = true,
    /** Shared by neighbours done back to back ([Superset]). */
    var superset: String? = null,
    /** Rest after each set; null is the usual one from Settings. */
    var restSeconds: Int? = null,
) {
    fun copy(id: String = this.id, name: String = this.name, orderIndex: Int = this.orderIndex, sets: Int = this.sets, reps: Int = this.reps, weightLbs: Double? = this.weightLbs,
             incrementLbs: Double? = this.incrementLbs, repRangeLow: Int? = this.repRangeLow, repRangeHigh: Int? = this.repRangeHigh,
             dropToBottomOnIncrease: Boolean = this.dropToBottomOnIncrease, superset: String? = this.superset, restSeconds: Int? = this.restSeconds) =
        PresetExercise(id, name, orderIndex, sets, reps, weightLbs, incrementLbs, repRangeLow, repRangeHigh, dropToBottomOnIncrease, superset, restSeconds)

    val repRange: IntRange? get() {
        val lo = repRangeLow ?: return null; val hi = repRangeHigh ?: return null
        return if (lo <= hi) lo..hi else null
    }
    val targetText: String get() {
        var t = "$sets×$reps"
        repRange?.let { t += " (${it.first}–${it.last})" }
        weightLbs?.let { if (it > 0) t += " @ ${Units.lift(it)}" }
        return t
    }
}

/** `Double.formatted()` for simple values: drops a trailing ".0". */
fun formatSwiftNumber(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString() else "%s".format(v.toBigDecimal().stripTrailingZeros().toPlainString())

class WorkoutPreset(
    var id: String = newId(),
    var name: String,
    var defaultMinutes: Int = 45,
    var outdoor: Boolean = false,
    var category: WorkoutCategory = WorkoutCategory.OTHER,
    var notes: String? = null,
    var createdAt: Instant,
    val exercises: MutableList<PresetExercise> = mutableListOf(),
    /**
     * Set when this was built from an imported session: what it looked like as built. While it still matches,
     * re-syncing may refresh or retire it; once it doesn't, the person has edited it and it's theirs.
     */
    var importFingerprint: String? = null,
) {
    val orderedExercises get() = exercises.sortedBy { it.orderIndex }
    val isRestDay get() = name == REST_DAY_NAME
    companion object { const val REST_DAY_NAME = "Rest Day" }
}

class WorkoutScheduleEntry(
    var id: String = newId(),
    /** 1 = Sunday … 7 = Saturday */
    var weekday: Int,
    var name: String,
    var minutes: Int = 45,
    var hour: Int = 7,
    var minute: Int = 0,
    var calendarEventID: String? = null,
    var category: WorkoutCategory = WorkoutCategory.CARDIO,
    var intensity: WorkoutIntensity = WorkoutIntensity.MODERATE,
) {
    val isRest get() = name == WorkoutPreset.REST_DAY_NAME
}

enum class SupplementFrequency(val raw: String, val label: String) {
    DAILY("daily", "Daily"), WEEKLY("weekly", "Weekly");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: DAILY }
}

class Supplement(
    var id: String = newId(),
    var name: String,
    var hour: Int = 8,
    var minute: Int = 0,
    var remind: Boolean = true,
    var frequency: SupplementFrequency = SupplementFrequency.DAILY,
    var weekday: Int = 2,
    var createdAt: Instant,
) {
    fun isDue(date: LocalDate) = frequency == SupplementFrequency.DAILY || date.swiftWeekday == weekday
}

class MeasurementLog(
    var id: String = newId(),
    var date: LocalDate,
    var waist: Double? = null,
    var hips: Double? = null,
    var chest: Double? = null,
    var arm: Double? = null,
    var thigh: Double? = null,
) {
    val isEmpty get() = waist == null && hips == null && chest == null && arm == null && thigh == null
}

class LabResult(
    var id: String = newId(),
    var date: LocalDate,
    var ldl: Double? = null,
    var hdl: Double? = null,
    var triglycerides: Double? = null,
    var fastingGlucose: Double? = null,
    var a1c: Double? = null,
    var ferritin: Double? = null,
    var hemoglobin: Double? = null,
    var transferrinSaturation: Double? = null,
) {
    val isEmpty get() = ldl == null && hdl == null && triglycerides == null && fastingGlucose == null && a1c == null &&
        ferritin == null && hemoglobin == null && transferrinSaturation == null
    val hasIronMarkers get() = ferritin != null || hemoglobin != null || transferrinSaturation != null
}

class PlannedWorkout(
    var id: String = newId(),
    var date: LocalDate,
    var name: String,
    var minutes: Int = 60,
    var hour: Int = 7,
    var minute: Int = 0,
    var category: WorkoutCategory = WorkoutCategory.CARDIO,
    var intensity: WorkoutIntensity = WorkoutIntensity.MODERATE,
    var details: String? = null,
    /** "trainingpeaks" | "intervals" | "calendar:<name>" | "manual" | "race" | "friends" | "coach:<name>" */
    var source: String = "manual",
    var externalID: String? = null,
    var tss: Double? = null,
    var distanceMiles: Double? = null,
    var completedAt: Instant? = null,
    var createdAt: Instant,
    /** A workout has been built in the library for this session. Once is enough: deleting that workout shouldn't bring it back on every sync. */
    var workoutBuilt: Boolean = false,
    /** The calendar didn't say how long, so [minutes] is a guess. */
    var lengthUnknown: Boolean = false,
    /** What the person changed on a calendar's workout ([PlanEdits]), as JSON. */
    var editsData: String? = null,
) {
    /** From a connected calendar: TrainingPeaks, Intervals.icu, or "calendar:<name>". */
    val isImported get() = source != "manual" && source != RACE_SOURCE && !joinsDay
    /** Agreed with a friend. */
    val isFromFriend get() = source == FRIENDS_SOURCE
    /** Put there by the person's coach on Steady. */
    val isFromCoach get() = source.startsWith(COACH_PREFIX)
    val coachName get() = if (isFromCoach) source.removePrefix(COACH_PREFIX) else null
    /** On top of whatever else the day holds, rather than in place of it. */
    val joinsDay get() = isFromFriend || isFromCoach
    val isRest get() = name == WorkoutPreset.REST_DAY_NAME
    companion object { const val RACE_SOURCE = "race"; const val FRIENDS_SOURCE = "friends"; const val COACH_PREFIX = "coach:" }
}

class SweatTest(
    var id: String = newId(),
    var date: Instant,
    var preWeightLbs: Double,
    var postWeightLbs: Double,
    var fluidOunces: Double,
    var minutes: Int,
    var category: WorkoutCategory = WorkoutCategory.CARDIO,
    var intensity: WorkoutIntensity = WorkoutIntensity.MODERATE,
    var tempF: Double? = null,
    var humidityPercent: Double? = null,
    var notes: String? = null,
    var createdAt: Instant,
) {
    val hours get() = maxOf(1, minutes).toDouble() / 60.0
    val sweatLiters: Double get() {
        val lost = (preWeightLbs - postWeightLbs) * LB_TO_KG
        val drank = fluidOunces * OZ_TO_LITERS
        return maxOf(0.0, lost + drank)
    }
    val sweatRateLitersPerHour get() = sweatLiters / hours
    val sweatRateOuncesPerHour get() = sweatRateLitersPerHour * LITERS_TO_OZ
    val dehydrationPercent get() = if (preWeightLbs <= 0) 0.0 else (preWeightLbs - postWeightLbs) / preWeightLbs * 100
    val isPlausible get() = minutes >= 20 && sweatRateLitersPerHour > 0.1 && sweatRateLitersPerHour < 4.0
    val conditionsText: String? get() {
        val t = tempF ?: return null
        var text = Units.temperature(t)
        humidityPercent?.let { text += " · ${it.roundToIntSwift()}% RH" }
        return text
    }
}

enum class CycleFlow(val raw: String) {
    SPOTTING("spotting"), LIGHT("light"), MEDIUM("medium"), HEAVY("heavy");
    val label get() = raw.replaceFirstChar { it.uppercase() }
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: MEDIUM }
}

class CycleEntry(
    var id: String = newId(),
    var startDate: LocalDate,
    var endDate: LocalDate? = null,
    var flow: CycleFlow = CycleFlow.MEDIUM,
    var symptoms: MutableList<String> = mutableListOf(),
    var notes: String? = null,
    var createdAt: Instant,
) {
    val isOngoing get() = endDate == null
    val periodLength: Int? get() = endDate?.let { startDate.daysTo(it) + 1 }
}

object CycleSymptom {
    val all = listOf("Cramps", "Headache", "Bloating", "Fatigue", "Low mood", "Cravings", "Poor sleep", "Sore breasts", "Back pain")
}

class MealSlot(
    var id: String = newId(),
    var meal: Meal,
    var hour: Int,
    var minute: Int = 0,
    var share: Double = 1.0,
    var enabled: Boolean = true,
    var orderIndex: Int = 0,
    var customName: String? = null,
) {
    val label: String get() { val c = (customName ?: "").trim(); return if (c.isEmpty()) meal.label else c }
    val minutesOfDay get() = hour * 60 + minute

    companion object {
        fun defaultSchedule() = listOf(
            MealSlot(meal = Meal.BREAKFAST, hour = 7, minute = 0, share = 1.0, enabled = true, orderIndex = 0),
            MealSlot(meal = Meal.MORNING_SNACK, hour = 10, minute = 0, share = 0.4, enabled = false, orderIndex = 1),
            MealSlot(meal = Meal.LUNCH, hour = 12, minute = 30, share = 1.2, enabled = true, orderIndex = 2),
            MealSlot(meal = Meal.AFTERNOON_SNACK, hour = 15, minute = 30, share = 0.4, enabled = false, orderIndex = 3),
            MealSlot(meal = Meal.DINNER, hour = 18, minute = 30, share = 1.4, enabled = true, orderIndex = 4),
            MealSlot(meal = Meal.DESSERT, hour = 20, minute = 30, share = 0.3, enabled = false, orderIndex = 5),
        )
    }
}

class CustomExercise(
    var id: String = newId(),
    var name: String,
    var category: String = "strength",
    var muscle: String = "",
    var equipment: String = "",
    var steps: MutableList<String> = mutableListOf(),
    /** Private file name of the user's photo, stored outside the DB. */
    var photoFile: String? = null,
    var createdAt: Instant,
)
