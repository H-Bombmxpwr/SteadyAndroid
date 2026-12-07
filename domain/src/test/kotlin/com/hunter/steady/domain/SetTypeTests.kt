package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test

/** Warm-up / drop / failure sets: labels, "previous" slots, and what counts toward progression. */
class SetTypeTests {
    private fun set(reps: Int, w: Double?, t: SetType = SetType.NORMAL) = Progression.LoggedSet(reps, w, t)

    @Test fun warmupsAreLetteredAndWorkingSetsNumbered() {
        val labels = Progression.setLabels(listOf(SetType.WARMUP, SetType.WARMUP, SetType.NORMAL, SetType.NORMAL, SetType.FAILURE, SetType.DROP))
        assertEquals(listOf("W", "W", "1", "2", "3F", "D"), labels)
    }

    @Test fun previousLinesUpBySlot() {
        val last = Progression.Session(T.today, listOf(set(10, 95.0, SetType.WARMUP), set(5, 115.0, SetType.WARMUP),
            set(8, 135.0), set(7, 135.0, SetType.FAILURE), set(12, 95.0, SetType.DROP)))
        assertEquals(115.0, last.previous(SetType.WARMUP, 1)!!.weight!!, 0.0)
        assertEquals(7, last.previous(SetType.NORMAL, 1)!!.reps) // a to-failure set is still the 2nd working set
        assertEquals(8, last.previous(SetType.FAILURE, 0)!!.reps)
        assertEquals(12, last.previous(SetType.DROP, 0)!!.reps)
        assertNull(last.previous(SetType.NORMAL, 2))
        assertEquals(listOf(0, 0, 1, 1, 0), Progression.ordinals(listOf(SetType.WARMUP, SetType.NORMAL, SetType.WARMUP, SetType.FAILURE, SetType.DROP)))
    }

    @Test fun warmupsAndDropSetsDontCountTowardProgression() {
        // Two warm-ups and a drop set that miss the rep target must not hold you back.
        val last = Progression.Session(T.today, listOf(set(5, 135.0, SetType.WARMUP), set(3, 135.0, SetType.WARMUP),
            set(8, 135.0), set(8, 135.0), set(8, 135.0, SetType.FAILURE), set(4, 135.0, SetType.DROP)))
        val s = Progression.suggest(3, 8, 135.0, 5.0, last = last)
        assertEquals(Progression.Verdict.Ready, s.verdict); assertEquals(140.0, s.weight!!, 0.0)
    }

    @Test fun targetsIgnoreWarmups() {
        val sets = listOf(SetLog(exerciseName = "Bench", reps = 10, weightLbs = 95.0, createdAt = T.now, type = SetType.WARMUP),
            SetLog(exerciseName = "Bench", reps = 8, weightLbs = 135.0, createdAt = T.now),
            SetLog(exerciseName = "Bench", reps = 8, weightLbs = 135.0, createdAt = T.now))
        val t = WorkoutLogging.targetsFrom(sets).single()
        assertEquals(2, t.sets); assertEquals(8, t.reps); assertEquals(135.0, t.weight!!, 0.0)
    }

    @Test fun lastSessionSkipsTheDayBeingEdited() {
        val p = T.plan()
        listOf(T.today.minusDays(3) to 100.0, T.today to 110.0).forEach { (date, w) ->
            val d = DayLog(date = date); p.days.add(d)
            d.workouts.add(WorkoutLog(name = "Lift", minutes = 30, createdAt = T.now).also { it.sets.add(SetLog(exerciseName = "Squat", reps = 5, weightLbs = w, createdAt = T.now)) })
        }
        assertEquals(110.0, Progression.lastSession("Squat", p)!!.sets.single().weight!!, 0.0)
        assertEquals(100.0, Progression.lastSession("Squat", p, before = T.today)!!.sets.single().weight!!, 0.0)
    }

    @Test fun plannedSetsBringLastTimesWarmupsAlong() {
        val p = T.plan(); val d = DayLog(date = T.today.minusDays(2)); p.days.add(d)
        val w = WorkoutLog(name = "Push", minutes = 30, createdAt = T.now); d.workouts.add(w)
        w.sets.add(SetLog(exerciseName = "Bench", setIndex = 0, reps = 10, weightLbs = 45.0, createdAt = T.now, type = SetType.WARMUP))
        w.sets.add(SetLog(exerciseName = "Bench", setIndex = 1, reps = 8, weightLbs = 135.0, createdAt = T.now))
        val preset = WorkoutPreset(name = "Push", defaultMinutes = 45, category = WorkoutCategory.STRENGTH, createdAt = T.now)
        preset.exercises.add(PresetExercise(name = "Bench", orderIndex = 0, sets = 1, reps = 8, weightLbs = 135.0))
        val planned = WorkoutLogging.plannedSets(preset, p, null, T.now, before = T.today)
        assertEquals(listOf(SetType.WARMUP, SetType.NORMAL), planned.map { it.type })
        assertEquals(45.0, planned[0].weightLbs!!, 0.0); assertEquals(140.0, planned[1].weightLbs!!, 0.0)
    }
}
