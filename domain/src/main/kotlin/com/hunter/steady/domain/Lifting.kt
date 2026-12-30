package com.hunter.steady.domain

import java.time.LocalDate

// Port of Shared/Lifting.swift and 75/Services/LiftHistory.swift: the sums and rules behind logging sets.

/** The most someone could lift once, worked out from a set of several. */
object OneRepMax {
    /** Past this many reps a set says more about endurance than strength. */
    const val MOST_REPS = 12
    /** Epley: weight × (1 + reps ÷ 30). A single is just what was lifted. */
    fun estimate(weight: Double?, reps: Int): Double? {
        if (weight == null || weight <= 0 || reps !in 1..MOST_REPS) return null
        return if (reps == 1) weight else weight * (1 + reps / 30.0)
    }
}

/** Exercises done back to back. Those in one share an ID and sit together. */
object Superset {
    /** Links an exercise with the one below it, joining any groups they're in. */
    fun link(ids: List<String?>, at: Int, new: String = newId()): List<String?> {
        if (at !in ids.indices || at + 1 !in ids.indices) return ids
        val id = ids[at] ?: ids[at + 1] ?: new
        val joined = setOfNotNull(ids[at], ids[at + 1])
        val out = ids.map { if (it != null && it in joined) id else it }.toMutableList()
        out[at] = id; out[at + 1] = id
        return tidy(out)
    }

    fun unlink(ids: List<String?>, at: Int): List<String?> {
        if (at !in ids.indices) return ids
        return tidy(ids.toMutableList().also { it[at] = null })
    }

    /** A group is a run of two or more. Anything left alone, or cut off from the rest by an exercise removed or moved, isn't one. */
    fun tidy(ids: List<String?>): List<String?> {
        val out = ids.toMutableList(); val used = mutableSetOf<String>(); var start = 0
        while (start < ids.size) {
            var end = start + 1
            while (end < ids.size && ids[start] != null && ids[end] == ids[start]) end++
            ids[start]?.let { id ->
                val keep = end - start > 1
                val name = if (id in used) "$id-$start" else id
                for (i in start until end) out[i] = if (keep) name else null
                if (keep) used.add(id)
            }
            start = end
        }
        return out
    }

    /** "A1", "A2", "B1"; null for an exercise on its own. */
    fun labels(ids: List<String?>): List<String?> {
        val letters = mutableMapOf<String, Int>(); val counts = mutableMapOf<String, Int>()
        return ids.map { id ->
            if (id == null) return@map null
            val letter = letters.getOrPut(id) { letters.size }
            counts[id] = (counts[id] ?: 0) + 1
            "${'A' + letter % 26}${counts[id]}"
        }
    }
}

/** What comes after a set: rest, or straight on. */
object RestRules {
    data class DoneSet(val type: SetType, val done: Boolean)
    data class Exercise(val superset: String?, val sets: List<DoneSet>) {
        val rounds get() = sets.count { it.type != SetType.WARMUP && it.done }
        val nextSet: Int? get() = sets.indexOfFirst { !it.done }.takeIf { it >= 0 }
    }
    /** [exercise] is null when that was the last set. */
    data class Next(val exercise: Int? = null, val set: Int? = null, val rest: Boolean)

    fun after(set: Int, of: Int, all: List<Exercise>): Next {
        val own = all[of]
        val type = own.sets[set].type
        // Warm-ups flow into each other, and a drop set follows at once.
        if (type == SetType.WARMUP) own.nextSet?.let { return Next(of, it, false) }
        own.sets.getOrNull(set + 1)?.let { if (it.type == SetType.DROP && !it.done) return Next(of, set + 1, false) }
        val id = own.superset
        if (id != null) {
            val group = all.indices.filter { all[it].superset == id }
            // Whoever hasn't done this round goes next, with no rest.
            val order = group.filter { it > of } + group.filter { it < of }
            order.firstOrNull { all[it].rounds < own.rounds && all[it].nextSet != null }?.let { return Next(it, all[it].nextSet, false) }
            group.filter { all[it].nextSet != null }.minWithOrNull(compareBy({ all[it].rounds }, { it }))?.let { return Next(it, all[it].nextSet, true) }
        } else own.nextSet?.let { return Next(of, it, true) }
        val order = all.indices.filter { it > of } + all.indices.filter { it < of }
        val next = order.firstOrNull { all[it].nextSet != null } ?: return Next(rest = false)
        return Next(next, all[next].nextSet, true)
    }
}

/** Every session of one exercise, and what they add up to. */
data class LiftHistory(val name: String, /** Oldest first. */ val sessions: List<Session>) {
    data class Session(val date: LocalDate, val sets: List<Progression.LoggedSet>) {
        private val counted get() = sets.filter { it.type != SetType.WARMUP && it.reps > 0 }
        /** Null for bodyweight, or when every set was too long to estimate from. */
        val oneRepMax: Double? get() = counted.mapNotNull { OneRepMax.estimate(it.weight, it.reps) }.maxOrNull()
        val topWeight: Double? get() = counted.mapNotNull { it.weight }.filter { it > 0 }.maxOrNull()
        val volume: Double get() = counted.sumOf { (it.weight ?: 0.0) * it.reps }
        val reps: Int get() = counted.sumOf { it.reps }
        val mostReps: Int get() = counted.maxOfOrNull { it.reps } ?: 0
    }

    val isWeighted get() = sessions.any { it.topWeight != null }
    val best: Session? get() = sessions.filter { it.oneRepMax != null }.maxByOrNull { it.oneRepMax!! }
    val heaviest: Session? get() = sessions.filter { it.topWeight != null }.maxByOrNull { it.topWeight!! }

    /** Times the heaviest set beat every session before it. The first time doing an exercise isn't a record. */
    val records: Int get() {
        var best: Double? = null; var count = 0
        for (top in sessions.mapNotNull { it.topWeight }) { best?.let { if (top > it) count++ }; best = maxOf(best ?: 0.0, top) }
        return count
    }

    companion object {
        /** Every exercise with a logged set, the latest done first. */
        fun all(plan: Plan, before: LocalDate? = null): List<LiftHistory> {
            val found = linkedMapOf<String, Pair<String, MutableMap<LocalDate, MutableList<SetLog>>>>()
            for (day in plan.days) {
                if (before != null && day.date >= before) continue
                for (set in day.workouts.flatMap { it.sets }) if (set.reps > 0)
                    found.getOrPut(set.exerciseName.lowercase()) { set.exerciseName to mutableMapOf() }.second.getOrPut(day.date) { mutableListOf() }.add(set)
            }
            return found.values.map { (name, days) ->
                LiftHistory(name, days.toSortedMap().map { (date, sets) ->
                    Session(date, sets.sortedBy { it.setIndex }.map { Progression.LoggedSet(it.reps, it.weightLbs, it.type) }) })
            }.sortedWith(compareByDescending<LiftHistory> { it.sessions.last().date }.thenBy { it.name })
        }
        fun of(name: String, plan: Plan) = all(plan).firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}
