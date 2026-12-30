package com.hunter.steady.domain

import kotlinx.serialization.Serializable
import java.time.LocalDate
import kotlin.math.pow

// Port of Shared/RaceEngine.swift. Training for a race: how many weeks there are, what each one holds, and whether that's
// enough. Nothing here reads or writes the plan; RacePlan.kt does. The published guidance behind the numbers is in the iOS
// repo's docs/race-training.md.

enum class RaceDistance(
    val label: String, val miles: Double,
    /** Easing off, race week included. */ val taperWeeks: Int,
    /** The length of a usual plan, in weeks. */ val usualWeeks: Int,
    /** The fewest weeks for someone new to running, whatever the sums allow. */ val weeksFromScratch: Int,
    /** The long run to have done before the race. */ val readyMiles: Double,
    /** The longest long run Steady writes, and how long it may take. */ val longRunCap: Double, val longRunMinutes: Double,
    /** Where the weeks stop growing, for someone who wants to finish. */ val weeklyCap: Double,
) {
    FIVE_K("5K", 3.107, 1, 8, 8, 2.5, 5.0, 150.0, 15.0),
    TEN_K("10K", 6.214, 1, 10, 12, 4.5, 8.0, 150.0, 20.0),
    HALF("Half marathon", 13.109, 2, 14, 21, 9.0, 12.0, 150.0, 28.0),
    MARATHON("Marathon", 26.219, 3, 18, 28, 15.0, 20.0, 180.0, 40.0);
    val isShort get() = this == FIVE_K || this == TEN_K
}

enum class RacePhase(val label: String, val line: String) {
    BASE("Base", "Easy running, a little more each week."),
    BUILD("Build", "Longer runs, and some faster ones."),
    PEAK("Peak", "Your biggest weeks. Eat and sleep for them."),
    TAPER("Taper", "Less running, so you start the race rested."),
}

@Serializable
data class RacePastWeek(@Serializable(with = LocalDateSerializer::class) val start: LocalDate, val phase: RacePhase, val miles: Double)

/** The race, and where the person is starting from. Kept on the plan as JSON. */
@Serializable
data class RaceGoal(
    val distance: RaceDistance = RaceDistance.FIVE_K,
    @Serializable(with = LocalDateSerializer::class) val day: LocalDate,
    /** When it starts, in minutes of the day. */
    val startsAt: Int = 8 * 60,
    /** Null to finish. */
    val goalSeconds: Int? = null,
    val daysPerWeek: Int = 4,
    /** 1 is Sunday. */
    val longRunDay: Int = 7,
    /** Running now: miles in a usual week, and the longest lately. */
    val weeklyMiles: Double = 0.0, val longestMiles: Double = 0.0,
    /** Minutes a mile on easy days, when recorded runs say. */
    val easyPace: Double? = null,
    /** The plan is worked out from here on. */
    @Serializable(with = LocalDateSerializer::class) val start: LocalDate,
    /** When runs are put on the plan, in minutes of the day. */
    val runMinutes: Int = 7 * 60,
    /** Off when the runs come from a calendar. */
    val writesRuns: Boolean = true,
    /** Weeks finished before the plan was last worked out again. */
    val past: List<RacePastWeek> = emptyList(),
    /** Weekly sessions written out beside a run, or moved for one, as [RaceEngine.fingerprint] had them. */
    val broughtAlong: List<String> = emptyList(),
    /** Where on the way from run/walk to running they are, once under way. */
    val runWalkStep: Int? = null,
) {
    /** Run/walk to begin with. */
    val isNewRunner get() = runWalkStep != null || longestMiles < 3
    val title get() = distance.label
}

data class RaceRun(val kind: Kind, val date: LocalDate, val name: String, val minutes: Int, val miles: Double, val intensity: WorkoutIntensity, val details: String) {
    enum class Kind { EASY, LONG, TEMPO, INTERVALS, PACE, RACE }
    val isHard get() = kind == Kind.TEMPO || kind == Kind.INTERVALS || kind == Kind.PACE
}

/** Seven days, the last week's ending on race day. */
data class RaceWeek(val start: LocalDate, val end: LocalDate, val phase: RacePhase, /** About every fourth, to recover. */ val isEasier: Boolean = false,
                    /** Without the race itself. */ val miles: Double, val longMiles: Double, val runs: List<RaceRun> = emptyList()) {
    operator fun contains(day: LocalDate) = day in start..end
}

object RaceEngine {
    data class Load(val phase: RacePhase, val miles: Double, val long: Double, val isEasier: Boolean = false)

    // MARK: Pace

    /** Minutes a mile on an easy day: recorded, or guessed from the goal. */
    fun easyPace(goal: RaceGoal): Double {
        goal.easyPace?.takeIf { it in 5.0..20.0 }?.let { return it }
        // Easy running is a good quarter slower than 10K pace. Riegel's formula puts the goal on that distance.
        goal.goalSeconds?.let { s ->
            val tenK = s / 60.0 * (RaceDistance.TEN_K.miles / goal.distance.miles).pow(1.06) / RaceDistance.TEN_K.miles
            return minOf(16.0, maxOf(6.0, tenK * 1.28))
        }
        return if (goal.isNewRunner) 13.5 else 11.0
    }

    /** How long the race is likely to take, in minutes. */
    fun raceMinutes(goal: RaceGoal): Double {
        goal.goalSeconds?.let { return it / 60.0 }
        val share = when (goal.distance) { RaceDistance.FIVE_K -> 0.9; RaceDistance.TEN_K -> 0.93; RaceDistance.HALF -> 0.97; RaceDistance.MARATHON -> 1.03 }
        return easyPace(goal) * goal.distance.miles * share
    }

    // MARK: Size of each week

    fun longCap(goal: RaceGoal): Double {
        val cap = minOf(goal.distance.longRunCap, goal.distance.longRunMinutes / easyPace(goal))
        // Someone running more than the race asks for keeps their long run.
        return maxOf(cap, minOf(goal.longestMiles, goal.weeklyMiles * 0.3))
    }

    private fun longShare(days: Int) = when { days <= 3 -> 0.55; days == 4 -> 0.5; days == 5 -> 0.45; else -> 0.4 }

    /** About a tenth a week. A tenth of very little is nothing, so small weeks grow by a mile and a half, and never by more than a quarter. */
    fun grown(week: Double) = week + maxOf(week * 0.1, minOf(1.5, week * 0.25))
    /** A tenth past the longest lately, or half a mile while that's more. */
    fun grownLong(long: Double) = long + maxOf(long * 0.1, 0.5)

    /** Each week's size, for a plan this many weeks long. */
    fun loads(goal: RaceGoal, weeksLong: Int): List<Load> {
        val weeks = maxOf(1, weeksLong)
        val taper = if (weeks >= 8) goal.distance.taperWeeks else minOf(goal.distance.taperWeeks, maxOf(1, weeks / 3))
        val before = weeks - taper
        val peak = when { before >= 8 -> 3; before >= 5 -> 2; before >= 3 -> 1; else -> 0 }
        val base = (before - peak + 1) / 2

        val share = longShare(goal.daysPerWeek)
        var miles = maxOf(goal.weeklyMiles, goal.daysPerWeek * 1.5)
        val cap = maxOf(miles, goal.distance.weeklyCap * (if (goal.goalSeconds == null) 1.0 else 1.25))
        val longest = longCap(goal)
        var long = minOf(maxOf(goal.longestMiles, 1.5), miles * share, longest)

        val out = mutableListOf<Load>()
        for (i in 0 until before) {
            val phase = when { i < base -> RacePhase.BASE; i < before - peak -> RacePhase.BUILD; else -> RacePhase.PEAK }
            // Counted back from the taper, so it's never the last big week.
            if (i > 0 && (before - 1 - i) % 4 == 3) { out.add(Load(phase, miles * 0.75, long * 0.75, true)); continue }
            if (i > 0) {
                miles = minOf(cap, grown(miles))
                long = maxOf(long, minOf(longest, grownLong(long), miles * share))
            }
            out.add(Load(phase, miles, long))
        }
        for (left in taper downTo 1) {
            val (week, run) = when (left) { 1 -> (if (taper == 1) 0.5 else 0.4) to 0.0; 2 -> 0.55 to (if (taper == 3) 0.4 else 0.6); else -> 0.7 to 0.6 }
            out.add(Load(RacePhase.TAPER, miles * week, long * run))
        }
        return out
    }

    // MARK: Is there time?

    enum class Fit { TOO_SOON, TIGHT, READY }

    fun fit(goal: RaceGoal, weeks: Int): Fit {
        val reach = maxOf(goal.longestMiles, loads(goal, weeks).maxOfOrNull { it.long } ?: 0.0)
        val ready = minOf(goal.distance.readyMiles, longCap(goal))
        val fewest = if (goal.longestMiles < 3 && goal.runWalkStep == null) goal.distance.weeksFromScratch else 0
        if (reach >= ready - 0.01 && weeks >= fewest) return Fit.READY
        return if (reach >= ready * 0.75 && weeks * 4 >= fewest * 3) Fit.TIGHT else Fit.TOO_SOON
    }

    /** Whole weeks from a day to the race, race day included. */
    fun weeks(from: LocalDate, to: RaceGoal): Int = maxOf(0, from.daysTo(to.day) + 1) / 7

    fun weeksNeeded(goal: RaceGoal): Int = (1..52).firstOrNull { fit(goal, it) == Fit.READY } ?: 52

    data class Check(val fit: Fit, /** The longest race there is time for, when this one is too close. */ val instead: RaceDistance? = null,
                     /** The first day there's time for this one. */ val from: LocalDate? = null, val longest: Double)

    fun check(goal: RaceGoal, today: LocalDate): Check {
        val have = weeks(today, goal)
        val fit = fit(goal, have)
        val longest = maxOf(goal.longestMiles, loads(goal, have).maxOfOrNull { it.long } ?: 0.0)
        if (fit == Fit.READY) return Check(fit, longest = longest)
        val shorter = RaceDistance.entries.reversed().filter { it.miles < goal.distance.miles }.firstOrNull { fit(goal.copy(distance = it, goalSeconds = null), have) == Fit.READY }
        return Check(fit, shorter, today.plusDays(weeksNeeded(goal) * 7L - 1), longest)
    }

    // MARK: The weeks

    /** From `goal.start` to the race. A race a long way off has nothing to follow yet, so the first of these can be later than the start. */
    fun weeks(goal: RaceGoal): List<RaceWeek> {
        val days = goal.start.daysTo(goal.day)
        if (days < 0) return emptyList()
        val longest = maxOf(goal.distance.usualWeeks, minOf(40, weeksNeeded(goal) + 1))
        val count = minOf(days / 7 + 1, longest)
        return loads(goal, count).mapIndexed { i, load ->
            val end = goal.day.minusDays(7L * (count - 1 - i)); val first = end.minusDays(6)
            val week = RaceWeek(first, end, load.phase, load.isEasier, load.miles, load.long)
            val runs = runs(goal, week, i, count).filter { it.date >= goal.start }
            week.copy(runs = runs, miles = if (first >= goal.start) runs.filter { it.kind != RaceRun.Kind.RACE }.sumOf { it.miles } else load.miles)
        }
    }

    /** Days after the long run. Never the day before it, so legs are fresh. */
    private fun pattern(days: Int) = when { days <= 3 -> listOf(0, 3, 5); days == 4 -> listOf(0, 2, 3, 5); days == 5 -> listOf(0, 2, 3, 4, 5); else -> listOf(0, 1, 2, 3, 4, 5) }

    private fun runs(goal: RaceGoal, week: RaceWeek, index: Int, count: Int): List<RaceRun> {
        val dates = (0L..6L).map { week.start.plusDays(it) }
        fun after(d: LocalDate) = (d.swiftWeekday - goal.longRunDay + 7) % 7
        val slots = pattern(goal.daysPerWeek)
        val pace = easyPace(goal)
        val isRaceWeek = index == count - 1
        // The two days before a race are for rest.
        val open = dates.filter { after(it) in slots && (!isRaceWeek || it.daysTo(goal.day) >= 3) }

        val out = mutableListOf<RaceRun>()
        var left = week.miles; var others = open
        val longDay = if (isRaceWeek) null else open.firstOrNull { after(it) == 0 }
        if (longDay != null) { out.add(long(goal, longDay, week.longMiles, pace, index)); left -= week.longMiles; others = others - longDay }
        if (others.isEmpty()) return out + (if (isRaceWeek) listOf(race(goal)) else emptyList())

        val longest = if (isRaceWeek) 45.0 else minOf(90.0, maxOf(30.0, (if (week.longMiles > 0) week.longMiles else left) * pace))
        // A hard run takes 35 minutes or more; the easy ones share what's left, so the week stays its size. Too small a week has none.
        val time = left * pace; val share = time / others.size
        val hard = if (share < 28) emptyList() else hardDays(goal, week, index, isRaceWeek, others, ::after)
        val hardMinutes = minOf(if (isRaceWeek) 45.0 else 75.0, maxOf(35.0, share))
        val easyDays = maxOf(1, others.size - hard.size)
        val minutes = minOf(longest, maxOf(20.0, (time - hardMinutes * hard.size) / easyDays))
        for (day in others) {
            val n = hard.indexOf(day)
            out.add(if (n >= 0) quality(goal, day, hardMinutes, pace, week.phase, index + n, isRaceWeek)
                else easy(goal, day, minutes, pace, index, strides = goal.goalSeconds != null && week.phase == RacePhase.BASE && after(day) == 3))
        }
        if (isRaceWeek) out.add(race(goal))
        return out.sortedBy { it.date }
    }

    private fun hardDays(goal: RaceGoal, week: RaceWeek, index: Int, isRaceWeek: Boolean, open: List<LocalDate>, after: (LocalDate) -> Int): List<LocalDate> {
        if (week.phase == RacePhase.BASE || week.isEasier || runWalk(goal, index) != null) return emptyList()
        if (isRaceWeek) return open.filter { it.daysTo(goal.day) in 3..5 }.take(1)
        val two = goal.daysPerWeek >= 5 && goal.goalSeconds != null && week.miles >= 25 && week.phase != RacePhase.TAPER
        return open.filter { after(it) in (if (two) listOf(2, 4) else listOf(3)) }
    }

    // MARK: One run

    private val steps = listOf(1 to 2, 2 to 2, 3 to 2, 4 to 1, 5 to 1, 8 to 1)

    /** Minutes of running and walking, for someone building up to running all the way. Null once they are. */
    fun runWalk(goal: RaceGoal, index: Int, isLong: Boolean = false): Pair<Int, Int>? {
        if (!goal.isNewRunner) return null
        // Walk breaks stay on the long run, which is the one that's new.
        return steps.getOrNull(runWalkStep(goal, index)) ?: if (isLong) steps.last() else null
    }

    fun runWalkStep(goal: RaceGoal, index: Int) = index + (goal.runWalkStep ?: when { goal.longestMiles < 1 -> 0; goal.longestMiles < 2 -> 2; else -> 3 })

    private fun rounded(minutes: Double) = maxOf(20, (minutes / 5).roundToIntSwift() * 5)
    private fun tidy(miles: Double) = (miles * 10).swiftRounded() / 10

    private fun easy(goal: RaceGoal, day: LocalDate, minutes: Double, pace: Double, index: Int, strides: Boolean): RaceRun {
        val m = rounded(minutes)
        fun run(name: String, details: String) = RaceRun(RaceRun.Kind.EASY, day, name, m, tidy(m / pace), WorkoutIntensity.EASY, details)
        runWalk(goal, index)?.let { (r, w) -> return run("Easy Run/Walk", "$r min run / $w min walk for $m min.\nSlow enough to talk the whole way.") }
        if (strides && m >= 30) return run("Easy Run with Strides", "- ${m - 8}m easy\n\n4x\n- 20s quick and relaxed\n- 100s easy jog")
        return run("Easy Run", "Slow enough to talk the whole way.")
    }

    private fun long(goal: RaceGoal, day: LocalDate, miles: Double, pace: Double, index: Int): RaceRun {
        val m = rounded(miles * pace)
        val practice = if (m >= 75 && raceMinutes(goal) >= 75)
            "\nPractice for race day: the breakfast you'll have, and ${RaceFood.perHourText(raceMinutes(goal))} of carbs an hour." else ""
        runWalk(goal, index, isLong = true)?.let { (r, w) ->
            return RaceRun(RaceRun.Kind.LONG, day, "Long Run/Walk", m, tidy(miles), WorkoutIntensity.EASY,
                "$r min run / $w min walk for $m min.\nEasy. The time on your feet is the point.$practice")
        }
        return RaceRun(RaceRun.Kind.LONG, day, "Long Run", m, tidy(miles), if (m >= 100) WorkoutIntensity.MODERATE else WorkoutIntensity.EASY,
            "Easy. The time on your feet is the point.$practice")
    }

    private fun quality(goal: RaceGoal, day: LocalDate, minutes: Double, pace: Double, phase: RacePhase, index: Int, isRaceWeek: Boolean): RaceRun {
        val m = minOf(75, maxOf(35, rounded(minutes)))
        val short = goal.distance.isShort
        val kind = if (phase == RacePhase.BUILD) (if (short && goal.goalSeconds != null && index % 2 == 0) RaceRun.Kind.INTERVALS else RaceRun.Kind.TEMPO) else RaceRun.Kind.PACE
        // Work and rest, in minutes, and the most rounds of it.
        val (work, rest, most) = when (kind) {
            RaceRun.Kind.INTERVALS -> Triple(3, 2, 6)
            RaceRun.Kind.PACE -> if (isRaceWeek) Triple(3, 2, 3) else if (short) Triple(5, 2, 4) else Triple(10, 2, 4)
            else -> Triple(10, 3, 3)
        }
        val rounds = maxOf(1, minOf(most, (m - 20) / (work + rest)))
        val warm = m - 10 - rounds * (work + rest)
        val (name, effort) = when (kind) {
            RaceRun.Kind.INTERVALS -> "Interval Run" to "hard, a few words at a time"
            RaceRun.Kind.PACE -> "Race-Pace Run" to (if (goal.goalSeconds == null) "the effort you'll race at" else "goal pace")
            else -> "Tempo Run" to "comfortably hard, short sentences"
        }
        return RaceRun(kind, day, name, m, tidy(m / pace),
            if (goal.goalSeconds == null || (kind == RaceRun.Kind.PACE && isRaceWeek)) WorkoutIntensity.MODERATE else WorkoutIntensity.HARD,
            "- ${warm}m easy\n\n${rounds}x\n- ${work}m $effort\n- ${rest}m easy jog\n\n- 10m easy")
    }

    fun raceName(d: RaceDistance) = "Race Day: " + if (d.isShort) "${d.label} Run" else d.label

    private fun race(goal: RaceGoal) = RaceRun(RaceRun.Kind.RACE, goal.day, raceName(goal.distance), maxOf(15, raceMinutes(goal).roundToIntSwift()),
        goal.distance.miles, WorkoutIntensity.HARD, "Start slower than feels right.")

    // MARK: Knowing its own

    /** A session's content, the same in every launch. One that no longer matches has been moved or edited, and belongs to the person. */
    fun fingerprint(date: LocalDate, name: String, minutes: Int, hour: Int, minute: Int, category: WorkoutCategory, intensity: WorkoutIntensity, details: String?, miles: Double?): String {
        val text = listOf(name, "$minutes", "$hour:$minute", category.raw, intensity.raw, details ?: "", miles?.let { "${(it * 1000).roundToIntSwift()}" } ?: "").joinToString("|")
        var hash = 14_695_981_039_346_656_037uL
        for (b in text.encodeToByteArray()) hash = (hash xor b.toUByte().toULong()) * 1_099_511_628_211uL
        return "race-$date-${hash.toString(36)}"
    }
}
