package com.hunter.steady.friends

import com.hunter.steady.domain.*
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate

// What friends send each other, as SteadyServer/docs/content.md has it and the iPhone writes it. Field names and
// optionality match the Swift types: a field Swift needs is always written.

internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

/** Swift's own: seconds since 2001. */
object SwiftDate : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("SwiftDate", PrimitiveKind.DOUBLE)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeDouble(value.toSwiftReferenceSeconds())
    override fun deserialize(decoder: Decoder): Instant = swiftReferenceSecondsToInstant(decoder.decodeDouble())
}
typealias At = @Serializable(with = SwiftDate::class) Instant

/** A day on someone's own calendar, "yyyy-MM-dd". */
object DayKey {
    fun date(key: String): LocalDate? = runCatching { LocalDate.parse(key) }.getOrNull()
    fun range(from: LocalDate, to: LocalDate): List<String> = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.map { it.toString() }.toList()
    fun thisWeek(tc: TimeContext) = range(tc.weekStart(tc.today()), tc.today())
}

@Serializable data class PhotoRef(val id: String, val key: String, val width: Int, val height: Int)

@Serializable data class MessageBody(val text: String, val kind: String = "cheer", val topic: String? = null, val name: String = "", val photo: PhotoRef? = null)

@Serializable data class NewsBody(val name: String, val event: String, val days: Int? = null) {
    val title get() = if (event == STREAK) "$name hit a ${days ?: 0}-day streak 🔥" else "$name closed every goal today 🎉"
    val body get() = if (event == STREAK) "Tell them it shows." else "Send them a cheer — or go close yours."
    companion object { const val CLOSED = "closed"; const val STREAK = "streak" }
}

@Serializable data class SharedGoal(val goal: String, val progress: Double, val met: Boolean)
@Serializable data class WorkoutDay(val minutes: Int, val sessions: Int, val volume: Double)
@Serializable data class FeedMoment(val id: String, val kind: String, val at: At, val name: String? = null, val number: Int? = null, val category: String? = null) {
    companion object { const val WORKOUT = "workout"; const val STREAK = "streak"; const val BADGE = "badge"; const val KEEP_DAYS = 14L }
}

@Serializable data class FriendStatus(
    val name: String, val day: String, val goals: List<SharedGoal> = emptyList(), val streak: Int? = null, val history: Map<String, Double> = emptyMap(), val updatedAt: At,
    /** Only while in a workout challenge; miles and steps only in one of those. */
    val workouts: Map<String, WorkoutDay>? = null, val lifts: Map<String, Map<String, Double>>? = null,
    val miles: Map<String, Double>? = null, val steps: Map<String, Int>? = null,
    val milestones: List<String>? = null, val moments: List<FeedMoment>? = null,
) {
    fun closedAllGoals(today: String) = day == today && goals.isNotEmpty() && goals.all { it.met }
    fun todayFraction(today: String) = if (day != today || goals.isEmpty()) 0.0 else goals.count { it.met }.toDouble() / goals.size
    /** The same, whenever it was made: nothing worth sending again. */
    fun sameAs(o: FriendStatus?) = o != null && copy(updatedAt = o.updatedAt) == o
    companion object { const val HISTORY_DAYS = 35 }
}
@Serializable data class StatusRecord(val status: FriendStatus, val cloudID: String? = null)
@Serializable data class AvatarRecord(val photo: PhotoRef)
@Serializable data class ProfileRecord(val name: String, val photo: PhotoRef? = null)
@Serializable data class GroupRecord(val name: String)

@Serializable data class FeedPost(val postID: String, val text: String, val at: At, val hasPhoto: Boolean) { companion object { const val KEEP_DAYS = 90L } }
@Serializable data class PostRecord(val post: FeedPost, val photo: PhotoRef? = null)

@Serializable data class FeedAnswers(val feedAnswers: Map<String, Answer> = emptyMap()) {
    @Serializable data class Comment(val id: String, val text: String, val at: At)
    @Serializable data class Answer(val emoji: String? = null, val comments: List<Comment> = emptyList(), val at: At) { val isEmpty get() = emoji == null && comments.isEmpty() }

    private fun with(item: String, a: Answer) = FeedAnswers(if (a.isEmpty) feedAnswers - item else feedAnswers + (item to a))
    fun react(emoji: String?, item: String, now: Instant) = with(item, (feedAnswers[item] ?: Answer(at = now)).copy(emoji = emoji, at = now))
    fun comment(text: String, item: String, now: Instant): FeedAnswers { val a = feedAnswers[item] ?: Answer(at = now)
        return with(item, a.copy(comments = a.comments + Comment(newId(), text, now), at = now)) }
    fun removeComment(id: String, item: String) = feedAnswers[item]?.let { a -> with(item, a.copy(comments = a.comments.filter { it.id != id })) } ?: this
    fun pruned(now: Instant) = FeedAnswers(feedAnswers.filter { it.value.at.plusSeconds(FeedPost.KEEP_DAYS * 86400) > now })
    companion object { val EMOJI = listOf("❤️", "🔥", "💪", "👏", "😂") }
}

@Serializable data class SharedWorkout(val name: String, val minutes: Int, val outdoor: Boolean, val category: String, val notes: String? = null, val exercises: List<Exercise>) {
    @Serializable data class Exercise(val name: String, val sets: Int, val reps: Int, val repLow: Int? = null, val repHigh: Int? = null, val weightLbs: Double? = null, val superset: String? = null, val rest: Int? = null)

    fun makePreset(named: String = name, now: Instant) = WorkoutPreset(name = named, defaultMinutes = minutes, outdoor = outdoor, category = WorkoutCategory.from(category), notes = notes, createdAt = now,
        exercises = exercises.mapIndexed { i, e -> PresetExercise(name = e.name, orderIndex = i, sets = e.sets, reps = e.reps, weightLbs = e.weightLbs, repRangeLow = e.repLow, repRangeHigh = e.repHigh, superset = e.superset, restSeconds = e.rest) }.toMutableList())

    companion object {
        fun of(p: WorkoutPreset, weights: Boolean, notes: Boolean) = SharedWorkout(p.name, p.defaultMinutes, p.outdoor, p.category.raw, if (notes) p.notes else null, p.orderedExercises.map {
            Exercise(it.name, it.sets, it.reps, it.repRangeLow, it.repRangeHigh, if (weights) it.weightLbs else null, it.superset, it.restSeconds) })
    }
}

@Serializable data class FriendOffer(val id: String, val fromID: String, val fromName: String, val to: List<String>, val createdAt: At, val name: String, val minutes: Int, val category: String,
                                     val intensity: String, val workout: SharedWorkout? = null, val startsAt: At? = null, val cancelled: Boolean? = null) {
    val isSession get() = startsAt != null
    val isCancelled get() = cancelled == true
    val endsAt: Instant? get() = startsAt?.plusSeconds(minutes * 60L)
    /** Sessions until they're over; workouts for a month. */
    fun isCurrent(now: Instant) = endsAt?.let { it > now } ?: (createdAt.plusSeconds(30 * 86400L) > now)
}
@Serializable data class FriendReply(val about: String, val answer: String, val at: At) { val yes get() = answer == "yes" }
@Serializable data class ReactionRecord(val on: String, val emoji: String) {
    /** What the iPhone app offers on a message, in its order. */
    companion object { val CHOICES = listOf("❤️", "👍", "😂", "🔥", "💪", "👏") }
}

// MARK: Coaching

@Serializable data class CoachSession(val id: String, val day: String, val name: String, val minutes: Int, val hour: Int, val minute: Int, val category: String, val intensity: String,
                                      val notes: String? = null, val workout: SharedWorkout? = null, /** Goes up with every change, so one the person moved isn't moved back. */ val rev: Int = 1) {
    val externalID get() = PREFIX + id
    companion object { const val PREFIX = "coach-" }
}
@Serializable data class CoachPlan(val coaching: String, val offeredAt: At, val endedAt: At? = null, val sessions: List<CoachSession>? = null)
/** What a coach may see besides training. Each is off until it's turned on. */
@Serializable data class CoachShares(val meals: Boolean = false, val food: Boolean = false, val sleep: Boolean = false)
@Serializable data class CoachGrant(val grantedTo: String, val since: At, val endedAt: At? = null, val report: TrainingReport? = null, val shares: CoachShares? = null) {
    /** Whichever side spoke last counts, so coaching that ended can start again. */
    fun isActive(plan: CoachPlan?) = endedAt == null && plan?.endedAt?.let { it >= since } != true
}

@Serializable data class TrainingReport(val days: List<Day>, val applied: Map<String, Int> = emptyMap(),
                                        val planned: List<PlannedMeal>? = null, val eaten: List<EatenDay>? = null, val sleep: Map<String, Double>? = null) {
    @Serializable data class Lift(val exercise: String, val reps: Int, val weightLbs: Double? = null)
    @Serializable data class Result(val minutes: Int, val miles: Double? = null, val lifts: List<Lift> = emptyList(), val effort: Int? = null, val note: String? = null)
    @Serializable data class Session(val coachID: String? = null, val name: String, val minutes: Int, val hour: Int, val minute: Int, val category: String, val intensity: String,
                                     /** planned, done, skipped or missed */ val state: String, val result: Result? = null)
    @Serializable data class Day(val day: String, val rest: Boolean, val sessions: List<Session>)
    @Serializable data class PlannedMeal(val day: String, val meal: String, val name: String)
    @Serializable data class EatenFood(val name: String, val meal: String? = null, val calories: Int, val protein: Int)
    @Serializable data class EatenDay(val day: String, val calories: Int, val protein: Int, val carbs: Double, val fat: Double, val goalCalories: Int, val goalProtein: Int, val foods: List<EatenFood>)
    companion object { const val DAYS_BACK = 28L; const val DAYS_AHEAD = 42L; const val FOOD_BACK = 14L; const val FOOD_AHEAD = 14L }
}

/** Kept for my own devices only: invites still out, and friends' keys I've checked. */
@Serializable data class OwnRecord(val invites: List<Invite> = emptyList()) {
    @Serializable data class Invite(val link: String, val expires: At)
}
