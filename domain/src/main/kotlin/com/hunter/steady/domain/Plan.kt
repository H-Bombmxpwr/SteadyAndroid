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
    waterStepExtra: Double = 0.0,
    /** Other training calendars ([TrainingFeedLink]), as JSON. */
    var extraFeedsData: String? = null,
    /** Health workouts deleted here, so the next import doesn't bring them back. */
    var ignoredHealthIDs: MutableList<String> = mutableListOf(),
    /** Carb, fat and by-day goals ([MacroGoals]), as JSON. */
    var macroGoalsData: String? = null,
    /** What each mode was set to when it was last in use ([ModeSettings]), as JSON. */
    var modeSettingsData: String? = null,
    /** The race being trained for ([RaceGoal]), as JSON. */
    var raceGoalData: String? = null,
    /** How finished days were scored, for [TargetHistory]. */
    var targetsMethod: Int = TargetHistory.CURRENT,
) {
    var waterStepOunces: Int = maxOf(1, waterStepOunces)
    var waterStepExtra: Double = waterStepExtra

    /** One glass or bottle, in ounces. */
    var waterStep: Double
        get() = maxOf(1.0, waterStepOunces + waterStepExtra)
        set(v) {
            val new = v.coerceIn(1.0, 256.0)
            waterStepOunces = kotlin.math.floor(new + 0.0001).toInt()
            waterStepExtra = maxOf(0.0, new - waterStepOunces)
        }

    var macroGoals: MacroGoals
        get() = MacroGoals.decode(macroGoalsData)
        set(v) { macroGoalsData = if (v == MacroGoals()) null else MacroGoals.encode(v) }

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

    fun sessions(date: LocalDate, zone: ZoneId): List<TrainingSession> = sessions(date, zone, dayLog(date))

    /** With the date's log already found: a month of dates would otherwise look through every day ever logged, several times each. */
    fun sessions(date: LocalDate, zone: ZoneId, log: DayLog?): List<TrainingSession> {
        val all = allSessions(date, zone, log)
        val day = log ?: return all
        if (day.skippedWorkoutsRaw.isEmpty()) return all
        return all.filter { it.completed || !day.isWorkoutSkipped(it.skipKey) }
    }

    fun allSessions(date: LocalDate, zone: ZoneId): List<TrainingSession> = allSessions(date, zone, dayLog(date))

    fun allSessions(date: LocalDate, zone: ZoneId, day: DayLog?): List<TrainingSession> {
        val sessions = bookedSessions(date, day)
        if (day == null || day.workouts.isEmpty()) return sessions
        return TrainingSession.reconciled(sessions, day.workouts, zone).first
    }

    /** Logged workouts that don't answer to anything planned that day. */
    fun bonusWorkouts(date: LocalDate, zone: ZoneId): List<WorkoutLog> = bonusWorkouts(date, zone, dayLog(date))

    fun bonusWorkouts(date: LocalDate, zone: ZoneId, log: DayLog?): List<WorkoutLog> {
        val day = log ?: return emptyList()
        if (day.workouts.isEmpty()) return emptyList()
        return TrainingSession.reconciled(bookedSessions(date, log), day.workouts, zone).second
    }

    fun bookedSessions(date: LocalDate): List<TrainingSession> = bookedSessions(date, dayLog(date))

    fun bookedSessions(date: LocalDate, log: DayLog?): List<TrainingSession> {
        val (joining, own) = plannedWorkouts(date).partition { it.joinsDay }
        val booked = (if (own.isEmpty()) scheduledWorkouts(date).filter { !it.isRest }.map { TrainingSession.of(it) }
            else withoutTwins(own.filter { !it.isRest }).map { TrainingSession.of(it) }) + joining.filter { !it.isRest }.map { TrainingSession.of(it) }
        // Dragged to another time, for this day.
        if (log == null || log.movedTimesRaw.isEmpty()) return booked
        return booked.map { s ->
            val to = log.movedTime(DayLog.moveKey(s.skipKey)) ?: return@map s
            s.moved(to).copy(movedByHand = true)
        }
    }

    /** The day's sessions, planned or only logged. */
    fun trainedSessions(date: LocalDate, zone: ZoneId): List<TrainingSession> =
        allSessions(date, zone) + bonusWorkouts(date, zone).map { TrainingSession.of(it, zone) }

    /** Delete a logged workout for good, wherever it came from. */
    fun deleteWorkout(log: WorkoutLog, day: DayLog) {
        log.healthKitID?.let { id -> if (id !in ignoredHealthIDs) ignoredHealthIDs = (ignoredHealthIDs + id).takeLast(5000).toMutableList() }
        day.workouts.removeAll { it.id == log.id }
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
        val moved = if (copy) picked.map { it.copyLog().also { c -> c.createdAt = tc.now(); c.favorite = false; c.planningOpID = null; c.workoutKey = null } }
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
        val dated = plannedWorkouts(date).filter { !it.joinsDay }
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
            plannedWorkouts.filter { it.date >= start && !it.isFromFriend }.forEach { it.change(it.facts.copy(date = it.date.plusDays(1))) }
            if (plannedWorkouts(start).all { it.joinsDay }) addRest(start, now)
            return
        }
        val end = if (scope == ScheduleShift.DAY) start else {
            val weekEnd = tc.weekStart(start).plusDays(7) // exclusive end of week interval
            maxOf(start, weekEnd.minusDays(1))
        }
        val afterEnd = end.plusDays(1)
        val dates = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= afterEnd }.toList()
        val original = dates.associateWith { d ->
            sessions(d, tc.zone).filter { it.origin != TrainingSession.Origin.TRAINING_PEAKS && !it.withFriend && !it.fromCoach }.map { Moving(it.name, it.minutes, it.hour, it.minute, it.category, it.intensity, it.details, it.tss, it.distanceMiles) }
        }
        fun inWindow(d: LocalDate) = d >= start && d <= end
        // A calendar's sessions move themselves, or the next sync would bring the originals back beside the copies.
        plannedWorkouts.filter { p ->
            p.isImported && !p.isRest && inWindow(p.date) && allSessions(p.date, tc.zone).any { it.skipKey == p.externalID && !it.completed } &&
                dayLog(p.date)?.isWorkoutSkipped(p.externalID ?: "") != true
        }.forEach { it.change(it.facts.copy(date = it.date.plusDays(1))) }
        // A coach's sessions move themselves, so the coach still knows them.
        plannedWorkouts.filter { it.isFromCoach && inWindow(it.date) }.forEach { it.date = it.date.plusDays(1) }
        for (day in dates) {
            val previous = day.minusDays(1)
            val arriving = if (inWindow(previous)) original[previous] ?: emptyList() else emptyList()
            val staying = if (inWindow(day)) emptyList() else original[day] ?: emptyList()
            val next = arriving + staying
            val old = plannedWorkouts(day).filter { !it.joinsDay && !(it.isImported && !it.isRest) }.map { it.id }.toSet()
            plannedWorkouts.removeAll { it.id in old }
            if (next.isEmpty()) { if (plannedWorkouts(day).all { it.joinsDay }) addRest(day, now) }
            else next.forEach { m ->
                plannedWorkouts.add(PlannedWorkout(date = day, name = m.name, minutes = m.minutes, hour = m.hour, minute = m.minute,
                    category = m.category, intensity = m.intensity, details = m.details, tss = m.tss, distanceMiles = m.distanceMiles, createdAt = now))
            }
        }
    }

    fun addRest(day: LocalDate, now: Instant) {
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

        /** Two connected calendars often carry the same session (a coach's plan copied into a second app). It's one workout. */
        fun withoutTwins(sessions: List<PlannedWorkout>): List<PlannedWorkout> {
            val kept = mutableListOf<PlannedWorkout>()
            for (s in sessions) {
                if (kept.none { areTwins(it, s) }) kept.add(s)
            }
            return kept
        }

        fun areTwins(a: PlannedWorkout, b: PlannedWorkout): Boolean {
            if (!a.isImported || !b.isImported || a.source == b.source) return false
            val sports = Sport.named(a.name)
            val close = abs(a.minutes - b.minutes) <= maxOf(10, maxOf(a.minutes, b.minutes) * 15 / 100)
            return close && (a.name.equals(b.name, ignoreCase = true) || (sports.isNotEmpty() && sports == Sport.named(b.name)))
        }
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
    /** It was dragged there, rather than running late. */
    val movedByHand: Boolean = false,
    /** What a watch measured, once one has recorded this session. */
    val recorded: RecordedStats? = null,
    /** The calendar an imported session came from. */
    val sourceName: String? = null,
    /** [minutes] is a guess, and the row asks for the real one. */
    val lengthUnknown: Boolean = false,
    /** A calendar's workout with changes of the person's own. */
    val isEdited: Boolean = false,
    /** The day the calendar has since moved it to, when that isn't this one. */
    val calendarHas: LocalDate? = null,
    /** Agreed with a friend, so it doesn't move when the plan is pushed back. */
    val withFriend: Boolean = false,
    /** Put there by the person's coach on Steady. */
    val fromCoach: Boolean = false,
) {
    enum class Origin { SCHEDULE, PLANNED, TRAINING_PEAKS, LOGGED }

    val startMinutes get() = hour * 60 + minute
    val canBeSkipped get() = origin != Origin.LOGGED
    val asCompleted get() = copy(completed = true)

    fun subtitle(timeString: String): String {
        val parts = mutableListOf(if (lengthUnknown && !completed) "Length not given" else "$minutes min", intensity.label)
        // A planned score isn't what a recorded workout scored.
        if (recorded == null) tss?.let { if (it > 0) parts.add("${it.roundToIntSwift()} TSS") }
        parts.add(timeString)
        return parts.joinToString(" · ")
    }

    fun moved(toMinutesOfDay: Int, minutes: Int? = null, intensity: WorkoutIntensity? = null, completed: Boolean? = null): TrainingSession {
        val original = hour * 60 + minute
        val from = rescheduledFrom ?: original
        return copy(minutes = minutes ?: this.minutes, hour = toMinutesOfDay / 60, minute = toMinutesOfDay % 60,
            intensity = intensity ?: this.intensity, completed = completed ?: this.completed,
            rescheduledFrom = if (from == toMinutesOfDay) null else from, movedByHand = false, lengthUnknown = lengthUnknown && minutes == null)
    }

    /**
     * Whether a workout a device recorded is plausibly this session: the same sport when both names say (the same
     * kind of training when they don't), and at least half the planned length.
     */
    fun isAnswered(by: String, category: WorkoutCategory, minutes: Int): Boolean {
        if (minutes * 2 < this.minutes) return false
        val mine = Sport.named(name); val theirs = Sport.named(by)
        if (mine.isNotEmpty() && theirs.isNotEmpty()) return mine.any { it in theirs }
        // An unnamed cardio session could be most things, but not a walk.
        return category == this.category && theirs != setOf(Sport.WALK)
    }

    fun performed(log: WorkoutLog, zone: ZoneId): TrainingSession {
        val done = moved(log.minutesOfDay(zone), minutes = if (log.minutes > 0) log.minutes else minutes,
            intensity = log.intensity, completed = true)
        val stats = log.recorded ?: return done
        // The planned training score, for the length actually done.
        return done.copy(recorded = stats, tss = if (tss != null && minutes > 0) tss * done.minutes / minutes else done.tss)
    }

    companion object {
        fun skipKey(name: String, hour: Int, minute: Int, minutes: Int) = "${name.lowercase()}|$hour:$minute|$minutes"

        fun of(e: WorkoutScheduleEntry) = TrainingSession(
            id = "sched-${e.id}", name = e.name, minutes = e.minutes, hour = e.hour, minute = e.minute,
            category = e.category, intensity = e.intensity, origin = Origin.SCHEDULE)

        fun of(log: WorkoutLog, zone: ZoneId): TrainingSession {
            val m = log.minutesOfDay(zone)
            return TrainingSession(id = "logged-${log.id}", name = log.name, minutes = log.minutes, hour = m / 60, minute = m % 60,
                category = log.category, intensity = log.intensity, origin = Origin.LOGGED, completed = true, recorded = log.recorded)
        }

        fun of(p: PlannedWorkout): TrainingSession { val edits = p.edits; return TrainingSession(
            id = "planned-${p.id}", name = p.name, minutes = p.minutes, hour = p.hour, minute = p.minute,
            category = p.category, intensity = p.intensity, details = p.details, tss = p.tss, distanceMiles = p.distanceMiles,
            origin = if (p.isImported) Origin.TRAINING_PEAKS else Origin.PLANNED, completed = p.completedAt != null,
            skipKey = p.externalID ?: skipKey(p.name, p.hour, p.minute, p.minutes),
            sourceName = when {
                !p.isImported -> p.coachName
                p.source.startsWith("calendar:") -> p.source.removePrefix("calendar:")
                p.source == "intervals" -> "Intervals.icu"
                else -> "TrainingPeaks"
            },
            lengthUnknown = p.lengthUnknown, isEdited = edits != null, calendarHas = edits?.takeIf { it.movedThere }?.calendar?.date, withFriend = p.isFromFriend, fromCoach = p.isFromCoach) }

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
            claim(nearest = true) { s, l ->
                when {
                    l.scheduledKey != null -> false
                    // A watch records the dog walk too. It shouldn't tick off the coach's long run just because both are cardio.
                    l.healthKitID != null && (s.origin == Origin.TRAINING_PEAKS || s.fromCoach) -> s.isAnswered(l.name, l.category, l.minutes)
                    else -> l.category == s.category
                }
            }
            return result to pending
        }
    }
}

/** The sport a workout's name says it is, when it says. */
enum class Sport {
    BIKE, RUN, SWIM, ROW, WALK;
    companion object {
        private val stems = listOf("bik" to BIKE, "cycl" to BIKE, "ride" to BIKE, "riding" to BIKE, "mtb" to BIKE, "gravel" to BIKE,
            "run" to RUN, "jog" to RUN, "marathon" to RUN, "parkrun" to RUN, "swim" to SWIM, "rowing" to ROW, "rower" to ROW, "walk" to WALK, "hike" to WALK, "hiking" to WALK)

        /**
         * Matched on the start of each word, so "strides" isn't a ride. Anything after " · " is the recording app
         * ("Walking · Runkeeper"), not the sport.
         */
        fun named(text: String): Set<Sport> = text.substringBefore(" · ").lowercase().split(Regex("[^\\p{L}]+"))
            .flatMap { word -> stems.filter { word.startsWith(it.first) }.map { it.second } }.toSet()
    }
}
