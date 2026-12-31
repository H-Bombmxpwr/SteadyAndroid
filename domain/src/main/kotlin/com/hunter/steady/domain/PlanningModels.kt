package com.hunter.steady.domain

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Port of Shared/SavedMeal.swift, SavedMealRecipe.swift, FoodPlanningModels.swift,
// FoodPlanningPreferences.swift, FoodPreferences.swift.

/** Source `FoodJSON` uses `.secondsSince1970` (NOT the 2001 reference date used by BackupService). */
object EpochSecondsSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("EpochSeconds", PrimitiveKind.DOUBLE)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeDouble(value.epochSecond + value.nano / 1e9)
    override fun deserialize(decoder: Decoder): Instant {
        val s = decoder.decodeDouble(); val whole = kotlin.math.floor(s)
        return Instant.ofEpochSecond(whole.toLong(), ((s - whole) * 1e9).toLong())
    }
}

object FoodJSON {
    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true; explicitNulls = false }
    inline fun <reified T> encode(value: T): String = json.encodeToString(kotlinx.serialization.serializer<T>(), value)
    inline fun <reified T> decode(text: String?): T? = text?.let { runCatching { json.decodeFromString(kotlinx.serialization.serializer<T>(), it) }.getOrNull() }
}

/** Serializable mirror of NutritionFacts (keys identical to Swift Codable synthesis). */
@Serializable
data class NutritionFactsDTO(
    val carbsGrams: Double = 0.0, val fatGrams: Double = 0.0, val saturatedFatGrams: Double = 0.0,
    val transFatGrams: Double = 0.0, val cholesterolMg: Double = 0.0, val sodiumMg: Double = 0.0,
    val fiberGrams: Double = 0.0, val sugarGrams: Double = 0.0, val addedSugarGrams: Double = 0.0,
    val potassiumMg: Double = 0.0, val calciumMg: Double = 0.0, val ironMg: Double = 0.0,
) {
    fun toFacts() = NutritionFacts(carbsGrams, fatGrams, saturatedFatGrams, transFatGrams, cholesterolMg, sodiumMg,
        fiberGrams, sugarGrams, addedSugarGrams, potassiumMg, calciumMg, ironMg)
    companion object {
        fun of(f: NutritionFacts) = NutritionFactsDTO(f.carbsGrams, f.fatGrams, f.saturatedFatGrams, f.transFatGrams,
            f.cholesterolMg, f.sodiumMg, f.fiberGrams, f.sugarGrams, f.addedSugarGrams, f.potassiumMg, f.calciumMg, f.ironMg)
    }
}

object NutritionFactsSerializer : KSerializer<NutritionFacts> {
    override val descriptor = NutritionFactsDTO.serializer().descriptor
    override fun serialize(encoder: Encoder, value: NutritionFacts) = encoder.encodeSerializableValue(NutritionFactsDTO.serializer(), NutritionFactsDTO.of(value))
    override fun deserialize(decoder: Decoder) = decoder.decodeSerializableValue(NutritionFactsDTO.serializer()).toFacts()
}

@Serializable
enum class FoodBaseUnit(val dimension: String) {
    @SerialName("grams") GRAMS("mass"), @SerialName("milliliters") MILLILITERS("volume"), @SerialName("count") COUNT("count");
    val raw get() = name.lowercase()
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

@Serializable
enum class GroceryCategory(val label: String) {
    @SerialName("produce") PRODUCE("Produce"), @SerialName("protein") PROTEIN("Meat & Protein"),
    @SerialName("dairy") DAIRY("Dairy & Eggs"), @SerialName("grains") GRAINS("Grains & Bread"),
    @SerialName("canned") CANNED("Canned & Jarred"), @SerialName("frozen") FROZEN("Frozen"),
    @SerialName("spices") SPICES("Oils & Spices"), @SerialName("other") OTHER("Other");
    val raw get() = name.lowercase()
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: OTHER }
}

@Serializable
enum class ServeStyle(val label: String) {
    @SerialName("cold") COLD("Eat cold"), @SerialName("reheat") REHEAT("Reheat"), @SerialName("either") EITHER("Hot or cold");
    val raw get() = name.lowercase()
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: EITHER }
}

@Serializable
data class RecipeIngredient(
    val id: String = newId(),
    val name: String,
    val quantity: Double? = null,
    val unit: FoodBaseUnit = FoodBaseUnit.COUNT,
    val category: GroceryCategory = GroceryCategory.OTHER,
    val note: String? = null,
    val originalText: String? = null,
) { val isResolved get() = (quantity ?: 0.0) > 0 }

enum class MealSourceKind(val raw: String, val label: String) {
    COOK("cook", "Cook"), READY("ready", "Ready"), SAVED("saved", "Saved"), BUY("buy", "Buy"),
    EAT_OUT("eatOut", "Eat out"), OPEN("open", "Open");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: SAVED }
}

enum class AssignmentStatus(val raw: String) {
    PLANNED("planned"), LOGGED("logged"), ATE_ELSE("ateElse"), SKIPPED("skipped");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: PLANNED }
}

enum class PortionStorage(val raw: String, val label: String) {
    FRIDGE("fridge", "In the fridge"), FREEZER("freezer", "Frozen"), THAWING("thawing", "Thawing in the fridge"), PACKED("packed", "Packed");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

@Serializable
data class BatchEvent(
    val id: String = newId(),
    val kind: Kind,
    @Serializable(with = EpochSecondsSerializer::class) val date: Instant,
    val portions: Double,
    val note: String? = null,
    val operationID: String? = null,
) {
    @Serializable
    enum class Kind {
        @SerialName("cooked") COOKED, @SerialName("froze") FROZE, @SerialName("thawed") THAWED, @SerialName("packed") PACKED,
        @SerialName("eaten") EATEN, @SerialName("givenAway") GIVEN_AWAY, @SerialName("discarded") DISCARDED,
        @SerialName("adjusted") ADJUSTED, @SerialName("returned") RETURNED
    }
}

@Serializable
data class ServingNutrition(
    val calories: Int,
    val protein: Int,
    @Serializable(with = NutritionFactsSerializer::class) val facts: NutritionFacts,
    val partial: Boolean,
) {
    fun scaled(f: Double) = ServingNutrition((calories * f).roundToIntSwift(), (protein * f).roundToIntSwift(), facts.scaled(f), partial)
    companion object { val ZERO = ServingNutrition(0, 0, NutritionFacts(), true) }
}

// MARK: SavedMeal

class SavedMealItem(
    var id: String = newId(),
    var name: String,
    var orderIndex: Int = 0,
    var calories: Int,
    var proteinGrams: Int,
    var grams: Double? = null,
    var source: String = "custom",
    var density: String? = null,
    var facts: NutritionFacts = NutritionFacts(),
) {
    fun makeLog(factor: Double = 1.0, meal: Meal? = null, now: Instant): FoodLog = FoodLog(
        name = name, calories = (calories * factor).roundToIntSwift(), proteinGrams = (proteinGrams * factor).roundToIntSwift(),
        grams = grams?.let { it * factor }, source = source, density = density, meal = meal, createdAt = now, facts = facts.scaled(factor))

    companion object {
        fun of(food: FoodLog, orderIndex: Int) = SavedMealItem(name = food.name, orderIndex = orderIndex, calories = food.calories,
            proteinGrams = food.proteinGrams, grams = food.grams, source = food.source, density = food.density, facts = food.facts.copy())
    }
}

enum class RecipeOrigin(val raw: String) {
    IMPORTED("imported"), AI("ai"), ADAPTED("adapted"), MANUAL("manual"), EATRIGHT("eatright"), SAVED("saved");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

class SavedMeal(
    var id: String = newId(),
    var name: String,
    var createdAt: Instant,
    servings: Double = 1.0,
    var sourceURL: String? = null,
    var notes: String? = null,
    var defaultMeal: Meal? = null,
    val items: MutableList<SavedMealItem> = mutableListOf(),
    var uidRaw: String? = null,
    var inLibrary: Boolean = true,
    var summary: String? = null,
    var ingredients: List<RecipeIngredient> = emptyList(),
    var steps: List<String> = emptyList(),
    var activeMinutes: Int? = null,
    var totalMinutes: Int? = null,
    var freezes: Boolean? = null,
    var packable: Boolean? = null,
    var makeFresh: Boolean = false,
    var crockPot: Boolean = false,
    var serve: ServeStyle = ServeStyle.EITHER,
    var storageNotes: String? = null,
    var packNotes: String? = null,
    var imageURL: String? = null,
    var sourceName: String? = null,
    var origin: RecipeOrigin? = null,
    var tags: List<String> = emptyList(),
    var equipment: List<String> = emptyList(),
    var revision: Int = 1,
    var partialNutrition: Boolean = false,
) {
    var servings: Double = maxOf(0.25, servings)

    val orderedItems get() = items.sortedBy { it.orderIndex }
    val hasRecipeDetails get() = ingredients.isNotEmpty()
    val isRecipe get() = servings > 1 || !(sourceURL ?: "").isEmpty() || hasRecipeDetails
    val totalCalories get() = items.sumOf { it.calories }
    val totalProtein get() = items.sumOf { it.proteinGrams }
    val totalFacts get() = NutritionFacts().also { f -> items.forEach { f.add(it.facts) } }
    val caloriesPerServing get() = (totalCalories / maxOf(0.25, servings)).roundToIntSwift()
    val proteinPerServing get() = (totalProtein / maxOf(0.25, servings)).roundToIntSwift()
    fun factor(forServings: Double) = forServings / maxOf(0.25, servings)
    fun servings(forPercent: Double) = maxOf(0.25, servings) * forPercent / 100
    fun percent(forServings: Double): Double = if (servings <= 0) 100.0 else forServings / servings * 100
    fun correctYield(count: Double) { servings = minOf(48.0, maxOf(0.25, count)) }
    val factsPerServing get() = totalFacts.scaled(1 / maxOf(0.25, servings))

    fun makeLogs(servings: Double, meal: Meal?, now: Instant): List<FoodLog> {
        val f = factor(servings)
        return orderedItems.map { it.makeLog(f, meal, now).also { l -> l.partialNutrition = partialNutrition } }
    }

    val servingSummary: String get() {
        val each = "$caloriesPerServing cal · $proteinPerServing g protein each"
        if (servings <= 1) return "$totalCalories cal · $totalProtein g protein"
        return "Serves ${formatSwiftNumber(servings)} · $each"
    }

    fun ensureUID(): String { val u = uidRaw; if (!u.isNullOrEmpty()) return u; return newId().also { uidRaw = it } }

    val sourceLabel: String get() = when (origin) {
        RecipeOrigin.AI -> if (!sourceName.isNullOrEmpty()) "Adapted from $sourceName" else "Created by Steady's AI"
        RecipeOrigin.ADAPTED -> "Adapted from ${sourceName ?: "a recipe"}"
        RecipeOrigin.IMPORTED, RecipeOrigin.EATRIGHT -> if (!sourceName.isNullOrEmpty()) sourceName!! else "Your recipe"
        else -> when {
            !sourceName.isNullOrEmpty() -> sourceName!!
            else -> sourceURL?.let { runCatching { URI(it).host }.getOrNull() }?.replace("www.", "") ?: "Your saved meal"
        }
    }

    val isAIOriginal get() = origin == RecipeOrigin.AI && (sourceName ?: "").isEmpty()
    val servingNutrition get() = ServingNutrition(caloriesPerServing, proteinPerServing, factsPerServing, partialNutrition)
    val activeMinutesValue get() = activeMinutes ?: 30
    val elapsedMinutes get() = maxOf(totalMinutes ?: activeMinutesValue, activeMinutesValue)
    val keepsFrozen get() = freezes ?: false
    val packsWell get() = packable ?: true
    fun noteEdited() { revision += 1 }

    fun setPerPortion(perPortion: ServingNutrition) {
        val total = perPortion.scaled(maxOf(0.25, servings))
        items.clear()
        items.add(SavedMealItem(name = name, orderIndex = 0, calories = total.calories, proteinGrams = total.protein, source = "recipe", facts = total.facts))
        partialNutrition = perPortion.partial
    }

    companion object {
        /** Per-portion → batch total exactly once. */
        fun recipe(name: String, servings: Int, perPortion: ServingNutrition, ingredients: List<RecipeIngredient>,
                   steps: List<String>, now: Instant): SavedMeal {
            val yield = maxOf(1, servings).toDouble()
            val meal = SavedMeal(name = name, createdAt = now, servings = yield)
            meal.ensureUID(); meal.ingredients = ingredients; meal.steps = steps; meal.partialNutrition = perPortion.partial
            val total = perPortion.scaled(yield)
            meal.items.add(SavedMealItem(name = name, orderIndex = 0, calories = total.calories, proteinGrams = total.protein, source = "recipe", facts = total.facts))
            return meal
        }
    }
}

fun nutritionMacros(carbs: Double, fat: Double, fiber: Double) = NutritionFacts(carbsGrams = carbs, fatGrams = fat, fiberGrams = fiber)

// MARK: Assignment / prep / batch / groceries / window

class MealAssignment(
    var uid: String = newId(),
    var date: LocalDate,
    var meal: Meal,
    var occurrenceKey: String,
    var label: String,
    var windowID: String? = null,
    var source: MealSourceKind,
    var recipeUID: String? = null,
    var recipeRevision: Int = 0,
    var title: String,
    var restaurant: String? = null,
    var orderNote: String? = null,
    var sourceURL: String? = null,
    var imageURL: String? = null,
    var servings: Double = 1.0,
    var householdPortions: Double = 0.0,
    var perServing: ServingNutrition,
    var targetCalories: Int = 0,
    var targetProtein: Int = 0,
    var pinned: Boolean = false,
    var batchID: String? = null,
    var storage: PortionStorage? = null,
    var packedAt: Instant? = null,
    var status: AssignmentStatus = AssignmentStatus.PLANNED,
    var loggedAt: Instant? = null,
    var operationID: String? = null,
    var createdAt: Instant,
    var notes: String? = null,
) {
    val portionNutrition get() = perServing.scaled(servings)
    val productionPortions get() = servings + householdPortions
    val isOpen get() = status == AssignmentStatus.PLANNED
}

class PrepSession(
    var uid: String = newId(),
    var windowID: String? = null,
    var plannedDate: LocalDate,
    var recipeUID: String,
    var title: String,
    var portions: Double,
    var assignmentIDs: MutableList<String> = mutableListOf(),
    var completedAt: Instant? = null,
    var batchID: String? = null,
    var stepsDone: MutableList<Int> = mutableListOf(),
    var cancelledAt: Instant? = null,
    var createdAt: Instant,
) { val isOpen get() = completedAt == null && cancelledAt == null }

class PreparedBatch(
    var uid: String = newId(),
    var recipeUID: String?,
    var sessionID: String?,
    var title: String,
    var imageURL: String? = null,
    var preparedAt: Instant,
    var portionsMade: Double,
    var fridgePortions: Double,
    var freezerPortions: Double,
    var freezes: Boolean = false,
    var perServing: ServingNutrition,
    val events: MutableList<BatchEvent> = mutableListOf(),
    var finishedAt: Instant? = null,
) {
    val remaining get() = maxOf(0.0, fridgePortions) + maxOf(0.0, freezerPortions)
    val isEmpty get() = remaining < 0.01
    fun daysOld(now: Instant, zone: ZoneId) = LocalDate.ofInstant(preparedAt, zone).daysTo(LocalDate.ofInstant(now, zone))
    fun record(e: BatchEvent) { events.add(e) }

    companion object {
        fun create(title: String, recipeUID: String?, sessionID: String?, preparedAt: Instant, portions: Double,
                   freezerPortions: Double, freezes: Boolean, nutrition: ServingNutrition, imageURL: String?): PreparedBatch {
            val frozen = minOf(portions, maxOf(0.0, freezerPortions))
            return PreparedBatch(recipeUID = recipeUID, sessionID = sessionID, title = title, imageURL = imageURL, preparedAt = preparedAt,
                portionsMade = portions, fridgePortions = maxOf(0.0, portions - frozen), freezerPortions = frozen, freezes = freezes,
                perServing = nutrition, events = mutableListOf(BatchEvent(kind = BatchEvent.Kind.COOKED, date = preparedAt, portions = portions)))
        }
    }
}

class GroceryPurchase(
    var uid: String = newId(),
    var key: String,
    var name: String,
    var quantity: Double,
    var unit: FoodBaseUnit,
    /** "bought" | "used" (cooking consumed it) — history, not a checkbox. */
    var kind: String = "bought",
    var store: String? = null,
    var price: Double? = null,
    var date: Instant,
    var operationID: String? = null,
) { val isUse get() = kind == "used" }

class GroceryExtra(
    var uid: String = newId(),
    var name: String,
    var quantity: Double = 1.0,
    var unit: FoodBaseUnit = FoodBaseUnit.COUNT,
    var category: GroceryCategory = GroceryCategory.OTHER,
    var createdAt: Instant,
    var boughtAt: Instant? = null,
)

@Serializable
data class RecipeIdea(
    val id: String = newId(),
    val title: String,
    val why: String = "",
    val calories: Int? = null,
    val protein: Int? = null,
    val minutes: Int? = null,
    val sourceName: String? = null,
    val sourceURL: String? = null,
    val imageURL: String? = null,
    val ingredients: List<String>? = null,
    val crockPot: Boolean? = null,
    val tags: List<String>? = null,
    val list: String? = null,
    val recipeUID: String? = null,
)

class MealPlanWindow(
    var uid: String = newId(),
    var startDate: LocalDate,
    var endDate: LocalDate,
    var status: String = "active",
    var revision: Int = 1,
    var meals: List<Meal> = emptyList(),
    var cookTimes: Map<String, Int> = emptyMap(),
    var note: String = "",
    var warnings: List<String> = emptyList(),
    var alternatives: Map<String, List<RecipeIdea>> = emptyMap(),
    var createdAt: Instant,
    var reviewed: Boolean = false,
    var prepDate: LocalDate? = null,
    var householdPortions: Double = 0.0,
) { fun contains(date: LocalDate) = date >= startDate && date <= endDate }

// MARK: Preferences

@Serializable
enum class FoodUnitSystem(val label: String) { @SerialName("us") US("US"), @SerialName("metric") METRIC("Metric") }

@Serializable
data class StoreInfo(val name: String, val address: String = "", val latitude: Double? = null, val longitude: Double? = null) {
    val id get() = name.lowercase() + "|" + address
}

@Serializable
data class PantryEntry(
    val quantity: Double? = null,
    val unitRaw: String? = null,
    @Serializable(with = EpochSecondsSerializer::class) val updatedAt: Instant = Instant.EPOCH,
) { val unit get() = FoodBaseUnit.from(unitRaw) }

@Serializable
data class PriceQuote(
    val amount: Double,
    val currency: String,
    val `package`: String? = null,
    val basis: Basis,
    @Serializable(with = EpochSecondsSerializer::class) val observedAt: Instant,
    val coversQuantity: Double? = null,
) {
    @Serializable enum class Basis { @SerialName("estimate") ESTIMATE, @SerialName("searched") SEARCHED, @SerialName("actual") ACTUAL }
}

@Serializable
enum class Verdict(val label: String) {
    @SerialName("loved") LOVED("Loved it"), @SerialName("fine") FINE("It was fine"), @SerialName("notAgain") NOT_AGAIN("Not again")
}

@Serializable
data class RecipeRating(
    val id: String = newId(),
    val recipeUID: String? = null,
    val recipeName: String,
    val verdict: Verdict,
    val reasons: List<String> = emptyList(),
    val note: String? = null,
    val ingredients: List<String> = emptyList(),
    @Serializable(with = EpochSecondsSerializer::class) val date: Instant = Instant.EPOCH,
) { companion object { val REASON_OPTIONS = listOf("Too much work", "Not tasty", "Too expensive", "Bad for work", "Didn't keep well", "Not filling") } }

const val COOK_SPLIT_MAX_TIMES = 7

@Serializable
data class FoodPlanningPreferences(
    val cookTimes: Map<String, Int> = emptyMap(),
    val workDays: Set<Int> = setOf(2, 3, 4, 5, 6),
    val lunchOnWorkDaysOnly: Boolean = false,
    val workHasMicrowave: Boolean = true,
    val workHasFridge: Boolean = true,
    val householdPortions: Double = 0.0,
    val maxPrepMinutes: Int = 90,
    val wantsCrockPot: Boolean = true,
    val allergies: List<String> = emptyList(),
    val diets: Set<String> = emptySet(),
    val cuisines: String = "",
    val remindersOn: Boolean = true,
    val reminderHour: Int = 19,
    val reminderMinute: Int = 30,
    val maxStops: Int = 2,
    val extraStopMinSavings: Double = 15.0,
    val weeklyBudget: Double? = null,
    val primaryStore: String? = null,
    val stores: List<StoreInfo> = emptyList(),
    val aisles: Map<String, Map<String, String>> = emptyMap(),
    val staples: Set<String> = emptySet(),
    val pantry: Map<String, PantryEntry> = emptyMap(),
    val prices: Map<String, Map<String, PriceQuote>> = emptyMap(),
    /** As iOS has it. Here, [UnitSettings.food] decides. */
    val unitSystem: FoodUnitSystem = FoodUnitSystem.US,
    val ratings: List<RecipeRating> = emptyList(),
    val rejectedIdeas: List<String> = emptyList(),
) {
    fun timesToCook(meal: Meal): Int = cookTimes[meal.raw] ?: when (meal) { Meal.LUNCH, Meal.DINNER -> 1; else -> 0 }
    fun withTimesToCook(times: Int, meal: Meal) = copy(cookTimes = cookTimes + (meal.raw to maxOf(0, minOf(times, COOK_SPLIT_MAX_TIMES))))
    fun isWorkDay(date: LocalDate) = date.swiftWeekday in workDays
    companion object {
        val DIET_OPTIONS = listOf("Vegetarian", "Vegan", "Pescatarian", "Gluten-free", "Dairy-free", "Low-carb", "Halal", "Kosher")
    }
}

var Plan.foodPlanning: FoodPlanningPreferences
    get() = FoodJSON.decode<FoodPlanningPreferences>(foodPlanningData) ?: FoodPlanningPreferences()
    set(v) { foodPlanningData = FoodJSON.encode(v) }

fun Plan.updateFoodPlanning(change: (FoodPlanningPreferences) -> FoodPlanningPreferences) { foodPlanning = change(foodPlanning) }

val Plan.hardFoodExclusions: List<String> get() = FoodPreferences.clean(dislikedFoods + foodPlanning.allergies)

/** Port of Shared/FoodPreferences.swift. */
class FoodPreferences(stores: List<String> = emptyList(), dislikes: List<String> = emptyList()) {
    val stores = clean(stores)
    val dislikes = clean(dislikes)
    val isEmpty get() = stores.isEmpty() && dislikes.isEmpty()

    val promptSection: String get() {
        val lines = mutableListOf<String>()
        if (stores.isNotEmpty()) lines.add("Every ingredient must be something they can buy at one of these stores: ${stores.joinToString(", ")}. Prefer items these stores are actually known for, and name the store when it's relevant. Do not suggest anything requiring a specialty shop they didn't list.")
        if (dislikes.isNotEmpty()) lines.add("Hard exclusions — never suggest these, and never suggest a dish that contains them, including as a minor ingredient or garnish: ${dislikes.joinToString(", ")}. This is not a preference to weigh against other factors; a suggestion containing any of these is wrong and must be replaced.")
        return if (lines.isEmpty()) "" else "\n" + lines.joinToString("\n")
    }
    val exclusionsSection get() = FoodPreferences(emptyList(), dislikes).promptSection
    val summary: String get() {
        val parts = mutableListOf<String>()
        if (stores.isNotEmpty()) parts.add("${stores.size} store${if (stores.size == 1) "" else "s"}")
        if (dislikes.isNotEmpty()) parts.add("${dislikes.size} food${if (dislikes.size == 1) "" else "s"} excluded")
        return if (parts.isEmpty()) "Not set" else parts.joinToString(" · ")
    }
    /** Local guard — a suggestion that slips past the prompt never reaches the screen. */
    fun excludes(text: String): Boolean { val h = text.lowercase(); return dislikes.any { h.contains(it.lowercase()) } }

    companion object {
        fun of(plan: Plan) = FoodPreferences(plan.preferredStores, plan.hardFoodExclusions)
        fun clean(values: List<String>): List<String> {
            val seen = mutableSetOf<String>()
            return values.map { it.trim() }.filter { it.isNotEmpty() }.filter { seen.add(it.lowercase()) }
        }
        val COMMON_STORES = listOf("Aldi", "Costco", "Trader Joe's", "Walmart", "Target", "Kroger", "Publix", "Safeway", "H-E-B",
            "Wegmans", "Whole Foods", "Sprouts", "Meijer", "Winco", "Food Lion", "Giant", "Albertsons", "Sam's Club", "Local farmers market")
        val COMMON_DISLIKES = listOf("Fish", "Shellfish", "Mushrooms", "Cilantro", "Olives", "Eggs", "Dairy", "Pork", "Red meat", "Tofu",
            "Beans", "Spicy food", "Blue cheese", "Liver", "Cottage cheese", "Gluten")
    }
}

// MARK: Shopping snapshot (Shared/ShoppingSnapshot.swift, platform-neutral part)

@Serializable
data class ShoppingItem(val key: String, val name: String, val amount: String, val store: String)

@Serializable
data class ShoppingSnapshot(val revision: Int = 0, val items: List<ShoppingItem> = emptyList(), val checked: List<String> = emptyList()) {
    val remaining get() = items.filter { it.key !in checked }
    val currentStore get() = remaining.firstOrNull()?.store
    val isDone get() = items.isNotEmpty() && remaining.isEmpty()
    fun next(limit: Int): List<ShoppingItem> { val s = currentStore ?: return emptyList(); return remaining.filter { it.store == s }.take(limit) }
}

@Serializable
data class ShoppingCommand(
    val id: String = newId(),
    val action: Action,
    val key: String? = null,
    val revision: Int,
    @Serializable(with = EpochSecondsSerializer::class) val date: Instant = Instant.EPOCH,
) { @Serializable enum class Action { @SerialName("check") CHECK, @SerialName("undo") UNDO } }
