package com.hunter.steady.domain

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate

// Port of Shared/PlanStops.swift and Shared/Bedtime.swift.

/** One thing still to do on the day plan, small enough for a widget or a row on the dashboard. */
@Serializable
data class PlanStop(
    val minutes: Int,
    /** "Chicken rice bowl", or "Lunch" when nothing's been picked. */
    val title: String,
    /** "Lunch · about 610 cal" / "90 min · Hard". */
    val detail: String,
    val isWorkout: Boolean,
) { val time: String get() = ClockText.format(minutes % (24 * 60)) }

object PlanStops {
    /** What's left of a day, in order, straight from the day plan: nothing eaten, done, skipped or called off. */
    fun stops(g: SteadyGraph, date: LocalDate, now: Instant, tc: TimeContext): List<PlanStop> {
        val plan = g.plan ?: return emptyList(); val profile = g.profile ?: return emptyList()
        val day = plan.dayLog(date) ?: DayLog(date = date)
        val built = MealPlanEngine.planFor(date, day, plan, profile, CalorieEngine.targets(profile, plan, date, tc), now = now, tc = tc)
        val dishes = g.assignments.filter { it.date == date && it.status == AssignmentStatus.PLANNED }
        val clock = if (date == tc.dayOf(now)) tc.minutesOfDay(now) else 0
        return built.items.mapNotNull { item ->
            when (item) {
                is MealPlanEngine.Item.MealItem -> {
                    val m = item.meal
                    // Two hours past and not logged: at ten at night, lunch isn't what's next.
                    if (m.minutesOfDay + 120 <= clock || m.skipped || m.isLocked || m.eatenCalories > 0) return@mapNotNull null
                    val key = if (m.isSynthetic) "${m.role.raw}-${m.meal.raw}" else "slot-${m.meal.raw}"
                    val dish = dishes.firstOrNull { it.occurrenceKey == key }
                    PlanStop(m.minutesOfDay, dish?.title ?: m.label, if (dish == null) "about ${m.calories} cal" else "${m.label} · about ${m.calories} cal", false)
                }
                is MealPlanEngine.Item.SessionItem -> {
                    val s = item.block
                    if (s.isSkipped || s.session.completed) null
                    else PlanStop(s.minutesOfDay, s.session.name, "${s.session.minutes} min · ${s.session.intensity.label}", true)
                }
            }
        }
    }

    /**
     * When to be in bed for a full night before the next day's first thing. Counted in minutes after midnight of
     * [date], so 22:30 is 1350.
     */
    fun bedtime(g: SteadyGraph, after: LocalDate, tc: TimeContext): Pair<Int, String>? {
        val plan = g.plan ?: return null
        val next = after.plusDays(1)
        val first = stops(g, next, tc.startOfDay(next), tc).firstOrNull() ?: return null
        // Time to get up and out for a session, less for breakfast.
        val wake = first.minutes - if (first.isWorkout) 60 else 30
        val bed = 24 * 60 + wake - (plan.sleepGoalHours * 60).toInt()
        // A plan that starts at noon says nothing about when to sleep.
        if (bed !in 19 * 60..26 * 60) return null
        return bed to "${first.title} at ${first.time}"
    }
}

/** 7.5 → "7h 30m", 8 → "8h". */
fun sleepText(hours: Double): String {
    val minutes = (hours * 60).roundToIntSwift(); val h = minutes / 60; val m = minutes % 60
    return when { h == 0 -> "${m}m"; m == 0 -> "${h}h"; else -> "${h}h ${m}m" }
}

/** The last fortnight of sleep, as far as bedtime cares. Kept, so tonight's reminder can be set without asking the health provider. */
@Serializable
data class SleepWeek(/** The last seven nights with a record, newest first. */ val nights: List<Double> = emptyList(), val wakes: List<Int> = emptyList())

/** When to go to bed: tomorrow's start, less a night's sleep, and a little earlier after a short week. */
data class Bedtime(
    /** Minutes after midnight of the evening's date, so 22:30 is 1350 and half past midnight is 1470. */
    val minutes: Int,
    /** What it's for: "Easy Run at 7:00 AM". */
    val reason: String,
    /** How much earlier than usual, to make up for short nights. */
    val earlier: Int = 0,
    /** The average night behind [earlier], in hours. */
    val average: Double? = null,
) {
    val time: String get() = ClockText.format(minutes % (24 * 60))

    /** "8h of sleep before Easy Run at 7:00 AM." */
    fun line(goal: Double): String {
        var text = "${sleepText(goal)} of sleep before $reason"
        if (earlier > 0 && average != null) text += ", and $earlier min to catch up: you've averaged ${sleepText(average)} this week"
        return "$text."
    }

    /** When this comes round on the evening of [date]. */
    fun moment(date: LocalDate, tc: TimeContext): Instant = tc.at(date.plusDays((minutes / (24 * 60)).toLong()), minutes % (24 * 60))

    companion object {
        const val MOST_EARLIER = 45
        /** Fewer nights than this say nothing about a week. */
        const val FEWEST_NIGHTS = 3

        /** How much earlier to go after sleeping short: a minute for each minute of the average shortfall, in fives, up to 45. Under a quarter of an hour isn't short. */
        fun catchUp(goal: Double, nights: List<Double>): Int {
            if (nights.size < FEWEST_NIGHTS) return 0
            val short = (goal - nights.sum() / nights.size) * 60
            if (short < 15) return 0
            return minOf(MOST_EARLIER, (short / 5).roundToIntSwift() * 5)
        }

        /** The middle of their recent wake times, in minutes after midnight. */
        fun usualWake(wakes: List<Int>): Int? = if (wakes.size < FEWEST_NIGHTS) null else wakes.sorted()[wakes.size / 2]

        /** [planned] is the bedtime tomorrow's first plan asks for, if it asks. */
        fun tonight(planned: Pair<Int, String>?, goal: Double, nights: List<Double>, wakes: List<Int>): Bedtime? {
            val bed = if (planned != null) Bedtime(planned.first, planned.second) else {
                val wake = usualWake(wakes) ?: return null
                val minutes = 24 * 60 + wake - (goal * 60).toInt()
                // Someone who works nights sleeps by day; an evening reminder is no use to them.
                if (minutes !in 19 * 60..26 * 60) return null
                Bedtime(minutes, "you usually get up")
            }
            val earlier = catchUp(goal, nights)
            return bed.copy(minutes = bed.minutes - earlier, earlier = earlier, average = if (earlier > 0) nights.sum() / nights.size else null)
        }

        fun on(g: SteadyGraph, date: LocalDate, sleep: SleepWeek, tc: TimeContext): Bedtime? =
            g.plan?.let { tonight(PlanStops.bedtime(g, date, tc), it.sleepGoalHours, sleep.nights, sleep.wakes) }
    }
}
