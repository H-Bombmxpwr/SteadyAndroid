package com.hunter.steady.domain

/**
 * The whole local journal as one aggregate — what SwiftData's context held on iOS.
 * The repository loads it from Room, a mutation edits it in memory, and the repository
 * writes back only the rows that changed, in one transaction (single mutation path,
 * spec §2: screens, widgets, notifications and imports all go through it).
 */
class SteadyGraph(
    var profile: UserProfile? = null,
    var plan: Plan? = null,
    val savedMeals: MutableList<SavedMeal> = mutableListOf(),
    val assignments: MutableList<MealAssignment> = mutableListOf(),
    val prepSessions: MutableList<PrepSession> = mutableListOf(),
    val batches: MutableList<PreparedBatch> = mutableListOf(),
    val purchases: MutableList<GroceryPurchase> = mutableListOf(),
    val extras: MutableList<GroceryExtra> = mutableListOf(),
    val windows: MutableList<MealPlanWindow> = mutableListOf(),
    /** Durable operation ids already applied (widget/notification commands, planning ops). */
    val processedOps: MutableSet<String> = mutableSetOf(),
) {
    val isOnboarded get() = profile != null && plan != null
    fun savedMeal(uid: String?) = uid?.let { u -> savedMeals.firstOrNull { it.uidRaw == u || it.id == u } }
}
