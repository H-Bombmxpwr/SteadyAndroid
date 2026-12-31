package com.hunter.steady.domain

import java.time.Instant
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** The engine changes ported from iOS 2.0 to 2.2: units, own goals, lifting, fuel, imports, planning, bedtime, badges. */
class CatchUpTests {
    private fun assertEquals(e: Any?, a: Any?) = org.junit.Assert.assertEquals(e, a)
    private fun assertEquals(e: Double, a: Double, d: Double) = org.junit.Assert.assertEquals(e, a, d)
    @After fun units() { Units.use = UnitSettings.US; CalorieEngine.todaysWeather = { null } }

    private fun profile(mode: AppMode = AppMode.WEIGHT_LOSS) = UserProfile(createdAt = T.now, birthDate = LocalDate.of(1990, 1, 1), heightInches = 70.0,
        sex = BiologicalSex.MALE, activityLevel = ActivityLevel.MODERATE, mode = mode)
    private fun set(name: String, reps: Int, w: Double?, i: Int = 0, type: SetType = SetType.NORMAL) = SetLog(exerciseName = name, setIndex = i, reps = reps, weightLbs = w, createdAt = T.now, type = type)

    // Units

    @Test fun waterKeepsFractions() {
        val d = DayLog(date = T.today)
        repeat(8) { d.addWater(Units.storedWater(250.0)) }
        assertEquals(67.628, d.water, 0.001); assertEquals(67, d.waterOunces)
        d.addWater(-500.0); assertEquals(0.0, d.water); assertFalse(d.hasActivity)
        d.addWater(0.5); assertTrue(d.hasActivity)
    }
    @Test fun metricRoundTrips() {
        Units.use = UnitSettings.METRIC
        assertEquals("90.7 kg", Units.weight(200.0)); assertEquals(200.0, Units.storedWeight(Units.shownWeight(200.0)), 1e-9)
        assertEquals("2.5 L", Units.waterGoal(Units.goalOunces(2500))); assertEquals("250 ml", Units.water(Units.storedWater(250.0)))
        assertEquals("20°C", Units.temperature(68.0)); assertEquals("0 kg", Units.weight(-0.01))
        assertEquals(5.0, Units.shownWeight(Progression.defaultIncrement(Exercise("Squat", "strength", listOf("quadriceps")))), 1e-9)
    }
    @Test fun unitsForCountry() {
        assertEquals(UnitSettings.US, UnitSettings.forCountry("US")); assertEquals(DistanceUnit.MI, UnitSettings.forCountry("GB").distance)
        assertEquals(UnitSettings.METRIC, UnitSettings.forCountry("DE")); assertEquals(UnitSettings.METRIC, UnitSettings.decode(UnitSettings.METRIC.encode())); assertNull(UnitSettings.decode("lb"))
    }

    // Own goals

    @Test fun macroGoalsFillTheOtherOne() {
        val t = MacroGoals(carbs = 200).applied(DailyTargets(2000, 150, 96), null, 1500)
        assertEquals(200, t.carbGrams); assertEquals(67, t.fatGrams)
        assertNull(MacroGoals().applied(DailyTargets(2000, 150, 96), null, 1500).carbGrams)
    }
    @Test fun weekdayShiftStopsAtTheFloor() {
        val g = MacroGoals().set(MacroGoals.Day(calorieShift = -800), 7).set(MacroGoals.Day(calorieShift = 300), 1)
        assertEquals(1500, g.applied(DailyTargets(2000, 150, 96), 7, 1500).calories); assertEquals(2300, g.applied(DailyTargets(2000, 150, 96), 1, 1500).calories)
        assertEquals(1300, g.applied(DailyTargets(1300, 150, 96), 7, 1500).calories) // already under: left alone
        assertEquals(-71, g.averageShift); assertNull(g.set(MacroGoals.Day(), 7).set(MacroGoals.Day(), 1).days)
    }
    @Test fun goalsLiveOnThePlanAndReachTheDay() {
        val p = T.plan(); val before = CalorieEngine.targets(profile(), p, T.today, T.tc)
        p.macroGoals = MacroGoals(netCarbs = true, carbs = 120).set(MacroGoals.Day(calorieShift = 250), T.today.swiftWeekday)
        val t = CalorieEngine.targets(profile(), p, T.today, T.tc)
        assertEquals(before.calories + 250, t.calories); assertEquals(120, t.carbGrams); assertTrue(t.netCarbs)
        assertEquals(before.calories, CalorieEngine.targets(profile(), p, T.today.plusDays(1), T.tc).calories)
        p.macroGoals = MacroGoals(); assertNull(p.macroGoalsData)
    }
    @Test fun pastDaysAreScoredAgainstTheirOwnTargets() {
        val p = T.plan(start = T.today.minusDays(3)); p.adaptiveBudget = false; p.streakMode = StreakMode.ONE_GOAL
        val yesterday = T.today.minusDays(1)
        val rest = CalorieEngine.targets(profile(), p, yesterday, T.tc).calories
        val d = p.ensureDay(yesterday); d.caloriesEaten = rest + 200
        assertEquals(0, CalorieEngine.streakStats(p, TargetBook(profile(), p, T.tc), T.tc).current)
        d.workouts.add(WorkoutLog(name = "Ride", minutes = 60, category = WorkoutCategory.CARDIO, startHour = 7, createdAt = T.now, scheduledKey = "x"))
        p.plannedWorkouts.add(PlannedWorkout(date = yesterday, name = "Ride", minutes = 60, createdAt = T.now))
        assertEquals(1, CalorieEngine.streakStats(p, TargetBook(profile(), p, T.tc), T.tc).current)
    }

    // Load

    @Test fun unscoredSessionsStillCount() {
        fun s(tss: Double?, min: Int) = TrainingSession("$min", "x", min, 7, 0, WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE, tss = tss)
        assertEquals(TrainingLoad.LIGHT, AthleteEngine.load(listOf(s(30.0, 30)))); assertEquals(TrainingLoad.HEAVY, AthleteEngine.load(listOf(s(30.0, 30), s(null, 120))))
    }
    @Test fun measuredCaloriesWin() {
        val p = T.plan(); val d = p.ensureDay(T.today)
        p.plannedWorkouts.add(PlannedWorkout(date = T.today, name = "Long ride", minutes = 60, createdAt = T.now, tss = 60.0))
        d.workouts.add(WorkoutLog(name = "Long ride", minutes = 120, category = WorkoutCategory.CARDIO, startHour = 7, createdAt = T.now, healthKitID = "a", recordedCalories = 777))
        val f = CalorieEngine.fuelingPlans(p, T.today, T.tc).single()
        assertEquals(777, f.burnCalories); assertTrue(f.burnIsMeasured)
        assertEquals(120.0, p.sessions(T.today, T.zone).single().tss)
    }

    // Moves

    @Test fun draggedMealsStayPut() {
        val p = T.plan(); val d = p.ensureDay(T.today.plusDays(1))
        d.setMovedTime(DayLog.moveKey(Meal.LUNCH), 14 * 60 + 15)
        val r = MealPlanEngine.planFor(d.date, d, p, profile(), DailyTargets(2000, 150, 96), now = T.now, tc = T.tc)
        val lunch = r.meals.first { it.meal == Meal.LUNCH }
        assertEquals(14 * 60 + 15, lunch.minutesOfDay); assertTrue(lunch.movedByHand); assertEquals("Moved from 12:30 PM.", lunch.movedNote?.replace('\u202f', ' '))
        d.resetDayShape(); assertNull(d.movedTime(DayLog.moveKey(Meal.LUNCH)))
    }
    @Test fun draggedSessionsMoveForTheDay() {
        val p = T.plan(); p.schedule.add(T.entry(T.today.swiftWeekday, "Run")); val key = p.bookedSessions(T.today).single().skipKey
        p.ensureDay(T.today).setMovedTime(DayLog.moveKey(key), 17 * 60)
        val s = p.bookedSessions(T.today).single(); assertEquals(17, s.hour); assertTrue(s.movedByHand); assertEquals(key, s.skipKey)
        assertEquals(7, p.bookedSessions(T.today.plusDays(7)).single().hour)
    }

    // Fuel

    @Test fun fuelBelongsToTheSessionNotAMeal() {
        val p = T.plan(); val d = p.ensureDay(T.today)
        val s = TrainingSession("a", "Ride", 120, 10, 0, WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE)
        d.addFuel(QuickFuel.GEL.log(emptyList(), T.now), s, T.tc)
        assertEquals(100, d.totalCalories); assertTrue(d.foods(null).isEmpty()); assertEquals(1, d.fuel(s, listOf(s), T.tc).size)
        val other = s.copy(skipKey = "changed"); assertEquals(1, d.fuel(other, listOf(other), T.tc).size)
        assertEquals("25 of 90 g carbs", FuelTaken(d.workoutFuel).line(90))
        d.foods[0].assignMeal(Meal.LUNCH); assertTrue(d.workoutFuel.isEmpty())
    }

    @Test fun fuelTakesTheNumbersOffItsOwnLabel() {
        val gel = QuickFuel.GEL.log(emptyList(), T.now); val mine = gel.labeled(" Maurten 160 ", 40.0, 85.0, null)
        assertEquals(gel.id, mine.id); assertEquals("Maurten 160", mine.name); assertEquals(160, mine.calories); assertEquals(40.0, mine.facts.carbsGrams); assertEquals(85.0, mine.facts.sodiumMg); assertNull(mine.grams)
        assertEquals(gel.grams, gel.labeled("Gel", 25.0, 200.0, 100).grams)
        assertTrue(gel.caloriesAreCarbs); assertFalse(gel.labeled("Bar", 25.0, 100.0, 210).caloriesAreCarbs)
        val salt = gel.labeled("Salt tablet", 0.0, 250.0, null); assertEquals(0, salt.calories); assertEquals(0.0, salt.facts.sugarGrams)
        // Named like a button, it's what that button adds next.
        val d = T.plan().ensureDay(T.today); d.foods.add(gel.labeled("Gel", 40.0, 85.0, null)); assertEquals(40.0, QuickFuel.GEL.log(d.foods, T.now).facts.carbsGrams)
    }

    // Lifting

    @Test fun oneRepMax() { assertEquals(200.0, OneRepMax.estimate(200.0, 1)); assertEquals(233.33, OneRepMax.estimate(200.0, 5)!!, 0.01); assertNull(OneRepMax.estimate(200.0, 13)); assertNull(OneRepMax.estimate(null, 5)) }
    @Test fun supersetsLinkAndTidy() {
        val a = Superset.link(listOf(null, null, null), 0, "x"); assertEquals(listOf("x", "x", null), a)
        assertEquals(listOf("x", "x", "x"), Superset.link(a, 1)); assertEquals(listOf(null, null, null), Superset.unlink(a, 0))
        assertEquals(listOf("A1", "A2", null, "B1", "B2"), Superset.labels(listOf("p", "p", null, "q", "q")))
    }
    @Test fun restAfterTheRound() {
        fun ex(vararg done: Boolean, id: String? = "s") = RestRules.Exercise(id, done.map { RestRules.DoneSet(SetType.NORMAL, it) })
        assertEquals(RestRules.Next(1, 0, false), RestRules.after(0, 0, listOf(ex(true, false), ex(false, false))))
        assertEquals(RestRules.Next(0, 1, true), RestRules.after(0, 1, listOf(ex(true, false), ex(true, false))))
        assertEquals(RestRules.Next(rest = false), RestRules.after(0, 0, listOf(ex(true, id = null))))
    }
    @Test fun warmupsAndDropsDontRest() {
        val warm = RestRules.Exercise(null, listOf(RestRules.DoneSet(SetType.WARMUP, true), RestRules.DoneSet(SetType.NORMAL, false)))
        assertFalse(RestRules.after(0, 0, listOf(warm)).rest)
        val drop = RestRules.Exercise(null, listOf(RestRules.DoneSet(SetType.NORMAL, true), RestRules.DoneSet(SetType.DROP, false)))
        assertEquals(RestRules.Next(0, 1, false), RestRules.after(0, 0, listOf(drop)))
    }
    @Test fun liftHistoryCountsRecords() {
        val p = T.plan()
        listOf(100.0, 110.0, 105.0, 120.0).forEachIndexed { i, w ->
            p.ensureDay(T.today.minusDays(10L - i)).workouts.add(WorkoutLog(name = "Gym", minutes = 40, createdAt = T.now, sets = mutableListOf(set("Bench", 5, w), set("Bench", 5, 300.0, 1, SetType.WARMUP))))
        }
        val h = LiftHistory.of("bench", p)!!; assertEquals(4, h.sessions.size); assertEquals(2, h.records); assertEquals(120.0, h.heaviest?.topWeight); assertEquals(600.0, h.sessions.last().volume)
    }

    // Imports

    private fun event(uid: String, summary: String, start: String, min: Long = 60, desc: String? = null) = Instant.parse(start).let { ICSEvent(uid, summary, desc, it, it.plusSeconds(min * 60), false) }
    @Test fun importedSessionsBecomeWorkoutsOnce() {
        val p = T.plan(); val e = listOf(event("1", "Gym strength", "2026-12-01T14:00:00Z", desc = "Back Squat 3x8 @ 185 lb\nPlank 3x30 sec"))
        TrainingPeaksSync.apply(e, p, T.tc)
        val w = p.presets.single(); assertTrue(w.isUneditedImport); assertEquals(listOf("Back Squat"), w.exercises.map { it.name }); assertEquals(185.0, w.exercises[0].weightLbs)
        p.presets.clear(); TrainingPeaksSync.apply(e, p, T.tc); assertTrue(p.presets.isEmpty()) // deleted stays deleted
    }
    @Test fun editedImportsAreYours() {
        val p = T.plan(); TrainingPeaksSync.apply(listOf(event("1", "Tempo run", "2026-12-01T14:00:00Z")), p, T.tc)
        p.presets.single().defaultMinutes = 99; TrainingPeaksSync.apply(emptyList(), p, T.tc)
        assertTrue(p.plannedWorkouts.isEmpty()); assertEquals(99, p.presets.single().defaultMinutes)
    }
    @Test fun premiumNoticeChangesNothing() {
        val p = T.plan(); TrainingPeaksSync.apply(listOf(event("1", "Tempo run", "2026-12-01T14:00:00Z")), p, T.tc)
        val r = TrainingPeaksSync.apply(listOf(event("9", "You must be a Premium athlete", "2026-12-01T14:00:00Z")), p, T.tc)
        assertTrue(r.needsPremium); assertEquals(1, p.plannedWorkouts.size)
    }
    @Test fun twoCalendarsKeepApartAndTwinsShowOnce() {
        val p = T.plan(); val e = listOf(event("1", "Tempo run", "2026-12-01T14:00:00Z"))
        TrainingPeaksSync.apply(e, p, T.tc); TrainingPeaksSync.apply(e, p, T.tc, "calendar:Coach")
        assertEquals(2, p.plannedWorkouts.size); assertEquals(2, p.plannedWorkouts.mapNotNull { it.externalID }.toSet().size)
        assertEquals(1, p.bookedSessions(LocalDate.of(2026, 12, 1)).size)
        TrainingPeaksSync.apply(e, p, T.tc, "calendar:Coach"); assertEquals(2, p.plannedWorkouts.size)
        p.disconnectCalendar("calendar:Coach", T.today); assertEquals(1, p.plannedWorkouts.size)
    }
    @Test fun titlesDecideTheSport() {
        assertEquals(WorkoutCategory.OTHER, TrainingPeaksSync.category("tomorrow skills")); assertEquals(WorkoutCategory.CARDIO, TrainingPeaksSync.category("recovery ride"))
        assertNull(TrainingPeaksSync.duration("6 hill repeats")); assertEquals(90, TrainingPeaksSync.duration("1.5 hours")); assertEquals(6.21371, TrainingPeaksSync.miles("Distance: 10 km")!!, 1e-4)
        assertNotNull(TrainingPeaksSync.interpret(event("1", "Long run", "2026-12-01T14:00:00Z", desc = "Tomorrow is a rest day"), T.zone))
    }
    private fun rec(id: String, name: String, at: Int, min: Int, c: WorkoutCategory = WorkoutCategory.CARDIO, kcal: Int? = null) =
        HealthImport.Recorded(id, name, T.tc.at(T.today, at), T.today, at, min, false, c, RecordedStats(calories = kcal))
    @Test fun aRecordingFillsInTheCheckOff() {
        val p = T.plan(); p.plannedWorkouts.add(PlannedWorkout(date = T.today, name = "Long ride", minutes = 90, createdAt = T.now, source = "trainingpeaks", externalID = "u"))
        val d = p.ensureDay(T.today); d.setCheckedOff(p.bookedSessions(T.today).single(), true, T.now)
        assertTrue(HealthImport.record(p, rec("h1", "Cycling · Garmin", 8 * 60, 100, kcal = 900), T.tc))
        assertEquals(1, d.workouts.size); assertEquals(900, d.workouts[0].recordedCalories); assertEquals("Long ride", d.workouts[0].name)
        assertFalse(HealthImport.record(p, rec("h2", "Ride · Strava", 8 * 60 + 2, 99), T.tc)); assertEquals(1, d.workouts.size); assertTrue("h2" in p.ignoredHealthIDs)
    }
    @Test fun aWalkDoesntAnswerTheLongRun() {
        val p = T.plan(); p.plannedWorkouts.add(PlannedWorkout(date = T.today, name = "Long run", minutes = 90, createdAt = T.now, source = "trainingpeaks", externalID = "u"))
        HealthImport.record(p, rec("w", "Walking", 9 * 60, 60), T.tc)
        assertFalse(p.sessions(T.today, T.zone).first { it.name == "Long run" }.completed); assertEquals(1, p.bonusWorkouts(T.today, T.zone).size)
    }
    @Test fun deletedHealthWorkoutsStayDeleted() {
        val p = T.plan(); val s = HealthImport.Session("h1", "com.other", "Run", T.tc.at(T.today, 480), T.tc.at(T.today, 520), WorkoutCategory.CARDIO)
        assertEquals(1, HealthImport.mergeWorkouts(p, listOf(s), "me", T.tc)); val d = p.dayLog(T.today)!!
        p.deleteWorkout(d.workouts.single(), d); assertEquals(0, HealthImport.mergeWorkouts(p, listOf(s), "me", T.tc)); assertTrue(d.workouts.isEmpty())
    }
    @Test fun storedCopiesMerge() {
        val p = T.plan(); val d = p.ensureDay(T.today)
        d.workouts.add(WorkoutLog(name = "Ride · A", minutes = 60, category = WorkoutCategory.CARDIO, startHour = 8, createdAt = T.now, healthKitID = "a"))
        d.workouts.add(WorkoutLog(name = "Morning ride", minutes = 58, category = WorkoutCategory.CARDIO, startHour = 8, startMinute = 1, createdAt = T.now, healthKitID = "b", recordedMiles = 12.0))
        assertEquals(1, HealthImport.mergeDuplicateWorkouts(p, T.tc)); assertEquals("Morning ride", d.workouts.single().name); assertEquals(12.0, d.workouts.single().recordedMiles); assertTrue("b" in p.ignoredHealthIDs)
    }

    // Calendar

    @Test fun movingAWeeklySessionLeavesARest() {
        val p = T.plan(); val from = T.today.plusDays(1); p.schedule.add(T.entry(from.swiftWeekday, "Gym"))
        val restore = TrainingRestore(p, listOf(from, from.plusDays(2)))
        assertTrue(p.move(p.sessions(from, T.zone).single(), from, from.plusDays(2), T.tc))
        assertTrue(p.sessions(from, T.zone).isEmpty()); assertTrue(p.isRestDay(from, T.zone)); assertEquals("Gym", p.sessions(from.plusDays(2), T.zone).single().name)
        assertEquals("Gym", p.sessions(from.plusDays(7), T.zone).single().name)
        restore.restore(p); assertEquals("Gym", p.sessions(from, T.zone).single().name); assertTrue(p.sessions(from.plusDays(2), T.zone).isEmpty())
    }
    @Test fun movingAnImportKeepsItsLink() {
        val p = T.plan(); val from = T.today.plusDays(1); p.plannedWorkouts.add(PlannedWorkout(date = from, name = "Tempo", createdAt = T.now, source = "trainingpeaks", externalID = "u"))
        assertTrue(p.move(p.sessions(from, T.zone).single(), from, from.plusDays(1), T.tc)); assertTrue(p.sessions(from, T.zone).isEmpty())
        assertTrue(p.plannedWorkouts(from.plusDays(1)).single().isImported); assertEquals(1, p.plannedWorkouts.size)
    }
    @Test fun addingOneDayKeepsTheWeeklyOne() {
        val p = T.plan(); p.schedule.add(T.entry(T.today.swiftWeekday, "Gym", hour = 18))
        p.addSession("Run", 30, 7, 0, WorkoutCategory.CARDIO, WorkoutIntensity.EASY, T.today, false, T.tc)
        assertEquals(listOf("Run", "Gym"), p.sessions(T.today, T.zone).map { it.name }); assertEquals(1, p.sessions(T.today.plusDays(7), T.zone).size)
        p.makeRestDay(T.today, T.tc); assertTrue(p.isRestDay(T.today, T.zone)); p.clearRestDay(T.today, T.tc); assertEquals(2, p.sessions(T.today, T.zone).size)
    }
    @Test fun totals() {
        val p = T.plan(); p.schedule.add(T.entry(T.today.swiftWeekday, "Gym", 45))
        val t = TrainingTotals(CalendarDay.build(listOf(T.today, T.today.plusDays(7)), p, profile(), T.tc), T.today)
        assertEquals(2, t.workouts); assertEquals(90, t.minutes); assertEquals("1 h 30 min", TrainingTotals.text(90))
    }

    // Bedtime and badges

    @Test fun bedtime() {
        assertEquals(0, Bedtime.catchUp(8.0, listOf(5.0, 5.0))); assertEquals(45, Bedtime.catchUp(8.0, listOf(6.0, 6.0, 6.0))); assertEquals(0, Bedtime.catchUp(8.0, listOf(7.8, 7.8, 7.8)))
        val b = Bedtime.tonight(1350 to "Easy Run at 7:00 AM", 8.0, listOf(7.5, 7.5, 7.5), emptyList())!!
        assertEquals(1320, b.minutes); assertEquals("8h of sleep before Easy Run at 7:00 AM, and 30 min to catch up: you've averaged 7h 30m this week.", b.line(8.0))
        assertNull(Bedtime.tonight(null, 8.0, emptyList(), listOf(420, 420))); assertEquals(24 * 60 + 420 - 480, Bedtime.tonight(null, 8.0, emptyList(), listOf(420, 400, 440))!!.minutes)
        assertNull(Bedtime.tonight(null, 8.0, emptyList(), listOf(900, 900, 900)))
    }
    @Test fun bedtimeFromTomorrow() {
        val g = SteadyGraph(); g.profile = profile(); g.plan = T.plan().also { it.ensureMealSchedule(); it.schedule.add(T.entry(T.today.plusDays(1).swiftWeekday, "Run", hour = 6)) }
        assertEquals(24 * 60 + 6 * 60 - 60 - 480, PlanStops.bedtime(g, T.today, T.tc)!!.first)
    }
    @Test fun badges() {
        val m = Milestone.all(mapOf("workouts" to 12.0, "lost" to 6.0), setOf("workouts25", "lost10"))
        assertTrue(m.first { it.id == "workouts25" }.earned); assertFalse(m.first { it.id == "lost10" }.earned); assertEquals("12 of 50", m.first { it.id == "workouts50" }.soFar)
        assertEquals(listOf("workouts25", "lost5"), Milestone.highlights(m).filter { it.earned }.map { it.id })
        val g = SteadyGraph(); g.profile = profile(); g.plan = T.plan(); g.plan!!.ensureDay(T.today).addWater(96.0)
        val c = Milestone.counts(g, TargetBook(g.profile!!, g.plan!!, T.tc), T.tc); assertEquals(1.0, c["water"]); assertEquals(1.0, c["tracked"])
    }
    @Test fun coachNeedsABaseline() {
        val p = T.plan(); p.ensureDay(T.today).workouts.add(WorkoutLog(name = "Run", minutes = 60, category = WorkoutCategory.CARDIO, createdAt = T.now))
        assertEquals(TrainingCoach.Mood.LEARNING, TrainingCoach.read(p, profile(AppMode.ATHLETE), tc = T.tc)!!.advice.mood); assertNull(TrainingCoach.read(p, profile(), tc = T.tc))
    }
}
