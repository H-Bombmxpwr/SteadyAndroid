package com.hunter.steady.domain

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** How trained and how tired, on one day. Port of 75/Services/TrainingCoach.swift. */
data class LoadDay(val date: LocalDate, val fitness: Double, val fatigue: Double, /** Fitness gained over the last week. */ val ramp: Double? = null) {
    val form get() = fitness - fatigue
    /** Form against fitness, so the same number means the same thing to a beginner and to someone training fifteen hours a week. */
    val share get() = if (fitness > 0) form / fitness else 0.0
}

/**
 * What the training load says about today, in plain words. Built from the workouts in Steady's own log and worked out
 * on the phone. It advises; it never changes the plan or the targets by itself.
 */
object TrainingCoach {
    enum class Mood { LEARNING, FRESH, STEADY, BUILDING, TIRED }
    data class Advice(val mood: Mood, val title: String, val line: String, /** Worth saying on the Day Plan as well. */ val aboutToday: Boolean = false)
    data class Reading(val days: List<LoadDay>, val ahead: List<LoadDay>, val advice: Advice)

    /** Below this, a couple of workouts swing the numbers too far to read. */
    const val ENOUGH_FITNESS = 10.0
    /** Three weeks before the averages mean anything. */
    const val ENOUGH_DAYS = 21

    /** A session's load: what the plan says, or a fair guess from how long and how hard. */
    fun load(s: TrainingSession): Double = s.tss?.takeIf { it > 0 } ?: load(s.minutes, s.intensity, s.category)

    fun load(minutes: Int, intensity: WorkoutIntensity, category: WorkoutCategory): Double {
        val perHour = when (intensity) { WorkoutIntensity.EASY -> 40.0; WorkoutIntensity.MODERATE -> 60.0; WorkoutIntensity.HARD -> 80.0 }
        val share = if (category == WorkoutCategory.CARDIO || category == WorkoutCategory.SPORTS) 1.0 else 0.5
        return perHour * share * minutes / 60
    }

    /** Fitness and fatigue from Steady's own log, oldest first. */
    fun history(plan: Plan, today: LocalDate): List<LoadDay> {
        val loads = plan.days.filter { it.workouts.isNotEmpty() && it.date.daysTo(today) in 0..180 }
            .associate { d -> d.date to d.workouts.sumOf { load(it.minutes, it.intensity, it.category) } }
        val first = loads.keys.minOrNull() ?: return emptyList()
        val dates = (0..first.daysTo(today)).map { first.plusDays(it.toLong()) }
        // Started from the first month's average, not zero: nobody was untrained the day before they began logging.
        val opening = dates.take(28)
        val usual = opening.sumOf { loads[it] ?: 0.0 } / opening.size
        var fitness = usual; var fatigue = usual; val out = mutableListOf<LoadDay>()
        for (date in dates) {
            val load = loads[date] ?: 0.0
            fitness += (load - fitness) / 42; fatigue += (load - fatigue) / 7
            out.add(LoadDay(date, fitness, fatigue, if (out.size >= 7) fitness - out[out.size - 7].fitness else null))
        }
        return out
    }

    /** The days ahead if the plan is followed. */
    fun ahead(from: LoadDay, loads: List<Double>): List<LoadDay> {
        var last = from
        return loads.mapIndexed { i, load ->
            last = LoadDay(from.date.plusDays(i + 1L), last.fitness + (load - last.fitness) / 42, last.fatigue + (load - last.fatigue) / 7); last
        }
    }

    /** Null when there's nothing recent to go on. */
    fun advise(days: List<LoadDay>, ahead: List<LoadDay>, sessions: List<TrainingSession>, recoveryIsOff: Boolean = false,
               losingWeight: Boolean, today: LocalDate): Advice? {
        val last = days.lastOrNull() ?: return null
        if (last.date.daysTo(today) > 2) return null
        if (last.fitness < ENOUGH_FITNESS || days.size < ENOUGH_DAYS) return Advice(Mood.LEARNING, "Getting a baseline", "This needs a few more weeks of training.")
        val hard = sessions.firstOrNull { !it.completed && it.intensity == WorkoutIntensity.HARD }
        val food = if (losingWeight) " Eat closer to maintenance until it eases." else " Eat to your full target and protect your sleep."
        if (last.share < -0.3) {
            if (hard != null) return Advice(Mood.TIRED, "Take it easy today",
                "You're carrying a lot of fatigue and ${hard.name} is a hard one. Move it, or swap it for something easy.$food", true)
            return Advice(Mood.TIRED, "Deep in it", "Fatigue is well ahead of fitness. Keep the next days easy.$food")
        }
        if (hard != null && recoveryIsOff) return Advice(Mood.TIRED, "Check in before you go hard",
            "Your recovery is off its usual and ${hard.name} is on the plan. Ease in and cut it short if it feels wrong.", true)
        last.ramp?.let { if (it > 8) return Advice(Mood.BUILDING, "Building fast",
            "Fitness is up ${it.roundToIntSwift()} in a week, which is quick. Hold here for a week before adding more.$food") }
        ahead.minByOrNull { it.share }?.let { low ->
            if (low.share < -0.3) return Advice(Mood.BUILDING, "A big week ahead",
                "The plan leaves you most tired on ${low.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}. Fuel the day before it and keep the easy days easy.")
        }
        if (last.share > 0.2) return Advice(Mood.FRESH, "Very fresh", "Good for a race or a test. Otherwise fitness is starting to slip, so it's time to train.")
        if (last.share > 0.05) return Advice(Mood.FRESH, if (hard == null) "Fresh" else "A good day to go hard",
            hard?.let { "You're rested, so ${it.name} should land well. Eat for it beforehand." } ?: "Rested and ready for something harder.")
        if (last.share < -0.1) return Advice(Mood.BUILDING, "Building well", "This much fatigue is usual while fitness builds. Eat to your target.")
        return Advice(Mood.STEADY, "Holding steady", "Training and rest are about even, so fitness is holding.")
    }

    /** What a race changes. Near one, "very fresh" isn't a reason to train more. */
    fun racing(race: RaceStatus, usual: Advice): Advice? {
        val name = race.goal.title; val left = race.daysLeft
        return when {
            left < -7 -> null
            left < 0 -> Advice(Mood.STEADY, "Recover", "You've just raced. Keep it to easy movement until your legs feel normal, a week or so.")
            left == 0 -> Advice(Mood.FRESH, "Race day", "$name at ${ClockText.format(race.goal.startsAt)}. Start slower than feels right.")
            left <= 2 -> Advice(Mood.FRESH, if (left == 1) "Race tomorrow" else "Two days to go",
                if (RaceFood.loads(race.goal)) "Rest, and eat your carbs. They're raised for the ${if (race.goal.distance.isShort) name else name.lowercase()}." else "Rest, and eat as usual.")
            race.phase != RacePhase.TAPER || usual.mood == Mood.LEARNING -> null
            usual.mood == Mood.TIRED -> Advice(Mood.TIRED, usual.title, "The taper is there to clear this. Skip anything that isn't easy until it does.", usual.aboutToday)
            else -> Advice(Mood.FRESH, "Tapering", "$left days to go. Fitness holds while the tiredness goes. Feeling restless or heavy-legged is normal, so don't add runs.")
        }
    }

    /** Everything the card and the Day Plan show, for this plan today. Athlete mode only. */
    fun read(plan: Plan, profile: UserProfile, recoveryIsOff: Boolean = false, tc: TimeContext): Reading? {
        if (profile.mode != AppMode.ATHLETE) return null
        val today = tc.today()
        val days = history(plan, today)
        val last = days.lastOrNull() ?: return null
        val loads = (0..7L).map { d -> plan.sessions(today.plusDays(d), tc.zone).filter { !it.completed }.sumOf { load(it) } }
        // Today's reading has today's training so far; add what's left of it.
        val start = last.copy(date = today, fitness = last.fitness + loads[0] / 42, fatigue = last.fatigue + loads[0] / 7)
        val next = ahead(start, loads.drop(1))
        val race = plan.activeRace(profile)?.let { plan.raceStatus(it, today) }
        val closeToRace = race?.phase == RacePhase.PEAK || race?.phase == RacePhase.TAPER
        val losing = !plan.eatAtMaintenance && plan.paceLbsPerWeek > 0 && !closeToRace
        val advice = advise(days, next, plan.sessions(today, tc.zone), recoveryIsOff, losing, today) ?: return null
        return Reading(days, next, race?.let { racing(it, advice) } ?: advice)
    }
}
