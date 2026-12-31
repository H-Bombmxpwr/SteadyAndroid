package com.hunter.steady.platform

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import com.hunter.steady.BuildConfig
import com.hunter.steady.domain.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Source `EstimatorError`, with the same user-facing sentences. */
sealed class AIError(message: String, val retryable: Boolean = false) : Exception(message) {
    /** Gemini can't answer right now but nothing's wrong with the question, so another route is worth taking. */
    val isBusy get() = this === Overloaded || this === TimedOut || this === NotConfigured || this === TurnedOff || this is Quota || this is InvalidKey
    object NotConfigured : AIError("AI isn't set up. Add your free Gemini key in Settings → Food → Estimates & AI, or log this by hand.")
    object TurnedOff : AIError("AI is off. Turn it on in Settings → Food → Estimates & AI, or log this by hand.")
    object BadResponse : AIError("The estimate came back in a shape Steady couldn't read. Try again, or enter it by hand.")
    class InvalidKey(d: String?) : AIError("Google rejected the API key${d?.let { " ($it)" } ?: ""}. Check it in Settings → Food → Estimates & AI.")
    class Quota(grounded: Boolean) : AIError(if (grounded) "The free web-lookup quota is used up for now. Estimates still work without it." else "The free Gemini quota is used up for now. Try again later, or log by hand.", true)
    object Overloaded : AIError("Gemini is overloaded right now. Try again in a minute.", true)
    object Offline : AIError("You're offline. Manual logging, barcode history and saved meals still work.", true)
    object TimedOut : AIError("Gemini took too long to answer. Try again.", true)
    class Server(code: Int, m: String?) : AIError("Gemini returned an error ($code)${m?.let { ": $it" } ?: ""}.")
}

data class MealItem(val name: String, val assumed: String, val grams: Double?, val calories: Int, val protein: Int, val facts: NutritionFacts,
                    /** "ai", or the database the numbers came from. */ val source: String = "ai", val partial: Boolean = false) {
    val density get() = FoodDensity.of(calories, grams)?.raw
    fun toLog(meal: Meal?, now: java.time.Instant) = FoodLog(name = name, calories = calories, proteinGrams = protein, grams = grams,
        source = source, density = density, meal = meal, createdAt = now, partialNutrition = partial, facts = facts)
}
data class MealBreakdown(val items: List<MealItem>, val assumed: String, val grounded: Boolean, val sources: List<String>)
data class RecipeBreakdown(val name: String, val servings: Double, val items: List<MealItem>, val assumed: String)

/**
 * Port of 75/Services/AIFoodEstimator.swift (food-logging paths). Requests carry only the food text/photo/link
 * the user submitted — never profile, weight, cycle, progress photos or raw health records (spec §9.3).
 */
class Gemini(private val context: Context, private val settings: () -> com.hunter.steady.data.AppSettings) {
    private val secrets = SecretStore(context)
    private val prefs = context.getSharedPreferences("steady_ai", Context.MODE_PRIVATE)
    val userKey: String? get() = secrets.get(SecretStore.GEMINI_KEY)?.takeIf { it.isNotBlank() }
    val proxy: String? get() = BuildConfig.AI_PROXY_URL.takeIf { it.isNotBlank() }
    /** The "Use AI" switch. Off, nothing goes to Google. */
    val isOn get() = settings().useAI
    val isConfigured get() = isOn && (userKey != null || proxy != null)
    /** False when Android Keystore refused to store it (rare, device-specific) — never a crash. */
    fun setKey(key: String?): Boolean = runCatching { secrets.put(SecretStore.GEMINI_KEY, key?.trim()) }.isSuccess

    private val accurate get() = !settings().aiFast
    private val cache get() = EstimateCache.of(context)

    val groundingCoolingDown get() = System.currentTimeMillis() < prefs.getLong("ai.grounding.cooldownUntil", 0)
    private fun parkGrounding() = prefs.edit().putLong("ai.grounding.cooldownUntil", System.currentTimeMillis() + 30 * 60_000).apply()
    fun resumeGrounding() = prefs.edit().remove("ai.grounding.cooldownUntil").apply()

    data class Raw(val text: String, val grounded: Boolean, val sources: List<String>)

    /** Every AI request in the app goes through here, so this is where the "Use AI" switch is kept. */
    suspend fun generate(parts: JsonArray, grounded: Boolean, tools: JsonArray? = null): Raw = withContext(Dispatchers.IO) {
        if (!isOn) throw AIError.TurnedOff
        val key = userKey; val searching = grounded || tools != null
        if (key == null && proxy == null) throw AIError.NotConfigured
        val payload = buildJsonObject {
            putJsonArray("contents") { addJsonObject { put("parts", parts) } }
            val t = tools ?: if (grounded) buildJsonArray { addJsonObject { putJsonObject("google_search") {} } } else null
            if (t != null) { put("tools", t); putJsonObject("generationConfig") { put("temperature", 0) } }
            else putJsonObject("generationConfig") { put("responseMimeType", "application/json"); put("temperature", 0) }
        }.toString()
        // Reading a page or a video takes a while; full Flash thinks before answering, so it gets more room too.
        val (models, attempt, budget) = when { tools != null -> Triple(GeminiTransport.accurate, 60_000L, 120_000L); grounded -> Triple(GeminiTransport.search, 20_000L, 35_000L)
            accurate -> Triple(GeminiTransport.accurate, 45_000L, 75_000L); else -> Triple(GeminiTransport.fast, 15_000L, 35_000L) }
        val text = try { GeminiTransport.send(models, key ?: "proxy", searching, attempt, budget) { model ->
            val url = if (key != null) "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent" else "${proxy!!.trimEnd('/')}/v1/generate?model=$model"
            Http.await(Request.Builder().url(url).post(payload.toRequestBody("application/json".toMediaType()))
                .apply { if (key != null) { header("x-goog-api-key", key); header("X-Android-Package", context.packageName); signingSha1?.let { header("X-Android-Cert", it) } } }.build())
        } } catch (e: AIError.Quota) { if (searching) parkGrounding(); throw e }
        // Model output is data: any shape surprise becomes BadResponse, never an uncaught exception.
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: throw AIError.BadResponse
        val cand = (root["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
        if (cand == null) {
            val blocked = ((root["promptFeedback"] as? JsonObject)?.get("blockReason") as? JsonPrimitive)?.contentOrNull
            throw if (blocked != null) AIError.Server(200, "Gemini declined this request ($blocked)") else AIError.BadResponse
        }
        val out = (((cand["content"] as? JsonObject)?.get("parts")) as? JsonArray).orEmpty()
            .mapNotNull { ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull }.joinToString("")
        if (out.isBlank()) throw AIError.BadResponse
        // "Looked up" only with real evidence: grounding chunks actually returned (spec §7.2).
        val chunks = (cand["groundingMetadata"] as? JsonObject)?.get("groundingChunks") as? JsonArray
        val sources = chunks.orEmpty().mapNotNull { (((it as? JsonObject)?.get("web") as? JsonObject)?.get("uri") as? JsonPrimitive)?.contentOrNull }
        Raw(out, sources.isNotEmpty(), sources)
    }

    /** Grounded first within a 6 s deadline (plain call in flight concurrently); cooldown after a grounding quota hit. */
    internal suspend fun generateGrounded(parts: JsonArray, named: String): Raw = coroutineScope {
        // Published numbers exist only for named places and products. "Two eggs and toast" has none, and asking spends quota to find that out.
        if (groundingCoolingDown || !BrandHint.namesBrand(named)) return@coroutineScope generate(parts, grounded = false)
        val plain = async { runCatching { generate(parts, grounded = false) } }
        val g = withTimeoutOrNull(6_000) { runCatching { generate(parts, grounded = true) } }
        val gr = g?.getOrNull()
        if (gr != null && runCatching { extractJSON(gr.text) }.isSuccess) { plain.cancel(); return@coroutineScope gr }
        plain.await().getOrThrow()
    }

    internal fun payloadItems(arr: JsonArray?): List<MealItem> = arr.orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        fun d(k: String) = (o[k] as? JsonPrimitive)?.doubleOrNull
        val name = (o["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val cal = d("calories") ?: return@mapNotNull null
        if (name.isEmpty() || cal < 0 || cal > 5000) return@mapNotNull null // range check: model output is data
        MealItem(name, (o["assumed"] as? JsonPrimitive)?.contentOrNull.orEmpty(), d("portion_grams")?.takeIf { it > 0 && it < 5000 },
            cal.roundToIntSwift(), (d("protein_g") ?: 0.0).roundToIntSwift(),
            NutritionFacts(d("carbs_g") ?: 0.0, d("fat_g") ?: 0.0, d("saturated_fat_g") ?: 0.0, d("trans_fat_g") ?: 0.0, d("cholesterol_mg") ?: 0.0,
                d("sodium_mg") ?: 0.0, d("fiber_g") ?: 0.0, d("sugar_g") ?: 0.0, d("added_sugar_g") ?: 0.0, d("potassium_mg") ?: 0.0,
                d("calcium_mg") ?: 0.0, d("iron_mg") ?: 0.0))
    }

    /** An answer already paid for, or a new one. [again] asks afresh: the last answer wasn't what they wanted. */
    internal suspend fun cached(kind: String, text: String, again: Boolean = false, ask: suspend () -> Raw): Raw {
        if (!isOn) throw AIError.TurnedOff
        val k = EstimateCache.key(kind, text, accurate)
        if (!again) withContext(Dispatchers.IO) { cache.get(k) }?.let { return Raw(it.json, it.sources.isNotEmpty(), it.sources) }
        return ask().also { r -> if (runCatching { extractJSON(r.text) }.isSuccess) withContext(Dispatchers.IO) { cache.put(k, EstimateCache.Entry(r.text, r.sources, System.currentTimeMillis())) } }
    }

    suspend fun mealBreakdown(description: String, again: Boolean = false): MealBreakdown {
        val raw = cached("meal", description, again) { generateGrounded(buildJsonArray { addJsonObject { put("text", Prompts.describe(description)) } }, description) }
        val obj = extractJSON(raw.text)
        val items = payloadItems(obj["items"] as? JsonArray)
        if (items.isEmpty()) throw AIError.BadResponse
        return MealBreakdown(items, (obj["assumed"] as? JsonPrimitive)?.contentOrNull.orEmpty(), raw.grounded, raw.sources)
    }

    suspend fun mealBreakdown(photo: Bitmap, notes: String): MealBreakdown {
        val jpeg = withContext(Dispatchers.Default) { downscaledJPEG(photo) }
        val parts = buildJsonArray {
            addJsonObject { put("text", Prompts.photo(notes)) }
            addJsonObject { putJsonObject("inline_data") { put("mime_type", "image/jpeg"); put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP)) } }
        }
        val raw = generateGrounded(parts, notes)
        val obj = extractJSON(raw.text)
        val items = payloadItems(obj["items"] as? JsonArray)
        if (items.isEmpty()) throw AIError.BadResponse // includes "no food in the photo"
        return MealBreakdown(items, (obj["assumed"] as? JsonPrimitive)?.contentOrNull.orEmpty(), raw.grounded, raw.sources)
    }

    suspend fun recipeBreakdown(url: String): RecipeBreakdown {
        val link = validLink(url) ?: throw AIError.Server(0, "That isn't a web link Steady can read")
        val tools = buildJsonArray { addJsonObject { putJsonObject("url_context") {} }; addJsonObject { putJsonObject("google_search") {} } }
        val host = runCatching { java.net.URI(link).host?.lowercase() }.getOrNull() ?: ""
        val parts = buildJsonArray {
            addJsonObject { put("text", Prompts.recipe(link)) }
            if (host.contains("youtube.com") || host.contains("youtu.be")) addJsonObject { putJsonObject("file_data") { put("file_uri", link) } }
        }
        val raw = generate(parts, grounded = true, tools = tools)
        val obj = extractJSON(raw.text)
        val items = payloadItems(obj["items"] as? JsonArray)
        val note = (obj["note"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        if (items.isEmpty()) throw AIError.Server(0, "Couldn't read that link" + (note?.let { ": $it" } ?: ""))
        val servings = ((obj["servings"] as? JsonPrimitive)?.doubleOrNull ?: 1.0).coerceIn(1.0, 48.0)
        return RecipeBreakdown((obj["title"] as? JsonPrimitive)?.contentOrNull ?: "Recipe", servings, items, (obj["assumed"] as? JsonPrimitive)?.contentOrNull.orEmpty())
    }

    /** Free-form JSON task used by coaching, meal ideas and planning (prompt text is shown in Settings). */
    suspend fun json(prompt: String, grounded: Boolean = false): JsonObject =
        extractJSON(generate(buildJsonArray { addJsonObject { put("text", prompt) } }, grounded).text)

    suspend fun checkKey(): String = try { json("Reply with only JSON: {\"ok\": true}"); "Estimates work." }
        catch (e: CancellationException) { throw e } catch (e: Exception) { userMessage(e) }

    /** Signing-cert SHA-1, so the key can be restricted to this app in Google Cloud (Android app restriction). */
    private val signingSha1: String? by lazy { runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
        val cert = info.signingInfo!!.apkContentsSigners.first().toByteArray()
        java.security.MessageDigest.getInstance("SHA-1").digest(cert).joinToString("") { "%02X".format(it) }
    }.getOrNull() }

    companion object {
        /** A sentence for any failure from an AI call, so a surprise exception shows as text instead of crashing the screen. */
        fun userMessage(e: Throwable): String = when (e) {
            is AIError -> e.message ?: "Something went wrong with the estimate."
            is IOException -> AIError.Offline.message!!
            else -> "Something went wrong with the estimate (${e.javaClass.simpleName}). Try again, or log it by hand."
        }

        /** Fenced or prose-wrapped JSON is tolerated: take the outermost object. */
        fun extractJSON(text: String): JsonObject {
            val start = text.indexOf('{'); val end = text.lastIndexOf('}')
            if (start < 0 || end <= start) throw AIError.BadResponse
            return runCatching { Json.parseToJsonElement(text.substring(start, end + 1)).jsonObject }.getOrElse { throw AIError.BadResponse }
        }
        fun validLink(text: String?): String? {
            val t = text?.trim() ?: return null
            val uri = runCatching { java.net.URI(t) }.getOrNull() ?: return null
            return if ((uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()) t else null
        }
        fun downscaledJPEG(b: Bitmap, max: Int = 768): ByteArray {
            val scale = minOf(1f, max.toFloat() / maxOf(b.width, b.height))
            val s = if (scale < 1f) Bitmap.createScaledBitmap(b, (b.width * scale).toInt(), (b.height * scale).toInt(), true) else b
            return ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        }
    }
}

/** Verbatim prompt catalog (AISettingsView shows these with ‹placeholders›). */
object Prompts {
    const val NUTRITION_SCHEMA = "\"portion_grams\": <number, estimated weight of this exact portion in grams>, \"calories\": <integer kcal for the portion>, \"protein_g\": <number g>, \"carbs_g\": <number g>, \"fat_g\": <number g>, \"saturated_fat_g\": <number g>, \"trans_fat_g\": <number g>, \"cholesterol_mg\": <number mg>, \"sodium_mg\": <number mg>, \"fiber_g\": <number g>, \"sugar_g\": <number g, total sugars>, \"added_sugar_g\": <number g>, \"potassium_mg\": <number mg>, \"calcium_mg\": <number mg>, \"iron_mg\": <number mg>"
    const val GUIDANCE = "Act like a careful nutrition coach. Estimate realistic, typical portion sizes — do NOT inflate them; assume an average adult serving unless the description clearly says otherwise. Base every value on USDA-style nutrition data and aim for the accurate middle of the plausible range, not the high end — most estimates come back too high, so round toward the honest number rather than padding for safety. Include cooking fats and condiments that are actually present, but don't add extras that probably aren't there. When a restaurant, chain, or packaged brand is named — or the dish is clearly from one — search for and use that restaurant's or brand's published nutrition numbers instead of generic estimates, and say so in \"assumed\"."

    fun describe(description: String) = """Break this meal description into separate food items and estimate the full nutrition of each. $GUIDANCE
List EVERY distinct component or ingredient as its own item — never merge two ingredients into one line. Oils, butter, cheeses, sauces, and dressings each get their own item (feta and cream cheese are two items; olive oil is never folded into the vegetables it's on). If the user names an ingredient, it must appear as its own item.
Meal: "${description.replace("\"", "'")}"
Respond with only JSON:
{"items": [{"name": "<short item name>", "assumed": "<short: the exact portion you assumed for this item, e.g. '2 tbsp, drizzled over the salad'>", $NUTRITION_SCHEMA}], "assumed": "<one short sentence: overall assumptions about the meal>"}"""

    fun photo(notes: String): String {
        val n = notes.trim().let { if (it.isEmpty()) "" else "\nThe user adds: \"${it.replace("\"", "'")}\"." }
        return """Identify every distinct food in this photo and estimate the full nutrition of each from the portions shown. $GUIDANCE
List EVERY distinct component as its own item — never merge two foods into one line; sauces, dressings, sides, and drinks each get their own item.$n
Respond with only JSON:
{"items": [{"name": "<short item name>", "assumed": "<short: what you identified and the portion you assumed>", $NUTRITION_SCHEMA}], "assumed": "<one short sentence: overall assumptions about the plate>"}
If there is no food in the photo, use {"items": []}."""
    }

    fun recipe(url: String): String {
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: ""
        val video = if (host.contains("youtube.com") || host.contains("youtu.be"))
            "This is a video — watch it and read its on-screen text, title, and description, and use the top comments to pin down exact quantities."
            else "Read the page. If it's a video post, use its caption, description, and top comments to pin down exact quantities."
        return """The user pasted a link to a recipe. $video Get the ingredient list and quantities as precisely as you can, then break the FULL recipe (as written, not one serving) into its ingredients and estimate the nutrition of each. $GUIDANCE
List EVERY ingredient as its own item — never merge two ingredients into one line; oils, butter, and sauces each get their own item. Base each item on the amount used in the WHOLE recipe.
Start each item's "assumed" with the amount exactly as the recipe gives it (cups stay cups, "2 cloves" stays "2 cloves"), then its weight in grams.
Also report how many servings the whole recipe makes.
Link: $url
Respond with only JSON:
{"title": "<recipe name>", "servings": <integer: how many servings the whole recipe yields, best estimate, at least 1>, "items": [{"name": "<ingredient>", "assumed": "<short: the amount used in the whole recipe, e.g. '2 cups, ~250 g'>", $NUTRITION_SCHEMA}], "assumed": "<one short sentence: overall assumptions about the recipe>", "note": "<if you could NOT read the link, say so in a few words; otherwise empty>"}
If you cannot read the link at all, use {"items": [], "note": "<why>"}."""
    }

    fun estimate(food: String) = """Estimate the full nutrition for one typical serving of: "${food.replace("\"", "'")}". $GUIDANCE
Respond with only JSON:
{"food": {"name": "<short food name>", $NUTRITION_SCHEMA}, "assumed": "<one short sentence: exactly what food and serving size you assumed>"}"""

    fun protein(food: String) = """Estimate the protein content of this food: "${food.replace("\"", "'")}".
Respond with only JSON:
{"protein_grams_per_100g": <number, grams of protein per 100 grams>, "assumed": "<short phrase: what food you assumed this is>"}"""
}
