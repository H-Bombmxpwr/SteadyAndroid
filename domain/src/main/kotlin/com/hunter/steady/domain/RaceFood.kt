package com.hunter.steady.domain

import java.time.LocalDate

// Port of Shared/RaceFood.swift. Eating for a race: the days before, the morning, and on the course. Numbers from the 2016
// joint position paper of the Academy of Nutrition and Dietetics, Dietitians of Canada, and ACSM.

/** What a race asks of one day's targets. */
data class RaceNeeds(/** A pace is set aside, not changed. */ val noDeficit: Boolean = false, /** At least this much carbohydrate, in grams per kilogram. */ val carbsPerKg: Double? = null)

object RaceFood {
    /** Races over 90 minutes run the stores down; shorter ones don't. */
    fun loads(goal: RaceGoal) = RaceEngine.raceMinutes(goal) > 90

    fun needs(goal: RaceGoal, weeks: List<RaceWeek>, date: LocalDate): RaceNeeds? {
        val left = date.daysTo(goal.day)
        if (left < 0) return null
        val phase = weeks.firstOrNull { date in it }?.phase
        if (phase != RacePhase.PEAK && phase != RacePhase.TAPER && left > 2) return null
        // 10–12 g/kg a day for 36–48 hours. The low end is hard enough to eat.
        val carbs = when { !loads(goal) -> null; left == 0 -> 7.0; left <= 2 -> 10.0; else -> null }
        return RaceNeeds(true, carbs)
    }

    /** Grams an hour while racing. */
    fun perHour(minutes: Double): IntRange? = when { minutes < 75 -> null; minutes <= 150 -> 30..60; else -> 60..90 }
    fun perHourText(minutes: Double) = perHour(minutes)?.let { "${it.first}–${it.last} g" } ?: "a few grams"

    data class Line(val title: String, val text: String)

    /** The whole plan, from two days out to the finish. */
    fun plan(goal: RaceGoal, weightLbs: Double): List<Line> {
        val kg = maxOf(30.0, weightLbs * LB_TO_KG); val minutes = RaceEngine.raceMinutes(goal)
        fun grams(perKg: Double) = (perKg * kg / 5).roundToIntSwift() * 5
        return buildList {
            add(if (loads(goal)) Line("Two days before", "${grams(10.0)}–${grams(12.0)} g of carbs a day: rice, pasta, bread, potatoes, juice. Go easy on fiber and fat.")
                else Line("The day before", "Eat as usual. A race this short doesn't need carb loading."))
            // The paper gives one to four grams per kilogram, one to four hours before.
            add(Line("Race morning, ${ClockText.format((goal.startsAt - 120 + 24 * 60) % (24 * 60))}",
                "A breakfast you know, with about ${grams(if (loads(goal)) 1.5 else 1.0)} g of carbs and little fat or fiber."))
            val range = perHour(minutes)
            add(Line("During", if (range != null) "${range.first}–${range.last} g of carbs an hour. A gel is about 25 g." +
                (if (range.last > 60) " Go past 60 only if you've practiced it, with a mix of glucose and fructose." else "") + " Drink to thirst, or to your sweat test."
                else if (minutes < 45) "Nothing but water if you want it." else "Water, and a few sips of sports drink if it helps."))
            add(Line("After", "A meal with carbs and protein within an hour or two."))
        }
    }
}
