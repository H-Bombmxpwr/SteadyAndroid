package com.hunter.steady.domain

import com.hunter.steady.domain.MealPlanEngine.MealRole
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

/** Port of 75Tests/MealPlanEngineTests.swift (MealPlanEngineTests, IronCoachTests, AthleteProteinTests). */
class MealPlanEngineTests {
    private fun profile(mode: AppMode = AppMode.ATHLETE) = UserProfile(createdAt = T.now, birthDate = T.today.minusYears(32),
        heightInches = 70.0, sex = BiologicalSex.MALE, activityLevel = ActivityLevel.MODERATE, mode = mode)
    private fun plan() = T.plan(startingWeight = 170.0, goalWeight = 170.0, pace = 0.0, protein = 170).also { it.ensureMealSchedule() }
    private fun targets(protein: Int = 170, carbs: Int = 375, fat: Int = 83) =
        DailyTargets(carbs * 4 + protein * 4 + fat * 9, protein, 96, carbs, fat, TrainingLoad.MODERATE)
    private fun session(hour: Int, minutes: Int = 90, category: WorkoutCategory = WorkoutCategory.CARDIO,
                        intensity: WorkoutIntensity = WorkoutIntensity.MODERATE) =
        TrainingSession(id = "s-$hour", name = "Intervals", minutes = minutes, hour = hour, minute = 0, category = category, intensity = intensity)
    private fun fuel(s: TrainingSession, weight: Double = 170.0) = FuelingEngine.plan(s, weight)
    private fun at(h: Int, m: Int = 0): Instant = T.tc.at(T.today, h * 60 + m)
    private val noon get() = at(12)
    private fun day() = DayLog(date = T.today)

    private fun build(day: DayLog, p: Plan, t: DailyTargets, sessions: List<TrainingSession> = emptyList(),
                      iron: IronCoach.Finding? = null, now: Instant? = null) =
        MealPlanEngine.plan(day.date, day, p, t, sessions, sessions.map { fuel(it) }, iron = iron, now = now ?: noon, tc = T.tc)

    private fun food(name: String, cal: Int, protein: Int, meal: Meal, carbs: Double = 0.0, fat: Double = 0.0, created: Instant = noon) =
        FoodLog(name = name, calories = cal, proteinGrams = protein, meal = meal, createdAt = created, facts = NutritionFacts(carbsGrams = carbs, fatGrams = fat))

    private fun skippedBlock(s: TrainingSession) = MealPlanEngine.SessionBlock(s.id, s, fuel(s), true)

    @Test fun testDistributeSplitsByWeight() {
        val r = MealPlanEngine.distribute(100.0, listOf(1.0, 1.0, 2.0), listOf(0.0, 0.0, 0.0), listOf(100.0, 100.0, 100.0))
        assertEquals(25.0, r.first[0], 0.01); assertEquals(25.0, r.first[1], 0.01); assertEquals(50.0, r.first[2], 0.01); assertEquals(0.0, r.second, 0.01)
    }
    @Test fun testDistributeHonorsFloors() {
        val r = MealPlanEngine.distribute(100.0, listOf(1.0, 1.0), listOf(60.0, 0.0), listOf(100.0, 100.0))
        assertTrue(r.first[0] >= 60); assertEquals(100.0, r.first.sum(), 0.01)
    }
    @Test fun testDistributeSpillsPastCeilings() {
        val r = MealPlanEngine.distribute(100.0, listOf(1.0, 1.0), listOf(0.0, 0.0), listOf(20.0, 100.0))
        assertEquals(20.0, r.first[0], 0.01); assertEquals(80.0, r.first[1], 0.01); assertEquals(0.0, r.second, 0.01)
    }
    @Test fun testDistributeReportsWhatWillNotFit() {
        val r = MealPlanEngine.distribute(100.0, listOf(1.0, 1.0), listOf(0.0, 0.0), listOf(20.0, 20.0))
        assertEquals(40.0, r.first.sum(), 0.01); assertEquals(60.0, r.second, 0.01)
    }

    @Test fun testMealsSumToTheDaysTargets() {
        val t = targets(); val r = build(day(), plan(), t)
        assertEquals(t.carbGrams!!.toDouble(), r.plannedMeals.sumOf { it.carbGrams }.toDouble(), 3.0)
        assertEquals(t.proteinGrams.toDouble(), r.plannedMeals.sumOf { it.proteinGrams }.toDouble(), 3.0)
        assertEquals(t.fatGrams!!.toDouble(), r.plannedMeals.sumOf { it.fatGrams }.toDouble(), 3.0)
        assertEquals(t.calories.toDouble(), r.plannedCalories.toDouble(), 40.0)
    }
    @Test fun testDerivesMacrosWhenTheModeDoesNotPeriodizeThem() {
        val r = build(day(), plan(), DailyTargets(2000, 150, 96))
        assertFalse(r.plannedMeals.isEmpty())
        assertEquals(150.0, r.plannedMeals.sumOf { it.proteinGrams }.toDouble(), 3.0)
        assertEquals(2000.0, r.plannedCalories.toDouble(), 60.0)
        assertTrue(r.plannedMeals.all { it.carbGrams > 0 && it.fatGrams > 0 })
    }
    @Test fun testMidSessionCarbsComeOutOfTheMealPool() {
        val t = targets(); val r = build(day(), plan(), t, listOf(session(9, 180)))
        assertTrue(r.duringSessionCarbs > 0)
        assertEquals(t.carbGrams!!.toDouble(), (r.plannedMeals.sumOf { it.carbGrams } + r.duringSessionCarbs).toDouble(), 4.0)
    }
    @Test fun testPreAndPostSessionMealsAreIdentifiedAndFloored() {
        val s = session(14, 120); val r = build(day(), plan(), targets(), listOf(s))
        val pre = r.meals.first { it.role == MealRole.PRE_WORKOUT }; val rec = r.meals.first { it.role == MealRole.RECOVERY }
        val f = fuel(s)
        assertTrue(pre.carbGrams >= f.preCarbs - 1); assertTrue(rec.proteinGrams >= f.recoveryProtein - 1)
        assertTrue(pre.minutesOfDay < 14 * 60); assertTrue(rec.minutesOfDay >= 16 * 60)
    }
    @Test fun testPreSessionMealIsLowerInFat() {
        val r = build(day(), plan(), targets(), listOf(session(14)))
        val pre = r.meals.first { it.role == MealRole.PRE_WORKOUT }; val ord = r.meals.first { it.role == MealRole.NORMAL && !it.skipped }
        assertTrue(pre.fatGrams.toDouble() / maxOf(1, pre.calories) < ord.fatGrams.toDouble() / maxOf(1, ord.calories))
    }
    @Test fun testEarlySessionGetsASyntheticPreMeal() {
        val r = build(day(), plan(), targets(), listOf(session(5, 120)))
        assertTrue(r.meals.filter { it.isSynthetic }.any { it.minutesOfDay < 5 * 60 })
    }
    @Test fun testSkippingAMealMovesItsFoodToTheRest() {
        val p = plan(); val d = day()
        val before = build(d, p, targets()).meals.first { it.meal == Meal.DINNER }
        d.setSkipped(Meal.LUNCH, true)
        val after = build(d, p, targets())
        val dinner = after.meals.first { it.meal == Meal.DINNER }; val lunch = after.meals.first { it.meal == Meal.LUNCH }
        assertTrue(lunch.skipped); assertEquals(0, lunch.calories); assertTrue(dinner.calories > before.calories)
        assertEquals(170.0, after.plannedMeals.sumOf { it.proteinGrams }.toDouble(), 4.0)
    }
    @Test fun testUnmakeupableShortfallIsSaidOutLoudNotStuffedIntoOneMeal() {
        val d = day(); d.setSkipped(Meal.BREAKFAST, true); d.setSkipped(Meal.LUNCH, true)
        val r = build(d, plan(), targets())
        assertTrue(r.meals.first { it.meal == Meal.DINNER }.calories < targets().calories); assertFalse(r.advisories.isEmpty())
    }
    @Test fun testBigMealTakesTheLargestShare() {
        val d = day(); d.setBigMealChoice(Meal.BREAKFAST)
        val r = build(d, plan(), targets()); val b = r.meals.first { it.meal == Meal.BREAKFAST }
        assertTrue(b.isBig); assertTrue(r.plannedMeals.filter { it.meal != Meal.BREAKFAST }.all { it.calories <= b.calories })
    }
    @Test fun testBigMealAndSkippedAreMutuallyExclusive() {
        val d = day(); d.setSkipped(Meal.DINNER, true); d.setBigMealChoice(Meal.DINNER)
        assertFalse(d.isSkipped(Meal.DINNER)); d.setSkipped(Meal.DINNER, true); assertNull(d.bigMeal)
    }
    @Test fun testLateStartCompressesTheDayRatherThanDeletingMeals() {
        val d = day(); d.setWake(13, 0); val r = build(d, plan(), targets())
        assertFalse(r.plannedMeals.isEmpty()); assertTrue(r.plannedMeals.all { it.minutesOfDay >= 13 * 60 })
        assertTrue(r.plannedMeals.size > 1); assertEquals(targets().calories.toDouble(), r.plannedCalories.toDouble(), 60.0)
    }
    @Test fun testWakingAfterEveryMealStillLeavesAPlan() {
        val d = day(); d.setWake(22, 0); assertFalse(build(d, plan(), targets()).plannedMeals.isEmpty())
    }
    @Test fun testAlreadyEatenMealsAreLockedAndTheRestReplansAroundThem() {
        val d = day(); d.foods.add(food("Diner breakfast", 1400, 40, Meal.BREAKFAST, 140.0, 60.0))
        val r = build(d, plan(), targets(), now = noon)
        val b = r.meals.first { it.meal == Meal.BREAKFAST }
        assertTrue(b.isLocked); assertEquals(1400.0, b.calories.toDouble(), 5.0)
        assertEquals((targets().calories - 1400).toDouble(), r.plannedMeals.filter { !it.isLocked }.sumOf { it.calories }.toDouble(), 60.0)
    }
    @Test fun testMealIsMovedOutOfTheWayOfASessionAtTheSameTime() {
        val r = build(day(), plan(), targets(), listOf(TrainingSession("clash", "Tempo", 90, 12, 30, WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE)))
        val lunch = r.meals.first { it.meal == Meal.LUNCH }
        assertEquals(12 * 60 + 30, lunch.movedFrom); assertNotEquals(12 * 60 + 30, lunch.minutesOfDay); assertNotNull(lunch.movedNote)
    }
    @Test fun testNoMealLandsInsideOrTooCloseToASession() {
        val ss = listOf(TrainingSession("am", "Intervals", 75, 7, 0, WorkoutCategory.CARDIO, WorkoutIntensity.HARD),
            TrainingSession("pm", "Lift", 60, 18, 0, WorkoutCategory.STRENGTH, WorkoutIntensity.MODERATE))
        val r = build(day(), plan(), targets(), ss)
        for (m in r.plannedMeals) for (b in r.sessions) {
            assertFalse("${m.label} during ${b.session.name}", m.minutesOfDay >= b.minutesOfDay && m.minutesOfDay < b.endMinutesOfDay)
            if (m.minutesOfDay < b.minutesOfDay) assertTrue("${m.label} too close", m.minutesOfDay <= b.minutesOfDay - 45)
        }
    }
    @Test fun testAMovedMealBecomesThePreSessionMealInsteadOfSpawningOne() {
        val r = build(day(), plan(), targets(), listOf(TrainingSession("clash", "Tempo", 90, 13, 0, WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE)))
        val pre = r.meals.first { it.role == MealRole.PRE_WORKOUT }
        assertEquals(Meal.LUNCH, pre.meal); assertFalse(pre.isSynthetic)
    }
    @Test fun testShiftedMealsStayOrderedAndApart() {
        val r = build(day(), plan(), targets(), listOf(TrainingSession("mid", "Long ride", 180, 11, 0, WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE)))
        val times = r.plannedMeals.map { it.minutesOfDay }
        assertEquals(times.sorted(), times); times.zipWithNext { a, b -> assertTrue(b - a >= 45) }
    }
    @Test fun testAnEarlySessionGetsATopUpNotABreakfastAtFiveAM() {
        val r = build(day(), plan(), targets(), listOf(TrainingSession("dawn", "Intervals", 75, 7, 0, WorkoutCategory.CARDIO, WorkoutIntensity.HARD)))
        val b = r.meals.first { it.meal == Meal.BREAKFAST }
        assertTrue(b.minutesOfDay > 7 * 60); assertEquals(MealRole.RECOVERY, b.role)
        val pre = r.meals.first { it.role == MealRole.PRE_WORKOUT }
        assertTrue(pre.isSynthetic); assertTrue(pre.calories < b.calories)
        assertTrue(r.plannedMeals.all { it.minutesOfDay >= 5 * 60 + 30 })
    }
    @Test fun testWorkoutFuelDoesNotStripEveryOtherMealOfCarbs() {
        val r = build(day(), plan(), targets(), listOf(session(11, 180)))
        assertFalse(r.advisories.isEmpty())
        r.plannedMeals.filter { it.role == MealRole.NORMAL }.forEach { assertTrue("${it.label} stripped", it.carbGrams > 0) }
    }
    @Test fun testEveryMealOnThePlanHasItsOwnIdentity() {
        val p = plan()
        for (ss in listOf(emptyList(), listOf(session(7, 75)), listOf(session(11, 180)),
            listOf(session(6, 60), session(18, 60, WorkoutCategory.STRENGTH)))) {
            val meals = build(day(), p, targets(), ss).plannedMeals.map { it.meal }
            assertEquals("$meals", meals.size, meals.toSet().size)
        }
    }
    @Test fun testMealsAreNotMovedWhenThereIsNoTraining() {
        val r = build(day(), plan(), targets())
        assertTrue(r.meals.all { it.movedFrom == null }); assertEquals(12 * 60 + 30, r.meals.first { it.meal == Meal.LUNCH }.minutesOfDay)
    }
    @Test fun testASkippedSessionDoesNotShoveMealsAround() {
        val clash = TrainingSession("clash", "Tempo", 90, 12, 30, WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE)
        val d = day()
        val r = MealPlanEngine.plan(d.date, d, plan(), targets(), emptyList(), emptyList(), listOf(skippedBlock(clash)), now = noon, tc = T.tc)
        val lunch = r.meals.first { it.meal == Meal.LUNCH }
        assertEquals(12 * 60 + 30, lunch.minutesOfDay); assertNull(lunch.movedFrom)
    }
    @Test fun testHardSessionGetsSomethingInsideTheRecoveryWindow() {
        val r = build(day(), plan(), targets(), listOf(session(9, 90, intensity = WorkoutIntensity.HARD)))
        val rec = r.meals.first { it.role == MealRole.RECOVERY }; val end = 10 * 60 + 30
        assertTrue(rec.minutesOfDay >= end); assertTrue(rec.minutesOfDay <= end + 60)
    }
    @Test fun testEasySessionLetsTheNextNormalMealDoTheJob() {
        val rec = build(day(), plan(), targets(), listOf(session(9, 90, intensity = WorkoutIntensity.EASY))).meals.first { it.role == MealRole.RECOVERY }
        assertEquals(Meal.LUNCH, rec.meal); assertFalse(rec.isSynthetic)
    }
    @Test fun testPreSessionLeadIsHonoured() {
        val s = TrainingSession("s", "Threshold", 60, 15, 0, WorkoutCategory.CARDIO, WorkoutIntensity.HARD)
        fun preTime(lead: Int): Int? {
            val p = plan(); p.preSessionLeadMinutes = lead
            p.mealSlots.forEach { if (it.meal == Meal.AFTERNOON_SNACK) it.enabled = true }
            return build(day(), p, targets(), listOf(s)).meals.firstOrNull { it.role == MealRole.PRE_WORKOUT }?.minutesOfDay
        }
        val long = preTime(180)!!; val short = preTime(45)!!
        assertTrue(long < short); assertTrue(long <= 15 * 60); assertTrue(short <= 15 * 60)
    }
    @Test fun testHardSessionPullsTheNextMealIntoTheRecoveryWindow() {
        val r = build(day(), plan(), targets(), listOf(session(9, 120, intensity = WorkoutIntensity.HARD)))
        val lunch = r.meals.first { it.meal == Meal.LUNCH }
        assertEquals(MealRole.RECOVERY, lunch.role); assertEquals(11 * 60 + 30, lunch.minutesOfDay); assertEquals(12 * 60 + 30, lunch.movedFrom)
        assertFalse(r.meals.any { it.isSynthetic })
    }
    @Test fun testTheAfternoonSnackGetsPulledTheSameWay() {
        val p = plan(); p.mealSlots.forEach { if (it.meal == Meal.AFTERNOON_SNACK) it.enabled = true }
        val snack = build(day(), p, targets(), listOf(session(13, 60, intensity = WorkoutIntensity.HARD))).meals.first { it.meal == Meal.AFTERNOON_SNACK }
        assertEquals(MealRole.RECOVERY, snack.role); assertEquals(14 * 60 + 30, snack.minutesOfDay)
    }
    @Test fun testAModerateSessionLeavesTheNextMealWhereItIs() {
        val lunch = build(day(), plan(), targets(), listOf(session(9, 120))).meals.first { it.meal == Meal.LUNCH }
        assertEquals(12 * 60 + 30, lunch.minutesOfDay); assertEquals(MealRole.RECOVERY, lunch.role)
    }
    @Test fun testAMealTooFarPastTheWindowIsLeftAlone() {
        val r = build(day(), plan(), targets(), listOf(session(15, 60, intensity = WorkoutIntensity.HARD)))
        assertEquals(18 * 60 + 30, r.meals.first { it.meal == Meal.DINNER }.minutesOfDay)
        assertTrue(r.meals.any { it.isSynthetic && it.role == MealRole.RECOVERY })
    }
    @Test fun testEngineTimesLandOnTheQuarterHour() {
        val p = plan(); p.mealSlots.forEach { if (it.meal == Meal.MORNING_SNACK || it.meal == Meal.AFTERNOON_SNACK) it.enabled = true }
        for (hour in listOf(7, 9, 11, 13, 15, 17)) for (i in WorkoutIntensity.entries) {
            for (m in build(day(), p, targets(), listOf(session(hour, 120, intensity = i))).meals.filter { it.movedFrom != null || it.isSynthetic })
                assertEquals("${m.label} at ${m.timeString} ($hour:00 $i)", 0, m.minutesOfDay % 15)
        }
    }
    @Test fun testAUserSetTimeIsLeftExactlyWhereTheyPutIt() {
        val p = plan(); p.mealSlots.forEach { if (it.meal == Meal.BREAKFAST) { it.hour = 7; it.minute = 5 } }
        assertEquals(7 * 60 + 5, build(day(), p, targets()).meals.first { it.meal == Meal.BREAKFAST }.minutesOfDay)
    }
    @Test fun testTheInventedPreSessionSlotHonoursTheLeadSetting() {
        fun preTime(lead: Int): Int? {
            val p = plan(); p.preSessionLeadMinutes = lead
            return build(day(), p, targets(), listOf(session(11, 60, intensity = WorkoutIntensity.HARD))).meals.firstOrNull { it.isSynthetic && it.role == MealRole.PRE_WORKOUT }?.minutesOfDay
        }
        assertEquals(11 * 60 - 90, preTime(90)); assertEquals(11 * 60 - 120, preTime(120))
    }
    @Test fun testAMealMovesToWhenItWasActuallyEaten() {
        val d = day(); d.foods.add(food("Late lunch", 800, 45, Meal.LUNCH, 90.0, 25.0, created = at(13, 30)))
        val lunch = build(d, plan(), targets(), now = at(14)).meals.first { it.meal == Meal.LUNCH }
        assertTrue(lunch.isLocked); assertEquals(13 * 60 + 30, lunch.minutesOfDay); assertEquals(12 * 60 + 30, lunch.movedFrom); assertNotNull(lunch.movedNote)
    }
    @Test fun testEatingVeryLatePushesTheNextMealBack() {
        val d = day(); d.foods.add(food("Very late lunch", 700, 40, Meal.LUNCH, 80.0, 22.0, created = at(17, 30)))
        assertTrue(build(d, plan(), targets(), now = at(18)).meals.first { it.meal == Meal.DINNER }.minutesOfDay >= 17 * 60 + 30 + 60)
    }
    @Test fun testACorrectedTimeBeatsWhenItWasLogged() {
        val d = day(); val l = food("Lunch, logged late", 800, 45, Meal.LUNCH, 90.0, 25.0, created = at(15))
        l.setEatenTime(13 * 60, d.date, T.tc); d.foods.add(l)
        assertEquals(13 * 60, build(d, plan(), targets(), now = at(16)).meals.first { it.meal == Meal.LUNCH }.minutesOfDay)
    }
    @Test fun testClearingTheCorrectionFallsBackToWhenItWasLogged() {
        val d = day(); val f = food("Snack", 200, 10, Meal.LUNCH, created = at(15, 30)); d.foods.add(f)
        f.setEatenTime(13 * 60, d.date, T.tc)
        assertEquals(13 * 60, f.minutesOfDay(T.zone)); assertTrue(f.timeWasAdjusted)
        f.eatenAt = null
        assertEquals(15 * 60 + 30, f.minutesOfDay(T.zone)); assertFalse(f.timeWasAdjusted)
    }
    @Test fun testMovingAWholeMealKeepsTheItemsInOrder() {
        val d = day()
        listOf("Rice", "Chicken", "Broccoli").forEachIndexed { i, n -> d.foods.add(food(n, 200, 20, Meal.DINNER, created = at(21, i))) }
        d.setMealTime(Meal.DINNER, 18 * 60, T.tc)
        assertEquals(listOf(18 * 60, 18 * 60 + 1, 18 * 60 + 2), d.foods(Meal.DINNER).map { it.minutesOfDay(T.zone) })
        assertEquals(listOf("Rice", "Chicken", "Broccoli"), d.foods(Meal.DINNER).map { it.name })
    }
    @Test fun testBackfillingAnEarlierDayLandsAtTheMealsUsualTime() {
        val yesterday = T.today.minusDays(1)
        val d = DayLog(date = yesterday)
        d.addFood(FoodLog(name = "Yesterday's dinner", calories = 700, proteinGrams = 40, createdAt = noon), Meal.DINNER, tc = T.tc)
        val logged = d.foods.first()
        assertEquals(Meal.DINNER.typicalMinutesOfDay, logged.minutesOfDay(T.zone)); assertEquals(yesterday, T.tc.dayOf(logged.occurredAt))
    }
    @Test fun testABatchScalesByServingsAndByPercent() {
        val b = SavedMeal(name = "Sunday chili", createdAt = noon, servings = 4.0)
        b.items.add(SavedMealItem(name = "Chili", calories = 2000, proteinGrams = 160, grams = 2400.0,
            facts = NutritionFacts(carbsGrams = 200.0, fatGrams = 60.0, fiberGrams = 40.0, ironMg = 20.0)))
        assertEquals(500, b.caloriesPerServing); assertEquals(40, b.proteinPerServing); assertEquals(5.0, b.factsPerServing.ironMg, 0.001)
        assertEquals(25.0, b.percent(1.0), 0.001); assertEquals(1.0, b.servings(25.0), 0.001)
        val logs = b.makeLogs(1.0, Meal.DINNER, noon)
        assertEquals(1, logs.size); assertEquals(500, logs[0].calories); assertEquals(40, logs[0].proteinGrams)
        assertEquals(600.0, logs[0].grams!!, 0.001); assertEquals(10.0, logs[0].facts.fiberGrams, 0.001); assertEquals(Meal.DINNER, logs[0].meal)
        assertEquals(600, b.makeLogs(b.servings(30.0), Meal.LUNCH, noon)[0].calories)
    }
    @Test fun testFixingTheYieldRedividesTheBatch() {
        val b = SavedMeal(name = "Tray bake", createdAt = noon, servings = 4.0)
        b.items.add(SavedMealItem(name = "Tray bake", calories = 2400, proteinGrams = 120))
        assertEquals(600, b.caloriesPerServing)
        b.correctYield(6.0)
        assertEquals(2400, b.totalCalories); assertEquals(400, b.caloriesPerServing); assertEquals(100.0 / 6, b.percent(1.0), 0.001)
    }
    @Test fun testSkippedSessionStopsFuellingTheDay() {
        val p = plan(); val d = day(); val ride = session(14, 120)
        val before = build(d, p, targets(), listOf(ride))
        assertTrue(before.meals.any { it.role == MealRole.PRE_WORKOUT }); assertTrue(before.meals.any { it.role == MealRole.RECOVERY })
        assertTrue(before.duringSessionCarbs > 0)
        val after = MealPlanEngine.plan(d.date, d, p, targets(), emptyList(), emptyList(), listOf(skippedBlock(ride)), now = noon, tc = T.tc)
        assertEquals(0, after.duringSessionCarbs); assertTrue(after.meals.all { it.role == MealRole.NORMAL })
        assertFalse(after.meals.any { it.isSynthetic }); assertEquals(1, after.sessions.size); assertTrue(after.sessions[0].isSkipped)
    }
    @Test fun testSkippingASessionTakesItOutOfTheDaysTargets() {
        val p = plan(); val d = day(); p.days.add(d)
        p.schedule.add(WorkoutScheduleEntry(weekday = d.date.swiftWeekday, name = "Threshold intervals", minutes = 90, hour = 17,
            category = WorkoutCategory.CARDIO, intensity = WorkoutIntensity.HARD))
        val live = p.sessions(d.date, T.zone); assertEquals(1, live.size)
        val training = AthleteEngine.targets(profile(), p, 2600.0, live)
        d.setWorkoutSkipped(live[0].skipKey, true)
        assertTrue(p.sessions(d.date, T.zone).isEmpty()); assertEquals(1, p.allSessions(d.date, T.zone).size)
        val rest = AthleteEngine.targets(profile(), p, 2600.0, p.sessions(d.date, T.zone))
        assertTrue(rest.calories < training.calories); assertTrue(rest.carbGrams < training.carbGrams); assertEquals(TrainingLoad.REST, rest.load)
    }
    @Test fun testLoggedWorkoutsCannotBeSkipped() {
        val logged = WorkoutLog(name = "Morning run", minutes = 45, category = WorkoutCategory.CARDIO, startHour = 6, startMinute = 30, createdAt = noon)
        assertFalse(TrainingSession.of(logged, T.zone).canBeSkipped); assertTrue(session(9).canBeSkipped)
    }
    @Test fun testUnskippingRestoresTheSession() {
        val p = plan(); val d = day(); p.days.add(d)
        p.schedule.add(WorkoutScheduleEntry(weekday = d.date.swiftWeekday, name = "Easy spin", minutes = 60, hour = 7))
        val key = p.sessions(d.date, T.zone)[0].skipKey
        d.setWorkoutSkipped(key, true); assertTrue(p.sessions(d.date, T.zone).isEmpty())
        d.setWorkoutSkipped(key, false); assertEquals(1, p.sessions(d.date, T.zone).size); assertFalse(d.hasDayShapeChanges)
    }
    @Test fun testProteinIsSpreadAcrossMealsRatherThanStacked() {
        val r = build(day(), plan(), targets(protein = 200)); val even = 200.0 / r.plannedMeals.size
        for (m in r.plannedMeals) { assertTrue(m.proteinGrams <= even * 1.5); assertTrue(m.proteinGrams >= even * 0.5) }
        assertEquals(200.0, r.plannedMeals.sumOf { it.proteinGrams }.toDouble(), 3.0)
    }
    @Test fun testLowIronMarksAMealToCarryIt() {
        val f = IronCoach.evaluate(LabResult(date = T.today, ferritin = 14.0), BiologicalSex.FEMALE, T.today)
        val d = day()
        val r = MealPlanEngine.plan(d.date, d, plan(), targets(), emptyList(), emptyList(), iron = f, now = noon, tc = T.tc)
        assertEquals(1, r.meals.count { it.isIronFocus })
    }
    @Test fun testHealthyIronDoesNotSteerAnything() {
        val f = IronCoach.evaluate(LabResult(date = T.today, ferritin = 90.0), BiologicalSex.FEMALE, T.today)
        val d = day()
        assertTrue(MealPlanEngine.plan(d.date, d, plan(), targets(), emptyList(), emptyList(), iron = f, now = noon, tc = T.tc).meals.none { it.isIronFocus })
    }

    private fun planWithMorningRun() = plan().also {
        it.schedule.add(WorkoutScheduleEntry(weekday = T.today.swiftWeekday, name = "Run", minutes = 45, hour = 9,
            category = WorkoutCategory.CARDIO, intensity = WorkoutIntensity.MODERATE))
    }
    private fun breakfast(time: Instant) = food("Eggs and toast", 500, 30, Meal.BREAKFAST, 45.0, 20.0, created = time).also { it.eatenAt = time }

    @Test fun testALoggedWorkoutTakesOverThePlannedSessionsTime() {
        val planned = TrainingSession("a", "Push Day", 45, 9, 0, WorkoutCategory.STRENGTH, WorkoutIntensity.MODERATE)
        val log = WorkoutLog(name = "push day", minutes = 60, category = WorkoutCategory.STRENGTH, intensity = WorkoutIntensity.HARD, startHour = 11, startMinute = 0, createdAt = noon)
        val (s, un) = TrainingSession.reconciled(listOf(planned), listOf(log), T.zone)
        assertEquals(11, s[0].hour); assertEquals(60, s[0].minutes); assertEquals(WorkoutIntensity.HARD, s[0].intensity)
        assertTrue(s[0].completed); assertEquals(9 * 60, s[0].rescheduledFrom); assertEquals(planned.skipKey, s[0].skipKey); assertTrue(un.isEmpty())
    }
    @Test fun testPairingFallsBackToTheSameKindOfTrainingAndLeavesTheRestAsBonus() {
        val lift = TrainingSession("a", "Push Day", 45, 9, 0, WorkoutCategory.STRENGTH, WorkoutIntensity.MODERATE)
        val upper = WorkoutLog(name = "Upper body", minutes = 50, category = WorkoutCategory.STRENGTH, startHour = 17, startMinute = 0, createdAt = noon)
        val walk = WorkoutLog(name = "Walk", minutes = 30, category = WorkoutCategory.CARDIO, startHour = 19, startMinute = 0, createdAt = noon)
        val (s, un) = TrainingSession.reconciled(listOf(lift), listOf(upper, walk), T.zone)
        assertEquals(17, s[0].hour); assertEquals(listOf("Walk"), un.map { it.name })
    }
    @Test fun testBreakfastBeforeALateWorkoutIsNotItsRecovery() {
        val p = planWithMorningRun(); val d = day()
        d.foods.add(breakfast(at(10)))
        d.workouts.add(WorkoutLog(name = "Run", minutes = 45, category = WorkoutCategory.CARDIO, startHour = 11, startMinute = 0, createdAt = noon))
        val r = MealPlanEngine.planFor(d.date, d, p, profile(), targets(), now = at(12), tc = T.tc)
        val run = r.sessions.first()
        assertEquals(11 * 60, run.minutesOfDay); assertTrue(run.session.completed)
        val eaten = r.meals.first { it.meal == Meal.BREAKFAST }
        assertEquals(10 * 60, eaten.minutesOfDay); assertNotEquals(MealRole.RECOVERY, eaten.role)
        assertFalse(r.meals.any { it.isSynthetic && it.minutesOfDay < 11 * 60 && it.role == MealRole.RECOVERY })
        assertTrue(r.meals.any { it.role == MealRole.RECOVERY && it.minutesOfDay >= 11 * 60 + 45 })
    }
    @Test fun testAnOverdueUnloggedSessionMovesToNow() {
        val p = planWithMorningRun(); val d = day(); d.foods.add(breakfast(at(10)))
        val r = MealPlanEngine.planFor(d.date, d, p, profile(), targets(), now = at(10, 30), tc = T.tc)
        val run = r.sessions.first()
        assertEquals(10 * 60 + 30, run.minutesOfDay); assertFalse(run.session.completed); assertEquals(9 * 60, run.session.rescheduledFrom)
        assertNotEquals(MealRole.RECOVERY, r.meals.firstOrNull { it.meal == Meal.BREAKFAST }?.role)
    }
    @Test fun testAStillUpcomingSessionStaysPut() {
        val r = MealPlanEngine.planFor(T.today, day(), planWithMorningRun(), profile(), targets(), now = at(8), tc = T.tc)
        assertEquals(9 * 60, r.sessions.first().minutesOfDay); assertNull(r.sessions.first().session.rescheduledFrom)
    }
    @Test fun testLoggingNowFilesUnderTheUneatenPlannedMeal() {
        val p = plan(); val d = day()
        assertEquals(Meal.MORNING_SNACK, Meal.suggested(10 * 60))
        assertEquals(Meal.BREAKFAST, p.suggestedMeal(d, at(10), T.tc))
        d.foods.add(breakfast(at(10)))
        assertEquals(Meal.LUNCH, p.suggestedMeal(d, at(12, 15), T.tc))
    }

    /** Dinner used to show twice, once as itself and once as pre-session fuel. */
    @Test fun aFullDayNeverSharesAMeal() {
        val p = plan(); p.mealSlots.forEach { it.enabled = true }
        Meal.entries.filter { m -> p.mealSlots.none { it.meal == m } }.forEach { p.mealSlots.add(MealSlot(meal = it, hour = it.typicalMinutesOfDay / 60, minute = 0)) }
        for (hour in listOf(5, 9, 14, 18, 20)) for (now in listOf(noon, at(21))) {
            val d = day(); d.foods.add(food("Pasta", 800, 40, Meal.DINNER, created = at(17, 30)))
            val r = build(d, p, targets(), listOf(session(hour)), now = now)
            assertEquals("session at $hour", r.meals.size, r.meals.map { it.meal }.toSet().size)
            assertTrue(r.meals.none { it.isSynthetic })
            assertTrue("someone has to do the job at $hour", hour == 5 || r.meals.any { it.role == MealRole.PRE_WORKOUT })
        }
    }

    @Test fun foodBeatsAnEarlierSkip() {
        val d = day(); d.setSkipped(Meal.BREAKFAST, true); d.foods.add(food("Eggs", 300, 20, Meal.BREAKFAST))
        val b = build(d, plan(), targets()).meals.first { it.meal == Meal.BREAKFAST }
        assertFalse(b.skipped); assertTrue(b.isLocked)
    }
}

class IronCoachTests {
    private fun labs(f: Double? = null, h: Double? = null, s: Double? = null, date: java.time.LocalDate = T.today) =
        LabResult(date = date, ferritin = f, hemoglobin = h, transferrinSaturation = s)
    private fun eval(l: LabResult?, sex: BiologicalSex = BiologicalSex.FEMALE) = IronCoach.evaluate(l, sex, T.today)

    @Test fun testNoIronMarkersMeansNoOpinion() { assertNull(eval(LabResult(date = T.today, ldl = 130.0))); assertNull(eval(null)) }
    @Test fun testFerritinBands() {
        assertEquals(IronCoach.Status.DEPLETED, eval(labs(12.0))?.status); assertEquals(IronCoach.Status.LOW, eval(labs(25.0))?.status)
        assertEquals(IronCoach.Status.WATCH, eval(labs(40.0))?.status); assertEquals(IronCoach.Status.STOCKED, eval(labs(80.0))?.status)
    }
    @Test fun testLowHemoglobinOverridesAReassuringFerritin() = assertEquals(IronCoach.Status.DEPLETED, eval(labs(90.0, 10.5))?.status)
    @Test fun testLowSaturationPullsABorderlineReadingDown() = assertEquals(IronCoach.Status.LOW, eval(labs(45.0, s = 14.0), BiologicalSex.MALE)?.status)
    @Test fun testNeverRecommendsSupplementing() {
        val f = eval(labs(10.0))!!
        val text = (f.actions + listOf(f.explanation, f.mealNote)).joinToString(" ").lowercase()
        assertTrue(text.contains("doctor")); assertFalse(text.contains("take an iron supplement")); assertFalse(text.contains("start supplementing"))
    }
    @Test fun testStaleResultsAreFlagged() {
        assertNotNull(eval(labs(15.0, date = T.today.minusMonths(18)))?.staleness); assertNull(eval(labs(15.0))?.staleness)
    }
    @Test fun testIronTargetsReflectSexAndTraining() {
        val w = IronCoach.dailyIronTargetMg(BiologicalSex.FEMALE, 30, false); val m = IronCoach.dailyIronTargetMg(BiologicalSex.MALE, 30, false)
        val a = IronCoach.dailyIronTargetMg(BiologicalSex.FEMALE, 30, true)
        assertTrue(w > m); assertTrue(a > w)
    }
}

class AthleteProteinTests {
    private fun profile() = UserProfile(createdAt = T.now, birthDate = T.today.minusYears(30), heightInches = 70.0,
        sex = BiologicalSex.MALE, activityLevel = ActivityLevel.MODERATE, mode = AppMode.ATHLETE)
    private fun plan(perPound: Boolean) = T.plan(startingWeight = 180.0, goalWeight = 180.0, pace = 0.0, protein = 180).also { it.proteinPerPoundTarget = perPound }

    @Test fun testProteinFloorIsOneGramPerPound() =
        assertEquals(180.0, AthleteEngine.targets(profile(), plan(true), 2600.0, emptyList()).proteinGrams.toDouble(), 1.0)
    @Test fun testFallsBackToTheLoadBandsWhenSwitchedOff() {
        val t = AthleteEngine.targets(profile(), plan(false), 2600.0, emptyList())
        assertTrue(t.proteinGrams < 180); assertEquals(180 * 0.45359237 * 1.6, t.proteinGrams.toDouble(), 2.0)
    }
    @Test fun testHardDaysAreNotCappedByIt() {
        val big = TrainingSession("big", "Long ride", 300, 7, 0, WorkoutCategory.CARDIO, WorkoutIntensity.HARD)
        assertTrue(AthleteEngine.targets(profile(), plan(true), 2600.0, listOf(big)).proteinGrams >= 180)
    }
}
