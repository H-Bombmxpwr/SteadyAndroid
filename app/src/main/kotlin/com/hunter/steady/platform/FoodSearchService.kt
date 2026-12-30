package com.hunter.steady.platform

import com.hunter.steady.BuildConfig
import com.hunter.steady.domain.FoodItem
import com.hunter.steady.domain.FoodMicro
import com.hunter.steady.domain.FoodSearch
import com.hunter.steady.domain.Portions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap

/**
 * USDA FoodData Central (public domain): generic foods ("Hot dog, beef", "Rice, white, cooked") with real household
 * servings, US branded products, and the classic fast-food entries. Open Food Facts is thin on exactly those.
 * Only the search words are sent. A missing/limited key never breaks search — USDA results are just skipped.
 */
object UsdaFoods {
    const val PAGE_SIZE = 25
    private val key get() = BuildConfig.FDC_API_KEY.ifBlank { "DEMO_KEY" }
    private val cache = ConcurrentHashMap<String, OpenFoodFacts.Hits>()
    @Volatile private var coolDownUntil = 0L

    suspend fun page(query: String, page: Int): OpenFoodFacts.Hits? {
        if (System.currentTimeMillis() < coolDownUntil) return null
        val q = FoodSearch.tokens(query).joinToString(" ").ifBlank { return null }
        cache["$page|$q"]?.let { return it }
        val body = buildJsonObject {
            put("query", q); put("pageSize", PAGE_SIZE); put("pageNumber", page)
            putJsonArray("dataType") { add("Survey (FNDDS)"); add("Branded"); add("SR Legacy") }
        }.toString()
        val url = "https://api.nal.usda.gov/fdc/v1/foods/search".toHttpUrl().newBuilder().addQueryParameter("api_key", key).build()
        val (code, text) = try {
            Http.await(Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).post(body.toRequestBody("application/json".toMediaType())).build())
        } catch (e: java.io.IOException) { return null }
        if (code == 429 || code == 403) { coolDownUntil = System.currentTimeMillis() + 15 * 60_000; return null }
        if (code != 200) return null
        return withContext(Dispatchers.Default) {
            val obj = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return@withContext null
            val foods = obj["foods"] as? JsonArray ?: return@withContext null
            OpenFoodFacts.Hits(foods.mapNotNull { (it as? JsonObject)?.let(::item) }, (obj["totalPages"] as? JsonPrimitive)?.intOrNull ?: 1)
                .also { cache["$page|$q"] = it }
        }
    }

    /** The foods array for a request, or null on any failure. */
    private suspend fun foods(body: JsonObject): List<JsonObject>? {
        if (System.currentTimeMillis() < coolDownUntil) return null
        val url = "https://api.nal.usda.gov/fdc/v1/foods/search".toHttpUrl().newBuilder().addQueryParameter("api_key", key).build()
        val (code, text) = try { kotlinx.coroutines.withTimeoutOrNull(8_000) { Http.await(Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).post(body.toString().toRequestBody("application/json".toMediaType())).build()) } }
            catch (e: java.io.IOException) { null } ?: return null
        if (code == 429 || code == 403) coolDownUntil = System.currentTimeMillis() + 15 * 60_000
        if (code != 200) return null
        return withContext(Dispatchers.Default) { (runCatching { Json.parseToJsonElement(text).jsonObject["foods"] as? JsonArray }.getOrNull())?.mapNotNull { it as? JsonObject } }
    }

    private val eaten = ConcurrentHashMap<String, List<com.hunter.steady.domain.EverydayFoods.Entry>>()
    /** Foods as people describe them, without brands or lab samples, and with every portion USDA has weighed. */
    suspend fun everyday(query: String): List<com.hunter.steady.domain.EverydayFoods.Entry> {
        val q = FoodSearch.normalize(query).ifBlank { return emptyList() }
        eaten[q]?.let { return it }
        val found = foods(buildJsonObject { put("query", q); put("pageSize", 50); putJsonArray("dataType") { add("Survey (FNDDS)") } }) ?: return emptyList()
        return found.mapNotNull { o -> item(o)?.let { com.hunter.steady.domain.EverydayFoods.Entry(str(o, "description")!!, it, portions(o)) } }.also { if (it.isNotEmpty()) eaten[q] = it }
    }
    private fun portions(o: JsonObject) = (o["foodMeasures"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { m ->
        val t = str(m, "disseminationText"); val g = (m["gramWeight"] as? JsonPrimitive)?.doubleOrNull; if (t != null && g != null && g > 0) com.hunter.steady.domain.FoodPortion(t, g) else null }

    /** The branded food with one of these barcodes; the newest entry when it's listed more than once. */
    suspend fun barcode(forms: List<String>): FoodItem? = foods(buildJsonObject { put("query", forms.joinToString(" ")); put("pageSize", 10); putJsonArray("dataType") { add("Branded") }; put("sortBy", "publishedDate"); put("sortOrder", "desc") })?.let { exact(forms, it) }
    /** Any of the words may match in a search, so take only the exact product. */
    internal fun exact(forms: List<String>, foods: List<JsonObject>): FoodItem? { val want = forms.map { it.trimStart('0') }.toSet()
        return foods.firstOrNull { o -> str(o, "gtinUpc")?.trimStart('0')?.let { it in want } == true }?.let(::item) }

    private fun str(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    internal fun item(o: JsonObject): FoodItem? {
        val n = HashMap<String, Double>()
        (o["foodNutrients"] as? JsonArray)?.forEach { e ->
            val x = e as? JsonObject ?: return@forEach
            val num = str(x, "nutrientNumber") ?: return@forEach
            val v = (x["value"] as? JsonPrimitive)?.doubleOrNull ?: return@forEach
            n.putIfAbsent(num, v)
        }
        // Energy: kcal (208), else Atwater (958/957), else kJ (268).
        val kcal = n["208"] ?: n["958"] ?: n["957"] ?: n["268"]?.let { it / 4.184 } ?: return null
        val desc = str(o, "description") ?: return null
        val branded = str(o, "dataType") == "Branded"
        val brand = if (branded) str(o, "brandName") ?: str(o, "brandOwner") else null
        // FNDDS names say "NFS" (not further specified) — noise for a food log.
        val name = FoodSearch.displayName(desc.replace(Regex(",\\s*(NFS\\b|NS as to [^,]*)"), ""), brand)
        val (servingText, servingGrams) = if (branded) {
            val size = (o["servingSize"] as? JsonPrimitive)?.doubleOrNull
            val unit = str(o, "servingSizeUnit")?.lowercase()
            val grams = size?.takeIf { unit in setOf("g", "grm", "ml", "mlt", "mg") /* "MG" is how some of their records spell grams */ }
            val household = str(o, "householdServingFullText")?.let { FoodSearch.cleanName(it) }
            // "1 Frank (49g)" already says its weight — don't add "(49 g)" again.
            val saysGrams = household?.contains(Regex("\\d\\s*(g|grams?)\\b", RegexOption.IGNORE_CASE)) == true
            (if (grams != null && !saysGrams) "${household ?: "1 serving"} (${com.hunter.steady.domain.formatSwiftNumber(Math.round(grams * 10) / 10.0)} g)" else household) to grams
        } else {
            val m = (o["foodMeasures"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .filter { str(it, "disseminationText")?.contains("not specified", ignoreCase = true) == false }
                .minByOrNull { (it["rank"] as? JsonPrimitive)?.intOrNull ?: 99 }
            val g = m?.let { (it["gramWeight"] as? JsonPrimitive)?.doubleOrNull }
            val t = m?.let { str(it, "disseminationText") }
            (if (t != null && g != null) "$t (${com.hunter.steady.domain.formatSwiftNumber(g)} g)" else null) to g
        }
        val serving = Portions.parseServing(servingText, servingGrams, "g")
        return FoodItem(name = name, kcal100 = kcal, protein100 = n["203"] ?: 0.0, fat100 = n["204"] ?: 0.0, carbs100 = n["205"] ?: 0.0,
            portionDescription = servingText, portionGrams = serving?.grams ?: servingGrams, gramsPerCup = serving?.gramsPerCup,
            proteinUnknown = n["203"] == null, barcode = if (branded) str(o, "gtinUpc") else null, source = "usda", brand = brand,
            micro = FoodMicro(satFatG = n["606"] ?: 0.0, transFatG = n["605"] ?: 0.0, cholesterolMg = n["601"] ?: 0.0, sodiumMg = n["307"] ?: 0.0,
                fiberG = n["291"] ?: 0.0, sugarG = n["269"] ?: n["2000"] ?: 0.0, potassiumMg = n["306"] ?: 0.0, calciumMg = n["301"] ?: 0.0, ironMg = n["303"] ?: 0.0))
    }
}

/**
 * Food search across Open Food Facts and USDA, paged for "Load more".
 *
 * First page: OFF requiring every word, USDA, and — when the strict OFF search is thin — OFF matching any word, so
 * "hebrew national hot dog" still turns up Hebrew National franks instead of nothing. Everything is ranked together
 * (complete matches first). Each "Load more" fetches the next page from whichever sources still have one and
 * appends it ranked, so what you were looking at never jumps.
 */
object FoodSearchService {
    data class Cursor(val query: String, val offStrict: Boolean, val offPage: Int?, val usdaPage: Int?)
    data class Page(val items: List<FoodItem>, val next: Cursor?)

    private const val THIN = 15

    suspend fun first(query: String): Page = coroutineScope {
        val usda = async { runCatching { UsdaFoods.page(query, 1) }.getOrNull() }
        val strict = runCatching { OpenFoodFacts.page(query, strict = true, page = 1) }
        strict.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        val strictHits = strict.getOrNull()
        val relaxed = if (strictHits == null || strictHits.items.size < THIN)
            runCatching { OpenFoodFacts.page(query, strict = false, page = 1) }.also { r -> r.exceptionOrNull()?.let { if (it is CancellationException) throw it } }.getOrNull()
        else null
        val u = usda.await()
        val all = (strictHits?.items.orEmpty() + u?.items.orEmpty() + relaxed?.items.orEmpty())
        if (strictHits == null && relaxed == null && u == null) throw strict.exceptionOrNull() ?: OpenFoodFacts.OFFError("Couldn't reach the food databases — check your connection.")
        // Where "Load more" picks up: more any-word pages if that search ran, else more strict pages, and once
        // strict pages run out, the any-word search from its first page (already-shown items are filtered out).
        val off: Pair<Boolean, Int>? = when {
            relaxed != null -> if (relaxed.pageCount > 1) false to 2 else null
            strictHits != null -> if (strictHits.pageCount > 1) true to 2 else false to 1
            else -> null
        }
        val next = Cursor(query, off?.first ?: false, off?.second, if (u != null && u.pageCount > 1) 2 else null)
        Page(withContext(Dispatchers.Default) { dedupe(FoodSearch.rank(all, query)) }, next.takeIf { it.offPage != null || it.usdaPage != null })
    }

    suspend fun more(c: Cursor, already: List<FoodItem>): Page = coroutineScope {
        val usda = async { c.usdaPage?.let { p -> runCatching { UsdaFoods.page(c.query, p) }.getOrNull() } }
        val p = c.offPage
        val off = p?.let { OpenFoodFacts.page(c.query, c.offStrict, it) }
        val nextOff: Pair<Boolean, Int>? = when {
            p == null || off == null -> null
            p < off.pageCount -> c.offStrict to p + 1
            c.offStrict -> false to 1 // strict pages done: continue with any-word matches
            else -> null
        }
        val u = usda.await()
        val nextUsda = c.usdaPage?.let { up -> if (u != null && up < u.pageCount) up + 1 else null }
        val seen = already.map { key(it) }.toHashSet()
        val fresh = withContext(Dispatchers.Default) { dedupe(FoodSearch.rank(off?.items.orEmpty() + u?.items.orEmpty(), c.query)).filter { key(it) !in seen } }
        Page(fresh, if (nextOff != null || nextUsda != null) Cursor(c.query, nextOff?.first ?: false, nextOff?.second, nextUsda) else null)
    }

    /** Same name and the same numbers = the same food to you, even when two package sizes have different barcodes. */
    private fun key(f: FoodItem) = FoodSearch.normalize(f.name) + "|" + Math.round(f.kcal100) + "|" + Math.round(f.protein100)
    private fun dedupe(items: List<FoodItem>) = items.distinctBy(::key)
}
