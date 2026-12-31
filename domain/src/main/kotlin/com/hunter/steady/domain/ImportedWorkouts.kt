package com.hunter.steady.domain

import java.time.Instant
import java.time.LocalDate

// Port of 75/Services/ImportedWorkouts.swift: turns imported sessions into workouts in the library, so logging one is
// the same "pick it, adjust, done" as logging a workout you built yourself.

private fun workoutKey(name: String) = name.trim().lowercase()

/** The library workout with this name. */
fun Plan.preset(named: String): WorkoutPreset? {
    val key = workoutKey(named)
    return if (key.isEmpty()) null else presets.firstOrNull { !it.isRestDay && workoutKey(it.name) == key }
}

/** The library workout for a session, building it if there isn't one. Null only for something already done that was never a workout here. */
fun Plan.presetToOpen(session: TrainingSession, db: ExerciseDatabase?, now: Instant): WorkoutPreset? {
    preset(session.name)?.let { return it }
    if (session.origin == TrainingSession.Origin.LOGGED) return null
    return WorkoutPreset(name = session.name, createdAt = now).also { it.fillFrom(session, db); presets.add(it) }
}

/**
 * Keep the library in step with the imported plan: every upcoming session has a workout (sessions sharing a name share
 * one), coach edits carry over, and workouts whose sessions are gone go too. A workout you've edited, or built
 * yourself, is never changed or removed.
 */
fun Plan.buildImportedWorkouts(today: LocalDate, now: Instant, db: ExerciseDatabase? = null) {
    // Soonest first, so when sessions share a name the workout describes the next one you'll do.
    val seen = mutableSetOf<String>()
    for (planned in plannedWorkouts.filter { it.isImported && !it.isRest && it.date >= today }.sortedBy { it.date }) {
        val first = seen.add(workoutKey(planned.name))
        val existing = preset(planned.name)
        if (existing != null) { if (first && existing.isUneditedImport) existing.fillFrom(TrainingSession.of(planned), db) }
        else if (!planned.workoutBuilt) presets.add(WorkoutPreset(name = planned.name, createdAt = now).also { it.fillFrom(TrainingSession.of(planned), db) })
        planned.workoutBuilt = true
    }
    // A week's grace, so yesterday's session can still be logged late.
    val cutoff = today.minusDays(7)
    val wanted = (plannedWorkouts.filter { it.date >= cutoff }.map { workoutKey(it.name) } + schedule.map { workoutKey(it.name) }).toSet()
    presets.removeAll { it.isUneditedImport && workoutKey(it.name) !in wanted }
}

/** The workout a coach sent with a session, for opening it. One the person built or changed is left alone. */
fun Plan.takeCoachWorkout(made: WorkoutPreset) {
    val existing = preset(made.name)
    if (existing != null) { if (!existing.isUneditedImport) return; presets.remove(existing) }
    made.importFingerprint = made.fingerprint
    presets.add(made)
}

val WorkoutPreset.isImported get() = importFingerprint != null
val WorkoutPreset.isUneditedImport get() = importFingerprint != null && importFingerprint == fingerprint

private val WorkoutPreset.fingerprint: String get() = (listOf(name, "$defaultMinutes", "$outdoor", category.raw, notes ?: "") + orderedExercises.map {
    listOf(it.name, it.sets, it.reps, it.repRangeLow ?: 0, it.repRangeHigh ?: 0, it.weightLbs ?: 0.0, it.incrementLbs ?: 0.0,
        it.dropToBottomOnIncrease, it.superset ?: "", it.restSeconds ?: 0).joinToString("|")
}).joinToString("\n")

private fun WorkoutPreset.fillFrom(session: TrainingSession, db: ExerciseDatabase?) {
    name = session.name; defaultMinutes = session.minutes; category = session.category; notes = session.details
    val found = if (session.category == WorkoutCategory.STRENGTH) CoachNotes.exercises(session.details ?: "", db) else emptyList()
    val same = found.size == exercises.size && orderedExercises.zip(found).all { (a, b) -> a.name == b.name && a.sets == b.sets && a.reps == b.reps && a.weightLbs == b.weightLbs }
    if (!same) {
        exercises.clear()
        found.forEachIndexed { i, f -> exercises.add(PresetExercise(name = f.name, orderIndex = i, sets = f.sets, reps = f.reps, weightLbs = f.weightLbs)) }
    }
    importFingerprint = fingerprint
}

/** Reads the exercises out of a strength session's description. */
object CoachNotes {
    data class Found(val name: String, val sets: Int, val reps: Int, val weightLbs: Double?)

    // The trailing lookahead turns away timed and measured sets ("3x30 sec", "4x400m").
    private val pattern = Regex("""(?i)\b(\d{1,2})\s*(?:x|×|sets?\s*(?:of|x|×))\s*(\d{1,2})(?!\d)(?:\s*[-–]\s*\d{1,2})?(?!\s*(?:s|secs?|seconds?|m|mins?|minutes?|meters?|km|mi|miles?|yd|yards?)\b|\s*['":])(?:\s*reps?\b)?""")
    private val load = Regex("""(?i)(?:@|\bat\b)?\s*(\d+(?:\.\d+)?)\s*(lbs?|kg)\b""")
    private val marker = Regex("""^\s*(?:[A-Za-z]?\d{1,2}\s*[.):]|[-•*])\s*""")

    /**
     * Lines that plainly state sets and reps: "Back Squat 3x8 @ 185 lb", "3 sets of 10 lunges". Anything less clear is
     * left to the notes, which are kept verbatim; a wrong exercise is worse than a missing one.
     */
    fun exercises(text: String, db: ExerciseDatabase? = null): List<Found> = text.lines().mapNotNull { exercise(it, db) }

    private fun exercise(line: String, db: ExerciseDatabase?): Found? {
        val m = pattern.find(line) ?: return null
        val sets = m.groupValues[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val reps = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..50 } ?: return null
        var after = line.substring(m.range.last + 1)
        var weight: Double? = null
        load.find(after)?.let { l ->
            l.groupValues[1].toDoubleOrNull()?.let { v ->
                weight = if (l.groupValues[2].lowercase() == "kg") (v * 2.20462).swiftRounded() else v
                after = after.removeRange(l.range)
            }
        }
        var name = tidy(line.substring(0, m.range.first))
        if (name.isEmpty()) {
            // "3x10 Lunges @ RPE 7": the name is what comes before the detail.
            name = tidy(after.takeWhile { it !in "@,;(" })
            if (name.lowercase().startsWith("of ")) name = tidy(name.drop(3))
        }
        if (name.length !in 3..60 || name.none { it.isLetter() }) return null
        // The database's spelling, so history and instructions link up.
        val known = db?.exercises?.firstOrNull { it.name.equals(name, ignoreCase = true) }
        return Found(known?.name ?: name, sets, reps, weight)
    }

    private fun tidy(text: String) = marker.replace(text, "").trim { it in " \t:-–—•*,;@" }
}
