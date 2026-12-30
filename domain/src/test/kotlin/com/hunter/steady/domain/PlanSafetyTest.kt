package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** Ports of ModeSwitchTests, PlanEditsTests and WorkoutTextTests. */
class ModeSwitchTest {
    private fun day(n: Int): LocalDate = T.today.plusDays(n.toLong())
    private fun setup(mode: AppMode = AppMode.WEIGHT_LOSS, pace: Double = 1.5) =
        T.plan(start = day(-20), startingWeight = 216.0, goalWeight = 190.0, pace = pace) to
            UserProfile(createdAt = T.now, birthDate = T.today.minusYears(28), heightInches = 70.0, sex = BiologicalSex.MALE, activityLevel = ActivityLevel.MODERATE, mode = mode)
    private fun run(p: Plan, on: LocalDate, minutes: Int = 60) =
        p.plannedWorkouts.add(PlannedWorkout(date = on, name = "Run", minutes = minutes, category = WorkoutCategory.CARDIO, intensity = WorkoutIntensity.HARD, createdAt = T.now))
    private fun calories(p: Plan, pr: UserProfile, d: LocalDate) = CalorieEngine.targets(pr, p, d, T.tc).calories
    private fun near(expected: Int, got: Int, by: Int) = assertTrue("$got isn't within $by of $expected", kotlin.math.abs(expected - got) <= by)
    private fun workout(name: String, minutes: Int) = WorkoutLog(name = name, minutes = minutes, category = WorkoutCategory.CARDIO, createdAt = T.now)

    @Test fun exerciseIsCountedOnce() {
        val (p, pr) = setup(AppMode.GENERAL_HEALTH, 0.0)
        val rest = calories(p, pr, day(1)); run(p, day(1)); val trained = calories(p, pr, day(1))
        near(2543, rest, 25)
        assertEquals(CalorieEngine.trainingBurn(p, day(1), T.tc), trained - rest)
        assertTrue("it used to pass 4,000", trained < 3600)
    }
    @Test fun everyModeAgreesOnMaintenance() {
        val (p, pr) = setup(AppMode.GENERAL_HEALTH, 0.0); run(p, day(1)); val health = calories(p, pr, day(1))
        p.switchMode(pr, AppMode.ATHLETE, T.tc); near(health, calories(p, pr, day(1)), (health * 0.03).toInt())
        p.switchMode(pr, AppMode.WEIGHT_LOSS, T.tc); near(500, health - calories(p, pr, day(1)), 1)
    }
    @Test fun withoutTrainingFuelTheBaseHasExerciseInIt() {
        val (p, pr) = setup(AppMode.GENERAL_HEALTH, 0.0); p.fuelTrainingDays = false
        val rest = calories(p, pr, day(1)); near(3032, rest, 30); run(p, day(1)); assertEquals(rest, calories(p, pr, day(1)))
    }
    @Test fun anUnplannedWorkoutCounts() {
        val (p, pr) = setup(); val before = calories(p, pr, T.today)
        p.ensureDay(T.today).workouts.add(workout("Ride", 45)); assertTrue(calories(p, pr, T.today) > before + 250)
    }
    @Test fun thereAndBackIsWhereYouStarted() {
        for (start in AppMode.entries) for (via in AppMode.entries.filter { it != start }) {
            val (p, pr) = setup(start); p.eatAtMaintenance = false; p.calorieBudgetOverride = 2222
            val before = calories(p, pr, day(2))
            p.switchMode(pr, via, T.tc); assertNull(p.calorieBudgetOverride); p.paceLbsPerWeek = 0.5
            p.switchMode(pr, start, T.tc)
            assertEquals("$start via $via", 1.5, p.paceLbsPerWeek, 0.0); assertEquals(2222, p.calorieBudgetOverride); assertFalse(p.eatAtMaintenance)
            assertEquals(before, calories(p, pr, day(2)))
        }
    }
    @Test fun anAthleteNeverInheritsADeficit() {
        val (p, pr) = setup(); p.switchMode(pr, AppMode.ATHLETE, T.tc); assertTrue(p.eatAtMaintenance); assertEquals(0.0, p.paceLbsPerWeek, 0.0)
        val (o, h) = setup(AppMode.GENERAL_HEALTH, 0.0); o.switchMode(h, AppMode.WEIGHT_LOSS, T.tc); assertEquals(1.0, o.paceLbsPerWeek, 0.0)
    }
    @Test fun aSwitchLeavesFinishedDaysAlone() {
        val (p, pr) = setup()
        for (n in -10..0) p.ensureDay(day(n)).let { it.waterOunces = 96; it.foods.add(FoodLog(name = "Food", calories = 1700, proteinGrams = 150, source = "custom", meal = Meal.LUNCH, createdAt = T.now)) }
        val before = TargetBook(pr, p, T.tc).targets(day(-3)); val streak = CalorieEngine.streakStats(p, TargetBook(pr, p, T.tc), T.tc).current
        for (m in listOf(AppMode.ATHLETE, AppMode.GENERAL_HEALTH, AppMode.ATHLETE)) {
            p.switchMode(pr, m, T.tc); p.proteinTargetGrams = 300
            assertEquals(before, TargetBook(pr, p, T.tc).targets(day(-3)))
        }
        assertEquals(streak, CalorieEngine.streakStats(p, TargetBook(pr, p, T.tc), T.tc).current)
        assertNull("today isn't finished", p.dayLog(T.today)!!.targetsData)
    }
    @Test fun aWorkoutLoggedLateStillMovesItsDay() {
        val (p, pr) = setup(); val log = p.ensureDay(day(-1)); log.waterOunces = 20
        assertEquals(1, p.keepPastTargets(pr, T.tc)); assertEquals(0, p.keepPastTargets(pr, T.tc))
        val kept = calories(p, pr, day(-1)); log.workouts.add(workout("Run", 30)); val now = calories(p, pr, day(-1))
        assertTrue(now > kept + 150)
        p.ensureDay(T.today).weight = 180.0; assertEquals("a lighter body later doesn't rewrite it", now, calories(p, pr, day(-1)))
    }
    /** The days before this version were scored on the old budget. */
    @Test fun theFirstOpenKeepsTheOldBudgetForOldDays() {
        val (p, pr) = setup(AppMode.GENERAL_HEALTH, 0.0); p.targetsMethod = TargetHistory.OLD
        p.ensureDay(day(-1)).waterOunces = 20; run(p, day(-1))
        assertTrue(TargetHistory.isBehind(p, T.tc)); TargetHistory.update(p, pr, T.tc)
        assertTrue(calories(p, pr, day(-1)) > 3950); assertEquals(TargetHistory.EXPLAIN, p.targetsMethod); assertFalse(TargetHistory.isBehind(p, T.tc))
        p.ensureDay(day(-2)).waterOunces = 20; TargetHistory.update(p, pr, T.tc); assertTrue(calories(p, pr, day(-2)) < 2600)
    }
}

class PlanEditsTest {
    private fun day(n: Int): LocalDate = T.today.plusDays(n.toLong())
    private val plan = T.plan(start = day(-40))
    private fun event(id: String, name: String, n: Int, hour: Int = 6, minutes: Int? = 60, notes: String? = null): ICSEvent {
        val start = T.tc.at(day(n), hour * 60); return ICSEvent(id, name, notes, start, minutes?.let { start.plusSeconds(it * 60L) }, false)
    }
    private fun sync(vararg e: ICSEvent, source: String = "trainingpeaks") = TrainingPeaksSync.apply(e.toList(), plan, T.tc, source)
    private fun names(n: Int) = plan.sessions(day(n), T.zone).map { it.name }.sorted()
    private fun session(n: Int) = plan.sessions(day(n), T.zone).first()
    private fun move(a: Int, b: Int) = plan.move(session(a), day(a), day(b), T.tc)
    private fun edit(n: Int, change: (WorkoutFacts) -> WorkoutFacts) {
        val f = plan.stored(session(n), day(n), T.tc)!!.facts.copy(lengthUnknown = false); assertTrue(plan.edit(session(n), day(n), change(f), T.tc))
    }

    @Test fun aMoveSurvivesASync() {
        sync(event("a", "Tempo Run", 1), event("b", "Bike", 5)); assertTrue(move(1, 3))
        assertTrue("nothing new to say", sync(event("a", "Tempo Run", 1), event("b", "Bike", 5)).isEmpty)
        assertEquals(emptyList<String>(), names(1)); assertEquals(listOf("Tempo Run"), names(3)); assertNull(session(3).calendarHas)
        sync(event("a", "Threshold Run", 1, minutes = 75), event("b", "Bike", 5))
        assertEquals(listOf("Threshold Run"), names(3)); assertEquals(75, session(3).minutes); assertEquals(emptyList<String>(), names(1))
    }
    @Test fun theCalendarMovesItToo() {
        sync(event("a", "Tempo Run", 1)); move(1, 3); sync(event("a", "Tempo Run", 4, hour = 9))
        assertEquals(emptyList<String>(), names(4)); assertEquals(day(4), session(3).calendarHas)
        assertEquals(day(4), plan.useCalendarVersion(session(3), day(3), T.tc))
        assertEquals(emptyList<String>(), names(3)); assertEquals(listOf("Tempo Run"), names(4)); assertFalse(session(4).isEdited); assertEquals(9, session(4).hour)
        sync(event("a", "Tempo Run", 5)); assertEquals(listOf("Tempo Run"), names(5))
    }
    @Test fun theCalendarCatchesUpWithYou() {
        sync(event("a", "Tempo Run", 1)); move(1, 3); sync(event("a", "Tempo Run", 3)); assertFalse(session(3).isEdited)
        sync(event("a", "Tempo Run", 4)); assertEquals(listOf("Tempo Run"), names(4))
    }
    @Test fun onlyWhatYouChangedIsYours() {
        sync(event("a", "Run", 1, notes = "TSS: 50")); assertEquals(50.0, session(1).tss!!, 0.0)
        edit(1) { it.copy(minutes = 30) }; assertNull("the score was for the full hour", session(1).tss)
        sync(event("a", "Hill Run", 1, hour = 8, minutes = 70, notes = "TSS: 60"))
        assertEquals(30, session(1).minutes); assertEquals("Hill Run", session(1).name); assertEquals(8, session(1).hour); assertNull(session(1).tss)
        edit(1) { it.copy(minutes = 70) }; assertFalse("back to what the calendar says", session(1).isEdited); assertEquals(60.0, session(1).tss!!, 0.0)
    }
    @Test fun settingAnUnknownLength() {
        sync(event("a", "Run", 1, minutes = null)); assertTrue(session(1).lengthUnknown); assertTrue(session(1).subtitle("6 AM").startsWith("Length not given"))
        move(1, 2); assertTrue("moving it answers nothing", session(2).lengthUnknown)
        edit(2) { it.copy(minutes = 60) }; assertFalse("sixty was right", session(2).lengthUnknown)
        sync(event("a", "Run", 1, minutes = null)); assertFalse(session(2).lengthUnknown)
    }
    @Test fun deletedThereGoesHere() {
        sync(event("a", "Run", 1), event("b", "Bike", 2)); move(1, 4)
        assertEquals(1, sync(event("b", "Bike", 2)).removed); assertEquals(emptyList<String>(), names(4))
    }
    /** Its own day has scrolled off the feed. That isn't a deletion. */
    @Test fun movedOutOfThePastStays() {
        sync(event("a", "Run", -1), event("b", "Bike", 2)); move(-1, 1); sync(event("b", "Bike", 2)); assertEquals(listOf("Run"), names(1))
    }
    @Test fun twoCalendarsWithTheSameWorkout() {
        val club = "calendar:Club"
        sync(event("a", "Tempo Run", 1)); sync(event("z", "Tempo Run", 1, hour = 7), source = club); assertEquals(listOf("Tempo Run"), names(1))
        move(1, 3); assertEquals("the other one came along", emptyList<String>(), names(1)); assertEquals(listOf("Tempo Run"), names(3))
        sync(event("a", "Tempo Run", 1)); sync(event("z", "Tempo Run", 1, hour = 7), source = club)
        assertEquals(emptyList<String>(), names(1)); assertEquals(listOf("Tempo Run"), names(3))
        edit(3) { it.copy(name = "Easy Jog", minutes = 25) }; assertEquals(listOf("Easy Jog"), names(3))
        // A third, connected after the move.
        sync(event("y", "Tempo Run", 1), source = "calendar:New"); assertEquals(emptyList<String>(), names(1)); assertEquals(listOf("Easy Jog"), names(3))
        plan.useCalendarVersion(session(3), day(3), T.tc); assertEquals(listOf("Tempo Run"), names(1)); assertEquals(emptyList<String>(), names(3))
    }
    @Test fun theWeeklyScheduleDoesntFillTheGap() {
        plan.schedule.add(T.entry(day(1).swiftWeekday, "Gym")); plan.schedule.add(T.entry(day(3).swiftWeekday, "Swim"))
        sync(event("a", "Run", 1)); assertEquals(listOf("Run"), names(1)); move(1, 3)
        repeat(2) { assertEquals(emptyList<String>(), names(1)); assertEquals(listOf("Run", "Swim"), names(3)); sync(event("a", "Run", 1)) }
    }
    @Test fun pushingBackSurvivesASync() {
        sync(event("a", "Run", 0, hour = 23), event("b", "Bike", 9)); plan.pushBack(day(0), ScheduleShift.DAY, T.tc)
        repeat(2) { assertEquals(emptyList<String>(), names(0)); assertEquals(listOf("Run"), names(1)); sync(event("a", "Run", 0, hour = 23), event("b", "Bike", 9)) }
    }
    @Test fun editingAWeeklyWorkoutChangesOneDay() {
        plan.schedule.add(T.entry(day(1).swiftWeekday, "Gym"))
        assertTrue(plan.edit(session(1), day(1), WorkoutFacts(day(1), "Gym", 20, 18, 0, WorkoutCategory.STRENGTH, WorkoutIntensity.EASY), T.tc))
        assertEquals(20, session(1).minutes); assertEquals(18, session(1).hour); assertEquals(45, session(8).minutes)
        assertFalse(plan.canEdit(session(1).asCompleted))
    }
    @Test fun undoPutsEverythingBack() {
        sync(event("a", "Run", 1)); plan.ensureDay(day(1)).setMovedTime(DayLog.moveKey("a"), 600)
        val undo = TrainingRestore(plan, listOf(day(1), day(3))); move(1, 3); assertEquals("the time it was dragged to goes with it", 10, session(3).hour)
        undo.restore(plan); assertEquals(10, session(1).hour); assertFalse(session(1).isEdited); assertEquals(emptyList<String>(), names(3))
        assertEquals("a", plan.plannedWorkouts(day(1)).first().externalID)
    }
}

class WorkoutTextTest {
    @Test fun runWalk() {
        for (t in listOf("3 min run / 1.5 min walk for 30 min", "Run 3 min, walk 1.5 min. Total: 30 min", "3:00 run, 1:30 walk, 30 minutes total",
            "Run 3:00 / walk 1:30 for 30 minutes", "3m jog 90s walk for 30min")) {
            assertEquals(t, WorkoutText.RunWalk(3.0, 1.5, 30.0), WorkoutText.runWalk(t)); assertEquals(t, 30, WorkoutText.minutes(t))
        }
        assertEquals(31.5, WorkoutText.runWalk("7 x 3 min run, 1.5 min walk")!!.total!!, 0.0); assertEquals(27.0, WorkoutText.runWalk("3 min run / 1.5 min walk x 6")!!.total!!, 0.0)
        assertNull("a round isn't the workout", WorkoutText.runWalk("3 min run / 1.5 min walk")!!.total)
        assertNull(WorkoutText.runWalk("Walk the dog, then run 5 miles")); assertNull(WorkoutText.runWalk("Easy 45 min run"))
    }
    @Test fun steps() {
        assertEquals(37, WorkoutText.minutes("Warmup\n- 5m easy\n\nMain set 6x\n- 3m Run\n- 1m30 Walk\n\nCooldown\n- 5m"))
        assertEquals(32, WorkoutText.minutes("7x\n- 3m Z2 HR\n- 90s Z1 HR")); assertEquals(70, WorkoutText.minutes("- 1h 60%\n- 10m 50%"))
        for (t in listOf("- 10m easy\n- 2km hard\n- 10m easy", "- 3x10 squats\n- 3x10 bench", "- 400mtr\n- 100m strides", "Keep it steady.")) assertNull(t, WorkoutText.minutes(t))
    }
    private fun read(title: String, notes: String?, minutes: Int?): TrainingPeaksSync.ParsedWorkout {
        val start = T.tc.at(T.today, 420); return TrainingPeaksSync.interpret(ICSEvent("a", title, notes, start, minutes?.let { start.plusSeconds(it * 60L) }, false), T.zone)!!
    }
    @Test fun aCalendarsHourSlotIsntTheWorkout() {
        val w = read("Run/Walk Intervals", "3 min run / 1.5 min walk for 30 min", 60)
        assertEquals(30, w.minutes); assertNotEquals(WorkoutIntensity.HARD, w.intensity); assertFalse(w.lengthUnknown)
        assertEquals(40, read("3 min run / 1.5 min walk", null, 40).minutes); assertEquals(45, read("Easy Run", "Nice and slow", 45).minutes)
        assertTrue(read("Easy Run", null, null).lengthUnknown)
    }
    @Test fun runWalkBurnsLessThanARun() {
        fun burn(name: String) = FuelingEngine.plan(TrainingSession("x", name, 30, 7, 0, WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE), 216.0).burnCalories
        val mix = burn("3 min run / 1.5 min walk"); assertTrue("$mix", mix in 270..300); assertTrue(mix < burn("Run"))
    }
}
