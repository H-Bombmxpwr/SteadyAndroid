package com.hunter.steady.domain

import java.time.DayOfWeek
import java.time.LocalDate

/** Port of 75/Services/InsightsEngine.swift — 90-day on-device correlation mining. Nothing leaves the device. */
object InsightsEngine {
    data class Pattern(val id: String, val kind: String, val title: String, val detail: String)
    private const val MIN_SAMPLE = 4
    private fun avg(v: List<Double>) = if (v.isEmpty()) 0.0 else v.sum() / v.size
    private fun LocalDate.isWeekend() = dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY

    fun patterns(plan: Plan, sleep: Map<LocalDate, Double>, today: LocalDate): List<Pattern> {
        val cutoff = today.minusDays(90)
        val days = plan.days.filter { it.date >= cutoff && it.date < today }.sortedBy { it.date }
        if (days.isEmpty()) return emptyList()
        val weightBy = days.mapNotNull { d -> d.weight?.let { d.date to it } }.toMap()
        fun delta(d: DayLog): Double? { val w0 = weightBy[d.date] ?: return null; val w1 = weightBy[d.date.plusDays(1)] ?: return null; return w1 - w0 }
        val out = mutableListOf<Pattern>()

        val drink = days.filter { it.standardDrinks > 0 }.mapNotNull(::delta)
        val dry = days.filter { it.standardDrinks == 0.0 && it.hasActivity }.mapNotNull(::delta)
        if (drink.size >= MIN_SAMPLE && dry.size >= MIN_SAMPLE && avg(drink) - avg(dry) >= 0.25)
            out.add(Pattern("alcohol-weight", "alcohol", "Drinks show up on the scale",
                "Mornings after alcohol run %+.1f lb vs %+.1f lb after dry days (%d nights compared). Some is water weight — but it stalls the trend.".format(avg(drink), avg(dry), drink.size)))

        val eaten = days.filter { it.totalCalories > 0 }
        val short = eaten.filter { (sleep[it.date] ?: 0.0) > 0 && sleep[it.date]!! < 6.5 }
        val rested = eaten.filter { (sleep[it.date] ?: 0.0) >= 7 }
        if (short.size >= MIN_SAMPLE && rested.size >= MIN_SAMPLE) {
            val diff = avg(short.map { it.totalCalories.toDouble() }) - avg(rested.map { it.totalCalories.toDouble() })
            if (diff >= 100) out.add(Pattern("sleep-calories", "sleep", "Short sleep, bigger appetite",
                "You eat about ${diff.roundToIntSwift()} more calories on days after less than 6½ hours of sleep (${short.size} short nights vs ${rested.size} rested). Protecting sleep protects the budget."))
        }

        val salty = days.filter { it.totalFacts.sodiumMg > 2300 }.mapNotNull(::delta)
        val mild = days.filter { it.totalFacts.sodiumMg > 0 && it.totalFacts.sodiumMg <= 2300 }.mapNotNull(::delta)
        if (salty.size >= MIN_SAMPLE && mild.size >= MIN_SAMPLE && avg(salty) - avg(mild) >= 0.25)
            out.add(Pattern("sodium-weight", "weight", "Salty days spike the scale",
                "The morning after 2,300+ mg sodium the scale moves %+.1f lb vs %+.1f lb after lighter days. It's water, not fat — don't let it rattle you.".format(avg(salty), avg(mild))))

        val wd = eaten.filter { it.workouts.isNotEmpty() }; val rd = eaten.filter { it.workouts.isEmpty() }
        if (wd.size >= MIN_SAMPLE && rd.size >= MIN_SAMPLE) {
            val diff = avg(wd.map { it.totalCalories.toDouble() }) - avg(rd.map { it.totalCalories.toDouble() })
            if (diff >= 150) out.add(Pattern("workout-calories", "workout", "Training days eat bigger",
                "You average ${diff.roundToIntSwift()} more calories on workout days. Fine if it's fueling sessions — just know the 'I earned it' meals can outrun the burn."))
            else if (diff <= -150) out.add(Pattern("workout-calories", "workout", "Workouts keep the kitchen honest",
                "On workout days you eat about ${(-diff.swiftRounded()).toInt()} fewer calories — training days are your best eating days too."))
        }

        val we = eaten.filter { it.date.isWeekend() }; val wk = eaten.filter { !it.date.isWeekend() }
        if (we.size >= MIN_SAMPLE && wk.size >= MIN_SAMPLE) {
            val diff = avg(we.map { it.totalCalories.toDouble() }) - avg(wk.map { it.totalCalories.toDouble() })
            if (diff >= 150) out.add(Pattern("weekend-calories", "food", "Weekends run hot",
                "Saturdays and Sundays average ${diff.roundToIntSwift()} calories over your weekdays — roughly ${(diff * 2 / 7).roundToIntSwift()} a day spread across the week. Worth planning weekend meals first."))
        }
        return out
    }
}
