package com.hunter.steady

import com.hunter.steady.data.AppSettings
import com.hunter.steady.domain.*
import com.hunter.steady.platform.Reminders
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class RemindersTest {
    private val zone = ZoneId.of("America/Chicago")
    private val today = LocalDate.of(2026, 11, 28)
    private fun at(hour: Int, minute: Int = 0) = TimeContext.fixed(today.atTime(hour, minute).atZone(zone).toInstant(), zone)
    private val created = Instant.parse("2026-11-01T18:00:00Z")
    private val graph = SteadyGraph(
        UserProfile(createdAt = created, birthDate = LocalDate.of(1990, 5, 1), heightInches = 70.0, sex = BiologicalSex.FEMALE, activityLevel = ActivityLevel.ACTIVE),
        Plan(createdAt = created, startDate = today.minusDays(10), startingWeight = 200.0, goalWeight = 180.0, paceLbsPerWeek = 1.0, proteinTargetGrams = 150))
    private fun ms(tc: TimeContext) = tc.now().toEpochMilli()
    private fun queue(planned: List<Reminders.Planned>) = planned.associate { it.key to it.at.toInstant().toEpochMilli() }

    @Test fun queuesSeveralDaysSoRemindersKeepComingWithoutOpeningTheApp() {
        val p = Reminders.plan(AppSettings(remindersWeighIn = true, remindersWater = true), graph, at(6))
        assertEquals(Reminders.DAYS_AHEAD, p.count { it.channel == Reminders.CH_WEIGH })
        assertEquals(3 * Reminders.DAYS_AHEAD, p.count { it.channel == Reminders.CH_WATER })
        assertEquals(p.size, p.map { it.key }.toSet().size)
    }

    @Test fun loggingSomethingWhileAReminderIsLateDoesNotCancelIt() {
        val s = AppSettings(remindersWater = true)
        val queued = queue(Reminders.plan(s, graph, at(9)))
        val later = at(10, 5) // the 10:00 one hasn't been delivered yet
        assertTrue(Reminders.toCancel(queued, Reminders.plan(s, graph, later), ms(later)).isEmpty())
        // Switched off: everything goes, late or not.
        assertEquals(queued.keys, Reminders.toCancel(queued, Reminders.plan(AppSettings(), graph, later), ms(later)))
    }

    @Test fun movingAReminderToATimeAlreadyPastCancelsTodaysAlarm() {
        val tc = at(8)
        val queued = queue(Reminders.plan(AppSettings(remindersWeighIn = true, weighInHour = 9), graph, tc))
        val moved = Reminders.plan(AppSettings(remindersWeighIn = true, weighInHour = 7), graph, tc)
        assertEquals(setOf("1-$today"), Reminders.toCancel(queued, moved, ms(tc)))
    }

    @Test fun bedtimeComesHalfAnHourAheadOfTomorrowsStart() {
        val p = graph.plan!!; p.schedule.add(WorkoutScheduleEntry(weekday = today.plusDays(1).swiftWeekday, name = "Run", hour = 6))
        // Up an hour before a 6:00 run, eight hours back: bed at 9:00 PM.
        val bed = Reminders.plan(AppSettings(remindersBedtime = true), graph, at(12)).first { it.channel == Reminders.CH_BED && it.at.toLocalDate() == today }
        assertEquals(20 to 30, bed.at.hour to bed.at.minute); assertTrue(bed.title.startsWith("In bed by"))
        assertTrue(Reminders.plan(AppSettings(), graph, at(12)).isEmpty())
    }
}
