package com.hunter.steady.domain

import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Recipe amounts in cups or grams, and the one setting that picks. */
class KitchenTest {
    @After fun units() { Units.use = UnitSettings.US }
    private fun both(name: String, amount: String, grams: Double?) = Kitchen.ingredient(name, amount, grams).let { Kitchen.amount(it, FoodUnitSystem.US) to Kitchen.amount(it, FoodUnitSystem.METRIC) }

    @Test fun anImportKeepsTheRecipesMeasureAndConverts() {
        assertEquals("2 cups" to "250 g", both("all-purpose flour", "2 cups, ~250 g", 250.0))
        assertEquals("1½ cups" to "355 ml", both("chicken broth", "1 1/2 cups, ~360 g", 360.0))
        assertEquals("2 tbsp" to "30 ml", both("olive oil", "2 tbsp (27 g)", 27.0))
        assertEquals("1 tbsp" to "15 ml", both("soy sauce", "1 tablespoon", 16.0))
        assertEquals("1 lb" to "454 g", both("ground turkey", "1 lb, ~450 g", 450.0))
        assertEquals("8 oz" to "227 g", both("cheddar", "8 oz", 227.0))
        assertEquals("½ tsp" to "3 g", both("salt", "½ tsp, ~3 g", 3.0))
        assertEquals("4 cups" to "568 g", both("shredded cabbage", "4 cups", 568.0))
    }
    @Test fun aRecipeInGramsIsShownInCupsOnlyWhereCupsMakeSense() {
        assertEquals("2 cups" to "245 g", both("plain flour", "245 g", 245.0))
        assertEquals("1.1 lb" to "500 g", both("chicken breast", "500 g", 500.0))
        // Not flour, not oats, not rice.
        assertNull(Kitchen.mlPerGram(RecipeIngredient(name = "flour tortillas", quantity = 90.0, unit = FoodBaseUnit.GRAMS)))
        assertEquals(236.588 / 245, Kitchen.mlPerGram(RecipeIngredient(name = "oat milk", quantity = 90.0, unit = FoodBaseUnit.GRAMS))!!, 1e-9)
        assertNull(Kitchen.mlPerGram(RecipeIngredient(name = "rice noodles", quantity = 90.0, unit = FoodBaseUnit.GRAMS)))
    }
    @Test fun whatIsCountedStaysCounted() {
        assertEquals("2 cloves" to "2 cloves", both("garlic", "2-3 cloves, ~6 g", 6.0))
        assertEquals("3 large" to "3 large", both("eggs", "3 large, ~150 g", 150.0))
        assertEquals("1 can" to "1 can", both("black beans", "1 (15 oz) can", 425.0))
        assertEquals("to taste" to "to taste", both("salt", "to taste", 2.0))
        assertNull(Kitchen.ingredient("salt", "to taste", 2.0).quantity)
    }
    @Test fun aWeightThatCannotBeRightIsNotUsed() {
        // 5 g can't be two cups: the recipe's own words win.
        assertEquals("2 cups" to "473 ml", both("spinach", "2 cups", 5.0))
    }
    @Test fun numbers() {
        fun q(t: String) = Kitchen.written(t)?.quantity
        assertEquals(1.5, q("1½")!!, 1e-9); assertEquals(1.5, q("1 ½ onions")!!, 1e-9); assertEquals(0.75, q("3/4")!!, 1e-9); assertEquals(1200.0, q("1,200 g")!!, 1e-9)
        assertEquals(1.5, q("1,5")!!, 1e-9); assertEquals(240.0, q("about 240 ml")!!, 1e-9); assertEquals(236.588, q("8 fl oz")!!, 0.01); assertNull(q("a handful")); assertNull(q("1/0 cup"))
    }
    @Test fun recipesSavedBeforeAmountsWereKeptAreShownInTheUnitsPicked() {
        val old = SavedMeal(name = "Pancakes", createdAt = T.now, servings = 4.0, origin = RecipeOrigin.IMPORTED)
        old.items += SavedMealItem(name = "Flour", orderIndex = 0, calories = 910, proteinGrams = 26, grams = 244.0, source = "ai")
        old.items += SavedMealItem(name = "Bacon", orderIndex = 1, calories = 400, proteinGrams = 26, grams = 113.4, source = "ai")
        old.items += SavedMealItem(name = "Eggs", orderIndex = 2, calories = 140, proteinGrams = 12)
        assertEquals(listOf("2 cups", "4 oz", ""), old.shownIngredients.map { Kitchen.amount(it, FoodUnitSystem.US) })
        assertEquals(listOf("244 g", "113 g", ""), old.shownIngredients.map { Kitchen.amount(it, FoodUnitSystem.METRIC) })
        assertTrue("nothing is written to the recipe", old.ingredients.isEmpty())
    }
    @Test fun groceriesAddUpByWeightAndAreShownInCups() {
        fun d(q: Double, r: String) = Kitchen.ingredient("flour", "2 cups", 250.0).let { GroceryDemand("flour", it.name, it.category, q, it.unit, r, Kitchen.mlPerGram(it)) }
        val l = GroceryPlanner.lines(listOf(d(250.0, "a"), d(125.0, "b")), emptyList(), emptyMap(), emptySet(), emptyList()).single()
        assertEquals("3 cups", l.toBuyText(FoodUnitSystem.US)); assertEquals("375 g", l.toBuyText(FoodUnitSystem.METRIC))
    }
    @Test fun oneSwitchCoversRecipesAndOldChoicesCarryOver() {
        assertEquals(FoodUnitSystem.METRIC, UnitSettings.METRIC.food); assertEquals(FoodUnitSystem.US, UnitSettings.US.food)
        assertEquals(UnitSettings.METRIC, UnitSettings.decode("kg,cm,km,ml,c")); assertEquals(UnitSettings.US, UnitSettings.decode("lb,in,mi,oz,f"))
        val mixed = UnitSettings.METRIC.copy(food = FoodUnitSystem.US); assertEquals(mixed, UnitSettings.decode(mixed.encode())); assertFalse(mixed.isMetric)
        assertNull(UnitSettings.decode("kg,cm,km,ml,c,stone"))
    }
    @Test fun spoonsAndCups() {
        fun us(ml: Double) = QuantityFormatter.string(ml, FoodBaseUnit.MILLILITERS, FoodUnitSystem.US)
        assertEquals("1 tbsp", us(14.7868)); assertEquals("1 tsp", us(4.92892)); assertEquals("⅛ tsp", us(0.616)); assertEquals("a pinch", us(0.3))
        assertEquals("¼ cup", us(59.147)); assertEquals("1 cup", us(236.588)); assertEquals("1½ cups", us(354.9)); assertEquals("4 cups", us(946.353)); assertEquals("2 qt", us(1892.7))
    }
}
