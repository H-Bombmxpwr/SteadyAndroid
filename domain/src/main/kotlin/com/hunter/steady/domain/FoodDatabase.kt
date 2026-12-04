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
    /** Full per-100 g facts when known (re-logging a past entry or a custom food); wins over [micro]. */
    val facts100: NutritionFacts? = null,
    /**
     * Serving-only foods (a custom food with no weight, a past entry logged without grams): the "100 g" basis
     * is one serving and the log carries no gram weight.
     */
    val servingOnly: Boolean = false,
    val partialOverride: Boolean? = null,
    val source: String? = null,
    /** Volume conversion when known (from "1 cup (45 g)" style servings). */
    val gramsPerCup: Double? = null,
) {
    val density get() = if (servingOnly) null else FoodDensity.of(kcal100)
    fun calories(grams: Double) = (kcal100 * grams / 100).roundToIntSwift()
    fun protein(grams: Double) = (protein100 * grams / 100).roundToIntSwift()
    fun facts(grams: Double): NutritionFacts {
        facts100?.let { return it.scaled(grams / 100) }
        val m = micro ?: FoodMicro()
        return NutritionFacts(carbs100, fat100, m.satFatG, m.transFatG, m.cholesterolMg, m.sodiumMg, m.fiberG, m.sugarG, 0.0,
            m.potassiumMg, m.calciumMg, m.ironMg).scaled(grams / 100)
    }
    /** Partial when OFF lacked micronutrients entirely. */
    val partial get() = partialOverride ?: (micro == null && facts100 == null)

    /** What one serving is, for the portion picker. Serving-only foods use the 100-unit basis as one serving. */
    val serving: Portions.Serving? get() =
        if (servingOnly) Portions.Serving(portionDescription?.substringBefore('(')?.trim()?.ifEmpty { null } ?: "serving", 100.0)
        else (portionGrams?.let { Portions.Serving(portionDescription?.substringBefore('(')?.trim()?.ifEmpty { null } ?: "serving", it, gramsPerCup) }
            ?: Portions.parseServing(portionDescription))?.let { s -> if (s.gramsPerCup == null && gramsPerCup != null) s.copy(gramsPerCup = gramsPerCup) else s }

    fun toLog(grams: Double, meal: Meal?, source: String, now: java.time.Instant, unit: Portions.LoggedUnit? = null) = FoodLog(
        name = name, calories = calories(grams), proteinGrams = protein(grams), grams = if (servingOnly) null else grams, source = this.source ?: source,
        density = density?.raw ?: if (servingOnly) null else FoodDensity.of(calories(grams), grams)?.raw, meal = meal, createdAt = now,
        partialNutrition = partial || proteinUnknown, facts = facts(grams),
        portionUnit = unit?.label.takeIf { !servingOnly }, portionUnitGrams = unit?.grams.takeIf { !servingOnly })

    companion object {
        /** Re-log a past entry: its portion becomes "1 serving" (as last logged), still adjustable by weight when it had one. */
        fun from(log: FoodLog): FoodItem {
            val g = log.grams?.takeIf { it > 0 }
            val basis = g ?: 100.0
            val k = 100.0 / basis
            return FoodItem(name = log.name, kcal100 = log.calories * k, protein100 = log.proteinGrams * k, fat100 = log.facts.fatGrams * k,
                carbs100 = log.facts.carbsGrams * k, portionDescription = if (g != null) "serving (as last logged, ${formatSwiftNumber(Math.round(g * 10) / 10.0)} g)" else "serving (as last logged)",
                portionGrams = g, facts100 = log.facts.scaled(k), servingOnly = g == null, partialOverride = log.partialNutrition, source = log.source,
                // Logged in cups/tbsp/ml last time → cups stay on offer when re-logging.
                gramsPerCup = log.portionUnitGrams?.let { per -> when (log.portionUnit) {
                    PortionUnit.CUP.short -> per; PortionUnit.TBSP.short -> per * 16; PortionUnit.ML.short -> per * Portions.ML_PER_CUP; else -> null } })
        }
    }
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
