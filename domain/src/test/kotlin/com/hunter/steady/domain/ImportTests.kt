package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Sanitized iOS v3 fixture: dates are Swift reference seconds (2001 epoch). */
class LegacyBackupTests {
    private val chicago = ZoneId.of("America/Chicago")
    // 2026-11-02T00:00:00-06:00 (Chicago midnight, CST) = 2026-11-02T06:00:00Z
    private val nov2Midnight = Instant.parse("2026-11-02T06:00:00Z").toSwiftReferenceSeconds()
    private val jpeg = java.util.Base64.getEncoder().encodeToString(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3))
    private fun fixture(version: Int = 3, photo: String = jpeg, filename: String = "../../etc/passwd") = """
    {"version":$version,"exportedAt":${nov2Midnight + 86400},"createdAt":$nov2Midnight,"startDate":$nov2Midnight,"startingWeight":210,
     "goalWeight":190,"paceLbsPerWeek":1,"waterGoalOunces":96,"waterStepOunces":8,"proteinTargetGrams":152,"calorieBudgetOverride":null,
     "profile":{"birthDate":${nov2Midnight - 30 * 365.25 * 86400},"heightInches":70,"sex":"male","activityLevel":"moderate"},
     "days":[{"date":$nov2Midnight,"weight":209.4,"waterOunces":64,"caloriesEaten":0,"proteinGrams":0,"standardDrinks":1,"takenSupplements":["Creatine"],
       "notes":"first day","workouts":[{"name":"Run","minutes":30,"outdoor":true,"createdAt":${nov2Midnight + 7 * 3600},"categoryRaw":"cardio","intensityRaw":"easy","startHour":7,"startMinute":0}],
       "foods":[{"name":"Oats","calories":300,"proteinGrams":10,"grams":80,"source":"custom","mealRaw":"breakfast","createdAt":${nov2Midnight + 8 * 3600},
                 "facts":{"carbsGrams":54,"fatGrams":5,"saturatedFatGrams":1,"transFatGrams":0,"cholesterolMg":0,"sodiumMg":5,"fiberGrams":8,"sugarGrams":1,"addedSugarGrams":0,"potassiumMg":0,"calciumMg":0,"ironMg":3},"partialNutrition":false},
                {"name":"Old v2 food","calories":200,"proteinGrams":5,"grams":null,"source":"custom"}],
       "photos":[{"filename":"$filename","createdAt":$nov2Midnight,"base64JPEG":"$photo"}]}],
     "presets":[{"name":"Upper","defaultMinutes":45,"outdoor":false,"notes":null}],
     "schedule":[{"weekday":2,"name":"Upper","minutes":45,"hour":18,"minute":0}],
     "supplements":[{"name":"Creatine","hour":8,"minute":0,"remind":true}]}
    """.trimIndent().toByteArray()

    @Test fun parsesReferenceEpochIntoTheSourceZonesDay() {
        val r = LegacyBackup.parse(fixture(), chicago, Instant.parse("2026-11-29T00:00:00Z"))
        val day = r.graph.plan!!.days.single()
        assertEquals(LocalDate.of(2026, 11, 2), day.date)
        assertEquals(LocalDate.of(2026, 11, 2), r.graph.plan!!.startDate)
        assertEquals(209.4, day.weight!!, 0.0)
        assertEquals(8 * 60, day.foods.first { it.name == "Oats" }.minutesOfDay(chicago))
    }
    @Test fun wrongZoneWouldShiftTheDay_soTheImporterAsks() {
        // Interpreting Chicago midnight in UTC lands on the right date only by luck; in Tokyo it's the same date, in Honolulu the previous day.
        val r = LegacyBackup.parse(fixture(), ZoneId.of("Pacific/Honolulu"), Instant.EPOCH)
        assertEquals(LocalDate.of(2026, 11, 1), r.graph.plan!!.days.single().date)
    }
    @Test fun headlineOnlyFoodsAreMarkedPartialNotZeroFilled() {
        val f = LegacyBackup.parse(fixture(), chicago, Instant.EPOCH).graph.plan!!.days.single().foods.first { it.name == "Old v2 food" }
        assertTrue(f.partialNutrition)
        val oats = LegacyBackup.parse(fixture(), chicago, Instant.EPOCH).graph.plan!!.days.single().foods.first { it.name == "Oats" }
        assertFalse(oats.partialNutrition); assertEquals(8.0, oats.facts.fiberGrams, 0.0)
    }
    @Test fun importingTheSameFileTwiceYieldsTheSameIds() {
        val a = LegacyBackup.parse(fixture(), chicago, Instant.EPOCH).graph.plan!!.days.single()
        val b = LegacyBackup.parse(fixture(), chicago, Instant.EPOCH).graph.plan!!.days.single()
        assertEquals(a.id, b.id); assertEquals(a.foods.map { it.id }, b.foods.map { it.id })
    }
    @Test fun neverTrustsBackupFilenames() {
        val r = LegacyBackup.parse(fixture(), chicago, Instant.EPOCH)
        assertTrue(r.photos.single().first.matches(Regex("ios-[0-9a-f]+-p-0-0\\.jpg")))
        assertFalse(r.photos.single().first.contains(".."))
    }
    @Test fun badImagesAreSkippedWithAWarning() {
        val r = LegacyBackup.parse(fixture(photo = java.util.Base64.getEncoder().encodeToString("not an image".toByteArray())), chicago, Instant.EPOCH)
        assertTrue(r.photos.isEmpty()); assertTrue(r.report.warnings.any { it.contains("JPEG") })
    }
    @Test fun futureVersionsAreRejectedWithoutChanges() {
        assertThrows(LegacyBackup.Invalid::class.java) { LegacyBackup.parse(fixture(version = 4), chicago, Instant.EPOCH) }
        assertThrows(LegacyBackup.Invalid::class.java) { LegacyBackup.parse("not json".toByteArray(), chicago, Instant.EPOCH) }
    }
    @Test fun reportListsWhatTheFileCannotCarry() {
        val rep = LegacyBackup.parse(fixture(), chicago, Instant.EPOCH).report
        assertEquals(3, rep.version); assertEquals(2, rep.foods); assertEquals(1, rep.workouts)
        assertTrue(rep.missing.any { it.contains("Mode") }); assertTrue(rep.missing.any { it.contains("Sweat") })
    }
}

class HealthImportTests {
    private val tc = T.tc
    @Test fun ownRecordsAreNeverReimportedAndDuplicatesAreNoOps() {
        val p = T.plan()
        val s = listOf(HealthImport.Session("hc-1", "com.garmin", "Ride", Instant.parse("2026-11-27T14:00:00Z"), Instant.parse("2026-11-27T15:00:00Z"), WorkoutCategory.CARDIO),
            HealthImport.Session("hc-2", "com.hunter.steady.android", "Mine", Instant.parse("2026-11-27T16:00:00Z"), Instant.parse("2026-11-27T16:30:00Z"), WorkoutCategory.STRENGTH))
        assertEquals(1, HealthImport.mergeWorkouts(p, s, "com.hunter.steady.android", tc))
        assertEquals(0, HealthImport.mergeWorkouts(p, s, "com.hunter.steady.android", tc))
        assertEquals(60, p.days.flatMap { it.workouts }.single().minutes)
    }
    @Test fun externalWeightNeverOverwritesALocalEntry() {
        val p = T.plan(); p.ensureDay(LocalDate.of(2026, 11, 27)).weight = 200.0
        val n = HealthImport.mergeWeights(p, listOf(HealthImport.WeightSample("w1", "com.withings", Instant.parse("2026-11-27T13:00:00Z"), 205.0),
            HealthImport.WeightSample("w2", "com.withings", Instant.parse("2026-11-26T13:00:00Z"), 201.0)), "me", tc)
        assertEquals(1, n); assertEquals(200.0, p.dayLog(LocalDate.of(2026, 11, 27))!!.weight!!, 0.0); assertEquals(201.0, p.dayLog(LocalDate.of(2026, 11, 26))!!.weight!!, 0.0)
    }
    @Test fun sleepMergesOverlapsCountsOnlyAsleepAndLandsOnTheWakeDay() {
        val i = listOf(HealthImport.SleepInterval(Instant.parse("2026-11-28T05:00:00Z"), Instant.parse("2026-11-28T09:00:00Z"), true), // 23:00–03:00 CST
            HealthImport.SleepInterval(Instant.parse("2026-11-28T08:00:00Z"), Instant.parse("2026-11-28T12:00:00Z"), true),          // overlaps, to 06:00
            HealthImport.SleepInterval(Instant.parse("2026-11-28T12:00:00Z"), Instant.parse("2026-11-28T12:30:00Z"), false))         // awake: excluded
        val m = HealthImport.sleepByWakeDay(i, tc)
        assertEquals(7.0, m[LocalDate.of(2026, 11, 28)]!!, 1e-9); assertEquals(1, m.size)
    }
}
