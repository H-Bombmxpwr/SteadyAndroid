package com.hunter.steady.domain

import java.time.Instant
import java.time.LocalDate

// Port of Shared/WorkoutFuel.swift. Gels, chews and drinks taken during a workout: ordinary food logs, so they count
// in the day's calories, carbs and sodium, but tied to a session instead of a meal.

/** Everything taken during a workout today, in order. */
val DayLog.workoutFuel: List<FoodLog> get() = foods.filter { it.workoutKey != null }.sortedWith(compareBy({ it.occurredAt }, { it.createdAt }))

/**
 * What was taken during [session], one of the day's [among]. A session's key can change after the fact (a weekly slot
 * is moved, or a logged workout gets a new time), so fuel whose session can't be found goes to the closest one.
 */
fun DayLog.fuel(session: TrainingSession, among: List<TrainingSession>, tc: TimeContext): List<FoodLog> {
    val keys = among.map { it.skipKey }.toSet()
    fun away(s: TrainingSession, minute: Int): Int { val end = s.startMinutes + s.minutes; return if (minute < s.startMinutes) s.startMinutes - minute else maxOf(0, minute - end) }
    return workoutFuel.filter { food ->
        if (food.workoutKey in keys) food.workoutKey == session.skipKey
        else among.minByOrNull { away(it, food.minutesOfDay(tc.zone)) }?.skipKey == session.skipKey
    }
}

fun DayLog.addFuel(log: FoodLog, session: TrainingSession, tc: TimeContext) {
    log.meal = null; log.workoutKey = session.skipKey
    log.eatenAt = fuelTime(session, tc)
    foods.add(log)
}

/** Now, while the workout is ahead or under way. Afterwards, halfway through it. */
fun DayLog.fuelTime(session: TrainingSession, tc: TimeContext): Instant {
    val now = tc.now(); val start = tc.at(date, session.startMinutes)
    if (date == tc.today() && now <= start.plusSeconds(session.minutes * 60L)) return now
    return start.plusSeconds(session.minutes * 30L)
}

/** What a session's fuel adds up to. */
class FuelTaken(foods: List<FoodLog>) {
    val carbs = foods.sumOf { it.facts.carbsGrams }.roundToIntSwift()
    val sodium = foods.sumOf { it.facts.sodiumMg }.roundToIntSwift()
    val calories = foods.sumOf { it.calories }
    /** "45 of 90 g carbs", or "45 g carbs" when the session has no target. */
    fun line(target: Int) = if (target > 0) "$carbs of $target g carbs" else "$carbs g carbs"
}

/** The one-tap fuels. Typical label values for one serving; what someone changes them to is what the button logs next time. */
enum class QuickFuel(val label: String, private val calories: Int, private val carbs: Double, private val sugar: Double, private val sodium: Double, private val grams: Double) {
    GEL("Gel", 100, 25.0, 10.0, 60.0, 32.0), CHEWS("Chews", 100, 24.0, 13.0, 70.0, 30.0), DRINK("Drink mix", 80, 21.0, 19.0, 380.0, 22.0);

    /** [earlier] newest first. */
    fun log(earlier: List<FoodLog>, now: Instant): FoodLog {
        earlier.firstOrNull { it.name == label }?.let { return it.copyLog().also { c -> c.createdAt = now; c.eatenAt = null; c.favorite = false; c.planningOpID = null } }
        return FoodLog(name = label, calories = calories, proteinGrams = 0, grams = grams, createdAt = now,
            facts = NutritionFacts(carbsGrams = carbs, sugarGrams = sugar, addedSugarGrams = sugar, sodiumMg = sodium))
    }
}

/** This fuel with the numbers off its own label. No [calories] means they come from the carbs. */
fun FoodLog.labeled(name: String, carbs: Double, sodium: Double, calories: Int?): FoodLog = copyLog(id).also {
    it.name = name.trim(); it.calories = calories ?: (carbs * 4).roundToIntSwift()
    it.facts = facts.copy(carbsGrams = carbs, sodiumMg = sodium, sugarGrams = minOf(facts.sugarGrams, carbs), addedSugarGrams = minOf(facts.addedSugarGrams, carbs))
    // The old serving's weight says nothing about this one.
    if (carbs != facts.carbsGrams) { it.grams = null; it.portionUnit = null; it.portionUnitGrams = null }
}
/** Its calories are just its carbs, near enough, so they should follow when the carbs change. */
val FoodLog.caloriesAreCarbs get() = kotlin.math.abs(calories - facts.carbsGrams * 4) <= 10

/** Fuel used before, newest first and one of each, so the sheet can offer it again. */
fun Plan.recentFuel(limit: Int = 12): List<FoodLog> = days.sortedByDescending { it.date }.asSequence()
    .flatMap { it.workoutFuel.reversed().asSequence() }.distinctBy { it.name.lowercase() }.take(limit).toList()

fun LocalDate.isFuture(tc: TimeContext) = this > tc.today()
