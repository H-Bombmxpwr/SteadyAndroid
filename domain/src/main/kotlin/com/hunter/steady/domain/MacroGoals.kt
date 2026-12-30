package com.hunter.steady.domain

import kotlinx.serialization.Serializable

/**
 * Port of Shared/MacroGoals.swift. Carb and fat goals someone set for themselves, and the days of the week that
 * differ. Stored as JSON on [Plan]; everything unset stays automatic.
 */
@Serializable
data class MacroGoals(
    val carbs: Int? = null,
    val fat: Int? = null,
    /** Carbs less fiber, for a carb goal of your own. */
    val netCarbs: Boolean? = null,
    /** By weekday, 1 = Sunday. */
    val days: Map<Int, Day>? = null,
) {
    @Serializable
    data class Day(
        /** Added to that day's usual budget rather than replacing it, so a budget learned from your weight keeps moving underneath. */
        val calorieShift: Int? = null, val protein: Int? = null, val carbs: Int? = null, val fat: Int? = null,
    ) {
        val isEmpty get() = (calorieShift ?: 0) == 0 && protein == null && carbs == null && fat == null
    }

    fun day(weekday: Int): Day = days?.get(weekday) ?: Day()

    fun set(day: Day, weekday: Int): MacroGoals {
        val all = (days ?: emptyMap()).toMutableMap()
        if (day.isEmpty) all.remove(weekday) else all[weekday] = day
        return copy(days = all.ifEmpty { null })
    }

    val hasCarbGoal get() = carbs != null || days.orEmpty().values.any { it.carbs != null }

    /** What the daily shifts come to across the week, per day. */
    val averageShift: Int get() = (days.orEmpty().values.sumOf { it.calorieShift ?: 0 } / 7.0).roundToIntSwift()

    /**
     * [t] with these goals laid over it. [weekday] null means no day in particular: the usual goals only.
     * A shift down stops at [floor].
     */
    fun applied(t: DailyTargets, weekday: Int?, floor: Int): DailyTargets {
        val day = weekday?.let { day(it) } ?: Day()
        val shift = day.calorieShift ?: 0
        val calories = if (shift < 0) maxOf(minOf(t.calories, floor), t.calories + shift) else t.calories + shift
        val protein = day.protein ?: t.proteinGrams
        val myCarbs = day.carbs ?: carbs; val myFat = day.fat ?: fat
        // With one of the two set, the other takes the calories that are left.
        val left = (calories - protein * 4).toDouble()
        val restCarbs = myFat?.let { maxOf(0, ((left - it * 9) / 4).roundToIntSwift()) }
        val restFat = myCarbs?.let { maxOf(0, ((left - it * 4) / 9).roundToIntSwift()) }
        return DailyTargets(calories, protein, t.waterOunces, myCarbs ?: restCarbs ?: t.carbGrams, myFat ?: restFat ?: t.fatGrams,
            t.trainingLoad, netCarbs = myCarbs != null && netCarbs == true)
    }

    companion object {
        fun decode(s: String?): MacroGoals = s?.let { runCatching { FoodJSON.json.decodeFromString(serializer(), it) }.getOrNull() } ?: MacroGoals()
        fun encode(g: MacroGoals): String = FoodJSON.json.encodeToString(serializer(), g)
    }
}

val NutritionFacts.netCarbsGrams: Double get() = maxOf(0.0, carbsGrams - fiberGrams)
/** The carbs a goal is counted in. */
fun NutritionFacts.carbs(net: Boolean): Double = if (net) netCarbsGrams else carbsGrams
