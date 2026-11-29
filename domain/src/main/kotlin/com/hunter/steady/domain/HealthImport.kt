package com.hunter.steady.domain

import java.time.Instant
import java.time.LocalDate

/**
 * Health-provider import policy (port of HealthKitService.swift's merge rules, spec §6.2):
 * - Records written by Steady itself are never re-imported as new data (origin check).
 * - Workouts are keyed by provider record id (unique): importing twice is a no-op.
 * - External weights only fill days with no weigh-in; an intentional local entry is never overwritten.
 * - Sleep: asleep stages only, overlapping intervals merged, attributed to the wake day.
 */
object HealthImport {
    data class WeightSample(val id: String, val origin: String, val time: Instant, val pounds: Double)
    data class Session(val id: String, val origin: String, val title: String?, val start: Instant, val end: Instant, val category: WorkoutCategory)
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
        val known = plan.days.flatMap { it.workouts }.mapNotNull { it.healthKitID }.toSet()
        var added = 0
        for (s in sessions) {
            if (s.origin == ownPackage || s.id in known) continue
            val minutes = ((s.end.toEpochMilli() - s.start.toEpochMilli()) / 60_000).toInt()
            if (minutes < 1) continue
            val start = tc.minutesOfDay(s.start)
            val d = plan.ensureDay(tc.dayOf(s.start))
            d.workouts.add(WorkoutLog(name = s.title?.takeIf { it.isNotBlank() } ?: s.category.label, minutes = minutes, category = s.category,
                startHour = start / 60, startMinute = start % 60, createdAt = s.start, healthKitID = s.id))
            added++
        }
        return added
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
