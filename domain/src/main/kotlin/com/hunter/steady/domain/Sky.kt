package com.hunter.steady.domain

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/** Port of 75/Shared/Look.swift (SkyPhase, Sun) and the pure parts of SkyVisitors.swift. */
enum class SkyPhase {
    NIGHT, DAWN, DAY, DUSK;

    /** Top of the sky, and where it meets the planet, as RGB. */
    fun colors(dark: Boolean): Pair<Int, Int> = when (this) {
        NIGHT -> if (dark) 0x04060C to 0x0D1524 else 0xCDD5E6 to 0xE9EDF5
        DAWN -> if (dark) 0x0A0D1C to 0x35233A else 0xDADDF0 to 0xFBE9E2
        DAY -> if (dark) 0x0A2747 to 0x174A75 else 0xC6DFF5 to 0xEDF4FA
        DUSK -> if (dark) 0x0A0A1A to 0x3A2433 else 0xD5D2EC to 0xFAE4D8
    }

    val starStrength get() = when (this) { NIGHT -> 1.0; DAWN, DUSK -> 0.75; DAY -> 0.18 }

    companion object {
        /** From where the sun roughly is. Dawn and dusk are the hour either side of sunrise and sunset. */
        fun at(now: Instant, zone: ZoneId): SkyPhase {
            val sun = Sun.at(now, zone)
            return when {
                abs(sun.fromNoon) < sun.halfDay - 60 -> DAY
                abs(sun.fromNoon) > sun.halfDay + 60 -> NIGHT
                sun.fromNoon < 0 -> DAWN
                else -> DUSK
            }
        }
    }
}

/**
 * The sun's place in the sky from the date and time zone alone: no location is asked for, so sunrise can be an hour or
 * so out near a wide zone's edges. [fromNoon] is minutes since the sun was highest; [halfDay] is sunrise to noon.
 */
data class Sun(val fromNoon: Double, val halfDay: Double) {
    companion object {
        fun at(now: Instant, zone: ZoneId): Sun {
            val utc = now.atOffset(ZoneOffset.UTC)
            val minutes = (utc.hour * 60 + utc.minute).toDouble()
            // A zone's standard time is set by the sun over its middle.
            val longitude = zone.rules.getStandardOffset(now).totalSeconds / 240.0
            val b = 2 * PI * (utc.dayOfYear - 81) / 365
            val clockDrift = 9.87 * sin(2 * b) - 7.53 * cos(b) - 1.5 * sin(b)
            val since = minutes - (720 - 4 * longitude - clockDrift)
            val fromNoon = since - 1440 * Math.round(since / 1440)
            val tilt = 23.44 * PI / 180 * sin(b)
            val lat = latitude(zone.id) * PI / 180
            // 90.83° counts the sun's own width and the air bending its light.
            val angle = (cos(90.83 * PI / 180) - sin(lat) * sin(tilt)) / (cos(lat) * cos(tilt))
            return Sun(fromNoon, acos(angle.coerceIn(-1.0, 1.0)) * 180 / PI * 4)
        }

        /** Where most people in the zone live, near enough for a sky. */
        fun latitude(zone: String): Double {
            val city = zone.substringAfter('/', "")
            return when (zone.substringBefore('/')) {
                "Australia" -> if (city == "Darwin") -12.0 else if (city == "Brisbane") -27.0 else -34.0
                "Antarctica" -> -55.0
                "Europe" -> 50.0
                "Africa" -> when (city) {
                    "Johannesburg", "Maseru", "Mbabane", "Windhoek", "Gaborone", "Maputo", "Harare" -> -27.0
                    "Cairo", "Casablanca", "Algiers", "Tunis", "Tripoli" -> 32.0
                    else -> 4.0
                }
                "Asia" -> when (city) {
                    "Singapore", "Kuala_Lumpur", "Jakarta", "Makassar", "Jayapura", "Brunei", "Colombo" -> 0.0
                    "Bangkok", "Manila", "Ho_Chi_Minh", "Saigon", "Kolkata", "Calcutta", "Dhaka", "Yangon" -> 18.0
                    else -> 35.0
                }
                "Pacific" -> when (city) { "Auckland", "Chatham" -> -39.0; "Honolulu" -> 21.0; else -> -10.0 }
                "Indian" -> -10.0
                "America" -> when {
                    city.startsWith("Argentina") || city in setOf("Buenos_Aires", "Santiago", "Montevideo") -> -34.0
                    city in setOf("Sao_Paulo", "Asuncion") -> -23.0
                    city in setOf("Anchorage", "Juneau", "Nome", "Sitka") -> 55.0
                    city in setOf("Bogota", "Caracas", "Lima", "Guayaquil", "La_Paz", "Manaus", "Fortaleza", "Bahia", "Recife") -> -5.0
                    city in setOf("Mexico_City", "Puerto_Rico", "Panama", "Costa_Rica", "Guatemala", "Havana", "Jamaica") -> 17.0
                    else -> 39.0
                }
                else -> 40.0
            }
        }
    }
}

/** Something that now and then crosses the dashboard's sky: a rocket by day, an astronaut after dark. */
enum class SkyVisitor {
    ORION, MOONWALKER, LAUNCH, FLYBY;

    companion object {
        const val QUIET_SECONDS = 180.0
        fun options(phase: SkyPhase) = when (phase) {
            SkyPhase.DAWN, SkyPhase.DAY -> listOf(LAUNCH, FLYBY)
            SkyPhase.DUSK, SkyPhase.NIGHT -> listOf(ORION, MOONWALKER)
        }

        /**
         * Seconds until the first one after the dashboard opens; null for not this time. About one opening in three,
         * and never two close together. [roll] is 0..<1.
         */
        fun delay(roll: Double, sinceLast: Double): Double? =
            if (roll < 1.0 / 3 && sinceLast > QUIET_SECONDS) 4 + roll * 9 else null
    }
}

/** Settings → Appearance → Star movement. Scales the tilt and the slow drift; twinkling stays, because nothing moves. */
enum class StarMovement(val raw: String, val label: String, val scale: Float) {
    FULL("full", "Full", 1f), GENTLE("gentle", "Gentle", 0.3f), STILL("still", "Still", 0f);
    companion object { fun from(raw: String?) = entries.firstOrNull { it.raw == raw } ?: FULL }
}

/**
 * How far the phone has been turned lately, −1…1 each way. It eases back to the middle, so however someone holds their
 * phone is "straight".
 */
class TiltTracker {
    private var x = 0.0
    private var y = 0.0

    /** Turning rates about the phone's own axes, in radians a second. */
    fun step(rateX: Double, rateY: Double, dt: Double): Pair<Double, Double> {
        val keep = exp(-dt / SETTLE)
        // Held near the limit so turning back answers at once.
        fun add(v: Double, rate: Double) = (v * keep - rate * dt / FULL).coerceIn(-1.5, 1.5)
        x = add(x, rateY); y = add(y, rateX)
        return tanh(x) to tanh(y)
    }

    companion object { const val FULL = 0.3; const val SETTLE = 5.0 }
}
