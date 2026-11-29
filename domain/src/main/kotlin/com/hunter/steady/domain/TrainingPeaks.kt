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

/** Port of 75/Services/TrainingPeaksSync.swift (pure parts; HTTP lives in :app). */
object TrainingPeaksSync {
    const val PAST_DAYS = 30
    const val FUTURE_DAYS = 120

    data class Result(val added: Int, val updated: Int, val removed: Int) {
        val isEmpty get() = added == 0 && updated == 0 && removed == 0
        val summary: String get() {
            if (isEmpty) return "Already up to date."
            val parts = mutableListOf<String>()
            if (added > 0) parts.add("$added added"); if (updated > 0) parts.add("$updated updated"); if (removed > 0) parts.add("$removed removed")
            return parts.joinToString(" · ")
        }
    }

    sealed class SyncError(message: String) : Exception(message) {
        object BadURL : SyncError("That doesn't look like a calendar URL. Copy the whole link from TrainingPeaks → Account Settings → Calendar Sync.")
        class Network(detail: String) : SyncError("Couldn't reach TrainingPeaks: $detail")
        object NotCalendar : SyncError("That link didn't return a calendar. Make sure you copied the iCal / calendar-sync URL, not the TrainingPeaks website address.")
    }

    /** `webcal://` → `https://`. Returns null for anything that isn't http(s) with a host. */
    fun normalize(raw: String): URI? {
        var text = raw.trim()
        if (text.isEmpty()) return null
        if (text.lowercase().startsWith("webcal://")) text = "https://" + text.substring("webcal://".length)
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (uri.host == null) return null
        return uri
    }

    /** Decode bytes the way the source does: UTF-8, else ISO-Latin-1; must contain BEGIN:VCALENDAR. */
    fun decodeCalendar(bytes: ByteArray): String {
        val utf8 = runCatching {
            java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        val text = utf8 ?: String(bytes, Charsets.ISO_8859_1)
        if (!text.contains("BEGIN:VCALENDAR")) throw SyncError.NotCalendar
        return text
    }

    /** Reconcile against the plan. Only imported sessions are ever removed. */
    fun apply(events: List<ICSEvent>, plan: Plan, tc: TimeContext): Result {
        val today = tc.today()
        val windowStart = tc.startOfDay(today.minusDays(PAST_DAYS.toLong()))
        val windowEnd = tc.startOfDay(today.plusDays(FUTURE_DAYS.toLong()))
        val inWindow = events.filter { it.start >= windowStart && it.start <= windowEnd }
        val feedIDs = inWindow.map { it.uid }.toSet()
        val existing = mutableMapOf<String, PlannedWorkout>()
        plan.plannedWorkouts.filter { it.isImported }.forEach { w -> w.externalID?.let { existing[it] = w } }
        var added = 0; var updated = 0
        for (event in inWindow) {
            val p = interpret(event, tc.zone) ?: continue
            val match = existing[event.uid]
            if (match != null) {
                val changed = match.date != p.date || match.name != p.name || match.minutes != p.minutes ||
                    match.category != p.category || match.intensity != p.intensity || match.hour != p.hour || match.minute != p.minute
                if (changed) {
                    match.date = p.date; match.name = p.name; match.minutes = p.minutes; match.hour = p.hour; match.minute = p.minute
                    match.category = p.category; match.intensity = p.intensity; match.details = p.details; match.tss = p.tss
                    match.distanceMiles = p.distanceMiles
                    updated += 1
                }
            } else {
                val created = PlannedWorkout(date = p.date, name = p.name, minutes = p.minutes, hour = p.hour, minute = p.minute,
                    category = p.category, intensity = p.intensity, details = p.details, source = "trainingpeaks",
                    externalID = event.uid, tss = p.tss, distanceMiles = p.distanceMiles, createdAt = tc.now())
                plan.plannedWorkouts.add(created)
                existing[event.uid] = created // a feed listing one UID twice must not create two sessions
                added += 1
            }
        }
        val startDay = tc.dayOf(windowStart); val endDay = tc.dayOf(windowEnd)
        val stale = plan.plannedWorkouts.filter { it.isImported && it.date >= startDay && it.date <= endDay && (it.externalID ?: "") !in feedIDs }
        val staleIds = stale.map { it.id }.toSet()
        plan.plannedWorkouts.removeAll { it.id in staleIds }
        return Result(added, updated, stale.size)
    }

    data class ParsedWorkout(val date: LocalDate, val name: String, val minutes: Int, val hour: Int, val minute: Int,
                             val category: WorkoutCategory, val intensity: WorkoutIntensity, val details: String?,
                             val tss: Double?, val distanceMiles: Double?)

    fun interpret(event: ICSEvent, zone: ZoneId): ParsedWorkout? {
        val text = listOf(event.summary, event.description ?: "").joinToString("\n")
        val lower = text.lowercase()
        if (lower.contains("rest day") || lower.startsWith("day off")) return null
        val minutes = duration(text) ?: event.minutes ?: 60
        if (minutes < 5) return null
        val local = event.start.atZone(zone)
        val tss = number(text, listOf("planned tss", "tss"))
        val distance = number(text, listOf("planned distance", "distance"))
        return ParsedWorkout(local.toLocalDate(), cleanName(event.summary), minutes,
            if (event.isAllDay) 7 else local.hour, if (event.isAllDay) 0 else local.minute,
            category(lower), intensity(lower, tss, minutes), event.description, tss, distance)
    }

    fun cleanName(summary: String): String {
        var name = summary
        for (prefix in listOf("Planned:", "Workout:", "TP:")) {
            if (name.lowercase().startsWith(prefix.lowercase())) name = name.drop(prefix.length)
        }
        name = name.trim()
        return name.ifEmpty { "Workout" }
    }

    private val durationColon = Regex("(?i)(?:planned\\s+)?duration\\s*[:\\-]?\\s*(\\d{1,2}):(\\d{2})(?::(\\d{2}))?")
    private val durationHours = Regex("(?i)(\\d{1,2})\\s*(?:h|hr|hour)s?\\s*(\\d{1,2})?\\s*(?:m|min)?")
    private val durationMinutes = Regex("(?i)(\\d{2,3})\\s*(?:min|minutes)\\b")

    fun duration(text: String): Int? {
        durationColon.find(text)?.let { m ->
            return (m.groupValues[1].toIntOrNull() ?: 0) * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
        }
        // Swift `firstMatch` returns only the first match; it does not keep searching if that one is < 5 min.
        durationHours.find(text)?.let { m ->
            val total = (m.groupValues[1].toIntOrNull() ?: 0) * 60 + (m.groups[2]?.value?.toIntOrNull() ?: 0)
            if (total >= 5) return total
        }
        durationMinutes.find(text)?.let { return it.groupValues[1].toIntOrNull() }
        return null
    }

    fun number(text: String, labels: List<String>): Double? {
        for (label in labels) {
            val r = Regex("(?i)" + Regex.escape(label) + "\\s*[:\\-]?\\s*([0-9]+(?:\\.[0-9]+)?)")
            r.find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    fun category(lower: String): WorkoutCategory {
        val endurance = listOf("bike", "cycl", "ride", "run", "jog", "swim", "row", "brick", "triathlon", "duathlon", "walk", "hike",
            "ski", "elliptical", "cardio", "mtb", "gravel", "trainer")
        val strength = listOf("strength", "gym", "weight", "lift", "squat", "deadlift", "bench", "core", "resistance", "crossfit")
        val mobility = listOf("yoga", "stretch", "mobility", "foam", "recovery ride", "pilates", "rehab", "physio")
        val sports = listOf("soccer", "football", "basketball", "tennis", "hockey", "climb", "surf", "golf", "match", "game", "practice")
        return when {
            mobility.any { lower.contains(it) } -> WorkoutCategory.MOBILITY
            strength.any { lower.contains(it) } -> WorkoutCategory.STRENGTH
            sports.any { lower.contains(it) } -> WorkoutCategory.SPORTS
            endurance.any { lower.contains(it) } -> WorkoutCategory.CARDIO
            else -> WorkoutCategory.OTHER
        }
    }

    fun intensity(lower: String, tss: Double?, minutes: Int): WorkoutIntensity {
        if (tss != null && tss > 0 && minutes > 0) {
            val perHour = tss / (minutes / 60.0)
            return when { perHour < 55 -> WorkoutIntensity.EASY; perHour < 80 -> WorkoutIntensity.MODERATE; else -> WorkoutIntensity.HARD }
        }
        val hard = listOf("interval", "vo2", "threshold", "race", "max", "anaerobic", "sprint", "hard", "hiit", "test", "ftp", "tt ",
            "time trial", "hill repeat", "sweet spot")
        val easy = listOf("recovery", "easy", "z1", "z2", "zone 1", "zone 2", "shakeout", "spin", "active recovery", "openers", "aerobic base")
        return when { hard.any { lower.contains(it) } -> WorkoutIntensity.HARD; easy.any { lower.contains(it) } -> WorkoutIntensity.EASY
            else -> WorkoutIntensity.MODERATE }
    }
}
