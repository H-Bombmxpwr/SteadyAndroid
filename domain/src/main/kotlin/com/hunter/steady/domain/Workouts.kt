package com.hunter.steady.domain

import kotlinx.serialization.Serializable
import java.net.URLEncoder
import java.time.LocalDate

// Port of 75/Services/ExerciseDatabase.swift, CustomExerciseLookup.swift, Progression.swift,
// LevelUpView.nextName (ExerciseExtras.swift) and Shared/WidgetLayout.swift (pure parts).

/** One exercise from the bundled free-exercise-db extract (public domain). Field names match Exercises.json. */
@Serializable
data class Exercise(
    val n: String, val c: String, val m: List<String> = emptyList(), val e: String? = null, val l: String? = null,
    val i: List<String> = emptyList(), val p: String? = null, val k: Int? = null, val u: Boolean? = null,
) {
    val name get() = n
    val isCustom get() = u == true
    val photoURLs: List<String> get() {
        val id = p ?: return emptyList()
        // `.urlPathAllowed` keeps "/" etc.; spaces → %20.
        val encoded = id.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return (0 until (k ?: 0)).map { "https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/exercises/$encoded/$it.jpg" }
    }
    val muscles get() = m.joinToString(", ") { it.replaceFirstChar { c -> c.uppercase() } }
    val detail: String get() {
        val parts = mutableListOf(m.firstOrNull()?.cap() ?: c.cap())
        if (e != null && e != "body only") parts.add(e.split(" ").joinToString(" ") { it.cap() })
        else if (e == "body only") parts.add("Bodyweight")
        l?.let { parts.add(it.cap()) }
        return parts.joinToString(" · ")
    }
    private fun String.cap() = split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
}

class ExerciseDatabase(val exercises: List<Exercise>) {
    val muscleGroups: List<String> get() = exercises.flatMap { it.m }.toSet().sorted()
    fun byName(name: String) = exercises.firstOrNull { it.n == name }

    fun search(query: String, muscle: String? = null, limit: Int = 80, extra: List<Exercise> = emptyList()): List<Exercise> {
        val tokens = query.lowercase().split(" ").filter { it.isNotEmpty() }
        var pool = extra + exercises
        if (muscle != null) pool = pool.filter { muscle in it.m }
        if (tokens.isEmpty()) return pool.sortedBy { it.n }.take(limit)
        val scored = mutableListOf<Pair<Exercise, Int>>()
        for (item in pool) {
            val name = item.n.lowercase()
            if (!tokens.all { name.contains(it) }) continue
            var score = 0
            val words = name.split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
            for (t in tokens) if (t in words || (t + "s") in words) score -= 10_000
            score += name.length
            scored.add(item to score)
        }
        return scored.sortedBy { it.second }.take(limit).map { it.first }
    }

    companion object {
        fun parse(json: String) = ExerciseDatabase(FoodJSON.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Exercise.serializer()), json))
    }
}

fun CustomExercise.asExercise() = Exercise(n = name, c = category, m = if (muscle.isEmpty()) emptyList() else listOf(muscle),
    e = equipment.ifEmpty { null }, l = null, i = steps, p = null, k = null, u = true)

fun Plan.customExercise(named: String) = customExercises.firstOrNull { it.name.equals(named, ignoreCase = true) }
fun Plan.exercise(named: String, db: ExerciseDatabase?) = customExercise(named)?.asExercise() ?: db?.byName(named)

object WorkoutTemplates {
    data class TemplateExercise(val name: String, val sets: Int, val reps: Int)
    data class Template(val name: String, val summary: String, val category: WorkoutCategory, val minutes: Int, val exercises: List<TemplateExercise>)
    data class Program(val name: String, val summary: String, val workouts: List<Template>)

    val programs = listOf(
        Program("StrongLifts 5×5", "Two alternating full-body barbell days, 3×/week. Add 5 lb when you complete all sets.", listOf(
            Template("5×5 Workout A", "Squat · Bench · Row", WorkoutCategory.STRENGTH, 60, listOf(
                TemplateExercise("Barbell Squat", 5, 5), TemplateExercise("Barbell Bench Press - Medium Grip", 5, 5), TemplateExercise("Bent Over Barbell Row", 5, 5))),
            Template("5×5 Workout B", "Squat · Press · Deadlift", WorkoutCategory.STRENGTH, 60, listOf(
                TemplateExercise("Barbell Squat", 5, 5), TemplateExercise("Standing Military Press", 5, 5), TemplateExercise("Barbell Deadlift", 1, 5))))),
        Program("Push / Pull / Legs", "The classic 3-day split — run it 3–6 days a week.", listOf(
            Template("Push Day", "Chest, shoulders, triceps", WorkoutCategory.STRENGTH, 60, listOf(
                TemplateExercise("Barbell Bench Press - Medium Grip", 4, 8), TemplateExercise("Barbell Shoulder Press", 3, 10),
                TemplateExercise("Dips - Triceps Version", 3, 10), TemplateExercise("Triceps Pushdown", 3, 12))),
            Template("Pull Day", "Back and biceps", WorkoutCategory.STRENGTH, 60, listOf(
                TemplateExercise("Barbell Deadlift", 3, 5), TemplateExercise("Pullups", 3, 8),
                TemplateExercise("Bent Over Barbell Row", 3, 10), TemplateExercise("Barbell Curl", 3, 12))),
            Template("Leg Day", "Quads, hamstrings, calves", WorkoutCategory.STRENGTH, 60, listOf(
                TemplateExercise("Barbell Squat", 4, 8), TemplateExercise("Romanian Deadlift", 3, 10),
                TemplateExercise("Leg Press", 3, 12), TemplateExercise("Standing Calf Raises", 3, 15))))),
        Program("Couch to 5K", "Run/walk intervals 3×/week — start with week 1 and stretch the run segments as it gets easy.", listOf(
            Template("C25K Run/Walk", "5 min warm-up walk, then alternate 60 s jogging / 90 s walking for 20 min", WorkoutCategory.CARDIO, 30, listOf(
                TemplateExercise("Walking, Treadmill", 1, 1), TemplateExercise("Jogging, Treadmill", 8, 1))))),
    )

    fun apply(t: Template, plan: Plan, now: java.time.Instant): WorkoutPreset {
        val preset = WorkoutPreset(name = t.name, defaultMinutes = t.minutes, category = t.category, notes = t.summary, createdAt = now)
        t.exercises.forEachIndexed { i, e -> preset.exercises.add(PresetExercise(name = e.name, orderIndex = i, sets = e.sets, reps = e.reps)) }
        plan.presets.add(preset)
        return preset
    }
}

object Progression {
    data class LoggedSet(val reps: Int, val weight: Double?, val type: SetType = SetType.NORMAL)
    data class Session(val date: LocalDate, val sets: List<LoggedSet>) {
        /** Sets that count toward progression — warm-ups and drop sets don't. */
        val working get() = sets.filter { it.type.isWorking }

        /**
         * What you did last time in the same slot, for the "Previous" column: the n-th warm-up lines up with the
         * n-th warm-up, the n-th working set (normal or to-failure) with the n-th working set, drop sets with drop sets.
         */
        fun previous(type: SetType, ordinal: Int): LoggedSet? = sets.filter { slot(it.type) == slot(type) }.getOrNull(ordinal)

        companion object { fun slot(t: SetType) = if (t.isWorking) SetType.NORMAL else t }
    }

    /** [ordinal] of each set within its slot (see [Session.previous]), in order. */
    fun ordinals(types: List<SetType>): List<Int> {
        val seen = mutableMapOf<SetType, Int>()
        return types.map { t -> val k = Session.slot(t); val n = seen.getOrDefault(k, 0); seen[k] = n + 1; n }
    }

    /** Label for a set row: "W", "D", "F", or the working-set number (warm-ups and drop sets don't take a number). */
    fun setLabels(types: List<SetType>): List<String> {
        var n = 0
        return types.map { t -> if (t.isWorking) { n += 1; if (t == SetType.FAILURE) "${n}F" else "$n" } else t.badge }
    }
    sealed class Verdict { object Ready : Verdict(); data class NotYet(val setsHit: Int) : Verdict(); object NoHistory : Verdict() }
    data class Suggestion(val verdict: Verdict, val weight: Double?, val reps: Int, val note: String)

    /** The most recent day you did [name]; [before] skips that day and later (editing today shouldn't compare today to itself). */
    fun lastSession(name: String, plan: Plan, before: LocalDate? = null): Session? =
        plan.days.filter { before == null || it.date < before }.sortedByDescending { it.date }.asSequence().mapNotNull { d ->
            val sets = d.workouts.flatMap { it.sets }.filter { it.exerciseName.equals(name, ignoreCase = true) }
            if (sets.isEmpty()) null else Session(d.date, sets.sortedBy { it.setIndex }.map { LoggedSet(it.reps, it.weightLbs, it.type) })
        }.firstOrNull()

    fun defaultIncrement(exercise: Exercise?): Double {
        val lower = setOf("quadriceps", "glutes", "hamstrings", "adductors", "abductors")
        // 10 lb / 5 lb, or 5 kg / 2.5 kg.
        val kilos = Units.use.weight == WeightUnit.KG
        val small = if (kilos) Units.storedWeight(2.5) else 5.0; val large = if (kilos) Units.storedWeight(5.0) else 10.0
        val muscles = exercise?.m
        if (muscles.isNullOrEmpty()) return small
        return if (muscles.any { it in lower }) large else small
    }

    private fun f(v: Double) = Units.lift(v)

    fun suggest(sets: Int, reps: Int, weight: Double?, increment: Double, range: IntRange? = null,
                dropToBottom: Boolean = true, last: Session?): Suggestion {
        val weighted = (weight ?: 0.0) > 0
        if (last == null) return Suggestion(Verdict.NoHistory, weight, reps, "Log this exercise once to get a suggestion.")
        val atWeight = last.working.filter { !weighted || (it.weight ?: 0.0) >= (weight ?: 0.0) - 0.02 }
        val hit = atWeight.count { it.reps >= reps }
        if (range != null && hit >= sets) {
            val counted = atWeight.map { it.reps }.sortedDescending().take(sets)
            val achieved = counted.minOrNull() ?: reps
            if (achieved >= range.last) {
                if (!weighted || weight == null) return Suggestion(Verdict.Ready, weight, range.last,
                    "Every set at the top of ${range.first}–${range.last} — time for a harder variation or some added weight.")
                val next = Units.tidyLift(weight + increment)
                val r = if (dropToBottom) range.first else reps
                val tail = if (dropToBottom) ", back to ${range.first} reps" else ""
                return Suggestion(Verdict.Ready, next, r, "Every set hit ${range.last} at ${f(weight)} — go to ${f(next)}$tail.")
            }
            val nextReps = minOf(range.last, maxOf(reps, achieved) + 1)
            val at = if (weighted) " at ${f(weight!!)}" else ""
            return Suggestion(Verdict.Ready, weight, nextReps, "Every set hit $achieved$at — aim for ${sets}×$nextReps next, working up to ${range.last}.")
        }
        if (hit >= sets) {
            if (weighted && weight != null) {
                val next = Units.tidyLift(weight + increment)
                return Suggestion(Verdict.Ready, next, reps, "Hit all ${sets}×$reps at ${f(weight)} — go to ${f(next)}.")
            }
            return Suggestion(Verdict.Ready, weight, reps + 1, "Hit all ${sets}×$reps — add a rep: ${sets}×${reps + 1}.")
        }
        val at = if (weighted) " at ${f(weight!!)}" else ""
        return Suggestion(Verdict.NotYet(hit), weight, reps, "$hit of $sets sets hit $reps reps$at last time — stay here until they all do.")
    }

    fun suggest(ex: PresetExercise, plan: Plan, db: ExerciseDatabase?, before: LocalDate? = null) = suggest(ex.sets, ex.reps, ex.weightLbs,
        ex.incrementLbs ?: defaultIncrement(plan.exercise(ex.name, db)), ex.repRange, ex.dropToBottomOnIncrease, lastSession(ex.name, plan, before))

    /** `LevelUpView.nextName(after:existing:)` */
    fun nextName(after: String, existing: Set<String>): String {
        var base = after; var n = 2
        val last = after.split(" ").filter { it.isNotEmpty() }.lastOrNull()
        val k = last?.toIntOrNull()
        if (last != null && k != null) { base = after.dropLast(last.length).trim(); n = k + 1 }
        while ("$base $n" in existing) n += 1
        return "$base $n"
    }
}

// MARK: Widget layout (pure)

enum class WidgetMetric(val raw: String, val label: String) {
    CALORIES("calories", "Calories"), PROTEIN("protein", "Protein"), WATER("water", "Water"),
    CARBS("carbs", "Carbs"), WORKOUT("workout", "Workout"), WEIGHT("weight", "Weight"),
    NEXT("next", "Next up"), SLEEP("sleep", "Sleep");
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

enum class WidgetSize(val raw: String, val capacity: Int) { SMALL("small", 1), MEDIUM("medium", 3), LARGE("large", 6) }

/** Deep links keep the source's paths; Android uses the `steady://` scheme (DECISIONS.md). */
enum class WidgetAction(val raw: String, val label: String, val shortLabel: String, val path: String?) {
    LOG_FOOD("logFood", "Log food", "Food", "log-food"), LOG_WATER("logWater", "Add water", "Water", null),
    LOG_WORKOUT("logWorkout", "Log workout", "Workout", "log-workout"), TODAY("today", "Today", "Today", "today"),
    DAY_PLAN("dayPlan", "Day plan", "Plan", "day-plan"), CALENDAR("calendar", "Calendar", "Calendar", "calendar");
    val url get() = path?.let { "steady://$it" }
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

object WidgetLayout {
    const val BUTTON_CAPACITY = 3
    val DEFAULT_BUTTONS = listOf(WidgetAction.LOG_FOOD, WidgetAction.DAY_PLAN, WidgetAction.LOG_WATER)
    const val PROTEIN_BUTTON_CAPACITY = 2
    val DEFAULT_PROTEIN_BUTTONS = listOf(WidgetAction.LOG_FOOD, WidgetAction.TODAY)
    val proteinTapChoices get() = WidgetAction.entries.filter { it.url != null }

    fun defaults(size: WidgetSize, trackedGoals: List<String>?): List<WidgetMetric> {
        val tracked = (trackedGoals ?: DailyGoal.entries.map { it.raw }).toSet()
        val order = mutableListOf<WidgetMetric>()
        if (DailyGoal.CALORIES.raw in tracked) order.add(WidgetMetric.CALORIES)
        if (DailyGoal.PROTEIN.raw in tracked) order.add(WidgetMetric.PROTEIN)
        if (DailyGoal.WATER.raw in tracked) order.add(WidgetMetric.WATER)
        if (DailyGoal.WORKOUT.raw in tracked) order.add(WidgetMetric.WORKOUT)
        for (extra in listOf(WidgetMetric.WEIGHT, WidgetMetric.CARBS, WidgetMetric.CALORIES, WidgetMetric.PROTEIN, WidgetMetric.WATER, WidgetMetric.WORKOUT))
            if (extra !in order) order.add(extra)
        return order.take(size.capacity)
    }

    fun metrics(size: WidgetSize, custom: List<String>?, trackedGoals: List<String>?): List<WidgetMetric> {
        val picked = custom?.mapNotNull { WidgetMetric.from(it) }?.take(size.capacity)
        return if (picked.isNullOrEmpty()) defaults(size, trackedGoals) else picked
    }

    fun buttons(size: WidgetSize, custom: List<String>?): List<WidgetAction> {
        if (size == WidgetSize.SMALL) return emptyList()
        val picked = custom?.mapNotNull { WidgetAction.from(it) } ?: emptyList()
        return if (picked.isEmpty()) DEFAULT_BUTTONS else picked.take(BUTTON_CAPACITY)
    }

    /** [metric] put in slot [at] of [current]; one that's already showing swaps places with what was there. */
    fun placing(metric: WidgetMetric, at: Int, current: List<WidgetMetric>): List<WidgetMetric> {
        if (at !in current.indices) return current
        val out = current.toMutableList(); val was = out.indexOf(metric)
        if (was >= 0) out[was] = out[at]
        out[at] = metric
        return out
    }

    fun proteinTap(raw: String?): WidgetAction = WidgetAction.from(raw)?.takeIf { it.url != null } ?: WidgetAction.LOG_FOOD
    fun proteinButtons(custom: List<String>?): List<WidgetAction> {
        val picked = custom?.mapNotNull { WidgetAction.from(it) } ?: emptyList()
        return if (picked.isEmpty()) DEFAULT_PROTEIN_BUTTONS else picked.take(PROTEIN_BUTTON_CAPACITY)
    }
}

/**
 * Logging a built workout with progressive overload folded in: preload each exercise at the suggested next step,
 * and — if today's sets differ from the workout's targets — optionally save them back as the new targets.
 */
object WorkoutLogging {
    /** Sets for today: the progression suggestion when it says "ready", the workout's targets otherwise. */
    fun plannedSets(preset: WorkoutPreset, plan: Plan, db: ExerciseDatabase?, now: java.time.Instant, before: LocalDate? = null): List<SetLog> =
        preset.orderedExercises.flatMap { ex ->
            val last = Progression.lastSession(ex.name, plan, before)
            val s = Progression.suggest(ex, plan, db, before)
            val reps = if (s.verdict == Progression.Verdict.Ready) s.reps else ex.reps
            val w = if (s.verdict == Progression.Verdict.Ready) s.weight else ex.weightLbs
            // Last time's warm-ups come along as they were; the working sets are today's target.
            val warmups = last?.sets.orEmpty().filter { it.type == SetType.WARMUP }
            warmups.mapIndexed { i, x -> SetLog(exerciseName = ex.name, setIndex = i, reps = x.reps, weightLbs = x.weight, createdAt = now, type = SetType.WARMUP, superset = ex.superset) } +
                (0 until maxOf(1, ex.sets)).map { i -> SetLog(exerciseName = ex.name, setIndex = warmups.size + i, reps = reps, weightLbs = w, createdAt = now, superset = ex.superset) }
        }

    /** The built workout matching a scheduled session's name, if any. */
    fun presetFor(sessionName: String, plan: Plan): WorkoutPreset? =
        plan.presets.firstOrNull { !it.isRestDay && it.name.trim().equals(sessionName.trim(), ignoreCase = true) }

    data class Target(val name: String, val sets: Int, val reps: Int, val weight: Double?)

    private fun <T> mode(values: List<T>, tieBreak: Comparator<T>): T? =
        values.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<T, Int>> { it.value }.thenComparator { a, b -> tieBreak.compare(b.key, a.key) }).firstOrNull()?.key

    /** What today's sets say each exercise's target is: set count, the most common reps and weight (higher wins ties). */
    fun targetsFrom(sets: List<SetLog>): List<Target> = sets.filter { it.reps > 0 && it.type.isWorking }.groupBy { it.exerciseName.trim().lowercase() }.values.map { group ->
        Target(group.first().exerciseName, group.size, mode(group.map { it.reps }, naturalOrder()) ?: 0,
            mode(group.map { it.weightLbs ?: 0.0 }, naturalOrder())?.takeIf { it > 0 })
    }

    /** Human list of changes vs the workout ("Bench Press 3×8 @ 135 → 3×8 @ 140"); empty when nothing differs. */
    fun changes(preset: WorkoutPreset, sets: List<SetLog>, rests: Map<String, Int?>? = null): List<String> {
        val byName = preset.exercises.associateBy { it.name.trim().lowercase() }
        return targetsFrom(sets).mapNotNull { t ->
            val ex = byName[t.name.trim().lowercase()]
            fun txt(s: Int, r: Int, w: Double?) = "$s×$r" + (w?.takeIf { it > 0 }?.let { " @ ${Units.lift(it)}" } ?: "")
            when {
                ex == null -> "${t.name}: new, ${txt(t.sets, t.reps, t.weight)}"
                ex.sets != t.sets || ex.reps != t.reps || (ex.weightLbs ?: 0.0) != (t.weight ?: 0.0) ->
                    "${t.name}: ${txt(ex.sets, ex.reps, ex.weightLbs)} → ${txt(t.sets, t.reps, t.weight)}"
                (ex.superset == null) != (grouped(sets, t.name) == null) -> "${t.name}: ${if (ex.superset == null) "in a superset" else "out of its superset"}"
                rests != null && rests[t.name.trim().lowercase()] != ex.restSeconds -> "${t.name}: rest changed"
                else -> null
            }
        }
    }

    private fun grouped(sets: List<SetLog>, name: String) = sets.firstOrNull { it.exerciseName.trim().equals(name.trim(), ignoreCase = true) }?.superset

    /** Make today's numbers the workout's new targets. Exercises skipped today are left as they were. */
    fun saveToPreset(preset: WorkoutPreset, sets: List<SetLog>, rests: Map<String, Int?>? = null) {
        for (t in targetsFrom(sets)) {
            val ex = preset.exercises.firstOrNull { it.name.trim().equals(t.name.trim(), ignoreCase = true) }
            if (ex == null) { preset.exercises.add(PresetExercise(name = t.name, orderIndex = (preset.exercises.maxOfOrNull { it.orderIndex } ?: -1) + 1, sets = t.sets, reps = t.reps, weightLbs = t.weight, superset = grouped(sets, t.name), restSeconds = rests?.get(t.name.trim().lowercase()))); continue }
            ex.sets = t.sets; ex.reps = t.reps; ex.weightLbs = t.weight; ex.superset = grouped(sets, t.name)
            if (rests != null) ex.restSeconds = rests[t.name.trim().lowercase()]
            // Keep a rep range valid if today's reps went past it.
            val hi = ex.repRangeHigh; if (hi != null && t.reps > hi) ex.repRangeHigh = t.reps
            val lo = ex.repRangeLow; if (lo != null && t.reps < lo) ex.repRangeLow = t.reps
        }
        val ordered = preset.orderedExercises
        Superset.tidy(ordered.map { it.superset }).forEachIndexed { i, id -> ordered[i].superset = id }
    }
}
