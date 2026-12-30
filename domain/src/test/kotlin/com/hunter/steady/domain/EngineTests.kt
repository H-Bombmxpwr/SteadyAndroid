package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test

/** Port of 75Tests/EngineTests.swift. */
class ICSParserTests {
    companion object {
        val feed = """
            BEGIN:VCALENDAR
            VERSION:2.0
            PRODID:-//TrainingPeaks//Calendar//EN
            BEGIN:VEVENT
            UID:tp-1001@trainingpeaks.com
            DTSTART;TZID=America/Denver:20260810T060000
            DTEND;TZID=America/Denver:20260810T080000
            SUMMARY:Bike - Sweet Spot 2x20
            DESCRIPTION:Planned Duration: 2:00\nPlanned TSS: 130\nPlanned Distance: 3
             5.5 mi\nWarm up 15 min\, then 2x20 at sweet spot.
            END:VEVENT
            BEGIN:VEVENT
            UID:tp-1002@trainingpeaks.com
            DTSTART;VALUE=DATE:20260811
            SUMMARY:Rest Day
            DESCRIPTION:Take the day off.
            END:VEVENT
            BEGIN:VEVENT
            UID:tp-1003@trainingpeaks.com
            DTSTART:20260812T113000Z
            DTEND:20260812T121500Z
            SUMMARY:Run - Recovery Shakeout
            DESCRIPTION:Easy 45 min.
            END:VEVENT
            BEGIN:VEVENT
            UID:tp-1004@trainingpeaks.com
            DTSTART;VALUE=DATE:20260813
            SUMMARY:Strength - Lower Body
            DESCRIPTION:Duration: 0:50\nSquats and deadlifts.
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        fun parsed() = ICSParser.parse(feed, T.zone)
    }

    @Test fun testParsesEveryEvent() = assertEquals(4, parsed().size)
    @Test fun testUnfoldsAndUnescapesDescriptions() {
        val d = parsed().first().description!!
        assertTrue(d.contains("35.5 mi")); assertTrue("escaped comma", d.contains("min, then")); assertTrue(d.contains("\n"))
    }
    @Test fun testReadsZonedAndUTCTimes() { val e = parsed(); assertEquals(120, e[0].minutes); assertEquals(45, e[2].minutes) }
    @Test fun testFlagsAllDayEvents() { val e = parsed(); assertTrue(e[1].isAllDay); assertFalse(e[0].isAllDay) }
    @Test fun testSurvivesGarbage() {
        assertTrue(ICSParser.parse("", T.zone).isEmpty())
        assertTrue(ICSParser.parse("BEGIN:VCALENDAR\nEND:VCALENDAR", T.zone).isEmpty())
        assertTrue(ICSParser.parse("BEGIN:VEVENT\nSUMMARY:x\nEND:VEVENT", T.zone).isEmpty())
    }
    /** Android-specific: RRULE is not expanded (source parser has no recurrence support) — the base event only. */
    @Test fun recurrenceIsNotExpanded() {
        val f = "BEGIN:VEVENT\nUID:r\nDTSTART:20261201T120000Z\nRRULE:FREQ=WEEKLY;COUNT=4\nSUMMARY:Run 45 min\nEND:VEVENT"
        assertEquals(1, ICSParser.parse(f, T.zone).size)
    }
}

class TrainingPeaksSyncTests {
    private val interpreted get() = ICSParserTests.parsed().mapNotNull { TrainingPeaksSync.interpret(it, T.zone) }

    @Test fun testDropsRestDays() = assertEquals(3, interpreted.size)
    @Test fun testPlannedDurationBeatsCalendarSpan() {
        val ride = interpreted.first()
        assertEquals(120, ride.minutes); assertEquals(130.0, ride.tss!!, 0.0); assertEquals(35.5, ride.distanceMiles!!, 0.0)
    }
    @Test fun testCategoryInference() {
        assertEquals(WorkoutCategory.CARDIO, interpreted.first().category)
        assertEquals(WorkoutCategory.CARDIO, TrainingPeaksSync.category("swim - 2000m"))
        assertEquals(WorkoutCategory.STRENGTH, TrainingPeaksSync.category("gym - upper body"))
        assertEquals(WorkoutCategory.MOBILITY, TrainingPeaksSync.category("yoga flow"))
        assertEquals(WorkoutCategory.SPORTS, TrainingPeaksSync.category("soccer match"))
        assertEquals(WorkoutCategory.OTHER, TrainingPeaksSync.category("coach notes"))
    }
    @Test fun testIntensityFromTSSPerHour() {
        assertEquals(WorkoutIntensity.EASY, TrainingPeaksSync.intensity("", 40.0, 60))
        assertEquals(WorkoutIntensity.MODERATE, TrainingPeaksSync.intensity("", 130.0, 120))
        assertEquals(WorkoutIntensity.HARD, TrainingPeaksSync.intensity("", 100.0, 60))
    }
    @Test fun testSweatRateIsRescaledForSessionType() {
        val ride = SweatTest(date = T.now, preWeightLbs = 150.0, postWeightLbs = 147.5, fluidOunces = 20.0, minutes = 60, tempF = 70.0, createdAt = T.now)
        val profile = SweatEngine.profile(listOf(ride), SaltLoss.TYPICAL)!!
        val mobility = FuelingEngine.plan(WorkoutCategory.MOBILITY, WorkoutIntensity.EASY, 25, 165.0, profile)
        val hard = FuelingEngine.plan(WorkoutCategory.CARDIO, WorkoutIntensity.HARD, 90, 165.0, profile)
        assertTrue(mobility.fluidOzPerHour < hard.fluidOzPerHour)
        assertEquals(0, mobility.sodiumMgPerHour)
    }
    @Test fun testIntensityFallsBackToCoachVocabulary() {
        assertEquals(WorkoutIntensity.EASY, TrainingPeaksSync.intensity("recovery spin", null, 60))
        assertEquals(WorkoutIntensity.HARD, TrainingPeaksSync.intensity("vo2 intervals", null, 60))
        assertEquals(WorkoutIntensity.MODERATE, TrainingPeaksSync.intensity("steady ride", null, 60))
    }
    @Test fun testDurationFormats() {
        assertEquals(90, TrainingPeaksSync.duration("Duration: 1:30"))
        assertEquals(90, TrainingPeaksSync.duration("Planned Duration: 01:30:00"))
        assertEquals(105, TrainingPeaksSync.duration("Long run 1h 45m"))
        assertEquals(90, TrainingPeaksSync.duration("Ride for 90 min"))
        assertNull(TrainingPeaksSync.duration("no duration here"))
    }
    @Test fun testAllDayEventsGetASensibleStartTime() {
        val lift = interpreted.first { it.name.contains("Strength") }
        assertEquals(7, lift.hour); assertEquals(0, lift.minute); assertEquals(50, lift.minutes)
    }
    @Test fun testURLNormalization() {
        assertEquals("https", TrainingPeaksSync.normalize("webcal://www.trainingpeaks.com/ical/ABC.ics")?.scheme)
        assertNotNull(TrainingPeaksSync.normalize(" https://example.com/a.ics "))
        assertNull(TrainingPeaksSync.normalize("not a url")); assertNull(TrainingPeaksSync.normalize(""))
        assertNull(TrainingPeaksSync.normalize("ftp://example.com/a.ics"))
    }
    /** Acceptance journey C: importing the same feed twice never duplicates; manual sessions survive. */
    @Test fun importingTwiceDoesNotDuplicateAndKeepsManualSessions() {
        val tc = TimeContext.fixed(java.time.Instant.parse("2026-08-09T12:00:00Z"), T.zone)
        val plan = T.plan()
        plan.plannedWorkouts.add(PlannedWorkout(date = java.time.LocalDate.of(2026, 8, 10), name = "My own ride", createdAt = tc.now()))
        val events = ICSParser.parse(ICSParserTests.feed, tc.zone)
        val first = TrainingPeaksSync.apply(events, plan, tc)
        assertEquals(3, first.added)
        val second = TrainingPeaksSync.apply(events, plan, tc)
        assertTrue(second.isEmpty)
        assertEquals(4, plan.plannedWorkouts.size)
        // Coach deletes the run: it is removed, the manual one stays.
        val fewer = events.filter { it.uid != "tp-1003@trainingpeaks.com" }
        assertEquals(1, TrainingPeaksSync.apply(fewer, plan, tc).removed)
        assertTrue(plan.plannedWorkouts.any { it.name == "My own ride" })
    }
    @Test fun decodesLatin1AndRejectsNonCalendars() {
        val latin = "BEGIN:VCALENDAR\nSUMMARY:Café\nEND:VCALENDAR".toByteArray(Charsets.ISO_8859_1)
        assertTrue(TrainingPeaksSync.decodeCalendar(latin).contains("Café"))
        assertThrows(TrainingPeaksSync.SyncError.NotCalendar::class.java) { TrainingPeaksSync.decodeCalendar("<html>".toByteArray()) }
    }
}

class SweatEngineTests {
    private val test = SweatTest(date = T.now, preWeightLbs = 150.0, postWeightLbs = 147.5, fluidOunces = 20.0, minutes = 60, tempF = 70.0, createdAt = T.now)
    private fun st(pre: Double, post: Double, fluid: Double = 0.0, intensity: WorkoutIntensity = WorkoutIntensity.MODERATE, temp: Double? = null) =
        SweatTest(date = T.now, preWeightLbs = pre, postWeightLbs = post, fluidOunces = fluid, minutes = 60, intensity = intensity, tempF = temp, createdAt = T.now)

    @Test fun testSweatRateCountsFluidDrunk() {
        assertEquals(1.725, test.sweatRateLitersPerHour, 0.01); assertEquals(1.667, test.dehydrationPercent, 0.01)
    }
    @Test fun testRejectsImpossibleTests() {
        assertTrue(test.isPlausible); assertFalse(st(150.0, 130.0).isPlausible); assertFalse(st(150.0, 151.0).isPlausible)
    }
    @Test fun testProfileExcludesImplausibleTests() {
        val p = SweatEngine.profile(listOf(test, st(150.0, 130.0)), SaltLoss.SALTY)!!
        assertEquals(1, p.testCount); assertEquals(1.725 * 1500, p.sodiumMgPerHour, 5.0)
    }
    @Test fun testNoTestsMeansNoProfile() = assertNull(SweatEngine.profile(emptyList(), SaltLoss.TYPICAL))
    @Test fun testScalesBetweenIntensities() {
        val easy = st(150.0, 148.5, intensity = WorkoutIntensity.EASY, temp = 70.0)
        val forHard = SweatEngine.profile(listOf(easy), SaltLoss.TYPICAL, WorkoutCategory.CARDIO, WorkoutIntensity.HARD)!!
        val base = SweatEngine.profile(listOf(easy), SaltLoss.TYPICAL)!!
        assertTrue(forHard.litersPerHour > base.litersPerHour)
    }
}

class WeatherContextTests {
    @Test fun testHeatIndexExceedsAirTemperatureWhenHumid() {
        val hot = WeatherContext(95.0, 70.0)
        assertTrue(hot.heatIndexF > 95); assertEquals(WeatherContext.Severity.EXTREME, hot.severity); assertNotNull(hot.advisory)
    }
    @Test fun testMildConditionsSitNearNeutral() {
        val mild = WeatherContext(70.0, 50.0)
        assertEquals(1.0, mild.fluidMultiplier, 0.03); assertEquals(WeatherContext.Severity.MILD, mild.severity); assertNull(mild.advisory)
    }
    @Test fun testColdFloorsRatherThanVanishing() {
        val f = WeatherContext(20.0, 60.0)
        assertEquals(0.85, f.fluidMultiplier, 0.001); assertEquals(WeatherContext.Severity.COLD, f.severity); assertNotNull(f.advisory)
    }
}

class FuelingEngineTests {
    private val base = FuelingEngine.plan(WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE, 120, 165.0)
    @Test fun testEnduranceCarbsScaleWithDuration() {
        assertEquals(55, base.carbsPerHour); assertEquals(110, base.duringCarbs)
        assertEquals(0, FuelingEngine.plan(WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE, 45, 165.0).carbsPerHour)
    }
    @Test fun testStrengthGetsNoMidSessionCarbsButStillRecovers() {
        val lift = FuelingEngine.plan(WorkoutCategory.STRENGTH, WorkoutIntensity.HARD, 60, 165.0)
        assertEquals(0, lift.carbsPerHour); assertTrue(lift.recoveryProtein > 0); assertTrue(lift.preCarbs > 0)
    }
    @Test fun testMeasuredSweatOverridesTheGenericTable() {
        val t = SweatTest(date = T.now, preWeightLbs = 150.0, postWeightLbs = 147.5, fluidOunces = 20.0, minutes = 60, tempF = 70.0, createdAt = T.now)
        val profile = SweatEngine.profile(listOf(t), SaltLoss.SALTY)!!
        val measured = FuelingEngine.plan(WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE, 120, 165.0, profile)
        assertTrue(measured.fluidIsMeasured); assertFalse(base.fluidIsMeasured)
        assertEquals(FuelingEngine.MAX_FLUID_OZ_PER_HOUR, measured.fluidOzPerHour)
        assertTrue(measured.advisories.any { it.contains("capped") })
    }
    @Test fun testHeatRaisesFluidAndSodiumButNotCarbs() {
        val p = FuelingEngine.plan(WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE, 120, 165.0, weather = WeatherContext(95.0, 70.0))
        assertTrue(p.fluidOzPerHour > base.fluidOzPerHour); assertTrue(p.sodiumMgPerHour > base.sodiumMgPerHour)
        assertEquals(base.carbsPerHour, p.carbsPerHour)
    }
    @Test fun testPromptsForASweatTestWhenGuessing() = assertTrue(base.advisories.any { it.contains("sweat test") })
    @Test fun testLutealPhaseNudgesFluidUp() {
        val l = FuelingEngine.plan(WorkoutCategory.CARDIO, WorkoutIntensity.MODERATE, 120, 165.0, cyclePhase = CyclePhase.LUTEAL)
        assertTrue(l.fluidOzPerHour > base.fluidOzPerHour)
    }
}

class AthleteEngineTests {
    private fun session(minutes: Int, intensity: WorkoutIntensity, tss: Double? = null) =
        TrainingSession.of(PlannedWorkout(date = T.today, name = "S", minutes = minutes, intensity = intensity, tss = tss, createdAt = T.now))
    @Test fun testLoadFromDurationAndIntensity() {
        assertEquals(TrainingLoad.REST, AthleteEngine.load(emptyList()))
        assertEquals(TrainingLoad.LIGHT, AthleteEngine.load(listOf(session(60, WorkoutIntensity.EASY))))
        assertEquals(TrainingLoad.EXTREME, AthleteEngine.load(listOf(session(240, WorkoutIntensity.MODERATE))))
    }
    @Test fun testPublishedTSSOutranksDuration() =
        assertEquals(TrainingLoad.EXTREME, AthleteEngine.load(listOf(session(60, WorkoutIntensity.EASY, 300.0))))
    @Test fun testAnOrdinaryHardHourIsAModerateDay() {
        assertEquals(TrainingLoad.MODERATE, AthleteEngine.load(listOf(session(90, WorkoutIntensity.HARD, 95.0))))
        assertEquals(TrainingLoad.HEAVY, AthleteEngine.load(listOf(session(240, WorkoutIntensity.MODERATE, 210.0))))
    }
    @Test fun testCarbTargetLeavesRoomForFat() {
        val kg = 64.4
        for (load in TrainingLoad.entries) assertTrue(load.label, load.carbsPerKg * kg * 4 + load.proteinPerKg * kg * 4 + kg * 0.7 * 9 < 4200)
    }
    @Test fun testCarbsAndProteinClimbWithLoad() {
        assertTrue(TrainingLoad.REST.carbsPerKg < TrainingLoad.MODERATE.carbsPerKg)
        assertTrue(TrainingLoad.MODERATE.carbsPerKg < TrainingLoad.EXTREME.carbsPerKg)
        assertTrue(TrainingLoad.REST.proteinPerKg <= TrainingLoad.HEAVY.proteinPerKg)
    }
}

class CycleEngineTests {
    private fun ago(n: Int) = T.today.minusDays(n.toLong())
    private fun e(start: Int, end: Int? = null) = CycleEntry(startDate = ago(start), endDate = end?.let { ago(it) }, createdAt = T.now)
    private val history get() = listOf(e(84, 79), e(56, 51), e(28, 23), e(2))

    @Test fun testLearnsCycleLengthFromHistory() {
        val s = CycleEngine.status(history, T.today)!!
        assertEquals(27, s.cycleLength); assertEquals(3, s.dayOfCycle); assertEquals(CyclePhase.MENSTRUAL, s.phase); assertFalse(s.isEstimate)
    }
    @Test fun testPredictsTheNextStart() {
        val d = CycleEngine.status(history, T.today)!!.daysUntilNext(T.today)!!
        assertTrue("got $d", d in 24..26)
    }
    @Test fun testPhaseBoundariesOnADefaultCycle() {
        fun phase(day: Int) = CycleEngine.status(listOf(e(day - 1)), T.today)!!.phase
        assertEquals(CyclePhase.MENSTRUAL, phase(2)); assertEquals(CyclePhase.FOLLICULAR, phase(10))
        assertEquals(CyclePhase.OVULATORY, phase(14)); assertEquals(CyclePhase.LUTEAL, phase(21))
    }
    @Test fun testNoLogsMeansNoPhase() = assertNull(CycleEngine.status(emptyList(), T.today))
    @Test fun testIgnoresImplausibleGaps() = assertEquals(28, CycleEngine.averageCycleLength(listOf(e(400), e(30), e(2))).first)
}

class AppModeTests {
    private fun profile(mode: AppMode) = UserProfile(createdAt = T.now, birthDate = T.today.minusYears(40), heightInches = 66.0,
        sex = BiologicalSex.FEMALE, activityLevel = ActivityLevel.LIGHT, mode = mode)
    private fun plan(pace: Double) = T.plan(startingWeight = 158.0, goalWeight = 140.0, pace = pace, protein = 126)

    @Test fun testGeneralHealthEatsAtMaintenance() {
        val p = profile(AppMode.GENERAL_HEALTH)
        val m = CalorieEngine.bmr(BiologicalSex.FEMALE, 158.0, 66.0, p.ageYears(T.today)) * ActivityLevel.LIGHT.nonExerciseFactor
        assertEquals(m.swiftRounded(), CalorieEngine.targets(p, plan(0.0), T.tc).calories.toDouble(), 1.0)
    }
    @Test fun testStalePaceDoesNotCreateADeficit() {
        val g = CalorieEngine.targets(profile(AppMode.GENERAL_HEALTH), plan(0.5), T.tc)
        // Half a pound a week, which clears the 1200-calorie floor. A steeper pace would hit it and hide the effect being tested.
        val l = CalorieEngine.targets(profile(AppMode.WEIGHT_LOSS), plan(0.5), T.tc)
        assertTrue(g.calories > l.calories)
        assertEquals(250.0, (g.calories - l.calories).toDouble(), 2.0)
    }
    @Test fun testHealthMetricsAreImpliedByTheModeAndOptionalElsewhere() {
        assertTrue(profile(AppMode.GENERAL_HEALTH).showsGeneralHealth); assertFalse(profile(AppMode.WEIGHT_LOSS).showsGeneralHealth)
        assertTrue(profile(AppMode.ATHLETE).apply { generalHealth = true }.showsGeneralHealth)
    }
    @Test fun testOnlyWeightLossAimsAtAGoalWeight() {
        assertTrue(AppMode.WEIGHT_LOSS.tracksGoalWeight); assertFalse(AppMode.ATHLETE.tracksGoalWeight)
        assertFalse(AppMode.GENERAL_HEALTH.tracksGoalWeight); assertFalse(AppMode.GENERAL_HEALTH.deficitByDefault)
    }
}
