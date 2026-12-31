package com.hunter.steady.domain

/**
 * Recipe amounts, in whichever units someone cooks with. An ingredient is kept in grams, millilitres or a count, along
 * with what the recipe said; cups and ounces are worked out when it's shown, so changing units changes every recipe.
 */
object Kitchen {
    const val ML_PER_CUP = 236.588
    private const val NUMBER = """(\d+\s+\d+\s*[/⁄]\s*\d+|\d+\s*[/⁄]\s*\d+|\d{1,3}(?:,\d{3})+|\d+(?:[.,]\d+)?\s*[½⅓⅔¼¾⅛⅜⅝⅞]?|[½⅓⅔¼¾⅛⅜⅝⅞])"""
    private val leading = Regex("""^[\s•*~≈–-]*(?:(?:about|approx\.?|around)\s+)?$NUMBER(?:\s*(?:-|–|to)\s*$NUMBER)?\s*(fl\.?\s*oz\b|fluid\s+ounces?|\p{L}+)?""", RegexOption.IGNORE_CASE)
    private val marks = mapOf('½' to .5, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3, '¼' to .25, '¾' to .75, '⅛' to .125, '⅜' to .375, '⅝' to .625, '⅞' to .875)

    private class Measure(val unit: FoodBaseUnit, val factor: Double, val us: Boolean, vararg val words: String)
    private val measures = listOf(
        Measure(FoodBaseUnit.GRAMS, 1.0, false, "g", "gr", "gram", "grams"), Measure(FoodBaseUnit.GRAMS, 1000.0, false, "kg", "kilo", "kilos", "kilogram", "kilograms"),
        Measure(FoodBaseUnit.GRAMS, 28.3495, true, "oz", "ounce", "ounces"), Measure(FoodBaseUnit.GRAMS, 453.592, true, "lb", "lbs", "pound", "pounds"),
        Measure(FoodBaseUnit.MILLILITERS, 1.0, false, "ml", "milliliter", "milliliters", "millilitre", "millilitres"),
        Measure(FoodBaseUnit.MILLILITERS, 1000.0, false, "l", "liter", "liters", "litre", "litres"),
        Measure(FoodBaseUnit.MILLILITERS, 4.92892, true, "tsp", "tsps", "teaspoon", "teaspoons"),
        Measure(FoodBaseUnit.MILLILITERS, 14.7868, true, "tbsp", "tbsps", "tbs", "tablespoon", "tablespoons"),
        Measure(FoodBaseUnit.MILLILITERS, ML_PER_CUP, true, "cup", "cups"), Measure(FoodBaseUnit.MILLILITERS, 29.5735, true, "floz", "fluidounce", "fluidounces"),
        Measure(FoodBaseUnit.MILLILITERS, 473.176, true, "pint", "pints"), Measure(FoodBaseUnit.MILLILITERS, 946.353, true, "quart", "quarts", "qt"))

    /** The amount some text opens with. [us]: said in cups, ounces and so on. [counted]: "cloves", for things that are counted. */
    data class Written(val quantity: Double, val unit: FoodBaseUnit, val us: Boolean, val counted: String?)

    private fun value(raw: String): Double? {
        val t = raw.trim(); val mark = marks[t.lastOrNull()]
        if (mark != null) return mark + (t.dropLast(1).trim().ifEmpty { "0" }.replace(',', '.').toDoubleOrNull() ?: return null)
        // 1,200 is thousands; 1,5 is one and a half.
        if (Regex("""\d{1,3}(,\d{3})+""").matches(t)) return t.replace(",", "").toDoubleOrNull()
        val parts = t.replace('⁄', '/').replace(Regex("""\s*/\s*"""), "/").replace(',', '.').split(Regex("""\s+"""))
        return parts.sumOf { p -> if ('/' in p) { val (a, b) = p.split('/').map { it.toDoubleOrNull() ?: return null }; if (b == 0.0) return null; a / b } else p.toDoubleOrNull() ?: return null }
    }

    fun written(text: String): Written? {
        val m = leading.find(text) ?: return null
        // "2-3 cloves": the first is the safe one to buy.
        val n = value(m.groupValues[1])?.takeIf { it > 0 } ?: return null
        val word = m.groupValues[3].lowercase().filter { it.isLetter() }
        measures.firstOrNull { word in it.words }?.let { return Written(n * it.factor, it.unit, it.us, null) }
        val rest = text.substring(m.range.last + 1 - m.groupValues[3].length).replace(Regex("""\([^)]*\)"""), " ").substringBefore(',').substringBefore('~').substringBefore('≈').trim()
        return Written(n, FoodBaseUnit.COUNT, false, rest.takeIf { r -> r.length in 1..24 && r.any(Char::isLetter) })
    }

    private fun words(name: String) = name.lowercase().substringBefore(',').substringBefore('(').split(Regex("""[^\p{L}]+""")).filter { it.isNotEmpty() }
        .map { w -> when { w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"; w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1); else -> w } }
    /** What it is comes last: "almond flour" is a flour, and a "flour tortilla" isn't. */
    private fun isA(name: List<String>, food: String) = name.takeLast(food.count { it == ' ' } + 1).joinToString(" ") == food

    /** Grams in a cup of what gets measured by the cup or spoon. First match wins, so the particular ones go first. */
    private val cups: List<Pair<String, Double>> = listOf("almond flour" to 96.0, "coconut flour" to 112.0, "flour" to 122.0, "brown sugar" to 213.0, "powdered sugar" to 120.0,
        "confectioner sugar" to 120.0, "icing sugar" to 120.0, "sugar" to 200.0, "cooked rice" to 158.0, "rice" to 185.0, "oat" to 85.0, "oatmeal" to 85.0, "cooked quinoa" to 185.0, "quinoa" to 170.0,
        "cornstarch" to 128.0, "corn starch" to 128.0, "cornflour" to 128.0, "cornmeal" to 150.0, "breadcrumb" to 108.0, "bread crumb" to 108.0, "panko" to 60.0, "chocolate chip" to 170.0,
        "cocoa powder" to 84.0, "cocoa" to 84.0, "baking powder" to 221.0, "baking soda" to 221.0, "garlic powder" to 149.0, "onion powder" to 115.0, "chili powder" to 130.0, "chilli powder" to 130.0,
        "cumin" to 101.0, "paprika" to 110.0, "cinnamon" to 125.0, "oregano" to 48.0, "salt" to 288.0, "black pepper" to 110.0,
        "peanut butter" to 256.0, "almond butter" to 256.0, "butter" to 227.0, "oil" to 218.0, "mayonnaise" to 220.0, "mayo" to 220.0, "ketchup" to 272.0, "soy sauce" to 255.0, "tomato sauce" to 245.0,
        "salsa" to 259.0, "vinegar" to 239.0, "honey" to 340.0, "syrup" to 318.0, "vanilla extract" to 208.0, "sour cream" to 230.0, "heavy cream" to 238.0, "whipping cream" to 238.0,
        "yogurt" to 245.0, "yoghurt" to 245.0, "milk" to 245.0, "broth" to 240.0, "stock" to 240.0, "juice" to 248.0, "water" to 237.0)
    private fun gramsPerCup(name: String): Double? { val w = words(name)
        if ("cooked" in w && "uncooked" !in w) when (w.lastOrNull()) { "rice" -> return 158.0; "quinoa" -> return 185.0 }
        return cups.firstOrNull { isA(w, it.first) }?.second }

    private val poured = listOf("water", "milk", "broth", "stock", "juice", "oil", "vinegar", "wine", "beer", "coffee", "tea", "extract", "sauce", "heavy cream", "whipping cream")

    /** Lighter than dried herbs or heavier than honey: the weight and the volume aren't of the same thing. */
    private fun plausible(grams: Double, ml: Double) = ml > 0 && grams / ml in 0.04..2.0

    /**
     * An ingredient from an import: [amount] is how the recipe puts it ("2 cups, ~250 g"), [grams] what it comes to.
     * Solids are kept by weight, what's poured by volume, and whole things by count.
     */
    fun ingredient(name: String, amount: String, grams: Double?): RecipeIngredient {
        val w = written(amount); val g = grams?.takeIf { it > 0 }
        val (quantity, unit) = when {
            // "To taste" weighs next to nothing, and saying how much would be making it up.
            w == null -> g?.takeIf { it >= 10 && !amount.contains("to taste", true) } to FoodBaseUnit.GRAMS
            w.unit == FoodBaseUnit.MILLILITERS && g != null && plausible(g, w.quantity) && poured.none { isA(words(name), it) } -> g to FoodBaseUnit.GRAMS
            else -> w.quantity to w.unit
        }
        return RecipeIngredient(name = name, quantity = quantity, unit = if (quantity == null) FoodBaseUnit.COUNT else unit, category = aisle(name),
            note = w?.counted, originalText = amount.trim().ifEmpty { null })
    }

    /** What a gram of this takes up, for showing it in cups. Null when it's better weighed: chicken, or cheese the recipe gives in ounces. */
    fun mlPerGram(i: RecipeIngredient): Double? {
        val q = i.quantity?.takeIf { it > 0 && i.unit == FoodBaseUnit.GRAMS } ?: return null
        val w = i.originalText?.let(::written)
        if (w?.unit == FoodBaseUnit.MILLILITERS && plausible(q, w.quantity)) return w.quantity / q
        if (w?.unit == FoodBaseUnit.GRAMS && w.us) return null
        return gramsPerCup(i.name)?.let { ML_PER_CUP / it }
    }

    /** "1½ cups", "2 cloves", or the recipe's own words when it gave no amount. Empty when nobody knows. */
    fun amount(i: RecipeIngredient, system: FoodUnitSystem): String {
        val q = i.quantity?.takeIf { it > 0 } ?: return i.originalText ?: "to taste"
        val text = QuantityFormatter.string(q, i.unit, system, mlPerGram(i))
        return if (i.unit == FoodBaseUnit.COUNT && i.note != null) "$text ${i.note}" else text
    }

    /** A first guess at the aisle. */
    fun aisle(name: String): GroceryCategory {
        fun has(words: String) = Regex("""\b($words)(s|es)?\b""").containsMatchIn(name.lowercase())
        return when {
            has("salt|pepper|oil|cumin|paprika|cinnamon|oregano|basil|thyme|seasoning|spice|powder|vinegar|vanilla|extract|flakes") -> GroceryCategory.SPICES
            has("frozen") -> GroceryCategory.FROZEN
            has("canned|can|broth|stock|salsa|paste|jar") -> GroceryCategory.CANNED
            has("chicken|beef|turkey|pork|fish|salmon|tuna|shrimp|steak|bacon|sausage|tofu|tempeh|lamb|ham|protein") -> GroceryCategory.PROTEIN
            has("milk|cheese|yogurt|yoghurt|butter|cream|egg|mozzarella|cheddar|parmesan|feta") -> GroceryCategory.DAIRY
            has("rice|bread|pasta|oat|flour|tortilla|noodle|quinoa|bagel|cereal|bun|wrap|granola") -> GroceryCategory.GRAINS
            has("onion|garlic|tomato|potato|carrot|broccoli|spinach|lettuce|apple|banana|berry|berrie|lemon|lime|avocado|cucumber|zucchini|mushroom|celery|kale|ginger|cilantro|parsley|fruit|squash|cabbage|corn") -> GroceryCategory.PRODUCE
            else -> GroceryCategory.OTHER
        }
    }
}

/**
 * What goes in it, for showing. Recipes saved before amounts were kept have only what each food weighs, which is enough
 * to say it in cups or ounces.
 */
val SavedMeal.shownIngredients: List<RecipeIngredient> get() = ingredients.ifEmpty {
    if (items.size < 2 && origin != RecipeOrigin.IMPORTED) emptyList()
    else orderedItems.map { RecipeIngredient(it.id, it.name, it.grams, FoodBaseUnit.GRAMS, originalText = if (it.grams == null) "" else null) }
}
