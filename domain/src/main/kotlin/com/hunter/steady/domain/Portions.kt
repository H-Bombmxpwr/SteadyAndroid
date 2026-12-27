package com.hunter.steady.domain

/**
 * Portion units for logging. Everything is stored in grams on the FoodLog; units only change how the amount is
 * entered. Volume units are offered only when the product's serving tells us what a cup weighs (e.g. "1 cup (45 g)").
 */
enum class PortionUnit(val raw: String, val short: String) {
    SERVING("serving", "serving"), GRAM("g", "g"), OUNCE("oz", "oz"), CUP("cup", "cup"), TBSP("tbsp", "tbsp"), ML("ml", "ml");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

object Portions {
    const val GRAMS_PER_OUNCE = 28.349523125
    const val ML_PER_CUP = 236.588

    /** What one serving is: "tortilla", 45 g. `grams` null = serving-only food (only counted in servings). */
    data class Serving(val label: String, val grams: Double?, val gramsPerCup: Double? = null)

    private val number = """(\d+(?:[.,]\d+)?(?:\s+\d/\d)?|\d/\d|[½¼¾⅓⅔])"""
    private val gramsRe = Regex("""(\d+(?:[.,]\d+)?)\s*(?:g|gr|gram|grams|gm)\b""", RegexOption.IGNORE_CASE)
    private val mlRe = Regex("""(\d+(?:[.,]\d+)?)\s*(?:ml|mL)\b""", RegexOption.IGNORE_CASE)
    private val ozRe = Regex("""(\d+(?:[.,]\d+)?)\s*(?:oz|ounce|ounces)\b(?!\s*fl)""", RegexOption.IGNORE_CASE)
    private val volumeRe = Regex("""^\s*$number\s*(cups?|c\.|tbsp|tablespoons?|tbs|tsp|teaspoons?)\b""", RegexOption.IGNORE_CASE)
    private val leadingCountRe = Regex("""^\s*$number\s*(.*)$""")

    fun parseNumber(s: String): Double? {
        val t = s.trim().replace(',', '.')
        when (t) { "½" -> return 0.5; "¼" -> return 0.25; "¾" -> return 0.75; "⅓" -> return 1.0 / 3; "⅔" -> return 2.0 / 3 }
        val parts = t.split(Regex("\\s+"))
        return parts.map { p ->
            if ('/' in p) { val (a, b) = p.split('/'); val bd = b.toDoubleOrNull() ?: return null; if (bd == 0.0) return null; (a.toDoubleOrNull() ?: return null) / bd }
            else p.toDoubleOrNull() ?: return null
        }.sum()
    }

    /**
     * Open Food Facts `serving_size` ("1 tortilla (45 g)", "2 tbsp (32g)", "28 g", "1 cup (240 ml)") plus the optional
     * numeric `serving_quantity` (grams, or ml for drinks — OFF's per-100 values are per 100 ml for liquids).
     */
    fun parseServing(description: String?, quantity: Double? = null, quantityUnit: String? = null): Serving? {
        val d = description?.trim().orEmpty()
        val qtyGrams = quantity?.takeIf { it > 0 && it < 5000 }?.let { q ->
            when (quantityUnit?.lowercase()) { null, "", "g", "ml" -> q; "oz" -> q * GRAMS_PER_OUNCE; else -> null }
        }
        val grams = qtyGrams
            ?: gramsRe.find(d)?.groupValues?.get(1)?.let { parseNumber(it) }
            ?: mlRe.find(d)?.groupValues?.get(1)?.let { parseNumber(it) }
            ?: ozRe.find(d)?.groupValues?.get(1)?.let { parseNumber(it)?.times(GRAMS_PER_OUNCE) }
        if (d.isEmpty() && grams == null) return null
        val g = grams?.takeIf { it > 0 && it < 5000 }

        var perCup: Double? = null
        volumeRe.find(d)?.let { m ->
            val count = parseNumber(m.groupValues[1]) ?: return@let
            val unit = m.groupValues[2].lowercase()
            val cups = when { unit.startsWith("c") -> count; unit.startsWith("tb") || unit.startsWith("table") -> count / 16; else -> count / 48 }
            if (cups > 0 && g != null) perCup = g / cups
        }
        if (perCup == null && g != null) mlRe.find(d)?.groupValues?.get(1)?.let { parseNumber(it) }?.takeIf { it > 0 }?.let { ml -> perCup = g / (ml / ML_PER_CUP) }

        // Human label: the part before "(", without a bare weight ("45 g" alone reads as "serving").
        val head = d.substringBefore('(').trim()
        val label = when {
            head.isEmpty() || gramsRe.matches(head) || mlRe.matches(head) -> "serving"
            else -> head
        }
        return Serving(label, g, perCup)
    }

    /** Units that make sense for a food. Serving first when known — the default for things like tortillas. */
    fun units(serving: Serving?, servingOnly: Boolean): List<PortionUnit> {
        if (servingOnly) return listOf(PortionUnit.SERVING)
        val out = mutableListOf<PortionUnit>()
        if (serving?.grams != null) out += PortionUnit.SERVING
        out += PortionUnit.GRAM; out += PortionUnit.OUNCE
        if (serving?.gramsPerCup != null) { out += PortionUnit.CUP; out += PortionUnit.TBSP; out += PortionUnit.ML }
        return out
    }

    /** Grams for an amount in a unit (null when the unit can't be converted for this food). */
    fun grams(amount: Double, unit: PortionUnit, serving: Serving?): Double? = when (unit) {
        PortionUnit.SERVING -> serving?.grams?.let { amount * it }
        PortionUnit.GRAM -> amount
        PortionUnit.OUNCE -> amount * GRAMS_PER_OUNCE
        PortionUnit.CUP -> serving?.gramsPerCup?.let { amount * it }
        PortionUnit.TBSP -> serving?.gramsPerCup?.let { amount * it / 16 }
        PortionUnit.ML -> serving?.gramsPerCup?.let { amount * it / ML_PER_CUP }
    }

    private val meatWords = listOf("chicken", "beef", "steak", "pork", "turkey", "salmon", "tuna", "fish", "shrimp", "sirloin", "ham ",
        "lamb", "bison", "venison", "tilapia", "cod", "brisket", "tenderloin", "sausage", "meat")
    private val volumeWords = listOf("rice", "oats", "oatmeal", "cereal", "quinoa", "pasta", "milk", "yogurt", "granola", "beans", "flour", "juice", "couscous")

    /**
     * The unit the picker opens in: what you used last time for this food; otherwise cups for grains/milk when the
     * product says what a cup weighs, ounces for meat, one serving when the product has one, else grams.
     */
    fun defaultUnit(name: String, units: List<PortionUnit>, remembered: PortionUnit?): PortionUnit {
        remembered?.takeIf { it in units }?.let { return it }
        val n = " ${name.lowercase()} "
        if (PortionUnit.CUP in units && volumeWords.any { n.contains(it) }) return PortionUnit.CUP
        if (PortionUnit.OUNCE in units && meatWords.any { n.contains(it) }) return PortionUnit.OUNCE
        return if (PortionUnit.SERVING in units) PortionUnit.SERVING else PortionUnit.GRAM
    }

    /**
     * The portion you logged last time, for the picker to open on: 1.5 oz of Cheez-Its comes back as 1.5 oz. Uses the
     * unit the entry was logged in, else the usual [defaultUnit]. Null when the entry has no weight to go by.
     */
    fun lastPortion(last: FoodLog, units: List<PortionUnit>, serving: Serving?, remembered: PortionUnit?): Pair<PortionUnit, Double>? {
        val g = last.grams?.takeIf { it > 0 } ?: return null
        val unit = last.portionUnit?.let { l -> units.firstOrNull { unitLabel(it, serving) == l } } ?: defaultUnit(last.name, units, remembered)
        val per = grams(1.0, unit, serving)?.takeIf { it > 0 } ?: return null
        return unit to tidy(g / per)
    }

    /** 1.4991 → 1.5, 0.333 → exactly ⅓ (so its chip lights up); amounts too small to round stay as they are. */
    private fun tidy(v: Double): Double {
        val whole = kotlin.math.floor(v)
        listOf(1.0 / 3, 2.0 / 3).forEach { if (kotlin.math.abs(v - whole - it) < 0.005) return whole + it }
        return (Math.round(v * 100) / 100.0).takeIf { it > 0 } ?: v
    }

    /** Amount shown when switching units, so 1 tortilla (45 g) becomes 45 g, not a reset to 100 g. */
    fun convert(amount: Double, from: PortionUnit, to: PortionUnit, serving: Serving?): Double {
        val g = grams(amount, from, serving) ?: return defaultAmount(to)
        val per = grams(1.0, to, serving)?.takeIf { it > 0 } ?: return defaultAmount(to)
        val v = g / per
        val step = when (to) { PortionUnit.GRAM, PortionUnit.ML -> 1.0; PortionUnit.OUNCE -> 0.1; else -> 0.05 }
        return maxOf(step, Math.round(v / step) * step).let { Math.round(it * 100) / 100.0 }
    }

    fun defaultAmount(unit: PortionUnit) = when (unit) {
        PortionUnit.SERVING, PortionUnit.CUP, PortionUnit.TBSP -> 1.0
        PortionUnit.GRAM -> 100.0
        PortionUnit.OUNCE -> 4.0
        PortionUnit.ML -> 250.0
    }

    fun quickAmounts(unit: PortionUnit) = when (unit) {
        PortionUnit.SERVING -> listOf(0.5, 1.0, 1.5, 2.0, 3.0)
        PortionUnit.GRAM -> listOf(30.0, 50.0, 100.0, 150.0, 200.0)
        PortionUnit.OUNCE -> listOf(2.0, 3.0, 4.0, 6.0, 8.0)
        PortionUnit.CUP -> listOf(0.25, 1.0 / 3, 0.5, 0.75, 1.0, 1.5)
        PortionUnit.TBSP -> listOf(1.0, 2.0, 3.0, 4.0)
        PortionUnit.ML -> listOf(100.0, 250.0, 330.0, 500.0)
    }

    /** A portion's unit as stored on a FoodLog: its label and the grams in one of it. Null for grams (the default). */
    data class LoggedUnit(val label: String, val grams: Double)

    fun loggedUnit(unit: PortionUnit, serving: Serving?): LoggedUnit? {
        if (unit == PortionUnit.GRAM) return null
        val per = grams(1.0, unit, serving)?.takeIf { it > 0 } ?: return null
        return LoggedUnit(unitLabel(unit, serving), per)
    }

    /** Quick-amount chips for a stored unit label ("cup" → ¼ ⅓ ½…, "oz" → 2 3 4…, anything else counts servings). */
    fun quickAmounts(label: String): List<Double> = quickAmounts(when (label) {
        PortionUnit.GRAM.short -> PortionUnit.GRAM; PortionUnit.OUNCE.short -> PortionUnit.OUNCE; PortionUnit.CUP.short -> PortionUnit.CUP
        PortionUnit.TBSP.short -> PortionUnit.TBSP; PortionUnit.ML.short -> PortionUnit.ML; else -> PortionUnit.SERVING
    })

    /** "tortilla" when the serving is exactly one countable thing ("1 tortilla"); "serving" otherwise. */
    fun unitLabel(unit: PortionUnit, serving: Serving?): String {
        if (unit != PortionUnit.SERVING) return unit.short
        val l = serving?.label ?: return "serving"
        if (volumeRe.containsMatchIn(l)) return "serving"
        val m = leadingCountRe.find(l) ?: return if (l.length <= 24 && l.none { it.isDigit() }) l else "serving"
        val count = parseNumber(m.groupValues[1])
        val noun = m.groupValues[2].trim()
        return if (count == 1.0 && noun.isNotEmpty() && noun.length <= 24) noun else "serving"
    }
}
