package com.hunter.steady.domain

import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

// Port of Shared/FuelingEngine.swift, Sweat.swift (engine + weather), Cycle.swift (engine).

enum class SaltLoss(val raw: String, val label: String, val cue: String, val sodiumMgPerLiter: Double) {
    LOW("low", "Not salty", "No grit or stinging, kit stays clean", 400.0),
    TYPICAL("typical", "Typical", "Faint marks on a dark shirt now and then", 900.0),
    SALTY("salty", "Salty sweater", "White crust on skin and kit, sweat stings the eyes", 1500.0);
    companion object {
        const val STORAGE_KEY = "sweat.saltLoss"
        fun from(raw: String?) = entries.firstOrNull { it.raw == raw }
    }
}

data class SweatProfile(
    val litersPerHour: Double,
    val saltLoss: SaltLoss,
    val testCount: Int,
    val baselineTempF: Double?,
    val baselineMET: Double,
) {
    val ouncesPerHour get() = litersPerHour * LITERS_TO_OZ
    val sodiumMgPerHour get() = litersPerHour * saltLoss.sodiumMgPerLiter
    fun litersPerHour(forMET: Double): Double {
        if (baselineMET <= 0) return litersPerHour
        return litersPerHour * maxOf(0.35, forMET / baselineMET)
    }
}

object SweatEngine {
    fun profile(tests: List<SweatTest>, saltLoss: SaltLoss, matching: WorkoutCategory? = null,
                intensity: WorkoutIntensity? = null, zone: java.time.ZoneId = java.time.ZoneOffset.UTC): SweatProfile? {
        val usable = tests.filter { it.isPlausible }
        if (usable.isEmpty()) return null
        val newest = usable.maxOf { it.date }
        var weightedSum = 0.0; var weightTotal = 0.0; var tempSum = 0.0; var tempCount = 0.0; var metSum = 0.0
        for (t in usable) {
            val ageDays = maxOf(0, LocalDate.ofInstant(t.date, zone).daysTo(LocalDate.ofInstant(newest, zone)))
            var w = 0.5.pow(ageDays.toDouble() / 120.0)
            if (matching != null && t.category == matching) w *= 2.0
            if (intensity != null && t.intensity == intensity) w *= 1.5
            var rate = t.sweatRateLitersPerHour
            if (intensity != null) rate *= intensity.burnFactor / t.intensity.burnFactor
            weightedSum += rate * w; weightTotal += w; metSum += t.category.metEstimate * w
            t.tempF?.let { tempSum += it; tempCount += 1 }
        }
        if (weightTotal <= 0) return null
        return SweatProfile(weightedSum / weightTotal, saltLoss, usable.size,
            if (tempCount > 0) tempSum / tempCount else null, metSum / weightTotal)
    }
}

data class WeatherContext(
    val tempF: Double,
    val humidityPercent: Double,
    val conditionDescription: String? = null,
    val capturedAt: Instant = Instant.EPOCH,
) {
    val heatIndexF: Double = heatIndex(tempF, humidityPercent)

    enum class Severity(val label: String) { COLD("Cold"), COOL("Cool"), MILD("Mild"), WARM("Warm"), HOT("Hot"), EXTREME("Dangerous heat") }

    val severity: Severity get() = when {
        heatIndexF < 40 -> Severity.COLD
        heatIndexF < 60 -> Severity.COOL
        heatIndexF < 75 -> Severity.MILD
        heatIndexF < 85 -> Severity.WARM
        heatIndexF < 103 -> Severity.HOT
        else -> Severity.EXTREME
    }

    val fluidMultiplier: Double get() = minOf(1.9, maxOf(0.85, 1.0 + (heatIndexF - 70) * 0.012))
    val sodiumMultiplier get() = fluidMultiplier

    val advisory: String? get() = when (severity) {
        Severity.EXTREME -> "Dangerous heat. Move the session earlier, cut the intensity, or take it indoors."
        Severity.HOT -> "Hot. Start fully hydrated, drink to the higher end, and expect to be slower."
        Severity.COLD -> "Cold. Thirst drops in the cold but you're still losing fluid, so drink on a schedule."
        else -> null
    }

    companion object {
        fun heatIndex(t: Double, r: Double): Double {
            val simple = 0.5 * (t + 61.0 + ((t - 68.0) * 1.2) + (r * 0.094))
            if ((simple + t) / 2 < 80) return simple
            var hi = -42.379 + 2.04901523 * t + 10.14333127 * r -
                0.22475541 * t * r - 0.00683783 * t * t -
                0.05481717 * r * r + 0.00122874 * t * t * r +
                0.00085282 * t * r * r - 0.00000199 * t * t * r * r
            if (r < 13 && t >= 80 && t <= 112) hi -= ((13 - r) / 4) * sqrt((17 - abs(t - 95)) / 17)
            else if (r > 85 && t >= 80 && t <= 87) hi += ((r - 85) / 10) * ((87 - t) / 5)
            return hi
        }
    }
}

data class FuelingPlan(
    val category: WorkoutCategory,
    val intensity: WorkoutIntensity,
    val minutes: Int,
    val carbsPerHour: Int,
    val duringCarbs: Int,
    val fluidOzPerHour: Int,
    val sodiumMgPerHour: Int,
    val preCarbs: Int,
    val recoveryCarbs: Int,
    val recoveryProtein: Int,
    val burnCalories: Int,
    val fluidIsMeasured: Boolean,
    val weather: WeatherContext?,
    val advisories: List<String>,
    /** The burn came off a watch rather than out of the formula. */
    val burnIsMeasured: Boolean = false,
) {
    val needsInWorkoutFuel get() = carbsPerHour > 0
    val totalFluidOz get() = (fluidOzPerHour.toDouble() * minutes.toDouble() / 60.0).roundToIntSwift()

    val headline: String get() = when {
        needsInWorkoutFuel -> "Aim for $carbsPerHour g carbs/hr during — about $duringCarbs g across the session."
        minutes >= 45 && (category == WorkoutCategory.CARDIO || category == WorkoutCategory.SPORTS) ->
            "Short enough to run on breakfast — just hydrate and refuel after."
        else -> "Fuel is mostly before and after — protein for recovery matters most."
    }

    val carbRationale: String get() = when (category) {
        WorkoutCategory.CARDIO, WorkoutCategory.SPORTS ->
            if (needsInWorkoutFuel) "Endurance work past an hour outruns stored glycogen, so eat carbs during the session too."
            else "Under an hour, stored glycogen covers it, so you don't need to eat during."
        WorkoutCategory.STRENGTH -> "Lifting uses glycogen slowly. Have carbs before, and carbs and protein after."
        WorkoutCategory.MOBILITY -> "Low demand — no special fueling. Normal meals cover this."
        WorkoutCategory.OTHER -> "Fueled as a moderate mixed session: something before, protein and carbs after."
    }
}

object FuelingEngine {
    const val MAX_FLUID_OZ_PER_HOUR = 34

    private fun isEndurance(c: WorkoutCategory) = c == WorkoutCategory.CARDIO || c == WorkoutCategory.SPORTS
    private fun baseMET(c: WorkoutCategory) = when (c) {
        WorkoutCategory.CARDIO -> 8.5; WorkoutCategory.SPORTS -> 7.5; WorkoutCategory.STRENGTH -> 5.0
        WorkoutCategory.MOBILITY -> 2.8; WorkoutCategory.OTHER -> 6.0
    }

    /**
     * What a session costs on top of the day: MET × kg × hours, scaled by how hard it is. One MET is what the body spends
     * sitting still, and the day's base already has that hour in it.
     */
    fun estimatedBurn(category: WorkoutCategory, intensity: WorkoutIntensity, minutes: Int, bodyweightLbs: Double): Double =
        maxOf(0.0, baseMET(category) * intensity.burnFactor - 1) * maxOf(30.0, bodyweightLbs * LB_TO_KG) * maxOf(0, minutes) / 60.0

    fun plan(category: WorkoutCategory, intensity: WorkoutIntensity, minutes: Int, bodyweightLbs: Double,
             sweat: SweatProfile? = null, weather: WeatherContext? = null, cyclePhase: CyclePhase? = null): FuelingPlan {
        val kg = maxOf(30.0, bodyweightLbs * LB_TO_KG)
        val hours = maxOf(0, minutes).toDouble() / 60.0
        val burn = estimatedBurn(category, intensity, minutes, bodyweightLbs)

        var perHour = 0
        if (isEndurance(category)) {
            perHour = when { hours < 1.0 -> 0; hours < 1.5 -> 30; hours < 2.5 -> 55; else -> 80 }
            if (perHour > 0) perHour = when (intensity) {
                WorkoutIntensity.EASY -> maxOf(20, perHour - 10)
                WorkoutIntensity.MODERATE -> perHour
                WorkoutIntensity.HARD -> minOf(if (hours < 2.5) 60 else 90, perHour + 10)
            }
        }
        val duringCarbs = (perHour.toDouble() * hours).roundToIntSwift()

        val longEnough = isEndurance(category) && hours >= 1.0
        var fluid: Double; var sodium: Double
        val advisories = mutableListOf<String>()
        if (sweat != null) {
            val scaled = sweat.litersPerHour(baseMET(category) * intensity.burnFactor)
            fluid = scaled * 33.814 * 0.8
            sodium = scaled * sweat.saltLoss.sodiumMgPerLiter
            val baseline = sweat.baselineTempF
            if (weather != null && baseline != null) {
                val ratio = weather.fluidMultiplier / WeatherContext(baseline, 50.0).fluidMultiplier
                fluid *= ratio; sodium *= ratio
            }
        } else {
            if (isEndurance(category)) {
                when (intensity) {
                    WorkoutIntensity.EASY -> { fluid = 16.0; sodium = if (longEnough) 300.0 else 0.0 }
                    WorkoutIntensity.MODERATE -> { fluid = 20.0; sodium = if (longEnough) 500.0 else 200.0 }
                    WorkoutIntensity.HARD -> { fluid = 24.0; sodium = if (longEnough) 700.0 else 300.0 }
                }
            } else { fluid = 12.0; sodium = 0.0 }
            if (weather != null) { fluid *= weather.fluidMultiplier; sodium *= weather.sodiumMultiplier }
            if (hours >= 1.0 && isEndurance(category)) advisories.add(
                "These fluid numbers are population averages. A sweat test gives your own.")
        }
        if (cyclePhase != null) { fluid *= cyclePhase.fluidMultiplier; sodium *= cyclePhase.fluidMultiplier }
        weather?.advisory?.let { advisories.add(0, it) }

        val capped = minOf(MAX_FLUID_OZ_PER_HOUR.toDouble(), fluid)
        if (fluid > MAX_FLUID_OZ_PER_HOUR) {
            sodium *= capped / fluid
            advisories.add("Your losses run higher than most people can absorb mid-session — capped at ${Units.perHour(MAX_FLUID_OZ_PER_HOUR.toDouble())} here. Start fully topped up, expect to finish down a little, and make up the rest of the fluid and salt afterwards.")
        }
        if (minutes < 30 && !isEndurance(category)) sodium = 0.0

        var preCarbs = 0
        if (isEndurance(category) && hours >= 1.0) {
            val perKg = if (hours >= 2.0) 1.0 else 0.5
            preCarbs = (kg * perKg * intensity.burnFactor).roundToIntSwift()
        } else if (category == WorkoutCategory.STRENGTH) preCarbs = (kg * 0.3).roundToIntSwift()

        val recoveryCarbs = if (isEndurance(category)) (kg * (if (hours >= 1.0) 1.0 else 0.5)).roundToIntSwift()
        else (kg * 0.5).roundToIntSwift()
        val recoveryProtein = if (minutes >= 20) (kg * 0.3).roundToIntSwift() else 0

        return FuelingPlan(category, intensity, minutes, perHour, duringCarbs, capped.roundToIntSwift(),
            sodium.roundToIntSwift(), preCarbs, recoveryCarbs, recoveryProtein, burn.roundToIntSwift(),
            sweat != null, weather, advisories)
    }

    fun plan(session: TrainingSession, bodyweightLbs: Double, sweat: SweatProfile? = null,
             weather: WeatherContext? = null, cyclePhase: CyclePhase? = null): FuelingPlan {
        var result = plan(session.category, session.intensity, session.minutes, bodyweightLbs, sweat, weather, cyclePhase)
        // Running and walking burn differently, and a session of both is neither. METs: an easy jog 8.3, a brisk walk 3.8.
        if (session.category == WorkoutCategory.CARDIO) WorkoutText.runWalk(session.name + "\n" + (session.details ?: ""))?.let { mix ->
            val met = 8.3 * mix.runShare + 3.8 * (1 - mix.runShare)
            result = result.copy(burnCalories = ((met - 1) * maxOf(30.0, bodyweightLbs * LB_TO_KG) * session.minutes / 60).roundToIntSwift())
        }
        val measured = session.recorded?.calories?.takeIf { it > 0 } ?: return result
        return result.copy(burnCalories = measured, burnIsMeasured = true)
    }
}

// MARK: Cycle

enum class CyclePhase(val raw: String, val label: String, val note: String, val shortNote: String) {
    MENSTRUAL("menstrual", "Menstrual",
        "Iron losses are real this week — keep red meat, beans, or lentils in the rotation. Train as you feel.",
        "Iron matters this week. Train as you feel."),
    FOLLICULAR("follicular", "Follicular",
        "Rising oestrogen, generally good tolerance for hard work. A reasonable window to put the harder sessions if you get to choose.",
        "Good window for the harder sessions."),
    OVULATORY("ovulatory", "Ovulatory",
        "Peak oestrogen. Some people notice joints feeling looser — worth a longer warm-up before anything explosive.",
        "Warm up thoroughly before anything explosive."),
    LUTEAL("luteal", "Luteal",
        "Core temperature runs a touch higher, so hot sessions feel harder and you'll sweat sooner. Appetite and fluid retention often rise — a scale jump this week is usually water.",
        "Scale jumps this week are usually water.");
    val fluidMultiplier get() = if (this == LUTEAL) 1.05 else 1.0
}

data class CycleStatus(
    val phase: CyclePhase,
    val dayOfCycle: Int,
    val cycleLength: Int,
    val predictedNextStart: LocalDate?,
    val isEstimate: Boolean,
    val loggedCycles: Int,
) {
    fun daysUntilNext(today: LocalDate): Int? = predictedNextStart?.let { today.daysTo(it) }
}

object CycleEngine {
    const val DEFAULT_CYCLE_LENGTH = 28
    const val DEFAULT_PERIOD_LENGTH = 5

    fun averageCycleLength(entries: List<CycleEntry>): Pair<Int, Int> {
        val starts = entries.map { it.startDate }.sorted()
        if (starts.size < 2) return DEFAULT_CYCLE_LENGTH to 0
        val gaps = starts.zipWithNext { a, b -> a.daysTo(b) }.filter { it in 21..45 }
        if (gaps.isEmpty()) return DEFAULT_CYCLE_LENGTH to 0
        val recent = gaps.takeLast(6)
        return (recent.sum().toDouble() / recent.size).roundToIntSwift() to recent.size
    }

    fun averagePeriodLength(entries: List<CycleEntry>): Int {
        val lengths = entries.mapNotNull { it.periodLength }.filter { it in 1..12 }
        if (lengths.isEmpty()) return DEFAULT_PERIOD_LENGTH
        return (lengths.sum().toDouble() / lengths.size).roundToIntSwift()
    }

    fun status(entries: List<CycleEntry>, on: LocalDate): CycleStatus? {
        val sorted = entries.sortedBy { it.startDate }
        val current = sorted.lastOrNull { it.startDate <= on } ?: return null
        val (cycleLength, samples) = averageCycleLength(sorted)
        val periodLength = current.periodLength ?: averagePeriodLength(sorted)
        val dayOfCycle = current.startDate.daysTo(on) + 1
        val ovulationDay = maxOf(periodLength + 1, cycleLength - 14)
        val phase = when {
            dayOfCycle < 1 -> CyclePhase.MENSTRUAL
            dayOfCycle <= periodLength -> CyclePhase.MENSTRUAL
            dayOfCycle < ovulationDay - 1 -> CyclePhase.FOLLICULAR
            dayOfCycle <= ovulationDay + 1 -> CyclePhase.OVULATORY
            else -> CyclePhase.LUTEAL
        }
        return CycleStatus(phase, maxOf(1, dayOfCycle), cycleLength, current.startDate.plusDays(cycleLength.toLong()),
            samples < 2, sorted.size)
    }
}

// MARK: Fasting (Shared/Fasting.swift)

object Fasting {
    const val ENABLED_KEY = "fasting.enabled"
    const val TARGET_HOURS_KEY = "fasting.targetHours"
    fun targetHours(stored: Int) = if (stored == 0) 16 else stored

    data class Status(val lastFood: Instant, val firstFoodToday: Instant?) {
        fun fastedHours(now: Instant) = maxOf(0.0, (now.toEpochMilli() - lastFood.toEpochMilli()) / 3_600_000.0)
    }

    fun status(plan: Plan, tc: TimeContext, now: Instant = tc.now()): Status? {
        val today = tc.dayOf(now)
        val cutoff = today.minusDays(3)
        val recent = plan.days.filter { it.date >= cutoff }.flatMap { it.foods }.filter { it.occurredAt <= now }
        val last = recent.maxOfOrNull { it.occurredAt } ?: return null
        val firstToday = recent.filter { tc.dayOf(it.occurredAt) == today }.minOfOrNull { it.occurredAt }
        return Status(last, firstToday)
    }

    fun eatingWindows(days: List<DayLog>): List<Pair<LocalDate, Double>> = days.mapNotNull { d ->
        val times = d.foods.map { it.occurredAt }
        val first = times.minOrNull() ?: return@mapNotNull null
        val last = times.maxOrNull()!!
        d.date to (last.toEpochMilli() - first.toEpochMilli()) / 3_600_000.0
    }
}
