package com.hunter.steady.platform

import com.hunter.steady.domain.FoodItem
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

    suspend fun search(query: String, limit: Int = 25): List<FoodItem> {
        cache[query]?.let { return it }
        var last: Exception = OFFError("Couldn't reach Open Food Facts — check your connection, or use Custom Food.")
        for (attempt in 0 until 2) {
            if (attempt > 0) delay(attempt * 1500L)
            try { return perform(query, limit).also { if (it.isNotEmpty()) cache[query] = it } }
            catch (e: OFFError) { last = e; if (e.message?.contains("rate") == true) break }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; last = OFFError("Couldn't reach Open Food Facts — check your connection, or use Custom Food.") }
        }
        throw last
    }

    /**
     * Open Food Facts' search service (search.openfoodfacts.org). The legacy /cgi/search.pl endpoint now answers
     * 503 almost every time — that was the "error when searching". It stays as a fallback only.
     */
    private suspend fun perform(query: String, limit: Int): List<FoodItem> {
        val primary = runCatching { searchService(query) }
        primary.getOrNull()?.let { return it.take(limit) }
        val e = primary.exceptionOrNull()
        if (e is kotlinx.coroutines.CancellationException) throw e
        return try { legacy(query, limit) } catch (e2: kotlinx.coroutines.CancellationException) { throw e2 } catch (e2: Exception) { throw (e as? OFFError) ?: (e2 as? OFFError) ?: OFFError("Couldn't reach Open Food Facts — check your connection, or use Custom food.") }
    }

    private suspend fun searchService(query: String): List<FoodItem> {
        val url = "https://search.openfoodfacts.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query).addQueryParameter("page_size", "50")
            .addQueryParameter("fields", "code,$FIELDS").build()
        val (code, body) = try { Http.await(Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build()) }
            catch (e: java.io.IOException) { throw OFFError("Couldn't reach Open Food Facts — check your connection, or use Custom food.") }
        if (code == 429) throw OFFError("Open Food Facts is rate-limiting — wait a few seconds, then try again.")
        if (code != 200) throw OFFError("Open Food Facts search is having trouble ($code). Try again in a moment.")
        val hits = (runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: throw OFFError("Open Food Facts sent something unreadable. Try again."))["hits"] as? JsonArray
            ?: return emptyList()
        return withContext(Dispatchers.Default) {
            OpenFoodFactsMapping.rank(hits.mapNotNull { (it as? JsonObject)?.let { p -> item(p, null)?.copy(barcode = (p["code"] as? JsonPrimitive)?.contentOrNull) } }, query)
        }
    }

    private suspend fun legacy(query: String, limit: Int): List<FoodItem> {
        val url = "https://us.openfoodfacts.org/cgi/search.pl".toHttpUrl().newBuilder()
            .addQueryParameter("search_terms", query).addQueryParameter("search_simple", "1").addQueryParameter("action", "process")
            .addQueryParameter("json", "1").addQueryParameter("sort_by", "unique_scans_n").addQueryParameter("page_size", "$limit")
            .addQueryParameter("fields", FIELDS).build()
        val (code, body) = Http.await(Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build())
        if (code != 200) throw OFFError(if (code == 429) "Open Food Facts is rate-limiting — wait a few seconds, then try again." else "Couldn't reach Open Food Facts — check your connection, or use Custom food.")
        val products = (runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull())?.get("products") as? JsonArray ?: JsonArray(emptyList())
        return withContext(Dispatchers.Default) { OpenFoodFactsMapping.rank(products.mapNotNull { (it as? JsonObject)?.let { p -> item(p, null) } }, query) }
    }
}
