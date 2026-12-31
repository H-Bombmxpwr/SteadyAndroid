package com.hunter.steady.friends

import com.hunter.steady.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The iPhone's SocialTests.swift and CoachingTests.swift, with the same expected values: both phones must agree. */
class SocialTest {
    private val zone = ZoneId.of("America/Chicago")
    // Wednesday, 3 in the afternoon.
    private val tc = TimeContext.fixed(Instant.parse("2026-03-18T20:00:00Z"), zone)
    private val today = tc.today()
    private fun key(ago: Int, from: LocalDate = today) = from.minusDays(ago.toLong()).toString()
    private fun day(n: Int) = today.plusDays(n.toLong())
    private fun days(r: IntRange, v: Double = 1.0, from: LocalDate = today) = r.associate { key(it, from) to v }

    private fun status(name: String, history: Map<String, Double> = emptyMap(), goals: List<SharedGoal> = emptyList(), streak: Int? = null) = FriendStatus(name, key(0), goals, streak, history, tc.now())
    private fun challenge(kind: Challenge.Kind, start: String = key(2), end: String = key(0), repeats: Challenge.Repeat? = null, exercise: String? = null) = Challenge("c", "me", listOf("me", "f"), kind, start, end, tc.now(), exercise, repeats)
    private fun plan(start: Int = 5) = Plan(createdAt = tc.now(), startDate = today.minusDays(start.toLong()), startingWeight = 200.0, goalWeight = 180.0, paceLbsPerWeek = 1.0, proteinTargetGrams = 150)
    private val profile = UserProfile(createdAt = tc.now(), birthDate = today.minusYears(30), heightInches = 70.0, sex = BiologicalSex.MALE, activityLevel = ActivityLevel.MODERATE)
    private fun log(name: String, minutes: Int, hour: Int = 8) = WorkoutLog(name = name, minutes = minutes, startHour = hour, startMinute = 0, createdAt = tc.at(today, hour * 60 + 30))
    private fun build(p: Plan, vararg c: Challenge, me: String = "me", steps: Map<String, Int> = emptyMap(), sharing: StatusBuilder.Sharing = StatusBuilder.Sharing()) = StatusBuilder.build(p, profile, "Me", sharing, tc, c.toList(), me, steps)

    @Test fun leaderboardIsFairAcrossGoalSets() {
        val full = days(0..2); val r = Leaderboard.rank(listOf(Person("a", status("Ana", full)), Person("b", status("Ben", full)), Person("c", status("Cy", days(0..2, .5)))), (0..2).map { key(it) })
        assertEquals(listOf(300, 300, 150), r.map { it.points }); assertEquals(listOf(1, 1, 3), r.map { it.rank })
    }
    @Test fun challengeScoring() {
        val c = challenge(Challenge.Kind.PERFECT_DAYS); val b = status("Ben", mapOf(key(2) to 1.0, key(0) to .8))
        val s = c.standings(listOf(Person("me", status("Ana", days(0..2))), Person("f", b), Person("z", status("Zed", days(0..2)))))
        assertEquals(listOf("me" to 3, "f" to 1), s.map { it.id to it.score }); assertEquals(180, c.copy(kind = Challenge.Kind.POINTS).score(b))
    }
    @Test fun newsOnce() {
        val open = status("Ana", goals = listOf(SharedGoal("protein", .5, false))); val closed = status("Ana", goals = listOf(SharedGoal("protein", 1.0, true)))
        assertEquals(listOf(NewsBody("Ana", "closed")), news(open, closed, key(0))); assertEquals(emptyList<NewsBody>(), news(closed, closed, key(0))); assertEquals(emptyList<NewsBody>(), news(null, closed, key(0)))
        assertEquals(listOf(NewsBody("Ana", "streak", 7)), news(status("Ana", streak = 6), status("Ana", streak = 7), key(0))); assertEquals(emptyList<NewsBody>(), news(status("Ana", streak = 7), status("Ana", streak = 8), key(0)))
    }
    @Test fun noRawNumbersAreShared() {
        val p = plan(3); p.disabledGoalsRaw.add("water"); p.days.add(DayLog(date = today, proteinGrams = 151, waterOunces = 77, caloriesEaten = 1234))
        val built = build(p, sharing = StatusBuilder.Sharing(streak = false)).copy(updatedAt = Instant.ofEpochSecond(SWIFT_REFERENCE_EPOCH_OFFSET))
        assertFalse(built.goals.any { it.goal == "water" }); assertTrue(built.goals.any { it.goal == "protein" && it.met }); assertNull(built.streak)
        val text = json.encodeToString(FriendStatus.serializer(), built); for (s in listOf("151", "1234", "77", "200", "180")) assertFalse("leaked $s", text.contains(s))
        val hidden = build(p, sharing = StatusBuilder.Sharing(goals = false)); assertTrue(hidden.goals.isEmpty()); assertTrue(hidden.history.isNotEmpty())
    }
    @Test fun workoutNumbersOnlyInAWorkoutChallenge() {
        val p = plan(); val l = log("Push", 50); fun set(n: String, r: Int, w: Double) = SetLog(exerciseName = n, reps = r, weightLbs = w, createdAt = tc.now())
        l.sets += listOf(set("Bench Press", 5, 185.0), set("Bench Press", 10, 135.0), set("Barbell Curl", 10, 60.0)); p.days.add(DayLog(date = today, workouts = mutableListOf(l)))
        build(p, challenge(Challenge.Kind.POINTS)).let { assertNull(it.workouts); assertNull(it.lifts) }
        assertNull(build(p, challenge(Challenge.Kind.VOLUME), me = "someone-else").workouts)
        val c = challenge(Challenge.Kind.VOLUME); val me = build(p, c); assertEquals(185 * 5 + 135 * 10 + 60 * 10, c.score(me)); assertEquals(50, c.copy(kind = Challenge.Kind.WORKOUT_MINUTES).score(me)); assertNull(me.lifts)
        val pr = challenge(Challenge.Kind.LIFT_PR, exercise = "Bench Press"); val mine = build(p, pr); assertEquals(185, pr.score(mine)); assertEquals(setOf("bench press"), mine.lifts!!.keys); assertNull(mine.workouts); assertEquals("Bench Press PR", pr.title)
    }
    @Test fun rounds() {
        val w = challenge(Challenge.Kind.POINTS, "2026-03-02", "2026-03-08", Challenge.Repeat.WEEKLY)
        assertEquals("2026-03-02", w.roundOn("2026-03-01").start); assertEquals("2026-03-08", w.roundOn("2026-03-08").end); assertEquals("2026-03-09", w.roundOn("2026-03-09").start)
        assertEquals(listOf("2026-03-16", "2026-03-09"), w.recentRounds("2026-03-20").map { it.start }); assertEquals(1, w.recentRounds("2026-03-05").size)
        val m = challenge(Challenge.Kind.POINTS, "2026-01-31", "2026-02-27", Challenge.Repeat.MONTHLY)
        assertEquals("2026-02-28", m.roundOn("2026-03-01").start); assertEquals("2026-03-31", m.roundOn("2026-04-01").start); assertEquals("2027-01-31", m.roundOn("2027-02-01").start)
        val old = json.decodeFromString(Challenge.serializer(), """{"id":"a","creatorID":"b","participantIDs":["b"],"kind":"points","start":"2026-01-01","end":"2026-01-07","createdAt":0}""")
        assertNull(old.repeats); assertEquals(old, old.roundOn("2026-05-01"))
    }
    @Test fun milesAndStepsShareOnlyTheirDays() {
        val p = plan(); for (ago in listOf(0, 4)) p.days.add(DayLog(date = day(-ago), workouts = mutableListOf(log("Run", 30).also { it.recordedMiles = 3.14 })))
        val c = challenge(Challenge.Kind.MILES, key(1)); val m = build(p, c, steps = mapOf(key(0) to 9000)); assertEquals(mapOf(key(0) to 3.14), m.miles); assertNull(m.steps); assertNull(m.workouts); assertEquals("3.1", c.kind.scoreText(c.score(m)))
        val s = challenge(Challenge.Kind.STEPS, key(1)); val st = build(p, s, steps = mapOf(key(0) to 9000, key(1) to 500, key(3) to 7000), sharing = StatusBuilder.Sharing(badges = listOf("streak7", "lost10")))
        assertEquals(9500, s.score(st)); assertEquals(2, st.steps!!.size); assertNull(st.miles); assertEquals(listOf("streak7"), st.milestones)
    }
    @Test fun pairStreaks() {
        val five = days(1..5); val mine = five + (key(6) to 0.0)
        assertEquals(5, PairStreak.update(null, mine, five, today)?.days); assertNull(PairStreak.update(null, mine + (key(1) to .5), five, today))
        val window = days(0..34); assertEquals(51, PairStreak.update(PairStreak(key(50), key(1)), window, window, today)?.days); assertEquals(35, PairStreak.update(PairStreak(key(90), key(60)), window, window, today)?.days)
        val known = PairStreak(key(50), key(2)); val late = window - key(0) - key(1)
        assertEquals(known, PairStreak.update(known, window, late, today)); assertNull(PairStreak.update(known, window, late + (key(1) to 0.0), today))
    }
    @Test fun recapAndResults() {
        val sunday = LocalDate.parse("2026-03-15"); val people = listOf(Person("a", status("Ana", days(1..7, from = sunday) + days(8..14, .5, sunday))), Person("b", status("Ben", days(1..7, .5, sunday))))
        val r = WeeklyRecap.build(people, emptyList(), sunday)!!; assertEquals(WeeklyRecap.Line("a", "Ana", 700), r.top); assertEquals(WeeklyRecap.Line("a", "Ana", 350), r.improved)
        assertEquals(r, WeeklyRecap.build(people, emptyList(), sunday.plusDays(1))); assertNull(WeeklyRecap.build(people, emptyList(), sunday.plusDays(2)))
        val all = listOf(Person("me", status("Me", days(0..34))), Person("f", status("Riley", days(0..34))))
        assertEquals("You and Riley", ChallengeResult.of(challenge(Challenge.Kind.POINTS, key(8), key(2)), all, key(0))?.winners("me"))
        assertNull(ChallengeResult.of(challenge(Challenge.Kind.POINTS, key(1)), all, key(0))); assertNull(ChallengeResult.of(challenge(Challenge.Kind.POINTS, key(40), key(34)), all, key(0)))
    }
    @Test fun feed() {
        val open = listOf(SharedGoal("water", .5, false)); val hist = mapOf(key(0) to 1.0, key(1) to 1.0, key(2) to .75, key(20) to 1.0)
        val riley = status("Riley", hist, open).copy(moments = listOf(FeedMoment("w", "workout", tc.now().minusSeconds(60), "Push", 50, "strength"), FeedMoment("x", "something newer", tc.now())))
        val win = ChallengeResult("c", "Most steps", key(9), key(3), listOf("r"), listOf("Riley"), "9 steps"); val post = PostRecord(FeedPost("p", "Hello", tc.now().minusSeconds(30), false))
        fun ids(s: FriendStatus = riley, hidden: Set<String> = emptySet()) = FeedItem.build(listOf(Person("r", s)), mapOf("r" to listOf(post), "stranger" to listOf(post)), listOf(win), hidden, tc).map { it.id }
        assertEquals(listOf("r|post-p", "r|w", "r|goals-${key(1)}", "r|win-c|${key(9)}"), ids()); assertEquals(3, ids(hidden = setOf("r|w")).size)
        assertTrue("r|goals-${key(0)}" in ids(riley.copy(goals = listOf(SharedGoal("water", 1.0, true))))); assertFalse(ids(riley.copy(goals = emptyList())).any { "goals" in it })
        assertEquals(listOf("streak-21-${key(2)}", "streak-14-${key(9)}"), StatusBuilder.moments(plan(0), 23, emptyList(), emptyMap(), null, tc).map { it.id })
        val p = plan(30); for (ago in listOf(0, 1, 3)) p.days.add(DayLog(date = day(-ago), workouts = mutableListOf(WorkoutLog(name = "Run $ago", minutes = 30, startHour = 8, startMinute = 0, createdAt = tc.at(day(-ago), 510)))))
        fun shared(since: Instant?) = StatusBuilder.moments(p, null, emptyList(), emptyMap(), since, tc).map { it.name }
        assertEquals(emptyList<String>(), shared(null)); assertEquals(listOf("Run 0", "Run 1"), shared(tc.startOfDay(day(-1)))); assertEquals(emptyList<String>(), shared(tc.now()))
    }
    @Test fun sentWorkouts() {
        val preset = WorkoutPreset(name = "Push", notes = "knee hurts", createdAt = tc.now()).also { it.exercises.add(PresetExercise(name = "Bench Press", sets = 4, reps = 6, weightLbs = 185.0)) }
        val sent = SharedWorkout.of(preset, false, false); assertNull(sent.exercises[0].weightLbs); assertNull(sent.notes); assertEquals(185.0, SharedWorkout.of(preset, true, true).exercises[0].weightLbs!!, 0.0)
        val p = plan(); p.presets.add(preset); assertEquals("Push (Riley)", p.addSharedWorkout(sent, "Riley", tc.now()).name); assertEquals("Push (Riley 2)", p.addSharedWorkout(sent, "Riley", tc.now()).name); assertEquals(4, p.presets.last().exercises[0].sets)
    }
    private fun names(p: Plan, n: Int) = p.sessions(day(n), zone).map { it.name }.sorted()
    @Test fun friendSessionsJoinTheDay() {
        val p = plan(); p.schedule.add(WorkoutScheduleEntry(weekday = today.swiftWeekday, name = "Leg Day", minutes = 45, hour = 7))
        val o = FriendOffer("o", "f", "Riley", listOf("me"), tc.now(), "Ride", 60, "cardio", "moderate", startsAt = tc.at(today, 18 * 60 + 30))
        repeat(2) { p.planSession(o, o.startsAt!!, tc, with = "With Riley") }
        assertEquals(listOf("Leg Day", "Ride"), names(p, 0)); assertFalse(p.plannedSession("o")!!.isImported)
        p.pushBack(today, ScheduleShift.DAY, tc); assertEquals(listOf("Ride"), names(p, 0)); assertEquals(listOf("Leg Day"), names(p, 1))
        assertTrue(o.isCurrent(o.startsAt!!.plusSeconds(600))); assertFalse(o.isCurrent(o.startsAt!!.plusSeconds(4000))); assertFalse(o.copy(startsAt = null).isCurrent(tc.now().plusSeconds(31 * 86400L)))
    }

    private fun session(id: String, n: Int, name: String = "Tempo Run", rev: Int = 1) = CoachSession(id, day(n).toString(), name, 40, 6, 30, "cardio", "hard", "Hold 7:30s", rev = rev)
    private fun gym() = plan(40).also { it.schedule.add(WorkoutScheduleEntry(weekday = day(1).swiftWeekday, name = "Gym", minutes = 45)) }
    private fun Plan.coachs(n: Int) = sessions(day(n), zone).first { it.fromCoach }

    @Test fun coachsPlanJoinsTheCalendar() {
        val p = gym(); val list = listOf(session("a", 1), session("b", 2, "Long Run")); var applied = p.applyCoach(list, "Riley", emptyMap(), tc)
        assertEquals(listOf("Gym", "Tempo Run"), names(p, 1)); assertEquals(listOf("Long Run"), names(p, 2)); assertEquals("Riley", p.coachs(1).sourceName); assertEquals("Hold 7:30s", p.coachs(1).details)
        applied = p.applyCoach(list, "Riley", applied, tc); assertEquals(2, p.plannedWorkouts.size)
        applied = p.applyCoach(listOf(session("a", 3, "Threshold Run", 2)), "Riley", applied, tc)
        assertEquals(listOf("Gym"), names(p, 1)); assertEquals(emptyList<String>(), names(p, 2)); assertEquals(listOf("Threshold Run"), names(p, 3)); assertEquals(mapOf("a" to 2), applied)
    }
    @Test fun whatThePersonDecidedStands() {
        val p = gym(); val list = listOf(session("a", 1), session("b", 2)); var applied = p.applyCoach(list, "Riley", emptyMap(), tc)
        assertTrue(p.move(p.coachs(1), day(1), day(4), tc)); p.plannedWorkouts.removeAll { it.externalID == "coach-b" }
        applied = p.applyCoach(list, "Riley", applied, tc); assertEquals(listOf("Tempo Run"), names(p, 4)); assertEquals(emptyList<String>(), names(p, 2))
        p.applyCoach(listOf(session("a", 5, rev = 2), session("b", 2)), "Riley", applied, tc); assertEquals(listOf("Tempo Run"), names(p, 5)); assertEquals(emptyList<String>(), names(p, 4))
    }
    @Test fun doneAndPastSessionsAreLeftAlone() {
        val p = gym(); val log = DayLog(date = today).also { p.days.add(it) }; var applied = p.applyCoach(listOf(session("a", 0), session("old", -2)), "Riley", emptyMap(), tc)
        assertEquals(emptyList<String>(), names(p, -2)); log.setCheckedOff(p.coachs(0), true, tc.now())
        applied = p.applyCoach(listOf(session("a", 3, rev = 2)), "Riley", applied, tc); assertEquals(today, p.plannedWorkouts.single().date)
        p.applyCoach(emptyList(), "Riley", applied, tc); assertEquals(1, p.plannedWorkouts.size)
    }
    @Test fun endingCoaching() {
        val p = gym(); p.applyCoach(listOf(session("a", 1), session("b", 2)), "Riley", emptyMap(), tc); p.endCoaching(true, tc)
        assertEquals(listOf("Gym", "Tempo Run"), names(p, 1)); assertFalse(p.plannedWorkouts.any { it.isFromCoach })
        p.applyCoach(listOf(session("c", 3)), "Riley", emptyMap(), tc); p.endCoaching(false, tc); assertEquals(emptyList<String>(), names(p, 3)); assertEquals(listOf("Tempo Run"), names(p, 2))
    }
    @Test fun theReport() {
        val p = gym(); val log = DayLog(date = today).also { p.days.add(it) }; val applied = p.applyCoach(listOf(session("a", 0), session("b", 1)), "Riley", emptyMap(), tc); log.setCheckedOff(p.coachs(0), true, tc.now())
        log.workouts[0].apply { effort = 8; effortNote = "Hot"; recordedMiles = 5.2; recordedHeartRate = 171; recordedCalories = 512; repeat(2) { sets.add(SetLog(exerciseName = "Squat", setIndex = it, reps = 8, weightLbs = 155.0, createdAt = tc.now())) } }
        log.workouts.add(log("Bench", 30, 20).also { it.category = WorkoutCategory.STRENGTH; it.sets.add(SetLog(exerciseName = "Bench", reps = 5, weightLbs = 999.0, createdAt = tc.now())) })
        log.foods.add(FoodLog(name = "Oats", calories = 321, proteinGrams = 11, meal = Meal.BREAKFAST, createdAt = tc.now()))
        val g = SteadyGraph(profile, p); fun report(s: CoachShares) = buildReport(g, applied, s, mapOf(today to 7.25), tc)
        val r = report(CoachShares()); val now = r.days.first { it.day == key(0) }; val tempo = now.sessions.first { it.coachID == "a" }
        assertEquals("done", tempo.state); assertEquals(TrainingReport.Result(40, 5.2, List(2) { TrainingReport.Lift("Squat", 8, 155.0) }, 8, "Hot"), tempo.result); assertEquals(listOf("Squat 8, 8 @ 155 lb"), tempo.result!!.liftLines)
        now.sessions.first { it.name == "Bench" }.let { assertNull(it.coachID); assertNull(it.result) }; assertEquals(listOf("Gym", "Tempo Run"), r.days.first { it.day == day(1).toString() }.sessions.map { it.name }.sorted())
        val text = json.encodeToString(TrainingReport.serializer(), r); for (s in listOf("999", "171", "512", "321", "Oats", "7.3", "eaten", "sleep", "planned\":[")) assertFalse("$s was sent", text.contains(s))
        val more = report(CoachShares(meals = true, food = true, sleep = true)); assertEquals(321, more.eaten!!.single().foods.single().calories); assertEquals(7.3, more.sleep!!.getValue(key(0)), 0.0); assertEquals(emptyList<Any>(), more.planned)
    }
    @Test fun theCoachsNewerChangesShowOnTop() {
        val p = gym(); val applied = p.applyCoach(listOf(session("a", 1), session("b", 2), session("c", 2, "Bike")), "Riley", emptyMap(), tc); assertTrue(p.move(p.sessions(day(2), zone).first { it.name == "Bike" }, day(2), day(4), tc))
        val r = buildReport(SteadyGraph(profile, p), applied, CoachShares(), emptyMap(), tc); val mine = listOf(session("a", 3, rev = 2), session("c", 2, "Bike"), session("d", 1, "Swim"))
        val d = CoachedDay.build((1..4).map(::day), r, mine)
        assertEquals(listOf(listOf("Swim", "Gym"), emptyList(), listOf("Tempo Run"), listOf("Bike")), d.map { x -> x.items.map { it.session.name } })
        assertTrue(d[2].items[0].pending); assertFalse(d[3].items[0].pending); assertEquals(day(4).toString(), d[3].items[0].mine?.day); assertNull(d[0].items.first { it.session.name == "Gym" }.mine)
        assertEquals(1, CoachedDay.build(listOf(day(3)), null, mine)[0].items.size)
        assertNull(coachChanges(listOf(session("a", 1)), listOf(session("a", 1)))); assertEquals("2 added, 1 changed, 1 removed", coachChanges(listOf(session("a", 1), session("b", 1)), listOf(session("a", 2, rev = 2), session("c", 1), session("d", 1))))
    }
    @Test fun coachsExercisesFollowUntilEdited() {
        val p = plan(); fun sent(n: Int) = SharedWorkout("Lower", 50, false, "strength", exercises = listOf(SharedWorkout.Exercise("Squat", n, 5))).makePreset(now = tc.now())
        p.takeCoachWorkout(sent(3)); p.takeCoachWorkout(sent(4)); assertEquals(1, p.presets.size); assertEquals(4, p.preset("lower")!!.exercises[0].sets)
        p.preset("Lower")!!.exercises[0].sets = 6; p.takeCoachWorkout(sent(2)); assertEquals(6, p.preset("Lower")!!.exercises[0].sets)
    }
}
