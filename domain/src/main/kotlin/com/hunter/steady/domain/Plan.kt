package com.hunter.steady.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** Port of Shared/Plan.swift + ScheduleShift.swift + DailyGoal.swift (Plan extensions). */
class Plan(
    var id: String = newId(),
    var createdAt: Instant,
    var startDate: LocalDate,
    var startingWeight: Double,
    var goalWeight: Double,
    var paceLbsPerWeek: Double,
    var waterGoalOunces: Int = 96,
    waterStepOunces: Int = 8,
    var proteinTargetGrams: Int,
    var calorieBudgetOverride: Int? = null,
    var strictStreak: Boolean = false,
    var streakModeRaw: String? = null,
    var adaptiveBudget: Boolean = true,
    var fuelTrainingDays: Boolean = true,
    var trainingPeaksFeedURL: String? = null,
    var trainingPeaksLastSync: Instant? = null,
    var weatherAwareFueling: Boolean = true,
    var eatAtMaintenance: Boolean = true,
    var preferredStores: MutableList<String> = mutableListOf(),
    var dislikedFoods: MutableList<String> = mutableListOf(),
    /** FoodPlanningPreferences as versioned JSON (source keeps it as JSON too). */
    var foodPlanningData: String? = null,
    var proteinPerPoundTarget: Boolean = true,
    var preSessionLeadMinutes: Int = 120,
    var disabledGoalsRaw: MutableList<String> = mutableListOf(),
    var sleepGoalHours: Double = 8.0,
    val days: MutableList<DayLog> = mutableListOf(),
    val presets: MutableList<WorkoutPreset> = mutableListOf(),
    val schedule: MutableList<WorkoutScheduleEntry> = mutableListOf(),
    val supplements: MutableList<Supplement> = mutableListOf(),
    val measurements: MutableList<MeasurementLog> = mutableListOf(),
    val labs: MutableList<LabResult> = mutableListOf(),
    val plannedWorkouts: MutableList<PlannedWorkout> = mutableListOf(),
    val sweatTests: MutableList<SweatTest> = mutableListOf(),
    val cycles: MutableList<CycleEntry> = mutableListOf(),
    val mealSlots: MutableList<MealSlot> = mutableListOf(),
    val customExercises: MutableList<CustomExercise> = mutableListOf(),
    /**
     * Source reads `UserDefaults["sweat.saltLoss"]` inside `sweatProfile()`.
     * Here the repository injects the DataStore value so the engine stays pure.
     */
    var saltLoss: SaltLoss = SaltLoss.TYPICAL,
) {
    var waterStepOunces: Int = maxOf(1, waterStepOunces)

    val currentWeight: Double get() = days.filter { it.weight != null }.maxByOrNull { it.date }?.weight ?: startingWeight
    val weightChange get() = currentWeight - startingWeight

    fun projectedGoalDate(today: LocalDate): LocalDate? {
        if (paceLbsPerWeek <= 0 || currentWeight <= goalWeight) return null
        val weeks = (currentWeight - goalWeight) / paceLbsPerWeek
        return today.plusDays((weeks * 7).toInt().toLong())
    }

    fun isWorkoutScheduled(date: LocalDate, zone: ZoneId) = sessions(date, zone).isNotEmpty()

    fun scheduledWorkouts(date: LocalDate): List<WorkoutScheduleEntry> {
        val wd = date.swiftWeekday
        return schedule.filter { it.weekday == wd }
    }

    fun scheduleEntries(named: String): List<WorkoutScheduleEntry> {
        val key = named.trim().lowercase()
        if (key.isEmpty()) return emptyList()
        return schedule.filter { it.name.trim().lowercase() == key }
    }

    /** Returns the removed entries so the caller can clean up calendar events and reminders. */
    fun removeScheduleEntries(entries: List<WorkoutScheduleEntry>) {
        if (entries.isEmpty()) return
        val doomed = entries.map { it.id }.toSet()
        schedule.removeAll { it.id in doomed }
    }

    fun renameScheduleEntries(from: String, to: String) {
        val next = to.trim()
        if (next.isEmpty() || next == from.trim()) return
        scheduleEntries(from).forEach { it.name = next }
    }

    // MARK: Sessions

    fun plannedWorkouts(date: LocalDate): List<PlannedWorkout> =
        plannedWorkouts.filter { it.date == date }.sortedWith(compareBy({ it.hour }, { it.minute }))

    fun sessions(date: LocalDate, zone: ZoneId): List<TrainingSession> {
        val all = allSessions(date, zone)
        val day = dayLog(date) ?: return all
        if (day.skippedWorkoutsRaw.isEmpty()) return all
        return all.filter { it.completed || !day.isWorkoutSkipped(it.skipKey) }
    }

    fun allSessions(date: LocalDate, zone: ZoneId): List<TrainingSession> {
        val sessions = bookedSessions(date)
        val day = dayLog(date)
        if (day == null || day.workouts.isEmpty()) return sessions
        return TrainingSession.reconciled(sessions, day.workouts, zone).first
    }

    fun bonusWorkouts(date: LocalDate, zone: ZoneId): List<WorkoutLog> {
        val day = dayLog(date) ?: return emptyList()
        if (day.workouts.isEmpty()) return emptyList()
        return TrainingSession.reconciled(bookedSessions(date), day.workouts, zone).second
    }

    fun bookedSessions(date: LocalDate): List<TrainingSession> {
        val dated = plannedWorkouts(date)
        return if (dated.isEmpty()) scheduledWorkouts(date).filter { !it.isRest }.map { TrainingSession.of(it) }
        else dated.filter { !it.isRest }.map { TrainingSession.of(it) }
    }

    fun dayLog(date: LocalDate): DayLog? = days.firstOrNull { it.date == date }

    /** The most recent entry for a food, by name. */
    fun lastLogged(name: String): FoodLog? {
        val key = name.trim().lowercase()
        return days.sortedByDescending { it.date }.firstNotNullOfOrNull { d -> d.foods.filter { it.name.trim().lowercase() == key }.maxByOrNull { it.occurredAt } }
    }

    /** `ensureDay(plan:date:)` — never creates a second DayLog for one date. */
    fun ensureDay(date: LocalDate): DayLog = dayLog(date) ?: DayLog(date = date).also { days.add(it) }

    val usesDatedPlan get() = plannedWorkouts.isNotEmpty()
    val trainingPeaksConnected get() = !(trainingPeaksFeedURL ?: "").trim().isEmpty()

    // MARK: Meal schedule

    val orderedMealSlots: List<MealSlot> get() = mealSlots.sortedWith(compareBy({ it.minutesOfDay }, { it.orderIndex }))
    val activeMealSlots get() = orderedMealSlots.filter { it.enabled }

    /** `suggestedMeal(for:at:)` */
    fun suggestedMeal(day: DayLog?, at: Instant, tc: TimeContext): Meal {
        val now = tc.minutesOfDay(at)
        if (day != null && day.date == tc.dayOf(at)) {
            val recent = day.foods.maxByOrNull { it.createdAt }
            if (recent != null && at.epochSecond - recent.createdAt.epochSecond < 45 * 60 && recent.meal != null) return recent.meal!!
        }
        val open = activeMealSlots.filter { slot -> day == null || (!day.isSkipped(slot.meal) && day.calories(slot.meal) == 0) }
        val upcoming = open.filter { it.minutesOfDay > now }.minByOrNull { it.minutesOfDay }
        val late = open.filter { it.minutesOfDay <= now && now - it.minutesOfDay <= 240 }.minByOrNull { it.minutesOfDay }
        if (late != null &&
            (upcoming?.let { it.minutesOfDay - now > 45 } ?: true) &&
            activeMealSlots.none { it.minutesOfDay > late.minutesOfDay && (day?.calories(it.meal) ?: 0) > 0 }
        ) return late.meal
        if (upcoming != null && upcoming.minutesOfDay - now <= 180) return upcoming.meal
        return Meal.suggested(now)
    }

    fun ensureMealSchedule(): List<MealSlot> {
        if (mealSlots.isEmpty()) mealSlots.addAll(MealSlot.defaultSchedule())
        return orderedMealSlots
    }

    fun mealSlot(meal: Meal) = mealSlots.firstOrNull { it.meal == meal }
    /** The meal's scheduled clock time (your meal schedule), else its typical time. */
    fun mealMinutes(meal: Meal): Int = mealSlot(meal)?.minutesOfDay ?: meal.typicalMinutesOfDay

    /**
     * Move or copy foods to a meal on any day (same day included). Copies are new entries (not favorites, not tied
     * to a planning op); moves keep their identity. Either way they line up after the target meal's items.
     * Returns how many foods were transferred.
     */
    fun transferFoods(from: LocalDate, ids: Set<String>, to: LocalDate, meal: Meal, copy: Boolean, tc: TimeContext): Int {
        val source = dayLog(from) ?: return 0
        val picked = source.foods.filter { it.id in ids }.sortedBy { it.occurredAt }
        if (picked.isEmpty()) return 0
        val target = ensureDay(to)
        val moved = if (copy) picked.map { it.copyLog().also { c -> c.createdAt = tc.now(); c.favorite = false; c.planningOpID = null } }
            else picked
        if (!copy && from != to) { source.detachFoods(picked); target.foods.addAll(moved) }
        if (copy) target.foods.addAll(moved)
        target.moveFoods(moved.map { it.id }.toSet(), meal, mealMinutes(meal), tc)
        return moved.size
    }

    fun sweatProfile(matching: WorkoutCategory? = null, intensity: WorkoutIntensity? = null,
                     zone: ZoneId = ZoneId.systemDefault()): SweatProfile? =
        SweatEngine.profile(sweatTests, saltLoss, matching, intensity, zone)

    // MARK: Labs

    val latestLabs: LabResult? get() = labs.filter { !it.isEmpty }.maxByOrNull { it.date }
    val latestIronLabs: LabResult? get() = labs.filter { it.hasIronMarkers }.maxByOrNull { it.date }

    // MARK: Goals (DailyGoal.swift)

    val enabledGoals: List<DailyGoal> get() { val off = disabledGoalsRaw.toSet(); return DailyGoal.entries.filter { it.raw !in off } }
    fun supplementsDue(date: LocalDate) = supplements.filter { it.isDue(date) }.map { it.name }
    fun tracks(goal: DailyGoal) = !disabledGoalsRaw.contains(goal.raw)
    fun setTracking(goal: DailyGoal, on: Boolean) {
        if (on) disabledGoalsRaw.removeAll { it == goal.raw }
        else if (tracks(goal) && enabledGoals.size > 1) disabledGoalsRaw.add(goal.raw)
    }

    var streakMode: StreakMode
        get() = StreakMode.from(streakModeRaw) ?: if (strictStreak) StreakMode.ALL_GOALS else StreakMode.ONE_GOAL
        set(v) { streakModeRaw = v.raw; strictStreak = v != StreakMode.ANYTHING }

    // MARK: Rest day (ScheduleShift.swift)

    fun ensureRestDayPreset(now: Instant): WorkoutPreset =
        presets.firstOrNull { it.isRestDay } ?: WorkoutPreset(name = WorkoutPreset.REST_DAY_NAME, defaultMinutes = 0,
            category = WorkoutCategory.MOBILITY, notes = "A planned day off. Schedule it to mark a day as rest.", createdAt = now)
            .also { presets.add(it) }

    fun isRestDay(date: LocalDate, zone: ZoneId): Boolean {
        if (sessions(date, zone).isNotEmpty()) return false
        val dated = plannedWorkouts(date)
        if (dated.isNotEmpty()) return dated.any { it.isRest }
        return scheduledWorkouts(date).any { it.isRest }
    }

    private data class Moving(val name: String, val minutes: Int, val hour: Int, val minute: Int,
                              val category: WorkoutCategory, val intensity: WorkoutIntensity,
                              val details: String?, val tss: Double?, val distanceMiles: Double?)

    /** `pushBack(from:scope:)` */
    fun pushBack(from: LocalDate, scope: ScheduleShift, tc: TimeContext) {
        val start = from
        val now = tc.now()
        if (scope == ScheduleShift.FOREVER) {
            schedule.forEach { it.weekday = it.weekday % 7 + 1 }
            plannedWorkouts.filter { it.date >= start }.forEach { it.date = it.date.plusDays(1) }
            if (plannedWorkouts(start).isEmpty()) addRest(start, now)
            return
        }
        val end = if (scope == ScheduleShift.DAY) start else {
            val weekEnd = tc.weekStart(start).plusDays(7) // exclusive end of week interval
            maxOf(start, weekEnd.minusDays(1))
        }
        val afterEnd = end.plusDays(1)
        val dates = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= afterEnd }.toList()
        val original = dates.associateWith { d ->
            sessions(d, tc.zone).map { Moving(it.name, it.minutes, it.hour, it.minute, it.category, it.intensity, it.details, it.tss, it.distanceMiles) }
        }
        fun inWindow(d: LocalDate) = d >= start && d <= end
        for (day in dates) {
            val previous = day.minusDays(1)
            val arriving = if (inWindow(previous)) original[previous] ?: emptyList() else emptyList()
            val staying = if (inWindow(day)) emptyList() else original[day] ?: emptyList()
            val next = arriving + staying
            val old = plannedWorkouts(day).map { it.id }.toSet()
            plannedWorkouts.removeAll { it.id in old }
            if (next.isEmpty()) addRest(day, now)
            else next.forEach { m ->
                plannedWorkouts.add(PlannedWorkout(date = day, name = m.name, minutes = m.minutes, hour = m.hour, minute = m.minute,
                    category = m.category, intensity = m.intensity, details = m.details, tss = m.tss, distanceMiles = m.distanceMiles, createdAt = now))
            }
        }
    }

    private fun addRest(day: LocalDate, now: Instant) {
        plannedWorkouts.add(PlannedWorkout(date = day, name = WorkoutPreset.REST_DAY_NAME, minutes = 0, category = WorkoutCategory.MOBILITY, createdAt = now))
    }

    fun isSkippingDay(date: LocalDate, zone: ZoneId): Boolean {
        val day = dayLog(date) ?: return false
        val all = allSessions(date, zone)
        return all.isNotEmpty() && all.all { day.isWorkoutSkipped(it.skipKey) }
    }

    fun setSkippingDay(date: LocalDate, skipping: Boolean, day: DayLog, zone: ZoneId) {
        allSessions(date, zone).forEach { day.setWorkoutSkipped(it.skipKey, skipping) }
    }

    // MARK: One-time cleanup

    /** Returns count removed. Caller persists the "done" flag (`schedule.placeholderCleanup.v1`). */
    fun removeSetupPlaceholderWorkouts(): Int {
        val built = presets.map { it.name.lowercase() }.toSet()
        val placeholders = schedule.filter { it.name == "Workout" && it.calendarEventID == null && "workout" !in built }
        val ids = placeholders.map { it.id }.toSet()
        schedule.removeAll { it.id in ids }
        return placeholders.size
    }

    /** History start: plan start, or earlier if backfilled. */
    val historyStart: LocalDate get() {
        val earliest = days.filter { it.hasActivity }.minOfOrNull { it.date }
        return earliest?.let { minOf(it, startDate) } ?: startDate
    }

    companion object {
        const val BACKFILL_YEARS = 2
        const val PLACEHOLDER_CLEANUP_KEY = "schedule.placeholderCleanup.v1"
    }
}

enum class ScheduleShift(val raw: String, val label: String) {
    DAY("day", "Just today"), WEEK("week", "The rest of this week"), FOREVER("forever", "From now on, every week")
}

enum class DailyGoal(val raw: String, val label: String, val detail: String) {
    CALORIES("calories", "Calories", "Log food and stay within your budget"),
    PROTEIN("protein", "Protein", "Hit your protein target"),
    WATER("water", "Water", "Hit your water goal"),
    PHOTO("photo", "Progress photo", "Take a progress photo"),
    WORKOUT("workout", "Workout", "Work out on days you've scheduled one"),
    SUPPLEMENTS("supplements", "Supplements", "Take every supplement that's due that day");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

data class GoalProgress(val goal: DailyGoal, val progress: Double, val met: Boolean)

enum class StreakMode(val raw: String, val label: String, val shortLabel: String, val detail: String) {
    ANYTHING("anything", "I log anything", "Log anything",
        "Any day you log something — food, water, weight, a workout, a photo — keeps the flame going."),
    ONE_GOAL("oneGoal", "I meet at least one goal", "At least one", "A day counts once you've met at least one of your goals."),
    ALL_GOALS("allGoals", "I meet all my goals", "All goals", "A day counts only when every goal you track is met.");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

/** Port of `TrainingSession` (PlannedWorkout.swift). */
data class TrainingSession(
    val id: String,
    val name: String,
    val minutes: Int,
    val hour: Int,
    val minute: Int,
    val category: WorkoutCategory,
    val intensity: WorkoutIntensity,
    val details: String? = null,
    val tss: Double? = null,
    val distanceMiles: Double? = null,
    val origin: Origin = Origin.PLANNED,
    val completed: Boolean = false,
    val skipKey: String = skipKey(name, hour, minute, minutes),
    val rescheduledFrom: Int? = null,
) {
    enum class Origin { SCHEDULE, PLANNED, TRAINING_PEAKS, LOGGED }

    val startMinutes get() = hour * 60 + minute
    val canBeSkipped get() = origin != Origin.LOGGED
    val asCompleted get() = copy(completed = true)

    fun subtitle(timeString: String): String {
        val parts = mutableListOf("$minutes min", intensity.label)
        tss?.let { if (it > 0) parts.add("${it.roundToIntSwift()} TSS") }
        parts.add(timeString)
        return parts.joinToString(" · ")
    }

    fun moved(toMinutesOfDay: Int, minutes: Int? = null, intensity: WorkoutIntensity? = null, completed: Boolean? = null): TrainingSession {
        val original = hour * 60 + minute
        val from = rescheduledFrom ?: original
        return copy(minutes = minutes ?: this.minutes, hour = toMinutesOfDay / 60, minute = toMinutesOfDay % 60,
            intensity = intensity ?: this.intensity, completed = completed ?: this.completed,
            rescheduledFrom = if (from == toMinutesOfDay) null else from)
    }

    fun performed(log: WorkoutLog, zone: ZoneId): TrainingSession {
        val checkedOff = log.scheduledKey == skipKey
        return moved(log.minutesOfDay(zone), minutes = if (log.minutes > 0) log.minutes else minutes,
            intensity = if (checkedOff) intensity else log.intensity, completed = true)
    }

    companion object {
        fun skipKey(name: String, hour: Int, minute: Int, minutes: Int) = "${name.lowercase()}|$hour:$minute|$minutes"

        fun of(e: WorkoutScheduleEntry) = TrainingSession(
            id = "sched-${e.id}", name = e.name, minutes = e.minutes, hour = e.hour, minute = e.minute,
            category = e.category, intensity = e.intensity, origin = Origin.SCHEDULE)

        fun of(log: WorkoutLog, zone: ZoneId): TrainingSession {
            val m = log.minutesOfDay(zone)
            return TrainingSession(id = "logged-${log.id}", name = log.name, minutes = log.minutes, hour = m / 60, minute = m % 60,
                category = log.category, intensity = log.intensity, origin = Origin.LOGGED, completed = true)
        }

        fun of(p: PlannedWorkout) = TrainingSession(
            id = "planned-${p.id}", name = p.name, minutes = p.minutes, hour = p.hour, minute = p.minute,
            category = p.category, intensity = p.intensity, details = p.details, tss = p.tss, distanceMiles = p.distanceMiles,
            origin = if (p.isImported) Origin.TRAINING_PEAKS else Origin.PLANNED, completed = p.completedAt != null,
            skipKey = p.externalID ?: skipKey(p.name, p.hour, p.minute, p.minutes))

        /** Pair logged workouts with planned sessions: explicit link → same name → same kind, nearest. */
        fun reconciled(planned: List<TrainingSession>, logs: List<WorkoutLog>, zone: ZoneId): Pair<List<TrainingSession>, List<WorkoutLog>> {
            val result = planned.toMutableList()
            val open = planned.indices.toMutableList()
            var pending = logs.sortedBy { it.minutesOfDay(zone) }

            fun claim(nearest: Boolean = false, match: (TrainingSession, WorkoutLog) -> Boolean) {
                val still = mutableListOf<WorkoutLog>()
                for (log in pending) {
                    val candidates = open.filter { match(planned[it], log) }
                    val pick = if (nearest) candidates.minByOrNull { abs(planned[it].startMinutes - log.minutesOfDay(zone)) }
                    else candidates.firstOrNull()
                    if (pick != null) { result[pick] = planned[pick].performed(log, zone); open.remove(pick) }
                    else still.add(log)
                }
                pending = still
            }
            fun norm(s: String) = s.trim().lowercase()
            claim { s, l -> l.scheduledKey == s.skipKey }
            claim { s, l -> norm(l.name).isNotEmpty() && norm(l.name) == norm(s.name) }
            claim(nearest = true) { s, l -> l.scheduledKey == null && l.category == s.category }
            return result to pending
        }
    }
}
