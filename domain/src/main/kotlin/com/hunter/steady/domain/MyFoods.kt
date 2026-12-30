package com.hunter.steady.domain

import java.time.Instant

/**
 * Custom foods are auto-saved so they can be re-logged by name. They're stored as a one-item [SavedMeal] tagged
 * [TAG] and kept out of the recipe library (`inLibrary = false`), so they persist and back up with no schema change
 * and never show up as meal-plan recipes. The item holds nutrition for ONE serving; `grams` is that serving's weight
 * when known; `notes` holds the serving label ("1 tortilla").
 */
object MyFoods {
    const val TAG = "custom-food"

    fun isCustomFood(m: SavedMeal) = TAG in m.tags

    fun all(g: SteadyGraph): List<SavedMeal> = g.savedMeals.filter { isCustomFood(it) && it.items.isNotEmpty() }.sortedBy { it.name.lowercase() }

    fun normalizedServing(label: String?): String {
        val l = label?.trim().orEmpty()
        if (l.isEmpty()) return "1 serving"
        return if (l.first().isDigit() || l.first() in "½¼¾⅓⅔") l else "1 $l"
    }

    /** Insert or update by name (case-insensitive) — logging the same custom food twice never makes duplicates. */
    fun save(g: SteadyGraph, name: String, servingLabel: String?, gramsPerServing: Double?, calories: Int, protein: Int,
             facts: NutritionFacts, partial: Boolean, now: Instant, barcode: String? = null): SavedMeal {
        val n = name.trim()
        val m = g.savedMeals.firstOrNull { isCustomFood(it) && it.name.equals(n, ignoreCase = true) }
            ?: SavedMeal(name = n, createdAt = now, inLibrary = false, origin = RecipeOrigin.MANUAL, tags = listOf(TAG)).also { it.ensureUID(); g.savedMeals.add(it) }
        m.name = n; m.notes = normalizedServing(servingLabel); m.partialNutrition = partial; m.inLibrary = false
        m.items.clear()
        val gr = gramsPerServing?.takeIf { it > 0 }
        m.items.add(SavedMealItem(name = n, orderIndex = 0, calories = calories, proteinGrams = protein, grams = gr, source = "custom",
            density = FoodDensity.of(calories, gr)?.raw, facts = facts.copy()))
        // The product you typed in for a barcode is known by it next time. One food per barcode.
        if (!barcode.isNullOrBlank()) { val t = barcodeTag(barcode); g.savedMeals.forEach { o -> if (o !== m && t in o.tags) { o.tags = o.tags - t; o.noteEdited() } }; if (t !in m.tags) m.tags = m.tags + t }
        m.noteEdited()
        return m
    }

    private fun barcodeTag(code: String) = "barcode:" + Barcodes.bare(code)
    fun byBarcode(g: SteadyGraph, code: String): FoodItem? { val t = barcodeTag(code); return g.savedMeals.firstOrNull { isCustomFood(it) && t in it.tags }?.let { toFoodItem(it) } }

    fun toFoodItem(m: SavedMeal): FoodItem? {
        val it = m.items.firstOrNull() ?: return null
        val g = it.grams?.takeIf { x -> x > 0 }
        val label = m.notes?.takeIf { s -> s.isNotBlank() } ?: "1 serving"
        val k = 100.0 / (g ?: 100.0)
        return FoodItem(name = m.name, kcal100 = it.calories * k, protein100 = it.proteinGrams * k, fat100 = it.facts.fatGrams * k,
            carbs100 = it.facts.carbsGrams * k, portionDescription = if (g != null) "$label (${formatSwiftNumber(Math.round(g * 10) / 10.0)} g)" else label,
            portionGrams = g, facts100 = it.facts.scaled(k), servingOnly = g == null, partialOverride = m.partialNutrition, source = "custom")
    }
}

object SavedMeals {
    /** Same foods with the same calories, order-insensitive. */
    fun signature(items: List<Pair<String, Int>>): String = items.map { "${it.first.trim().lowercase()}|${it.second}" }.sorted().joinToString(";")
    fun signature(m: SavedMeal) = signature(m.items.map { it.name to it.calories })

    /** An existing library meal with exactly these foods, if any. */
    fun duplicateOf(g: SteadyGraph, foods: List<FoodLog>): SavedMeal? {
        val sig = signature(foods.map { it.name to it.calories })
        return g.savedMeals.firstOrNull { it.inLibrary && !MyFoods.isCustomFood(it) && signature(it) == sig }
    }

    fun uniqueName(g: SteadyGraph, base: String): String {
        val names = g.savedMeals.filter { it.inLibrary }.map { it.name.lowercase() }.toSet()
        if (base.lowercase() !in names) return base
        var n = 2
        while ("$base $n".lowercase() in names) n++
        return "$base $n"
    }
}
