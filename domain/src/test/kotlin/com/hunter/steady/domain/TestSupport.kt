package com.hunter.steady.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Fixed clock for every engine test: Saturday 2026-11-28 12:00 America/Chicago. */
object T {
    val zone: ZoneId = ZoneId.of("America/Chicago")
    val tc = TimeContext.fixed(Instant.parse("2026-11-28T18:00:00Z"), zone)
    val today: LocalDate get() = tc.today()
    val now: Instant get() = tc.now()
    fun at(zone: ZoneId = this.zone, iso: String) = TimeContext.fixed(Instant.parse(iso), zone)
    fun nextWeekday(swiftWeekday: Int, after: LocalDate = today): LocalDate =
        after.with(TemporalAdjusters.next(swiftWeekdayToDayOfWeek(swiftWeekday)))
    val monday: LocalDate get() = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))

    fun plan(start: LocalDate = today, startingWeight: Double = 200.0, goalWeight: Double = 180.0,
             pace: Double = 1.0, protein: Int = 150) =
        Plan(createdAt = now, startDate = start, startingWeight = startingWeight, goalWeight = goalWeight,
            paceLbsPerWeek = pace, proteinTargetGrams = protein)

    fun entry(weekday: Int, name: String, minutes: Int = 45, hour: Int = 7) =
        WorkoutScheduleEntry(weekday = weekday, name = name, minutes = minutes, hour = hour)

    fun supplement(name: String, frequency: SupplementFrequency = SupplementFrequency.DAILY, weekday: Int = 2) =
        Supplement(name = name, frequency = frequency, weekday = weekday, createdAt = now)
}
