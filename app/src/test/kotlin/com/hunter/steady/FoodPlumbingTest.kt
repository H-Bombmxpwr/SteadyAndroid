package com.hunter.steady

import com.hunter.steady.domain.*
import com.hunter.steady.platform.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.Instant

/** Gemini being busy shouldn't be the person's problem. Port of 75Tests/FoodPlumbingTests.swift. */
class FoodPlumbingTest {
    @Before fun setUp() = GeminiTransport.reset()

    @Test fun busyModelHandsOverToTheNext() = runBlocking {
        val asked = mutableListOf<String>()
        assertEquals("ok", GeminiTransport.send(listOf("a", "b"), "k") { asked += it; if (it == "a") 503 to "" else 200 to "ok" }); assertEquals(listOf("a", "b"), asked)
    }
    @Test fun spentModelIsSkippedNextTimeButOnlyForThatKey() = runBlocking {
        val asked = mutableListOf<String>(); val fetch: suspend (String) -> Pair<Int, String> = { asked += it; if (it == "a") 429 to """{"quotaId":"RequestsPerDayPerModel"}""" else 200 to "" }
        repeat(2) { GeminiTransport.send(listOf("a", "b"), "k", fetch = fetch) }; assertEquals(listOf("a", "b", "b"), asked)
        GeminiTransport.send(listOf("a", "b"), "other", fetch = fetch); assertEquals(listOf("a", "b"), asked.takeLast(2))
    }
    @Test fun rejectedKeyStopsAtOnce() = runBlocking {
        var calls = 0
        try { GeminiTransport.send(listOf("a", "b"), "k") { calls++; 403 to "" }; fail() } catch (e: AIError.InvalidKey) { assertTrue(e.isBusy) }
        assertEquals(1, calls)
    }
    @Test fun overloadGetsOneMoreLap() = runBlocking { var calls = 0; GeminiTransport.send(listOf("a", "b"), "k") { if (++calls <= 2) 503 to "" else 200 to "" }; assertEquals(3, calls) }
    @Test fun slowModelHandsOver() = runBlocking { assertEquals("b", GeminiTransport.send(listOf("a", "b"), "k", attemptMs = 50) { if (it == "a") kotlinx.coroutines.delay(5_000); 200 to it }) }
    @Test fun offlineSaysSo() = runBlocking { var calls = 0; try { GeminiTransport.send(listOf("a", "b"), "k") { calls++; throw java.net.UnknownHostException() }; fail() } catch (e: AIError.Offline) { }; assertEquals(1, calls) }
    @Test fun restPeriods() {
        assertEquals(31.0, GeminiTransport.restPeriod(429, """{"quotaId":"PerMinute","retryDelay": "31s"}"""), 0.0)
        assertEquals(12 * 3600.0, GeminiTransport.restPeriod(429, """{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier","retryDelay":"9s"}""", Instant.parse("2026-12-26T20:00:00Z")), 0.0)
    }
    @Test fun sameWordsHitTheCache() {
        val k = EstimateCache.key("meal", "Two eggs,  toast!", false); assertEquals(k, EstimateCache.key("meal", "two eggs, toast", false)); assertNotEquals(k, EstimateCache.key("meal", "two eggs, toast", true))
        assertNotEquals(EstimateCache.key("meal", "1.5 cups rice", false), EstimateCache.key("meal", "15 cups rice", false))
        val f = File.createTempFile("cache", ".json"); val now = System.currentTimeMillis(); EstimateCache(f).put(k, EstimateCache.Entry("{}", saved = now))
        val again = EstimateCache(f); assertEquals("{}", again.get(k)?.json); assertNull(again.get(k, now + EstimateCache.MAX_AGE + 1)); again.clear(); assertNull(EstimateCache(f).get(k))
    }

    private fun food(n: String, c: Double, src: String? = "usda", brand: String? = null, pg: Double? = null) = FoodItem(n, c, 10.0, 5.0, 5.0, portionGrams = pg, source = src, brand = brand)
    @Test fun buildsAMealFromDatabases() = runBlocking {
        val m = MealEstimates.local("two eggs, zorbfruit", emptyList(), { emptyList() }) { if (it == "eggs") listOf(food("Egg — Acme", 999.0, null, "Acme"), food("Egg, whole, raw", 143.0)) else emptyList() }
        assertEquals(listOf("Egg, whole, raw"), m.items.map { it.name }); assertEquals(143, m.items[0].calories); assertEquals(listOf("zorbfruit"), m.missing); assertNull(m.grounded); assertEquals("usda", m.items[0].source)
    }
    @Test fun yourOwnFoodWins() = runBlocking {
        assertEquals(500, MealEstimates.local("protein oats", listOf(food("Protein oats", 200.0, null, pg = 250.0)), { fail(); emptyList() }) { fail(); emptyList() }.items[0].calories)
    }
    @Test fun usdaBarcodeTakesOnlyTheExactProduct() {
        val foods = Json.parseToJsonElement("""[{"description":"OTHER 16000275287","gtinUpc":"00099999999999","foodNutrients":[{"nutrientNumber":"208","value":100}]},
            {"description":"CHEERIOS","dataType":"Branded","gtinUpc":"00016000275287","servingSize":39,"servingSizeUnit":"MG","foodNutrients":[{"nutrientNumber":"208","value":360},{"nutrientNumber":"203","value":12}]}]""").jsonArray.map { it.jsonObject }
        val i = UsdaFoods.exact(Barcodes.forms("016000275287"), foods)!!; assertEquals(360.0, i.kcal100, 0.0); assertEquals(39.0, i.portionGrams!!, 0.0); assertNull(UsdaFoods.exact(listOf("123"), foods))
    }
    @Test fun anEnteredBarcodeIsKnownNextTime() {
        val g = SteadyGraph(); MyFoods.save(g, "Local granola", "bowl", 50.0, 230, 5, NutritionFacts(), true, Instant.now(), "999000111222")
        assertEquals("Local granola", MyFoods.byBarcode(g, "0999000111222")?.name); assertNull(MyFoods.byBarcode(g, "123456789012"))
        MyFoods.save(g, "Other granola", null, null, 100, 5, NutritionFacts(), true, Instant.now(), "999000111222"); assertEquals("Other granola", MyFoods.byBarcode(g, "999000111222")?.name)
    }
}
