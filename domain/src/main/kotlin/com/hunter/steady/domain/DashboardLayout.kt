package com.hunter.steady.domain

import kotlinx.serialization.Serializable

/** Every card a dashboard can show (75/Views/Dashboard/DashboardShell.swift). The raw values are saved; don't rename. */
enum class DashCard(val raw: String, val label: String, val icon: String) {
    TODAY("today", "Today", "sun"), TRAINING("training", "Today's Training", "run"), FUEL("fuel", "Fuel Today", "food"),
    WEIGHT("weight", "Weight", "weight"), SLEEP("sleep", "Sleep", "sleep"), HYDRATION("hydration", "Hydration", "water"),
    SESSION_FUEL("sessionFuel", "Training Fuel", "fuel"), CYCLE("cycle", "Cycle", "cycle"), HEALTH("health", "General Health", "health"),
    MOVEMENT("movement", "Movement", "walk"), FASTING("fasting", "Fasting", "timer"), WEEK_LOAD("weekLoad", "Week Ahead", "bars"),
    MILESTONES("milestones", "Milestones", "rosette"), WEEK("week", "This Week", "calendar"), FORM("form", "Fitness & Form", "pulse"),
    IRON("iron", "Iron", "lab"), RACE("race", "Race", "flag");
    companion object { fun from(raw: String) = entries.firstOrNull { it.raw == raw } }
}

/** Someone's own arrangement of a dashboard. */
@Serializable
data class DashboardLayout(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet()) {
    /**
     * [defaults] in this person's order. A card they've never seen slots in after its usual neighbour rather than
     * landing at the bottom where nobody finds it.
     */
    fun arranged(defaults: List<DashCard>): List<DashCard> {
        val result = order.mapNotNull { DashCard.from(it) }.filter { it in defaults }.distinct().toMutableList()
        defaults.forEachIndexed { i, card ->
            if (card !in result) result.add(defaults.take(i).lastOrNull { it in result }?.let { result.indexOf(it) + 1 } ?: 0, card)
        }
        return result
    }
    fun shows(card: DashCard) = card.raw !in hidden

    companion object {
        private val all = kotlinx.serialization.builtins.MapSerializer(kotlinx.serialization.serializer<String>(), serializer())
        private fun read(json: String) = runCatching { FoodJSON.json.decodeFromString(all, json) }.getOrDefault(emptyMap())
        fun load(json: String, mode: AppMode) = read(json)[mode.raw] ?: DashboardLayout()
        fun save(json: String, mode: AppMode, layout: DashboardLayout) = FoodJSON.json.encodeToString(all, read(json) + (mode.raw to layout))
    }
}
