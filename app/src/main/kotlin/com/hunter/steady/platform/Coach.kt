package com.hunter.steady.platform

import com.hunter.steady.domain.*
import kotlinx.serialization.json.*

/**
 * Port of the rest of AIFoodEstimator.swift: single-food estimate, protein lookup, day/week review and meal
 * suggestions (home or real nearby restaurants). Prompts are verbatim from the source. AI output is data: names
 * on the exclusion/allergy list are dropped locally, restaurant ideas without a verified restaurant are dropped,
 * and restaurant lookups never fall back to an ungrounded answer.
 */
class Coach(private val gemini: Gemini) {
    data class Review(val headline: String, val wins: List<String>, val suggestions: List<Pair<String, String>>)
    data class Suggestion(val name: String, val why: String, val item: MealItem, val restaurant: String? = null, val order: String? = null,
                          val menuURL: String? = null, val published: Boolean = false)
    data class Brief(val label: String, val calories: Int, val carbs: Int, val protein: Int, val fat: Int, val role: String?, val minutesBeforeSession: Int?) {
        val promptLine: String get() {
            var line = "This is specifically their ${label.lowercase()}, and it has its own target: about $calories calories, $carbs g carbs, $protein g protein, $fat g fat. Every suggestion should land close to ALL FOUR of those numbers, not just the calories."
            when (role) {
                "pre-workout" -> line += " They train ${minutesBeforeSession?.let { "about $it minutes" } ?: "shortly"} after this meal, so it has to be easy to digest: carb-forward, low fat, low fiber. Nothing heavy, greasy, or high in fiber — it won't have cleared in time."
                "recovery" -> line += " This is their post-session meal, eaten soon after training, so it should pair real carbohydrate with real protein to refill glycogen and start repair."
            }
            return line
        }
        companion object {
            fun of(t: MealPlanEngine.MealTarget, sessions: List<MealPlanEngine.SessionBlock>) = Brief(t.label, t.calories, t.carbGrams, t.proteinGrams, t.fatGrams,
                when (t.role) { MealPlanEngine.MealRole.PRE_WORKOUT -> "pre-workout"; MealPlanEngine.MealRole.RECOVERY -> "recovery"; else -> null },
                sessions.firstOrNull { it.minutesOfDay >= t.minutesOfDay }?.let { it.minutesOfDay - t.minutesOfDay })
        }
    }

    /** Only bare lab values, and only when the user opted in (source LabSnapshot). */
    class Labs(private val l: LabResult, private val iron: IronCoach.Finding?) {
        val promptLine: String get() = listOfNotNull(l.ldl?.let { "LDL ${it.toInt()} mg/dL" }, l.hdl?.let { "HDL ${it.toInt()} mg/dL" },
            l.triglycerides?.let { "triglycerides ${it.toInt()} mg/dL" }, l.fastingGlucose?.let { "fasting glucose ${it.toInt()} mg/dL" },
            l.a1c?.let { "A1C ${"%.1f".format(it)}%" }, l.ferritin?.let { "ferritin ${it.toInt()} ng/mL" }, l.hemoglobin?.let { "hemoglobin ${"%.1f".format(it)} g/dL" },
            l.transferrinSaturation?.let { "transferrin saturation ${it.toInt()}%" }).joinToString(", ")
        val ironInstruction: String get() = if (iron?.status?.isActionable != true) "" else
            "\nTheir iron stores are low. Favor iron-rich foods — red meat, liver, oysters, mussels, dark-meat poultry, lentils, beans, tofu, spinach, fortified cereal — and pair plant sources with vitamin C (peppers, citrus, tomato, strawberries) in the same dish, because that combination is what actually gets the iron absorbed. Keep coffee, tea, and large calcium servings out of these meals. Do not mention or recommend iron supplements, and do not say anything diagnostic."
        companion object { fun of(plan: Plan, sex: BiologicalSex, today: java.time.LocalDate) = plan.latestLabs?.let { Labs(it, IronCoach.evaluate(plan.latestIronLabs, sex, today)) } }
    }

    private fun prim(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull

    suspend fun estimate(food: String): Pair<MealItem, Boolean> {
        val raw = gemini.cached("food", food) { gemini.generateGrounded(buildJsonArray { addJsonObject { put("text", Prompts.estimate(food)) } }, food) }
        val obj = Gemini.extractJSON(raw.text)
        val item = gemini.payloadItems(JsonArray(listOfNotNull(obj["food"]))).firstOrNull() ?: throw AIError.BadResponse
        return item.copy(assumed = prim(obj, "assumed") ?: item.assumed) to raw.grounded
    }

    suspend fun proteinPer100g(food: String): Double {
        val v = (gemini.json(Prompts.protein(food))["protein_grams_per_100g"] as? JsonPrimitive)?.doubleOrNull
        if (v == null || v < 0 || v > 100) throw AIError.BadResponse
        return v
    }

    private fun parseReview(o: JsonObject): Review {
        val h = prim(o, "headline")?.takeIf { it.isNotBlank() } ?: throw AIError.BadResponse
        return Review(h, (o["wins"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            (o["suggestions"] as? JsonArray).orEmpty().mapNotNull { e -> (e as? JsonObject)?.let { s -> val i = prim(s, "issue"); val w = prim(s, "swap"); if (i != null && w != null) i to w else null } })
    }

    suspend fun reviewDay(day: DayLog, t: DailyTargets, labs: Labs?, prefs: FoodPreferences, zone: java.time.ZoneId): Review {
        val lines = day.foods.sortedWith(compareBy({ it.meal?.raw ?: "z" }, { it.occurredAt })).joinToString("\n") { f ->
            var line = "- [${f.meal?.label ?: "Unspecified"}] ${f.name}: ${f.calories} cal, ${f.proteinGrams} g protein"
            val x = f.facts
            if (x.sodiumMg > 0) line += ", ${x.sodiumMg.toInt()} mg sodium"; if (x.saturatedFatGrams > 0) line += ", ${x.saturatedFatGrams.toInt()} g sat fat"
            if (x.addedSugarGrams > 0) line += ", ${x.addedSugarGrams.toInt()} g added sugar"; if (x.fiberGrams > 0) line += ", ${x.fiberGrams.toInt()} g fiber"
            line
        }
        val tot = day.totalFacts
        val labSection = labs?.let { "\nThe user chose to share recent lab numbers (values only) to steer food choices: ${it.promptLine}.\nWeight your suggestions toward improving these markers — for high LDL or triglycerides favor swaps that cut saturated and trans fat and add soluble fiber; for high glucose or A1C favor swaps that cut added sugar and refined carbs. Where a suggestion relates to a marker, phrase it as something worth raising with their doctor. You are not giving medical advice and must not diagnose or recommend medication.${it.ironInstruction}" } ?: ""
        val prompt = """You are a supportive nutrition coach reviewing one day of eating. Be specific and practical, never preachy. Suggestions must be food SUBSTITUTIONS into what was actually eaten (swap X for Y in that meal), not generic advice.${prefs.promptSection}$labSection
Targets: ${t.calories} cal, ${t.proteinGrams} g protein.
Eaten (total ${day.totalCalories} cal, ${day.totalProtein} g protein, ${tot.sodiumMg.toInt()} mg sodium, ${tot.saturatedFatGrams.toInt()} g sat fat, ${tot.addedSugarGrams.toInt()} g added sugar, ${tot.fiberGrams.toInt()} g fiber):
$lines
Respond with only JSON:
{"headline": "<one sentence verdict on the day>", "wins": ["<1-3 short things that went well>"], "suggestions": [{"issue": "<what to improve, tied to a specific food eaten>", "swap": "<the concrete substitution and roughly what it saves or adds>"}]}
Give 2-4 suggestions."""
        return parseReview(gemini.json(prompt))
    }

    suspend fun reviewWeek(days: List<DayLog>, t: DailyTargets, labs: Labs?, prefs: FoodPreferences, period: String = "WEEK"): Review {
        val logged = days.filter { it.totalCalories > 0 }.sortedBy { it.date }
        val fmt = java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d")
        val lines = if (logged.size > 45) logged.groupBy { it.date.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.SUNDAY)) }.toSortedMap().map { (start, ds) ->
            val n = maxOf(1, ds.size).toDouble(); fun avg(f: (NutritionFacts) -> Double) = (ds.sumOf { f(it.totalFacts) } / n).toInt()
            val top = ds.flatMap { it.foods }.groupingBy { it.name }.eachCount().entries.sortedByDescending { it.value }.take(3).joinToString(", ") { "${it.key} ×${it.value}" }
            "- Week of ${start.format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))} (${ds.size} days): avg ${(ds.sumOf { it.totalCalories } / n).toInt()} cal, ${(ds.sumOf { it.totalProtein } / n).toInt()} g protein, ${avg { it.sodiumMg }} mg sodium, ${avg { it.saturatedFatGrams }} g sat fat, ${avg { it.addedSugarGrams }} g added sugar, ${avg { it.fiberGrams }} g fiber" + if (top.isNotEmpty()) "; most eaten: $top" else ""
        }.joinToString("\n") else logged.joinToString("\n") { d ->
            val x = d.totalFacts; val big = d.foods.sortedByDescending { it.calories }.take(3).joinToString(", ") { "${it.name} (${it.calories})" }
            "- ${d.date.format(fmt)}: ${d.totalCalories} cal, ${d.totalProtein} g protein, ${x.sodiumMg.toInt()} mg sodium, ${x.saturatedFatGrams.toInt()} g sat fat, ${x.addedSugarGrams.toInt()} g added sugar, ${x.fiberGrams.toInt()} g fiber" + if (big.isNotEmpty()) "; biggest: $big" else ""
        }
        if (lines.isEmpty()) throw AIError.Server(0, "Log a few days first")
        val labSection = labs?.let { "\nThe user chose to share recent lab numbers (values only) to steer food choices: ${it.promptLine}.\nWeight suggestions toward improving these markers, phrase related notes as things worth raising with their doctor, and never diagnose or recommend medication.${it.ironInstruction}" } ?: ""
        val prompt = """You are a supportive nutrition coach reviewing a $period of eating. Look for repeating patterns (a daily soda, heavy weekend meals, low protein at breakfast) rather than one-off slips. Be specific and practical, never preachy. Suggestions must be substitutions into foods that were actually eaten repeatedly.${prefs.promptSection}$labSection
Daily targets: ${t.calories} cal, ${t.proteinGrams} g protein.
The ${period.lowercase()} (${logged.size} logged day${if (logged.size == 1) "" else "s"}${if (logged.size > 45) ", summarized by week" else ""}):
$lines
Respond with only JSON:
{"headline": "<one sentence verdict on the ${period.lowercase()}>", "wins": ["<1-3 short things that went well>"], "suggestions": [{"issue": "<the recurring pattern to improve, tied to specific foods>", "swap": "<the concrete substitution and roughly what it saves per week>"}]}
Give 2-4 suggestions."""
        return parseReview(gemini.json(prompt))
    }

    suspend fun suggestMeals(meal: String, remainingCalories: Int, remainingProtein: Int, eatenToday: List<String>, labs: Labs?, prefs: FoodPreferences,
                             brief: Brief? = null, count: Int = 3, avoid: List<String> = emptyList(), nearby: String? = null): List<Suggestion> {
        val labSection = labs?.let { "\nThe user chose to share recent lab numbers (values only): ${it.promptLine}. Favor suggestions that would help those markers (less saturated fat and added sugar, more fiber) without saying anything that sounds like medical advice.${it.ironInstruction}" } ?: ""
        val eaten = if (eatenToday.isEmpty()) "Nothing has been logged yet today." else "Already eaten today: ${eatenToday.joinToString(", ")}. Don't repeat these."
        val target = brief?.promptLine ?: "They have $remainingCalories calories and $remainingProtein g protein left in today's budget — every option must fit inside the remaining calories, and at least two should make a real dent in the protein gap."
        val avoidLine = if (avoid.isEmpty()) "" else " Do NOT suggest any of these — they were already offered and turned down: ${avoid.joinToString(", ")}. Come back with something genuinely different, not a variation on them."
        val s = if (count == 1) "" else "s"
        val prompt = if (nearby != null) """Find $count genuinely good $meal option$s on the menus of real restaurants, cafés or fast-casual chains in or very near $nearby. Search for their actual published menus and nutrition information — only name places that really exist there, and only dishes that are really on their menu. If you can't verify a place has the dish, leave it out rather than guessing.
$target $eaten$avoidLine${prefs.exclusionsSection}$labSection
Prefer things that are ordinary orders rather than obscure hacks, and say plainly how to order each one so the numbers hold (what to leave off, what to ask for on the side, what size).
${Prompts.GUIDANCE}
Use the restaurant's own published numbers when they exist, and say so in "assumed"; otherwise estimate from the ingredients and say that instead.
Respond with only JSON:
{"suggestions": [{"name": "<the menu item, as they call it>", "restaurant": "<the restaurant or chain name, and its neighbourhood>", "order": "<one short sentence: how to order it>", "why": "<one short sentence: why this fits right now>", "assumed": "<short: published numbers, or what you estimated from>", "basis": "<'published' if these are the restaurant's own numbers for this exact order, otherwise 'estimated'>", "menu_url": "<the page you found the dish on, or empty>", "food": {${Prompts.NUTRITION_SCHEMA}}}]}
If ordering changes (no sauce, a different size) mean the published numbers no longer apply, the basis is 'estimated'."""
        else """Suggest $count realistic $meal option$s someone could actually make at home or grab easily. $target $eaten$avoidLine${prefs.promptSection}$labSection
${Prompts.GUIDANCE}
Respond with only JSON:
{"suggestions": [{"name": "<short dish name>", "why": "<one short sentence: why this fits right now>", "assumed": "<short: the exact portion assumed>", "food": {${Prompts.NUTRITION_SCHEMA}}}]}"""
        // Restaurants are a question about the world: grounded, no silent ungrounded fallback.
        val obj = if (nearby == null) gemini.json(prompt) else Gemini.extractJSON(gemini.generate(buildJsonArray { addJsonObject { put("text", prompt) } }, grounded = true).text)
        val out = (obj["suggestions"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val name = prim(o, "name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val food = (o["food"] as? JsonObject) ?: return@mapNotNull null
            val item = gemini.payloadItems(JsonArray(listOf(JsonObject(food + ("name" to JsonPrimitive(name)) + ("assumed" to JsonPrimitive(prim(o, "assumed") ?: "")))))).firstOrNull() ?: return@mapNotNull null
            if (prefs.excludes(name) || prefs.excludes(prim(o, "assumed") ?: "")) return@mapNotNull null
            if (nearby != null && prim(o, "restaurant").isNullOrBlank()) return@mapNotNull null
            Suggestion(name, prim(o, "why") ?: "", item, prim(o, "restaurant"), prim(o, "order"), Gemini.validLink(prim(o, "menu_url")),
                nearby != null && prim(o, "basis")?.lowercase() == "published")
        }
        if (out.isEmpty()) throw AIError.BadResponse
        return out
    }
}
