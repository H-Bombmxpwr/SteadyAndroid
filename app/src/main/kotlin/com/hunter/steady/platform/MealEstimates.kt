package com.hunter.steady.platform

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.hunter.steady.domain.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume

/** Meals from words: Gemini when it's set up and answering, otherwise this phone and the public food databases. */
object MealEstimates {
    /** [note] says who worked it out; [missing] is what nothing matched. */
    data class Result(val items: List<MealItem>, val assumed: String, val note: String, /** Null when Gemini had no part in it. */ val grounded: Boolean?, val missing: List<String> = emptyList())
    class NoMatch : Exception("None of that matched a food database. Try simpler names, or search for each food.")

    suspend fun describe(gemini: Gemini, text: String, history: List<FoodItem>, again: Boolean = false, photo: Bitmap? = null): Result {
        val why = if (!gemini.isOn) "AI is off" else if (!gemini.isConfigured) "Gemini isn't set up" else try {
            val b = if (photo != null) gemini.mealBreakdown(photo, text) else gemini.mealBreakdown(text, again)
            return Result(b.items, b.assumed, if (photo != null) "Gemini read your photo." else "Gemini worked this out from your words.", b.grounded)
        } catch (e: AIError) { // a photo with no words has nothing to match against a database
            if (!e.isBusy || text.isBlank()) throw e
            if (e is AIError.InvalidKey) "Google rejected your key" else "Gemini is busy"
        }
        val r = local(text, history)
        return r.copy(note = if (photo == null) "$why, so these numbers come from your own foods and public databases. Check the portions."
            else "$why, so your photo wasn't read. These numbers match your words to your own foods and public databases. Check the portions.")
    }

    suspend fun local(text: String, history: List<FoodItem>, everyday: suspend (String) -> List<EverydayFoods.Entry> = UsdaFoods::everyday,
                      lookup: suspend (String) -> List<FoodItem> = { runCatching { FoodSearchService.first(it).items }.onFailure { e -> if (e is CancellationException) throw e }.getOrDefault(emptyList()) }): Result = coroutineScope {
        val mentions = LocalMeals.parse(text).take(12); if (mentions.isEmpty()) throw NoMatch()
        val found = mentions.map { m -> async {
            LocalMeals.own(m.name, history)?.let { return@async it to emptyList<FoodPortion>() }
            // Ordinary foods first; then everything, for brands and restaurants. A near miss beats nothing at all.
            val typed = EverydayFoods.searchText(m.name); val near = EverydayFoods.best(typed, everyday(typed))
            if (near != null && near.second < 1) near.first.item to near.first.portions
            else LocalMeals.database(m.name, lookup(m.name))?.let { it to emptyList<FoodPortion>() } ?: near?.let { it.first.item to it.first.portions }
        } }.awaitAll()
        val items = mentions.zip(found).mapNotNull { (m, f) -> f?.let { (food, portions) ->
            val (g, note) = LocalMeals.grams(m, food, portions)
            MealItem(food.name, note, if (food.servingOnly) null else g, food.calories(g), food.protein(g), food.facts(g), if (food.source == "off" || food.source == null) "off" else food.source!!, food.partial || food.proteinUnknown)
        } }
        if (items.isEmpty()) throw NoMatch()
        Result(items, "", "", null, mentions.zip(found).filter { it.second == null }.map { it.first.name })
    }

    /** What you've logged and saved, newest first, for matching "my usual" before any database. */
    fun history(g: SteadyGraph): List<FoodItem> = MyFoods.all(g).mapNotNull { MyFoods.toFoodItem(it) } +
        g.plan!!.days.sortedByDescending { it.date }.take(60).flatMap { d -> d.foods.sortedByDescending { it.occurredAt } }.distinctBy { it.name.trim().lowercase() }.map { FoodItem.from(it) }
}

/** A product by its barcode: what you entered for it before, then Open Food Facts, then USDA's branded list. */
object BarcodeLookup {
    suspend fun find(code: String, g: SteadyGraph): FoodItem? {
        MyFoods.byBarcode(g, code)?.let { return it }
        val forms = Barcodes.forms(code); var failure: Exception? = null
        try { OpenFoodFacts.lookup(forms.first())?.let { return it } } catch (e: CancellationException) { throw e } catch (e: Exception) { failure = e }
        UsdaFoods.barcode(forms)?.let { return it }
        failure?.let { throw it }
        return null
    }
}

/** The text on a photographed Nutrition Facts panel, read on this phone. The photo isn't sent or kept. */
object LabelReader {
    suspend fun read(photo: Bitmap): NutritionLabel.Label? {
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = suspendCancellableCoroutine<com.google.mlkit.vision.text.Text?> { c -> client.process(InputImage.fromBitmap(photo, 0)).addOnSuccessListener { c.resume(it) }.addOnFailureListener { c.resume(null) } } ?: return null
            return withContext(Dispatchers.Default) {
                NutritionLabel.parse(NutritionLabel.rows(text.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { NutritionLabel.Piece(l.text, it.left, it.top, it.bottom) } }))
            }
        } finally { client.close() }
    }
}
