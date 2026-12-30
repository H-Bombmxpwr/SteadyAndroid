package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test

/** Port of the food parts of 75Tests/FoodPlumbingTests.swift and FoodGoalsTests.swift. */
class LocalMealsTest {
    private fun food(n: String, c: Double, src: String? = "usda", pd: String? = null, pg: Double? = null, brand: String? = null) = FoodItem(n, c, 10.0, 5.0, 5.0, pd, pg, source = src, brand = brand)

    @Test fun parsesAmounts() {
        fun m(n: String, q: Double, u: String? = null) = LocalMeals.Mention(n, q, u)
        assertEquals(listOf(m("eggs", 2.0), m("toast", 1.0), m("butter", 1.0), m("rice", .5, "cup")), LocalMeals.parse("I had two eggs, toast with butter and half a cup of rice"))
        assertEquals(listOf(m("chicken breast", 200.0, "g"), m("mac and cheese", 1.5, "cup")), LocalMeals.parse("200g chicken breast. 1 1/2 cups mac and cheese"))
    }

    @Test fun ordinaryNamesMeanTheOrdinaryFood() {
        fun pick(typed: String, vararg names: String) = EverydayFoods.best(EverydayFoods.searchText(typed), names.map { EverydayFoods.Entry(it, food(it, 100.0)) })?.first?.raw
        assertEquals("Apple, raw", pick("apple", "Apple, candied", "Apple, raw", "Apple, dried", "Apple cider"))
        assertEquals("Fish, salmon, NFS", pick("salmon", "Lomi salmon", "Salmon salad", "Fish, salmon, raw", "Fish, salmon, NFS"))
        assertEquals("Rice, white, cooked, NS as to fat", pick("white rice", "Beans and white rice", "Rice, white, cooked, as ingredient", "Rice, white, cooked, NS as to fat"))
        assertEquals("Almonds, NFS", pick("almonds", "Almond butter", "Almonds, flavored", "Almonds, NFS"))
        assertEquals("Bread, sourdough, toasted", pick("sourdough toast", "Melba toast", "Bread, sourdough", "Bread, French or Vienna, toasted", "Bread, sourdough, toasted"))
        assertEquals("Beef, steak, NFS", pick("steak", "Pepper steak", "Steak sauce", "Beef, steak, chuck", "Beef, steak, NFS"))
        assertEquals("Strawberries, raw", pick("strawberries", "Strawberry milk, NFS", "Strawberries, raw", "Pie, strawberry"))
        assertEquals("Soft drink, cola", pick("coke", "Whiskey and cola", "Soft drink, cola, diet", "Soft drink, cola"))
        assertTrue(EverydayFoods.distance("tomato sauce", "Ravioli, NS as to filling, with tomato sauce")!! >= 1); assertNull(pick("chipotle bowl", "Burrito bowl, chicken")); assertTrue(EverydayFoods.distance("pizza", "Mexican pizza")!! >= 1)
    }

    @Test fun portionsComeFromUSDA() {
        val p = listOf(FoodPortion("1 cubic inch", 4.0), FoodPortion("1 thin slice", 20.0), FoodPortion("1 medium or regular slice", 28.0), FoodPortion("1 cup, whole", 144.0), FoodPortion("1 fruit", 18.0), FoodPortion("Quantity not specified", 150.0))
        fun grams(q: Double, u: String?) = EverydayFoods.portion(q, u, "strawberries", p)?.first
        assertEquals(150.0, grams(1.0, null)); assertEquals(54.0, grams(3.0, null)); assertEquals(56.0, grams(2.0, "slice")); assertEquals(72.0, grams(.5, "cup")); assertNull(grams(1.0, "can"))
    }

    @Test fun matchesAndWeighs() {
        val egg = food("Egg, whole, raw", 143.0); val branded = food("Egg — Acme", 999.0, "off", brand = "Acme")
        assertEquals(egg, LocalMeals.database("eggs", listOf(branded, egg))); assertEquals(143, egg.calories(LocalMeals.grams(LocalMeals.Mention("eggs", 2.0, null), egg).first))
        val mine = food("Protein oats", 200.0, null, "Your usual", 250.0); assertEquals(mine, LocalMeals.own("protein oats", listOf(mine))); assertEquals(250.0, LocalMeals.grams(LocalMeals.Mention("protein oats", 1.0, null), mine).first, 0.0)
        assertNull(LocalMeals.own("oats", listOf(food("Oats with berries, nuts and honey", 200.0))))
    }

    @Test fun oneCookieIsOneCookie() {
        assertEquals(30.0, FoodMeasure.single("chocolate chip cookie")!!.first, 0.0); assertEquals(118.0, FoodMeasure.single("banana")!!.first, 0.0)
        assertNull(FoodMeasure.single("cookies")); assertNull(FoodMeasure.single("sourdough toast")); assertNull(FoodMeasure.single("cookie dough"))
    }

    @Test fun onlyNamedPlacesAreLookedUp() {
        listOf("Chipotle chicken bowl", "a mcdonald's cheeseburger", "a slider from Dave's Hot Chicken").forEach { assertTrue(it, BrandHint.namesBrand(it)) }
        listOf("Two scrambled eggs, sourdough toast with butter", "eggs and I had toast", "").forEach { assertFalse(it, BrandHint.namesBrand(it)) }
    }

    @Test fun barcodeForms() {
        assertEquals(listOf("0016000275287", "016000275287", "00016000275287", "16000275287"), Barcodes.forms("0016000275287"))
        assertEquals("042100005264", Barcodes.expandedUPCE("04252614")); assertNull(Barcodes.expandedUPCE("04252615")); assertNull(Barcodes.expandedUPCE("40170725"))
    }

    private val us = listOf("Nutrition Facts", "8 servings per container", "Serving size 2/3 cup (55g)", "Amount per serving", "Calories 230", "% Daily Value*", "Total Fat 8g 10%", "Saturated Fat 1g 5%", "Trans Fat 0g", "Cholesterol 0mg 0%", "Sodium 160mg 7%",
        "Total Carbohydrate 37g 13%", "Dietary Fiber 4g 14%", "Total Sugars 12g", "Includes 10g Added Sugars 20%", "Protein 3g", "Vitamin D 2mcg 10%", "Calcium 260mg 20%", "Iron 8mg 45%", "Potassium 240mg 6%", "2,000 calories a day is used for general nutrition advice.")
    @Test fun usLabel() {
        val l = NutritionLabel.parse(us)!!; assertEquals(230, l.calories); assertEquals(3.0, l.protein!!, 0.0); assertEquals(55.0, l.grams!!, 0.0); assertFalse(l.looksOff)
        assertEquals(NutritionFacts(carbsGrams = 37.0, fatGrams = 8.0, saturatedFatGrams = 1.0, sodiumMg = 160.0, fiberGrams = 4.0, sugarGrams = 12.0, addedSugarGrams = 10.0, potassiumMg = 240.0, calciumMg = 260.0, ironMg = 8.0), l.facts)
    }
    @Test fun usualMisreads() {
        val l = NutritionLabel.parse(listOf("Calories", "150", "Total Fat 89 10%", "Trans Fat Og", "Total Carb. 1O g", "Protein less than 1g"))!!
        assertEquals(150, l.calories); assertEquals(8.0, l.facts.fatGrams, 0.0); assertEquals(0.0, l.facts.transFatGrams, 0.0); assertEquals(10.0, l.facts.carbsGrams, 0.0); assertEquals(1.0, l.protein!!, 0.0)
    }
    @Test fun europeanLabel() {
        val l = NutritionLabel.parse(listOf("Typical values per 100g per 30g", "Energy 1046kJ / 250kcal 75kcal", "Fat 10g 3g", "of which saturates 3,5g 1g", "Carbohydrate 30g 9g", "of which sugars 5g 1.5g", "Fibre 2g", "Protein 9g 2.7g", "Salt 1,2g 0.36g"))!!
        assertEquals(250, l.calories); assertTrue(l.per100g); assertEquals(100.0, l.grams!!, 0.0); assertEquals(10.0, l.facts.fatGrams, 0.0); assertEquals(3.5, l.facts.saturatedFatGrams, 0.0); assertEquals(5.0, l.facts.sugarGrams, 0.0); assertEquals(480.0, l.facts.sodiumMg, .1)
    }
    @Test fun notALabel() { assertNull(NutritionLabel.parse(listOf("Burn 500 calories", "Join today"))); assertNull(NutritionLabel.parse(emptyList())) }
    @Test fun piecesOnOneLine() = assertEquals(listOf("Total Fat 8g 10%", "Protein 3g"), NutritionLabel.rows(listOf(NutritionLabel.Piece("10%", 700, 12, 42), NutritionLabel.Piece("Protein 3g", 0, 80, 110), NutritionLabel.Piece("Total Fat 8g", 0, 10, 40))))
}
