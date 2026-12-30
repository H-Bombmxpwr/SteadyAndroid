package com.hunter.steady.domain

import kotlin.math.abs

/** What common foods weigh, for when a source gives no serving size. Port of 75/Services/FoodUnits.swift FoodMeasure. */
object FoodMeasure {
    fun format(v: Double) = formatSwiftNumber(Math.round(v * 100) / 100.0)

    private fun words(name: String): Set<String> {
        val parts = name.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }; val out = parts.toMutableSet()
        // Plurals match their singular: "tortillas", "eggs", "berries".
        for (w in parts) { if (w.endsWith("ies")) out.add(w.dropLast(3) + "y"); if (w.endsWith("es")) out.add(w.dropLast(2)); if (w.endsWith("s")) out.add(w.dropLast(1)) }
        return out
    }

    /** First match wins, so more specific entries go first. */
    private val unitFoods: List<Pair<List<String>, Pair<String, Double>>> = listOf(
        listOf("corn tortilla") to ("1 tortilla" to 26.0), listOf("tortilla", "wrap") to ("1 tortilla" to 45.0), listOf("english muffin") to ("1 muffin" to 57.0), listOf("bagel") to ("1 bagel" to 105.0),
        listOf("egg white") to ("1 egg white" to 33.0), listOf("egg") to ("1 large egg" to 50.0), listOf("bread", "toast") to ("1 slice" to 30.0), listOf("bun", "roll") to ("1 bun" to 55.0),
        listOf("pita") to ("1 pita" to 60.0), listOf("naan") to ("1 naan" to 90.0), listOf("pizza") to ("1 slice" to 110.0), listOf("bacon") to ("1 slice" to 10.0), listOf("string cheese") to ("1 stick" to 28.0),
        listOf("cheese slice", "american cheese") to ("1 slice" to 21.0), listOf("hot dog", "frank") to ("1 hot dog" to 50.0), listOf("sausage link") to ("1 link" to 45.0), listOf("waffle") to ("1 waffle" to 38.0),
        listOf("pancake") to ("1 pancake" to 40.0), listOf("muffin") to ("1 muffin" to 113.0), listOf("donut", "doughnut") to ("1 donut" to 60.0), listOf("cookie") to ("1 cookie" to 30.0),
        listOf("protein bar", "granola bar", "bar") to ("1 bar" to 60.0), listOf("banana") to ("1 medium banana" to 118.0), listOf("apple") to ("1 medium apple" to 182.0), listOf("orange") to ("1 medium orange" to 131.0),
        listOf("avocado") to ("1 avocado" to 150.0), listOf("sweet potato") to ("1 medium sweet potato" to 130.0), listOf("potato") to ("1 medium potato" to 173.0), listOf("peach") to ("1 medium peach" to 150.0),
        listOf("pear") to ("1 medium pear" to 178.0), listOf("kiwi") to ("1 kiwi" to 70.0), listOf("clementine", "mandarin", "cutie") to ("1 clementine" to 74.0), listOf("date") to ("1 date" to 24.0),
        listOf("scoop", "whey", "protein powder") to ("1 scoop" to 31.0))
    private val cupFoods: List<Pair<List<String>, Double>> = listOf(
        listOf("uncooked rice", "dry rice", "raw rice") to 185.0, listOf("rice") to 158.0, listOf("oat", "oatmeal") to 81.0, listOf("quinoa") to 185.0, listOf("pasta", "spaghetti", "macaroni", "noodle", "penne") to 140.0,
        listOf("granola") to 120.0, listOf("cereal", "flake", "cheerio") to 35.0, listOf("milk", "kefir") to 245.0, listOf("yogurt", "yoghurt") to 245.0, listOf("cottage cheese") to 226.0,
        listOf("shredded cheese", "cheddar", "mozzarella") to 113.0, listOf("bean", "chickpea", "lentil") to 172.0, listOf("flour") to 125.0, listOf("sugar") to 200.0, listOf("blueberry", "raspberry", "blackberry", "berry") to 148.0,
        listOf("strawberry") to 152.0, listOf("grape") to 151.0, listOf("spinach") to 30.0, listOf("lettuce", "salad", "greens") to 47.0, listOf("broccoli") to 91.0, listOf("corn") to 154.0, listOf("pea") to 145.0,
        listOf("almond", "peanut", "cashew", "nut", "walnut") to 143.0, listOf("juice") to 248.0, listOf("soup", "broth", "chili") to 245.0, listOf("smoothie", "shake") to 240.0, listOf("water") to 237.0)

    private fun <T> match(name: String, table: List<Pair<List<String>, T>>): T? {
        val lower = name.lowercase(); val ws = words(name)
        return table.firstOrNull { (keys, _) -> keys.any { if (' ' in it) lower.contains(it) else it in ws } }?.second
    }

    /** What one weighs, when the name says one: "cookie", not "cookies" and not "toast", which is counted in slices. */
    fun single(name: String): Pair<Double, String>? {
        val last = name.lowercase().split(Regex("[^\\p{L}]+")).lastOrNull { it.isNotEmpty() } ?: return null
        val (label, grams) = match(name, unitFoods) ?: return null
        return if (last in label.split(' ')) grams to "$label (≈${grams.toInt()} g)" else null
    }

    /** One natural serving, guessed from the name. A drink or a sauce made of something isn't one of that something. */
    fun natural(name: String): Pair<Double, String>? {
        val not = setOf("juice", "smoothie", "shake", "sauce", "dressing", "soda", "drink", "jam", "jelly", "spread", "chip")
        if (words(name).any { it in not }) return null
        return match(name, unitFoods)?.let { (label, g) -> g to "$label (≈${g.toInt()} g)" }
    }

    fun gramsPerCup(name: String): Double? = match(name, cupFoods)
}

/** A household measure USDA has weighed: "1 medium slice", 28 g. */
data class FoodPortion(val text: String, val grams: Double)

/** Picks the USDA entry someone means by an ordinary name: "an apple" is the raw one, not the candied one. */
object EverydayFoods {
    /** [raw] is USDA's own name, whose "NFS" says this is the entry for when no more was said. */
    data class Entry(val raw: String, val item: FoodItem, val portions: List<FoodPortion> = emptyList())

    /** Said about a food without making it a different one. */
    private val plain = setOf("nfs", "ns", "as", "to", "or", "and", "of", "the", "with", "on", "from", "for", "a", "in", "no", "not", "any", "all", "type", "fat", "added", "cooking",
        "method", "skin", "eaten", "plain", "cooked", "raw", "brewed", "regular", "medium", "size", "fresh", "whole", "made", "source", "fish", "without", "restaurant", "fast", "food", "coating")
    /** A way of preparing it: a little further off than the plain food. */
    private val prepared = setOf("raw", "baked", "broiled", "grilled", "roasted", "boiled", "poached", "steamed", "sauteed", "fried", "stewed", "canned", "frozen", "unsalted", "salted", "restaurant", "nonfat", "low", "reduced")
    /** What people call something, where USDA files it under another name. */
    private val called = mapOf("toast" to "bread toasted", "pizza" to "pizza cheese", "fries" to "french fries", "oj" to "orange juice", "coke" to "soft drink cola", "cola" to "soft drink cola", "soda" to "soft drink nfs", "steak" to "beef steak")

    fun searchText(name: String): String {
        val words = name.lowercase().split(' ').filter { it.isNotEmpty() }
        called[name.lowercase()]?.let { return it }
        // "sourdough toast" is toasted sourdough bread; French toast is its own dish.
        if (words.lastOrNull() == "toast" && "french" !in words) return (words.dropLast(1).let { if ("bread" in it) it else it + "bread" } + "toasted").joinToString(" ")
        return name
    }

    private fun words(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    private fun stem(w: String) = when { w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"; w.length > 4 && w.endsWith("oes") -> w.dropLast(2); w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1); else -> w }

    /** How far an entry is from what was said. Under 1 is the food itself; null is something else. */
    fun distance(typed: String, name: String): Double? {
        val asked = words(typed).filter { it !in setOf("of", "the", "a", "with", "and") }.map(::stem).toSet()
        // "NS as to type of milk" says nothing about milk.
        val have = words(name.replace(Regex("NS as to [^,]*"), "NS"))
        if (asked.isEmpty() || !have.map(::stem).containsAll(asked)) return null
        var cost = 0.0
        for (w in have) if (stem(w) !in asked) cost += if (w == "raw") 0.05 else if (w in prepared) 0.1 else if (w !in plain) 1.0 else 0.0
        if ("ingredient" in have || "baby" in have || "toddler" in have) cost += 3
        // USDA's own entry for when no more was said. It breaks ties, but doesn't turn ravioli in tomato sauce into tomato sauce.
        if (cost < 1 && ("nfs" in have || "NS as to" in name)) cost -= 0.5
        if ("not eaten" in name || "no added" in name) cost -= 0.01
        return cost
    }

    fun best(typed: String, foods: List<Entry>): Pair<Entry, Double>? = foods.mapNotNull { f -> distance(typed, f.raw)?.let { f to it } }.minByOrNull { it.second }

    /** USDA's weight for "2 slices", or for "some" when no amount was given. */
    fun portion(quantity: Double, unit: String?, typed: String, portions: List<FoodPortion>): Pair<Double, String>? {
        fun note(t: String) = "${FoodMeasure.format(quantity)} × $t"
        fun bare(p: FoodPortion) = p.text.trimStart('1', ' ')
        // "1 oz yields" and "guideline amount" aren't helpings.
        val real = portions.filter { p -> listOf("guideline", "yield", "cubic inch", "surface inch", "oz", "topping from").none { p.text.lowercase().contains(it) } }
        fun one(ws: List<String>): FoodPortion? {
            val found = real.filter { p -> val have = words(p.text).map(::stem); have.firstOrNull() == "1" && ws.any { it in have } && ("cup" in ws || "cup" !in have) }
            return found.firstOrNull { p -> words(p.text).any { it in setOf("regular", "medium", "nfs", "any") } } ?: found.firstOrNull()
        }
        if (unit != null && unit != "serving") return one(listOf(unit))?.let { quantity * it.grams to note(bare(it)) }
        // "3 strawberries" are three of them; "strawberries" is a helping.
        if (unit == null && quantity != 1.0) words(typed).lastOrNull()?.let { last ->
            (one(listOf(stem(last))) ?: one(listOf("whole", "fruit", "nut", "piece", "item")))?.let { return quantity * it.grams to note(bare(it)) }
            if (quantity < 1) return null // half of "a helping" may be half of a slice of it
        }
        val usual = portions.firstOrNull { it.text == "Quantity not specified" } ?: return null
        return quantity * usual.grams to "${FoodMeasure.format(quantity)} × a usual helping (${usual.grams.roundToIntSwift()} g)"
    }
}

/** Describe your meal without Gemini: the sentence is split up here, and the numbers only ever come from your own log and USDA. */
object LocalMeals {
    /** One food someone said they ate, before anyone knows what's in it. */
    data class Mention(val name: String, val quantity: Double, /** Singular: "cup", "slice"; null is just a count. */ val unit: String?)

    private val units: Map<String, String> = buildMap {
        for ((u, all) in listOf("g" to "g gram grams", "oz" to "oz ounce ounces", "lb" to "lb lbs pound pounds", "cup" to "cup cups", "tbsp" to "tbsp tablespoon tablespoons", "tsp" to "tsp teaspoon teaspoons", "slice" to "slice slices", "piece" to "piece pieces",
            "serving" to "serving servings", "scoop" to "scoop scoops", "glass" to "glass glasses", "bowl" to "bowl bowls", "can" to "can cans", "handful" to "handful handfuls")) all.split(' ').forEach { put(it, u) }
    }
    private val numbers = mapOf("a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0, "dozen" to 12.0, "half" to .5, "couple" to 2.0, "few" to 3.0,
        "½" to .5, "¼" to .25, "¾" to .75, "⅓" to 1.0 / 3, "⅔" to 2.0 / 3)
    /** One food each, whatever the "and" suggests. */
    private val joined = listOf("mac and cheese", "macaroni and cheese", "half and half", "fish and chips", "peanut butter and jelly", "biscuits and gravy", "rice and beans")
    private val filler = setOf("of", "the", "some", "about", "around", "my", "another", "large", "small", "medium", "big")

    fun parse(text: String): List<Mention> {
        var t = " " + text.lowercase().replace('\u2019', '\'') + " "
        joined.forEach { t = t.replace(it, it.replace(" and ", "_and_")) }
        t = t.replace(Regex("\\b(i|we) (just )?(had|ate|drank)\\b|\\bfor (breakfast|lunch|dinner|dessert|a snack)\\b"), " ")
        t = t.replace(Regex("\\.(?!\\d)"), ",") // periods end sentences, but not inside "1.5"
        t = t.replace(Regex("\\s(and|with|plus|topped with|on top of|on|&|\\+)\\s"), " , ")
        return t.split(',', ';', '\n').mapNotNull(::mention)
    }

    private fun mention(chunk: String): Mention? {
        val ws = chunk.replace(Regex("(\\d)(g|oz|lb)\\b"), "$1 $2").split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        var quantity: Double? = null
        while (ws.isNotEmpty()) {
            val w = ws[0]; val n = number(w); val q = quantity
            // "half a cup" is a half; "a dozen" is twelve; "1 1/2" adds.
            if (n != null) quantity = if (q == null) n else if (n < 1 && '/' in w) q + n else q * n else if (w !in filler) break
            ws.removeAt(0)
        }
        var unit: String? = null
        if (ws.size > 1) units[ws[0]]?.let { unit = it; ws.removeAt(0); if (ws.firstOrNull() == "of") ws.removeAt(0) }
        val name = ws.joinToString(" ").replace('_', ' ').trim()
        return if (name.none { it.isLetter() }) null else Mention(name, quantity ?: 1.0, unit)
    }

    private fun number(w: String): Double? {
        (numbers[w] ?: w.toDoubleOrNull())?.let { return it.takeIf { n -> n > 0 } }
        val bits = w.split('/').mapNotNull { it.toDoubleOrNull() }
        return if (bits.size == 2 && bits[1] > 0) bits[0] / bits[1] else null
    }

    /** Your own food that is this one, rather than something made with it. */
    fun own(name: String, foods: List<FoodItem>): FoodItem? { val n = FoodSearch.tokens(name).size
        return foods.filter { FoodSearch.matchesAll(it.name, name, it.brand) && FoodSearch.tokens(it.name).size <= n + 1 }.maxByOrNull { FoodSearch.score(it.name, name, it.brand) } }
    /** Generic USDA entries beat a brand nobody mentioned. */
    fun database(name: String, foods: List<FoodItem>): FoodItem? { val full = foods.filter { FoodSearch.matchesAll(it.name, name, it.brand) }; val generic = full.filter { it.source == "usda" && it.brand == null }
        return generic.ifEmpty { full }.maxByOrNull { FoodSearch.score(it.name, name, it.brand) } }

    /** What that much of it weighs, and how that was worked out. */
    fun grams(m: Mention, food: FoodItem, portions: List<FoodPortion> = emptyList()): Pair<Double, String> {
        val q = m.quantity; fun note(u: String) = "${FoodMeasure.format(q)} $u"
        if (food.servingOnly) return q * 100 to "${FoodMeasure.format(q)} × your usual"
        // "A cookie" is one cookie. USDA's usual helping of them is two.
        if (m.unit == null && q == 1.0) FoodMeasure.single(m.name)?.let { return it.first to "1 × ${it.second}" }
        // A weight is a weight; anything else, USDA may have weighed.
        if (m.unit !in setOf("g", "oz", "lb")) EverydayFoods.portion(q, m.unit, m.name, portions)?.let { return it }
        val cup = food.gramsPerCup ?: food.serving?.gramsPerCup ?: FoodMeasure.gramsPerCup(food.name)
        return when (m.unit) {
            "g" -> q to note("g"); "oz" -> q * Portions.GRAMS_PER_OUNCE to note("oz"); "lb" -> q * 453.6 to note("lb")
            "cup" -> q * (cup ?: 200.0) to note("cup"); "glass" -> q * (cup ?: 240.0) to note("glass"); "bowl" -> q * (cup ?: 200.0) * 1.5 to note("bowl (1½ cups)")
            "tbsp" -> q * (cup?.div(16) ?: 15.0) to note("tbsp"); "tsp" -> q * (cup?.div(48) ?: 5.0) to note("tsp"); "can" -> q * 355 to note("can"); "handful" -> q * 30 to note("handful")
            // The typed name knows it's an egg even when the database's serving is "1 cup, chopped".
            else -> FoodMeasure.natural(m.name)?.let { q * it.first to "${FoodMeasure.format(q)} × ${it.second}" }
                ?: food.portionGrams?.let { q * it to "${FoodMeasure.format(q)} × ${food.portionDescription ?: "1 serving (${it.roundToIntSwift()} g)"}" }
                ?: (q * 100 to "${FoodMeasure.format(q)} × 100 g, a guess")
        }
    }
}

/** When a web lookup is worth asking for: published numbers exist only for named places and products. */
object BrandHint {
    private val chains = setOf("mcdonalds", "chipotle", "starbucks", "subway", "wendys", "popeyes", "dominos", "dunkin", "panera", "chick-fil-a", "chickfila", "chick fil a", "taco bell", "burger king", "kfc", "five guys", "shake shack", "in-n-out", "in n out",
        "panda express", "olive garden", "cava", "sweetgreen", "wingstop", "raising canes", "jimmy johns", "jersey mikes", "culvers", "whataburger", "sonic", "arbys", "papa johns", "pizza hut", "little caesars", "dairy queen", "ihop", "dennys", "waffle house",
        "cheesecake factory", "texas roadhouse", "applebees", "chilis", "outback", "qdoba", "zaxbys", "trader joes", "costco", "quest bar", "clif bar", "kind bar", "chobani", "fairlife")
    fun namesBrand(text: String): Boolean {
        val folded = text.replace('\u2019', '\''); val plain = " " + folded.lowercase().replace("'", "").replace(Regex("[^\\p{L}\\p{N}-]+"), " ").trim() + " "
        if (chains.any { " $it " in plain }) return true
        // A capital in the middle of a sentence is a name: "a slider from Dave's".
        return Regex("[a-z,]\\s+(?!I\\b)[A-Z][A-Za-z']+").containsMatchIn(folded)
    }
}

object Barcodes {
    /** The same product number at each length it's written in. USDA lists some with 12 digits and some padded to 14, and matches only the exact form. */
    fun forms(code: String): List<String> {
        if (code.isEmpty() || !code.all { it.isDigit() }) return listOf(code)
        val full = expandedUPCE(code) ?: code; val bare = full.trimStart('0'); if (bare.isEmpty()) return listOf(code)
        return (listOf(full) + listOf(12, 13, 14).filter { bare.length <= it }.map { bare.padStart(it, '0') } + bare).distinct()
    }
    fun bare(code: String) = (expandedUPCE(code) ?: code).trimStart('0')

    /** Small packages carry a squeezed 8-digit UPC-E; databases list the full 12. Null when it isn't one (EAN-8 is 8 digits too: the check digit tells them apart). */
    fun expandedUPCE(code: String): String? {
        if (code.length != 8 || !code.all { it.isDigit() }) return null
        val d = code.map { it.digitToInt() }; if (d[0] > 1) return null
        val middle = when (d[6]) { 0, 1, 2 -> listOf(d[1], d[2], d[6], 0, 0, 0, 0, d[3], d[4], d[5]); 3 -> listOf(d[1], d[2], d[3], 0, 0, 0, 0, 0, d[4], d[5]); 4 -> listOf(d[1], d[2], d[3], d[4], 0, 0, 0, 0, 0, d[5]); else -> listOf(d[1], d[2], d[3], d[4], d[5], 0, 0, 0, 0, d[6]) }
        val upca = listOf(d[0]) + middle; val sum = upca.withIndex().sumOf { (i, v) -> v * if (i % 2 == 0) 3 else 1 }
        return if ((10 - sum % 10) % 10 != d[7]) null else (upca + d[7]).joinToString("")
    }
}

/** Reads a Nutrition Facts panel from the lines of text on it. Port of 75/Services/NutritionLabelReader.swift. */
object NutritionLabel {
    data class Label(val calories: Int, val protein: Double? = null, val grams: Double? = null, /** European labels are per 100 g, not per serving. */ val per100g: Boolean = false, val facts: NutritionFacts = NutritionFacts()) {
        /** The macros add up to something far from the printed figure, so something was misread. */
        val looksOff: Boolean get() { val p = protein ?: return true; return abs(p * 4 + facts.carbsGrams * 4 + facts.fatGrams * 9 - calories) > maxOf(30.0, calories * .3) }
    }
    /** A run of text and where it is on the picture, y pointing down. */
    data class Piece(val text: String, val left: Int, val top: Int, val bottom: Int) { val mid get() = (top + bottom) / 2.0; val height get() = bottom - top }

    /** Text on the same printed line, left to right, top line first. A label's name, amount and percent come back as separate pieces. */
    fun rows(pieces: List<Piece>): List<String> {
        val rows = mutableListOf<MutableList<Piece>>()
        for (p in pieces.sortedBy { it.mid }) { val near = rows.lastOrNull()?.last()
            // Against the row's last piece, so a slightly tilted photo still lines up.
            if (near != null && abs(near.mid - p.mid) < minOf(near.height, p.height) * .5) rows.last().add(p) else rows.add(mutableListOf(p)) }
        return rows.map { r -> r.sortedBy { it.left }.joinToString(" ") { it.text } }
    }

    fun parse(rows: List<String>): Label? {
        val lines = rows.map(::clean); val cal = calories(lines)?.takeIf { it > 0 } ?: return null
        fun g(vararg names: String) = names.firstNotNullOfOrNull { amount(it, "g", lines) }
        fun mg(name: String) = amount(name, "mg", lines) ?: 0.0
        val protein = g("protein")
        val f = NutritionFacts(carbsGrams = g("total carbohydrate", "total carb", "carbohydrate", "carbs") ?: 0.0, fatGrams = g("total fat", "^fat") ?: 0.0, saturatedFatGrams = g("saturated fat", "sat fat", "saturates", "saturated") ?: 0.0,
            transFatGrams = g("trans fat") ?: 0.0, fiberGrams = g("dietary fiber", "fiber", "fibre") ?: 0.0, sugarGrams = g("total sugars", "^sugars", "of which sugars", "sugars") ?: 0.0,
            // "Includes 10g Added Sugars": the only amount printed before its name.
            addedSugarGrams = first("includes? (\\d+(?:\\.\\d+)?) ?g? ?added", lines) ?: 0.0, cholesterolMg = mg("cholesterol"),
            // European labels give salt in grams; sodium is 40% of it.
            sodiumMg = amount("sodium", "mg", lines) ?: g("^salt")?.times(400) ?: 0.0, potassiumMg = mg("potassium"), calciumMg = mg("calcium"), ironMg = mg("iron"))
        // A label with neither is a photo of something else that said "calories".
        if (protein == null && f.carbsGrams <= 0 && f.fatGrams <= 0) return null
        val at = lines.indexOfFirst { "serving size" in it || "serv size" in it }
        fun weight(line: String?) = line?.let { Portions.parseServing(it)?.grams }
        return when { at >= 0 -> Label(cal, protein, weight(lines[at]) ?: weight(lines.getOrNull(at + 1)), false, f); lines.any { "per 100" in it } -> Label(cal, protein, 100.0, true, f); else -> Label(cal, protein, null, false, f) }
    }

    /** Lowercased, with what the camera reliably gets wrong put right. */
    private fun clean(row: String): String {
        var s = row.lowercase().replace(',', '.')
        for ((p, r) in listOf("\\bless than (\\d)" to "$1", "<\\s*(?=\\d)" to "", "\\b[o0]\\s*(m?g)\\b" to "0$1", "(?<=\\d)o(?=\\d|\\s*m?g\\b)" to "0", "\\b[li](?=\\d*\\s*m?g\\b)" to "1", "(\\d)\\s+(m?g)\\b" to "$1$2")) s = s.replace(Regex(p), r)
        return s
    }
    private fun number(p: String, t: String) = Regex(p).find(t)?.groupValues?.get(1)?.toDoubleOrNull()
    private fun first(p: String, lines: List<String>) = lines.firstNotNullOfOrNull { number(p, it) }

    private fun calories(lines: List<String>): Int? {
        first("(\\d+(?:\\.\\d+)?) ?kcal", lines)?.let { return it.roundToIntSwift() } // never the kJ
        lines.forEachIndexed { i, line ->
            if ("calories" !in line || "calories from" in line || "calories a day" in line || "calorie diet" in line) return@forEachIndexed
            number("(\\d{1,4})", line.substringAfter("calories"))?.let { return it.toInt() }
            // The figure is set much larger, so it can land on a line of its own.
            for (j in listOf(i + 1, i - 1)) lines.getOrNull(j)?.let { l -> number("^\\s*(\\d{1,4})\\s*$", l)?.let { return it.toInt() } }
        }
        return null
    }
    /** The first amount after [name]. With two columns that's the serving's. A leading "^" ties it to the line's start. */
    private fun amount(name: String, unit: String, lines: List<String>): Double? {
        val anchored = name.startsWith("^"); val word = name.removePrefix("^")
        for (line in lines) { if (if (anchored) !line.startsWith(word) else word !in line) continue
            val rest = line.substringAfter(word); number("(\\d+(?:\\.\\d+)?)$unit\\b", rest)?.let { return it }
            // "8g" is often read as "89". With no unit anywhere and a 9 on the end of two or more digits, that's what happened.
            if (unit == "g" && !Regex("\\dm?g\\b").containsMatchIn(rest)) number("^[^\\d]*(\\d+(?:\\.\\d+)?)9(?![\\d%.])", rest)?.let { return it } }
        return null
    }
}
