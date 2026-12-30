package com.hunter.steady.domain

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

/** Port of 75Tests/FaceliftTests.swift: the dashboard's arrangement, the sky, and widget slots. */
class FaceliftTests {
    @Test fun layoutKeepsOrderAndSlotsInNewCards() {
        val l = DashboardLayout(order = listOf("week", "today", "weight"))
        // Sleep is new to this person: it follows its usual neighbour, weight.
        assertEquals(listOf(DashCard.WEEK, DashCard.TODAY, DashCard.WEIGHT, DashCard.SLEEP), l.arranged(listOf(DashCard.TODAY, DashCard.WEIGHT, DashCard.SLEEP, DashCard.WEEK)))
        assertEquals(listOf(DashCard.WEEK, DashCard.TODAY), l.arranged(listOf(DashCard.TODAY, DashCard.WEEK)))
        assertEquals(listOf(DashCard.TODAY, DashCard.WEEK), DashboardLayout().arranged(listOf(DashCard.TODAY, DashCard.WEEK)))
        assertEquals(listOf(DashCard.TODAY, DashCard.WEEK), DashboardLayout(order = listOf("week")).arranged(listOf(DashCard.TODAY, DashCard.WEEK)))
    }

    @Test fun layoutSurvivesSaving() {
        val l = DashboardLayout(listOf("sleep", "today"), setOf("week")); val json = DashboardLayout.save("", AppMode.ATHLETE, l)
        assertEquals(l, DashboardLayout.load(json, AppMode.ATHLETE)); assertEquals(DashboardLayout(), DashboardLayout.load(json, AppMode.WEIGHT_LOSS))
        assertEquals(l, DashboardLayout.load(DashboardLayout.save(json, AppMode.WEIGHT_LOSS, DashboardLayout()), AppMode.ATHLETE)); assertFalse(l.shows(DashCard.WEEK))
    }

    @Test fun skyFollowsTheClock() {
        fun phases(zone: String, month: Int, vararg hours: Int) = hours.map { h -> ZoneId.of(zone).let { z -> SkyPhase.at(LocalDate.of(2026, month, 21).atTime(h, 0).atZone(z).toInstant(), z) } }
        val (n, dawn, day, dusk) = listOf(SkyPhase.NIGHT, SkyPhase.DAWN, SkyPhase.DAY, SkyPhase.DUSK)
        // Chicago: sunrise 7:15 and sunset 4:23 in December, 5:16 and 8:29 in June.
        assertEquals(listOf(n, dawn, day, dusk, n, n), phases("America/Chicago", 12, 5, 7, 12, 16, 18, 23)); assertEquals(listOf(n, dawn, day, day, dusk, n), phases("America/Chicago", 6, 2, 5, 7, 18, 20, 23))
        // Upside down in Sydney, and across the date line from UTC.
        assertEquals(listOf(dawn, day, day, n), phases("Australia/Sydney", 12, 6, 12, 18, 23)); assertEquals(listOf(dawn, day, n, n), phases("Australia/Sydney", 6, 7, 12, 18, 23))
        for (z in listOf("Europe/London", "Asia/Tokyo", "Asia/Kolkata", "America/Los_Angeles", "Africa/Lagos", "Pacific/Auckland", "America/Sao_Paulo")) { assertEquals(z, listOf(day), phases(z, 3, 12)); assertEquals(z, listOf(n), phases(z, 3, 0)) }
    }

    @Test fun visitorsComeNowAndThen() {
        assertEquals(listOf(SkyVisitor.LAUNCH, SkyVisitor.FLYBY), SkyVisitor.options(SkyPhase.DAY)); assertEquals(listOf(SkyVisitor.ORION, SkyVisitor.MOONWALKER), SkyVisitor.options(SkyPhase.NIGHT))
        val hits = (0 until 1000).mapNotNull { SkyVisitor.delay(it / 1000.0, 9999.0) }
        assertEquals(1.0 / 3, hits.size / 1000.0, 0.01); assertTrue(hits.all { it in 4.0..7.1 }); assertNull("two in a row", SkyVisitor.delay(0.0, 30.0))
    }

    @Test fun tiltFollowsThePhoneThenSettles() {
        val t = TiltTracker(); var p = 0.0 to 0.0
        repeat(20) { p = t.step(0.0, 0.9, 1.0 / 60) }; assertTrue(p.first < -0.65); assertEquals(0.0, p.second, 0.0)
        repeat(1800) { p = t.step(0.0, 0.0, 1.0 / 60) }; assertEquals(0.0, p.first, 0.01)
        repeat(600) { p = t.step(3.0, 0.0, 1.0 / 60) }; assertTrue(p.second >= -1)
    }

    @Test fun widgetSlotsTradePlaces() {
        val s = listOf(WidgetMetric.CALORIES, WidgetMetric.PROTEIN, WidgetMetric.WATER)
        assertEquals(listOf(WidgetMetric.CALORIES, WidgetMetric.WEIGHT, WidgetMetric.WATER), WidgetLayout.placing(WidgetMetric.WEIGHT, 1, s))
        assertEquals(listOf(WidgetMetric.WATER, WidgetMetric.PROTEIN, WidgetMetric.CALORIES), WidgetLayout.placing(WidgetMetric.WATER, 0, s)); assertEquals(s, WidgetLayout.placing(WidgetMetric.CARBS, 3, s))
    }

    @Test fun savingAWorkoutsTargetsKeepsItsSupersetsAndRest() {
        val p = WorkoutPreset(name = "Push", createdAt = T.now); listOf("Bench", "Row").forEachIndexed { i, n -> p.exercises.add(PresetExercise(name = n, orderIndex = i, sets = 1, reps = 8)) }
        val sets = listOf("Bench", "Row").map { SetLog(exerciseName = it, reps = 8, createdAt = T.now, superset = "x") }
        assertEquals(listOf("Bench: in a superset", "Row: in a superset"), WorkoutLogging.changes(p, sets)); assertTrue(WorkoutLogging.changes(p, sets.map { it.copy(superset = null) }, mapOf("bench" to 60)).single().contains("rest"))
        WorkoutLogging.saveToPreset(p, sets, mapOf("bench" to 60)); assertEquals(listOf<String?>("A1", "A2"), Superset.labels(p.orderedExercises.map { it.superset })); assertEquals(60, p.exercises[0].restSeconds)
        // Only one of the pair done today: it isn't a superset on its own.
        WorkoutLogging.saveToPreset(p, sets.map { it.copy(superset = null) }.take(1)); assertEquals(listOf(null, null), p.orderedExercises.map { it.superset })
    }
}
