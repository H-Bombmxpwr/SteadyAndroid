package com.hunter.steady.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter

// Port of Shared/RacePlan.swift. The race on a person's plan: what they've been running, writing the runs, taking them back,
// and keeping count.

/** Written by Steady for a race. It isn't from a calendar. */
val PlannedWorkout.isFromRace get() = source == PlannedWorkout.RACE_SOURCE

val PlannedWorkout.fingerprint get() = RaceEngine.fingerprint(date, name, minutes, hour, minute, category, intensity, details, distanceMiles)

/** What someone runs now, from the workouts in their log. */
data class RunningNow(val weeklyMiles: Double = 0.0, val longestMiles: Double = 0.0, val pace: Double? = null,
                      /** The usual start, in minutes of the day. */ val startMinutes: Int? = null, val runs: Int = 0)

val WorkoutLog.isRun get() = category != WorkoutCategory.STRENGTH && Sport.RUN in Sport.named(name)

var Plan.raceGoal: RaceGoal?
    get() = raceGoalData?.let { runCatching { FoodJSON.json.decodeFromString(RaceGoal.serializer(), it) }.getOrNull() }
    set(v) { raceGoalData = v?.let { FoodJSON.json.encodeToString(RaceGoal.serializer(), it) } }

/** The goal, while it counts: it waits outside athlete mode. */
fun Plan.activeRace(profile: UserProfile): RaceGoal? = if (profile.mode == AppMode.ATHLETE) raceGoal else null

/** Miles in one logged run: recorded, or its length at an easy pace. */
private fun miles(log: WorkoutLog, pace: Double) = log.recordedMiles?.takeIf { it > 0 } ?: (log.minutes / pace)

fun Plan.runningNow(tc: TimeContext): RunningNow {
    val today = tc.today()
    val runs = days.filter { it.date.daysTo(today) in 0 until 30 }.flatMap { d -> d.workouts.filter { it.isRun && it.minutes > 0 }.map { d.date.daysTo(today) to it } }
    if (runs.isEmpty()) return RunningNow()
    val paces = runs.mapNotNull { (_, w) -> w.recordedMiles?.takeIf { it > 0.5 }?.let { w.minutes / it } }.sorted()
    val pace = paces.getOrNull(paces.size / 2)
    val usual = raceGoal?.let(RaceEngine::easyPace) ?: 11.0
    val each = runs.map { (ago, w) -> ago to miles(w, pace ?: usual) }
    val starts = runs.map { it.second.minutesOfDay(tc.zone) }.sorted()
    return RunningNow(each.filter { it.first < 28 }.sumOf { it.second } / 4, each.maxOf { it.second }, pace, starts[starts.size / 2] / 15 * 15, runs.size)
}

fun Plan.milesRun(from: LocalDate, through: LocalDate, pace: Double): Double =
    days.filter { it.date in from..through }.flatMap { it.workouts }.filter { it.isRun }.sumOf { miles(it, pace) }

/** Runs ahead that a calendar put there. */
fun Plan.runsFromOthers(today: LocalDate, until: LocalDate = LocalDate.MAX): List<PlannedWorkout> =
    plannedWorkouts.filter { (it.isImported || it.isFromCoach) && it.date in today..until && Sport.RUN in Sport.named(it.name) }.sortedBy { it.date }

// MARK: Setting it

/** Set the goal, or change it, and put its runs on the plan. Returns how many were written. */
fun Plan.setRace(new: RaceGoal, tc: TimeContext, stepBack: Int = 0): Int {
    clearRaceRuns(tc)
    val today = tc.today()
    var goal = new.copy(start = today, past = emptyList(), runWalkStep = null)
    // Changed partway: what's behind stays on the timeline.
    raceGoal?.takeIf { it.day >= today }?.let { old ->
        val behind = RaceEngine.weeks(old).filter { it.end < today }
        goal = goal.copy(past = old.past + behind.map { RacePastWeek(it.start, it.phase, it.miles) })
        if (old.isNewRunner && behind.isNotEmpty()) goal = goal.copy(runWalkStep = maxOf(0, RaceEngine.runWalkStep(old, behind.size) - stepBack))
    }
    raceGoal = goal.copy(broughtAlong = raceGoal?.broughtAlong ?: emptyList())
    return if (goal.writesRuns) writeRaceRuns(tc) else 0
}

/** Work the rest out again from what's being run now. Missed miles are gone, not owed. */
fun Plan.rebuildRace(tc: TimeContext): Int {
    val old = raceGoal ?: return 0
    val running = runningNow(tc)
    val goal = old.copy(weeklyMiles = running.weeklyMiles, longestMiles = running.longestMiles, easyPace = running.pace ?: old.easyPace)
    // More walking for a while, after time off.
    return setRace(goal, tc, stepBack = if (running.weeklyMiles > 0 && !shouldRebuildRace(goal, tc)) 0 else 1)
}

fun Plan.endRace(keepingRuns: Boolean, tc: TimeContext) {
    if (!keepingRuns) clearRaceRuns(tc)
    raceGoal = null
}

// MARK: Runs

/** Written by Steady, still ahead, and just as it was left. */
private fun Plan.isUntouched(p: PlannedWorkout, tc: TimeContext): Boolean {
    if (!p.isFromRace || p.date < tc.today() || p.completedAt != null || p.externalID?.substringBefore('#') != p.fingerprint) return false
    val log = dayLog(p.date) ?: return true
    val s = TrainingSession.of(p)
    if (log.isWorkoutSkipped(s.skipKey) || log.movedTime(DayLog.moveKey(s.skipKey)) != null) return false
    return allSessions(p.date, tc.zone, log).none { it.id == s.id && it.completed }
}

/** Take back what Steady wrote, and nothing else. */
fun Plan.clearRaceRuns(tc: TimeContext): Int {
    val today = tc.today()
    val runs = plannedWorkouts.filter { isUntouched(it, tc) }
    remove(runs)
    val goal = raceGoal?.takeIf { it.broughtAlong.isNotEmpty() } ?: return runs.size
    // The weekly sessions written out beside them go back to being weekly, on days where that's all there is.
    val mine = goal.broughtAlong.toSet()
    val free = plannedWorkouts.filter { it.date >= today && !it.joinsDay }.groupBy { it.date }.values.filter { day ->
        day.all { it.source == "manual" && it.completedAt == null && it.fingerprint in mine } && dayLog(day[0].date)?.workouts.isNullOrEmpty()
    }
    // A lift that moved and is staying where it went keeps its old day clear, or it would be on both.
    val going = free.flatten().map { it.id }.toSet()
    val staying = plannedWorkouts.filter { p ->
        p.category == WorkoutCategory.STRENGTH && p.fingerprint in mine && p.id !in going && scheduledWorkouts(p.date).none { it.name == p.name }
    }
    val spare = free.filter { day ->
        val gone = scheduledWorkouts(day[0].date).filter { e -> day.none { it.name == e.name } }.map { it.name }
        staying.none { it.name in gone && it.date.daysTo(day[0].date) in 1..3 }
    }.flatten()
    val gone = spare.map { it.fingerprint }.toSet()
    remove(spare)
    raceGoal = goal.copy(broughtAlong = goal.broughtAlong.filter { it !in gone })
    return runs.size
}

private fun Plan.remove(doomed: List<PlannedWorkout>) { val ids = doomed.map { it.id }.toSet(); plannedWorkouts.removeAll { it.id in ids } }

private fun Plan.writeRaceRuns(tc: TimeContext): Int {
    val goal = raceGoal ?: return 0
    val today = tc.today()
    val runs = RaceEngine.weeks(goal).flatMap { it.runs }.filter { it.date >= today }
    val brought = mutableListOf<PlannedWorkout>()
    val runDays = runs.map { it.date }.toSet()
    runs.filter { it.kind == RaceRun.Kind.LONG || it.kind == RaceRun.Kind.RACE }.forEach { brought += keepLiftingOffTheEveOf(it.date, runDays, tc) }
    val used = plannedWorkouts.mapNotNull { it.externalID }.toMutableSet()
    var written = 0
    for (run in runs) {
        // A run that's there already, or a rest day the person marked.
        if (plannedWorkouts(run.date).any { it.isRest || Sport.RUN in Sport.named(it.name) } || dayLog(run.date)?.workouts?.any { it.isRun } == true) continue
        brought += writeOut(run.date, tc) { !isRun(it) }
        val start = if (run.kind == RaceRun.Kind.RACE) goal.startsAt else freeStart(goal.runMinutes, run.minutes, run.date, tc)
        val planned = PlannedWorkout(date = run.date, name = run.name, minutes = run.minutes, hour = start / 60, minute = start % 60,
            category = WorkoutCategory.CARDIO, intensity = run.intensity, details = run.details, source = PlannedWorkout.RACE_SOURCE,
            distanceMiles = run.miles, createdAt = tc.now())
        // The database keeps one session per id, and a run that was moved away still has the one for this day.
        val print = planned.fingerprint
        planned.externalID = generateSequence(0) { it + 1 }.map { if (it == 0) print else "$print#$it" }.first(used::add)
        plannedWorkouts.add(planned)
        written += 1
    }
    raceGoal = goal.copy(broughtAlong = goal.broughtAlong + brought.map { it.fingerprint })
    return written
}

/** A dated session replaces the weekly schedule on its date, so the weekly ones are written out beside it. */
private fun Plan.writeOut(date: LocalDate, tc: TimeContext, keep: (WorkoutScheduleEntry) -> Boolean): List<PlannedWorkout> {
    if (hasOwnPlan(date)) return emptyList()
    return scheduledWorkouts(date).filter { !it.isRest && keep(it) }.map { copyOf(it, date, tc) }.also { plannedWorkouts.addAll(it) }
}

private fun isRun(e: WorkoutScheduleEntry) = Sport.named(e.name) == setOf(Sport.RUN)

private fun copyOf(e: WorkoutScheduleEntry, date: LocalDate, tc: TimeContext) = PlannedWorkout(date = date, name = e.name, minutes = e.minutes, hour = e.hour,
    minute = e.minute, category = e.category, intensity = e.intensity, createdAt = tc.now())

/** Weekly lifting on the day before a long run goes to the nearest day earlier that week without any. With none free it stays. */
private fun Plan.keepLiftingOffTheEveOf(date: LocalDate, runDays: Set<LocalDate>, tc: TimeContext): List<PlannedWorkout> {
    val today = tc.today(); val eve = date.minusDays(1)
    if (eve < today || hasOwnPlan(eve)) return emptyList()
    val lifts = scheduledWorkouts(eve).filter { it.category == WorkoutCategory.STRENGTH && !it.isRest }
    if (lifts.isEmpty()) return emptyList()
    val free = (1L..3L).map { eve.minusDays(it) }.firstOrNull { d ->
        d >= today && sessions(d, tc.zone).none { it.category == WorkoutCategory.STRENGTH } && plannedWorkouts(d).none { it.isRest } && dayLog(d)?.workouts.isNullOrEmpty()
    } ?: return emptyList()
    val out = writeOut(eve, tc) { it.category != WorkoutCategory.STRENGTH }.toMutableList()
    if (out.isEmpty()) { addRest(eve, tc.now()); out += plannedWorkouts(eve).filter { it.isRest } }
    // On a run day, the race's run takes the place of the weekly one.
    out += writeOut(free, tc) { free !in runDays || !isRun(it) }
    val moved = lifts.map { copyOf(it, free, tc) }
    plannedWorkouts.addAll(moved)
    return out + moved
}

/** The usual time, or the first that doesn't sit on another session. */
private fun Plan.freeStart(usual: Int, minutes: Int, date: LocalDate, tc: TimeContext): Int {
    val busy = sessions(date, tc.zone).map { it.startMinutes until it.startMinutes + maxOf(1, it.minutes) }
    return listOf(usual, 17 * 60 + 30, 7 * 60, 12 * 60, 6 * 60).firstOrNull { s -> busy.none { it.first < s + minutes && s <= it.last } } ?: usual
}

// MARK: How it's going

data class RaceStatus(val goal: RaceGoal, val weeks: List<RaceWeek>, val daysLeft: Int, val week: RaceWeek?) {
    val phase get() = week?.phase
    /** "Week 3 of 12", counting ones from before a rebuild. */
    val number: Pair<Int, Int>? get() = week?.let { goal.past.size + weeks.indexOf(it) + 1 to goal.past.size + weeks.size }
}

fun Plan.raceStatus(goal: RaceGoal, today: LocalDate): RaceStatus {
    val weeks = RaceEngine.weeks(goal)
    return RaceStatus(goal, weeks, today.daysTo(goal.day), weeks.firstOrNull { today in it })
}

/** A week with runs on it and none done. Picking the plan back up where it was would mean a jump, so it's time to work it out again. */
fun Plan.shouldRebuildRace(goal: RaceGoal, tc: TimeContext): Boolean {
    val today = tc.today(); val from = today.minusDays(7)
    if (!goal.writesRuns || goal.day <= today || goal.start > from) return false
    val missed = RaceEngine.weeks(goal).flatMap { it.runs }.count { it.date >= from && it.date < today }
    return missed >= 2 && milesRun(from, today.minusDays(1), 11.0) == 0.0 && dayLog(today)?.workouts?.any { it.isRun } != true
}

private val shortDay = DateTimeFormatter.ofPattern("EEE, MMM d")

/** What's worth changing about the runs ahead, wherever they came from. */
fun Plan.raceWarnings(goal: RaceGoal, tc: TimeContext): List<String> {
    val today = tc.today(); val pace = RaceEngine.easyPace(goal)
    fun miles(p: PlannedWorkout) = p.distanceMiles ?: (p.minutes / pace)
    fun name(p: PlannedWorkout) = "${p.name} on ${p.date.format(shortDay)}"
    val ahead = plannedWorkouts.filter {
        it.date >= today && it.date < goal.day && it.completedAt == null && Sport.RUN in Sport.named(it.name) &&
            dayLog(it.date)?.isWorkoutSkipped(TrainingSession.of(it).skipKey) != true
    }.sortedBy { it.date }
    return buildList {
        val last = ahead.filter { it.date.daysTo(goal.day) <= 6 }
        last.maxByOrNull { miles(it) }?.let { if (miles(it) > maxOf(5.0, goal.distance.miles * 0.4) || it.minutes > 75)
            add("${name(it)} is a long one for race week. Cut it to 45 minutes or less, or leave it out.") }
        last.firstOrNull { it.intensity == WorkoutIntensity.HARD && it.date.daysTo(goal.day) <= 2 }?.let { add("${name(it)} is hard, and too close to the race. Make it easy or rest.") }
        // More than a tenth past the longest of the last 30 days is where injuries went up. Half a mile either way is nothing.
        if (!goal.writesRuns) {
            var longest = runningNow(tc).longestMiles
            for (run in ahead.filter { it.date.daysTo(goal.day) > 6 }) {
                if (longest > 0 && miles(run) > maxOf(longest * 1.1, longest + 0.5) + 0.05) {
                    add("${name(run)} is ${Units.distance(miles(run))}, a big step up from ${Units.distance(longest)}, the longest lately."); break
                }
                longest = maxOf(longest, miles(run))
            }
        }
    }
}
