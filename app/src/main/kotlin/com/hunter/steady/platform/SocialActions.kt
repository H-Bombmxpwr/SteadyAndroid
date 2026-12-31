package com.hunter.steady.platform

import com.hunter.steady.domain.*
import com.hunter.steady.friends.*
import kotlinx.serialization.builtins.ListSerializer
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// What the Friends screens do. Nearly all of it is saved here and sent when it can be, so it works offline. The words
// match the iPhone's, since either phone may read them.

fun Social.say(person: String, text: String, kind: String = "cheer", topic: String? = null) { engine.send(Chat(person), text, engine.myName, kind, topic) }

// MARK: Challenges

fun Social.startChallenge(kind: Challenge.Kind, exercise: String?, people: Collection<String>, start: LocalDate, end: LocalDate, repeats: Challenge.Repeat?) {
    val me = state.value.me ?: return; val c = Challenge(newId(), me, listOf(me) + people, kind, start.toString(), end.toString(), Instant.now(), if (kind == Challenge.Kind.LIFT_PR) exercise else null, repeats)
    engine.keepRecord("challenge-${c.id}", Challenge.serializer(), c); val day = DateTimeFormatter.ofPattern("MMM d")
    val span = repeats?.label?.lowercase() ?: "${start.format(day)}–${end.format(day)}"
    people.forEach { say(it, "Challenge: ${c.title}, $span. You in? 🏆", "challenge") }; shareSoon()
}
fun Social.deleteChallenge(c: Challenge) = engine.dropRecord("challenge-${c.id}")
/** Answer an invite, take or pass on a workout, join or leave a challenge. */
fun Social.reply(about: String, yes: Boolean) = engine.keepRecord("reply-$about", FriendReply.serializer(), FriendReply(about, if (yes) "yes" else "no", Instant.now()))

// MARK: Workouts and sessions

private fun whenText(at: Instant) = at.atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a z"))
fun Social.sendOffer(name: String, minutes: Int, category: WorkoutCategory, intensity: WorkoutIntensity, workout: SharedWorkout?, startsAt: Instant?, people: Collection<String>) {
    val me = state.value.me ?: return; val o = FriendOffer(newId(), me, engine.myName, people.toList(), Instant.now(), name, minutes, category.raw, intensity.raw, workout, startsAt)
    engine.keepRecord("offer-${o.id}", FriendOffer.serializer(), o)
    people.forEach { say(it, startsAt?.let { t -> "Train together? $name, ${whenText(t)} 🤝" } ?: "Sent you a workout: $name 🏋️", topic = if (o.isSession) "session" else "workout") }
}
/** Workouts sent to me that I haven't taken or passed on. */
fun Social.openWorkouts(s: Snapshot, p: FriendsPrefs) = offers(s).filter { !it.isSession && it.fromID != s.me && it.isCurrent(Instant.now()) && s.answer(it.id, s.me!!) == null && it.id !in p.handledOffers }
suspend fun Social.answerSession(o: FriendOffer, yes: Boolean, vmPlan: suspend ((Plan) -> Unit) -> Unit) {
    reply(o.id, yes); say(o.fromID, if (yes) "I'm in for ${o.name} 💪" else "Can't make ${o.name} this time", topic = "session")
    if (yes) planAgain() else unplan(o, vmPlan)
}
suspend fun Social.unplan(o: FriendOffer, vmPlan: suspend ((Plan) -> Unit) -> Unit) { update { it.copy(handledOffers = it.handledOffers - o.id) }; vmPlan { it.unplanSession(o.id) } }
fun Social.settleWorkout(o: FriendOffer, yes: Boolean) { update { it.copy(handledOffers = (it.handledOffers + o.id).takeLast(300)) }; reply(o.id, yes) }
suspend fun Social.callOff(o: FriendOffer, vmPlan: suspend ((Plan) -> Unit) -> Unit) {
    val s = state.value; engine.keepRecord("offer-${o.id}", FriendOffer.serializer(), o.copy(cancelled = true)); unplan(o, vmPlan)
    o.to.filter { s.answer(o.id, it) != false }.forEach { say(it, "${o.name} is off, sorry!", topic = "session") }
}
fun Social.withdraw(o: FriendOffer) = engine.dropRecord("offer-${o.id}")

// MARK: The feed

fun Social.feed(s: Snapshot, p: FriendsPrefs, tc: TimeContext): List<FeedItem> {
    val people = (listOfNotNull(s.me) + s.friends.map { it.id }).mapNotNull { id -> s.status(id)?.let { Person(id, it) } }
    val posts = s.records("post-", PostRecord.serializer()).groupBy({ it.first }, { it.second })
    return FeedItem.build(people, posts, p.results, p.hidden.toSet(), tc)
}
fun Snapshot.feedAnswers(person: String): FeedAnswers = record(person, "feed", FeedAnswers.serializer()) ?: FeedAnswers()
private fun Social.feedChange(item: FeedItem, tell: String?, edit: (FeedAnswers) -> FeedAnswers) {
    val s = state.value; val me = s.me ?: return; engine.keepRecord("feed", FeedAnswers.serializer(), edit(s.feedAnswers(me)).pruned(Instant.now()))
    // Once per item, so tapping through a few reactions isn't a few messages.
    if (tell == null || item.ownerID == me) return; val key = "feed-${tell.take(4)}-${item.id}"; if (key in prefs.value.told) return
    update { it.copy(told = (it.told + key).takeLast(200)) }; say(item.ownerID, tell, topic = "post")
}
fun Social.reactTo(item: FeedItem, emoji: String?) = feedChange(item, emoji?.let { "Reacted $it to your update" }) { it.react(emoji, item.id, Instant.now()) }
fun Social.commentOn(item: FeedItem, text: String) = feedChange(item, "Commented on your update 💬") { it.comment(text, item.id, Instant.now()) }
fun Social.removeComment(item: FeedItem, id: String) = feedChange(item, null) { it.removeComment(id, item.id) }
fun Social.post(text: String, photo: ByteArray?, size: Pair<Int, Int>?) { val post = FeedPost(newId(), text, Instant.now(), photo != null); val ref = photo?.let { engine.newPhoto(it, size) }
    engine.keepRecord("post-${post.postID}", PostRecord.serializer(), PostRecord(post, ref), ref) }
fun Social.deletePost(p: FeedPost) = engine.dropRecord("post-${p.postID}")
fun Social.hide(item: FeedItem) = update { it.copy(hidden = (it.hidden + item.id).takeLast(300)) }

// MARK: Coaching

fun Social.offerCoaching(person: String) { engine.keepRecord(Coaching.plan(person), CoachPlan.serializer(), CoachPlan(person, Instant.now(), sessions = emptyList())); say(person, "Want me to coach you? I'd plan workouts on your calendar 🏋️", topic = "coach") }
fun Social.passOnCoach(person: String) { Coaching(state.value).offerFrom(person)?.let { reply(it, false) } }
suspend fun Social.agreeToCoach(person: String, shares: CoachShares, vmPlan: suspend ((Plan) -> Unit) -> Unit) {
    val c = Coaching(state.value); if ((c.coach ?: c.formerCoach) != null && c.grant?.grantedTo != person) vmPlan { it.endCoaching(false, TimeContext()) }
    update { it.copy(applied = emptyMap(), appliedFor = null, coachName = state.value.name(person)) }
    engine.keepRecord(Coaching.GRANT, CoachGrant.serializer(), CoachGrant(person, Instant.now(), shares = shares)); say(person, "You're my coach now 🤝", topic = "coach"); planAgain(); shareNow()
}
fun Social.setShares(shares: CoachShares) { val g = Coaching(state.value).grant ?: return; engine.keepRecord(Coaching.GRANT, CoachGrant.serializer(), g.copy(shares = shares)); shareSoon() }
suspend fun Social.endMyCoaching(keep: Boolean, vmPlan: suspend ((Plan) -> Unit) -> Unit) {
    val c = Coaching(state.value); val g = c.grant ?: return; engine.keepRecord(Coaching.GRANT, CoachGrant.serializer(), g.copy(endedAt = Instant.now(), report = null))
    update { it.copy(applied = emptyMap(), appliedFor = null) }; vmPlan { it.endCoaching(keep, TimeContext()) }
    c.coach?.let { say(it, "Thanks for coaching me. I'm taking it from here 🙏", topic = "coach") }
}
fun Social.stopCoaching(person: String) { val c = Coaching(state.value); val waiting = c.isWaiting(person); val p = c.myPlan(person) ?: return
    engine.keepRecord(Coaching.plan(person), CoachPlan.serializer(), p.copy(endedAt = Instant.now(), sessions = null)); if (!waiting) say(person, "I've stopped coaching you on Steady. Keep it going 💪", topic = "coach") }
/** Change what I've set for someone. Each change counts up, so their phone knows which it has. */
fun Social.setSessions(person: String, edit: (List<CoachSession>) -> List<CoachSession>) {
    val c = Coaching(state.value); val p = c.myPlan(person) ?: CoachPlan(person, Instant.now()); val now = p.sessions.orEmpty().associateBy { it.id }; val old = LocalDate.now().minusDays(TrainingReport.DAYS_BACK).toString()
    val next = edit(p.sessions.orEmpty()).filter { it.day >= old }.map { s -> now[s.id]?.let { was -> if (was.copy(rev = s.rev) == s) was else s.copy(rev = was.rev + 1) } ?: s }
    engine.keepRecord(Coaching.plan(person), CoachPlan.serializer(), p.copy(endedAt = null, sessions = next))
}
fun Social.askForMeals(person: String) = say(person, "Could I see your meals and sleep too? You choose what, under Friends, Train 🍽️", topic = "coach")
/** Leaving someone's calendar: tell them once about all of it. */
fun Social.finishedPlanning(person: String, before: List<CoachSession>) { coachChanges(before, Coaching(state.value).sessions(person))?.let { say(person, "Updated your training: $it 📅", topic = "coach") } }
