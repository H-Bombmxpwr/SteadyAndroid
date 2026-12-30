package com.hunter.steady.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.time.LocalDate
import java.time.ZoneId

// Port of Shared/ModeSwitch.swift: switching modes, and keeping a finished day's targets from moving with them.

/** What a mode was set to when it was last in use, so going back to it is going back. */
@Serializable
data class ModeSettings(
    val pace: Double,
    val eatAtMaintenance: Boolean,
    /** A budget typed in by hand. It means something different in each mode: athlete's is the whole day, the others' has workouts added on top. */
    val budget: Int? = null,
)

/** The targets a day finished with. A later switch, or a new goal, is about the days from then on. */
@Serializable
data class SavedTargets(
    val calories: Int, val protein: Int, val water: Int, val carbs: Int? = null, val fat: Int? = null, val netCarbs: Boolean = false,
    val load: String? = null,
    /** The training that was in [calories], and the weight it was worked out at: a workout logged late still moves the day. */
    val burn: Int, val weight: Double, val countsTraining: Boolean,
) {
    fun targets(burnNow: Int) = DailyTargets(calories + (if (countsTraining) burnNow - burn else 0), protein, water, carbs, fat,
        load?.let { l -> TrainingLoad.entries.firstOrNull { it.raw == l } }, netCarbs)

    companion object {
        fun of(t: DailyTargets, burn: Int, weight: Double, countsTraining: Boolean) = SavedTargets(t.calories, t.proteinGrams, t.waterOunces,
            t.carbGrams, t.fatGrams, t.netCarbs, t.trainingLoad?.raw, burn, weight, countsTraining)
    }
}

var DayLog.savedTargets: SavedTargets?
    get() = targetsData?.let { runCatching { FoodJSON.json.decodeFromString(SavedTargets.serializer(), it) }.getOrNull() }
    set(v) { targetsData = v?.let { FoodJSON.json.encodeToString(SavedTargets.serializer(), it) } }

private val modeMap = MapSerializer(String.serializer(), ModeSettings.serializer())

var Plan.modeSettings: Map<String, ModeSettings>
    get() = modeSettingsData?.let { runCatching { FoodJSON.json.decodeFromString(modeMap, it) }.getOrNull() } ?: emptyMap()
    set(v) { modeSettingsData = if (v.isEmpty()) null else FoodJSON.json.encodeToString(modeMap, v) }

/** Everything trained on a date, planned or not: an unplanned ride burns the same as a planned one. */
fun Plan.trainedOn(date: LocalDate, zone: ZoneId): List<TrainingSession> =
    sessions(date, zone) + bonusWorkouts(date, zone).filter { it.minutes > 0 }.map { TrainingSession.of(it, zone) }

/** Change mode. What's set in one is there again on the way back, and the days already finished keep the targets they had. */
fun Plan.switchMode(profile: UserProfile, new: AppMode, tc: TimeContext) {
    val old = profile.mode
    if (new == old) return
    keepPastTargets(profile, tc)
    val all = modeSettings + (old.raw to ModeSettings(paceLbsPerWeek, eatAtMaintenance, calorieBudgetOverride))
    modeSettings = all
    profile.mode = new
    val back = all[new.raw] ?: when (new) {
        // A deficit is something an athlete chooses, never inherits.
        AppMode.ATHLETE, AppMode.GENERAL_HEALTH -> ModeSettings(0.0, true)
        AppMode.WEIGHT_LOSS -> ModeSettings(if (paceLbsPerWeek > 0) paceLbsPerWeek else 1.0, false)
    }
    paceLbsPerWeek = back.pace; eatAtMaintenance = back.eatAtMaintenance; calorieBudgetOverride = back.budget
}

/** Write down the targets of every finished day that has none yet. [oldBudget] is for days from before the base stopped counting exercise. */
fun Plan.keepPastTargets(profile: UserProfile, tc: TimeContext, oldBudget: Boolean = false): Int {
    val today = tc.today()
    val open = days.filter { it.date < today && it.targetsData == null && it.hasActivity }
    if (open.isEmpty()) return 0
    val book = TargetBook(profile, this, tc, oldBudget)
    val saved = open.map { it to book.saved(it.date) }
    saved.forEach { (day, t) -> day.savedTargets = t }
    return open.size
}

/** Days are written down as they finish: before every change to the journal, and when it's opened. */
object TargetHistory {
    /** Exercise was in the base, and added again for each workout. */
    const val OLD = 1
    /** The budget came down when that stopped, and they haven't read why. */
    const val EXPLAIN = 2
    const val CURRENT = 3

    fun isBehind(plan: Plan, tc: TimeContext): Boolean {
        val today = tc.today()
        return plan.targetsMethod < EXPLAIN || plan.days.any { it.date < today && it.targetsData == null && it.hasActivity }
    }

    fun update(plan: Plan, profile: UserProfile, tc: TimeContext) {
        if (plan.targetsMethod >= EXPLAIN) { plan.keepPastTargets(profile, tc); return }
        val kept = plan.keepPastTargets(profile, tc, oldBudget = true)
        plan.targetsMethod = if (kept > 0 && profile.mode != AppMode.ATHLETE && plan.fuelTrainingDays && plan.calorieBudgetOverride == null) EXPLAIN else CURRENT
    }
}
