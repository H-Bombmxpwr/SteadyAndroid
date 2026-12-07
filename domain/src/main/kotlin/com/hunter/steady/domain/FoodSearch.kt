package com.hunter.steady.domain

/**
 * Food search text handling shared by every source (your foods, Open Food Facts, USDA): one normalisation, one idea
 * of "this word matches", one ranking. Modelled on how MyFitnessPal-style search feels:
 *
 *  - Punctuation never matters: "Hebrew National, Beef Franks", "dave's" and "daves" all compare as plain words.
 *  - Common names for the same food match each other ("hot dog" finds "Beef Franks", "fries" finds "French Fries").
 *  - Plurals, word prefixes ("chick" → "chicken") and one-letter typos ("chiken") still match.
 *  - Results that match every word come first; partial matches follow instead of the list coming back empty.
 */
object FoodSearch {
    /** Multi-word names folded to one token before matching, so "hot dog" behaves like a single word. */
    private val phrases = listOf(
        "hot dogs" to "hotdog", "hot dog" to "hotdog", "french fries" to "fries", "french fry" to "fries",
        "soft drinks" to "soda", "soft drink" to "soda", "ice cream" to "icecream", "peanut butter" to "peanutbutter",
        "mac and cheese" to "macncheese", "mac n cheese" to "macncheese", "macaroni and cheese" to "macncheese",
    )

    /** Words that name the same food. Each list is one group; the first entry is how it reads back. */
    private val groups = listOf(
        listOf("hotdog", "frank", "franks", "frankfurter", "frankfurters", "wiener", "wieners", "weiner"),
        listOf("fries", "frites"),
        listOf("crisps", "chips"),
        listOf("soda", "pop", "cola"),
        listOf("burger", "hamburger", "burgers", "hamburgers"),
        listOf("yogurt", "yoghurt", "yogourt"),
        listOf("donut", "doughnut", "donuts", "doughnuts"),
        listOf("bbq", "barbecue", "barbeque"),
        listOf("tenders", "strips", "tenderloins", "fingers"),
        listOf("icecream", "gelato"),
        listOf("macncheese", "macaroni"),
        listOf("sub", "hoagie", "hero"),
        listOf("oats", "oatmeal", "porridge"),
        listOf("bagel", "bagels"),
        listOf("omelet", "omelette"),
    )
    private val synonyms: Map<String, Set<String>> = buildMap<String, MutableSet<String>> {
        for (g in groups) for (w in g) getOrPut(w) { mutableSetOf() }.addAll(g)
    }

    private val stopWords = setOf("a", "an", "the", "of", "with", "and", "&", "in", "on", "w", "from", "at")

    /** "Dave's Hot-Chicken, Slider!" → "daves hot chicken slider"; multi-word food names folded ("hot dog" → "hotdog"). */
    fun normalize(text: String): String {
        var s = text.lowercase()
            .replace(Regex("['’‘`´]"), "")          // dave's → daves, chick'n → chickn
            .replace(Regex("[^\\p{L}\\p{N}%.]+"), " ")  // commas, dashes, slashes, brackets → spaces
            .replace(Regex("(?<!\\d)\\.|\\.(?!\\d)"), " ") // keep "2.5", drop sentence dots
            .trim().replace(Regex("\\s+"), " ")
        for ((p, t) in phrases) s = (" $s ").replace(" $p ", " $t ").trim()
        return s
    }

    /** The words a query is made of, minus filler ("chicken with rice" → chicken, rice). Never empty for a non-blank query. */
    fun tokens(query: String): List<String> {
        val all = normalize(query).split(' ').filter { it.isNotEmpty() }
        return all.filter { it !in stopWords }.ifEmpty { all }.distinct()
    }

    /** Every spelling that should count as [token] (itself, synonyms, singular/plural). */
    fun variants(token: String): Set<String> {
        val out = linkedSetOf(token)
        synonyms[token]?.let { out.addAll(it) }
        singular(token)?.let { s -> out.add(s); synonyms[s]?.let { out.addAll(it) } }
        if (token.length >= 3 && !token.endsWith("s")) out.add(token + "s")
        if (token.length > 3 && token.endsWith("y") && token[token.length - 2] !in "aeiou") out.add(token.dropLast(1) + "ies") // berry → berries
        if (token.length > 3 && (token.endsWith("ch") || token.endsWith("sh") || token.endsWith("o"))) out.add(token + "es")   // peach → peaches
        return out
    }

    private fun singular(w: String): String? = when {
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 3 && w.endsWith("es") && (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("oes") || w.endsWith("xes")) -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        else -> null
    }

    enum class Strength(val points: Int) { EXACT(100), PREFIX(70), FUZZY(45), INSIDE(30), NONE(0) }

    /** How well one query token matches a list of normalised words. */
    fun match(token: String, words: List<String>): Strength {
        val vs = variants(token)
        if (words.any { it in vs }) return Strength.EXACT
        // Prefixes only for what you typed ("chick" → chicken), never for synonyms ("soda" must not find "popcorn").
        val own = listOfNotNull(token, singular(token))
        if (token.length >= 3 && words.any { w -> own.any { v -> w.startsWith(v) } }) return Strength.PREFIX
        if (token.length >= 5 && words.any { w -> kotlin.math.abs(w.length - token.length) <= 1 && editDistanceAtMost1(w, token) }) return Strength.FUZZY
        if (token.length >= 4 && words.any { it.length > token.length && it.contains(token) }) return Strength.INSIDE
        return Strength.NONE
    }

    private fun editDistanceAtMost1(a: String, b: String): Boolean {
        if (a == b) return true
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0; var j = 0; var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++; continue }
            if (++edits > 1) return false
            when { a.length > b.length -> i++; a.length < b.length -> j++; else -> { i++; j++ } }
        }
        return edits + (a.length - i) + (b.length - j) <= 1
    }

    private fun words(text: String) = normalize(text).split(' ').filter { it.isNotEmpty() }

    /** Your own foods and recents: every query word has to match (punctuation, plurals and synonyms forgiven). */
    fun matches(name: String, query: String): Boolean {
        val ts = tokens(query); if (ts.isEmpty()) return true
        val ws = words(name)
        return ts.all { match(it, ws) != Strength.NONE }
    }

    /**
     * 0–1000ish: how good a result is for [query]. Mostly the share of query words it matches (so complete matches
     * always outrank partial ones), then match quality, words in the same order, and a short, specific name.
     */
    fun score(name: String, query: String, brand: String? = null): Int {
        val ts = tokens(query); if (ts.isEmpty()) return 0
        val nameWords = words(name)
        val all = nameWords + (brand?.let { words(it) } ?: emptyList())
        val strengths = ts.map { match(it, all) }
        val matched = strengths.count { it != Strength.NONE }
        if (matched == 0) return 0
        var s = matched * 600 / ts.size + strengths.sumOf { it.points } * 200 / (ts.size * 100)
        // Query words in the same order in the name ("chicken breast" over "breast of chicken").
        val positions = ts.map { t -> nameWords.indexOfFirst { w -> match(t, listOf(w)) != Strength.NONE } }.filter { it >= 0 }
        if (positions.size >= 2 && positions.zipWithNext().all { (a, b) -> b > a }) s += 60
        if (nameWords.firstOrNull()?.let { match(ts.first(), listOf(it)) != Strength.NONE } == true) s += 30
        // Prefer specific, short names: "Beef Franks" over "Beef franks with mustard, relish and onions in a bun".
        s -= (nameWords.size - matched).coerceAtLeast(0) * 8
        return s.coerceAtLeast(1)
    }

    /** True when the result matches every query word (not a partial match). */
    fun matchesAll(name: String, query: String, brand: String? = null): Boolean {
        val all = words(name) + (brand?.let { words(it) } ?: emptyList())
        return tokens(query).all { match(it, all) != Strength.NONE }
    }

    /** Best first; ties keep the source's order (its popularity). Results matching no query word are dropped. */
    fun rank(items: List<FoodItem>, query: String): List<FoodItem> =
        items.mapIndexed { i, it -> Triple(it, score(it.name, query, it.brand), i) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Triple<FoodItem, Int, Int>> { it.second }.thenBy { it.third })
            .map { it.first }

    /**
     * Open Food Facts query (Lucene syntax): each word becomes "(word OR synonym OR plural)". [all] = true requires
     * every word; false accepts any of them (the fallback when the strict search comes back thin).
     */
    fun offQuery(query: String, all: Boolean): String {
        fun esc(w: String) = w.replace(Regex("[^\\p{L}\\p{N}]"), "")
        val groups = tokens(query).map { t ->
            val vs = variants(t).map(::esc).filter { it.isNotEmpty() }.toMutableList()
            // Folded phrases go back out as the phrase too ("hotdog" also searches "hot dog").
            phrases.filter { it.second == t || it.second in variants(t) }.forEach { vs.add("\"${it.first}\"") }
            vs.distinct()
        }.filter { it.isNotEmpty() }
        return if (all) groups.joinToString(" ") { g -> if (g.size == 1) g[0] else g.joinToString(" OR ", "(", ")") }
        else groups.flatten().distinct().joinToString(" OR ")
    }

    /**
     * Product names from open databases are messy: "Hebrew National, Beef Franks, Hebrew National, Beef Franks",
     * "Chick'n tenders - Gardein - Gardein - Gardein", "HOT DOG". Drops repeated segments and shouty capitals.
     */
    fun cleanName(raw: String): String {
        val seen = mutableSetOf<String>()
        val parts = raw.trim().split(Regex("\\s*,\\s*|\\s+-\\s+")).filter { it.isNotBlank() }
            .filter { seen.add(normalize(it)) }
        var name = if (parts.isEmpty()) raw.trim() else parts.joinToString(", ")
        // Package sizes aren't part of the food: "Beef Franks, 12 OZ" → "Beef Franks".
        name = name.replace(Regex(",?\\s+\\d+(\\.\\d+)?\\s*(fl\\.?\\s*oz|oz|lbs?|g|kg|ml|l|ct|count|pk|pack)\\.?$", RegexOption.IGNORE_CASE), "").trim()
        val letters = name.filter { it.isLetter() }
        name = if (letters.length > 3 && letters.all { it.isUpperCase() }) titleCase(name)
            // Shouted words inside a normal name ("HEBREW NATIONAL Beef Franks"); short acronyms like BBQ stay.
            else name.split(' ').joinToString(" ") { w -> if (w.count { it.isLetter() } >= 4 && w.filter { it.isLetter() }.all { it.isUpperCase() }) w.lowercase().replaceFirstChar { it.uppercase() } else w }
        return name.ifEmpty { raw.trim() }
    }

    fun titleCase(s: String) = s.lowercase().split(' ').joinToString(" ") { w ->
        if (w in setOf("and", "or", "of", "with", "in", "a")) w else w.replaceFirstChar { it.uppercase() }
    }.replaceFirstChar { it.uppercase() }

    /** "hebrew-national" (an Open Food Facts brand id) → "Hebrew National"; "KIRKLAND" → "Kirkland". */
    fun cleanBrand(raw: String?): String? {
        val b = raw?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val letters = b.filter { it.isLetter() }
        return when {
            b.contains('-') && !b.contains(' ') && letters.all { it.isLowerCase() } -> titleCase(b.replace('-', ' '))
            letters.length > 3 && letters.all { it.isUpperCase() } -> titleCase(b)
            else -> b
        }
    }

    /** "Hebrew National, Beef Franks" + brand Hebrew National → "Beef Franks — Hebrew National"; never repeats a brand already in the name. */
    fun displayName(name: String, brand: String?): String {
        val clean = cleanName(name)
        val b = cleanBrand(brand) ?: return clean
        val nb = normalize(b)
        val comma = clean.indexOf(',')
        if (comma > 0 && normalize(clean.substring(0, comma)) == nb) {
            val rest = clean.substring(comma + 1).trim()
            if (rest.isNotEmpty()) return "$rest — $b"
        }
        // "Hebrew National Beef Franks" → "Beef Franks — Hebrew National".
        if (normalize(clean).startsWith("$nb ")) {
            // Walk the raw words until they spell the brand, so "Ben & Jerry's Chunky Monkey" drops exactly "Ben & Jerry's".
            val ws = clean.split(Regex("\\s+"))
            val k = (1..ws.size).firstOrNull { normalize(ws.take(it).joinToString(" ")) == nb } ?: ws.size
            val rest = ws.drop(k).joinToString(" ").trim().trimStart(',', '-', '—', ' ')
            if (rest.isNotEmpty() && normalize(rest).isNotEmpty()) return "${rest.replaceFirstChar { it.uppercase() }} — $b"
        }
        return if (normalize(clean).contains(nb)) clean else "$clean — $b"
    }
}
