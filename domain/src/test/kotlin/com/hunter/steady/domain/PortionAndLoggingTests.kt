package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test

class PortionTests {
    @Test fun parsesCountedServingWithGrams() {
        val s = Portions.parseServing("1 tortilla (45 g)")!!
        assertEquals(45.0, s.grams!!, 1e-9)
        assertEquals("tortilla", Portions.unitLabel(PortionUnit.SERVING, s))
        assertNull(s.gramsPerCup)
    }

    @Test fun servingQuantityWinsOverText() {
        val s = Portions.parseServing("2 slices", 56.0, "g")!!
        assertEquals(56.0, s.grams!!, 1e-9)
        assertEquals("serving", Portions.unitLabel(PortionUnit.SERVING, s)) // 2 slices is not "1 slice"
    }

    @Test fun volumeServingGivesCupConversion() {
        val s = Portions.parseServing("1/4 cup (45 g)")!!
        assertEquals(180.0, s.gramsPerCup!!, 1e-9)
        assertEquals(PortionUnit.CUP, Portions.defaultUnit("Long grain white rice", Portions.units(s, false), null))
        assertEquals(90.0, Portions.grams(0.5, PortionUnit.CUP, s)!!, 1e-9)
    }

    @Test fun defaultsToOneServingNotHundredGrams() {
        val item = FoodItem("Flour tortilla", kcal100 = 300.0, protein100 = 8.0, fat100 = 7.0, carbs100 = 50.0, portionDescription = "1 tortilla (45 g)", portionGrams = 45.0)
        val units = Portions.units(item.serving, item.servingOnly)
        val unit = Portions.defaultUnit(item.name, units, null)
        assertEquals(PortionUnit.SERVING, unit)
        assertEquals(45.0, Portions.grams(Portions.defaultAmount(unit), unit, item.serving)!!, 1e-9)
    }

    @Test fun meatDefaultsToOuncesAndRememberedUnitWins() {
        val units = Portions.units(null, false)
        assertEquals(PortionUnit.OUNCE, Portions.defaultUnit("Chicken breast", units, null))
        assertEquals(PortionUnit.GRAM, Portions.defaultUnit("Chicken breast", units, PortionUnit.GRAM))
        assertEquals(PortionUnit.GRAM, Portions.defaultUnit("Apple", units, null))
        assertEquals(4 * Portions.GRAMS_PER_OUNCE, Portions.grams(4.0, PortionUnit.OUNCE, null)!!, 1e-9)
    }

    @Test fun switchingUnitsConvertsTheAmount() {
        val s = Portions.Serving("1 tortilla", 45.0)
        assertEquals(90.0, Portions.convert(2.0, PortionUnit.SERVING, PortionUnit.GRAM, s), 1e-9)
        assertEquals(1.6, Portions.convert(45.0, PortionUnit.GRAM, PortionUnit.OUNCE, s), 1e-9)
    }

    private fun reopen(log: FoodLog, remembered: PortionUnit? = null): Pair<PortionUnit, Double>? {
        val item = FoodItem.from(log)
        return Portions.lastPortion(log, Portions.units(item.serving, item.servingOnly), item.serving, remembered)
    }

    @Test fun pickerReopensOnTheLastLoggedAmount() {
        val oz = Portions.LoggedUnit("oz", Portions.GRAMS_PER_OUNCE)
        fun log(grams: Double, unit: Portions.LoggedUnit?) = FoodLog(name = "Cheez-it", calories = 213, proteinGrams = 3, grams = grams, createdAt = T.now,
            portionUnit = unit?.label, portionUnitGrams = unit?.grams)
        assertEquals(PortionUnit.OUNCE to 1.5, reopen(log(42.5, oz)))
        assertEquals(PortionUnit.OUNCE to 1.5, reopen(log(42.5, null), PortionUnit.OUNCE)) // unit only remembered by name
        assertEquals(PortionUnit.GRAM to 42.5, reopen(log(42.5, null), PortionUnit.GRAM))
        assertEquals(PortionUnit.SERVING to 1.0, reopen(log(42.5, null)))
        assertEquals(PortionUnit.CUP to 1.0 / 3, reopen(log(60.0, Portions.LoggedUnit("cup", 180.0))))
        assertNull(reopen(FoodLog(name = "Mystery bar", calories = 210, proteinGrams = 12, createdAt = T.now)))
    }

    @Test fun foodsLoggedByThePieceReopenAsPieces() {
        val log = FoodLog(name = "Tortilla", calories = 280, proteinGrams = 8, grams = 90.0, createdAt = T.now, portionUnit = "tortilla", portionUnitGrams = 45.0)
        val item = FoodItem.from(log)
        assertEquals("tortilla", Portions.unitLabel(PortionUnit.SERVING, item.serving))
        assertEquals(PortionUnit.SERVING to 2.0, reopen(log))
        assertEquals(280, item.calories(90.0))
        log.portionUnit = "serving"
        assertEquals("serving", Portions.unitLabel(PortionUnit.SERVING, FoodItem.from(log).serving))
        assertEquals(PortionUnit.SERVING to 2.0, reopen(log))
    }

    @Test fun lastLoggedIsTheNewestEntryByName() {
        val plan = T.plan()
        plan.ensureDay(T.today).foods.add(FoodLog(name = "cheez-it ", calories = 213, proteinGrams = 3, grams = 42.5, createdAt = T.now))
        plan.ensureDay(T.today.minusDays(1)).foods.add(FoodLog(name = "Cheez-it", calories = 100, proteinGrams = 1, grams = 20.0, createdAt = T.now.minusSeconds(86400)))
        assertEquals(42.5, plan.lastLogged("Cheez-it")!!.grams!!, 0.0)
        assertNull(plan.lastLogged("Goldfish"))
    }

    @Test fun relogOfServingOnlyEntryKeepsNoGrams() {
        val log = FoodLog(name = "Mystery bar", calories = 210, proteinGrams = 12, createdAt = T.now)
        val item = FoodItem.from(log)
        assertTrue(item.servingOnly)
        val half = item.toLog(Portions.grams(0.5, PortionUnit.SERVING, item.serving)!!, null, "off", T.now)
        assertEquals(105, half.calories); assertEquals(6, half.proteinGrams); assertNull(half.grams)
    }
}

class MyFoodsTests {
    @Test fun customFoodSavesOnceAndStaysOutOfTheLibrary() {
        val g = SteadyGraph(plan = T.plan())
        MyFoods.save(g, "Tortilla", "tortilla", 45.0, 140, 4, NutritionFacts(carbsGrams = 24.0), false, T.now)
        MyFoods.save(g, "tortilla ", "tortilla", 45.0, 150, 4, NutritionFacts(carbsGrams = 24.0), false, T.now)
        assertEquals(1, MyFoods.all(g).size)
        val m = MyFoods.all(g).single()
        assertFalse(m.inLibrary)
        assertEquals("1 tortilla", m.notes)
        val item = MyFoods.toFoodItem(m)!!
        assertEquals(150, item.calories(45.0))
        assertEquals("tortilla", Portions.unitLabel(PortionUnit.SERVING, item.serving))
    }

    @Test fun duplicateSavedMealIsDetected() {
        val g = SteadyGraph(plan = T.plan())
        val foods = listOf(FoodLog(name = "Eggs", calories = 140, proteinGrams = 12, createdAt = T.now), FoodLog(name = "Toast", calories = 90, proteinGrams = 3, createdAt = T.now))
        assertNull(SavedMeals.duplicateOf(g, foods))
        g.savedMeals.add(SavedMeal(name = "Breakfast", createdAt = T.now).also { m -> foods.forEachIndexed { i, f -> m.items.add(SavedMealItem.of(f, i)) } })
        assertNotNull(SavedMeals.duplicateOf(g, foods.reversed()))
        assertEquals("Breakfast 2", SavedMeals.uniqueName(g, "Breakfast"))
    }
}

class WorkoutLoggingTests {
    private fun preset() = WorkoutPreset(name = "Push Day", createdAt = T.now).apply {
        exercises.add(PresetExercise(name = "Bench Press", orderIndex = 0, sets = 3, reps = 8, weightLbs = 135.0))
    }

    @Test fun preloadsTargetsAndDetectsChanges() {
        val plan = T.plan(); val p = preset(); plan.presets.add(p)
        val sets = WorkoutLogging.plannedSets(p, plan, null, T.now)
        assertEquals(3, sets.size); assertTrue(sets.all { it.reps == 8 && it.weightLbs == 135.0 })
        assertTrue(WorkoutLogging.changes(p, sets).isEmpty())
        val edited = sets.map { SetLog(it.id, it.exerciseName, it.setIndex, 10, it.weightLbs, it.createdAt) }
        assertEquals(listOf("Bench Press: 3×8 @ 135 lb → 3×10 @ 135 lb"), WorkoutLogging.changes(p, edited))
        WorkoutLogging.saveToPreset(p, edited)
        assertEquals(10, p.exercises.single().reps)
    }

    @Test fun scheduledSessionNameFindsPreset() {
        val plan = T.plan(); plan.presets.add(preset())
        assertEquals("Push Day", WorkoutLogging.presetFor("push day ", plan)?.name)
        assertNull(WorkoutLogging.presetFor("Long Run", plan))
    }
}

class MoveFoodsTests {
    @Test fun movedFoodsJoinTheMealAfterItsItems() {
        val day = DayLog(date = T.today)
        val tc = T.tc
        fun food(n: String, meal: Meal, min: Int) = FoodLog(name = n, calories = 100, proteinGrams = 5, meal = meal, createdAt = T.now).also { it.setEatenTime(min, T.today, tc); day.foods.add(it) }
        val eggs = food("Eggs", Meal.BREAKFAST, 450); val toast = food("Toast", Meal.BREAKFAST, 451)
        food("Rice", Meal.DINNER, 1110)
        day.moveFoods(setOf(eggs.id, toast.id), Meal.DINNER, 1110, tc)
        assertEquals(listOf("Rice", "Eggs", "Toast"), day.foods(Meal.DINNER).map { it.name })
        assertEquals(1111, eggs.minutesOfDay(tc.zone)); assertTrue(day.foods(Meal.BREAKFAST).isEmpty())
    }

    @Test fun movingIntoAnEmptyMealUsesItsScheduledTime() {
        val day = DayLog(date = T.today)
        val f = FoodLog(name = "Yogurt", calories = 120, proteinGrams = 15, meal = Meal.BREAKFAST, createdAt = T.now).also { day.foods.add(it) }
        day.moveFoods(setOf(f.id), Meal.AFTERNOON_SNACK, 930, T.tc)
        assertEquals(Meal.AFTERNOON_SNACK, f.meal); assertEquals(930, f.minutesOfDay(T.zone))
    }
}

class TransferFoodsTests {
    @Test fun copyToTomorrowKeepsTheOriginal() {
        val plan = T.plan(); val today = plan.ensureDay(T.today)
        val f = FoodLog(name = "Chicken", calories = 200, proteinGrams = 30, meal = Meal.LUNCH, createdAt = T.now).also { today.foods.add(it) }
        assertEquals(1, plan.transferFoods(T.today, setOf(f.id), T.today.plusDays(1), Meal.DINNER, copy = true, tc = T.tc))
        assertEquals(1, plan.dayLog(T.today)!!.foods.size)
        val c = plan.dayLog(T.today.plusDays(1))!!.foods(Meal.DINNER).single()
        assertNotEquals(f.id, c.id); assertEquals(200, c.calories); assertEquals(Meal.LUNCH, f.meal)
    }

    @Test fun moveToAnotherDayRemovesItFromTheFirst() {
        val plan = T.plan(); val today = plan.ensureDay(T.today)
        val f = FoodLog(name = "Oats", calories = 150, proteinGrams = 5, meal = Meal.BREAKFAST, createdAt = T.now).also { today.foods.add(it) }
        plan.transferFoods(T.today, setOf(f.id), T.today.plusDays(1), Meal.BREAKFAST, copy = false, tc = T.tc)
        assertTrue(plan.dayLog(T.today)!!.foods.isEmpty())
        assertEquals(f.id, plan.dayLog(T.today.plusDays(1))!!.foods.single().id)
    }

    @Test fun loggedUnitIsStoredAndReadBackAsAmount() {
        val item = FoodItem("Uncooked jasmine rice", kcal100 = 355.0, protein100 = 7.0, fat100 = 0.0, carbs100 = 80.0, portionDescription = "1/4 cup (45 g)")
        val unit = Portions.loggedUnit(PortionUnit.CUP, item.serving)!!
        assertEquals("cup", unit.label); assertEquals(180.0, unit.grams, 1e-9)
        val log = item.toLog(Portions.grams(1.0 / 3, PortionUnit.CUP, item.serving)!!, Meal.DINNER, "off", java.time.Instant.EPOCH, unit)
        assertEquals(1.0 / 3, log.portionAmount!!, 1e-9)                // shows as ⅓ cup, not 60 g
        assertNull(Portions.loggedUnit(PortionUnit.GRAM, item.serving))   // grams is the default, nothing stored
        assertEquals("cup", log.copyLog().portionUnit)                    // re-log keeps the unit
        // Re-logging from that entry still offers cups.
        assertTrue(PortionUnit.CUP in Portions.units(FoodItem.from(log).serving, false))
    }

    @Test fun servingOnlyFoodsStoreNoUnit() {
        val item = FoodItem("Quick bowl", kcal100 = 500.0, protein100 = 20.0, fat100 = 10.0, carbs100 = 60.0, servingOnly = true)
        val log = item.toLog(100.0, null, "custom", java.time.Instant.EPOCH, Portions.loggedUnit(PortionUnit.SERVING, item.serving))
        assertNull(log.grams); assertNull(log.portionUnit); assertNull(log.portionAmount)
    }
}
