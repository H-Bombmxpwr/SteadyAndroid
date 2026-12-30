package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** Port of RaceTests. Every distance, with little time, the usual time, and plenty. */
class RaceEngineTest {
    private fun goal(d: RaceDistance, weeks: Int, weekly: Double = 12.0, longest: Double = 5.0, days: Int = 4, seconds: Int? = null) =
        RaceGoal(d, T.today.plusDays(weeks * 7L - 1), 480, seconds, days, weeklyMiles = weekly, longestMiles = longest, start = T.today)

    private fun everyGoal(body: (RaceGoal, String) -> Unit) {
        for (d in RaceDistance.entries) for (w in listOf(1, 2, 3, 5, d.usualWeeks, 30, 52)) for ((a, b) in listOf(0.0 to 0.0, 6.0 to 2.0, 15.0 to 6.0, 60.0 to 18.0))
            for (n in 3..6) for (s in listOf(null, (d.miles * 480).toInt())) body(goal(d, w, a, b, n, s), "$d $w wk, $a/$b mi, $n days, ${s ?: "finish"}")
    }

    @Test fun everyPlanIsSafeAndEndsOnTheRace() = everyGoal { g, name ->
        val weeks = RaceEngine.weeks(g)
        assertEquals(name, g.day, weeks.last().end); assertEquals(name, RacePhase.TAPER, weeks.last().phase)
        assertEquals(name, listOf(g.day), weeks.flatMap { it.runs }.filter { it.kind == RaceRun.Kind.RACE }.map { it.date })
        var biggest = 0.0; var longest = maxOf(g.longestMiles, 1.5)
        weeks.forEachIndexed { i, week ->
            assertEquals(name, 6, week.start.daysTo(week.end)); if (i > 0) assertEquals(name, 1, weeks[i - 1].end.daysTo(week.start))
            if (i > 0 && biggest > 0) assertTrue("$name, week $i: too big a step", week.miles <= maxOf(biggest * 1.3, biggest + 3))
            biggest = maxOf(biggest, week.miles)
            assertEquals("$name: two runs in a day", week.runs.size, week.runs.map { it.date }.toSet().size); assertTrue(name, week.runs.size <= g.daysPerWeek + 1)
            for (r in week.runs.filter { it.kind != RaceRun.Kind.RACE }) {
                assertTrue(name, r.date in week && r.date >= g.start && r.date < g.day)
                assertTrue(name, r.minutes <= if (g.longestMiles >= 18) 200 else g.distance.longRunMinutes.toInt() + 5); assertTrue(r.name, Sport.RUN in Sport.named(r.name))
            }
            week.runs.firstOrNull { it.kind == RaceRun.Kind.LONG }?.let { assertTrue("$name, week $i: long run jumps", it.miles <= maxOf(longest * 1.1, longest + 0.5) + 0.11); longest = maxOf(longest, it.miles) }
            week.runs.filter { it.isHard || it.kind == RaceRun.Kind.LONG }.map { it.date }.sorted().zipWithNext { a, b -> assertTrue("$name: hard days back to back", a.daysTo(b) >= 2) }
        }
        assertTrue("$name: race week", weeks.last().runs.filter { it.kind != RaceRun.Kind.RACE }.all { it.date.daysTo(g.day) >= 3 && it.minutes <= 45 })
    }
    @Test fun phasesComeInOrderWithEasierWeeks() { for (d in RaceDistance.entries) {
        val weeks = RaceEngine.weeks(goal(d, d.usualWeeks, 20.0, 8.0)); assertEquals(d.usualWeeks, weeks.size)
        val at = weeks.map { it.phase.ordinal }; assertEquals(at.sorted(), at); assertEquals("$d skips a phase", 4, at.toSet().size)
        assertTrue(weeks.any { it.isEasier }); assertFalse(weeks.last { it.phase == RacePhase.PEAK }.isEasier)
    } }
    @Test fun theTaper() { for (d in RaceDistance.entries) {
        val loads = RaceEngine.loads(goal(d, 20, 30.0, 12.0), 20); val (taper, before) = loads.partition { it.phase == RacePhase.TAPER }
        assertEquals(d.taperWeeks, taper.size); val cut = 1 - taper.takeLast(2).map { it.miles }.average() / before.maxOf { it.miles }; assertTrue("$d: $cut", cut in 0.41..0.6)
    } }
    @Test fun newRunnersWalkAndTheTextSaysHowMuch() {
        val runs = RaceEngine.weeks(goal(RaceDistance.FIVE_K, 8, 0.0, 0.0)).flatMap { it.runs }
        for (r in runs.filter { "Walk" in it.name }) {
            val mix = WorkoutText.runWalk(r.name + "\n" + r.details)!!; assertTrue(r.details, r.details.startsWith("${mix.run.toInt()} min run / ${mix.walk.toInt()} min walk")); assertEquals(r.minutes.toDouble(), mix.total!!, 0.0)
        }
        assertTrue(runs.first().details.startsWith("1 min run / 2 min walk")); assertTrue(runs.any { it.name == "Easy Run" })
        assertFalse(RaceEngine.weeks(goal(RaceDistance.HALF, 14, 20.0, 8.0)).flatMap { it.runs }.any { it.details.contains("walk", true) })
    }
    /** Written as steps, so a calendar and a watch get them right. */
    @Test fun hardRunsAddUp() = everyGoal { g, name -> for (r in RaceEngine.weeks(g).flatMap { it.runs }.filter { it.details.startsWith("- ") }) assertEquals("$name: ${r.details}", r.minutes, WorkoutText.minutes(r.details)) }
    @Test fun isThereTime() {
        fun check(d: RaceDistance, w: Int, a: Double, b: Double) = RaceEngine.check(goal(d, w, a, b), T.today)
        val m = check(RaceDistance.MARATHON, 6, 0.0, 0.0); assertEquals(RaceEngine.Fit.TOO_SOON, m.fit); assertTrue(m.from!! > T.today.plusDays(175)); assertNull(m.instead)
        assertEquals(RaceDistance.FIVE_K, check(RaceDistance.MARATHON, 9, 0.0, 0.0).instead); assertEquals(RaceDistance.HALF, check(RaceDistance.MARATHON, 8, 20.0, 7.0).instead)
        for (d in RaceDistance.entries) {
            for ((w, a, b) in listOf(Triple(d.weeksFromScratch, 0.0, 0.0), Triple(d.usualWeeks, 20.0, 7.0), Triple(1, 50.0, 18.0))) assertEquals("$d $w", RaceEngine.Fit.READY, check(d, w, a, b).fit)
            val late = check(d, 2, 0.0, 0.0); assertEquals(RaceEngine.Fit.TOO_SOON, late.fit)
            assertEquals("the day it offers is one that works", RaceEngine.Fit.READY, RaceEngine.check(goal(d, 2, 0.0, 0.0).copy(day = late.from!!), T.today).fit)
        }
    }
    @Test fun farOffTodayAndYesterday() {
        val far = RaceEngine.weeks(goal(RaceDistance.FIVE_K, 52, 20.0, 8.0)); assertEquals(8, far.size); assertTrue(far[0].start > T.today)
        assertEquals(1, RaceEngine.weeks(goal(RaceDistance.HALF, 1)).size); val g = goal(RaceDistance.HALF, 1)
        assertEquals(listOf(RaceRun.Kind.RACE), RaceEngine.weeks(g.copy(day = T.today)).flatMap { it.runs }.map { it.kind }); assertTrue(RaceEngine.weeks(g.copy(day = T.today.minusDays(1))).isEmpty())
    }
    @Test fun food() {
        val half = goal(RaceDistance.HALF, 10); val weeks = RaceEngine.weeks(half)
        fun needs(left: Long) = RaceFood.needs(half, weeks, half.day.minusDays(left))
        assertNull(needs(60)); assertEquals(RaceNeeds(true), needs(20)); assertNull(needs(3)?.carbsPerKg); assertEquals(10.0, needs(2)?.carbsPerKg); assertEquals(7.0, needs(0)?.carbsPerKg); assertNull(needs(-1))
        assertFalse(RaceFood.loads(goal(RaceDistance.FIVE_K, 8))); assertFalse(RaceFood.loads(goal(RaceDistance.HALF, 8, seconds = 85 * 60)))
        for (m in listOf(80, 127, 149, 151, 300)) { val f = FuelingEngine.plan(WorkoutCategory.CARDIO, WorkoutIntensity.HARD, m, 154.0).carbsPerHour; assertTrue("$m min: $f", f in RaceFood.perHour(m.toDouble())!!) }
        assertTrue(RaceFood.plan(half, 154.3)[0].text.startsWith("700–840 g"))
    }
}

/** The race on a real plan: writing runs, and never touching anyone else's. */
class RacePlanTest {
    private fun day(n: Int): LocalDate = T.today.plusDays(n.toLong())
    private val plan = T.plan(start = day(-40), startingWeight = 154.0, goalWeight = 150.0, pace = 0.0, protein = 120).also { it.eatAtMaintenance = true }
    private val profile = UserProfile(createdAt = T.now, birthDate = T.today.minusYears(30), heightInches = 68.0, sex = BiologicalSex.FEMALE, activityLevel = ActivityLevel.MODERATE, mode = AppMode.ATHLETE)
    /** The race is on the long run's weekday, [weeks] from today. */
    private fun goal(d: RaceDistance = RaceDistance.HALF, weeks: Int = 12) = RaceGoal(d, day(weeks * 7), 540, longRunDay = T.today.swiftWeekday, weeklyMiles = 15.0, longestMiles = 6.0, start = T.today)
    private val runs get() = plan.plannedWorkouts.filter { it.isFromRace }.sortedBy { it.date }
    private fun gym(n: Int, name: String = "Gym", category: WorkoutCategory = WorkoutCategory.STRENGTH, hour: Int = 17) =
        plan.schedule.add(WorkoutScheduleEntry(weekday = day(n).swiftWeekday, name = name, minutes = 45, hour = hour, category = category))
    private fun names(n: Int) = plan.sessions(day(n), T.zone).map { it.name }
    private fun gymDays(range: IntRange) = range.filter { "Gym" in names(it) }
    private fun log(n: Int, name: String, minutes: Int, miles: Double?) = plan.ensureDay(day(n)).workouts.add(WorkoutLog(name = name, minutes = minutes, category = WorkoutCategory.CARDIO, createdAt = T.now, recordedMiles = miles))
    private fun planned(n: Int, name: String, source: String = "manual", id: String? = null, minutes: Int = 60, miles: Double? = null) =
        PlannedWorkout(date = day(n), name = name, minutes = minutes, source = source, externalID = id, distanceMiles = miles, createdAt = T.now).also { plan.plannedWorkouts.add(it) }

    @Test fun runsAreWrittenAndAreNotImports() {
        assertTrue(plan.setRace(goal(), T.tc) > 40); val s = TrainingSession.of(runs[0])
        assertFalse(runs[0].isImported); assertEquals(TrainingSession.Origin.PLANNED, s.origin); assertNull(s.sourceName); assertTrue(plan.canMove(s))
        plan.buildImportedWorkouts(T.today, T.now, null); assertTrue(plan.presets.isEmpty()); plan.disconnectCalendar("trainingpeaks", T.today); assertFalse(runs.isEmpty())
        val race = plan.sessions(goal().day, T.zone); assertEquals(listOf("Race Day: Half marathon"), race.map { it.name }); assertEquals(9, race[0].hour)
    }
    @Test fun liftingStaysAndKeepsOffTheEveOfALongRun() {
        gym(6); gym(3); gym(3, "Morning Run", WorkoutCategory.CARDIO, 7); plan.setRace(goal(), T.tc)
        for (w in 1..10) {
            val g = gymDays(w * 7..w * 7 + 6); assertEquals("week $w lost a lift: $g", 2, g.size); assertFalse("lifting the day before the long run", w * 7 + 6 in g)
            assertEquals("one run, not two", 1, names(w * 7 + 3).count { Sport.RUN in Sport.named(it) })
        }
        plan.endRace(false, T.tc); assertEquals(0, plan.plannedWorkouts.size); assertEquals(listOf("Gym"), names(13))
    }
    @Test fun rebuildingLeavesEverythingElseAlone() {
        val theirs = listOf(planned(5, "Coach Run", "trainingpeaks", "tp"), planned(10, "Swim"), planned(14, WorkoutPreset.REST_DAY_NAME, minutes = 0))
        plan.setRace(goal(), T.tc); for (busy in listOf(5, 14)) assertFalse(plan.plannedWorkouts(day(busy)).any { it.isFromRace })
        val mine = runs.filter { it.date > day(14) }
        mine[0].minutes += 10; plan.move(TrainingSession.of(mine[1]), mine[1].date, mine[1].date.plusDays(1), T.tc); mine[2].completedAt = T.now
        plan.ensureDay(mine[3].date).setWorkoutSkipped(mine[3].externalID!!, true)
        plan.ensureDay(mine[4].date).workouts.add(WorkoutLog(name = mine[4].name, minutes = 40, category = WorkoutCategory.CARDIO, createdAt = T.now, scheduledKey = mine[4].externalID))
        val kept = mine.take(5).map { it.fingerprint } + theirs.map { it.fingerprint }
        repeat(2) { plan.rebuildRace(T.tc) }
        for (p in kept) assertEquals(p, 1, plan.plannedWorkouts.count { it.fingerprint == p })
        for (d in runs.map { it.date }.toSet()) assertEquals("two on $d", 1, plan.plannedWorkouts(d).count { it.isFromRace })
        val ids = plan.plannedWorkouts.mapNotNull { it.externalID }; assertEquals("the database keeps one session per id", ids.size, ids.toSet().size)
        plan.endRace(false, T.tc); val left = plan.plannedWorkouts.map { it.fingerprint }; for (p in kept) assertTrue(p, p in left)
    }
    @Test fun settingItTwiceIsTheSameAsOnce() {
        gym(6)
        fun contents() = plan.plannedWorkouts.map { "${it.source} ${it.externalID} ${it.fingerprint}" }.sorted()
        plan.setRace(goal(), T.tc); val once = contents(); plan.setRace(goal(), T.tc); assertEquals(once, contents())
    }
    /** The day-before lift went a day earlier, where the run was edited, so that day stays. The old day mustn't come back as well. */
    @Test fun aMovedLiftIsNotDoubledByARebuild() {
        gym(6); plan.setRace(goal(), T.tc); assertEquals(listOf(19), gymDays(14..20)); plan.plannedWorkouts(day(19)).first { it.isFromRace }.minutes += 5
        repeat(3) { plan.rebuildRace(T.tc) }; assertEquals(listOf(19), gymDays(14..20)); assertEquals(1, names(19).count { it == "Gym" }); assertEquals(listOf(26), gymDays(21..27))
    }
    @Test fun runsFromACoachAreUsedInstead() {
        for (w in 0..10) planned(w * 7 + 2, "Long Run", "trainingpeaks", "l$w", miles = 6.0)
        planned(81, "Long Run", "trainingpeaks", "late", 130, 12.0)
        assertEquals(12, plan.runsFromOthers(T.today).size); assertEquals(0, plan.setRace(goal().copy(writesRuns = false), T.tc)); assertTrue(runs.isEmpty())
        val s = plan.raceStatus(plan.raceGoal!!, T.today); assertEquals(RacePhase.BASE, s.phase); assertTrue(plan.raceWarnings(s.goal, T.tc).any { "race week" in it })
        assertNotNull(RaceFood.needs(s.goal, s.weeks, day(83))?.carbsPerKg)
    }
    /** Two weeks off, then back: the plan starts from less, and owes nothing. */
    @Test fun missedWeeksAreNotCrammedIn() {
        val then = TimeContext.fixed(T.now.minusSeconds(28 * 86400L), T.zone); plan.setRace(goal(weeks = 8), then); val before = RaceEngine.weeks(plan.raceGoal!!)
        for (n in -28..-13 step 3) log(n, "Easy Run", 40, 4.0)
        assertTrue(plan.shouldRebuildRace(plan.raceGoal!!, T.tc)); val old = runs.count { it.date < T.today }; plan.rebuildRace(T.tc); val after = plan.raceGoal!!
        assertEquals(5.0, after.weeklyMiles, 1.1); assertEquals(old, runs.count { it.date < T.today }); assertEquals(4, after.past.size)
        val s = plan.raceStatus(after, T.today); assertTrue(s.weeks[1].miles < before[5].miles); assertEquals(before.size, s.number!!.second); assertFalse("asked once", plan.shouldRebuildRace(after, T.tc))
    }
    @Test fun whatsBeingRunNow() {
        assertEquals(RunningNow(), plan.runningNow(T.tc)); log(-1, "Morning Run · Strava", 50, 5.0); log(-4, "Easy Run", 33, 3.0); log(-8, "Dog walk", 60, 3.0); log(-9, "Ride", 60, 15.0); log(-40, "Long Run", 200, 20.0)
        val n = plan.runningNow(T.tc); assertEquals(2.0, n.weeklyMiles, 0.01); assertEquals(5.0, n.longestMiles, 0.0); assertEquals(2, n.runs); assertEquals(11.0, n.pace!!, 0.01)
    }
    @Test fun noDeficitCloseToTheRaceAndThePaceIsKept() {
        plan.eatAtMaintenance = false; plan.paceLbsPerWeek = 1.0; plan.setRace(goal(), T.tc)
        fun engine(r: RaceNeeds?) = AthleteEngine.targets(profile, plan, 3000.0, emptyList(), race = r).calories
        assertTrue(engine(RaceNeeds(true)) - engine(null) in 498..502)
        val peak = RaceEngine.weeks(plan.raceGoal!!).first { it.phase == RacePhase.PEAK }
        fun free(d: LocalDate) = plan.sessions(d, T.zone).isEmpty()
        val rest = (0L..6L).map { peak.start.plusDays(it) }.first(::free); val early = (0..13).map(::day).first(::free)
        fun at(d: LocalDate) = CalorieEngine.athleteTargets(profile, plan, d, T.tc)
        val close = at(rest).calories; plan.eatAtMaintenance = true; assertEquals(close, at(rest).calories); plan.eatAtMaintenance = false
        assertEquals(154 * LB_TO_KG * 10, at(goal().day.minusDays(1)).carbGrams.toDouble(), 2.0)
        plan.calorieBudgetOverride = 1500; assertEquals("a budget typed in can't take food away near the race", close, at(rest).calories); assertEquals(1500, at(early).calories)
    }
    @Test fun leavingAthleteModePausesIt() {
        plan.setRace(goal(), T.tc); val n = runs.size; val saved = plan.raceGoal; plan.switchMode(profile, AppMode.WEIGHT_LOSS, T.tc); assertNull(plan.activeRace(profile)); assertEquals(n, runs.size)
        plan.switchMode(profile, AppMode.ATHLETE, T.tc); assertEquals(saved, plan.activeRace(profile))
    }
    @Test fun adviceInTheTaper() {
        plan.setRace(goal(), T.tc); val g = plan.raceGoal!!; val fresh = TrainingCoach.Advice(TrainingCoach.Mood.FRESH, "Very fresh", "")
        fun advice(left: Long) = TrainingCoach.racing(plan.raceStatus(g, g.day.minusDays(left)), fresh)?.title
        assertNull(advice(40)); assertEquals("Tapering", advice(8)); assertEquals("Race tomorrow", advice(1)); assertEquals("Race day", advice(0)); assertEquals("Recover", advice(-2)); assertNull(advice(-20))
    }
}
