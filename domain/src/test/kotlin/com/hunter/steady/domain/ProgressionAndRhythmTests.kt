package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Port of 75Tests/ProgressionTests.swift. */
class ProgressionTests {
    private fun session(vararg sets: Pair<Int, Double?>) = Progression.Session(T.today, sets.map { Progression.LoggedSet(it.first, it.second) })
    private val db by lazy { ExerciseDatabase.parse(File("../app/src/main/assets/Exercises.json").readText()) }

    @Test fun testAllSetsHitGoesUpByTheIncrement() {
        val s = Progression.suggest(3, 8, 135.0, 5.0, last = session(8 to 135.0, 8 to 135.0, 9 to 135.0))
        assertEquals(Progression.Verdict.Ready, s.verdict); assertEquals(140.0, s.weight!!, 0.0); assertEquals(8, s.reps)
    }
    @Test fun testMissedSetsHold() {
        val s = Progression.suggest(3, 8, 135.0, 5.0, last = session(8 to 135.0, 6 to 135.0, 5 to 135.0))
        assertEquals(Progression.Verdict.NotYet(1), s.verdict); assertEquals(135.0, s.weight!!, 0.0)
    }
    @Test fun testLighterSetsDontCount() =
        assertEquals(Progression.Verdict.NotYet(1), Progression.suggest(2, 8, 135.0, 5.0, last = session(8 to 135.0, 8 to 115.0)).verdict)
    @Test fun testBodyweightAddsARep() {
        val s = Progression.suggest(3, 10, null, 5.0, last = session(10 to null, 10 to null, 12 to null))
        assertEquals(Progression.Verdict.Ready, s.verdict); assertNull(s.weight); assertEquals(11, s.reps)
    }
    @Test fun testNoHistory() = assertEquals(Progression.Verdict.NoHistory, Progression.suggest(3, 8, 100.0, 5.0, last = null).verdict)
    @Test fun testLowerBodyGetsTheBiggerJump() {
        assertEquals(10.0, Progression.defaultIncrement(db.byName("Barbell Squat")), 0.0)
        assertEquals(5.0, Progression.defaultIncrement(db.byName("Barbell Curl")), 0.0)
    }
    @Test fun testEveryBundledExerciseHasPhotos() {
        assertTrue(db.exercises.size > 800); assertTrue(db.exercises.all { it.photoURLs.size == 2 })
    }
    @Test fun testLevelUpNames() {
        assertEquals("Push Day 2", Progression.nextName("Push Day", emptySet()))
        assertEquals("Push Day 4", Progression.nextName("Push Day 2", setOf("Push Day 3")))
    }
    @Test fun testInsideTheRangeAddsReps() {
        val s = Progression.suggest(3, 8, 135.0, 5.0, 8..12, last = session(8 to 135.0, 8 to 135.0, 8 to 135.0))
        assertEquals(Progression.Verdict.Ready, s.verdict); assertEquals(135.0, s.weight!!, 0.0); assertEquals(9, s.reps)
    }
    @Test fun testBeatingTheTargetJumpsToWhatYouDid() {
        val s = Progression.suggest(3, 8, 135.0, 5.0, 8..12, last = session(11 to 135.0, 10 to 135.0, 10 to 135.0))
        assertEquals(11, s.reps); assertEquals(135.0, s.weight!!, 0.0)
    }
    @Test fun testTopOfTheRangeAddsWeightAndDropsToTheBottom() {
        val s = Progression.suggest(3, 12, 135.0, 5.0, 8..12, last = session(12 to 135.0, 12 to 135.0, 12 to 135.0))
        assertEquals(Progression.Verdict.Ready, s.verdict); assertEquals(140.0, s.weight!!, 0.0); assertEquals(8, s.reps)
    }
    @Test fun testTopOfTheRangeWithoutDroppingKeepsTheReps() {
        val s = Progression.suggest(3, 12, 135.0, 5.0, 8..12, dropToBottom = false, last = session(12 to 135.0, 12 to 135.0, 12 to 135.0))
        assertEquals(140.0, s.weight!!, 0.0); assertEquals(12, s.reps)
    }
    @Test fun testMissingTheTargetInsideTheRangeHolds() {
        val s = Progression.suggest(3, 10, 135.0, 5.0, 8..12, last = session(10 to 135.0, 9 to 135.0, 8 to 135.0))
        assertEquals(Progression.Verdict.NotYet(1), s.verdict); assertEquals(10, s.reps)
    }
    @Test fun testBodyweightAtTheTopStaysPut() {
        val s = Progression.suggest(3, 15, null, 5.0, 10..15, last = session(15 to null, 15 to null, 16 to null))
        assertNull(s.weight); assertEquals(15, s.reps)
    }
    /** Suggestions never rewrite past sets (spec §3.6). */
    @Test fun suggestingDoesNotMutateHistory() {
        val p = T.plan(); val d = DayLog(date = T.today); p.days.add(d)
        val w = WorkoutLog(name = "Lift", minutes = 30, createdAt = T.now); d.workouts.add(w)
        w.sets.add(SetLog(exerciseName = "Barbell Squat", reps = 5, weightLbs = 100.0, createdAt = T.now))
        val ex = PresetExercise(name = "Barbell Squat", sets = 1, reps = 5, weightLbs = 100.0)
        val s = Progression.suggest(ex, p, db)
        assertEquals(110.0, s.weight!!, 0.0); assertEquals(100.0, w.sets[0].weightLbs!!, 0.0); assertEquals(100.0, ex.weightLbs!!, 0.0)
    }
}

/** Port of 75Tests/EatingRhythmTests.swift. */
class EatingRhythmTests {
    private fun day(offset: Int) = DayLog(date = T.today.plusDays(offset.toLong()))
    private fun add(d: DayLog, name: String, hour: Int, minute: Int = 0, calories: Int = 500, protein: Int = 30,
                    meal: Meal = Meal.LUNCH, facts: NutritionFacts = NutritionFacts()) {
        val f = FoodLog(name = name, calories = calories, proteinGrams = protein, meal = meal, createdAt = T.now, facts = facts)
        f.setEatenTime(hour * 60 + minute, d.date, T.tc); d.foods.add(f)
    }
    private val z = T.zone

    @Test fun testAMealsAverageTimeComesFromWhenItWasEaten() {
        val d1 = day(-2); val d2 = day(-1); val d3 = day(0)
        add(d1, "Lunch", 12, 30); add(d2, "Lunch", 13, 0); add(d3, "Lunch", 13, 30)
        val l = EatingRhythm.timings(listOf(d1, d2, d3), z).first { it.meal == Meal.LUNCH }
        assertEquals(13 * 60, l.averageMinutesOfDay); assertEquals(3, l.daysLogged); assertEquals(500, l.averageCalories)
        assertEquals(30, l.averageProtein); assertEquals(20, l.swingMinutes)
    }
    @Test fun testDaysWithoutTheMealAreNotAveragedIn() {
        val d1 = day(-1); val d2 = day(0)
        add(d1, "Eggs", 7, calories = 600, protein = 40, meal = Meal.BREAKFAST); add(d2, "Just lunch", 12, calories = 700)
        val t = EatingRhythm.timings(listOf(d1, d2), z)
        val b = t.first { it.meal == Meal.BREAKFAST }
        assertEquals(1, b.daysLogged); assertEquals(600, b.averageCalories); assertEquals(listOf(Meal.BREAKFAST, Meal.LUNCH), t.map { it.meal })
    }
    @Test fun testMealsNeverEatenAreAbsent() {
        val d = day(0); add(d, "Dinner", 19, meal = Meal.DINNER)
        assertEquals(listOf(Meal.DINNER), EatingRhythm.timings(listOf(d), z).map { it.meal })
    }
    @Test fun testCaloriesLandInTheBucketTheyWereEatenIn() {
        val d = day(0)
        add(d, "Breakfast", 7, calories = 400, protein = 25, meal = Meal.BREAKFAST, facts = NutritionFacts(carbsGrams = 40.0, fatGrams = 10.0))
        add(d, "Late dinner", 21, calories = 800, protein = 50, meal = Meal.DINNER, facts = NutritionFacts(carbsGrams = 60.0, fatGrams = 30.0))
        val b = EatingRhythm.byTimeOfDay(listOf(d), z, 2)
        assertEquals(12, b.size)
        val m = b.first { it.startMinutes == 6 * 60 }; val n = b.first { it.startMinutes == 20 * 60 }
        assertEquals(160.0, m.carbCalories, 0.01); assertEquals(100.0, m.proteinCalories, 0.01); assertEquals(90.0, m.fatCalories, 0.01)
        assertEquals(240.0, n.carbCalories, 0.01); assertEquals(2, b.count { it.totalCalories > 0 })
    }
    @Test fun testFoodWithNoMacroPanelStillShowsAsEnergy() {
        val d = day(0); add(d, "Mystery pastry", 15, calories = 300, protein = 0, meal = Meal.AFTERNOON_SNACK)
        val b = EatingRhythm.byTimeOfDay(listOf(d), z).first { it.startMinutes == 14 * 60 }
        assertEquals(300.0, b.unattributedCalories, 0.01); assertEquals(300.0, b.totalCalories, 0.01)
    }
    @Test fun testBucketsAverageOverLoggingDaysOnly() {
        val d1 = day(-1); val d2 = day(0); val empty = day(-2)
        add(d1, "Lunch", 12, calories = 600, protein = 40); add(d2, "Lunch", 12, calories = 400, protein = 20)
        assertEquals(500.0, EatingRhythm.byTimeOfDay(listOf(empty, d1, d2), z).first { it.startMinutes == 12 * 60 }.loggedCalories, 0.01)
    }
    @Test fun testWindowAveragesFirstAndLastFood() {
        val d1 = day(-1); val d2 = day(0)
        add(d1, "Toast", 8, meal = Meal.BREAKFAST); add(d1, "Dinner", 19, meal = Meal.DINNER)
        add(d2, "Breakfast", 6, meal = Meal.BREAKFAST); add(d2, "Dinner", 21, meal = Meal.DINNER)
        val w = EatingRhythm.window(listOf(d1, d2), z)!!
        assertEquals(7 * 60, w.averageFirstMinutes); assertEquals(20 * 60, w.averageLastMinutes); assertEquals(13.0, w.hours, 0.01); assertEquals(2, w.daysCounted)
    }
    @Test fun testShareAfterAnHourCountsOnlyWhatCameAfterIt() {
        val d = day(0); add(d, "Lunch", 12, calories = 600); add(d, "Late snack", 22, calories = 400, meal = Meal.DESSERT)
        assertEquals(0.4, EatingRhythm.shareAfter(20, listOf(d), z)!!, 0.001); assertNull(EatingRhythm.shareAfter(20, listOf(day(-5)), z))
    }
}

/** WidgetLayoutTests from DailyGoalTests.swift. */
class WidgetLayoutTests {
    @Test fun testDefaultsFollowTrackedGoals() {
        assertEquals(listOf(WidgetMetric.CALORIES), WidgetLayout.defaults(WidgetSize.SMALL, null))
        assertEquals(listOf(WidgetMetric.CALORIES, WidgetMetric.PROTEIN, WidgetMetric.WATER), WidgetLayout.defaults(WidgetSize.MEDIUM, null))
        assertEquals(listOf(WidgetMetric.PROTEIN, WidgetMetric.WEIGHT, WidgetMetric.CARBS), WidgetLayout.defaults(WidgetSize.MEDIUM, listOf("protein", "photo")))
        assertEquals(6, WidgetLayout.defaults(WidgetSize.LARGE, null).size)
    }
}
