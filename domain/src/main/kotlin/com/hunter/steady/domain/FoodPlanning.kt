package com.hunter.steady.domain

import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil

// Port of 75/Services/FoodPlanning: FoodPlanningStore.swift, GroceryPlanner.swift, PrepPlanner.swift, CookSplit.swift.
// Planning, purchasing, cooking and eating stay separate records; only `log` writes FoodLogs, once per operation id.

data class GroceryDemand(val key: String, val name: String, val category: GroceryCategory, val quantity: Double?, val unit: FoodBaseUnit, val usedIn: String,
    /** What the grams take up, when it can be measured in cups. See [Kitchen.mlPerGram]. */ val mlPerGram: Double? = null)

data class GroceryLine(
    val key: String, val name: String, val category: GroceryCategory, val needed: Map<FoodBaseUnit, Double>, val pantry: Map<FoodBaseUnit, Double>,
    val purchased: Map<FoodBaseUnit, Double>, val toBuy: Map<FoodBaseUnit, Double>, val surplus: Map<FoodBaseUnit, Double>, val haveAll: Boolean,
    val isStaple: Boolean, val unresolved: Int, val usedIn: List<String>, val extraID: String?, val mlPerGram: Double? = null,
) {
    val isExtra get() = extraID != null
    val isCovered get() = haveAll || (toBuy.values.all { it < 0.0001 } && unresolved == 0)
    val hasPurchases get() = purchased.values.any { it > 0.0001 }
    val hasSurplus get() = surplus.values.any { it > 0.0001 }
    fun text(amounts: Map<FoodBaseUnit, Double>, system: FoodUnitSystem) = listOf(FoodBaseUnit.COUNT, FoodBaseUnit.GRAMS, FoodBaseUnit.MILLILITERS)
        .mapNotNull { u -> amounts[u]?.takeIf { it > 0.0001 }?.let { QuantityFormatter.string(it, u, system, mlPerGram) } }.joinToString(" + ")
    fun toBuyText(system: FoodUnitSystem): String {
        val main = text(toBuy, system)
        if (unresolved > 0) { val c = if (unresolved == 1) "1 amount to check" else "$unresolved amounts to check"; return if (main.isEmpty()) c else "$main + $c" }
        return main
    }
}

object GroceryPlanner {
    private class Partial(var name: String, var category: GroceryCategory) {
        val needed = mutableMapOf<FoodBaseUnit, Double>(); var unresolved = 0; val usedIn = mutableListOf<String>(); var extraID: String? = null; var mlPerGram: Double? = null
    }

    fun lines(demand: List<GroceryDemand>, extras: List<GroceryExtra>, pantry: Map<String, PantryEntry>, staples: Set<String>, purchases: List<GroceryPurchase>): List<GroceryLine> {
        val merged = mutableMapOf<String, Partial>(); val order = mutableListOf<String>()
        for (item in demand) {
            val key = item.key.ifEmpty { normalize(item.name) }
            if (key.isEmpty()) continue
            if (merged[key] == null) order.add(key)
            val p = merged.getOrPut(key) { Partial(item.name, item.category) }
            val q = item.quantity
            if (q != null && q > 0 && q.isFinite()) p.needed[item.unit] = (p.needed[item.unit] ?: 0.0) + q else p.unresolved += 1
            if (p.mlPerGram == null) p.mlPerGram = item.mlPerGram
            if (item.usedIn !in p.usedIn) p.usedIn.add(item.usedIn)
        }
        for (e in extras.filter { it.boughtAt == null }) {
            val key = "extra:" + e.uid; order.add(key)
            merged[key] = Partial(e.name, e.category).also { it.needed[e.unit] = maxOf(0.0, e.quantity); it.extraID = e.uid }
        }
        val ledger = mutableMapOf<String, MutableMap<FoodBaseUnit, Double>>()
        for (pu in purchases) { val m = ledger.getOrPut(pu.key) { mutableMapOf() }; m[pu.unit] = (m[pu.unit] ?: 0.0) + (if (pu.isUse) -1.0 else 1.0) * pu.quantity }
        val names = purchases.filter { !it.isUse }.associate { it.key to it.name }
        for ((key, amounts) in ledger) if (merged[key] == null && amounts.values.any { it > 0.0001 }) { order.add(key); merged[key] = Partial(names[key] ?: key, GroceryCategory.OTHER) }

        return order.mapNotNull { key ->
            val p = merged[key] ?: return@mapNotNull null
            val entry = pantry[key]; val isStaple = key in staples
            val haveAll = isStaple || (entry != null && entry.quantity == null)
            val pantryAmounts = mutableMapOf<FoodBaseUnit, Double>()
            if (entry?.quantity != null && entry.unit != null) pantryAmounts[entry.unit!!] = maxOf(0.0, entry.quantity)
            val bought = (ledger[key] ?: emptyMap()).mapValues { maxOf(0.0, it.value) }
            val toBuy = mutableMapOf<FoodBaseUnit, Double>(); val surplus = mutableMapOf<FoodBaseUnit, Double>()
            for (u in FoodBaseUnit.entries) {
                val need = p.needed[u] ?: 0.0
                val covered = (pantryAmounts[u] ?: 0.0) + (bought[u] ?: 0.0)
                var rest = if (haveAll) 0.0 else maxOf(0.0, need - covered)
                if (u == FoodBaseUnit.COUNT && rest > 0) rest = ceil(rest)
                if (rest > 0.0001) toBuy[u] = rest
                val extra = (bought[u] ?: 0.0) - maxOf(0.0, need - (pantryAmounts[u] ?: 0.0))
                if (extra > 0.0001) surplus[u] = extra
            }
            GroceryLine(key, p.name.take(1).uppercase() + p.name.drop(1), p.category, p.needed.toMap(), pantryAmounts, bought, toBuy, surplus, haveAll,
                isStaple, if (haveAll) 0 else p.unresolved, p.usedIn.toList(), p.extraID, p.mlPerGram)
        }.sortedWith(compareBy({ it.category.label }, { it.name }))
    }

    private val prepWords = setOf("diced", "chopped", "minced", "sliced", "grated", "shredded", "fresh", "large", "small", "medium", "boneless",
        "skinless", "finely", "roughly", "thinly", "peeled", "trimmed")
    private val synonyms = mapOf("green onion" to "scallion", "spring onion" to "scallion", "garbanzo bean" to "chickpea", "cilantro leave" to "cilantro",
        "coriander leave" to "cilantro", "courgette" to "zucchini", "aubergine" to "eggplant", "capsicum" to "bell pepper")

    fun normalize(name: String): String {
        var head = name.split(",", limit = 2).firstOrNull() ?: name
        head = head.replace(Regex("\\([^)]*\\)"), " ")
        val words = head.lowercase().replace(Regex("[^a-z0-9\\s\\-']"), " ").split(Regex("\\s+")).filter { it.isNotEmpty() && it !in prepWords }.toMutableList()
        val last = words.removeLastOrNull() ?: return ""
        words.add(singular(last))
        val joined = words.joinToString(" ")
        return synonyms[joined] ?: joined
    }

    private fun singular(w: String): String {
        if (w.length <= 3 || !w.endsWith("s") || w.endsWith("ss") || w.endsWith("us")) return w
        if (w.endsWith("ies")) return w.dropLast(3) + "y"
        if (w.endsWith("oes") || w.endsWith("ches") || w.endsWith("shes")) return w.dropLast(2)
        return w.dropLast(1)
    }

    fun shareText(trip: TripPlan, system: FoodUnitSystem): String {
        val blocks = mutableListOf<String>()
        for (s in trip.stops) { val rows = s.items.map { "- ${it.line.name} (${it.line.toBuyText(system)})" }; if (rows.isNotEmpty()) blocks.add((listOf(s.store) + rows).joinToString("\n")) }
        if (trip.unassigned.isNotEmpty()) blocks.add(((if (trip.stops.isEmpty()) emptyList() else listOf("Anywhere")) + trip.unassigned.map { "- ${it.name} (${it.toBuyText(system)})" }).joinToString("\n"))
        return blocks.joinToString("\n\n")
    }
}

object QuantityFormatter {
    /** [mlPerGram] lets a weight be said in cups, for someone who cooks with them. */
    fun string(q: Double, unit: FoodBaseUnit, system: FoodUnitSystem, mlPerGram: Double? = null): String = when (unit) {
        FoodBaseUnit.COUNT -> fraction(q)
        FoodBaseUnit.GRAMS -> if (system == FoodUnitSystem.METRIC) (if (q >= 1000) "${trim(q / 1000)} kg" else "${q.roundToIntSwift()} g") else if (mlPerGram != null) string(q * mlPerGram, FoodBaseUnit.MILLILITERS, system) else { val oz = q / 28.3495; if (oz >= 16) "${trim(oz / 16)} lb" else "${fraction(oz, 0.25)} oz" }
        FoodBaseUnit.MILLILITERS -> if (system == FoodUnitSystem.METRIC) (if (q >= 1000) "${trim(q / 1000)} L" else "${q.roundToIntSwift()} ml") else when {
            q < 0.45 -> "a pinch"; q < 0.92 -> "⅛ tsp"
            // Just under a tablespoon, so that one isn't shown as 3 tsp.
            q < 14.7 -> "${fraction(q / 4.92892, 0.25)} tsp"; q < 59 -> "${fraction(q / 14.7868, 0.5)} tbsp"
            // Nobody measures flour in quarts, so not until there's a lot.
            q >= 1890 -> "${trim(q / 946.353)} qt"
            else -> { val c = fraction(q / 236.588, 0.25); "$c ${if (c == "1" || c[0] !in '0'..'9') "cup" else "cups"}" }
        }
    }
    private fun trim(v: Double): String { val t = "%.1f".format(java.util.Locale.US, v); return if (t.endsWith(".0")) t.dropLast(2) else t }
    fun fraction(value: Double, minimum: Double = 0.0): String {
        val v = maxOf(value, minimum); var whole = v.toInt(); val rest = v - whole
        val marks = listOf(0.0 to "", 0.25 to "¼", 1.0 / 3 to "⅓", 0.5 to "½", 2.0 / 3 to "⅔", 0.75 to "¾", 1.0 to "")
        val nearest = marks.minByOrNull { abs(it.first - rest) } ?: marks[0]
        if (nearest.first == 1.0) whole += 1
        if (whole == 0) return nearest.second.ifEmpty { "0" }
        return "$whole${nearest.second}"
    }
    fun servings(v: Double): String = java.math.BigDecimal(v).setScale(2, java.math.RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString()
}

data class TripItem(val line: GroceryLine, val price: Double?, val `package`: String?, val basis: PriceQuote.Basis?)
data class TripStop(val store: String, val items: List<TripItem>) { val subtotal get() = items.mapNotNull { it.price }.sum(); val unpriced get() = items.count { it.price == null } }
data class TripPlan(val stops: List<TripStop>, val unassigned: List<GroceryLine>, val knownTotal: Double, val unpricedCount: Int, val skippedSavings: Double?, val forcedStops: List<String>) {
    val isPriceComplete get() = unpricedCount == 0 && stops.isNotEmpty()
    val itemCount get() = stops.sumOf { it.items.size } + unassigned.size
}

object TripOptimizer {
    private data class Candidate(val stores: List<String>, val missing: Int, val cost: Double)

    fun plan(lines: List<GroceryLine>, prices: Map<String, Map<String, PriceQuote>>, overrides: Map<String, String>, stores: List<String>,
             primary: String?, maxStops: Int, extraStopThreshold: Double): TripPlan {
        val needed = lines.filter { !it.isCovered }
        if (stores.isEmpty()) return TripPlan(emptyList(), needed, 0.0, needed.size, null, emptyList())
        fun quote(l: GroceryLine, s: String) = prices[l.key]?.get(s)
        fun evaluate(subset: List<String>): Candidate {
            var missing = 0; var cost = 0.0
            for (l in needed.filter { overrides[it.key] == null }) {
                val best = subset.mapNotNull { s -> quote(l, s)?.let { scaled(it, l) } }.minOrNull()
                if (best != null) cost += best else if (prices[l.key]?.isNotEmpty() == true) missing += 1
            }
            return Candidate(subset, missing, cost)
        }
        fun better(a: Candidate, b: Candidate): Boolean {
            if (a.missing != b.missing) return a.missing < b.missing
            val sa = a.cost + (a.stores.size - 1) * extraStopThreshold; val sb = b.cost + (b.stores.size - 1) * extraStopThreshold
            if (abs(sa - sb) > 0.001) return sa < sb
            if (a.stores.size != b.stores.size) return a.stores.size < b.stores.size
            return a.stores.contains(primary ?: "") && !b.stores.contains(primary ?: "")
        }
        val limit = maxOf(1, minOf(maxStops, stores.size))
        val hasAnyPrice = needed.any { prices[it.key]?.isNotEmpty() == true }
        val best = if (hasAnyPrice) { val c = combinations(stores, limit).map(::evaluate); c.drop(1).fold(c[0]) { acc, x -> if (better(x, acc)) x else acc } }
            else Candidate(listOf(primary?.takeIf { it in stores } ?: stores[0]), 0, 0.0)
        val home = if (best.stores.contains(primary ?: "")) primary!! else best.stores[0]
        val buckets = linkedMapOf<String, MutableList<TripItem>>(); val unassigned = mutableListOf<GroceryLine>(); val forced = mutableListOf<String>()
        var total = 0.0; var unpriced = 0
        for (l in needed) {
            val pinned = overrides[l.key]
            val target: String? = if (pinned != null && pinned in stores) { if (pinned !in best.stores && pinned !in forced) forced.add(pinned); pinned }
            else {
                val quotes = best.stores.mapNotNull { s -> quote(l, s)?.let { s to scaled(it, l) } }
                quotes.minByOrNull { it.second }?.first ?: if (prices[l.key]?.isNotEmpty() != true) home else null
            }
            if (target == null) { unassigned.add(l); continue }
            val q = quote(l, target); val price = q?.let { scaled(it, l) }
            if (price != null) total += price else unpriced += 1
            buckets.getOrPut(target) { mutableListOf() }.add(TripItem(l, price, q?.`package`, q?.basis))
        }
        unpriced += unassigned.size
        val stops = (best.stores + forced).mapNotNull { s -> buckets[s]?.let { TripStop(s, it) } }
            .sortedWith { a, b -> when { a.store == home -> -1; b.store == home -> 1; else -> b.items.size - a.items.size } }
        var skipped: Double? = null
        if (hasAnyPrice && best.stores.size < stores.size) {
            val cheapest = combinations(stores, best.stores.size + 1).filter { it.size == best.stores.size + 1 }.map(::evaluate).filter { it.missing <= best.missing }.minOfOrNull { it.cost }
            if (cheapest != null && best.cost - cheapest >= 1) skipped = best.cost - cheapest
        }
        return TripPlan(stops, unassigned, total, unpriced, skipped, forced)
    }

    fun scaled(q: PriceQuote, l: GroceryLine): Double {
        val covers = q.coversQuantity ?: return q.amount
        if (covers <= 0) return q.amount
        val now = l.toBuy.values.sum(); if (now <= 0) return 0.0
        return maxOf(q.amount * now / covers, q.amount * 0.5)
    }

    private fun combinations(stores: List<String>, size: Int): List<List<String>> {
        val out = mutableListOf<List<String>>()
        fun walk(start: Int, cur: List<String>) { if (cur.isNotEmpty()) out.add(cur); if (cur.size >= size) return; for (i in start until stores.size) walk(i + 1, cur + stores[i]) }
        walk(0, emptyList()); return out
    }
}

// MARK: Prep planner

data class PlannedPortion(val assignmentID: String, val date: LocalDate, val meal: Meal, val recipeUID: String, val production: Double)
data class RecipeFacts(val uid: String, val title: String, val freezes: Boolean, val makeFresh: Boolean, val activeMinutes: Int, val elapsedMinutes: Int, val crockPot: Boolean)
data class SessionProposal(val date: LocalDate, val recipeUID: String, val title: String, val portions: Double, val assignmentIDs: List<String>, val freezerPortions: Double, val keepingConflicts: List<String>)

object PrepPlanner {
    const val MAX_FRIDGE_DAYS = 3
    fun proposals(portions: List<PlannedPortion>, recipes: Map<String, RecipeFacts>, firstCookDate: LocalDate?, today: LocalDate): List<SessionProposal> {
        val result = mutableListOf<SessionProposal>()
        for ((uid, group) in portions.groupBy { it.recipeUID }) {
            val recipe = recipes[uid] ?: continue
            if (recipe.makeFresh) continue
            val current = mutableListOf<PlannedPortion>(); var cookDate: LocalDate? = null
            fun close() {
                val date = cookDate ?: return; if (current.isEmpty()) return
                val late = current.filter { date.daysTo(it.date) > MAX_FRIDGE_DAYS }
                result.add(SessionProposal(date, uid, recipe.title, current.sumOf { it.production }, current.map { it.assignmentID },
                    if (recipe.freezes) late.sumOf { it.production } else 0.0, if (recipe.freezes) emptyList() else late.map { it.assignmentID }))
                current.clear(); cookDate = null
            }
            for (p in group.sortedBy { it.date }) {
                val day = p.date
                cookDate?.let { if (!recipe.freezes && it.daysTo(day) > MAX_FRIDGE_DAYS) close() }
                if (cookDate == null) {
                    val evening = p.meal == Meal.DINNER || p.meal == Meal.DESSERT || p.meal == Meal.AFTERNOON_SNACK
                    var date = if (evening) day else day.minusDays(1)
                    if (result.none { it.recipeUID == uid } && firstCookDate != null) date = minOf(firstCookDate, day)
                    cookDate = minOf(maxOf(date, today), day)
                }
                current.add(p)
            }
            close()
        }
        return result.sortedWith(compareBy({ it.date }, { it.title }))
    }
    fun storage(eatOn: LocalDate, cookedAt: LocalDate, freezes: Boolean) =
        if (!freezes) PortionStorage.FRIDGE else if (cookedAt.daysTo(eatOn) > MAX_FRIDGE_DAYS) PortionStorage.FREEZER else PortionStorage.FRIDGE
}

object CookSplit {
    const val MAX_TIMES = COOK_SPLIT_MAX_TIMES
    fun blocks(times: Int, dates: List<LocalDate>): List<List<LocalDate>> {
        val d = dates.sorted(); if (d.isEmpty()) return emptyList()
        val count = maxOf(1, minOf(times, MAX_TIMES, d.size)); val base = d.size / count; val extra = d.size % count
        val out = mutableListOf<List<LocalDate>>(); var start = 0
        for (i in 0 until count) { val size = if (i < count - extra) base else base + 1; out.add(d.subList(start, start + size)); start += size }
        return out
    }
    fun cookDate(block: List<LocalDate>, isFirst: Boolean, meal: Meal, firstCookDate: LocalDate, earliest: LocalDate): LocalDate {
        val first = block.firstOrNull() ?: return earliest
        val candidate = when { isFirst -> firstCookDate; meal == Meal.DINNER || meal == Meal.DESSERT || meal == Meal.AFTERNOON_SNACK -> first; else -> first.minusDays(1) }
        return minOf(maxOf(candidate, earliest), first)
    }
    fun label(times: Int) = when (times) { 0 -> "No cooking"; 1 -> "Cook once"; 2 -> "Cook twice"; else -> "Cook $times times" }
}

// MARK: Readiness

data class Readiness(val state: State, val line: String) {
    enum class State { CHOOSE, NEED_INGREDIENTS, READY_TO_COOK, PREP_SCHEDULED, PREPARED, FROZEN, THAW_PLANNED, THAWING, PACKED, LOGGED, NEEDS_ATTENTION, EATING_OUT, OPEN, RELEASED }
    val isWarning get() = state == State.NEEDS_ATTENTION || state == State.THAW_PLANNED
}

object ReadinessExplainer {
    data class Facts(val status: AssignmentStatus, val source: MealSourceKind, val date: LocalDate, val restaurant: String?, val storage: PortionStorage?,
                     val batchAgeDays: Int?, val batchFreezes: Boolean, val session: Pair<LocalDate, Boolean>?, val ingredientsCovered: Boolean,
                     val makeFresh: Boolean, val activeMinutes: Int?, val logRemoved: Boolean)

    fun explain(f: Facts, today: LocalDate): Readiness {
        val daysAway = today.daysTo(f.date)
        when (f.status) {
            AssignmentStatus.LOGGED -> return Readiness(Readiness.State.LOGGED, if (f.logRemoved) "Logged — the log entry was since removed" else "Logged")
            AssignmentStatus.ATE_ELSE -> return Readiness(Readiness.State.RELEASED, "Ate something else")
            AssignmentStatus.SKIPPED -> return Readiness(Readiness.State.RELEASED, "Skipped")
            AssignmentStatus.PLANNED -> {}
        }
        when (f.source) {
            MealSourceKind.EAT_OUT -> return Readiness(Readiness.State.EATING_OUT, f.restaurant?.let { "Eating out · $it" } ?: "Eating out")
            MealSourceKind.OPEN -> return Readiness(Readiness.State.OPEN, "Left open")
            MealSourceKind.SAVED -> return Readiness(Readiness.State.PREPARED, "Ready to log")
            MealSourceKind.BUY -> return if (f.ingredientsCovered) Readiness(Readiness.State.PREPARED, "Bought — ready to eat") else Readiness(Readiness.State.NEED_INGREDIENTS, "On your grocery list")
            else -> {}
        }
        f.storage?.let { st ->
            if (st == PortionStorage.FRIDGE && (f.batchAgeDays ?: 0) > PrepPlanner.MAX_FRIDGE_DAYS + 1) return Readiness(Readiness.State.NEEDS_ATTENTION, "Cooked ${f.batchAgeDays} days ago — check it before eating")
            return when (st) {
                PortionStorage.FREEZER -> if (daysAway <= 1) Readiness(Readiness.State.THAW_PLANNED, if (daysAway <= 0) "Still frozen — thaw before eating" else "Frozen · move to the fridge tonight") else Readiness(Readiness.State.FROZEN, "Frozen")
                PortionStorage.THAWING -> Readiness(Readiness.State.THAWING, "Thawing in the fridge")
                PortionStorage.PACKED -> Readiness(Readiness.State.PACKED, "Packed")
                PortionStorage.FRIDGE -> Readiness(Readiness.State.PREPARED, "Ready in the fridge")
            }
        }
        if (f.makeFresh) {
            val m = f.activeMinutes?.let { " · about $it min" } ?: ""
            return if (f.ingredientsCovered) Readiness(Readiness.State.READY_TO_COOK, "Make it fresh$m") else Readiness(Readiness.State.NEED_INGREDIENTS, "Need ingredients · make it fresh")
        }
        val s = f.session
        if (s != null && !s.second) {
            val d = today.daysTo(s.first)
            if (d < 0) return Readiness(Readiness.State.NEEDS_ATTENTION, "Prep was planned ${dayWord(d, today)} — not cooked yet")
            if (!f.ingredientsCovered) return Readiness(Readiness.State.NEED_INGREDIENTS, "Need ingredients · cook ${dayWord(d, today)}")
            return if (d == 0) Readiness(Readiness.State.READY_TO_COOK, "Ready to cook today") else Readiness(Readiness.State.PREP_SCHEDULED, "Prep ${dayWord(d, today)}")
        }
        return Readiness(Readiness.State.CHOOSE, "Not cooked yet")
    }

    fun dayWord(offset: Int, today: LocalDate) = when {
        offset == 0 -> "today"; offset == 1 -> "tomorrow"; offset == -1 -> "yesterday"; offset < 0 -> "${-offset} days ago"
        else -> today.plusDays(offset.toLong()).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
    }
}

data class PrepAgendaItem(val id: String, val kind: Kind, val title: String, val detail: String, val targetID: String?) {
    enum class Kind { SHOP, COOK, THAW, PACK, ATTENTION }
}

/** A meal planned with its source. Mirrors the source `Choice`. */
data class FoodChoice(
    val source: MealSourceKind, val title: String, val nutrition: ServingNutrition, var servings: Double = 1.0, val recipe: SavedMeal? = null,
    val batch: PreparedBatch? = null, val restaurant: String? = null, val orderNote: String? = null, val sourceURL: String? = null,
    val imageURL: String? = null, val notes: String? = null,
)

/** Deterministic occurrence keys (FoodOccurrence in the source): "slot-<meal>" for schedule slots. */
object FoodOccurrence { fun key(meal: Meal) = "slot-${meal.raw}" }

/**
 * Port of FoodPlanningStore.swift. Operates on the in-memory graph inside `SteadyRepository.mutate`,
 * so every multi-record change (log + batch decrement, cook + usage ledger) commits in one transaction.
 */
class FoodPlanningStore(val g: SteadyGraph, val tc: TimeContext, val storeOverrides: Map<String, String> = emptyMap()) {
    class StoreError(message: String) : Exception(message)
    val plan get() = g.plan!!
    val prefs get() = plan.foodPlanning
    private fun now(): Instant = tc.now()
    private val today get() = tc.today()

    fun recipe(uid: String?) = if (uid.isNullOrEmpty()) null else g.savedMeals.firstOrNull { it.uidRaw == uid }
    fun allAssignments() = g.assignments.sortedBy { it.date }
    fun assignments(on: LocalDate) = g.assignments.filter { it.date == on }
    fun upcomingAssignments(days: Int = 21) = g.assignments.filter { it.date >= today && it.date < today.plusDays(days.toLong()) }.sortedBy { it.date }
    fun sessions() = g.prepSessions.sortedBy { it.plannedDate }
    fun openSessions() = sessions().filter { it.isOpen }
    fun batches(includeFinished: Boolean = false) = g.batches.sortedByDescending { it.preparedAt }.let { if (includeFinished) it else it.filter { b -> b.finishedAt == null && !b.isEmpty } }
    fun batch(uid: String?) = uid?.let { u -> g.batches.firstOrNull { it.uid == u } }
    fun purchases() = g.purchases.sortedBy { it.date }
    fun extras() = g.extras.sortedBy { it.createdAt }
    fun windows() = g.windows.sortedBy { it.startDate }
    fun window(uid: String?) = uid?.let { u -> g.windows.firstOrNull { it.uid == u } }
    fun reserved(b: PreparedBatch) = g.assignments.filter { it.batchID == b.uid && it.status == AssignmentStatus.PLANNED }.sumOf { it.servings }
    fun freePortions(b: PreparedBatch) = maxOf(0.0, b.remaining - reserved(b))
    fun logStillExists(a: MealAssignment): Boolean { val op = a.operationID ?: return false; return plan.dayLog(a.date)?.foods?.any { it.planningOpID == op } == true }

    fun choice(recipe: SavedMeal, servings: Double = 1.0) = FoodChoice(if (recipe.hasRecipeDetails) MealSourceKind.COOK else MealSourceKind.SAVED, recipe.name,
        recipe.servingNutrition, servings, recipe, sourceURL = recipe.sourceURL, imageURL = recipe.imageURL)
    fun choice(batch: PreparedBatch, servings: Double = 1.0) = FoodChoice(MealSourceKind.READY, batch.title, batch.perServing, servings, recipe(batch.recipeUID), batch, imageURL = batch.imageURL)

    fun assign(c: FoodChoice, date: LocalDate, meal: Meal, occurrenceKey: String, label: String, targetCalories: Int = 0, targetProtein: Int = 0,
               windowID: String? = null, household: Double? = null, resync: Boolean = true): MealAssignment {
        g.assignments.removeAll { it.date == date && it.occurrenceKey == occurrenceKey && it.status == AssignmentStatus.PLANNED }
        val a = MealAssignment(date = date, meal = meal, occurrenceKey = occurrenceKey, label = label, windowID = windowID, source = c.source,
            recipeUID = c.recipe?.ensureUID(), recipeRevision = c.recipe?.revision ?: 0, title = c.title, restaurant = c.restaurant, orderNote = c.orderNote,
            sourceURL = c.sourceURL ?: c.recipe?.sourceURL, imageURL = c.imageURL ?: c.recipe?.imageURL, servings = c.servings,
            householdPortions = if (c.source == MealSourceKind.COOK) (household ?: prefs.householdPortions) else 0.0, perServing = c.nutrition,
            targetCalories = targetCalories, targetProtein = targetProtein, createdAt = now(), notes = c.notes)
        c.batch?.let { a.batchID = it.uid; a.storage = if (it.fridgePortions >= c.servings) PortionStorage.FRIDGE else PortionStorage.FREEZER }
        g.assignments.add(a)
        if (resync) resyncSessions()
        return a
    }

    fun remove(a: MealAssignment) { if (a.status == AssignmentStatus.LOGGED) return; g.assignments.removeAll { it.uid == a.uid }; resyncSessions() }

    fun release(a: MealAssignment, status: AssignmentStatus, someoneElseAte: Boolean = false) {
        if (a.status != AssignmentStatus.PLANNED) return
        if (someoneElseAte) batch(a.batchID)?.let { b ->
            take(a.servings, b, a.storage)
            b.record(BatchEvent(kind = BatchEvent.Kind.GIVEN_AWAY, date = now(), portions = a.servings, note = "Someone else ate ${a.label.lowercase()}"))
            if (b.isEmpty) b.finishedAt = now()
        }
        a.status = status
        if (someoneElseAte) a.notes = "Someone else had it"
        resyncSessions()
    }

    fun reopen(a: MealAssignment) { if (a.status == AssignmentStatus.ATE_ELSE || a.status == AssignmentStatus.SKIPPED) { a.status = AssignmentStatus.PLANNED; resyncSessions() } }

    fun move(a: MealAssignment, date: LocalDate, meal: Meal, occurrenceKey: String, label: String) {
        if (a.status != AssignmentStatus.PLANNED) return
        g.assignments.removeAll { it.date == date && it.occurrenceKey == occurrenceKey && it.status == AssignmentStatus.PLANNED && it.uid != a.uid }
        a.date = date; a.meal = meal; a.occurrenceKey = occurrenceKey; a.label = label; resyncSessions()
    }

    fun setServings(s: Double, a: MealAssignment) { a.servings = minOf(6.0, maxOf(0.25, s)); resyncSessions() }
    fun togglePin(a: MealAssignment) { a.pinned = !a.pinned }

    /** Log a planned meal exactly once. Re-calling for a logged meal returns the existing op id and changes nothing. */
    fun log(a: MealAssignment, servings: Double? = null, meal: Meal? = null, atMinutes: Int? = null): String {
        if (a.status == AssignmentStatus.LOGGED) a.operationID?.let { return it }
        val portion = maxOf(0.25, servings ?: a.servings)
        val op = newId()
        val logs = makeLogs(a, portion)
        if (logs.isEmpty()) throw StoreError("There's nothing in that meal to log.")
        logs.forEach { it.planningOpID = op }
        plan.ensureDay(a.date).appendFoods(logs, meal ?: a.meal, atMinutes, tc)
        batch(a.batchID)?.let { b ->
            take(portion, b, a.storage)
            b.record(BatchEvent(kind = BatchEvent.Kind.EATEN, date = now(), portions = portion, operationID = op))
            if (a.householdPortions > 0) {
                take(a.householdPortions, b, a.storage)
                b.record(BatchEvent(kind = BatchEvent.Kind.GIVEN_AWAY, date = now(), portions = a.householdPortions, note = "Household", operationID = op))
            }
            if (b.isEmpty) b.finishedAt = now()
        }
        a.servings = portion; a.status = AssignmentStatus.LOGGED; a.loggedAt = now(); a.operationID = op
        return op
    }

    fun undoLog(a: MealAssignment) {
        if (a.status != AssignmentStatus.LOGGED) return
        val op = a.operationID ?: return
        plan.dayLog(a.date)?.let { d -> d.detachFoods(d.foods.filter { it.planningOpID == op }) }
        batch(a.batchID)?.let { b ->
            val back = b.events.filter { it.operationID == op && (it.kind == BatchEvent.Kind.EATEN || it.kind == BatchEvent.Kind.GIVEN_AWAY) }.sumOf { it.portions }
            if (back > 0) {
                if (a.storage == PortionStorage.FREEZER) b.freezerPortions += back else b.fridgePortions += back
                b.finishedAt = null; b.record(BatchEvent(kind = BatchEvent.Kind.RETURNED, date = now(), portions = back, operationID = op))
            }
        }
        a.status = AssignmentStatus.PLANNED; a.loggedAt = null; a.operationID = null
    }

    fun makeLogs(a: MealAssignment, servings: Double): List<FoodLog> {
        val r = recipe(a.recipeUID)
        if (r != null && r.revision == a.recipeRevision && r.items.isNotEmpty() && a.source != MealSourceKind.EAT_OUT)
            return r.makeLogs(servings, a.meal, now()).onEach { it.source = "plan" }
        val n = a.perServing.scaled(servings)
        if (n.calories <= 0 && n.protein <= 0) return emptyList()
        var name = a.title
        a.restaurant?.takeIf { it.isNotEmpty() && !name.contains(it) }?.let { name += " — $it" }
        return listOf(FoodLog(name = name, calories = n.calories, proteinGrams = n.protein, source = if (a.source == MealSourceKind.EAT_OUT) "ai" else "plan",
            meal = a.meal, createdAt = now(), partialNutrition = n.partial, facts = n.facts))
    }

    fun resyncSessions() {
        val open = g.prepSessions.filter { it.isOpen }
        val progress = open.associate { "${it.recipeUID}|${it.plannedDate}" to it.stepsDone }
        g.prepSessions.removeAll { it.isOpen }
        val planned = g.assignments.filter { it.status == AssignmentStatus.PLANNED && it.source == MealSourceKind.COOK && it.batchID == null && it.date >= today && it.recipeUID != null }
        val facts = planned.mapNotNull { it.recipeUID }.toSet().mapNotNull { uid -> recipe(uid)?.let { r ->
            uid to RecipeFacts(uid, r.name, r.keepsFrozen, r.makeFresh, r.activeMinutesValue, r.elapsedMinutes, r.crockPot) } }.toMap()
        for ((windowID, group) in planned.groupBy { it.windowID ?: "" }) {
            val firstCook = window(windowID.ifEmpty { null })?.prepDate
            val portions = group.map { PlannedPortion(it.uid, it.date, it.meal, it.recipeUID ?: "", it.productionPortions) }
            for (p in PrepPlanner.proposals(portions, facts, firstCook, today)) {
                g.prepSessions.add(PrepSession(windowID = windowID.ifEmpty { null }, plannedDate = p.date, recipeUID = p.recipeUID, title = p.title,
                    portions = p.portions, assignmentIDs = p.assignmentIDs.toMutableList(), stepsDone = (progress["${p.recipeUID}|${p.date}"] ?: emptyList()).toMutableList(), createdAt = now()))
                for (id in p.keepingConflicts) group.firstOrNull { it.uid == id }?.notes = "Won't keep in the fridge until then and doesn't freeze well — swap it, or cook it again closer to the day."
            }
        }
    }

    /** "Finished cooking": what was actually made, when, and where it went. */
    fun completeSession(s: PrepSession, actualPortions: Double, cookedAt: Instant? = null): PreparedBatch {
        val cooked = cookedAt ?: now(); val cookedDay = tc.dayOf(cooked)
        val r = recipe(s.recipeUID)
        val linked = g.assignments.filter { it.uid in s.assignmentIDs && it.status == AssignmentStatus.PLANNED }.sortedBy { it.date }
        val freezes = r?.keepsFrozen ?: false
        var remaining = maxOf(0.0, actualPortions); var freezer = 0.0
        val reservations = mutableListOf<Pair<MealAssignment, PortionStorage>>()
        for (a in linked) {
            val need = a.productionPortions
            if (remaining >= need - 0.001) {
                val st = PrepPlanner.storage(a.date, cookedDay, freezes)
                if (st == PortionStorage.FREEZER) freezer += need
                reservations.add(a to st); remaining -= need
            } else { a.storage = null; a.notes = "Not enough was made for this one — choose something else, or cook again." }
        }
        val b = PreparedBatch.create(s.title, s.recipeUID, s.uid, cooked, actualPortions, freezer, freezes, r?.servingNutrition ?: linked.firstOrNull()?.perServing ?: ServingNutrition.ZERO, r?.imageURL)
        g.batches.add(b)
        for ((a, st) in reservations) { a.batchID = b.uid; a.storage = st; a.source = MealSourceKind.READY }
        r?.let { recordUsage(it, s.portions, s.uid) }
        s.completedAt = cooked; s.batchID = b.uid
        return b
    }

    fun reschedule(s: PrepSession, date: LocalDate) { s.plannedDate = date }
    fun toggleStep(i: Int, s: PrepSession) { if (i in s.stepsDone) s.stepsDone.remove(i) else s.stepsDone.add(i) }
    fun cancel(s: PrepSession) { s.cancelledAt = now() }

    fun addBatch(r: SavedMeal, portions: Double, frozen: Double, cookedAt: Instant) =
        PreparedBatch.create(r.name, r.ensureUID(), null, cookedAt, portions, frozen, r.keepsFrozen, r.servingNutrition, r.imageURL).also { g.batches.add(it) }

    fun thaw(a: MealAssignment) {
        if (a.storage != PortionStorage.FREEZER) return; val b = batch(a.batchID) ?: return
        val n = minOf(a.servings, b.freezerPortions); b.freezerPortions -= n; b.fridgePortions += n
        b.record(BatchEvent(kind = BatchEvent.Kind.THAWED, date = now(), portions = n)); a.storage = PortionStorage.THAWING
    }
    fun pack(a: MealAssignment) {
        if (a.storage != PortionStorage.FRIDGE && a.storage != PortionStorage.THAWING) return
        a.storage = PortionStorage.PACKED; a.packedAt = now(); batch(a.batchID)?.record(BatchEvent(kind = BatchEvent.Kind.PACKED, date = now(), portions = a.servings))
    }
    fun freeze(portions: Double, b: PreparedBatch) { val n = minOf(portions, b.fridgePortions); if (n <= 0) return; b.fridgePortions -= n; b.freezerPortions += n; b.record(BatchEvent(kind = BatchEvent.Kind.FROZE, date = now(), portions = n)) }
    fun thaw(portions: Double, b: PreparedBatch) { val n = minOf(portions, b.freezerPortions); if (n <= 0) return; b.freezerPortions -= n; b.fridgePortions += n; b.record(BatchEvent(kind = BatchEvent.Kind.THAWED, date = now(), portions = n)) }

    fun remove(portions: Double, b: PreparedBatch, kind: BatchEvent.Kind) {
        val n = minOf(portions, b.remaining); if (n <= 0) return
        val fromFridge = minOf(n, b.fridgePortions); b.fridgePortions -= fromFridge; b.freezerPortions = maxOf(0.0, b.freezerPortions - (n - fromFridge))
        b.record(BatchEvent(kind = kind, date = now(), portions = n)); if (b.isEmpty) b.finishedAt = now()
        var available = b.remaining
        for (a in g.assignments.filter { it.batchID == b.uid && it.status == AssignmentStatus.PLANNED }.sortedBy { it.date }) {
            if (available >= a.servings - 0.001) available -= a.servings
            else { a.batchID = null; a.storage = null; a.source = if (recipe(a.recipeUID)?.hasRecipeDetails == true) MealSourceKind.COOK else MealSourceKind.SAVED
                a.notes = "The portion for this was used up — choose again or cook more." }
        }
        resyncSessions()
    }

    private fun take(portions: Double, b: PreparedBatch, storage: PortionStorage?) {
        if (storage == PortionStorage.FREEZER) { val n = minOf(portions, b.freezerPortions); b.freezerPortions -= n; b.fridgePortions = maxOf(0.0, b.fridgePortions - (portions - n)) }
        else { val n = minOf(portions, b.fridgePortions); b.fridgePortions -= n; b.freezerPortions = maxOf(0.0, b.freezerPortions - (portions - n)) }
    }

    // MARK: Groceries

    fun demand(): List<GroceryDemand> {
        val out = mutableListOf<GroceryDemand>()
        fun add(r: SavedMeal, portions: Double) { val f = portions / maxOf(0.25, r.servings)
            r.ingredients.forEach { out.add(GroceryDemand(GroceryPlanner.normalize(it.name), it.name, it.category, it.quantity?.let { q -> q * f }, it.unit, r.name, Kitchen.mlPerGram(it))) } }
        openSessions().forEach { s -> recipe(s.recipeUID)?.let { add(it, s.portions) } }
        for (a in g.assignments.filter { it.status == AssignmentStatus.PLANNED && it.date >= today && it.batchID == null }) when (a.source) {
            MealSourceKind.COOK -> recipe(a.recipeUID)?.takeIf { it.makeFresh }?.let { add(it, a.productionPortions) }
            MealSourceKind.BUY -> { val r = recipe(a.recipeUID); if (r != null && r.hasRecipeDetails) add(r, a.productionPortions)
                else out.add(GroceryDemand(GroceryPlanner.normalize(a.title), a.title, GroceryCategory.OTHER, maxOf(1.0, a.productionPortions), FoodBaseUnit.COUNT,
                    "${a.label}, ${a.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())}")) }
            else -> {}
        }
        return out
    }

    fun activePurchases(): List<GroceryPurchase> { val cutoff = now().minusSeconds(21L * 86400); return purchases().filter { it.date >= cutoff } }
    fun groceryLines() = GroceryPlanner.lines(demand(), extras(), prefs.pantry, prefs.staples, activePurchases())
    fun trip(lines: List<GroceryLine>? = null) = TripOptimizer.plan(lines ?: groceryLines(), prefs.prices, storeOverrides, plan.preferredStores,
        prefs.primaryStore ?: plan.preferredStores.firstOrNull(), prefs.maxStops, prefs.extraStopMinSavings)

    fun markBought(l: GroceryLine, store: String?, price: Double? = null, currency: String = "USD", opId: String = newId()) {
        l.extraID?.let { id -> g.extras.firstOrNull { it.uid == id }?.let { it.boughtAt = now(); return } }
        val amounts = if (l.toBuy.isEmpty()) mapOf(FoodBaseUnit.COUNT to 1.0) else l.toBuy
        amounts.forEach { (u, q) -> g.purchases.add(GroceryPurchase(key = l.key, name = l.name, quantity = q, unit = u, store = store, price = price, date = now(), operationID = opId)) }
        if (price != null && store != null) plan.updateFoodPlanning { p ->
            p.copy(prices = p.prices + (l.key to ((p.prices[l.key] ?: emptyMap()) + (store to PriceQuote(price, currency, null, PriceQuote.Basis.ACTUAL, now(), amounts.values.sum())))))
        }
    }
    fun unmarkBought(l: GroceryLine) {
        l.extraID?.let { id -> g.extras.firstOrNull { it.uid == id }?.let { it.boughtAt = null; return } }
        val mine = activePurchases().filter { it.key == l.key && !it.isUse }; val last = mine.lastOrNull() ?: return
        val ids = mine.filter { it.operationID == last.operationID }.map { it.uid }.toSet(); g.purchases.removeAll { it.uid in ids }
    }
    fun discardSurplus(l: GroceryLine) { l.surplus.forEach { (u, q) -> g.purchases.add(GroceryPurchase(key = l.key, name = l.name, quantity = q, unit = u, kind = "used", date = now())) } }
    fun setHave(l: GroceryLine, quantity: Double?, unit: FoodBaseUnit?) = plan.updateFoodPlanning { it.copy(pantry = it.pantry + (l.key to PantryEntry(quantity, unit?.raw, now()))) }
    fun clearHave(l: GroceryLine) = plan.updateFoodPlanning { it.copy(pantry = it.pantry - l.key, staples = it.staples - l.key) }
    fun setStaple(l: GroceryLine, on: Boolean) = plan.updateFoodPlanning { it.copy(staples = if (on) it.staples + l.key else it.staples - l.key) }
    fun addExtra(name: String, quantity: Double, category: GroceryCategory) { val t = name.trim(); if (t.isEmpty()) return
        g.extras.add(GroceryExtra(name = t, quantity = maxOf(1.0, quantity), category = category, createdAt = now())) }
    fun removeExtra(l: GroceryLine) { val id = l.extraID ?: return; g.extras.removeAll { it.uid == id } }

    private fun recordUsage(r: SavedMeal, portions: Double, op: String) {
        val f = portions / maxOf(0.25, r.servings)
        val ledger = mutableMapOf<String, MutableMap<FoodBaseUnit, Double>>()
        activePurchases().forEach { p -> val m = ledger.getOrPut(p.key) { mutableMapOf() }; m[p.unit] = (m[p.unit] ?: 0.0) + if (p.isUse) -p.quantity else p.quantity }
        val pantry = prefs.pantry.toMutableMap()
        for (item in r.ingredients) {
            val q = item.quantity ?: continue; val key = GroceryPlanner.normalize(item.name)
            var need = q * f
            val bought = maxOf(0.0, ledger[key]?.get(item.unit) ?: 0.0); val used = minOf(need, bought)
            if (used > 0) { g.purchases.add(GroceryPurchase(key = key, name = item.name, quantity = used, unit = item.unit, kind = "used", date = now(), operationID = op))
                ledger.getOrPut(key) { mutableMapOf() }[item.unit] = (ledger[key]?.get(item.unit) ?: 0.0) - used; need -= used }
            val e = pantry[key]
            if (need > 0 && e?.quantity != null && e.unit == item.unit) pantry[key] = e.copy(quantity = maxOf(0.0, e.quantity - need))
        }
        if (pantry != prefs.pantry) plan.updateFoodPlanning { it.copy(pantry = pantry) }
    }

    fun readiness(a: MealAssignment, lines: List<GroceryLine>? = null): Readiness {
        val r = recipe(a.recipeUID); val session = openSessions().firstOrNull { a.uid in it.assignmentIDs }; val b = batch(a.batchID)
        var covered = true
        if (r != null && a.batchID == null && (a.source == MealSourceKind.COOK || a.source == MealSourceKind.BUY)) {
            val keys = r.ingredients.map { GroceryPlanner.normalize(it.name) }.toSet()
            covered = (lines ?: groceryLines()).none { it.key in keys && !it.isCovered }
        } else if (a.source == MealSourceKind.BUY) { val k = GroceryPlanner.normalize(a.title); covered = (lines ?: groceryLines()).none { it.key == k && !it.isCovered } }
        return ReadinessExplainer.explain(ReadinessExplainer.Facts(a.status, a.source, a.date, a.restaurant, a.storage, b?.daysOld(now(), tc.zone), b?.freezes ?: false,
            session?.let { it.plannedDate to (it.completedAt != null) }, covered, r?.makeFresh ?: false, r?.activeMinutes,
            a.status == AssignmentStatus.LOGGED && !logStillExists(a)), today)
    }

    fun agenda(lines: List<GroceryLine>? = null): List<PrepAgendaItem> {
        val tomorrow = today.plusDays(1); val ls = lines ?: groceryLines(); val items = mutableListOf<PrepAgendaItem>()
        val open = openSessions(); val upcoming = g.assignments.filter { it.status == AssignmentStatus.PLANNED && it.date >= today }
        val toBuy = ls.filter { !it.isCovered }
        val soonCook = open.any { today.daysTo(it.plannedDate) <= 2 }; val soonBuy = upcoming.any { it.source == MealSourceKind.BUY && today.daysTo(it.date) <= 2 }
        if (toBuy.isNotEmpty() && (soonCook || soonBuy)) { val stores = trip(ls).stops.map { it.store }
            items.add(PrepAgendaItem("shop", PrepAgendaItem.Kind.SHOP, "Go shopping", (if (stores.isEmpty()) "" else stores.joinToString(" + ") + " · ") + "${toBuy.size} item${if (toBuy.size == 1) "" else "s"}", null)) }
        for (s in open.filter { it.plannedDate <= today }) {
            val late = s.plannedDate < today; val r = recipe(s.recipeUID); val still = upcoming.any { it.uid in s.assignmentIDs }
            if (late && !still) continue
            var detail = "${QuantityFormatter.servings(s.portions)} portions"
            if (r != null) { detail += " · about ${r.activeMinutesValue} min hands-on"; if (r.elapsedMinutes > r.activeMinutesValue + 15) detail += ", ready in ${duration(r.elapsedMinutes)}"; if (r.crockPot) detail += ". Start the slow cooker first." }
            items.add(PrepAgendaItem("cook-${s.uid}", PrepAgendaItem.Kind.COOK, if (late) "Not too late: cook ${s.title}" else "Cook ${s.title} today", detail, s.uid))
        }
        for (a in upcoming.filter { it.storage == PortionStorage.FREEZER && it.date <= tomorrow })
            items.add(PrepAgendaItem("thaw-${a.uid}", PrepAgendaItem.Kind.THAW, if (a.date <= today) "Thaw ${a.title} for ${a.label.lowercase()}" else "Tonight: move tomorrow's ${a.label.lowercase()} to the fridge", "${QuantityFormatter.servings(a.servings)} × ${a.title}", a.uid))
        val p = prefs
        for (a in upcoming.filter { it.meal == Meal.LUNCH && it.date == tomorrow && p.isWorkDay(it.date) && (it.storage == PortionStorage.FRIDGE || it.storage == PortionStorage.THAWING) }) {
            var detail = a.title
            if (!p.workHasFridge) detail += ". No fridge at work — pack an ice pack."
            recipe(a.recipeUID)?.let { r -> if (r.serve == ServeStyle.REHEAT && !p.workHasMicrowave) detail += " Needs reheating and there's no microwave at work."; r.packNotes?.takeIf { it.isNotEmpty() }?.let { detail += " $it" } }
            items.add(PrepAgendaItem("pack-${a.uid}", PrepAgendaItem.Kind.PACK, "Pack tomorrow's lunch", detail, a.uid))
        }
        for (b in batches().filter { it.fridgePortions > 0.01 && it.daysOld(now(), tc.zone) > PrepPlanner.MAX_FRIDGE_DAYS + 1 })
            items.add(PrepAgendaItem("old-${b.uid}", PrepAgendaItem.Kind.ATTENTION, "Check the ${b.title}", "Cooked ${b.daysOld(now(), tc.zone)} days ago. Leftovers are best eaten within 3–4 days, or frozen.", b.uid))
        return items
    }

    companion object { fun duration(m: Int) = if (m >= 90) "about ${(m / 60.0).roundToIntSwift()} h" else "$m min" }
}
