package com.hunter.steady.domain

import java.time.LocalDate

// Port of Shared/CalendarPlanning.swift: what the calendar can do to a day, and how it draws one.

/**
 * A dated session replaces the weekly schedule for its date. So before one is added, that date's weekly sessions are
 * written out beside it, or adding a run would quietly take the gym off that day.
 */
fun Plan.writeOutWeekly(date: LocalDate, tc: TimeContext) {
    if (hasOwnPlan(date)) return
    scheduledWorkouts(date).filter { !it.isRest }.forEach { e ->
        plannedWorkouts.add(PlannedWorkout(date = date, name = e.name, minutes = e.minutes, hour = e.hour, minute = e.minute,
            category = e.category, intensity = e.intensity, createdAt = tc.now()))
    }
}

/** Whether the date has sessions of its own, as opposed to ones a friend or coach added on top. */
internal fun Plan.hasOwnPlan(date: LocalDate) = plannedWorkouts.any { it.date == date && !it.joinsDay }

/** Done is done, and a session agreed with a friend is theirs too. */
fun Plan.canMove(s: TrainingSession) = !s.completed && !s.withFriend && s.origin != TrainingSession.Origin.LOGGED

/**
 * Move one session to another day. Weekly sessions move for that date only. One from a connected calendar keeps its link:
 * the calendar can still change its name or length, but not put it back.
 */
fun Plan.move(session: TrainingSession, from: LocalDate, to: LocalDate, tc: TimeContext): Boolean {
    if (from == to || to < tc.today() || !canMove(session)) return false
    val planned = stored(session, from, tc) ?: return false
    if (planned.isFromCoach) { planned.date = to; return true }
    val new = planned.facts.copy(date = to, hour = session.hour, minute = session.minute)
    return edit(if (session.origin == TrainingSession.Origin.SCHEDULE) TrainingSession.of(planned) else session, from, new, tc)
}

/** Plan a session on one date, or every week on that weekday. */
fun Plan.addSession(name: String, minutes: Int, hour: Int, minute: Int, category: WorkoutCategory, intensity: WorkoutIntensity,
                    on: LocalDate, weekly: Boolean, tc: TimeContext) {
    // The date's own plan would hide the weekly slot on that date.
    val alsoToday = weekly && hasOwnPlan(on)
    if (weekly) schedule.add(WorkoutScheduleEntry(weekday = on.swiftWeekday, name = name, minutes = minutes, hour = hour, minute = minute, category = category, intensity = intensity))
    if (weekly && !alsoToday) return
    writeOutWeekly(on, tc)
    plannedWorkouts.add(PlannedWorkout(date = on, name = name, minutes = minutes, hour = hour, minute = minute, category = category, intensity = intensity, createdAt = tc.now()))
}

/** Call off whatever is planned and mark the day as rest. Anything called off can be put back from the Day Plan. */
fun Plan.makeRestDay(date: LocalDate, tc: TimeContext) {
    val sessions = allSessions(date, tc.zone)
    if (sessions.isNotEmpty()) { val day = ensureDay(date); sessions.filter { !it.completed }.forEach { day.setWorkoutSkipped(it.skipKey, true) } }
    if (plannedWorkouts(date).none { it.isRest }) { writeOutWeekly(date, tc); addRest(date, tc.now()) }
}

/** Undo [makeRestDay]. */
fun Plan.clearRestDay(date: LocalDate, tc: TimeContext) {
    plannedWorkouts.removeAll { it.date == date && it.isRest }
    val day = dayLog(date) ?: return
    allSessions(date, tc.zone).forEach { day.setWorkoutSkipped(it.skipKey, false) }
}

/** How to put these dates' training back exactly as it is now. Apply to the live plan inside a later mutation. */
class TrainingRestore(plan: Plan, private val dates: List<LocalDate>) {
    private val saved = dates.flatMap { plan.plannedWorkouts(it) }.map { copyOf(it) }
    private val skips = dates.map { Triple(it, plan.dayLog(it)?.skippedWorkoutsRaw?.toList() ?: emptyList(), plan.dayLog(it)?.movedTimesRaw?.toList() ?: emptyList()) }
    private val weekly = plan.schedule.map { it.id }.toSet()

    fun restore(plan: Plan) {
        plan.plannedWorkouts.removeAll { p -> p.date in dates || saved.any { it.id == p.id } }
        plan.plannedWorkouts.addAll(saved.map { copyOf(it) })
        for ((date, keys, times) in skips) plan.dayLog(date)?.let { it.skippedWorkoutsRaw = keys.toMutableList(); it.movedTimesRaw = times.toMutableList() }
        plan.schedule.removeAll { it.id !in weekly }
    }

    private fun copyOf(p: PlannedWorkout) = PlannedWorkout(p.id, p.date, p.name, p.minutes, p.hour, p.minute, p.category, p.intensity, p.details,
        p.source, p.externalID, p.tss, p.distanceMiles, p.completedAt, p.createdAt, p.workoutBuilt, p.lengthUnknown, p.editsData)
}

/** A day, as the calendar draws it. */
data class CalendarDay(
    val date: LocalDate,
    /** Planned sessions, done ones included, in clock order. */
    val sessions: List<TrainingSession>,
    /** Logged on top of the plan. */
    val extras: List<WorkoutLog>,
    val isRest: Boolean,
    /** Share of the day's goals met. Null ahead of today, or with nothing logged. */
    val fraction: Double?,
) {
    data class Mark(val category: WorkoutCategory, val done: Boolean)
    val marks get() = sessions.map { Mark(it.category, it.completed) } + extras.map { Mark(it.category, true) }
    val minutesDone get() = sessions.filter { it.completed }.sumOf { it.minutes } + extras.sumOf { it.minutes }
    fun minutesAhead(today: LocalDate) = if (date < today) 0 else sessions.filter { !it.completed }.sumOf { it.minutes }

    companion object {
        fun build(dates: List<LocalDate>, plan: Plan, profile: UserProfile, tc: TimeContext, book: TargetBook = TargetBook(profile, plan, tc)): List<CalendarDay> {
            val today = tc.today(); val logs = plan.days.associateBy { it.date }
            return dates.map { date ->
                val log = logs[date]
                val sessions = plan.sessions(date, tc.zone, log)
                CalendarDay(date, sessions.sortedBy { it.startMinutes }, plan.bonusWorkouts(date, tc.zone, log), sessions.isEmpty() && plan.isRestDay(date, tc.zone),
                    log?.takeIf { date <= today && it.hasActivity }?.let { CalorieEngine.completionFraction(it, plan, book.targets(date), tc) })
            }
        }
    }
}

class TrainingTotals(days: List<CalendarDay>, today: LocalDate) {
    val workouts = days.sumOf { d -> d.extras.size + d.sessions.count { it.completed || d.date >= today } }
    val minutesDone = days.sumOf { it.minutesDone }
    val minutesAhead = days.sumOf { it.minutesAhead(today) }
    val minutes get() = minutesDone + minutesAhead

    companion object {
        /** "3 h 20 min", or "45 min". */
        fun text(minutes: Int) = when { minutes < 60 -> "$minutes min"; minutes % 60 == 0 -> "${minutes / 60} h"; else -> "${minutes / 60} h ${minutes % 60} min" }
    }
}
