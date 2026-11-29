package com.hunter.steady.domain

import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor

/**
 * The time contract every engine runs against. Swift reads `Date()` and
 * `Calendar.current` inline; here both are injected so tests are independent
 * of the device clock and zone (spec §4.3).
 *
 * - [LocalDate] is a journal day (DayLog.date, PlannedWorkout.date, …).
 * - [Instant] is an event (createdAt, eatenAt).
 * - Minutes-of-day are wall-clock minutes in [zone].
 */
class TimeContext(
    val clock: Clock = Clock.systemDefaultZone(),
    val zone: ZoneId = clock.zone,
    /** iOS `Calendar.current` week start; US locale = Sunday. */
    val firstDayOfWeek: DayOfWeek = DayOfWeek.SUNDAY,
) {
    fun now(): Instant = clock.instant()
    fun today(): LocalDate = LocalDate.ofInstant(now(), zone)
    fun dayOf(instant: Instant): LocalDate = LocalDate.ofInstant(instant, zone)
    fun minutesOfDay(instant: Instant): Int {
        val t = LocalDateTime.ofInstant(instant, zone)
        return t.hour * 60 + t.minute
    }
    /** `cal.date(bySettingHour:minute:second:of:startOfDay(day))` */
    fun at(day: LocalDate, minutesOfDay: Int): Instant {
        val m = minutesOfDay.coerceIn(0, 24 * 60 - 1)
        return day.atTime(LocalTime.of(m / 60, m % 60)).atZone(zone).toInstant()
    }
    fun startOfDay(day: LocalDate): Instant = day.atStartOfDay(zone).toInstant()

    /** Start (inclusive) of the week containing [day], per [firstDayOfWeek]. */
    fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))

    companion object {
        fun fixed(instant: Instant, zone: ZoneId, firstDayOfWeek: DayOfWeek = DayOfWeek.SUNDAY) =
            TimeContext(Clock.fixed(instant, zone), zone, firstDayOfWeek)
    }
}

/** `Date.days(to:)` — whole calendar days between two journal days. */
fun LocalDate.daysTo(other: LocalDate): Int = ChronoUnit.DAYS.between(this, other).toInt()

/** Swift weekday: 1 = Sunday … 7 = Saturday. java.time is Monday = 1. */
val LocalDate.swiftWeekday: Int get() = dayOfWeek.value % 7 + 1

fun swiftWeekdayToDayOfWeek(weekday: Int): DayOfWeek {
    val w = ((weekday - 1) % 7 + 7) % 7 + 1 // 1..7, Sunday = 1
    return if (w == 1) DayOfWeek.SUNDAY else DayOfWeek.of(w - 1)
}

/**
 * Swift's `Double.rounded()` — `.toNearestOrAwayFromZero`. Kotlin's
 * `round()` is half-even and `Math.round` rounds half toward +∞, so neither
 * matches on halfway cases (spec §4.3).
 */
fun Double.swiftRounded(): Double {
    if (isNaN() || isInfinite()) return this
    val a = abs(this)
    val f = floor(a)
    val r = if (a - f >= 0.5) f + 1.0 else f
    return if (this < 0) -r else r
}

/** `Int(x.rounded())` */
fun Double.roundToIntSwift(): Int = swiftRounded().toInt()

/** `Int(x)` in Swift truncates toward zero, same as Kotlin `toInt()`. */
fun Double.truncToInt(): Int = toInt()

fun newId(): String = UUID.randomUUID().toString()

/** `trimmingCharacters(in: .whitespacesAndNewlines)` */
fun String.swiftTrim(): String = trim()

const val LB_TO_KG = 0.45359237
const val OZ_TO_LITERS = 0.0295735
const val LITERS_TO_OZ = 33.814

/** Seconds between 1970-01-01 and Swift's reference date 2001-01-01T00:00:00Z. */
const val SWIFT_REFERENCE_EPOCH_OFFSET = 978_307_200L

fun swiftReferenceSecondsToInstant(seconds: Double): Instant {
    val whole = floor(seconds)
    val nanos = ((seconds - whole) * 1_000_000_000).roundToIntSwift().toLong()
    return Instant.ofEpochSecond(whole.toLong() + SWIFT_REFERENCE_EPOCH_OFFSET, nanos)
}

fun Instant.toSwiftReferenceSeconds(): Double =
    (epochSecond - SWIFT_REFERENCE_EPOCH_OFFSET).toDouble() + nano / 1_000_000_000.0
