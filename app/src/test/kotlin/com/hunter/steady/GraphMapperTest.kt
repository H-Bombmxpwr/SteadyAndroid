package com.hunter.steady

import com.hunter.steady.data.db.GraphMapper
import com.hunter.steady.data.db.Rows
import com.hunter.steady.domain.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** Every model survives graph → rows → graph → rows unchanged (what the repository's diff and the Android backup rely on). */
class GraphMapperTest {
    private val now = Instant.parse("2026-11-28T18:00:00Z")
    private val today = LocalDate.of(2026, 11, 28)

    private fun fullGraph(): SteadyGraph {
        val p = Plan(createdAt = now, startDate = today.minusDays(10), startingWeight = 200.0, goalWeight = 180.0, paceLbsPerWeek = 1.0, proteinTargetGrams = 150)
        p.calorieBudgetOverride = 2100; p.preferredStores.add("Aldi"); p.dislikedFoods.add("Olives"); p.disabledGoalsRaw.add("photo")
        p.waterStep = 8.4535; p.macroGoals = MacroGoals(carbs = 200, days = mapOf(2 to MacroGoals.Day(calorieShift = 200)))
        p.trainingFeeds = listOf(TrainingFeedLink("Intervals", "https://intervals.icu/feed.ics", 5L)); p.ignoredHealthIDs.add("hc-1")
        p.updateFoodPlanning { it.copy(allergies = listOf("Peanuts"), householdPortions = 1.0) }
        val d = p.ensureDay(today); d.weight = 199.2; d.addWater(40.25); d.setMovedTime("meal:lunch", 780); d.takenSupplements.add("D3"); d.skippedMealsRaw.add("lunch"); d.bigMealRaw = "dinner"
        d.foods.add(FoodLog(name = "Eggs", calories = 140, proteinGrams = 12, grams = 100.0, meal = Meal.BREAKFAST, createdAt = now, eatenAt = now.minusSeconds(3600),
            planningOpID = "op-1", partialNutrition = true, facts = NutritionFacts(carbsGrams = 1.0, fatGrams = 10.0, ironMg = 1.8),
            portionUnit = "cup", portionUnitGrams = 180.0))
        d.foods.add(FoodLog(name = "Gel", calories = 100, proteinGrams = 0, createdAt = now, workoutKey = "lift|7:0|50"))
        val w = WorkoutLog(name = "Lift", minutes = 50, category = WorkoutCategory.STRENGTH, intensity = WorkoutIntensity.HARD, startHour = 7, startMinute = 15, createdAt = now, healthKitID = "hc-9", scheduledKey = "lift|7:0|50")
        w.sets.add(SetLog(exerciseName = "Barbell Squat", setIndex = 0, reps = 5, weightLbs = 225.0, createdAt = now, superset = "s1")); d.workouts.add(w)
        w.recordedCalories = 310; w.recordedMiles = 2.5; w.recordedHeartRate = 141; w.effort = 7; w.effortNote = "Good"
        d.photos.add(PhotoEntry(filename = "a.jpg", createdAt = now))
        val pr = WorkoutPreset(name = "Legs", category = WorkoutCategory.STRENGTH, createdAt = now, importFingerprint = "fp"); pr.exercises.add(PresetExercise(name = "Barbell Squat", repRangeLow = 5, repRangeHigh = 8, superset = "s1", restSeconds = 120)); p.presets.add(pr)
        p.schedule.add(WorkoutScheduleEntry(weekday = 2, name = "Legs", calendarEventID = "77"))
        p.supplements.add(Supplement(name = "D3", frequency = SupplementFrequency.WEEKLY, weekday = 4, createdAt = now))
        p.measurements.add(MeasurementLog(date = today, waist = 34.5)); p.labs.add(LabResult(date = today, ferritin = 22.0, a1c = 5.4))
        p.plannedWorkouts.add(PlannedWorkout(date = today, name = "Ride", source = "trainingpeaks", externalID = "uid-1", tss = 80.0, createdAt = now, workoutBuilt = true))
        p.sweatTests.add(SweatTest(date = now, preWeightLbs = 150.0, postWeightLbs = 148.5, fluidOunces = 16.0, minutes = 60, tempF = 70.0, createdAt = now))
        p.cycles.add(CycleEntry(startDate = today.minusDays(3), flow = CycleFlow.HEAVY, symptoms = mutableListOf("Cramps"), createdAt = now))
        p.ensureMealSchedule(); p.customExercises.add(CustomExercise(name = "Sled push", steps = mutableListOf("Push"), createdAt = now))
        val g = SteadyGraph(UserProfile(createdAt = now, birthDate = LocalDate.of(1990, 5, 1), heightInches = 70.0, sex = BiologicalSex.FEMALE,
            activityLevel = ActivityLevel.ACTIVE, mode = AppMode.ATHLETE, generalHealth = true, cycleTracking = true), p)
        val sm = SavedMeal.recipe("Chili", 4, ServingNutrition(500, 40, NutritionFacts(carbsGrams = 40.0), true),
            listOf(RecipeIngredient(name = "turkey", quantity = 900.0, unit = FoodBaseUnit.GRAMS, category = GroceryCategory.PROTEIN)), listOf("Cook"), now)
        g.savedMeals.add(sm)
        g.assignments.add(MealAssignment(date = today, meal = Meal.LUNCH, occurrenceKey = "slot-lunch", label = "Lunch", source = MealSourceKind.COOK,
            recipeUID = sm.uidRaw, title = "Chili", perServing = sm.servingNutrition, householdPortions = 1.0, createdAt = now))
        g.batches.add(PreparedBatch.create("Chili", sm.uidRaw, null, now, 4.0, 1.0, true, sm.servingNutrition, null))
        g.purchases.add(GroceryPurchase(key = "turkey", name = "turkey", quantity = 900.0, unit = FoodBaseUnit.GRAMS, price = 7.5, date = now))
        g.extras.add(GroceryExtra(name = "Coffee", createdAt = now))
        g.windows.add(MealPlanWindow(startDate = today, endDate = today.plusDays(4), meals = listOf(Meal.LUNCH), cookTimes = mapOf("lunch" to 1),
            alternatives = mapOf("x" to listOf(RecipeIdea(title = "Alt"))), createdAt = now))
        g.prepSessions.add(PrepSession(plannedDate = today, recipeUID = sm.uidRaw!!, title = "Chili", portions = 2.0, assignmentIDs = mutableListOf("a"), stepsDone = mutableListOf(0), createdAt = now))
        g.processedOps.add("widget-water-1")
        return g
    }

    @Test fun roundTripIsLossless() {
        val rows1 = GraphMapper.toRows(fullGraph()) { 1L }
        val rows2 = GraphMapper.toRows(GraphMapper.toGraph(rows1)) { 1L }
        val json = Json { encodeDefaults = true }
        assertEquals(json.encodeToString(Rows.serializer(), rows1), json.encodeToString(Rows.serializer(), rows2))
        assertEquals(28, rows1.days.size + 27) // one day; every table populated below
        listOf(rows1.profiles, rows1.plans, rows1.days, rows1.workouts, rows1.foods, rows1.photos, rows1.presets, rows1.presetExercises, rows1.sets,
            rows1.schedule, rows1.supplements, rows1.measurements, rows1.labs, rows1.savedMeals, rows1.savedMealItems, rows1.planned, rows1.sweat,
            rows1.cycles, rows1.slots, rows1.customExercises, rows1.assignments, rows1.sessions, rows1.batches, rows1.purchases, rows1.extras,
            rows1.windows, rows1.processed).forEach { assertTrue("every table populated", it.isNotEmpty()) }
    }

    @Test fun unknownFieldsAreNotZeroAndNullsStayNull() {
        val g = GraphMapper.toGraph(GraphMapper.toRows(fullGraph()) { 1L })
        val f = g.plan!!.days.single().foods.single { it.name == "Eggs" }
        assertTrue(f.partialNutrition); assertEquals(1.8, f.facts.ironMg, 0.0)
        assertNull(g.plan!!.labs.single().ldl)
        assertEquals(listOf("Peanuts"), g.plan!!.foodPlanning.allergies)
        assertEquals(500, g.assignments.single().perServing.calories); assertEquals(1.0, g.assignments.single().householdPortions, 0.0)
    }

    @Test fun whatSchema4AddedSurvives() {
        val p = GraphMapper.toGraph(GraphMapper.toRows(fullGraph()) { 1L }).plan!!; val d = p.days.single(); val w = d.workouts.single()
        assertEquals(8.4535, p.waterStep, 1e-9); assertEquals(40.25, d.water, 1e-9); assertEquals(780, d.movedTime("meal:lunch"))
        assertEquals(200, p.macroGoals.carbs); assertEquals(200, p.macroGoals.day(2).calorieShift); assertEquals("Intervals", p.trainingFeeds.single().name); assertEquals(listOf("hc-1"), p.ignoredHealthIDs)
        assertEquals(310, w.recordedCalories); assertEquals(2.5, w.recordedMiles!!, 0.0); assertEquals(141, w.recordedHeartRate); assertEquals(7, w.effort); assertEquals("Good", w.effortNote); assertEquals("s1", w.sets.single().superset)
        assertEquals("lift|7:0|50", d.foods.single { it.name == "Gel" }.workoutKey)
        val pr = p.presets.first { it.name == "Legs" }; assertEquals("fp", pr.importFingerprint); assertEquals(120, pr.exercises.single().restSeconds); assertEquals("s1", pr.exercises.single().superset)
        assertTrue(p.plannedWorkouts.single().workoutBuilt)
    }

    @Test fun portionUnitSurvivesRoundTrip() {
        val f = GraphMapper.toGraph(GraphMapper.toRows(fullGraph()) { 1L }).plan!!.days.single().foods.single { it.name == "Eggs" }
        assertEquals("cup", f.portionUnit); assertEquals(180.0, f.portionUnitGrams!!, 0.0)
    }

    /** Schema v2 added two nullable columns; a v1 backup (no such keys) must decode and re-encode byte-for-byte, or its checksum fails. */
    @Test fun v1BackupFoodRowsKeepTheirChecksum() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val v1 = """{"id":"f","dayId":"d","name":"Eggs","calories":140,"proteinGrams":12,"grams":100.0,"source":"custom","density":null,"mealRaw":"breakfast",""" +
            """"favorite":false,"createdAt":0,"eatenAt":null,"planningOpID":null,"partialNutrition":false,"carbsGrams":1.0,"fatGrams":10.0,""" +
            """"saturatedFatGrams":0.0,"transFatGrams":0.0,"cholesterolMg":0.0,"sodiumMg":0.0,"fiberGrams":0.0,"sugarGrams":0.0,""" +
            """"addedSugarGrams":0.0,"potassiumMg":0.0,"calciumMg":0.0,"ironMg":0.0}"""
        val row = json.decodeFromString(com.hunter.steady.data.db.FoodLogEntity.serializer(), v1)
        assertNull(row.portionUnit)
        assertEquals(v1, json.encodeToString(com.hunter.steady.data.db.FoodLogEntity.serializer(), row))
    }
}
