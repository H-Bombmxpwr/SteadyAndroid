package com.hunter.steady.domain

// Port of 75/Services/FoodDatabase.swift (pure parts): FoodDensity, FoodItem, OFF field mapping and ranking.

enum class FoodDensity(val raw: String, val label: String) {
    GREEN("green", "Green — low calorie density"), ORANGE("orange", "Orange — moderate calorie density"), RED("red", "Red — high calorie density");
    companion object {
        fun of(caloriesPer100g: Double): FoodDensity? {
            if (caloriesPer100g <= 0) return null
            val perG = caloriesPer100g / 100
            return when { perG < 1.0 -> GREEN; perG < 2.4 -> ORANGE; else -> RED }
        }
        /** For a logged portion: kcal ÷ grams. */
        fun of(calories: Int, grams: Double?): FoodDensity? = if (grams == null || grams <= 0) null else of(calories / grams * 100)
    }
}

data class FoodMicro(
    val satFatG: Double = 0.0, val transFatG: Double = 0.0, val cholesterolMg: Double = 0.0, val sodiumMg: Double = 0.0,
    val fiberG: Double = 0.0, val sugarG: Double = 0.0, val potassiumMg: Double = 0.0, val calciumMg: Double = 0.0, val ironMg: Double = 0.0,
)

/** Nutrition per 100 g. `proteinUnknown` keeps "no value" distinct from 0 g (spec §3.4). */
data class FoodItem(
    val name: String, val kcal100: Double, val protein100: Double, val fat100: Double, val carbs100: Double,
    val portionDescription: String? = null, val portionGrams: Double? = null, val proteinUnknown: Boolean = false,
    val micro: FoodMicro? = null, val barcode: String? = null,
) {
    val density get() = FoodDensity.of(kcal100)
    fun calories(grams: Double) = (kcal100 * grams / 100).roundToIntSwift()
    fun protein(grams: Double) = (protein100 * grams / 100).roundToIntSwift()
    fun facts(grams: Double): NutritionFacts {
        val m = micro ?: FoodMicro()
        return NutritionFacts(carbs100, fat100, m.satFatG, m.transFatG, m.cholesterolMg, m.sodiumMg, m.fiberG, m.sugarG, 0.0,
            m.potassiumMg, m.calciumMg, m.ironMg).scaled(grams / 100)
    }
    /** Partial when OFF lacked micronutrients entirely. */
    val partial get() = micro == null

    fun toLog(grams: Double, meal: Meal?, source: String, now: java.time.Instant) = FoodLog(
        name = name, calories = calories(grams), proteinGrams = protein(grams), grams = grams, source = source,
        density = density?.raw, meal = meal, createdAt = now, partialNutrition = partial || proteinUnknown, facts = facts(grams))
}

object OpenFoodFactsMapping {
    /** OFF reports sodium/cholesterol/potassium/calcium/iron in grams per 100 g; Steady stores mg. */
    fun micro(n: Map<String, Double?>) = FoodMicro(
        satFatG = n["saturated-fat_100g"] ?: 0.0, transFatG = n["trans-fat_100g"] ?: 0.0,
        cholesterolMg = (n["cholesterol_100g"] ?: 0.0) * 1000, sodiumMg = (n["sodium_100g"] ?: 0.0) * 1000,
        fiberG = n["fiber_100g"] ?: 0.0, sugarG = n["sugars_100g"] ?: 0.0, potassiumMg = (n["potassium_100g"] ?: 0.0) * 1000,
        calciumMg = (n["calcium_100g"] ?: 0.0) * 1000, ironMg = (n["iron_100g"] ?: 0.0) * 1000)

    fun displayName(name: String, brands: String?): String {
        val brand = brands?.split(",")?.firstOrNull()?.trim()
        return if (brand != null && !name.contains(brand, ignoreCase = true)) "$name — $brand" else name
    }

    /** Re-rank by how well the name matches the query; OFF popularity breaks ties. */
    fun rank(items: List<FoodItem>, query: String): List<FoodItem> {
        val tokens = query.lowercase().split(" ").filter { it.isNotEmpty() }
        return items.mapIndexed { index, item ->
            var score = index * 10
            val name = item.name.lowercase()
            val words = name.split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
            for (t in tokens) {
                score -= when {
                    t in words || (t + "s") in words || (t + "es") in words -> 10_000
                    words.any { it.startsWith(t) } -> 4_000
                    name.contains(t) -> 1_000
                    else -> 0
                }
            }
            score += minOf(name.length, 120)
            item to score
        }.sortedBy { it.second }.map { it.first }
    }
}
