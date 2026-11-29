package com.hunter.steady.domain

import java.time.LocalDate

// Port of Shared/CalorieEngine.swift and Shared/AthleteEngine.swift.
// Every "today"/"now" read in the source comes from the injected TimeContext.

data class DailyTargets(
    val calories: Int,
    val proteinGrams: Int,
    val waterOunces: Int,
    val carbGrams: Int? = null,
    val fatGrams: Int? = null,
    val trainingLoad: TrainingLoad? = null,
)

data class TrendPoint(val date: LocalDate, val raw: Double?, val trend: Double)
data class StreakStats(val current: Int, val consistency: Double, val daysTracked: Int)
data class WeeklyInsight(val avgCalories: Int, val calorieBudget: Int, val daysMet: Int, val daysApplicable: Int,
                         val trendDelta7d: Double?, val suggestion: String)
data class AdaptiveTDEE(val observed: Double, val formula: Double, val blended: Double, val loggedDays: Int, val spanDays: Int)

object CalorieEngine {

    fun bmr(sex: BiologicalSex, weightLbs: Double, heightInches: Double, ageYears: Int): Double {
        val kg = weightLbs * LB_TO_KG
        val cm = heightInches * 2.54
        val base = 10.0 * kg + 6.25 * cm - 5.0 * ageYears
        return when (sex) {
            BiologicalSex.MALE -> base + 5
            BiologicalSex.FEMALE -> base - 161
            BiologicalSex.UNSPECIFIED -> base - 78
        }
    }

    fun tdee(sex: BiologicalSex, weightLbs: Double, heightInches: Double, ageYears: Int, activity: ActivityLevel) =
        bmr(sex, weightLbs, heightInches, ageYears) * activity.factor

    fun dailyBudget(tdee: Double, paceLbsPerWeek: Double, sex: BiologicalSex): Int {
        val deficit = paceLbsPerWeek * 3500.0 / 7.0
        val floor = when (sex) { BiologicalSex.MALE -> 1500.0; BiologicalSex.FEMALE -> 1200.0; BiologicalSex.UNSPECIFIED -> 1350.0 }
        return maxOf(floor, tdee - deficit).roundToIntSwift()
    }

    fun proteinTargetGrams(goalWeightLbs: Double) = (goalWeightLbs * 0.8).roundToIntSwift()

    fun adaptiveTDEE(profile: UserProfile, plan: Plan, tc: TimeContext): AdaptiveTDEE? {
        val today = tc.today()
        val windowStart = today.minusDays(28)
        val logged = plan.days.filter { it.date >= windowStart && it.date < today && it.totalCalories > 0 }
        if (logged.size < 14) return null
        val trendInWindow = weightTrend(plan).filter { it.date >= windowStart && it.date <= today }
        val first = trendInWindow.firstOrNull() ?: return null
        val last = trendInWindow.last()
        val spanDays = first.date.daysTo(last.date)
        if (spanDays < 14) return null
        val avgIntake = logged.sumOf { it.totalCalories }.toDouble() / logged.size
        val lbsPerDay = (last.trend - first.trend) / spanDays
        val formula = tdee(profile.sex, plan.currentWeight, profile.heightInches, profile.ageYears(today), profile.activityLevel)
        val observed = minOf(maxOf(avgIntake - lbsPerDay * 3500.0, formula * 0.6), formula * 1.5)
        val weight = minOf(0.8, logged.size / 28.0)
        val blended = formula * (1 - weight) + observed * weight
        return AdaptiveTDEE(observed, formula, blended, logged.size, spanDays)
    }

    fun averageLoggedTrainingBurn(plan: Plan, tc: TimeContext, days: Int = 28): Double {
        val today = tc.today()
        val start = today.minusDays(days.toLong())
        val window = plan.days.filter { it.date >= start && it.date < today }
        if (window.isEmpty()) return 0.0
        val total = window.sumOf { d ->
            d.workouts.sumOf { w ->
                FuelingEngine.plan(w.category, WorkoutIntensity.MODERATE, w.minutes, plan.currentWeight).burnCalories.toDouble()
            }
        }
        return total / days
    }

    fun maintenanceTDEE(profile: UserProfile, plan: Plan, tc: TimeContext): Double {
        val age = profile.ageYears(tc.today())
        if (plan.adaptiveBudget) {
            val adaptive = adaptiveTDEE(profile, plan, tc)
            if (adaptive != null) {
                val baseline = adaptive.blended - averageLoggedTrainingBurn(plan, tc)
                val floor = bmr(profile.sex, plan.currentWeight, profile.heightInches, age)
                return maxOf(floor * 1.15, baseline)
            }
        }
        return bmr(profile.sex, plan.currentWeight, profile.heightInches, age) * profile.activityLevel.nonExerciseFactor
    }

    /** Undated targets. Athlete mode answers for today. */
    fun targets(profile: UserProfile, plan: Plan, tc: TimeContext): DailyTargets {
        if (profile.mode == AppMode.ATHLETE) return targets(profile, plan, tc.today(), tc)
        var t = tdee(profile.sex, plan.currentWeight, profile.heightInches, profile.ageYears(tc.today()), profile.activityLevel)
        if (plan.adaptiveBudget) adaptiveTDEE(profile, plan, tc)?.let { t = it.blended }
        val pace = if (profile.mode.deficitByDefault) plan.paceLbsPerWeek else 0.0
        val calories = plan.calorieBudgetOverride ?: dailyBudget(t, pace, profile.sex)
        return DailyTargets(calories, plan.proteinTargetGrams, plan.waterGoalOunces)
    }

    // MARK: Daily goal scoring

    fun goalProgress(day: DayLog, targets: DailyTargets, workoutScheduled: Boolean,
                     goals: List<DailyGoal> = DailyGoal.entries, supplementsDue: List<String> = emptyList()): List<GoalProgress> =
        goals.mapNotNull { goal ->
            when (goal) {
                DailyGoal.CALORIES -> GoalProgress(goal, day.totalCalories.toDouble() / maxOf(1, targets.calories),
                    day.totalCalories > 0 && day.totalCalories <= targets.calories)
                DailyGoal.PROTEIN -> GoalProgress(goal, minOf(1.0, day.totalProtein.toDouble() / maxOf(1, targets.proteinGrams)),
                    day.totalProtein >= targets.proteinGrams)
                DailyGoal.WATER -> GoalProgress(goal, minOf(1.0, day.waterOunces.toDouble() / maxOf(1, targets.waterOunces)),
                    day.waterOunces >= targets.waterOunces)
                DailyGoal.PHOTO -> { val done = day.photos.isNotEmpty(); GoalProgress(goal, if (done) 1.0 else 0.0, done) }
                DailyGoal.WORKOUT -> if (!workoutScheduled) null else {
                    val done = day.workouts.isNotEmpty(); GoalProgress(goal, if (done) 1.0 else 0.0, done)
                }
                DailyGoal.SUPPLEMENTS -> if (supplementsDue.isEmpty()) null else {
                    val taken = supplementsDue.count { it in day.takenSupplements }
                    GoalProgress(goal, taken.toDouble() / supplementsDue.size, taken == supplementsDue.size)
                }
            }
        }

    fun checks(day: DayLog, targets: DailyTargets, workoutScheduled: Boolean, goals: List<DailyGoal> = DailyGoal.entries) =
        goalProgress(day, targets, workoutScheduled, goals).map { it.met }

    fun completionFraction(day: DayLog, targets: DailyTargets, workoutScheduled: Boolean, goals: List<DailyGoal> = DailyGoal.entries): Double {
        val c = checks(day, targets, workoutScheduled, goals)
        if (c.isEmpty()) return 1.0
        return c.count { it }.toDouble() / c.size
    }

    fun dayMet(day: DayLog, targets: DailyTargets, workoutScheduled: Boolean, goals: List<DailyGoal> = DailyGoal.entries) =
        completionFraction(day, targets, workoutScheduled, goals) >= 0.75

    fun goalProgress(day: DayLog, plan: Plan, targets: DailyTargets, tc: TimeContext) =
        goalProgress(day, targets, plan.isWorkoutScheduled(day.date, tc.zone), plan.enabledGoals, plan.supplementsDue(day.date))

    fun completionFraction(day: DayLog, plan: Plan, targets: DailyTargets, tc: TimeContext): Double {
        val c = goalProgress(day, plan, targets, tc).map { it.met }
        if (c.isEmpty()) return 1.0
        return c.count { it }.toDouble() / c.size
    }

    fun dayMet(day: DayLog, plan: Plan, targets: DailyTargets, tc: TimeContext) = completionFraction(day, plan, targets, tc) >= 0.75

    fun dayCounts(day: DayLog, plan: Plan, targets: DailyTargets, tc: TimeContext): Boolean {
        val checks = goalProgress(day, plan, targets, tc).map { it.met }
        return when (plan.streakMode) {
            StreakMode.ANYTHING -> day.hasActivity
            StreakMode.ONE_GOAL -> if (checks.isEmpty()) day.hasActivity else checks.contains(true)
            StreakMode.ALL_GOALS -> if (checks.isEmpty()) day.hasActivity else checks.all { it }
        }
    }

    // MARK: Weight trend

    fun weightTrend(plan: Plan): List<TrendPoint> {
        val weighed = plan.days.mapNotNull { d -> d.weight?.let { d.date to it } }.sortedBy { it.first }
        if (weighed.isEmpty()) return emptyList()
        var trend = weighed[0].second
        return weighed.map { (date, raw) -> trend += 0.25 * (raw - trend); TrendPoint(date, raw, trend) }
    }

    fun trendWeight(plan: Plan) = weightTrend(plan).lastOrNull()?.trend ?: plan.startingWeight

    // MARK: Streaks

    /** [targetsFor] lets callers score each day against that day's targets; source passes one targets value. */
    fun streakStats(plan: Plan, targets: DailyTargets, tc: TimeContext): StreakStats {
        val today = tc.today()
        val byDate = plan.days.associateBy { it.date }
        fun met(d: LocalDate) = byDate[d]?.let { dayCounts(it, plan, targets, tc) } ?: false
        val historyStart = plan.historyStart
        var streak = 0
        var cursor = today
        if (met(cursor)) streak += 1
        while (true) {
            val prev = cursor.minusDays(1)
            if (prev < historyStart) break
            if (met(prev)) { streak += 1; cursor = prev } else break
        }
        val elapsed = maxOf(1, historyStart.daysTo(today) + 1)
        var metCount = 0
        var d = historyStart
        while (d <= today) { if (met(d)) metCount += 1; d = d.plusDays(1) }
        return StreakStats(streak, metCount.toDouble() / elapsed, plan.days.size)
    }

    fun weeklyInsight(plan: Plan, targets: DailyTargets, tc: TimeContext): WeeklyInsight {
        val today = tc.today()
        val weekAgo = today.minusDays(6)
        val window = plan.days.filter { it.date >= weekAgo && it.date <= today }
        val logged = window.filter { it.totalCalories > 0 }
        val avgCal = if (logged.isEmpty()) 0 else logged.sumOf { it.totalCalories } / logged.size
        val daysMet = window.count { dayMet(it, plan, targets, tc) }
        val trend = weightTrend(plan)
        var delta: Double? = null
        val last = trend.lastOrNull()
        val weekAgoPoint = trend.lastOrNull { it.date <= weekAgo }
        if (last != null && weekAgoPoint != null) delta = last.trend - weekAgoPoint.trend
        val suggestion = when {
            logged.size < 4 -> "Log food more consistently — the budget only works when it sees what you eat."
            avgCal > targets.calories -> "You averaged ${avgCal - targets.calories} cal over budget. Try front-loading protein to stay full."
            delta != null && delta > 0 -> "Trend ticked up despite logging — water weight is normal; hold the plan for another week."
            else -> "On track. Keep the streak alive this week."
        }
        return WeeklyInsight(avgCal, targets.calories, daysMet, minOf(7, plan.historyStart.daysTo(today) + 1), delta, suggestion)
    }

    // MARK: Training-day fueling

    fun fuelingPlans(plan: Plan, on: LocalDate, tc: TimeContext, weather: WeatherContext? = null, cyclePhase: CyclePhase? = null): List<FuelingPlan> {
        val sweat = plan.sweatProfile(zone = tc.zone)
        return plan.sessions(on, tc.zone).map {
            FuelingEngine.plan(it, plan.currentWeight, sweat, if (plan.weatherAwareFueling) weather else null, cyclePhase)
        }
    }

    fun trainingBurn(plan: Plan, on: LocalDate, tc: TimeContext) = fuelingPlans(plan, on, tc).sumOf { it.burnCalories }
    fun trainingFluidOunces(plan: Plan, on: LocalDate, tc: TimeContext) = fuelingPlans(plan, on, tc).sumOf { it.totalFluidOz }

    fun targets(profile: UserProfile, plan: Plan, on: LocalDate, tc: TimeContext,
                weather: WeatherContext? = null, cyclePhase: CyclePhase? = null): DailyTargets {
        if (profile.mode == AppMode.ATHLETE) {
            val a = AthleteEngine.targets(profile, plan, maintenanceTDEE(profile, plan, tc), plan.sessions(on, tc.zone), weather, cyclePhase, tc)
            return DailyTargets(plan.calorieBudgetOverride ?: a.calories, a.proteinGrams, a.waterOunces, a.carbGrams, a.fatGrams, a.load)
        }
        val base = targets(profile, plan, tc)
        if (!plan.fuelTrainingDays) return base
        val plans = fuelingPlans(plan, on, tc, weather, cyclePhase)
        val bump = plans.sumOf { it.burnCalories }
        if (bump <= 0) return base
        return DailyTargets(base.calories + bump, base.proteinGrams, base.waterOunces + plans.sumOf { it.totalFluidOz })
    }

    fun athleteTargets(profile: UserProfile, plan: Plan, on: LocalDate, tc: TimeContext,
                       weather: WeatherContext? = null, cyclePhase: CyclePhase? = null): AthleteTargets =
        AthleteEngine.targets(profile, plan, maintenanceTDEE(profile, plan, tc), plan.sessions(on, tc.zone), weather, cyclePhase, tc)
}

enum class TrainingLoad(val raw: String, val label: String, val carbsPerKg: Double, val proteinPerKg: Double, val detail: String) {
    REST("rest", "Rest", 3.5, 1.6, "No session planned. Carbs come down, protein stays put."),
    LIGHT("light", "Light", 4.5, 1.6, "Low demand. Don't over-fuel an easy day."),
    MODERATE("moderate", "Moderate", 5.5, 1.7, "A solid, ordinary day of work. Carbs up a little, protein steady."),
    HEAVY("heavy", "Heavy", 7.0, 1.9, "A demanding day. Carbs matter, and timing them around the session matters more."),
    EXTREME("extreme", "Very heavy", 9.0, 2.0, "A very big day. Eating enough is the hardest part of it.");
}

data class AthleteTargets(
    val load: TrainingLoad, val calories: Int, val carbGrams: Int, val proteinGrams: Int, val fatGrams: Int,
    val waterOunces: Int, val trainingBurn: Int, val trainingMinutes: Int,
)

object AthleteEngine {
    const val PROTEIN_GRAMS_PER_POUND = 1.0

    fun load(sessions: List<TrainingSession>): TrainingLoad {
        if (sessions.isEmpty()) return TrainingLoad.REST
        val weighted = sessions.sumOf { it.minutes * it.intensity.burnFactor }
        val tss = sessions.mapNotNull { it.tss }.sum()
        if (tss > 0) return when {
            tss < 40 -> TrainingLoad.LIGHT; tss < 110 -> TrainingLoad.MODERATE; tss < 220 -> TrainingLoad.HEAVY; else -> TrainingLoad.EXTREME
        }
        return when {
            weighted < 30 -> TrainingLoad.REST; weighted < 60 -> TrainingLoad.LIGHT; weighted < 110 -> TrainingLoad.MODERATE
            weighted < 230 -> TrainingLoad.HEAVY; else -> TrainingLoad.EXTREME
        }
    }

    fun targets(profile: UserProfile, plan: Plan, maintenanceTDEE: Double, sessions: List<TrainingSession>,
                weather: WeatherContext? = null, cyclePhase: CyclePhase? = null, tc: TimeContext? = null): AthleteTargets {
        val load = load(sessions)
        val kg = maxOf(30.0, plan.currentWeight * LB_TO_KG)
        val sweat = plan.sweatProfile(zone = tc?.zone ?: java.time.ZoneId.systemDefault())
        val plans = sessions.map {
            FuelingEngine.plan(it, plan.currentWeight, sweat, if (plan.weatherAwareFueling) weather else null, cyclePhase)
        }
        val burn = plans.sumOf { it.burnCalories }
        val sessionFluid = plans.sumOf { it.totalFluidOz }
        val minutes = sessions.sumOf { it.minutes }
        var calories = maintenanceTDEE + burn
        if (!plan.eatAtMaintenance && plan.paceLbsPerWeek > 0) {
            val pace = minOf(1.0, plan.paceLbsPerWeek)
            calories -= pace * 3500.0 / 7.0
        }
        var proteinPerKg = load.proteinPerKg
        if (!plan.eatAtMaintenance) proteinPerKg = maxOf(proteinPerKg, 2.0)
        var protein = proteinPerKg * kg
        if (plan.proteinPerPoundTarget) protein = maxOf(protein, plan.currentWeight * PROTEIN_GRAMS_PER_POUND)
        val carbs = load.carbsPerKg * kg
        val remaining = calories - (protein * 4 + carbs * 4)
        val fat = maxOf(kg * 0.7, remaining / 9)
        val finalCalories = protein * 4 + carbs * 4 + fat * 9
        return AthleteTargets(load, finalCalories.roundToIntSwift(), carbs.roundToIntSwift(), protein.roundToIntSwift(),
            fat.roundToIntSwift(), plan.waterGoalOunces + sessionFluid, burn, minutes)
    }

    fun summary(t: AthleteTargets): String = when (t.load) {
        TrainingLoad.REST -> "Rest day. Protein holds at ${t.proteinGrams} g — that's what recovery is built from."
        TrainingLoad.LIGHT -> "Light day. ${t.carbGrams} g carbs is plenty; don't over-fuel an easy session."
        TrainingLoad.MODERATE -> "${t.trainingMinutes} min planned. ${t.carbGrams} g carbs across the day, most of it around the session."
        TrainingLoad.HEAVY -> "Big day — ${t.trainingMinutes} min. ${t.carbGrams} g carbs, and start topping up before you're empty."
        TrainingLoad.EXTREME -> "${t.trainingMinutes} min of training. Eating ${t.carbGrams} g carbs takes planning — spread it, don't stack it."
    }
}
