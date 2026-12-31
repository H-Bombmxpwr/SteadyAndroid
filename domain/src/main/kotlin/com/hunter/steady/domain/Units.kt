package com.hunter.steady.domain

import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

// Port of Shared/Units.swift. Everything is stored in pounds, inches, miles, ounces and °F whatever is picked here,
// so switching changes no data.

enum class WeightUnit(val raw: String) { LB("lb"), KG("kg") }
enum class LengthUnit(val raw: String) { INCHES("in"), CM("cm") }
enum class DistanceUnit(val raw: String) { MI("mi"), KM("km") }
enum class VolumeUnit(val raw: String) { OZ("oz"), ML("ml") }
enum class TemperatureUnit(val raw: String) { F("f"), C("c") }

data class UnitSettings(
    val weight: WeightUnit = WeightUnit.LB, val length: LengthUnit = LengthUnit.INCHES, val distance: DistanceUnit = DistanceUnit.MI,
    val volume: VolumeUnit = VolumeUnit.OZ, val temperature: TemperatureUnit = TemperatureUnit.F,
    /** Recipes and groceries. */ val food: FoodUnitSystem = FoodUnitSystem.US,
) {
    val isMetric get() = this == METRIC
    val isUS get() = this == US

    /** "kg,cm,km,ml,c,metric" */
    fun encode() = listOf(weight.raw, length.raw, distance.raw, volume.raw, temperature.raw, food.name.lowercase()).joinToString(",")

    companion object {
        val US = UnitSettings()
        val METRIC = UnitSettings(WeightUnit.KG, LengthUnit.CM, DistanceUnit.KM, VolumeUnit.ML, TemperatureUnit.C, FoodUnitSystem.METRIC)

        fun decode(s: String?): UnitSettings? {
            val p = s?.split(",")?.takeIf { it.size in 5..6 } ?: return null
            val volume = VolumeUnit.entries.firstOrNull { it.raw == p[3] } ?: return null
            return UnitSettings(WeightUnit.entries.firstOrNull { it.raw == p[0] } ?: return null, LengthUnit.entries.firstOrNull { it.raw == p[1] } ?: return null,
                DistanceUnit.entries.firstOrNull { it.raw == p[2] } ?: return null, volume,
                TemperatureUnit.entries.firstOrNull { it.raw == p[4] } ?: return null,
                // Saved before recipes had a unit of their own: they go with whichever water is in.
                if (p.size == 6) FoodUnitSystem.entries.firstOrNull { it.name.lowercase() == p[5] } ?: return null else if (volume == VolumeUnit.ML) FoodUnitSystem.METRIC else FoodUnitSystem.US)
        }

        /** What a new user starts with. Britain still drives and runs in miles. */
        fun forCountry(country: String): UnitSettings = when (country.uppercase()) {
            "US", "LR", "MM", "" -> US
            "GB" -> METRIC.copy(distance = DistanceUnit.MI)
            else -> METRIC
        }
    }
}

/** Stored amounts to text, and typed amounts back to stored ones. */
object Units {
    /** Set once by the app from Settings (and by widgets before drawing). */
    @Volatile var use: UnitSettings = UnitSettings.US

    private const val LB_PER_KG = 1 / LB_TO_KG
    private const val ML_PER_OZ = 29.5735295625
    private const val KM_PER_MILE = 1.609344

    fun number(v: Double, digits: IntRange = 0..1): String {
        // No "-0".
        val tidy = if (abs(v) < 0.5 * 10.0.pow(-digits.last)) 0.0 else v
        return NumberFormat.getNumberInstance(Locale.getDefault()).apply {
            minimumFractionDigits = digits.first; maximumFractionDigits = digits.last; roundingMode = RoundingMode.HALF_EVEN
        }.format(tidy)
    }

    // Weight
    val weightUnit get() = use.weight.raw
    val weightName get() = if (use.weight == WeightUnit.KG) "kilograms" else "pounds"
    fun shownWeight(lb: Double) = if (use.weight == WeightUnit.KG) lb / LB_PER_KG else lb
    fun storedWeight(shown: Double) = if (use.weight == WeightUnit.KG) shown * LB_PER_KG else shown
    fun weight(lb: Double, digits: IntRange = 0..1) = "${weightValue(lb, digits)} $weightUnit"
    fun weightValue(lb: Double, digits: IntRange = 0..1) = number(shownWeight(lb), digits)
    /** "+1.2" or "-0.8". */
    fun weightChange(lb: Double): String { val v = shownWeight(lb); return (if (v >= 0.05) "+" else "") + number(v, 1..1) }
    /** What a text field starts with: no grouping, always a point. */
    fun weightField(lb: Double): String = field(shownWeight(lb), 1)
    fun field(v: Double, digits: Int): String = formatSwiftNumber(java.math.BigDecimal(v).setScale(digits, RoundingMode.HALF_EVEN).toDouble())
    fun pace(lbPerWeek: Double) = if (use.weight == WeightUnit.KG) "${number(shownWeight(lbPerWeek), 2..2)} kg / week" else "${number(lbPerWeek, 1..1)} lb / week"

    /** A bar or a dumbbell. Two places, for 1.25 kg plates. */
    fun lift(lb: Double) = weight(lb, 0..2)
    fun liftField(lb: Double) = field(shownWeight(lb), 2)
    /** The nearest hundredth in the unit shown, so sums don't pick up dust. */
    fun tidyLift(lb: Double) = storedWeight((shownWeight(lb) * 100).swiftRounded() / 100)

    // Length
    val lengthUnit get() = use.length.raw
    fun shownLength(inches: Double) = if (use.length == LengthUnit.CM) inches * 2.54 else inches
    fun storedLength(shown: Double) = if (use.length == LengthUnit.CM) shown / 2.54 else shown
    fun length(inches: Double) = "${number(shownLength(inches))} $lengthUnit"

    // Distance
    val distanceUnit get() = use.distance.raw
    val milesPerUnit get() = if (use.distance == DistanceUnit.KM) 1 / KM_PER_MILE else 1.0
    fun shownDistance(miles: Double) = miles / milesPerUnit
    fun storedDistance(shown: Double) = shown * milesPerUnit
    fun distance(miles: Double, digits: IntRange = 0..1) = "${number(shownDistance(miles), digits)} $distanceUnit"

    // Water
    val isMetricWater get() = use.volume == VolumeUnit.ML
    /** A glass or a bottle: "8 oz", "250 ml". */
    fun water(oz: Double) = "${waterAmount(oz)} $waterSmallUnit"
    fun waterAmount(oz: Double) = number(if (isMetricWater) oz * ML_PER_OZ else oz, 0..0)
    val waterSmallUnit get() = if (isMetricWater) "ml" else "oz"
    fun storedWater(ml: Double) = ml / ML_PER_OZ
    /** What someone typed in the small unit, as ounces. */
    fun storedSmall(shown: Double) = if (isMetricWater) storedWater(shown) else shown
    fun shownSmall(oz: Double) = if (isMetricWater) oz * ML_PER_OZ else oz

    /** A day's worth: "72 oz", "2.1 L". */
    val waterUnit get() = if (isMetricWater) "L" else "oz"
    fun waterTotal(oz: Double) = "${waterTotalAmount(oz)} $waterUnit"
    fun waterTotalAmount(oz: Double) = if (isMetricWater) number(oz * ML_PER_OZ / 1000, 0..2) else number(oz, 0..0)
    /** Goals are whole ounces underneath, so 2.5 L is kept as 84 of them. */
    fun waterGoalAmount(oz: Int) = if (isMetricWater) number(goalML(oz) / 1000.0, 0..2) else "$oz"
    fun waterGoal(oz: Int) = "${waterGoalAmount(oz)} $waterUnit"
    /** Up to the next 50 ml, which undoes [goalOunces] rounding down. */
    fun goalML(oz: Int): Int = ceil(oz * ML_PER_OZ / 50 - 0.001).toInt() * 50
    /** Rounded down, so drinking the goal always meets it. */
    fun goalOunces(ml: Int): Int = floor(ml / ML_PER_OZ).toInt()

    /** Sweat and fluid rates. */
    fun perHour(oz: Double) = if (isMetricWater) "${number((oz * ML_PER_OZ / 10).swiftRounded() * 10, 0..0)} ml/hr" else "${number(oz, 0..0)} oz/hr"

    // Temperature
    val temperatureUnit get() = if (use.temperature == TemperatureUnit.C) "°C" else "°F"
    fun shownTemperature(f: Double) = if (use.temperature == TemperatureUnit.C) (f - 32) / 1.8 else f
    fun storedTemperature(shown: Double) = if (use.temperature == TemperatureUnit.C) shown * 1.8 + 32 else shown
    fun temperature(f: Double) = "${shownTemperature(f).roundToIntSwift()}$temperatureUnit"
}
