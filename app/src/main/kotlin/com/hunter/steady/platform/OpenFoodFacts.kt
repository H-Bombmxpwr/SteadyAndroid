package com.hunter.steady.platform

import com.hunter.steady.domain.FoodItem
import com.hunter.steady.domain.FoodSearch
import com.hunter.steady.domain.OpenFoodFactsMapping
import com.hunter.steady.domain.Portions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/** Open Food Facts client (ODbL data — attribution shown in Add Food and About). Port of FoodDatabase.swift. */
object OpenFoodFacts {
    class OFFError(message: String) : Exception(message)
    private const val FIELDS = "product_name,brands,nutriments,serving_size,serving_quantity,serving_quantity_unit"
    private val cache = ConcurrentHashMap<String, List<FoodItem>>()

    private fun item(p: JsonObject, fallbackName: String?): FoodItem? {
        val n = p["nutriments"] as? JsonObject ?: return null
        fun d(k: String) = (n[k] as? JsonPrimitive)?.doubleOrNull
        val kcal = d("energy-kcal_100g") ?: return null
        val rawName = (p["product_name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: fallbackName ?: return null
        // Legacy API: "Brand A, Brand B". Search API: ["xx:Brand A", ...].
        val brands = when (val b = p["brands"]) {
            is JsonPrimitive -> b.contentOrNull
            is JsonArray -> b.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.substringAfter(':')?.trim()?.takeIf { s -> s.isNotEmpty() } }.joinToString(", ").ifEmpty { null }
            else -> null
        }
        val keys = listOf("saturated-fat_100g", "trans-fat_100g", "cholesterol_100g", "sodium_100g", "fiber_100g", "sugars_100g",
            "potassium_100g", "calcium_100g", "iron_100g")
        val micro = OpenFoodFactsMapping.micro(keys.associateWith { d(it) })
        // Serving weight, so the portion picker defaults to one serving ("1 tortilla (45 g)") instead of 100 g.
        val servingText = (p["serving_size"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val qty = (p["serving_quantity"] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.replace(',', '.')?.toDoubleOrNull() }
        val serving = Portions.parseServing(servingText, qty, (p["serving_quantity_unit"] as? JsonPrimitive)?.contentOrNull)
        return FoodItem(name = if (fallbackName == null) OpenFoodFactsMapping.displayName(rawName, brands) else rawName, kcal100 = kcal,
            brand = FoodSearch.cleanBrand(brands),
            protein100 = d("proteins_100g") ?: 0.0, fat100 = d("fat_100g") ?: 0.0, carbs100 = d("carbohydrates_100g") ?: 0.0,
            portionDescription = servingText, portionGrams = serving?.grams, gramsPerCup = serving?.gramsPerCup,
            proteinUnknown = d("proteins_100g") == null, micro = micro)
    }

    suspend fun lookup(barcode: String): FoodItem? = withContext(Dispatchers.IO) {
        require(barcode.all { it.isDigit() } && barcode.length in 6..14) { "Not a product barcode" }
        val url = "https://world.openfoodfacts.org/api/v2/product/$barcode.json".toHttpUrl().newBuilder().addQueryParameter("fields", FIELDS).build()
        val body = runCatching {
            Http.client.newCall(Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()).execute().use { r ->
                if (r.code == 429) throw OFFError("Open Food Facts is rate-limiting — wait a few seconds, then try again.")
                r.body.string()
            }
        }.getOrElse { if (it is OFFError) throw it else throw OFFError("Couldn't reach Open Food Facts — check your connection, or use Custom Food.") }
        val obj = Json.parseToJsonElement(body).jsonObject
        if ((obj["status"] as? JsonPrimitive)?.intOrNull != 1) return@withContext null
        item(obj["product"]?.jsonObject ?: return@withContext null, "Scanned item")?.copy(barcode = barcode)
    }

    /** One page of hits plus how many pages the query has. */
    data class Hits(val items: List<FoodItem>, val pageCount: Int)
    const val PAGE_SIZE = 40
    private val pageCache = ConcurrentHashMap<String, Hits>()

    /**
     * One page of the search service (search.openfoodfacts.org). [strict] requires every word (with synonyms and
     * plurals: "hot dog" also finds franks); otherwise any word may match. Punctuation in the query never reaches OFF.
     */
    suspend fun page(query: String, strict: Boolean, page: Int): Hits {
        val key = "$strict|$page|${FoodSearch.normalize(query)}"
        pageCache[key]?.let { return it }
        var last: Exception = OFFError("Couldn't reach Open Food Facts — check your connection, or use Custom Food.")
        for (attempt in 0 until 2) {
            if (attempt > 0) delay(1500L)
            try { return searchService(FoodSearch.offQuery(query, strict), page).also { if (it.items.isNotEmpty()) pageCache[key] = it } }
            catch (e: OFFError) { last = e; if (e.message?.contains("rate") == true) break }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; last = OFFError("Couldn't reach Open Food Facts — check your connection, or use Custom Food.") }
        }
        // The legacy endpoint is mostly down (503) but occasionally answers when the search service doesn't.
        if (page == 1) runCatching { legacy(query, PAGE_SIZE) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return Hits(it, 1) }
        throw last
    }

    private suspend fun searchService(q: String, page: Int): Hits {
        if (q.isBlank()) return Hits(emptyList(), 0)
        val url = "https://search.openfoodfacts.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", q).addQueryParameter("page_size", "$PAGE_SIZE").addQueryParameter("page", "$page")
            .addQueryParameter("fields", "code,$FIELDS").build()
        val (code, body) = try { Http.await(Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()) }
            catch (e: java.io.IOException) { throw OFFError("Couldn't reach Open Food Facts — check your connection, or use Custom food.") }
        if (code == 429) throw OFFError("Open Food Facts is rate-limiting — wait a few seconds, then try again.")
        if (code == 400) return Hits(emptyList(), 0) // a query it couldn't parse — treat as no matches
        if (code != 200) throw OFFError("Open Food Facts search is having trouble ($code). Try again in a moment.")
        val obj = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: throw OFFError("Open Food Facts sent something unreadable. Try again.")
        val hits = obj["hits"] as? JsonArray ?: return Hits(emptyList(), 0)
        val pages = (obj["page_count"] as? JsonPrimitive)?.intOrNull ?: 1
        return withContext(Dispatchers.Default) {
            Hits(hits.mapNotNull { (it as? JsonObject)?.let { p -> item(p, null)?.copy(barcode = (p["code"] as? JsonPrimitive)?.contentOrNull) } }, pages)
        }
    }

    private suspend fun legacy(query: String, limit: Int): List<FoodItem> {
        val url = "https://us.openfoodfacts.org/cgi/search.pl".toHttpUrl().newBuilder()
            .addQueryParameter("search_terms", FoodSearch.tokens(query).joinToString(" ")).addQueryParameter("search_simple", "1").addQueryParameter("action", "process")
            .addQueryParameter("json", "1").addQueryParameter("sort_by", "unique_scans_n").addQueryParameter("page_size", "$limit")
            .addQueryParameter("fields", FIELDS).build()
        val (code, body) = Http.await(Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build())
        if (code != 200) throw OFFError(if (code == 429) "Open Food Facts is rate-limiting — wait a few seconds, then try again." else "Couldn't reach Open Food Facts — check your connection, or use Custom food.")
        val products = (runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull())?.get("products") as? JsonArray ?: JsonArray(emptyList())
        return withContext(Dispatchers.Default) { products.mapNotNull { (it as? JsonObject)?.let { p -> item(p, null) } } }
    }
}
