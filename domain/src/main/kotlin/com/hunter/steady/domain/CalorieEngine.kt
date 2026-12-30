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
    /** [carbGrams] is a goal for carbs less fiber. */
    val netCarbs: Boolean = false,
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
        return maxOf(budgetFloor(sex).toDouble(), tdee - deficit).roundToIntSwift()
    }

    fun budgetFloor(sex: BiologicalSex): Int = when (sex) { BiologicalSex.MALE -> 1500; BiologicalSex.FEMALE -> 1200; BiologicalSex.UNSPECIFIED -> 1350 }

    /**
     * Today's conditions, supplied by the app. Every screen, the widgets and the reminders ask for targets; when only
     * some of them remembered to pass the weather, a hot day had two different water goals.
     */
    @Volatile var todaysWeather: () -> WeatherContext? = { null }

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
                // What the watch measured, when it did. The day adds the measured number back, so subtracting an
                // estimate here left the gap in the budget.
                w.recordedCalories?.takeIf { it > 0 }?.toDouble()
                    ?: FuelingEngine.plan(w.category, w.intensity, w.minutes, plan.currentWeight).burnCalories.toDouble()
            }
        }
        return total / days
    }

    /** What the body costs before any training, which is added back on the day it happens. */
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

    /** The day's targets before any workout. Athlete mode answers for today. */
    fun targets(profile: UserProfile, plan: Plan, tc: TimeContext): DailyTargets {
        if (profile.mode == AppMode.ATHLETE) return targets(profile, plan, tc.today(), tc)
        // Each workout is added on its own day, so the base leaves exercise out. With that switched off nothing adds it,
        // and the usual amount has to be in every day.
        return targets(profile, plan, if (plan.fuelTrainingDays) maintenanceTDEE(profile, plan, tc) else averagedTDEE(profile, plan, tc))
    }

    /** What an average day costs, the usual exercise included. */
    fun averagedTDEE(profile: UserProfile, plan: Plan, tc: TimeContext): Double =
        (if (plan.adaptiveBudget) adaptiveTDEE(profile, plan, tc)?.blended else null)
            ?: tdee(profile.sex, plan.currentWeight, profile.heightInches, profile.ageYears(tc.today()), profile.activityLevel)

    internal fun targets(profile: UserProfile, plan: Plan, t: Double): DailyTargets {
        val pace = if (profile.mode.deficitByDefault) plan.paceLbsPerWeek else 0.0
        val calories = plan.calorieBudgetOverride ?: dailyBudget(t, pace, profile.sex)
        return plan.macroGoals.applied(DailyTargets(calories, plan.proteinTargetGrams, plan.waterGoalOunces), null, budgetFloor(profile.sex))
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
                DailyGoal.WATER -> GoalProgress(goal, minOf(1.0, day.water / maxOf(1, targets.waterOunces)),
                    day.water >= targets.waterOunces)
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

    fun streakStats(plan: Plan, targets: DailyTargets, tc: TimeContext): StreakStats = streakStats(plan, tc) { targets }

    /** Each day against its own targets: a ride day's budget isn't a rest day's. */
    fun streakStats(plan: Plan, targets: TargetBook, tc: TimeContext): StreakStats = streakStats(plan, tc) { targets.targets(it) }

    private fun streakStats(plan: Plan, tc: TimeContext, on: (LocalDate) -> DailyTargets): StreakStats {
        val today = tc.today()
        val byDate = plan.days.associateBy { it.date }
        val known = mutableMapOf<LocalDate, Boolean>()
        fun met(d: LocalDate) = known.getOrPut(d) { byDate[d]?.let { dayCounts(it, plan, on(d), tc) } ?: false }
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

    fun weeklyInsight(plan: Plan, targets: TargetBook, tc: TimeContext): WeeklyInsight {
        val today = tc.today()
        val weekAgo = today.minusDays(6)
        val window = plan.days.filter { it.date >= weekAgo && it.date <= today }
        val logged = window.filter { it.totalCalories > 0 }
        val avgCal = if (logged.isEmpty()) 0 else logged.sumOf { it.totalCalories } / logged.size
        val daysMet = window.count { dayMet(it, plan, targets.targets(it.date), tc) }
        // The week's own budget: training days ask for more than rest days.
        val budgets = logged.map { targets.targets(it.date).calories }
        val budget = if (budgets.isEmpty()) targets.targets(today).calories else budgets.sum() / budgets.size
        val trend = weightTrend(plan)
        var delta: Double? = null
        val last = trend.lastOrNull()
        val weekAgoPoint = trend.lastOrNull { it.date <= weekAgo }
        if (last != null && weekAgoPoint != null) delta = last.trend - weekAgoPoint.trend
        val suggestion = when {
            logged.size < 4 -> "Log food more often so the budget can adjust."
            avgCal > budget -> "You averaged ${avgCal - budget} cal over budget. Try front-loading protein to stay full."
            delta != null && delta > 0 -> "The trend ticked up, which is often water. Hold the plan for another week."
            // Calories fine, days still not closing: say so, rather than "on track" beside a 0/7.
            daysMet * 2 < window.size -> "Calories are in hand. The other goals are what's keeping days from closing."
            else -> "On track this week."
        }
        return WeeklyInsight(avgCal, budget, daysMet, minOf(7, plan.historyStart.daysTo(today) + 1), delta, suggestion)
    }

    // MARK: Training-day fueling

    fun fuelingPlans(plan: Plan, on: LocalDate, tc: TimeContext, weather: WeatherContext? = null, cyclePhase: CyclePhase? = null, bodyweight: Double? = null): List<FuelingPlan> {
        val sessions = plan.sessions(on, tc.zone)
        if (sessions.isEmpty()) return emptyList()
        val weight = bodyweight ?: plan.currentWeight
        return sessions.map {
            FuelingEngine.plan(it, weight, plan.sweatProfile(it.category, it.intensity, tc.zone), if (plan.weatherAwareFueling) weather else null, cyclePhase)
        }
    }

    fun trainingBurn(plan: Plan, on: LocalDate, tc: TimeContext) = trainedPlans(plan, on, tc).sumOf { it.burnCalories }
    fun trainingFluidOunces(plan: Plan, on: LocalDate, tc: TimeContext) = trainedPlans(plan, on, tc).sumOf { it.totalFluidOz }

    /** What the budget counts, for the lines that say what it counted. */
    private fun trainedPlans(plan: Plan, on: LocalDate, tc: TimeContext): List<FuelingPlan> {
        val weight = plan.currentWeight; val weather = if (on == tc.today() && plan.weatherAwareFueling) todaysWeather() else null
        return plan.trainedOn(on, tc.zone).map { FuelingEngine.plan(it, weight, plan.sweatProfile(it.category, it.intensity, tc.zone), weather) }
    }

    fun targets(profile: UserProfile, plan: Plan, on: LocalDate, tc: TimeContext,
                weather: WeatherContext? = null, cyclePhase: CyclePhase? = null): DailyTargets =
        TargetBook(profile, plan, tc).targets(on, weather, cyclePhase)

    fun athleteTargets(profile: UserProfile, plan: Plan, on: LocalDate, tc: TimeContext,
                       weather: WeatherContext? = null, cyclePhase: CyclePhase? = null): AthleteTargets =
        TargetBook(profile, plan, tc).athlete(on, weather, cyclePhase)
}

/**
 * One person's targets, for any day. Working out maintenance walks weeks of history, so it's done once here and shared
 * by however many days are asked for.
 *
 * Every mode starts from the same maintenance, with exercise left out, and adds the day's training. Weight loss takes its
 * deficit off that. Athlete mode also periodizes carbs to the load. A finished day answers with the targets it finished with.
 */
class TargetBook(private val profile: UserProfile, private val plan: Plan, private val tc: TimeContext,
                 /** The budget as it was before exercise came out of the base. */ private val oldBudget: Boolean = false) {
    private val base by lazy {
        if (oldBudget && profile.mode != AppMode.ATHLETE) CalorieEngine.targets(profile, plan, CalorieEngine.averagedTDEE(profile, plan, tc))
        else CalorieEngine.targets(profile, plan, tc)
    }
    private val finished by lazy { val today = tc.today(); plan.days.filter { it.targetsData != null && it.date < today }.associateBy { it.date } }
    private val maintenance by lazy { CalorieEngine.maintenanceTDEE(profile, plan, tc) }
    private val goals by lazy { plan.macroGoals }
    private val weight by lazy { plan.currentWeight }
    private val race by lazy { plan.activeRace(profile)?.let { it to RaceEngine.weeks(it) } }
    private val known = mutableMapOf<LocalDate, DailyTargets>()

    /** The person's own goals for this day of the week, over what was worked out. */
    private fun personal(t: DailyTargets, date: LocalDate) = goals.applied(t, date.swiftWeekday, CalorieEngine.budgetFloor(profile.sex))

    private fun burn(date: LocalDate, weight: Double) = plan.trainedOn(date, tc.zone).sumOf { FuelingEngine.plan(it, weight).burnCalories }

    /** A day's targets, to keep. */
    fun saved(date: LocalDate) = SavedTargets.of(targets(date, null, null), burn(date, weight), weight,
        if (profile.mode == AppMode.ATHLETE) plan.calorieBudgetOverride == null else plan.fuelTrainingDays)

    fun targets(date: LocalDate): DailyTargets = known.getOrPut(date) { targets(date, null, null) }

    fun targets(date: LocalDate, weather: WeatherContext?, cyclePhase: CyclePhase?): DailyTargets {
        finished[date]?.savedTargets?.let { kept -> return kept.targets(if (kept.countsTraining) burn(date, kept.weight) else 0) }
        if (profile.mode == AppMode.ATHLETE) {
            val a = athlete(date, weather, cyclePhase)
            return DailyTargets(a.calories, a.proteinGrams, a.waterOunces, a.carbGrams, a.fatGrams, a.load, a.netCarbs)
        }
        if (!plan.fuelTrainingDays) return personal(base, date)
        val w = if (plan.weatherAwareFueling) weatherOn(date, weather) else null; val phase = phaseOn(date, cyclePhase)
        val plans = (if (oldBudget) plan.sessions(date, tc.zone) else plan.trainedOn(date, tc.zone)).map {
            FuelingEngine.plan(it, this.weight, plan.sweatProfile(it.category, it.intensity, tc.zone), w, phase)
        }
        // The old estimate had the hour's resting calories in it too.
        val resting = if (!oldBudget) 0.0 else plans.sumOf { if (it.burnIsMeasured) 0.0 else maxOf(30.0, this.weight * LB_TO_KG) * it.minutes / 60.0 }
        val bump = plans.sumOf { it.burnCalories } + resting.roundToIntSwift()
        if (bump <= 0) return personal(base, date)
        return personal(DailyTargets(base.calories + bump, base.proteinGrams, base.waterOunces + plans.sumOf { it.totalFluidOz }), date)
    }

    fun athlete(date: LocalDate, weather: WeatherContext? = null, cyclePhase: CyclePhase? = null): AthleteTargets {
        val sessions = plan.trainedOn(date, tc.zone)
        val needs = race?.let { (goal, weeks) -> RaceFood.needs(goal, weeks, date) }
        val a = AthleteEngine.targets(profile, plan, maintenance, sessions, weatherOn(date, weather), phaseOn(date, cyclePhase), tc, weight, needs)
        // A manual override wins over the calorie total only; carbs and fat stay keyed to the day's training unless they've been set by hand.
        // Close to a race it can add food but not take any away.
        val budget = plan.calorieBudgetOverride?.let { if (needs == null) it else maxOf(it, a.calories) }
        val t = personal(DailyTargets(budget ?: a.calories, a.proteinGrams, a.waterOunces, a.carbGrams, a.fatGrams), date)
        return a.copy(calories = t.calories, carbGrams = t.carbGrams ?: a.carbGrams, proteinGrams = t.proteinGrams, fatGrams = t.fatGrams ?: a.fatGrams,
            waterOunces = t.waterOunces, netCarbs = t.netCarbs)
    }

    private fun weatherOn(date: LocalDate, w: WeatherContext?) = w ?: if (date == tc.today()) CalorieEngine.todaysWeather() else null
    private fun phaseOn(date: LocalDate, p: CyclePhase?) = p ?: if (profile.cycleTracking) CycleEngine.status(plan.cycles, date)?.phase else null
}

enum class TrainingLoad(val raw: String, val label: String, val carbsPerKg: Double, val proteinPerKg: Double, val detail: String) {
    REST("rest", "Rest", 3.5, 1.6, "Little or no training. Carbs come down, protein stays put."),
    LIGHT("light", "Light", 4.5, 1.6, "An easy day. You don't need much extra."),
    MODERATE("moderate", "Moderate", 5.5, 1.7, "A solid, ordinary day of work. Carbs up a little, protein steady."),
    HEAVY("heavy", "Heavy", 7.0, 1.9, "A demanding day. Eat most of your carbs around the session."),
    EXTREME("extreme", "Very heavy", 9.0, 2.0, "A very big day. Spread carbs across every meal.");
}

data class AthleteTargets(
    val load: TrainingLoad, val calories: Int, val carbGrams: Int, val proteinGrams: Int, val fatGrams: Int,
    val waterOunces: Int, val trainingBurn: Int, val trainingMinutes: Int, val netCarbs: Boolean = false,
)

object AthleteEngine {
    const val PROTEIN_GRAMS_PER_POUND = 1.0

    fun load(sessions: List<TrainingSession>): TrainingLoad {
        if (sessions.isEmpty()) return TrainingLoad.REST
        val weighted = sessions.sumOf { it.minutes * it.intensity.burnFactor }
        // A session the coach didn't score still counts: at a typical score for its length and effort, or a long run
        // beside a scored swim vanished.
        val tss = if (sessions.none { (it.tss ?: 0.0) > 0 }) 0.0 else sessions.sumOf { s ->
            s.tss?.takeIf { it > 0 } ?: run {
                val perHour = when (s.intensity) { WorkoutIntensity.EASY -> 45.0; WorkoutIntensity.MODERATE -> 65.0; WorkoutIntensity.HARD -> 90.0 }
                s.minutes / 60.0 * perHour * (if (s.category == WorkoutCategory.MOBILITY) 0.3 else 1.0)
            }
        }
        if (tss > 0) return when {
            tss < 40 -> TrainingLoad.LIGHT; tss < 110 -> TrainingLoad.MODERATE; tss < 220 -> TrainingLoad.HEAVY; else -> TrainingLoad.EXTREME
        }
        return when {
            weighted < 30 -> TrainingLoad.REST; weighted < 60 -> TrainingLoad.LIGHT; weighted < 110 -> TrainingLoad.MODERATE
            weighted < 230 -> TrainingLoad.HEAVY; else -> TrainingLoad.EXTREME
        }
    }

    fun targets(profile: UserProfile, plan: Plan, maintenanceTDEE: Double, sessions: List<TrainingSession>,
                weather: WeatherContext? = null, cyclePhase: CyclePhase? = null, tc: TimeContext? = null, bodyweight: Double? = null, race: RaceNeeds? = null): AthleteTargets {
        val weight = bodyweight ?: plan.currentWeight
        val load = load(sessions)
        val kg = maxOf(30.0, weight * LB_TO_KG)
        val zone = tc?.zone ?: java.time.ZoneId.systemDefault()
        val plans = sessions.map {
            FuelingEngine.plan(it, weight, plan.sweatProfile(it.category, it.intensity, zone), if (plan.weatherAwareFueling) weather else null, cyclePhase)
        }
        val burn = plans.sumOf { it.burnCalories }
        val sessionFluid = plans.sumOf { it.totalFluidOz }
        val minutes = sessions.sumOf { it.minutes }
        var calories = maintenanceTDEE + burn
        // The biggest weeks before a race, and the taper, are no time for one.
        val losing = !plan.eatAtMaintenance && race?.noDeficit != true
        if (losing && plan.paceLbsPerWeek > 0) {
            val pace = minOf(1.0, plan.paceLbsPerWeek)
            calories -= pace * 3500.0 / 7.0
        }
        var proteinPerKg = load.proteinPerKg
        if (losing) proteinPerKg = maxOf(proteinPerKg, 2.0)
        var protein = proteinPerKg * kg
        if (plan.proteinPerPoundTarget) protein = maxOf(protein, weight * PROTEIN_GRAMS_PER_POUND)
        var carbs = maxOf(load.carbsPerKg, race?.carbsPerKg ?: 0.0) * kg
        // Fat has a floor. Carbs give a little to keep it first, so the day's total stays what the day costs; past that, calories give way.
        val short = protein * 4 + carbs * 4 + kg * 0.7 * 9 - calories
        // Carb loading is meant to go over.
        if (short > 0 && race?.carbsPerKg == null) carbs -= minOf(short / 4, carbs * 0.12)
        val remaining = calories - (protein * 4 + carbs * 4)
        val fat = maxOf(kg * 0.7, remaining / 9)
        val finalCalories = protein * 4 + carbs * 4 + fat * 9
        return AthleteTargets(load, finalCalories.roundToIntSwift(), carbs.roundToIntSwift(), protein.roundToIntSwift(),
            fat.roundToIntSwift(), plan.waterGoalOunces + sessionFluid, burn, minutes)
    }

    fun summary(t: AthleteTargets): String = when (t.load) {
        TrainingLoad.REST -> "Rest day. Protein holds at ${t.proteinGrams} g."
        TrainingLoad.LIGHT -> "Light day. ${t.carbGrams} g carbs is plenty."
        TrainingLoad.MODERATE -> "${t.trainingMinutes} min planned. ${t.carbGrams} g carbs across the day, most of it around the session."
        TrainingLoad.HEAVY -> "Big day — ${t.trainingMinutes} min. ${t.carbGrams} g carbs, starting before the session."
        TrainingLoad.EXTREME -> "${t.trainingMinutes} min of training. Spread ${t.carbGrams} g carbs across the day."
    }
}
