package com.hunter.steady.domain

import kotlinx.serialization.Serializable
import java.time.LocalDate

// Port of Shared/PlanEdits.swift: changing a workout that came from a calendar, without the next sync changing it back.

object LocalDateSerializer : kotlinx.serialization.KSerializer<LocalDate> {
    override val descriptor = kotlinx.serialization.descriptors.PrimitiveSerialDescriptor("LocalDate", kotlinx.serialization.descriptors.PrimitiveKind.STRING)
    override fun serialize(encoder: kotlinx.serialization.encoding.Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: kotlinx.serialization.encoding.Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

/** Everything about a planned workout that can be changed. */
@Serializable
data class WorkoutFacts(
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    val name: String, val minutes: Int, val hour: Int, val minute: Int,
    val category: WorkoutCategory, val intensity: WorkoutIntensity,
    val details: String? = null, val tss: Double? = null, val miles: Double? = null, val lengthUnknown: Boolean = false,
) {
    enum class Field { DAY, TIME, NAME, LENGTH, TYPE, EFFORT, NOTES }

    /** The fields where this differs from [other]. */
    fun changes(other: WorkoutFacts): Set<Field> = buildSet {
        if (date != other.date) add(Field.DAY)
        if (hour != other.hour || minute != other.minute) add(Field.TIME)
        if (name != other.name) add(Field.NAME)
        // Agreeing with a guess settles it.
        if (minutes != other.minutes || (other.lengthUnknown && !lengthUnknown)) add(Field.LENGTH)
        if (category != other.category) add(Field.TYPE)
        if (intensity != other.intensity) add(Field.EFFORT)
        if ((details ?: "") != (other.details ?: "")) add(Field.NOTES)
    }

    /** This, with some fields kept as they are in [other]. */
    fun keeping(fields: Set<Field>, other: WorkoutFacts): WorkoutFacts {
        var out = this
        if (Field.DAY in fields) out = out.copy(date = other.date)
        if (Field.TIME in fields) out = out.copy(hour = other.hour, minute = other.minute)
        if (Field.NAME in fields) out = out.copy(name = other.name)
        if (Field.LENGTH in fields) out = out.copy(minutes = other.minutes, lengthUnknown = false)
        if (Field.TYPE in fields) out = out.copy(category = other.category)
        if (Field.EFFORT in fields) out = out.copy(intensity = other.intensity)
        if (Field.NOTES in fields) out = out.copy(details = other.details)
        // A published score is for the workout as published.
        if (Field.LENGTH in fields || Field.EFFORT in fields) out = out.copy(tss = null)
        return out
    }
}

/** What the person changed on a calendar's workout, and the calendar's own version of it, kept up to date underneath. */
@Serializable
data class PlanEdits(val mine: Set<WorkoutFacts.Field>, val calendar: WorkoutFacts, /** The calendar moved it too, after the person did. */ val movedThere: Boolean = false)

var PlannedWorkout.edits: PlanEdits?
    get() = editsData?.let { runCatching { FoodJSON.json.decodeFromString(PlanEdits.serializer(), it) }.getOrNull() }
    set(v) { editsData = v?.let { FoodJSON.json.encodeToString(PlanEdits.serializer(), it) } }

var PlannedWorkout.facts: WorkoutFacts
    get() = WorkoutFacts(date, name, minutes, hour, minute, category, intensity, details, tss, distanceMiles, lengthUnknown)
    set(v) {
        // A different session now, so it earns its own workout.
        if (name != v.name) workoutBuilt = false
        date = v.date; name = v.name; minutes = v.minutes; hour = v.hour; minute = v.minute; category = v.category; intensity = v.intensity
        details = v.details; tss = v.tss; distanceMiles = v.miles; lengthUnknown = v.lengthUnknown
    }

/** The person's own change. On a calendar's workout, what differs from the calendar is theirs from now on. */
fun PlannedWorkout.change(new: WorkoutFacts) {
    val before = facts
    if (!isImported) { facts = before.keeping(new.changes(before), new); return }
    val calendar = edits?.calendar ?: before
    val mine = new.changes(calendar)
    facts = calendar.keeping(mine, new)
    edits = if (mine.isEmpty()) null else PlanEdits(mine, calendar)
}

/** The calendar's latest version: everything the person hasn't changed. True when something did. */
fun PlannedWorkout.sync(new: WorkoutFacts): Boolean {
    val before = facts; val had = edits
    if (had == null) { facts = new; return new != before }
    // The two may have come to agree.
    val mine = had.mine intersect before.changes(new)
    var moved = if (had.calendar.date != new.date) WorkoutFacts.Field.DAY in had.mine else had.movedThere
    if (WorkoutFacts.Field.DAY !in mine) moved = false
    val kept = PlanEdits(mine, new, moved)
    facts = new.keeping(mine, before)
    edits = kept.takeIf { mine.isNotEmpty() }
    return facts != before || edits != had
}

/** The stored workout behind a session on a date. A weekly one is written out for that date first, so only that date changes. */
fun Plan.stored(session: TrainingSession, on: LocalDate, tc: TimeContext): PlannedWorkout? {
    if (session.origin == TrainingSession.Origin.SCHEDULE) writeOutWeekly(on, tc)
    return peek(session, on)
}

/** The same, changing nothing: null for a weekly session that hasn't been written out. */
fun Plan.peek(session: TrainingSession, on: LocalDate): PlannedWorkout? = plannedWorkouts(on).firstOrNull {
    val s = TrainingSession.of(it)
    if (session.origin == TrainingSession.Origin.SCHEDULE) s.skipKey == session.skipKey else s.id == session.id
}

/** Set by a friend or a coach, it's theirs to change. */
fun Plan.canEdit(s: TrainingSession) = canMove(s) && !s.fromCoach

/** Change one workout, on one date. */
fun Plan.edit(session: TrainingSession, on: LocalDate, to: WorkoutFacts, tc: TimeContext): Boolean {
    if (!canEdit(session)) return false
    val planned = stored(session, on, tc) ?: return false
    val from = planned.date
    // Its time is in the workout now, not in a drag on that day.
    dayLog(on)?.setMovedTime(DayLog.moveKey(session.skipKey), null)
    val others = twins(planned); val changed = to.changes(planned.facts)
    if (from != to.date) writeOutWeekly(to.date, tc)
    planned.change(to)
    // Their own names and notes stay, and only the change is copied.
    others.forEach { it.change(it.facts.keeping(changed, to)) }
    if (from != to.date) keepEmptied(from, tc)
    return true
}

/** Take back every change, on the day the calendar has it. */
fun Plan.useCalendarVersion(session: TrainingSession, on: LocalDate, tc: TimeContext): LocalDate? {
    val planned = stored(session, on, tc) ?: return null
    val to = planned.edits?.calendar?.date ?: return null
    val from = planned.date
    dayLog(on)?.setMovedTime(DayLog.moveKey(session.skipKey), null)
    val all = listOf(planned) + twins(planned)
    if (from != to) writeOutWeekly(to, tc)
    for (p in all) { p.facts = p.edits?.calendar ?: continue; p.edits = null }
    if (from != to) keepEmptied(from, tc)
    return to
}

/** With nothing dated left, the weekly schedule would fill the day again. */
fun Plan.keepEmptied(date: LocalDate, tc: TimeContext) {
    if (!hasOwnPlan(date) && scheduledWorkouts(date).isNotEmpty()) addRest(date, tc.now())
}

/** The same workout from another connected calendar. It's hidden behind this one, and would come out if only this one changed. */
private fun Plan.twins(planned: PlannedWorkout): List<PlannedWorkout> =
    if (!planned.isImported) emptyList() else plannedWorkouts(planned.date).filter { it !== planned && Plan.areTwins(it, planned) }
