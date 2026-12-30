package com.hunter.steady.domain

import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs

/**
 * Health-provider import policy (port of HealthKitService.swift's merge rules, spec §6.2):
 * - Records written by Steady itself are never re-imported as new data (origin check).
 * - Workouts are keyed by provider record id (unique): importing twice is a no-op.
 * - External weights only fill days with no weigh-in; an intentional local entry is never overwritten.
 * - Sleep: asleep stages only, overlapping intervals merged, attributed to the wake day.
 */
object HealthImport {
    data class WeightSample(val id: String, val origin: String, val time: Instant, val pounds: Double)
    data class Session(val id: String, val origin: String, val title: String?, val start: Instant, val end: Instant, val category: WorkoutCategory,
                       val stats: RecordedStats = RecordedStats(), val outdoor: Boolean = false)
    data class SleepInterval(val start: Instant, val end: Instant, val asleep: Boolean)

    fun mergeWeights(plan: Plan, samples: List<WeightSample>, ownPackage: String, tc: TimeContext): Int {
        var added = 0
        samples.filter { it.origin != ownPackage && it.pounds in 50.0..800.0 }.sortedBy { it.time }.groupBy { tc.dayOf(it.time) }.forEach { (day, list) ->
            val d = plan.ensureDay(day)
            if (d.weight == null) { d.weight = list.first().pounds; added++ }
        }
        return added
    }

    fun mergeWorkouts(plan: Plan, sessions: List<Session>, ownPackage: String, tc: TimeContext): Int {
        val known = plan.days.flatMap { it.workouts }.mapNotNull { it.healthKitID }.toSet() + plan.ignoredHealthIDs
        var added = 0
        for (s in sessions) {
            if (s.origin == ownPackage) continue
            if (s.id in known) {
                // Seen before: only what it measured can be news (calories often arrive after the session does).
                plan.days.firstNotNullOfOrNull { d -> d.workouts.firstOrNull { it.healthKitID == s.id } }?.fill(s.stats)
                continue
            }
            val minutes = ((s.end.toEpochMilli() - s.start.toEpochMilli()) / 60_000).toInt()
            if (minutes < 1) continue
            if (record(plan, Recorded(s.id, s.title?.takeIf { it.isNotBlank() } ?: s.category.label, s.start, tc.dayOf(s.start), tc.minutesOfDay(s.start),
                    minutes, s.outdoor, s.category, s.stats), tc)) added++
        }
        return added
    }

    /** A workout another app or device recorded. Port of 75/Services/RecordedWorkout.swift. */
    data class Recorded(val id: String, val name: String, val start: Instant, val day: LocalDate, val startMinutes: Int, val minutes: Int,
                        val outdoor: Boolean, val category: WorkoutCategory, val stats: RecordedStats = RecordedStats()) {
        /**
         * The same workout, by when it happened: more than half of the shorter of the two happened during the other.
         * Apps don't agree on types ("Strength" in one, "Workout" in the other), so near-identical times are enough without one.
         */
        fun isSame(log: WorkoutLog, zone: java.time.ZoneId): Boolean {
            val at = log.minutesOfDay(zone)
            val shared = minOf(startMinutes + minutes, at + log.minutes) - maxOf(startMinutes, at)
            if (shared * 2 <= minOf(minutes, log.minutes)) return false
            return log.category == category || (abs(at - startMinutes) <= 10 && abs(log.minutes - minutes) * 4 <= maxOf(log.minutes, minutes))
        }
    }

    /**
     * Put a recorded workout on its day, once. Returns whether anything changed. The same ride can reach Health
     * Connect twice (two apps both write it), and you may have checked the session off before the watch synced. Either
     * way it's one workout, and counting it twice would add its calories to the day twice.
     */
    fun record(plan: Plan, w: Recorded, tc: TimeContext): Boolean {
        val day = plan.ensureDay(w.day); val zone = tc.zone
        day.workouts.firstOrNull { it.healthKitID != null && w.isSame(it, zone) }?.let { twin ->
            if (twin.category == WorkoutCategory.OTHER) twin.category = w.category
            // Whichever copy arrived second may know what the first didn't.
            twin.fill(w.stats)
            // Settled for good, or deleting the one that counted would bring this copy in on the next sync.
            if (twin.healthKitID != w.id && w.id !in plan.ignoredHealthIDs) plan.ignoredHealthIDs.add(w.id)
            return false
        }
        val booked = plan.bookedSessions(w.day)
        // Already logged here: the recording is the same workout with better times, so it fills that log in rather than adding another.
        day.workouts.filter { log ->
            log.healthKitID == null && ((log.scheduledKey == null && w.isSame(log, zone)) || booked.any {
                (it.skipKey == log.scheduledKey || it.name.equals(log.name, ignoreCase = true)) && it.isAnswered(w.name, w.category, w.minutes)
            })
        }.minByOrNull { abs(it.minutesOfDay(zone) - w.startMinutes) }?.let { mine ->
            mine.healthKitID = w.id; mine.minutes = w.minutes
            mine.startHour = w.startMinutes / 60; mine.startMinute = w.startMinutes % 60
            mine.outdoor = mine.outdoor || w.outdoor
            // No longer just a check-off: un-checking would delete a workout the watch would only bring back. It pairs by name from here.
            mine.scheduledKey = null
            mine.fill(w.stats)
            return true
        }
        val log = WorkoutLog(name = w.name, minutes = w.minutes, outdoor = w.outdoor, category = w.category, startHour = w.startMinutes / 60,
            startMinute = w.startMinutes % 60, createdAt = w.start, healthKitID = w.id)
        log.fill(w.stats)
        // The planned session it answers, if there is one: this is that session, done. Nothing says how hard it was, so the plan's word on effort stands.
        plan.allSessions(w.day, zone).filter { !it.completed && it.isAnswered(w.name, w.category, w.minutes) }
            .minByOrNull { abs(it.startMinutes - w.startMinutes) }?.let { log.name = it.name; log.intensity = it.intensity }
        day.workouts.add(log)
        return true
    }

    /**
     * Merges copies of one workout that are already stored, and returns how many went. The longest copy stays and takes
     * on whatever the others knew. Two that both have sets, or that were both logged by hand, are left alone.
     */
    fun mergeDuplicateWorkouts(plan: Plan, tc: TimeContext): Int {
        var merged = 0; val zone = tc.zone
        for (day in plan.days.filter { it.workouts.size > 1 }) {
            val kept = mutableListOf<WorkoutLog>()
            for (log in day.workouts.sortedWith(compareByDescending<WorkoutLog> { it.minutes }.thenBy { it.createdAt })) {
                val at = log.minutesOfDay(zone)
                val asRecorded = Recorded(log.healthKitID ?: "", log.name, tc.at(day.date, at), day.date, at, log.minutes, log.outdoor, log.category)
                val twin = kept.firstOrNull { other ->
                    // One logged by hand counts only when its time was entered and it isn't tied to the plan.
                    listOf(log, other).all { it.healthKitID != null || (it.startHour != null && it.scheduledKey == null) } &&
                        (log.healthKitID != null || other.healthKitID != null) && (log.sets.isEmpty() || other.sets.isEmpty()) && asRecorded.isSame(other, zone)
                }
                if (twin == null) { kept.add(log); continue }
                // The person's or the plan's name beats "Cycling · Garmin Connect".
                if (" · " in twin.name && " · " !in log.name) { twin.name = log.name; twin.intensity = log.intensity; twin.category = log.category }
                if (twin.category == WorkoutCategory.OTHER) twin.category = log.category
                twin.healthKitID = twin.healthKitID ?: log.healthKitID
                twin.outdoor = twin.outdoor || log.outdoor
                twin.effort = twin.effort ?: log.effort; twin.effortNote = twin.effortNote ?: log.effortNote
                twin.fill(RecordedStats(log.recordedCalories, log.recordedMiles, log.recordedHeartRate))
                if (twin.sets.isEmpty()) { twin.sets.addAll(log.sets); log.sets.clear() }
                // Its own id is settled too, unless the kept copy just took it over.
                val takenOver = twin.healthKitID == log.healthKitID
                if (takenOver) day.workouts.removeAll { it.id == log.id } else plan.deleteWorkout(log, day)
                merged++
            }
        }
        return merged
    }

    /** The last fortnight of sleep as bedtime needs it: the last week's nights and when they got up. */
    fun sleepWeek(intervals: List<SleepInterval>, tc: TimeContext): SleepWeek {
        val hours = sleepByWakeDay(intervals, tc); val today = tc.today()
        val wakes = intervals.filter { it.asleep && it.end > it.start }.groupBy { tc.dayOf(it.end) }.mapValues { (_, v) -> tc.minutesOfDay(v.maxOf { it.end }) }
        val recent = (0L..13L).map { today.minusDays(it) }
        return SleepWeek(recent.take(7).mapNotNull { hours[it] }, recent.mapNotNull { wakes[it] })
    }

    fun sleepByWakeDay(intervals: List<SleepInterval>, tc: TimeContext): Map<LocalDate, Double> {
        val asleep = intervals.filter { it.asleep && it.end > it.start }.sortedBy { it.start }
        val merged = mutableListOf<Pair<Instant, Instant>>()
        for (i in asleep) {
            val last = merged.lastOrNull()
            if (last != null && i.start <= last.second) merged[merged.size - 1] = last.first to maxOf(last.second, i.end) else merged.add(i.start to i.end)
        }
        return merged.groupBy { tc.dayOf(it.second) }.mapValues { (_, v) -> v.sumOf { (it.second.toEpochMilli() - it.first.toEpochMilli()) / 3_600_000.0 } }
    }
}
