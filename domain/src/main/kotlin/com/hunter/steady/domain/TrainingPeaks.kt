package com.hunter.steady.domain

import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Port of 75/Services/ICSParser.swift. */
data class ICSEvent(
    val uid: String,
    val summary: String,
    val description: String?,
    val start: Instant,
    val end: Instant?,
    val isAllDay: Boolean,
) {
    val minutes: Int? get() {
        if (end == null || end <= start || isAllDay) return null
        return ((end.toEpochMilli() - start.toEpochMilli()) / 60_000.0).toInt()
    }
}

object ICSParser {
    private data class Field(val value: String, val params: Map<String, String>)

    fun parse(text: String, zone: ZoneId): List<ICSEvent> {
        val events = mutableListOf<ICSEvent>()
        var current = mutableMapOf<String, Field>()
        var inEvent = false
        for (line in unfold(text)) {
            if (line == "BEGIN:VEVENT") { inEvent = true; current = mutableMapOf(); continue }
            if (line == "END:VEVENT") {
                inEvent = false
                makeEvent(current, zone)?.let { events.add(it) }
                current = mutableMapOf(); continue
            }
            if (!inEvent) continue
            val colon = line.indexOf(':'); if (colon < 0) continue
            val rawName = line.substring(0, colon)
            val value = line.substring(colon + 1)
            val nameParts = rawName.split(";").filter { it.isNotEmpty() }
            val name = nameParts.firstOrNull()?.uppercase() ?: continue
            val params = mutableMapOf<String, String>()
            for (part in nameParts.drop(1)) {
                val kv = part.split("=", limit = 2)
                if (kv.size == 2) params[kv[0].uppercase()] = kv[1]
            }
            current[name] = Field(value, params)
        }
        return events
    }

    private fun unfold(text: String): List<String> {
        val out = mutableListOf<String>()
        for (line in text.replace("\r\n", "\n").replace("\r", "\n").split("\n")) {
            val first = line.firstOrNull()
            if (first == ' ' || first == '\t') { if (out.isNotEmpty()) out[out.size - 1] = out.last() + line.drop(1) }
            else if (line.isNotEmpty()) out.add(line)
        }
        return out
    }

    private fun makeEvent(fields: Map<String, Field>, zone: ZoneId): ICSEvent? {
        val startField = fields["DTSTART"] ?: return null
        val start = date(startField.value, startField.params, zone) ?: return null
        val isAllDay = startField.params["VALUE"]?.uppercase() == "DATE" || startField.value.length == 8
        val end = fields["DTEND"]?.let { date(it.value, it.params, zone) }
        val summary = fields["SUMMARY"]?.let { unescape(it.value) } ?: "Workout"
        val description = fields["DESCRIPTION"]?.let { unescape(it.value) }
        val uid = fields["UID"]?.value ?: "$summary-${start.epochSecond.toDouble()}"
        return ICSEvent(uid, summary, description, start, end, isAllDay)
    }

    private val dateOnly = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val local = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val utc = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")

    fun date(value: String, params: Map<String, String> = emptyMap(), zone: ZoneId): Instant? = try {
        val trimmed = value.trim()
        when {
            trimmed.length == 8 -> LocalDate.parse(trimmed, dateOnly).atStartOfDay(zone).toInstant()
            trimmed.endsWith("Z") -> LocalDateTime.parse(trimmed, utc).toInstant(ZoneOffset.UTC)
            else -> {
                val z = params["TZID"]?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: zone
                LocalDateTime.parse(trimmed, local).atZone(z).toInstant()
            }
        }
    } catch (_: Exception) { null }

    private fun unescape(value: String): String {
        val out = StringBuilder(); var escaped = false
        for (ch in value) {
            if (escaped) {
                when (ch) { 'n', 'N' -> out.append('\n'); '\\' -> out.append('\\'); ',' -> out.append(','); ';' -> out.append(';'); else -> out.append(ch) }
                escaped = false
            } else if (ch == '\\') escaped = true else out.append(ch)
        }
        return out.toString().trim()
    }
}

/** A training calendar other than TrainingPeaks: any app that publishes one. */
@kotlinx.serialization.Serializable
data class TrainingFeedLink(val name: String, val url: String, /** Epoch millis. */ val lastSync: Long? = null) {
    val source get() = "calendar:$name"
    val isIntervals get() = isIntervals(url)
    companion object {
        fun isIntervals(link: String): Boolean {
            val host = TrainingPeaksSync.normalize(link)?.host?.lowercase() ?: return false
            return host == "intervals.icu" || host.endsWith(".intervals.icu")
        }
    }
}

private val feedList = kotlinx.serialization.builtins.ListSerializer(TrainingFeedLink.serializer())

var Plan.trainingFeeds: List<TrainingFeedLink>
    get() = extraFeedsData?.let { runCatching { FoodJSON.json.decodeFromString(feedList, it) }.getOrNull() } ?: emptyList()
    set(v) { extraFeedsData = if (v.isEmpty()) null else FoodJSON.json.encodeToString(feedList, v) }

val Plan.hasTrainingFeed get() = trainingPeaksConnected || trainingFeeds.isNotEmpty()

/** Whether fueling (carbs an hour, sodium, before and after) belongs on screen: athletes always, anyone else once a training plan is linked. */
fun Plan.showsFueling(profile: UserProfile) = profile.mode == AppMode.ATHLETE || hasTrainingFeed

/** The stalest connected calendar's last sync; null when one never has. */
val Plan.oldestFeedSync: Instant? get() {
    val dates = (if (trainingPeaksConnected) listOf(trainingPeaksLastSync) else emptyList()) + trainingFeeds.map { f -> f.lastSync?.let { Instant.ofEpochMilli(it) } }
    return if (dates.any { it == null }) null else dates.filterNotNull().minOrNull()
}

/** Past sessions stay as history. Upcoming ones go with the link: nothing would ever update them again. */
fun Plan.disconnectCalendar(source: String, today: LocalDate) {
    if (source == "trainingpeaks") { trainingPeaksFeedURL = null; trainingPeaksLastSync = null }
    else trainingFeeds = trainingFeeds.filter { it.source != source }
    plannedWorkouts.removeAll { it.source == source && it.date >= today && it.completedAt == null }
}

/** Port of 75/Services/TrainingPeaksSync.swift (pure parts; HTTP lives in :app). */
object TrainingPeaksSync {
    const val PAST_DAYS = 30
    const val FUTURE_DAYS = 120

    data class Result(val added: Int, val updated: Int, val removed: Int, /** The feed held a "you need Premium" notice where the plan should be. */ val needsPremium: Boolean = false) {
        operator fun plus(o: Result) = Result(added + o.added, updated + o.updated, removed + o.removed, needsPremium || o.needsPremium)
        val isEmpty get() = added == 0 && updated == 0 && removed == 0
        val summary: String get() {
            if (needsPremium && added == 0 && updated == 0) return PREMIUM_NOTE
            if (isEmpty) return "Already up to date."
            val parts = mutableListOf<String>()
            if (added > 0) parts.add("$added added"); if (updated > 0) parts.add("$updated updated"); if (removed > 0) parts.add("$removed removed")
            return parts.joinToString(" · ")
        }
    }

    const val PREMIUM_NOTE = "TrainingPeaks only sends planned workouts through this link for Premium accounts, so it sent a notice instead of your plan. Nothing here was changed. Intervals.icu is a free way to bring in a plan. If you have a link from a Premium account, replace this one with it."

    /** TrainingPeaks answers a Basic account's calendar link with an event whose title is an advert for Premium. It isn't a workout. */
    fun isPremiumNotice(title: String): Boolean {
        val t = title.lowercase()
        return "premium" in t && listOf("trainingpeaks", "training peaks", "must", "upgrade", "subscri").any { it in t }
    }

    sealed class SyncError(message: String) : Exception(message) {
        object BadURL : SyncError("That doesn't look like a calendar URL. Copy the whole link, from https:// or webcal:// to the end.")
        class Network(name: String, detail: String) : SyncError("Couldn't reach $name: $detail")
        object NotCalendar : SyncError("That link didn't return a calendar. Make sure you copied the calendar (iCal) link, not the website's address.")
    }

    /** `webcal://` and `http://` → `https://`. Returns null for anything that isn't http(s) with a host. */
    fun normalize(raw: String): URI? {
        var text = raw.trim()
        if (text.isEmpty()) return null
        if (text.lowercase().startsWith("webcal://")) text = "https://" + text.substring("webcal://".length)
        else if (text.lowercase().startsWith("http://")) text = "https://" + text.substring("http://".length)
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https" || uri.host == null) return null
        return uri
    }

    /** Decode bytes the way the source does: UTF-8, else ISO-Latin-1. A download cut short would look like the coach deleting half the plan. */
    fun decodeCalendar(bytes: ByteArray): String {
        val utf8 = runCatching {
            java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        val text = utf8 ?: String(bytes, Charsets.ISO_8859_1)
        if (!text.contains("BEGIN:VCALENDAR") || !text.contains("END:VCALENDAR")) throw SyncError.NotCalendar
        return text
    }

    /** Reconcile one feed against the plan. Only sessions this [source] created are ever removed. */
    fun apply(events: List<ICSEvent>, plan: Plan, tc: TimeContext, source: String = "trainingpeaks", db: ExerciseDatabase? = null): Result {
        val today = tc.today()
        val windowStart = today.minusDays(PAST_DAYS.toLong()); val windowEnd = today.plusDays(FUTURE_DAYS.toLong())
        val inWindow = events.filter { it.start >= tc.startOfDay(windowStart) && it.start <= tc.startOfDay(windowEnd) }
        // Only what's still a workout. A session the coach turned into a rest day keeps its id, and used to stay on the plan because of it.
        val sessions = inWindow.mapNotNull { e -> interpret(e, tc.zone)?.let { e.uid to it } }
        val locked = events.any { isPremiumNotice(it.summary) }
        // A feed only speaks for the days it covers. TrainingPeaks sends about five days of history, so a session older
        // than that has scrolled off, not been cancelled, and stays as the record of what was planned.
        val covered = maxOf(windowStart, minOf(today, inWindow.minOfOrNull { tc.dayOf(it.start) } ?: today))
        return reconcile(sessions, covered, locked, plan, source, tc, db)
    }

    private fun reconcile(sessions: List<Pair<String, ParsedWorkout>>, covered: LocalDate, locked: Boolean, plan: Plan, source: String, tc: TimeContext, db: ExerciseDatabase?): Result {
        val feedIDs = sessions.map { it.first }.toSet(); val windowEnd = tc.today().plusDays(FUTURE_DAYS.toLong())
        val existing = mutableMapOf<String, PlannedWorkout>()
        plan.plannedWorkouts.filter { it.source == source }.forEach { w -> w.externalID?.let { existing[it] = w } }
        // The database keeps one session per calendar id, so a second calendar repeating an id gets one of its own.
        val takenElsewhere = plan.plannedWorkouts.filter { it.source != source }.mapNotNull { it.externalID }.toSet()
        var added = 0; var updated = 0
        for ((uid, p) in sessions) {
            val id = if (uid in takenElsewhere) "$source|$uid" else uid
            val match = existing[id] ?: existing[uid]
            if (match != null) {
                if (match.sync(p.facts)) updated += 1
            } else {
                val created = PlannedWorkout(date = p.date, name = p.name, source = source, externalID = id, createdAt = tc.now())
                created.facts = p.facts
                // Already here from another calendar, and changed by the person: the same changes, or it would show twice.
                plan.plannedWorkouts.firstOrNull { it.edits?.calendar?.date == p.date && isTwin(it, created) }?.let { twin ->
                    created.change(created.facts.keeping(twin.edits!!.mine, twin.facts))
                }
                plan.plannedWorkouts.add(created)
                existing[id] = created // a feed listing one UID twice must not create two sessions
                added += 1
            }
        }
        // Anything imported, inside the days covered, and no longer in the feed. When the feed is locked it says nothing
        // about the plan, so only a notice imported by an earlier version goes.
        val stale = plan.plannedWorkouts.filter {
            it.source == source && (isPremiumNotice(it.name) || (!locked && it.completedAt == null && calendarDate(it) >= covered && calendarDate(it) <= windowEnd &&
                (it.externalID ?: "").removePrefix("$source|") !in feedIDs))
        }.map { it.id }.toSet()
        plan.plannedWorkouts.removeAll { it.id in stale }
        plan.buildImportedWorkouts(tc.today(), tc.now(), db)
        return Result(added, updated, stale.size, needsPremium = locked && sessions.isEmpty())
    }

    /** The day the calendar has it, which is what the feed speaks for. */
    private fun calendarDate(p: PlannedWorkout) = p.edits?.calendar?.date ?: p.date

    /** Compared as the calendars have them, whatever was changed since. */
    private fun isTwin(p: PlannedWorkout, new: PlannedWorkout): Boolean {
        val theirs = p.edits?.calendar ?: return false
        return Plan.areTwins(PlannedWorkout(date = theirs.date, name = theirs.name, minutes = theirs.minutes, source = p.source, createdAt = p.createdAt), new)
    }

    data class ParsedWorkout(val date: LocalDate, val name: String, val minutes: Int, val hour: Int, val minute: Int,
                             val category: WorkoutCategory, val intensity: WorkoutIntensity, val details: String?,
                             val tss: Double?, val distanceMiles: Double?, /** Nothing said how long, so [minutes] is a guess. */ val lengthUnknown: Boolean = false) {
        val facts get() = WorkoutFacts(date, name, minutes, hour, minute, category, intensity, details, tss, distanceMiles, lengthUnknown)
    }

    /** A time in the title is the length, unless it's one part of a round. */
    fun titleDuration(title: String): Int? = if (WorkoutText.runWalk(title) == null) duration(title) else null

    fun interpret(event: ICSEvent, zone: ZoneId): ParsedWorkout? {
        val text = listOf(event.summary, event.description ?: "").joinToString("\n")
        val lower = text.lowercase()
        // Judged by the title: "tomorrow is a rest day" in the notes of a long run used to drop the run.
        val title = cleanName(event.summary).lowercase()
        if (isPremiumNotice(title)) return null
        if ("rest day" in title || title.startsWith("day off") || title == "rest" || title == "off") return null
        // A stated duration, then what the steps add up to, then the calendar's own start and end (often just an hour's
        // slot), and only then a time mentioned somewhere in the notes.
        val found = labelledDuration(text) ?: WorkoutText.minutes(event.summary) ?: titleDuration(event.summary)
            ?: WorkoutText.minutes(event.description ?: "") ?: event.minutes ?: duration(text)
        val minutes = found ?: 60
        if (minutes !in 5..24 * 60) return null
        val local = event.start.atZone(zone)
        val tss = number(text, listOf("planned tss", "tss"))
        val named = category(title)
        return ParsedWorkout(local.toLocalDate(), cleanName(event.summary), minutes,
            if (event.isAllDay) 7 else local.hour, if (event.isAllDay) 0 else local.minute,
            // The title says what the session is; the notes only get a say when it doesn't. "Keep your core tight" doesn't make a ride a gym session.
            if (named == WorkoutCategory.OTHER) category(lower) else named, intensity(lower, tss, minutes), event.description, tss, miles(text), lengthUnknown = found == null)
    }

    fun cleanName(summary: String): String {
        var name = summary
        for (prefix in listOf("Planned:", "Workout:", "TP:")) {
            if (name.lowercase().startsWith(prefix.lowercase())) name = name.drop(prefix.length)
        }
        name = name.trim()
        return name.ifEmpty { "Workout" }
    }

    private val labelled = Regex("(?i)(?:planned\\s+)?(?:duration|time)\\s*[:\\-]?\\s*(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?!\\s*[ap]\\.?m)")
    private val durationHours = Regex("(?i)(?:^|[^\\d.:])(\\d{1,2})(\\.\\d+)?\\s*(?:hours?|hrs?|h)(?![a-z])\\s*(?:(\\d{1,2})(?!\\d)\\s*(?:minutes?|mins?|m)?(?![a-z]))?")
    private val durationMinutes = Regex("(?i)(?:^|[^\\d.:])(\\d{2,3})\\s*(?:minutes?|mins?)\\b")
    private val distance = Regex("(?i)distance\\s*[:\\-]?\\s*(\\d+(?:[.,]\\d+)?)\\s*(km|kilomet|mi\\b|miles?|m\\b|met|yd|yard)?")

    /** "Duration: 1:30" / "Planned Duration: 01:30:00" */
    private fun labelledDuration(text: String): Int? = labelled.find(text)?.let { m ->
        ((m.groupValues[1].toIntOrNull() ?: 0) * 60 + (m.groupValues[2].toIntOrNull() ?: 0)).takeIf { it >= 5 }
    }

    /**
     * Find a planned duration. Handles "Duration: 1:30", "1h 45m", "90 min". The units have to be whole words after a
     * whole number: "6 hill repeats" isn't six hours, and "hold 145 HR" isn't forty-five.
     */
    fun duration(text: String): Int? {
        labelledDuration(text)?.let { return it }
        durationHours.find(text)?.let { m ->
            val hours = (m.groupValues[1] + m.groupValues[2]).toDoubleOrNull() ?: 0.0
            val total = (hours * 60).roundToIntSwift() + (m.groups[3]?.value?.toIntOrNull() ?: 0)
            if (total in 5..12 * 60) return total
        }
        durationMinutes.find(text)?.let { return it.groupValues[1].toIntOrNull() }
        return null
    }

    /** A labelled distance in miles, whatever unit the coach writes in. */
    fun miles(text: String): Double? {
        val m = distance.find(text) ?: return null
        val value = m.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return null
        return when (m.groupValues[2].lowercase()) {
            "km", "kilomet" -> value * 0.621371
            "m", "met" -> value / 1609.34
            "yd", "yard" -> value / 1760
            else -> value
        }
    }

    fun number(text: String, labels: List<String>): Double? {
        for (label in labels) {
            val r = Regex("(?i)" + Regex.escape(label) + "\\s*[:\\-]?\\s*([0-9]+(?:\\.[0-9]+)?)")
            r.find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    /**
     * Map the sport in the title onto the app's coarse workout categories, which is all the fueling engine needs.
     * Matched on the start of each word, so "tomorrow" isn't a row and "skills" isn't a ski.
     */
    fun category(lower: String): WorkoutCategory {
        val words = lower.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        fun has(vararg stems: String) = words.any { w -> stems.any { w.startsWith(it) } }
        // A recovery ride is still a ride.
        return when {
            Sport.named(lower).isNotEmpty() || has("brick", "triathlon", "duathlon", "elliptical", "cardio", "trainer", "skiing", "xc") || "ski" in words -> WorkoutCategory.CARDIO
            has("yoga", "stretch", "mobility", "foam", "pilates", "rehab", "physio") -> WorkoutCategory.MOBILITY
            has("strength", "gym", "weight", "lift", "squat", "deadlift", "bench", "core", "resistance", "crossfit") -> WorkoutCategory.STRENGTH
            has("soccer", "football", "basketball", "tennis", "hockey", "climb", "surf", "golf", "match", "game", "practice") -> WorkoutCategory.SPORTS
            else -> WorkoutCategory.OTHER
        }
    }

    fun intensity(lower: String, tss: Double?, minutes: Int): WorkoutIntensity {
        if (tss != null && tss > 0 && minutes > 0) {
            val perHour = tss / (minutes / 60.0)
            return when { perHour < 55 -> WorkoutIntensity.EASY; perHour < 80 -> WorkoutIntensity.MODERATE; else -> WorkoutIntensity.HARD }
        }
        // Not "interval": run and walk intervals are the gentlest thing a coach sets, and Intervals.icu puts its own name in the notes.
        val hard = listOf("vo2", "threshold", "race", "max", "anaerobic", "sprint", "hard", "hiit", "test", "ftp", "tt ",
            "time trial", "hill repeat", "sweet spot")
        val easy = listOf("recovery", "easy", "z1", "z2", "zone 1", "zone 2", "shakeout", "spin", "active recovery", "openers", "aerobic base")
        return when { hard.any { lower.contains(it) } -> WorkoutIntensity.HARD; easy.any { lower.contains(it) } -> WorkoutIntensity.EASY
            else -> WorkoutIntensity.MODERATE }
    }
}
