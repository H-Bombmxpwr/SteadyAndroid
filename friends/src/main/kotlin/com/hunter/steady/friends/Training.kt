package com.hunter.steady.friends

import com.hunter.steady.domain.*
import java.time.Instant
import java.time.LocalDate

// Training with friends and coaches, on the plan. Port of the iPhone's Coaching.swift, CoachDesk.swift and the end of SocialTraining.swift.

// MARK: Friends

/** Put a friend's workout in the library, under a name that's free. */
fun Plan.addSharedWorkout(w: SharedWorkout, from: String, now: Instant): WorkoutPreset {
    val taken = presets.map { it.name.lowercase() }.toSet()
    val name = (sequenceOf(w.name, "${w.name} ($from)") + generateSequence(2) { it + 1 }.map { "${w.name} ($from $it)" }).first { it.lowercase() !in taken }
    return w.makePreset(name, now).also { presets.add(it) }
}
fun Plan.plannedSession(offerID: String) = plannedWorkouts.firstOrNull { it.isFromFriend && it.externalID == offerID }

/** [with] is who's coming, for the session's notes. */
fun Plan.planSession(offer: FriendOffer, at: Instant, tc: TimeContext, name: String = offer.name, with: String) {
    if (plannedSession(offer.id) != null) return
    val m = tc.minutesOfDay(at)
    plannedWorkouts.add(PlannedWorkout(date = tc.dayOf(at), name = name, minutes = offer.minutes, hour = m / 60, minute = m % 60, category = WorkoutCategory.from(offer.category),
        intensity = WorkoutIntensity.from(offer.intensity), details = with, source = PlannedWorkout.FRIENDS_SOURCE, externalID = offer.id, createdAt = tc.now()))
}
fun Plan.unplanSession(offerID: String) { plannedWorkouts.removeAll { it.isFromFriend && it.externalID == offerID } }

// MARK: A coach's sessions

/**
 * Bring the calendar in line with what the coach has set. [applied] is each session's `rev` when it last came through; the
 * new one is returned. Only today onward changes, never anything done. A session the person moved or took off stays that
 * way until the coach changes it.
 */
fun Plan.applyCoach(sessions: List<CoachSession>, from: String, applied: Map<String, Int>, tc: TimeContext): Map<String, Int> {
    val today = tc.today(); val known = applied.toMutableMap()
    for (s in sessions) {
        if (known[s.id] == s.rev) continue
        val date = DayKey.date(s.day)?.takeIf { it >= today } ?: continue
        val mine = plannedWorkouts.firstOrNull { it.externalID == s.externalID }
        if (mine != null) {
            if (mine.date < today || isDone(mine, tc)) { known[s.id] = s.rev; continue }
            // Called off on the day it was; the coach has changed it since.
            dayLog(mine.date)?.setWorkoutSkipped(s.externalID, false)
        }
        val p = mine ?: PlannedWorkout(date = date, name = s.name, externalID = s.externalID, createdAt = tc.now()).also { plannedWorkouts.add(it) }
        p.date = date; p.name = s.name; p.minutes = s.minutes; p.hour = s.hour; p.minute = s.minute; p.details = s.notes
        p.category = WorkoutCategory.from(s.category); p.intensity = WorkoutIntensity.from(s.intensity); p.source = PlannedWorkout.COACH_PREFIX + from
        s.workout?.let { takeCoachWorkout(it.makePreset(now = tc.now())) }
        known[s.id] = s.rev
    }
    val still = sessions.map { it.externalID }.toSet()
    removeCoachSessions(tc) { it.date >= today && it.externalID !in still }
    val ids = sessions.map { it.id }.toSet()
    return known.filterKeys { it in ids }
}
private fun Plan.isDone(p: PlannedWorkout, tc: TimeContext) = allSessions(p.date, tc.zone).any { it.skipKey == p.externalID && it.completed }
private fun Plan.removeCoachSessions(tc: TimeContext, which: (PlannedWorkout) -> Boolean) {
    val gone = plannedWorkouts.filter { it.isFromCoach && which(it) && !isDone(it, tc) }.map { it.id }.toSet(); plannedWorkouts.removeAll { it.id in gone } }

/** Take off what's still to come, or keep it as the person's own. */
fun Plan.endCoaching(keeping: Boolean, tc: TimeContext) {
    val today = tc.today()
    if (!keeping) removeCoachSessions(tc) { it.date >= today }
    for (p in plannedWorkouts.filter { it.isFromCoach }) {
        // One of the day's own now, which would hide the weekly schedule.
        if (p.date >= today) writeOutWeekly(p.date, tc)
        p.source = "manual"
    }
}

/** What a coach sees: the training calendar, how the sessions they set went, and whatever of [shares] is on. */
fun buildReport(g: SteadyGraph, applied: Map<String, Int>, shares: CoachShares, nights: Map<LocalDate, Double>, tc: TimeContext): TrainingReport {
    val plan = g.plan!!; val today = tc.today()
    val days = (-TrainingReport.DAYS_BACK..TrainingReport.DAYS_AHEAD).map { today.plusDays(it) }.map { date ->
        val log = plan.dayLog(date)
        val sessions = plan.allSessions(date, tc.zone, log).map { s ->
            val coachID = if (s.fromCoach) s.skipKey.removePrefix(CoachSession.PREFIX) else null
            val state = if (s.completed) "done" else if (log?.isWorkoutSkipped(s.skipKey) == true) "skipped" else if (date < today) "missed" else "planned"
            TrainingReport.Session(coachID, s.name, s.minutes, s.hour, s.minute, s.category.raw, s.intensity.raw, state, if (coachID != null && s.completed) log?.logFor(s, tc)?.let(::resultOf) else null)
        }
        val extras = plan.bonusWorkouts(date, tc.zone, log).map { val m = it.minutesOfDay(tc.zone); TrainingReport.Session(null, it.name, it.minutes, m / 60, m % 60, it.category.raw, it.intensity.raw, "done") }
        TrainingReport.Day(date.toString(), sessions.isEmpty() && extras.isEmpty() && plan.isRestDay(date, tc.zone), (sessions + extras).sortedWith(compareBy({ it.hour }, { it.minute })))
    }.filter { it.rest || it.sessions.isNotEmpty() }
    val week = today.minusDays(TrainingReport.FOOD_BACK)..today; val ahead = today.plusDays(TrainingReport.FOOD_AHEAD)
    val book = g.profile?.let { TargetBook(it, plan, tc) }
    return TrainingReport(days, applied,
        planned = if (!shares.meals) null else g.assignments.filter { it.date in today..ahead && it.status == AssignmentStatus.PLANNED }.sortedBy { it.date }.map { TrainingReport.PlannedMeal(it.date.toString(), it.label, it.title) },
        eaten = if (!shares.food || book == null) null else plan.days.filter { it.date in week && it.totalCalories > 0 }.sortedBy { it.date }.map { d -> val t = book.targets(d.date); val f = d.totalFacts
            TrainingReport.EatenDay(d.date.toString(), d.totalCalories, d.totalProtein, f.carbsGrams, f.fatGrams, t.calories, t.proteinGrams, d.foods.sortedBy { it.occurredAt }.map { TrainingReport.EatenFood(it.name, it.meal?.label, it.calories, it.proteinGrams) }) },
        sleep = if (!shares.sleep) null else nights.filterKeys { it in week }.entries.associate { it.key.toString() to (it.value * 10).swiftRounded() / 10 })
}

/** A finished session takes its log's time and length, so those find it when nothing links them outright. */
private fun DayLog.logFor(s: TrainingSession, tc: TimeContext) = workouts.firstOrNull { it.scheduledKey == s.skipKey }
    ?: workouts.filter { it.scheduledKey == null && it.minutesOfDay(tc.zone) == s.startMinutes && (it.minutes == s.minutes || it.minutes == 0) }.let { all -> all.firstOrNull { it.name.equals(s.name, true) } ?: all.firstOrNull() }
private fun resultOf(l: WorkoutLog) = TrainingReport.Result(l.minutes, l.recordedMiles, l.sets.sortedWith(compareBy({ it.exerciseName }, { it.setIndex })).map { TrainingReport.Lift(it.exerciseName, it.reps, it.weightLbs) }, l.effort, l.effortNote)

/** "Bench Press 8, 8, 6 @ 135 lb" */
val TrainingReport.Result.liftLines: List<String> get() = lifts.groupBy { it.exercise }.map { (name, sets) ->
    val weights = sets.map { it.weightLbs ?: 0.0 }.toSet()
    if (weights.size == 1) "$name ${sets.joinToString(", ") { "${it.reps}" }}" + (if (weights.first() > 0) " @ ${Units.lift(weights.first())}" else "")
    else "$name " + sets.joinToString(", ") { s -> "${s.reps}" + (s.weightLbs?.takeIf { it > 0 }?.let { "×${Units.weightValue(it, 0..2)}" } ?: "") }
}

object Effort { fun word(n: Int) = when { n <= 2 -> "Very easy"; n <= 4 -> "Easy"; n <= 6 -> "Somewhat hard"; n <= 8 -> "Hard"; n == 9 -> "Very hard"; else -> "All out" } }

/** Someone's calendar as their coach sees it: what they last reported, with the coach's own newer changes on top. */
data class CoachedDay(val date: LocalDate, val rest: Boolean, val items: List<Item>) {
    /** [mine] is the coach's own copy, when it's theirs to change. [pending]: their phone hasn't picked it up yet. */
    data class Item(val session: TrainingReport.Session, val mine: CoachSession?, val pending: Boolean, val id: String)
    companion object {
        fun build(dates: List<LocalDate>, report: TrainingReport?, sessions: List<CoachSession>): List<CoachedDay> {
            val applied = report?.applied.orEmpty(); val byID = sessions.associateBy { it.id }
            // Changed since they last reported: the coach's copy is the newer.
            val ahead = sessions.filter { applied[it.id] != it.rev }; val aheadIDs = ahead.map { it.id }.toSet(); val reported = report?.days.orEmpty().associateBy { it.day }
            return dates.map { date -> val key = date.toString()
                val items = reported[key]?.sessions.orEmpty().mapIndexedNotNull { i, s ->
                    val id = s.coachID ?: return@mapIndexedNotNull Item(s, null, false, "$key|$i|${s.name}")
                    // Taken off by the coach, or moved, and not picked up yet.
                    if (s.state == "planned" && (id !in byID || id in aheadIDs)) return@mapIndexedNotNull null
                    Item(s, if (s.state == "planned") byID[id]?.copy(day = key) else null, false, id)
                } + ahead.filter { it.day == key }.map { Item(TrainingReport.Session(it.id, it.name, it.minutes, it.hour, it.minute, it.category, it.intensity, "planned"), it, true, it.id) }
                CoachedDay(date, items.isEmpty() && reported[key]?.rest == true, items.sortedWith(compareBy({ it.session.hour }, { it.session.minute })))
            }
        }
    }
}

/** "2 added, 1 changed". No names: it goes in a message. */
fun coachChanges(old: List<CoachSession>, new: List<CoachSession>): String? {
    val before = old.associateBy { it.id }; val after = new.associateBy { it.id }
    return listOf((after.keys - before.keys).size to "added", after.values.count { s -> before[s.id]?.let { it.rev != s.rev } == true } to "changed", (before.keys - after.keys).size to "removed")
        .filter { it.first > 0 }.joinToString(", ") { "${it.first} ${it.second}" }.ifEmpty { null }
}

/** Who coaches whom, worked out from what each side keeps. */
class Coaching(private val s: Snapshot) {
    private val me = s.me.orEmpty()
    private val friends = s.friends.map { it.id }
    val grant: CoachGrant? = s.record(me, GRANT, CoachGrant.serializer())
    private fun planFrom(coach: String) = s.record(coach, plan(me), CoachPlan.serializer())?.takeIf { it.coaching == me }
    fun myPlan(athlete: String) = s.record(me, plan(athlete), CoachPlan.serializer())
    private fun grantOf(athlete: String) = s.record(athlete, GRANT, CoachGrant.serializer())?.takeIf { it.grantedTo == me }

    /** The friend coaching me. */
    val coach: String? = grant?.takeIf { it.isActive(planFrom(it.grantedTo)) && it.grantedTo in friends }?.grantedTo
    /** Someone was coaching me and has stopped, or is no longer a friend. */
    val formerCoach: String? = if (coach == null && grant != null && grant.endedAt == null && s.lists.me != null) grant.grantedTo else null
    val coached: List<String> = friends.filter(::coaches)
    fun coaches(athlete: String) = grantOf(athlete)?.isActive(myPlan(athlete)) == true
    private fun answer(about: String, by: String) = s.record(by, "reply-$about", FriendReply.serializer())
    /** Friends who've offered to coach me. */
    val offers: List<String> = friends.filter { f -> val p = planFrom(f) ?: return@filter false
        f != coach && p.endedAt == null && answer(offerID(f, p), me) == null && !(grant?.grantedTo == f && grant.endedAt?.let { it >= p.offeredAt } == true) }
    /** I've offered and they haven't answered. */
    fun isWaiting(on: String): Boolean { val p = myPlan(on) ?: return false
        return !coaches(on) && p.endedAt == null && answer(offerID(me, p), on)?.yes != false && grantOf(on)?.endedAt?.let { it >= p.offeredAt } != true }
    fun report(athlete: String) = grantOf(athlete)?.report
    fun sessions(athlete: String) = myPlan(athlete)?.sessions.orEmpty()
    /** What my coach has planned, or null when there's nothing to go by. */
    val planned: List<CoachSession>? = coach?.let { planFrom(it)?.sessions }
    fun offerFrom(coach: String) = planFrom(coach)?.let { offerID(coach, it) }

    companion object {
        const val GRANT = "coachgrant"
        fun plan(athlete: String) = "coachplan-$athlete"
        fun offerID(coach: String, p: CoachPlan) = "coach-$coach-${p.offeredAt.epochSecond}"
        /** The coach an answer is for, when it answers an offer to coach. */
        fun offeredBy(about: String) = Regex("coach-([\\w-]{22})-\\d+").matchEntire(about)?.groupValues?.get(1)
    }
}
