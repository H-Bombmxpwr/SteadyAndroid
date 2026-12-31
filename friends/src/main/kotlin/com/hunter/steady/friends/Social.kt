package com.hunter.steady.friends

import com.hunter.steady.domain.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// Worked out from what friends share. Port of the iPhone's Social.swift, SocialFeed.swift and SocialTraining.swift, so
// both phones show the same standings.

data class Person(val id: String, val status: FriendStatus)

private fun rounded(v: Double) = (v * 1000).swiftRounded() / 1000
private const val CLOSED = 0.999

/** What friends hear about, and nothing they don't: never weight, calories or food. */
object StatusBuilder {
    class Sharing(val goals: Boolean = true, val streak: Boolean = true, val badges: List<String> = emptyList(), val badgeDates: Map<String, LocalDate> = emptyMap(), val workoutsSince: Instant? = null)

    fun build(plan: Plan, profile: UserProfile, name: String, sharing: Sharing, tc: TimeContext, challenges: List<Challenge> = emptyList(), myID: String? = null, steps: Map<String, Int> = emptyMap()): FriendStatus {
        val today = tc.today(); val byDate = plan.days.associateBy { it.date }; val book = TargetBook(profile, plan, tc)
        val goals = if (!sharing.goals) emptyList() else byDate[today]?.let { day -> CalorieEngine.goalProgress(day, plan, book.targets(today), tc).map { SharedGoal(it.goal.raw, rounded(it.progress), it.met) } }
            ?: plan.enabledGoals.filter { it != DailyGoal.WORKOUT || plan.isWorkoutScheduled(today, tc.zone) }.filter { it != DailyGoal.SUPPLEMENTS || plan.supplementsDue(today).isNotEmpty() }.map { SharedGoal(it.raw, 0.0, false) }

        val history = linkedMapOf<String, Double>()
        for (ago in 0 until FriendStatus.HISTORY_DAYS) {
            val date = today.minusDays(ago.toLong()); if (date < plan.historyStart) break
            val day = byDate[date]
            // An unlogged day scores zero rather than "nothing asked".
            history[date.toString()] = if (day == null || !day.hasActivity) 0.0 else rounded(CalorieEngine.completionFraction(day, plan, book.targets(date), tc))
        }
        val streak = if (sharing.streak) CalorieEngine.streakStats(plan, book, tc).current else null
        val badges = sharing.badges.filter { !it.startsWith("lost") }.sorted()
        // A streak's moment is dated from now; to the day is enough, and doesn't look like news every time.
        val moments = moments(plan, streak, badges, sharing.badgeDates, sharing.workoutsSince, tc).map { m -> if (m.kind == FeedMoment.WORKOUT) m else m.copy(at = tc.at(tc.dayOf(m.at), 12 * 60)) }

        // Workout numbers only for challenges I'm in that are running, or finished within the week so the standings hold.
        val key = today.toString(); val grace = today.minusDays(7).toString()
        val mine = challenges.flatMap { it.recentRounds(key) }.filter { it.kind.isWorkout && myID in it.participantIDs && it.end >= grace && it.start <= key }
        val days = mine.flatMap { it.days }.toSet()
        val inPlay = plan.days.filter { it.date.toString() in days }
        val totals = if (mine.none { it.kind in setOf(Challenge.Kind.WORKOUT_MINUTES, Challenge.Kind.WORKOUT_COUNT, Challenge.Kind.VOLUME) }) null
            else inPlay.associate { d -> d.date.toString() to WorkoutDay(d.workoutMinutes, d.workouts.size, d.workouts.flatMap { it.sets }.sumOf { it.reps * (it.weightLbs ?: 0.0) }) }
        val exercises = mine.filter { it.kind == Challenge.Kind.LIFT_PR }.mapNotNull { it.exercise?.lowercase() }.toSet()
        val lifts = if (exercises.isEmpty()) null else buildMap<String, MutableMap<String, Double>> {
            for (d in inPlay) for (set in d.workouts.flatMap { it.sets }) { val ex = set.exerciseName.lowercase(); val w = set.weightLbs ?: continue
                if (ex in exercises && w > 0) getOrPut(ex) { mutableMapOf() }.merge(d.date.toString(), w, ::maxOf) }
        }
        fun daysOf(kind: Challenge.Kind) = mine.filter { it.kind == kind }.flatMap { it.days }.toSet()
        val mileDays = daysOf(Challenge.Kind.MILES); val stepDays = daysOf(Challenge.Kind.STEPS)
        val miles = if (mileDays.isEmpty()) null else plan.days.filter { it.date.toString() in mileDays }.associate { d -> d.date.toString() to (d.workouts.sumOf { it.recordedMiles ?: 0.0 } * 100).swiftRounded() / 100 }.filterValues { it > 0 }
        return FriendStatus(name, key, goals, streak, history, tc.now(), totals, lifts, miles, if (stepDays.isEmpty()) null else steps.filterKeys { it in stepDays },
            badges.ifEmpty { null }, moments.ifEmpty { null })
    }

    /** Two weeks of news. Nothing from before [workoutsSince], when sharing workouts was turned on, is ever included. */
    fun moments(plan: Plan, streak: Int?, badges: List<String>, badgeDates: Map<String, LocalDate>, workoutsSince: Instant?, tc: TimeContext): List<FeedMoment> {
        val now = tc.now(); val today = tc.today(); val oldest = today.minusDays(FeedMoment.KEEP_DAYS); val out = mutableListOf<FeedMoment>()
        if (streak != null) for (hit in STREAK_MILESTONES.filter { it <= streak }) {
            // Today counts only once it's closed, so this can land a day late, never early.
            val date = today.minusDays((streak - hit).toLong()); if (date < oldest) continue
            out += FeedMoment("streak-$hit-$date", FeedMoment.STREAK, now.minus((streak - hit).toLong(), ChronoUnit.DAYS), number = hit)
        }
        val tracked = plan.days.filter { it.hasActivity }.map { it.date }.sorted()
        for (b in badges) {
            val date = if (b.startsWith("tracked")) b.drop(7).toIntOrNull()?.let { tracked.getOrNull(it - 1) } else if (b.startsWith("streak")) null else badgeDates[b]
            if (date != null && date >= oldest && date <= today) out += FeedMoment("badge-$b", FeedMoment.BADGE, evening(date, tc), name = b)
        }
        if (workoutsSince != null) for (day in plan.days.filter { it.date >= oldest && it.date >= tc.dayOf(workoutsSince) }) for (log in day.workouts) {
            val at = tc.at(day.date, log.minutesOfDay(tc.zone)); if (at < workoutsSince && log.createdAt < workoutsSince) continue
            out += FeedMoment("workout-${log.createdAt.toEpochMilli()}", FeedMoment.WORKOUT, minOf(at, now), log.name, log.minutes, log.category.raw)
        }
        return out.sortedWith(compareByDescending<FeedMoment> { it.at }.thenByDescending { it.id })
    }
}

/** A day's news is placed at 9 in the evening, or now if it's not that late. */
internal fun evening(date: LocalDate, tc: TimeContext): Instant = minOf(tc.now(), tc.at(date, 21 * 60))

val STREAK_MILESTONES = listOf(7, 14, 21, 30, 50, 75, 100, 150, 200, 250, 300, 365, 500, 730, 1000)

/** What to tell friends, now that my status went from [old] to [new]. The first one is never news. */
fun news(old: FriendStatus?, new: FriendStatus, today: String): List<NewsBody> {
    if (old == null) return emptyList()
    val out = mutableListOf<NewsBody>()
    if (new.closedAllGoals(today) && !old.closedAllGoals(today)) out += NewsBody(new.name, NewsBody.CLOSED)
    val before = old.streak; val now = new.streak
    if (before != null && now != null && now > before) STREAK_MILESTONES.lastOrNull { it in (before + 1)..now }?.let { out += NewsBody(new.name, NewsBody.STREAK, it) }
    return out
}

data class LeaderboardEntry(val id: String, val name: String, val points: Int, val rank: Int)
object Leaderboard {
    /** Each day is worth 0 to 100: the share of that person's own goals they hit. */
    fun points(s: FriendStatus, days: List<String>) = days.sumOf { (s.history[it] ?: 0.0) * 100 }.roundToIntSwift()
    fun rank(people: List<Person>, days: List<String>): List<LeaderboardEntry> {
        val scored = people.map { Triple(it.id, it.status.name, points(it.status, days)) }.sortedWith(compareByDescending<Triple<String, String, Int>> { it.third }.thenBy { it.second })
        return scored.map { p -> LeaderboardEntry(p.first, p.second, p.third, scored.indexOfFirst { it.third == p.third } + 1) }
    }
}

// MARK: Challenges

@Serializable data class Challenge(val id: String, val creatorID: String, val participantIDs: List<String>, val kind: Kind, val start: String, val end: String, val createdAt: At,
                                   val exercise: String? = null, val repeats: Repeat? = null) {
    @Serializable enum class Kind(val label: String, val detail: String) {
        @SerialName("points") POINTS("Most goal points", "Each day earns up to 100 points for the share of your own goals you hit."),
        @SerialName("perfectDays") PERFECT_DAYS("Most perfect days", "A day counts only when every goal you track is closed."),
        @SerialName("workoutMinutes") WORKOUT_MINUTES("Most workout minutes", "Every minute of every workout you log counts."),
        @SerialName("workoutCount") WORKOUT_COUNT("Most workouts", "Each workout you log is a point."),
        @SerialName("volume") VOLUME("Most weight lifted", "Weight × reps, added up across every set you log."),
        @SerialName("liftPR") LIFT_PR("Lift PR", "Your heaviest set of one exercise during the challenge wins."),
        @SerialName("miles") MILES("Most distance", "Distance from workouts recorded by a watch or phone: runs, rides, walks, and swims."),
        @SerialName("steps") STEPS("Most steps", "Daily steps from Health Connect.");

        val isWorkout get() = this != POINTS && this != PERFECT_DAYS
        /** Nobody's numbers are shared until they join. */
        val asksToJoin get() = this == MILES || this == STEPS
        val unit get() = when (this) { POINTS -> "pts"; PERFECT_DAYS -> "days"; WORKOUT_MINUTES -> "min"; WORKOUT_COUNT -> "workouts"; VOLUME, LIFT_PR -> Units.weightUnit; MILES -> Units.distanceUnit; STEPS -> "steps" }
        /** Miles are scored in tenths, so close races aren't ties. */
        fun scoreText(score: Int) = when (this) {
            MILES -> Units.number(Units.shownDistance(score / 10.0))
            VOLUME, LIFT_PR -> Units.number(Units.shownWeight(score.toDouble()), 0..(if (this == LIFT_PR) 1 else 0))
            else -> "%,d".format(score)
        }
    }
    @Serializable enum class Repeat(val label: String) { @SerialName("weekly") WEEKLY("Every week"), @SerialName("monthly") MONTHLY("Every month") }

    /** Always counted from the first start, so one that began on the 31st doesn't drift. */
    private fun roundStart(n: Int): LocalDate? = DayKey.date(start)?.let { if (repeats == Repeat.WEEKLY) it.plusWeeks(n.toLong()) else it.plusMonths(n.toLong()) }
    private fun round(n: Int): Challenge? { if (n < 0) return null
        return copy(start = (roundStart(n) ?: return null).toString(), end = roundStart(n + 1)!!.minusDays(1).toString()) }
    private fun roundNumber(today: String): Int {
        val first = DayKey.date(start) ?: return 0; val now = DayKey.date(today) ?: return 0; if (now <= first) return 0
        var n = first.daysTo(now) / (if (repeats == Repeat.WEEKLY) 7 else 31)
        while (roundStart(n + 1)!! <= now) n++
        return n
    }
    /** The round being played, or the challenge itself when it doesn't repeat. */
    fun roundOn(today: String) = if (repeats == null) this else round(roundNumber(today)) ?: this
    fun recentRounds(today: String): List<Challenge> { if (repeats == null) return listOf(this); val n = roundNumber(today); return listOfNotNull(round(n), round(n - 1)) }

    val title get() = if (kind == Kind.LIFT_PR && exercise != null) "$exercise PR" else kind.label
    val days: List<String> get() { val s = DayKey.date(start) ?: return emptyList(); val e = DayKey.date(end) ?: return emptyList(); return DayKey.range(s, e) }
    fun isOver(today: String) = today > end
    fun hasStarted(today: String) = today >= start

    fun score(s: FriendStatus): Int = when (kind) {
        Kind.POINTS -> Leaderboard.points(s, days)
        Kind.PERFECT_DAYS -> days.count { (s.history[it] ?: 0.0) >= CLOSED }
        Kind.WORKOUT_MINUTES -> days.sumOf { s.workouts?.get(it)?.minutes ?: 0 }
        Kind.WORKOUT_COUNT -> days.sumOf { s.workouts?.get(it)?.sessions ?: 0 }
        Kind.VOLUME -> days.sumOf { s.workouts?.get(it)?.volume ?: 0.0 }.roundToIntSwift()
        Kind.LIFT_PR -> s.lifts?.get(exercise?.lowercase())?.let { by -> days.mapNotNull { by[it] }.maxOrNull()?.toInt() } ?: 0
        Kind.MILES -> (days.sumOf { s.miles?.get(it) ?: 0.0 } * 10).roundToIntSwift()
        Kind.STEPS -> days.sumOf { s.steps?.get(it) ?: 0 }
    }
    data class Standing(val id: String, val name: String, val score: Int)
    fun standings(people: List<Person>) = people.filter { it.id in participantIDs }.map { Standing(it.id, it.status.name, score(it.status)) }
        .sortedWith(compareByDescending<Standing> { it.score }.thenBy { it.name })
}

@Serializable data class ChallengeResult(val challengeID: String, val title: String, val start: String, val end: String, val winnerIDs: List<String>, val winnerNames: List<String>, val score: String,
                                         val participantIDs: List<String>? = null, val kind: Challenge.Kind? = null, val exercise: String? = null) {
    val id get() = "$challengeID|$start"
    fun winners(myID: String?) = joined(winnerIDs.zip(winnerNames).map { (id, n) -> if (id == myID) "You" else n })
    companion object {
        /** Null when nobody scored, or the numbers it needs are no longer shared. */
        fun of(round: Challenge, people: List<Person>, today: String): ChallengeResult? {
            val now = DayKey.date(today) ?: return null; if (!round.isOver(today)) return null
            val oldest = now.minusDays(if (round.kind.isWorkout) 7L else FriendStatus.HISTORY_DAYS - 1L).toString()
            if ((if (round.kind.isWorkout) round.end else round.start) < oldest) return null
            val standings = round.standings(people); val best = standings.firstOrNull()?.score ?: return null; if (best <= 0) return null
            val won = standings.filter { it.score == best }
            return ChallengeResult(round.id, round.title, round.start, round.end, won.map { it.id }, won.map { it.name }, "${round.kind.scoreText(best)} ${round.kind.unit}", round.participantIDs, round.kind, round.exercise)
        }
    }
}

/** "Ana, Ben and Cy" */
fun joined(names: List<String>) = if (names.size < 2) names.firstOrNull().orEmpty() else names.dropLast(1).joinToString(", ") + " and " + names.last()

data class HeadToHead(val mine: Int, val theirs: Int, val ties: Int, /** Newest first. */ val results: List<ChallengeResult>) {
    companion object {
        fun between(me: String, them: String, results: List<ChallengeResult>, challenges: List<Challenge>): HeadToHead {
            val shared = results.filter { r -> (r.participantIDs ?: challenges.firstOrNull { it.id == r.challengeID }?.participantIDs).orEmpty().let { me in it && them in it } }
            fun n(m: Boolean, t: Boolean) = shared.count { (me in it.winnerIDs) == m && (them in it.winnerIDs) == t }
            return HeadToHead(n(true, false), n(false, true), n(true, true), shared)
        }
    }
}

/** Days in a row two friends both closed every goal. The start is kept so it can grow past the five weeks shared. */
@Serializable data class PairStreak(val start: String, val through: String) {
    val days get() = DayKey.date(start)?.let { s -> DayKey.date(through)?.let { s.daysTo(it) + 1 } } ?: 0
    companion object {
        fun update(previous: PairStreak?, mine: Map<String, Double>, theirs: Map<String, Double>, today: LocalDate): PairStreak? {
            fun key(ago: Int) = today.minusDays(ago.toLong()).toString()
            fun both(k: String) = (mine[k] ?: 0.0) >= CLOSED && (theirs[k] ?: 0.0) >= CLOSED
            // Today only counts once it's closed; it can't break a streak.
            val last = if (both(key(0))) 0 else 1
            if (!both(key(last))) {
                // Yesterday missing altogether means someone hasn't synced, not that they missed it.
                return previous?.takeIf { (mine[key(1)] == null || theirs[key(1)] == null) && it.through >= key(3) }
            }
            var first = last; while (both(key(first + 1))) first++
            val before = key(first + 1)
            val carried = previous?.takeIf { (mine[before] == null || theirs[before] == null) && it.start < key(first) && it.through >= before }
            return PairStreak(carried?.start ?: key(first), key(last))
        }
    }
}

data class WeeklyRecap(val days: List<String>, val top: Line, val improved: Line?, val streak: Line?, val results: List<ChallengeResult>) {
    data class Line(val id: String, val name: String, val value: Int)
    companion object {
        /** The seven days before the latest Sunday. Shown Sunday and Monday. */
        fun build(people: List<Person>, results: List<ChallengeResult>, today: LocalDate): WeeklyRecap? {
            val since = today.swiftWeekday - 1; if (since > 1 || people.size < 2) return null
            fun keys(r: IntRange) = r.reversed().map { today.minusDays((since + it).toLong()).toString() }
            val week = keys(1..7); val prior = keys(8..14)
            val first = Leaderboard.rank(people, week).firstOrNull()?.takeIf { it.points > 0 } ?: return null
            // Someone who only just joined hasn't improved, they've started.
            val gains = people.filter { p -> prior.any { (p.status.history[it] ?: 0.0) > 0 } }.map { Line(it.id, it.status.name, Leaderboard.points(it.status, week) - Leaderboard.points(it.status, prior)) }
            return WeeklyRecap(week, Line(first.id, first.name, first.points), gains.filter { it.value > 0 }.maxByOrNull { it.value },
                people.mapNotNull { p -> p.status.streak?.let { Line(p.id, p.status.name, it) } }.filter { it.value > 1 }.maxByOrNull { it.value }, results.filter { it.end in week })
        }
    }
}

// MARK: The feed

data class FeedItem(/** Whose it is, then what: the same on everyone's phone, so answers meet. */ val id: String, val ownerID: String, val name: String, val at: Instant, val kind: Kind, val dayOnly: Boolean = false) {
    sealed class Kind {
        object Goals : Kind(); data class Streak(val days: Int) : Kind(); data class Badge(val id: String) : Kind()
        data class Workout(val name: String, val minutes: Int, val category: String) : Kind(); data class Win(val title: String, val score: String) : Kind(); data class Post(val post: FeedPost, val photo: PhotoRef?) : Kind()
    }
    companion object {
        const val DAYS = 14L
        fun build(people: List<Person>, posts: Map<String, List<PostRecord>>, results: List<ChallengeResult>, hidden: Set<String>, tc: TimeContext): List<FeedItem> {
            val today = tc.today(); val key = today.toString(); val oldest = today.minusDays(DAYS); val now = tc.now(); val out = mutableListOf<FeedItem>()
            fun add(owner: String, name: String, id: String, at: Instant, kind: Kind, dayOnly: Boolean = false) { out += FeedItem("$owner|$id", owner, name, at, kind, dayOnly) }
            for ((id, s) in people) {
                // No goals shown means they keep them private, and closing every one would give that away.
                if (s.goals.isNotEmpty()) for ((k, share) in s.history) {
                    val date = DayKey.date(k) ?: continue; if (share < CLOSED || date < oldest || k > key || (k == key && !s.closedAllGoals(key))) continue
                    add(id, s.name, "goals-$k", if (k == s.day) minOf(now, s.updatedAt) else evening(date, tc), Kind.Goals, true)
                }
                for (m in s.moments.orEmpty()) { if (tc.dayOf(m.at) < oldest || m.at > now.plusSeconds(86400)) continue
                    when (m.kind) {
                        FeedMoment.STREAK -> m.number?.let { add(id, s.name, m.id, m.at, Kind.Streak(it), true) }
                        FeedMoment.BADGE -> m.name?.let { add(id, s.name, m.id, m.at, Kind.Badge(it), true) }
                        FeedMoment.WORKOUT -> add(id, s.name, m.id, m.at, Kind.Workout(m.name ?: "Workout", m.number ?: 0, m.category ?: "other"))
                    } }
                for (p in posts[id].orEmpty()) add(id, s.name, "post-${p.post.postID}", p.post.at, Kind.Post(p.post, p.photo))
            }
            val names = people.associate { it.id to it.status.name }
            for (r in results) { val end = DayKey.date(r.end) ?: continue; if (end < oldest) continue
                for (w in r.winnerIDs) names[w]?.let { add(w, it, "win-${r.id}", evening(end, tc), Kind.Win(r.title, r.score), true) } }
            return out.filter { it.id !in hidden }.sortedWith(compareByDescending<FeedItem> { it.at }.thenBy { it.id })
        }
    }
}
