package com.hunter.steady.platform

import android.content.Context
import com.google.firebase.messaging.FirebaseMessaging
import com.hunter.steady.BuildConfig
import com.hunter.steady.data.SettingsStore
import com.hunter.steady.data.SteadyRepository
import com.hunter.steady.domain.*
import com.hunter.steady.friends.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import kotlin.coroutines.resume

/** What the person chose about Friends, and what this phone keeps track of for it. None of it is sent as it is. */
@Serializable data class FriendsPrefs(
    val shareGoals: Boolean = true, val shareStreak: Boolean = true,
    /** When sharing finished workouts was turned on (epoch ms), so nothing from before goes. */
    val workoutsSince: Long? = null,
    val badges: List<String> = emptyList(), val badgeDates: Map<String, String> = emptyMap(), val shareNewBadges: Boolean = false,
    val messages: Boolean = true, val nudges: Boolean = true, val closed: Boolean = true, val streaks: Boolean = true,
    /** Notifications say who, not what. */
    val hideText: Boolean = false,
    /** A second phone has its own journal, so it sends nothing about goals unless it's asked to. */
    val sharesProgress: Boolean = true,
    val token: String? = null,
    val applied: Map<String, Int> = emptyMap(), val appliedFor: String? = null, val coachName: String? = null,
    val handledOffers: List<String> = emptyList(), val hidden: List<String> = emptyList(), val told: List<String> = emptyList(),
    val pairs: Map<String, PairStreak> = emptyMap(), val results: List<ChallengeResult> = emptyList(), val steps: Map<String, Int> = emptyMap(),
    val seenAnnouncement: String? = null, val seenNews: Long = 0, val askedAlerts: Boolean = false,
)

/** Something that just came in while Steady is open. */
data class Banner(val title: String, val text: String, val link: String)

/**
 * Friends, joined to the rest of the app: shares progress as the journal changes, puts friends' and a coach's sessions on
 * the plan, and tells the person what came in. [engine] does the talking and the sealing.
 */
class Social(private val context: Context, private val scope: CoroutineScope, private val repo: SteadyRepository, private val settings: SettingsStore) {
    private val files = FriendsFiles(context)
    val engine = Friends(BuildConfig.FRIENDS_SERVER, files, http = Http.client.newBuilder().callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).pingInterval(30, java.util.concurrent.TimeUnit.SECONDS).build())
    val state: StateFlow<Snapshot> get() = engine.state

    // MARK: Settings

    private val shared = context.getSharedPreferences("steady_friends", Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(shared.getString("prefs", null)?.let { runCatching { json.decodeFromString(FriendsPrefs.serializer(), it) }.getOrNull() } ?: FriendsPrefs())
    val prefs: StateFlow<FriendsPrefs> = _prefs
    @Synchronized fun update(change: (FriendsPrefs) -> FriendsPrefs) { val before = _prefs.value; val after = change(before); if (after == before) return
        shared.edit().putString("prefs", json.encodeToString(FriendsPrefs.serializer(), after)).apply(); _prefs.value = after
        if (listOf(before.token, before.messages, before.nudges, before.closed || before.streaks) != listOf(after.token, after.messages, after.nudges, after.closed || after.streaks)) sendDevice() }
    private fun sendDevice() { if (!state.value.on) return; val p = prefs.value; engine.setDevice(p.token, p.messages, p.nudges, p.closed || p.streaks) }

    private val _banner = MutableSharedFlow<Banner>(extraBufferCapacity = 4)
    val banner: SharedFlow<Banner> = _banner
    /** The conversation on screen, which needs no notification. */
    @Volatile var reading: String? = null
    @Volatile private var open = false
    val syncing = MutableStateFlow(false)
    /** Why the last sync didn't work, until one does. */
    val problem = MutableStateFlow<String?>(null)

    /** From the phone's storage, before anything on screen asks. */
    fun load() { runCatching { engine.load() }; if (state.value.on) { FriendsWork.schedule(context); scope.launch { runCatching { files.tidy() }; askForToken() } } }

    // MARK: On and off

    suspend fun turnOn(name: String, avatar: ByteArray?) {
        engine.turnOn(); engine.setProfile(name.trim(), avatar); started(); shareNow(); refresh()
    }
    private fun started() { FriendsWork.schedule(context); sendDevice(); scope.launch { askForToken() } }
    suspend fun turnOff() { val g = repo.graph; engine.turnOff(); if (g?.plan != null) repo.mutate { it.plan?.endCoaching(true, tc) }; stopped() }
    /** This phone was erased, or taken off the account from another one. With no other phone left, that's the end of the account. */
    suspend fun forget() { val s = state.value
        if (s.on && s.lists.me?.devices.orEmpty().size < 2) { try { withTimeoutOrNull(8000) { engine.turnOff() } } catch (e: CancellationException) { throw e } catch (_: Exception) {} }
        engine.leave(); files.clear(); stopped() }
    private fun stopped() {
        FriendsWork.cancel(context); FriendAlerts.clear(context); val p = prefs.value
        _prefs.value = FriendsPrefs(messages = p.messages, nudges = p.nudges, closed = p.closed, streaks = p.streaks, hideText = p.hideText)
        shared.edit().putString("prefs", json.encodeToString(FriendsPrefs.serializer(), _prefs.value)).apply()
        if (Firebase.ready(context)) FirebaseMessaging.getInstance().apply { isAutoInitEnabled = false; deleteToken() }
    }

    /** For a password-protected backup. Without the password there'd be nothing between a found file and someone's friends. */
    fun forBackup(): String? = if (!state.value.on) null else engine.keysForBackup()?.let { json.encodeToString(Kept.serializer(), Kept(it, engine.myName)) }
    suspend fun fromBackup(kept: String): Boolean { if (state.value.on) return false
        val k = json.decodeFromString(Kept.serializer(), kept); engine.restore(k.keys); joined(k.name); return true }
    @Serializable private data class Kept(val keys: String, val name: String)
    /** This phone now speaks for someone who already had Friends. */
    suspend fun joined(name: String? = null, sharesProgress: Boolean = true) {
        update { it.copy(sharesProgress = sharesProgress) }; engine.refresh(); val s = state.value
        (name ?: s.me?.let { s.status(it)?.name })?.takeIf { it.isNotBlank() }?.let { engine.knownAs(it) }
        s.me?.let { s.status(it)?.milestones }?.let { b -> update { it.copy(badges = b) } }
        started(); shareSoon()
    }

    // MARK: Notifications' address

    private suspend fun askForToken() {
        if (!Firebase.ready(context)) return
        val m = FirebaseMessaging.getInstance(); m.isAutoInitEnabled = true
        val token = suspendCancellableCoroutine<String?> { c -> m.token.addOnCompleteListener { if (c.isActive) c.resume(if (it.isSuccessful) it.result else null) } } ?: return
        update { it.copy(token = token) }; sendDevice()
    }
    fun newToken(token: String) { if (state.value.on) update { it.copy(token = token) } }

    // MARK: Staying up to date

    private var line: Job? = null
    /** Steady is on screen. */
    fun opened() { open = true; line?.cancel(); line = scope.launch { launch { shareNow() }; engine.stayConnected { arrived(it, true) } } }
    fun closed() {
        open = false; line?.cancel(); line = null; if (!state.value.on) return
        // Whatever isn't sent by the time Android stops this goes with the next network.
        FriendsWork.sendSoon(context); scope.launch { runCatching { shareNow(); engine.refresh() } }
    }
    /** Look now. Never throws; [problem] says what went wrong. */
    suspend fun refresh() {
        if (!state.value.on) return; syncing.value = true
        try { arrived(engine.refresh(), open); problem.value = null } catch (e: CancellationException) { throw e } catch (e: Exception) { problem.value = words(e) } finally { syncing.value = false }
    }
    /** True when it's worth trying again later. */
    suspend fun refreshQuietly(): Boolean = try { shareNow(); arrived(engine.refresh(), open); false } catch (e: CancellationException) { throw e } catch (e: Exception) { e is IOException || (e as? ServerProblem)?.passing == true }

    private suspend fun arrived(fresh: Fresh, onScreen: Boolean) {
        problem.value = null; val s = state.value; val day = Instant.now().minusSeconds(86400).toEpochMilli()
        for (i in fresh.items.filter { it.at > day }) alert(i, onScreen)
        for (id in fresh.newFriends) if (onScreen) _banner.tryEmit(Banner("New friend", "You and ${s.name(id)} are friends on Steady 🎉", "friend/$id")) else FriendAlerts.friend(context, id, s.name(id))
        // Seen on another device.
        for (r in s.lists.reads) if (r.person == s.me) FriendAlerts.read(context, Chat(r.with, r.group), s)
        if (onPlan() || fresh.newFriends.isNotEmpty()) shareSoon()
    }

    /** What a push said, on Google's clock: ten seconds or so. */
    suspend fun pushed(data: Map<String, String>) {
        engine.load(); if (!state.value.on) return
        val item = data["i"]; val from = data["f"]; val box = data["b"]; val wrap = data["k"]; val group = data["g"]; val category = data["c"] ?: "message"
        // Opened from the push itself, so it's shown even when nothing else can be fetched.
        val seen = if (item != null && from != null && box != null && wrap != null) engine.peek(item, from, box, wrap)?.copy(group = group, to = if (group == null) state.value.me else null, category = category) else null
        if (seen != null) alert(seen, open)
        val worked = withTimeoutOrNull(8000) { refreshQuietly() }
        if (seen == null && category in setOf("message", "nudge") && item != null && !open && state.value.items[item]?.content == null) FriendAlerts.unopened(context, category, from?.let { state.value.name(it) }, item)
        if (category == "feedback") FriendAlerts.feedback(context)
        if (worked != false) FriendsWork.sendSoon(context)
    }

    private fun alert(i: Item, onScreen: Boolean) {
        val s = state.value; val p = prefs.value; if (i.owner == s.me) return
        if (i.category == "update") {
            val n = i.read(NewsBody.serializer()) ?: return
            if (s.friends.firstOrNull { it.id == i.owner }?.muted != false || !(if (n.event == NewsBody.STREAK) p.streaks else p.closed)) return
            if (onScreen) _banner.tryEmit(Banner(n.title, n.body, "friend/${i.owner}")) else FriendAlerts.news(context, i.owner, n)
            return
        }
        val chat = if (i.group != null) Chat(group = i.group) else Chat(i.owner)
        val muted = if (i.group != null) s.group(i.group!!)?.muted else s.friends.firstOrNull { it.id == i.owner }?.muted
        if (muted == true || !(if (i.category == "nudge") p.nudges else p.messages) || reading == chat.key && onScreen || i.at <= s.readUpTo(chat)) return
        val body = i.body ?: return; val name = s.name(i.owner).takeIf { it != "Someone" } ?: body.name.ifBlank { "Someone" }
        if (onScreen) _banner.tryEmit(Banner(headline(body, name, i.group?.let { engine.groupName(it) }), body.text.ifBlank { "Sent a photo 📷" }, link(body, chat))) else FriendAlerts.message(context, chat, i, name, i.group?.let { engine.groupName(it) }, p.hideText, link(body, chat))
    }
    private fun headline(b: MessageBody, name: String, group: String?) = when { group != null -> "$name in $group"; b.topic == "workout" -> "$name sent you a workout"; b.topic == "session" -> "Training with $name"; b.topic == "coach" -> "Coaching with $name"; b.topic == "post" -> "$name, on your feed"
        b.kind == "nudge" -> "$name nudged you"; b.kind == "challenge" -> "$name challenged you"; else -> name }
    /** What opens when it's tapped. */
    private fun link(b: MessageBody, c: Chat) = when { b.topic == "workout" || b.topic == "session" || b.topic == "coach" -> "train"; b.topic == "post" -> "feed"; b.kind == "challenge" -> "compete"; else -> "chat/${c.key}" }

    // MARK: Sharing my progress

    /** Badges just earned: friends see the day each came, and the badge itself when that's on. */
    fun earned(ids: List<String>, on: LocalDate) { if (!state.value.on || ids.isEmpty()) return
        update { it.copy(badgeDates = it.badgeDates + ids.associateWith { on.toString() }, badges = if (it.shareNewBadges) (it.badges + ids).distinct() else it.badges) }; shareSoon() }

    private val tc get() = TimeContext()
    private val sharing = Mutex()
    private var waiting: Job? = null
    /** The journal changed. Friends hear a few seconds after the last change. */
    fun shareSoon() { if (!state.value.on) return; waiting?.cancel(); waiting = scope.launch { delay(3000); scope.launch { runCatching { shareNow() } } } }

    fun joinedChallenges(s: Snapshot = state.value) = challenges(s).filter { !s.mustJoin(it) }

    suspend fun shareNow() = sharing.withLock {
        val s = state.value; val me = s.me; if (!s.on || me == null || s.lists.me == null) return@withLock
        if (repo.graph == null) repo.load(); val g = repo.graph ?: return@withLock; val plan = g.plan ?: return@withLock; val profile = g.profile ?: return@withLock
        if (engine.myName.isBlank()) return@withLock
        val time = tc; val today = time.today().toString(); val p = prefs.value; settle(s, today)
        if (!p.sharesProgress) return@withLock
        val mine = joinedChallenges(s)
        if (mine.any { c -> c.kind == Challenge.Kind.STEPS } && settings.current().healthConnectEnabled) {
            val read = runCatching { HealthConnect(context).stepsByDay(FriendStatus.HISTORY_DAYS.toLong(), time) }.getOrDefault(emptyMap())
            if (read.isNotEmpty()) update { it.copy(steps = (it.steps + read).filterKeys { k -> k >= time.today().minusDays(60).toString() }) }
        }
        val status = StatusBuilder.build(plan, profile, engine.myName, StatusBuilder.Sharing(p.shareGoals, p.shareStreak, p.badges, p.badgeDates.mapNotNull { (k, v) -> DayKey.date(v)?.let { k to it } }.toMap(), p.workoutsSince?.let(Instant::ofEpochMilli)), time, mine, me, prefs.value.steps)
        val before = s.status(me)
        if (!status.sameAs(before)) {
            engine.keepRecord("status", StatusRecord.serializer(), StatusRecord(status, s.record(me, "status", StatusRecord.serializer())?.cloudID))
            // Once each, even when a goal is opened and closed again.
            for (n in news(before, status, today)) { val key = "${n.event}-${n.days ?: today}"; if (key !in prefs.value.told) { update { it.copy(told = (it.told + key).takeLast(60)) }; engine.tell(n) } }
        }
        val coaching = Coaching(s); val grant = coaching.grant
        if (coaching.coach != null && grant != null) {
            val nights = if (grant.shares?.sleep == true && settings.current().healthConnectEnabled) runCatching { HealthImport.sleepByWakeDay(HealthConnect(context).sleep(14, time), time) }.getOrDefault(emptyMap()) else emptyMap()
            engine.keepRecord(Coaching.GRANT, CoachGrant.serializer(), grant.copy(report = buildReport(g, prefs.value.applied, grant.shares ?: CoachShares(), nights, time)))
        } else if (grant?.report != null) engine.keepRecord(Coaching.GRANT, CoachGrant.serializer(), grant.copy(report = null))
    }

    /** My own numbers for the leaderboard: all of them, whatever I share. */
    fun myStatus(g: SteadyGraph): FriendStatus? { val me = state.value.me ?: return null; val plan = g.plan ?: return null; val profile = g.profile ?: return null
        return StatusBuilder.build(plan, profile, engine.myName.ifBlank { "Me" }, StatusBuilder.Sharing(), tc, joinedChallenges(), me, prefs.value.steps) }

    /** Finished challenges and streaks with each friend, kept because the numbers behind them move on. */
    private fun settle(s: Snapshot, today: String) {
        val me = s.me ?: return; val mine = s.status(me) ?: return; val date = DayKey.date(today) ?: return
        val people = listOf(Person(me, mine)) + s.friends.mapNotNull { f -> s.status(f.id)?.let { Person(f.id, it) } }
        val found = challenges(s).flatMap { it.recentRounds(today) }.mapNotNull { ChallengeResult.of(it, people, today) }
        update { p ->
            val pairs = s.friends.mapNotNull { f -> s.status(f.id)?.let { PairStreak.update(p.pairs[f.id], mine.history, it.history, date) }?.let { f.id to it } }.toMap()
            // Newer numbers win for as long as there are any: a friend's may come in late.
            val all = p.results.associateBy { it.id } + found.associateBy { it.id }
            p.copy(pairs = pairs, results = all.values.sortedByDescending { it.end }.take(100))
        }
    }

    // MARK: On the plan

    /** Friends' sessions that are on, and what a coach has set. True when the plan changed. */
    private suspend fun onPlan(): Boolean {
        val s = state.value; val me = s.me ?: return false; if (!prefs.value.sharesProgress) return false
        if (repo.graph == null) repo.load(); val plan = repo.graph?.plan ?: return false; val time = tc
        val coaching = Coaching(s); val coach = coaching.coach; val sessions = coaching.planned
        val applied = if (prefs.value.appliedFor == coach) prefs.value.applied else emptyMap()
        val coachChanged = coach != null && sessions != null && (sessions.associate { it.id to it.rev } != applied)
        val on = offers(s).filter { o -> o.isSession && o.isCurrent(time.now()) && !o.isCancelled && o.id !in prefs.value.handledOffers && if (o.fromID == me) o.to.any { s.answer(o.id, it) == true } else s.answer(o.id, me) == true }
        val off = plan.plannedWorkouts.filter { it.isFromFriend && it.date >= time.today() }.mapNotNull { it.externalID }.filter { id -> offers(s).firstOrNull { it.id == id }?.isCancelled == true }
        if (coach != null) update { it.copy(coachName = s.name(coach)) }
        if (!coachChanged && on.isEmpty() && off.isEmpty()) return false
        var now = applied
        repo.mutate { g -> val p = g.plan ?: return@mutate
            if (coachChanged) now = p.applyCoach(sessions!!, s.name(coach!!), applied, time)
            for (o in on) { val coming = o.to.filter { it != me && s.answer(o.id, it) == true }.map(s::name); val with = (if (o.fromID == me) emptyList() else listOf(s.name(o.fromID).takeIf { it != "Someone" } ?: o.fromName)) + coming
                p.planSession(o, o.startsAt!!, time, with = "With ${joined(with)}")
                val w = o.workout; if (o.fromID != me && w != null && p.preset(w.name) == null) p.addSharedWorkout(w, o.fromName, time.now()) }
            off.forEach(p::unplanSession)
        }
        update { it.copy(applied = if (coachChanged) now else it.applied, appliedFor = if (coachChanged) coach else it.appliedFor, handledOffers = (it.handledOffers + on.map { o -> o.id }).takeLast(300)) }
        return true
    }
    suspend fun planAgain() { if (onPlan()) shareSoon() }

    companion object {
        internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun words(e: Throwable): String = when (e) {
            is ServerProblem -> e.message ?: "The server said no. Try again."
            is IOException -> "Couldn't reach the Friends server. Check your connection and try again."
            else -> "Something went wrong. Try again."
        }
    }
}

// MARK: What's shared, as screens want it

fun offers(s: Snapshot): List<FriendOffer> = s.records("offer-", FriendOffer.serializer()).filter { (owner, o) -> owner == o.fromID && (owner == s.me || s.me in o.to) }.map { it.second }.sortedByDescending { it.createdAt }
fun challenges(s: Snapshot): List<Challenge> = s.records("challenge-", Challenge.serializer()).filter { (owner, c) -> owner == c.creatorID && s.me in c.participantIDs }.map { it.second }.filter { s.answer(it.id, s.me!!) != false || it.creatorID == s.me }.sortedByDescending { it.createdAt }
/** Yes, no, or nothing yet. */
fun Snapshot.answer(about: String, by: String): Boolean? = record(by, "reply-$about", FriendReply.serializer())?.yes
/** Steps and distance aren't shared until the person joins. */
fun Snapshot.mustJoin(c: Challenge) = c.kind.asksToJoin && c.creatorID != me && answer(c.id, me!!) != true
