package com.hunter.steady.domain

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** Clock text for minutes-of-day, used by engine-authored strings. 12-hour US style unless set. */
object ClockText {
    @Volatile var use24Hour: Boolean = false
    fun format(minutesOfDay: Int): String {
        val m = ((minutesOfDay % 1440) + 1440) % 1440
        val h = m / 60; val min = m % 60
        if (use24Hour) return "%02d:%02d".format(h, min)
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "%d:%02d %s".format(h12, min, if (h < 12) "AM" else "PM")
    }
}

/** Port of Shared/IronCoach.swift. Dietary context only — never a supplement recommendation. */
object IronCoach {
    enum class Status(val raw: String, val label: String) {
        DEPLETED("depleted", "Iron stores depleted"), LOW("low", "Iron stores low"),
        WATCH("watch", "Iron on the low side"), STOCKED("stocked", "Iron stores look fine");
        val isActionable get() = this == DEPLETED || this == LOW || this == WATCH
        val steersMeals get() = this == DEPLETED || this == LOW
    }

    data class Finding(
        val status: Status, val ferritin: Double?, val hemoglobin: Double?, val transferrinSaturation: Double?,
        val measuredOn: LocalDate, val headline: String, val explanation: String, val actions: List<String>,
        val mealNote: String, val staleness: String?,
    ) {
        val isActionable get() = status.isActionable
        val promptLine: String get() {
            val parts = mutableListOf<String>()
            ferritin?.let { parts.add("ferritin ${it.toInt()} ng/mL") }
            hemoglobin?.let { parts.add("hemoglobin ${"%.1f".format(it)} g/dL") }
            transferrinSaturation?.let { parts.add("transferrin saturation ${it.toInt()}%") }
            return parts.joinToString(", ")
        }
    }

    const val FERRITIN_DEPLETED = 20.0
    const val FERRITIN_LOW = 30.0
    const val FERRITIN_WATCH = 50.0

    fun hemoglobinFloor(sex: BiologicalSex) = if (sex == BiologicalSex.MALE) 13.5 else 12.0

    fun dailyIronTargetMg(sex: BiologicalSex, age: Int, isAthlete: Boolean, plantBased: Boolean = false): Double {
        var base = if (sex == BiologicalSex.FEMALE) (if (age >= 51) 8.0 else 18.0) else 8.0
        if (isAthlete) base *= 1.5
        if (plantBased) base *= 1.8
        return (base * 10).swiftRounded() / 10
    }

    fun evaluate(labs: LabResult?, sex: BiologicalSex, today: LocalDate): Finding? {
        if (labs == null || !labs.hasIronMarkers) return null
        val f = labs.ferritin; val hgb = labs.hemoglobin; val sat = labs.transferrinSaturation
        val floor = hemoglobinFloor(sex)
        var status = when {
            f == null -> Status.STOCKED
            f < FERRITIN_DEPLETED -> Status.DEPLETED
            f < FERRITIN_LOW -> Status.LOW
            f < FERRITIN_WATCH -> Status.WATCH
            else -> Status.STOCKED
        }
        if (hgb != null && hgb < floor && status != Status.DEPLETED) status = if (hgb < floor - 1.0) Status.DEPLETED else Status.LOW
        if (sat != null && sat < 20 && (status == Status.STOCKED || status == Status.WATCH)) status = Status.LOW
        val ageDays = labs.date.daysTo(today)
        val staleness = when {
            ageDays < 180 -> null
            ageDays < 400 -> "This panel is about ${ageDays / 30} months old — iron moves slowly, but it does move."
            else -> "This panel is over a year old. Worth a fresh draw before leaning on it."
        }
        return Finding(status, f, hgb, sat, labs.date, headline(status, f), explanation(status, hgb, sat, floor),
            actions(status), mealNote(status), staleness)
    }

    private fun headline(s: Status, f: Double?) = if (f == null) s.label else "${s.label} — ferritin ${f.toInt()} ng/mL"

    private fun explanation(s: Status, hgb: Double?, sat: Double?, floor: Double): String = when (s) {
        Status.DEPLETED -> "Ferritin this low means the tank is empty, not just down. This is the range where sessions feel harder than the numbers say they should, recovery drags, and adaptation stalls — and it usually shows up long before a blood count looks wrong. Food helps, but this is the one to take to a doctor."
        Status.LOW -> {
            var t = "Most sports-medicine guidance wants an athlete above about 30 ng/mL. Below that, the iron is there to carry oxygen day to day but there's nothing left over for building new red cells, which is exactly what training asks for."
            if (hgb != null && hgb < floor) t += " Hemoglobin is under ${formatSwiftNumber(floor)} g/dL too, so it's already showing in the blood count."
            if (sat != null && sat < 20) t += " Transferrin saturation under 20% points the same way."
            t
        }
        Status.WATCH -> "Comfortably out of the deficient range, but not by much. Hard training spends iron — through sweat, foot-strike hemolysis, and gut losses — so this is a number worth keeping an eye on rather than one to act on."
        Status.STOCKED -> "Stores are in good shape. Normal eating covers it from here."
    }

    private fun actions(s: Status): List<String> = when (s) {
        Status.STOCKED -> emptyList()
        Status.WATCH -> listOf(
            "Keep a heme source — red meat, and especially liver — in the week a couple of times. Iron from animal foods absorbs several times better than from plants.",
            "Put vitamin C alongside plant iron. Peppers, citrus, tomato, or strawberries with beans, lentils, tofu, or fortified cereal can multiply what you actually absorb.",
            "Re-test before your next big block rather than waiting for it to feel wrong.")
        Status.LOW, Status.DEPLETED -> {
            val items = mutableListOf(
                "Take this to a doctor before taking iron. Supplementing without a deficiency causes real harm, and the dose and form should come from someone reading the whole panel — not from an app.",
                "Anchor one meal a day on heme iron: beef, lamb, liver, oysters, mussels, or dark-meat poultry. It absorbs far better than any plant source.",
                "Pair every plant-iron meal with vitamin C — lentils with tomato and peppers, spinach with citrus, fortified oats with strawberries.",
                "Move coffee and tea at least an hour away from iron-rich meals. The polyphenols in both can cut absorption of that meal's iron substantially.",
                "Keep calcium out of the same sitting — the big dairy serving or a calcium supplement works better at a different meal.",
                "Cast iron helps, genuinely: acidic food simmered in a bare cast-iron pan picks up measurable iron.")
            if (s == Status.DEPLETED) items.add(1, "Expect training to feel off until this is fixed, and don't read the extra effort as lost fitness. Iron stores take months to rebuild even once they're being addressed.")
            items
        }
    }

    private fun mealNote(s: Status) = when (s) {
        Status.DEPLETED, Status.LOW -> "Your iron meal — heme source if you can, vitamin C alongside, and keep coffee or tea an hour clear of it."
        Status.WATCH -> "A good slot for iron: pair it with something rich in vitamin C."
        Status.STOCKED -> ""
    }

    const val DISCLAIMER = "Dietary guidance based on the numbers you entered — not a diagnosis, and not a reason to start an iron supplement. That's a conversation for your doctor."

    fun loggedIronProgress(day: DayLog, targetMg: Double): Pair<Double, Double>? {
        val eaten = day.totalFacts.ironMg
        return if (eaten > 0) eaten to targetMg else null
    }
}

/** Port of Shared/EatingRhythm.swift. Reads occurredAt throughout. */
object EatingRhythm {
    data class MealTiming(val meal: Meal, val averageMinutesOfDay: Int, val swingMinutes: Int, val averageCalories: Int,
                          val averageProtein: Int, val daysLogged: Int) {
        val swingString: String? get() = if (swingMinutes >= 20) "±$swingMinutes min" else null
    }

    data class Bucket(val startMinutes: Int, val widthMinutes: Int, val carbCalories: Double, val proteinCalories: Double,
                      val fatCalories: Double, val loggedCalories: Double) {
        val unattributedCalories get() = maxOf(0.0, loggedCalories - (carbCalories + proteinCalories + fatCalories))
        val totalCalories get() = carbCalories + proteinCalories + fatCalories + unattributedCalories
    }

    data class Window(val averageFirstMinutes: Int, val averageLastMinutes: Int, val daysCounted: Int) {
        val hours get() = maxOf(0, averageLastMinutes - averageFirstMinutes) / 60.0
    }

    fun timings(days: List<DayLog>, zone: ZoneId): List<MealTiming> = Meal.entries.mapNotNull { meal ->
        val minutes = mutableListOf<Int>(); val calories = mutableListOf<Int>(); val protein = mutableListOf<Int>()
        for (d in days) {
            val foods = d.foods(meal); val first = foods.firstOrNull() ?: continue
            minutes.add(first.minutesOfDay(zone)); calories.add(foods.sumOf { it.calories }); protein.add(foods.sumOf { it.proteinGrams })
        }
        if (minutes.isEmpty()) return@mapNotNull null
        val mean = minutes.sum().toDouble() / minutes.size
        val swing = minutes.sumOf { abs(it - mean) } / minutes.size
        MealTiming(meal, mean.roundToIntSwift(), swing.roundToIntSwift(), calories.sum() / calories.size, protein.sum() / protein.size, minutes.size)
    }.sortedBy { it.averageMinutesOfDay }

    fun byTimeOfDay(days: List<DayLog>, zone: ZoneId, bucketHours: Int = 2): List<Bucket> {
        val width = maxOf(1, minOf(6, bucketHours)) * 60
        val count = (24 * 60) / width
        val loggingDays = days.count { it.foods.isNotEmpty() }
        if (loggingDays <= 0) return emptyList()
        val carbs = DoubleArray(count); val protein = DoubleArray(count); val fat = DoubleArray(count); val logged = DoubleArray(count)
        for (d in days) for (f in d.foods) {
            val i = minOf(count - 1, maxOf(0, f.minutesOfDay(zone) / width))
            carbs[i] += f.facts.carbsGrams * 4; protein[i] += f.proteinGrams * 4.0; fat[i] += f.facts.fatGrams * 9; logged[i] += f.calories.toDouble()
        }
        val per = loggingDays.toDouble()
        return (0 until count).map { Bucket(it * width, width, carbs[it] / per, protein[it] / per, fat[it] / per, logged[it] / per) }
    }

    fun window(days: List<DayLog>, zone: ZoneId): Window? {
        val firsts = mutableListOf<Int>(); val lasts = mutableListOf<Int>()
        for (d in days) {
            val times = d.foods.map { it.minutesOfDay(zone) }.sorted()
            if (times.isEmpty()) continue
            firsts.add(times.first()); lasts.add(times.last())
        }
        if (firsts.isEmpty()) return null
        return Window(firsts.sum() / firsts.size, lasts.sum() / lasts.size, firsts.size)
    }

    fun shareAfter(hour: Int, days: List<DayLog>, zone: ZoneId): Double? {
        val cutoff = hour * 60; var late = 0.0; var all = 0.0
        for (d in days) for (f in d.foods) { all += f.calories; if (f.minutesOfDay(zone) >= cutoff) late += f.calories }
        return if (all > 0) late / all else null
    }
}
