package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test

/** Port of 75Tests/DailyGoalTests.swift (all XCTestCase classes in that file). */
class DailyGoalTests {
    private val targets = DailyTargets(2000, 150, 100)
    private fun day() = DayLog(date = T.today).apply { proteinGrams = 160; waterOunces = 120 }

    @Test fun testEveryGoalCountsByDefault() {
        val plan = T.plan()
        assertEquals(DailyGoal.entries.toList(), plan.enabledGoals)
        assertEquals(0.5, CalorieEngine.completionFraction(day(), plan, targets, T.tc), 1e-12)
    }

    @Test fun testOnlyTrackedGoalsAreScored() {
        val plan = T.plan()
        plan.setTracking(DailyGoal.CALORIES, false); plan.setTracking(DailyGoal.PHOTO, false)
        assertEquals(listOf(DailyGoal.PROTEIN, DailyGoal.WATER, DailyGoal.WORKOUT, DailyGoal.SUPPLEMENTS), plan.enabledGoals)
        assertEquals(1.0, CalorieEngine.completionFraction(day(), plan, targets, T.tc), 1e-12)
        assertTrue(CalorieEngine.dayMet(day(), plan, targets, T.tc))
    }

    @Test fun testTheLastGoalCannotBeSwitchedOff() {
        val plan = T.plan()
        DailyGoal.entries.forEach { plan.setTracking(it, false) }
        assertEquals(listOf(DailyGoal.SUPPLEMENTS), plan.enabledGoals)
        plan.setTracking(DailyGoal.WATER, true)
        assertEquals(listOf(DailyGoal.WATER, DailyGoal.SUPPLEMENTS), plan.enabledGoals)
    }

    @Test fun testAWorkoutOnlyRestDayAsksNothing() {
        assertTrue(CalorieEngine.goalProgress(day(), targets, false, listOf(DailyGoal.WORKOUT)).isEmpty())
        assertEquals(1.0, CalorieEngine.completionFraction(day(), targets, false, listOf(DailyGoal.WORKOUT)), 1e-12)
    }

    // PlaceholderWorkoutTests — the once-only flag lives in DataStore on Android; the
    // repository checks it before calling. Here we assert the removal rule itself.
    @Test fun testSetupPlaceholdersAreRemovedOnce() {
        val plan = T.plan()
        for (d in listOf(1, 2, 4, 6)) plan.schedule.add(T.entry(d, "Workout"))
        plan.schedule.add(T.entry(3, "Chest Day", hour = 18))
        var flagSet = false
        fun runOnce(): Int { if (flagSet) return 0; flagSet = true; return plan.removeSetupPlaceholderWorkouts() }
        assertEquals(4, runOnce())
        assertEquals(listOf("Chest Day"), plan.schedule.map { it.name })
        assertFalse(plan.isWorkoutScheduled(T.nextWeekday(1), T.zone))
        plan.schedule.add(T.entry(1, "Workout"))
        assertEquals(0, runOnce())
        assertEquals(2, plan.schedule.size)
    }

    @Test fun testABuiltWorkoutNamedWorkoutIsKept() {
        val plan = T.plan()
        plan.presets.add(WorkoutPreset(name = "Workout", defaultMinutes = 45, createdAt = T.now))
        plan.schedule.add(T.entry(2, "Workout"))
        assertEquals(0, plan.removeSetupPlaceholderWorkouts())
    }

    @Test fun testBackfilledDaysBeforeTheStartCountTowardTheStreak() {
        val today = T.today
        val plan = T.plan(start = today)
        plan.streakMode = StreakMode.ANYTHING
        assertEquals(today, plan.historyStart)
        for (offset in 0..3) plan.days.add(DayLog(date = today.minusDays(offset.toLong())).apply { waterOunces = 32 })
        assertEquals(today.minusDays(3), plan.historyStart)
        assertEquals(4, CalorieEngine.streakStats(plan, targets, T.tc).current)
    }

    @Test fun testCheckingOffAScheduledWorkoutMeetsTheGoalAndUnchecks() {
        val today = T.today
        val plan = T.plan(start = today)
        plan.schedule.add(T.entry(today.swiftWeekday, "Leg Day", minutes = 50, hour = 18))
        val day = DayLog(date = today); plan.days.add(day)
        val session = plan.sessions(today, T.zone)[0]
        assertFalse(day.isCheckedOff(session))
        day.setCheckedOff(session, true, T.now)
        assertTrue(day.isCheckedOff(session))
        assertEquals("Leg Day", day.workouts.first().name)
        assertEquals(50, day.workoutMinutes)
        assertTrue(plan.sessions(today, T.zone)[0].completed)
        assertTrue(CalorieEngine.goalProgress(day, plan, targets, T.tc).first { it.goal == DailyGoal.WORKOUT }.met)
        day.setCheckedOff(session, true, T.now)
        assertEquals("checking twice doesn't double-log", 1, day.workouts.size)
        day.setCheckedOff(session, false, T.now)
        assertTrue(day.workouts.isEmpty())
    }

    @Test fun testDefaultIsOneGoal() {
        assertEquals(StreakMode.ONE_GOAL, T.plan().streakMode)
        val old = T.plan(); old.strictStreak = true
        assertEquals(StreakMode.ALL_GOALS, old.streakMode)
    }

    @Test fun testEachModeCountsTheRightDays() {
        val plan = T.plan()
        val waterOnly = DayLog(date = T.today).apply { waterOunces = 120 }
        val notesOnly = DayLog(date = T.today).apply { notes = "rough day" }
        val all = DayLog(date = T.today).apply { caloriesEaten = 1800; proteinGrams = 160; waterOunces = 120 }
        plan.setTracking(DailyGoal.PHOTO, false)
        plan.streakMode = StreakMode.ANYTHING
        assertTrue(CalorieEngine.dayCounts(waterOnly, plan, targets, T.tc))
        assertTrue(CalorieEngine.dayCounts(notesOnly, plan, targets, T.tc))
        plan.streakMode = StreakMode.ONE_GOAL
        assertTrue(CalorieEngine.dayCounts(waterOnly, plan, targets, T.tc))
        assertFalse(CalorieEngine.dayCounts(notesOnly, plan, targets, T.tc))
        plan.streakMode = StreakMode.ALL_GOALS
        assertFalse(CalorieEngine.dayCounts(waterOnly, plan, targets, T.tc))
        assertTrue(CalorieEngine.dayCounts(all, plan, targets, T.tc))
    }

    @Test fun testSupplementsGoalCountsOnlyWhatsDue() {
        val today = T.today
        val plan = T.plan(start = today)
        val day = DayLog(date = today); plan.days.add(day)
        assertNull(CalorieEngine.goalProgress(day, plan, targets, T.tc).firstOrNull { it.goal == DailyGoal.SUPPLEMENTS })
        plan.supplements.add(T.supplement("Creatine")); plan.supplements.add(T.supplement("Vitamin D"))
        val otherDay = today.swiftWeekday % 7 + 1
        plan.supplements.add(T.supplement("Fish oil", SupplementFrequency.WEEKLY, otherDay))
        day.takenSupplements = mutableListOf("Creatine")
        var g = CalorieEngine.goalProgress(day, plan, targets, T.tc).first { it.goal == DailyGoal.SUPPLEMENTS }
        assertEquals("fish oil isn't due today", 0.5, g.progress, 1e-12)
        assertFalse(g.met)
        day.takenSupplements = mutableListOf("Creatine", "Vitamin D")
        g = CalorieEngine.goalProgress(day, plan, targets, T.tc).first { it.goal == DailyGoal.SUPPLEMENTS }
        assertTrue(g.met)
        plan.setTracking(DailyGoal.SUPPLEMENTS, false)
        assertNull(CalorieEngine.goalProgress(day, plan, targets, T.tc).firstOrNull { it.goal == DailyGoal.SUPPLEMENTS })
    }

    private fun names(plan: Plan, d: java.time.LocalDate) = plan.sessions(d, T.zone).map { it.name }

    @Test fun testRestDayIsNeverATrainingSession() {
        val plan = T.plan()
        plan.ensureRestDayPreset(T.now); plan.ensureRestDayPreset(T.now)
        assertEquals(1, plan.presets.count { it.isRestDay })
        plan.schedule.add(T.entry(2, WorkoutPreset.REST_DAY_NAME, minutes = 0))
        assertTrue(names(plan, T.monday).isEmpty())
        assertFalse(plan.isWorkoutScheduled(T.monday, T.zone))
        assertTrue(plan.isRestDay(T.monday, T.zone))
    }

    @Test fun testPushJustTodayMovesItToTomorrowOnly() {
        val plan = T.plan(); val mon = T.monday
        plan.schedule.add(T.entry(2, "Legs")); plan.schedule.add(T.entry(3, "Push"))
        plan.pushBack(mon, ScheduleShift.DAY, T.tc)
        assertTrue(names(plan, mon).isEmpty())
        assertTrue(plan.isRestDay(mon, T.zone))
        assertEquals(setOf("Legs", "Push"), names(plan, mon.plusDays(1)).toSet())
        assertEquals("next week untouched", listOf("Legs"), names(plan, mon.plusDays(7)))
    }

    @Test fun testPushRestOfWeekShiftsEachDay() {
        for (first in listOf(java.time.DayOfWeek.SUNDAY, java.time.DayOfWeek.MONDAY)) {
            val tc = TimeContext.fixed(T.now, T.zone, first)
            val plan = T.plan(); val mon = T.monday
            plan.schedule.add(T.entry(2, "Legs")); plan.schedule.add(T.entry(4, "Pull"))
            plan.pushBack(mon, ScheduleShift.WEEK, tc)
            assertTrue(names(plan, mon).isEmpty())
            assertEquals(listOf("Legs"), names(plan, mon.plusDays(1)))
            assertTrue(names(plan, mon.plusDays(2)).isEmpty())
            assertEquals(listOf("Pull"), names(plan, mon.plusDays(3)))
        }
    }

    @Test fun testPushForeverRotatesTheWeek() {
        val plan = T.plan(); val mon = T.monday
        plan.schedule.add(T.entry(2, "Legs")); plan.schedule.add(T.entry(7, "Long Run"))
        plan.pushBack(mon, ScheduleShift.FOREVER, T.tc)
        assertTrue(names(plan, mon).isEmpty())
        assertEquals(listOf("Legs"), names(plan, mon.plusDays(1)))
        assertEquals("every week from now on", listOf("Legs"), names(plan, mon.plusDays(8)))
        assertEquals("Saturday wraps to Sunday", 1, plan.schedule.first { it.name == "Long Run" }.weekday)
    }

    @Test fun testSkippingTheDay() {
        val plan = T.plan(); val mon = T.monday
        plan.schedule.add(T.entry(2, "Legs"))
        val day = DayLog(date = mon); plan.days.add(day)
        plan.setSkippingDay(mon, true, day, T.zone)
        assertTrue(plan.isSkippingDay(mon, T.zone))
        assertFalse(plan.isWorkoutScheduled(mon, T.zone))
        plan.setSkippingDay(mon, false, day, T.zone)
        assertTrue(plan.isWorkoutScheduled(mon, T.zone))
    }
}

/** Port of 75Tests/WorkoutScheduleTests.swift. */
class WorkoutScheduleTests {
    private fun plan() = T.plan(startingWeight = 170.0, goalWeight = 170.0, pace = 0.0, protein = 170)
    private fun friday() = generateSequence(T.today) { it.plusDays(1) }.first { it.swiftWeekday == 6 }

    @Test fun testFindsEverySlotAWorkoutPutOnTheWeek() {
        val p = plan()
        p.schedule.add(T.entry(6, "Pickleball", 60)); p.schedule.add(T.entry(7, "Pickleball", 90)); p.schedule.add(T.entry(2, "Upper Body"))
        assertEquals(2, p.scheduleEntries("Pickleball").size)
        assertEquals(setOf(6, 7), p.scheduleEntries("Pickleball").map { it.weekday }.toSet())
    }
    @Test fun testNameMatchIgnoresCaseAndStraySpace() {
        val p = plan(); p.schedule.add(T.entry(6, "Pickleball"))
        assertEquals(1, p.scheduleEntries("  pickleball ").size)
    }
    @Test fun testAnEmptyNameMatchesNothing() {
        val p = plan(); p.schedule.add(T.entry(6, ""))
        assertTrue(p.scheduleEntries("").isEmpty()); assertTrue(p.scheduleEntries("   ").isEmpty())
    }
    @Test fun testRemovedSlotsStopShowingUpOnTheirWeekday() {
        val p = plan()
        p.schedule.add(T.entry(6, "Pickleball", 60)); p.schedule.add(T.entry(7, "Pickleball", 90))
        val fri = friday()
        assertFalse(p.scheduledWorkouts(fri).isEmpty())
        p.removeScheduleEntries(p.scheduleEntries("Pickleball"))
        assertTrue(p.schedule.isEmpty()); assertTrue(p.scheduledWorkouts(fri).isEmpty())
        assertTrue(p.allSessions(fri, T.zone).isEmpty()); assertFalse(p.isWorkoutScheduled(fri, T.zone))
    }
    @Test fun testRemovalLeavesTheOtherDaysAlone() {
        val p = plan(); p.schedule.add(T.entry(6, "Pickleball")); p.schedule.add(T.entry(2, "Upper Body"))
        p.removeScheduleEntries(p.scheduleEntries("Pickleball"))
        assertEquals(listOf("Upper Body"), p.schedule.map { it.name })
    }
    @Test fun testRemovingNothingIsHarmless() {
        val p = plan(); p.schedule.add(T.entry(2, "Upper Body"))
        p.removeScheduleEntries(emptyList()); p.removeScheduleEntries(p.scheduleEntries("Pickleball"))
        assertEquals(1, p.schedule.size)
    }
    @Test fun testRenamingAWorkoutCarriesToItsSlots() {
        val p = plan()
        p.schedule.add(T.entry(6, "Pickleball")); p.schedule.add(T.entry(7, "Pickleball")); p.schedule.add(T.entry(2, "Upper Body"))
        p.renameScheduleEntries("Pickleball", "Padel")
        assertTrue(p.scheduleEntries("Pickleball").isEmpty())
        assertEquals(2, p.scheduleEntries("Padel").size); assertEquals(1, p.scheduleEntries("Upper Body").size)
    }
    @Test fun testRenamingToNothingIsIgnored() {
        val p = plan(); p.schedule.add(T.entry(6, "Pickleball"))
        p.renameScheduleEntries("Pickleball", "   ")
        assertEquals(listOf("Pickleball"), p.schedule.map { it.name })
    }
    @Test fun testRenamingToTheSameNameIsANoOp() {
        val p = plan(); p.schedule.add(T.entry(6, "Pickleball"))
        p.renameScheduleEntries("Pickleball", "Pickleball")
        assertEquals(listOf("Pickleball"), p.schedule.map { it.name })
    }
}

/** Swift numeric/date translation hazards (spec §4.3, §10.1). */
class TranslationHazardTests {
    @Test fun swiftRoundingIsHalfAwayFromZero() {
        assertEquals(3, 2.5.roundToIntSwift()); assertEquals(-3, (-2.5).roundToIntSwift())
        assertEquals(1, 0.5.roundToIntSwift()); assertEquals(0, 0.49999999999999994.roundToIntSwift())
        assertEquals(2, 1.5.roundToIntSwift()); assertEquals(-2, (-1.5).roundToIntSwift())
        assertEquals(2, 2.4999.roundToIntSwift())
        assertEquals(-1, (-1.9).truncToInt())
    }
    @Test fun swiftReferenceEpochConverts() {
        assertEquals(java.time.Instant.parse("2001-01-01T00:00:00Z"), swiftReferenceSecondsToInstant(0.0))
        // 2026-11-28T00:00:00Z = 1795824000 unix
        val i = swiftReferenceSecondsToInstant(1795824000.0 - 978307200.0 + 0.25)
        assertEquals(java.time.Instant.parse("2026-11-28T00:00:00.250Z"), i)
        assertEquals(1795824000.0 - 978307200.0 + 0.25, i.toSwiftReferenceSeconds(), 1e-6)
    }
    @Test fun weekdayConversion() {
        assertEquals(1, java.time.LocalDate.of(2026, 11, 29).swiftWeekday) // Sunday
        assertEquals(2, java.time.LocalDate.of(2026, 11, 30).swiftWeekday) // Monday
        assertEquals(7, java.time.LocalDate.of(2026, 11, 28).swiftWeekday) // Saturday
        assertEquals(java.time.DayOfWeek.SUNDAY, swiftWeekdayToDayOfWeek(1))
        assertEquals(java.time.DayOfWeek.SATURDAY, swiftWeekdayToDayOfWeek(7))
    }
    @Test fun dstDayArithmeticUsesCalendarDays() {
        val z = java.time.ZoneId.of("America/Chicago")
        val tc = TimeContext.fixed(java.time.Instant.parse("2026-03-08T05:30:00Z"), z) // 23:30 Mar 7 local
        assertEquals(java.time.LocalDate.of(2026, 3, 7), tc.today())
        assertEquals(1, java.time.LocalDate.of(2026, 3, 7).daysTo(java.time.LocalDate.of(2026, 3, 8)))
        // A breakfast set on the spring-forward day lands at 07:30 local, not shifted.
        assertEquals(7 * 60 + 30, tc.minutesOfDay(tc.at(java.time.LocalDate.of(2026, 3, 8), 7 * 60 + 30)))
    }
}
