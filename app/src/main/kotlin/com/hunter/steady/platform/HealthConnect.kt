package com.hunter.steady.platform

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Volume
import com.hunter.steady.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Health Connect gateway (replaces HealthKitService.swift). Reads weight, steps, sleep, exercise; writes Steady's own
 * weight, hydration, nutrition (energy + protein) and exercise with stable client record ids so re-writes update
 * rather than duplicate. Never writes cycle, photos or labs. Denied/partial permissions are reported, not treated as
 * "no data".
 */
class HealthConnect(private val context: Context) {
    sealed class Status { object Available : Status(); object NeedsUpdate : Status(); object Unavailable : Status() }

    fun status(): Status = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> Status.Available
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Status.NeedsUpdate
        else -> Status.Unavailable
    }
    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    /** What a watch measured during a workout. Nice to have: workouts come in without them. */
    private val statPermissions get() = setOf(HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class), HealthPermission.getReadPermission(DistanceRecord::class), HealthPermission.getReadPermission(HeartRateRecord::class))
    val readPermissions = setOf(HealthPermission.getReadPermission(WeightRecord::class), HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class), HealthPermission.getReadPermission(ExerciseSessionRecord::class)) + statPermissions
    val writePermissions = setOf(HealthPermission.getWritePermission(WeightRecord::class), HealthPermission.getWritePermission(HydrationRecord::class),
        HealthPermission.getWritePermission(NutritionRecord::class), HealthPermission.getWritePermission(ExerciseSessionRecord::class))
    val all get() = readPermissions + writePermissions

    suspend fun granted(): Set<String> = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())

    data class Snapshot(val weights: List<HealthImport.WeightSample>, val sessions: List<HealthImport.Session>, val sleep: Map<LocalDate, Double>,
                        val stepsToday: Long?, val missing: Set<String>)

    suspend fun read(days: Long, tc: TimeContext): Snapshot {
        val g = granted(); val end = tc.now(); val start = end.minus(days, ChronoUnit.DAYS); val range = TimeRangeFilter.between(start, end)
        val weights = if (HealthPermission.getReadPermission(WeightRecord::class) in g) readAll(WeightRecord::class, range).map {
            HealthImport.WeightSample(it.metadata.id, it.metadata.dataOrigin.packageName, it.time, it.weight.inPounds) } else emptyList()
        val sessions = if (HealthPermission.getReadPermission(ExerciseSessionRecord::class) in g) readAll(ExerciseSessionRecord::class, range).map {
            HealthImport.Session(it.metadata.id, it.metadata.dataOrigin.packageName, it.title, it.startTime, it.endTime, category(it.exerciseType), stats(it, g), it.exerciseType in OUTDOORS) } else emptyList()
        val sleep = if (HealthPermission.getReadPermission(SleepSessionRecord::class) in g) HealthImport.sleepByWakeDay(sleep(days, tc), tc) else emptyMap()
        // Aggregate API: Health Connect de-duplicates multiple step sources (phone + watch) itself.
        val steps = if (HealthPermission.getReadPermission(StepsRecord::class) in g) runCatching {
            client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(tc.startOfDay(tc.today()), end)))[StepsRecord.COUNT_TOTAL]
        }.getOrNull() else null
        return Snapshot(weights, sessions, sleep, steps, readPermissions - g)
    }

    /** Steps by "yyyy-MM-dd", each day counted once however many devices were worn. */
    suspend fun stepsByDay(days: Long, tc: TimeContext): Map<String, Int> {
        if (HealthPermission.getReadPermission(StepsRecord::class) !in granted()) return emptyMap()
        val today = tc.today()
        return client.aggregateGroupByPeriod(androidx.health.connect.client.request.AggregateGroupByPeriodRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(today.minusDays(days - 1).atStartOfDay(), today.plusDays(1).atStartOfDay()), java.time.Period.ofDays(1)))
            .mapNotNull { g -> g.result[StepsRecord.COUNT_TOTAL]?.let { g.startTime.toLocalDate().toString() to it.toInt() } }.toMap()
    }

    /** Each stretch asleep or awake, or nothing when sleep isn't allowed. */
    suspend fun sleep(days: Long, tc: TimeContext): List<HealthImport.SleepInterval> {
        if (HealthPermission.getReadPermission(SleepSessionRecord::class) !in granted()) return emptyList()
        return readAll(SleepSessionRecord::class, TimeRangeFilter.between(tc.now().minus(days, ChronoUnit.DAYS), tc.now())).flatMap { s ->
            if (s.stages.isEmpty()) listOf(HealthImport.SleepInterval(s.startTime, s.endTime, true))
            else s.stages.map { st -> HealthImport.SleepInterval(st.startTime, st.endTime, st.stage in setOf(SleepSessionRecord.STAGE_TYPE_SLEEPING,
                SleepSessionRecord.STAGE_TYPE_LIGHT, SleepSessionRecord.STAGE_TYPE_DEEP, SleepSessionRecord.STAGE_TYPE_REM)) }
        }
    }

    /** Calories, distance and heart rate the app that recorded this workout wrote alongside it. */
    private suspend fun stats(s: ExerciseSessionRecord, granted: Set<String>): RecordedStats {
        if (s.metadata.dataOrigin.packageName == context.packageName) return RecordedStats()
        val wanted = buildSet {
            if (HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class) in granted) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
            if (HealthPermission.getReadPermission(DistanceRecord::class) in granted) add(DistanceRecord.DISTANCE_TOTAL)
            if (HealthPermission.getReadPermission(HeartRateRecord::class) in granted) add(HeartRateRecord.BPM_AVG)
        }
        if (wanted.isEmpty()) return RecordedStats()
        val r = runCatching { client.aggregate(AggregateRequest(wanted, TimeRangeFilter.between(s.startTime, s.endTime), setOf(s.metadata.dataOrigin))) }.getOrNull() ?: return RecordedStats()
        return RecordedStats(r[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories?.roundToIntSwift()?.takeIf { it > 0 }, r[DistanceRecord.DISTANCE_TOTAL]?.inMiles?.takeIf { it > 0.01 },
            r[HeartRateRecord.BPM_AVG]?.toInt()?.takeIf { it > 0 })
    }

    private suspend fun <T : Record> readAll(type: kotlin.reflect.KClass<T>, range: TimeRangeFilter): List<T> {
        val out = mutableListOf<T>(); var token: String? = null
        do {
            val r = client.readRecords(ReadRecordsRequest(type, range, pageSize = 500, pageToken = token))
            out.addAll(r.records); token = r.pageToken
        } while (token != null)
        return out
    }

    /** Write Steady-authored totals for a day. Same client id each time → Health Connect updates in place. */
    suspend fun writeDay(day: DayLog, zone: ZoneId, version: Long) {
        val g = granted(); val t = day.date.atTime(12, 0).atZone(zone); val off = t.offset; val noon = t.toInstant()
        val recs = mutableListOf<Record>()
        if (day.weight != null && HealthPermission.getWritePermission(WeightRecord::class) in g)
            recs.add(WeightRecord(time = noon, zoneOffset = off, weight = Mass.pounds(day.weight!!), metadata = Metadata.manualEntry("steady-weight-${day.date}", version)))
        if (day.water > 0 && HealthPermission.getWritePermission(HydrationRecord::class) in g)
            recs.add(HydrationRecord(startTime = day.date.atStartOfDay(zone).toInstant(), startZoneOffset = off, endTime = noon, endZoneOffset = off,
                volume = Volume.fluidOuncesUs(day.water), metadata = Metadata.manualEntry("steady-water-${day.date}", version)))
        if (day.totalCalories > 0 && HealthPermission.getWritePermission(NutritionRecord::class) in g)
            recs.add(NutritionRecord(startTime = day.date.atStartOfDay(zone).toInstant(), startZoneOffset = off, endTime = noon, endZoneOffset = off,
                energy = Energy.kilocalories(day.totalCalories.toDouble()), protein = Mass.grams(day.totalProtein.toDouble()), totalCarbohydrate = mass(day.totalFacts.carbsGrams), totalFat = mass(day.totalFacts.fatGrams), saturatedFat = mass(day.totalFacts.saturatedFatGrams),
                dietaryFiber = mass(day.totalFacts.fiberGrams), sugar = mass(day.totalFacts.sugarGrams), sodium = mass(day.totalFacts.sodiumMg / 1000), cholesterol = mass(day.totalFacts.cholesterolMg / 1000),
                potassium = mass(day.totalFacts.potassiumMg / 1000), calcium = mass(day.totalFacts.calciumMg / 1000), iron = mass(day.totalFacts.ironMg / 1000),
                metadata = Metadata.manualEntry("steady-nutrition-${day.date}", version)))
        if (HealthPermission.getWritePermission(ExerciseSessionRecord::class) in g)
            day.workouts.filter { it.healthKitID == null && it.minutes > 0 }.forEach { w ->
                val s = day.date.atTime(w.minutesOfDay(zone) / 60, w.minutesOfDay(zone) % 60).atZone(zone)
                recs.add(ExerciseSessionRecord(startTime = s.toInstant(), startZoneOffset = s.offset, endTime = s.plusMinutes(w.minutes.toLong()).toInstant(),
                    endZoneOffset = s.offset, exerciseType = exerciseType(w.category), title = w.name, metadata = Metadata.manualEntry("steady-workout-${w.id}", version)))
            }
        if (recs.isNotEmpty()) client.insertRecords(recs)
    }

    /** Nothing logged is unknown, not zero. */
    private fun mass(grams: Double) = if (grams > 0) Mass.grams(grams) else null

    private val OUTDOORS = setOf(ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_HIKING, ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER)

    private fun category(type: Int): WorkoutCategory = when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER, ExerciseSessionRecord.EXERCISE_TYPE_WALKING, ExerciseSessionRecord.EXERCISE_TYPE_HIKING,
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE, ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> WorkoutCategory.CARDIO
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> WorkoutCategory.STRENGTH
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA, ExerciseSessionRecord.EXERCISE_TYPE_PILATES, ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING -> WorkoutCategory.MOBILITY
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER, ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL, ExerciseSessionRecord.EXERCISE_TYPE_TENNIS -> WorkoutCategory.SPORTS
        else -> WorkoutCategory.OTHER
    }
    private fun exerciseType(c: WorkoutCategory) = when (c) {
        WorkoutCategory.CARDIO -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING; WorkoutCategory.STRENGTH -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
        WorkoutCategory.MOBILITY -> ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING; WorkoutCategory.SPORTS -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        WorkoutCategory.OTHER -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
    }
}
