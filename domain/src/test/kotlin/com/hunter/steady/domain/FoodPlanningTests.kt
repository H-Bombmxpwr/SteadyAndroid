package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

/** Port of 75Tests/FoodPlanningTests.swift (deterministic store/grocery/prep cases). */
class FoodPlanningTests {
    private val tc = T.tc
    private val today get() = tc.today()
    private val tomorrow get() = today.plusDays(1)
    private val g = SteadyGraph(plan = T.plan(startingWeight = 180.0, goalWeight = 170.0, protein = 140))
    private val plan: Plan get() = g.plan!!
    private val store: FoodPlanningStore get() = FoodPlanningStore(g, tc)

    private fun chili(freezes: Boolean = true): SavedMeal {
        val r = SavedMeal.recipe("Turkey Chili", 4, ServingNutrition(500, 40, nutritionMacros(40.0, 15.0, 10.0), true), listOf(
            RecipeIngredient(name = "ground turkey", quantity = 900.0, unit = FoodBaseUnit.GRAMS, category = GroceryCategory.PROTEIN),
            RecipeIngredient(name = "Yellow onions, diced", quantity = 2.0, unit = FoodBaseUnit.COUNT, category = GroceryCategory.PRODUCE),
            RecipeIngredient(name = "dry rice", quantity = 800.0, unit = FoodBaseUnit.GRAMS, category = GroceryCategory.GRAINS),
            RecipeIngredient(name = "chili powder", quantity = null, unit = FoodBaseUnit.COUNT, category = GroceryCategory.SPICES)),
            listOf("Brown the turkey.", "Simmer everything."), T.now)
        r.freezes = freezes; r.activeMinutes = 25; g.savedMeals.add(r); return r
    }
    private fun planned(r: SavedMeal, on: java.time.LocalDate, meal: Meal = Meal.LUNCH, servings: Double = 1.0, household: Double = 0.0): MealAssignment {
        val c = store.choice(r, servings).also { it.servings = servings }
        return store.assign(c, on, meal, FoodOccurrence.key(meal), meal.label, household = household)
    }

    @Test fun testPlanningTomorrowChangesNothingToday() {
        val day = plan.ensureDay(today); planned(chili(), tomorrow)
        assertEquals(0, day.totalCalories); assertTrue(day.foods.isEmpty()); assertFalse(day.hasActivity)
        assertNull(plan.dayLog(tomorrow)?.foods?.firstOrNull())
    }
    @Test fun testLoggingOneServingOfAFourServingRecipeCountsOneServing() {
        val a = planned(chili(), today); store.log(a)
        val day = plan.dayLog(today)!!
        assertEquals(500, day.foodCalories); assertEquals(40, day.foodProtein); assertTrue(day.foods.all { it.partialNutrition })
    }
    @Test fun testCookingForTwoDoublesShoppingButNotIntake() {
        val a = planned(chili(), tomorrow, household = 1.0)
        val turkey = store.groceryLines().first { it.key == "ground turkey" }
        assertEquals(450.0, turkey.needed[FoodBaseUnit.GRAMS] ?: 0.0, 0.1)
        val batch = store.completeSession(store.openSessions().first(), 2.0)
        store.log(a)
        assertEquals(500, plan.dayLog(tomorrow)?.foodCalories); assertEquals(0.0, batch.remaining, 0.01)
    }
    @Test fun testDoubleLogDoesNotDuplicate() {
        val a = planned(chili(), today)
        assertEquals(store.log(a), store.log(a)); assertEquals(1, plan.dayLog(today)?.foods?.size)
    }
    @Test fun testUndoPutsThePortionBackAndRemovesTheLog() {
        val a = planned(chili(), today)
        val batch = store.completeSession(store.openSessions().first(), 4.0, T.now)
        assertEquals(4.0, batch.remaining, 0.0); store.log(a); assertEquals(3.0, batch.remaining, 0.0)
        store.undoLog(a); assertEquals(4.0, batch.remaining, 0.0); assertEquals(0, plan.dayLog(today)?.foods?.size); assertEquals(AssignmentStatus.PLANNED, a.status)
    }
    @Test fun testDeletedLogIsReportedNotSilentlyRestored() {
        val a = planned(chili(), today); store.log(a)
        val day = plan.dayLog(today)!!; day.removeFood(day.foods[0].id)
        assertFalse(store.logStillExists(a)); assertEquals(Readiness.State.LOGGED, store.readiness(a).state)
        assertTrue(store.readiness(a).line.contains("removed"))
    }
    @Test fun testSomeoneElseEatingReducesInventoryNotNutrition() {
        val a = planned(chili(), tomorrow)
        val batch = store.completeSession(store.openSessions().first(), 4.0)
        store.release(a, AssignmentStatus.ATE_ELSE, someoneElseAte = true)
        assertEquals(3.0, batch.remaining, 0.0); assertEquals(0, plan.dayLog(tomorrow)?.foodCalories ?: 0)
    }
    @Test fun testTwoSnackOccurrencesStaySeparate() {
        val r = chili(); planned(r, tomorrow, Meal.MORNING_SNACK, 0.5); planned(r, tomorrow, Meal.AFTERNOON_SNACK, 0.75)
        val both = store.assignments(tomorrow); assertEquals(2, both.size); assertEquals(2, both.map { it.occurrenceKey }.toSet().size)
    }
    @Test fun testSameRecipeDifferentPortionsDoesNotMutateRecipe() {
        val r = chili(); val big = planned(r, tomorrow, servings = 1.5); val small = planned(r, today.plusDays(2), servings = 0.75)
        assertEquals(750, big.portionNutrition.calories); assertEquals(375, small.portionNutrition.calories); assertEquals(500, r.caloriesPerServing)
    }
    @Test fun testOneSessionFeedsAWeekWithLatePortionsFrozen() {
        val r = chili(true); for (o in 1..5) planned(r, today.plusDays(o.toLong()))
        val s = store.openSessions(); assertEquals(1, s.size)
        val batch = store.completeSession(s[0], 5.0, tc.startOfDay(today))
        assertEquals("days 4 and 5 are beyond the 3-day fridge window", 2.0, batch.freezerPortions, 0.0)
    }
    @Test fun testNonFreezingRecipeIsCookedAgainRatherThanKeptTooLong() {
        val r = chili(false); for (o in listOf(1, 2, 6)) planned(r, today.plusDays(o.toLong()))
        assertEquals(2, store.openSessions().size)
    }
    @Test fun testMissedPrepRescheduleNeverRewritesCookedTime() {
        planned(chili(), today.plusDays(3)); val s = store.openSessions().first()
        store.reschedule(s, today.plusDays(2)); assertNull(s.completedAt); assertTrue(store.batches().isEmpty())
    }
    @Test fun testSwapAfterShoppingKeepsPurchaseAndShowsSurplus() {
        val a = planned(chili(), tomorrow)
        store.markBought(store.groceryLines().first { it.key == "ground turkey" }, null)
        val salad = SavedMeal.recipe("Bean Salad", 2, ServingNutrition(450, 20, NutritionFacts(), true),
            listOf(RecipeIngredient(name = "black beans", quantity = 2.0, unit = FoodBaseUnit.COUNT, category = GroceryCategory.CANNED)), emptyList(), T.now)
        g.savedMeals.add(salad)
        // swap(scope: .one): replace this meal's food, keeping the occasion.
        store.assign(store.choice(salad), a.date, a.meal, a.occurrenceKey, a.label)
        assertEquals(1, store.purchases().size)
        val left = store.groceryLines().first { it.key == "ground turkey" }
        assertTrue(left.hasSurplus); assertTrue(left.isCovered)
        assertNotNull(store.groceryLines().firstOrNull { it.key == "black bean" })
    }
    @Test fun testSwapAfterCookingLeavesTheBatch() {
        val a = planned(chili(), tomorrow); val b = store.completeSession(store.openSessions().first(), 4.0)
        store.release(a, AssignmentStatus.ATE_ELSE); assertEquals(4.0, b.remaining, 0.0); assertEquals(4.0, store.freePortions(b), 0.0)
    }
    @Test fun testPartialPantryAmountIsSubtracted() {
        planned(chili(), tomorrow, servings = 4.0)
        val rice = store.groceryLines().first { it.key == "dry rice" }
        assertEquals(800.0, rice.needed[FoodBaseUnit.GRAMS] ?: 0.0, 0.1)
        store.setHave(rice, 300.0, FoodBaseUnit.GRAMS)
        assertEquals(500.0, store.groceryLines().first { it.key == "dry rice" }.toBuy[FoodBaseUnit.GRAMS] ?: 0.0, 0.1)
    }
    @Test fun testUnknownAmountsStayVisible() {
        planned(chili(), tomorrow); val s = store.groceryLines().first { it.key == "chili powder" }
        assertEquals(1, s.unresolved); assertFalse(s.isCovered)
    }
    @Test fun testNoStoresKeepsEverythingOnTheList() {
        planned(chili(), tomorrow); val lines = store.groceryLines(); val trip = store.trip(lines)
        assertTrue(trip.stops.isEmpty()); assertEquals(lines.count { !it.isCovered }, trip.unassigned.size)
    }
    private fun line(k: String) = GroceryLine(k, k, GroceryCategory.OTHER, mapOf(FoodBaseUnit.COUNT to 1.0), emptyMap(), emptyMap(), mapOf(FoodBaseUnit.COUNT to 1.0), emptyMap(), false, false, 0, emptyList(), null)
    private fun quote(a: Double) = PriceQuote(a, "USD", null, PriceQuote.Basis.ESTIMATE, Instant.now(), null)
    @Test fun testMissingPriceMakesTheTotalIncomplete() {
        val t = TripOptimizer.plan(listOf(line("a"), line("b")), mapOf("a" to mapOf("Aldi" to quote(5.0))), emptyMap(), listOf("Aldi"), "Aldi", 1, 10.0)
        assertEquals(5.0, t.knownTotal, 0.0); assertEquals(1, t.unpricedCount); assertFalse(t.isPriceComplete)
    }
    @Test fun testPinnedStoreBeyondTheStopLimitIsReported() {
        val p = mapOf("a" to mapOf("Aldi" to quote(2.0), "Costco" to quote(3.0)), "b" to mapOf("Aldi" to quote(2.0), "Costco" to quote(3.0)))
        val t = TripOptimizer.plan(listOf(line("a"), line("b")), p, mapOf("b" to "Costco"), listOf("Aldi", "Costco"), "Aldi", 1, 10.0)
        assertEquals(listOf("Costco"), t.forcedStops); assertEquals(2, t.stops.size)
    }
    @Test fun testNormalizingKeepsFormsThatChangeThePurchase() {
        assertEquals("yellow onion", GroceryPlanner.normalize("Yellow Onions, diced"))
        assertNotEquals(GroceryPlanner.normalize("dry rice"), GroceryPlanner.normalize("cooked rice"))
        assertEquals("scallion", GroceryPlanner.normalize("green onions"))
    }
    @Test fun testCountsRoundUpAfterSubtraction() {
        val lines = GroceryPlanner.lines(listOf(GroceryDemand("lemon", "lemon", GroceryCategory.PRODUCE, 2.4, FoodBaseUnit.COUNT, "x")), emptyList(),
            mapOf("lemon" to PantryEntry(1.0, "count")), emptySet(), emptyList())
        assertEquals(2.0, lines.first().toBuy[FoodBaseUnit.COUNT]!!, 0.0)
    }
    @Test fun testCookSplitPutsShorterStretchesFirst() =
        assertEquals(listOf(3, 4), CookSplit.blocks(2, (0..6).map { today.plusDays(it.toLong()) }).map { it.size })
}
