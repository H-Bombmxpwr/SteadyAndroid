package com.hunter.steady.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.Index
import androidx.room.PrimaryKey

// One table per source @Model (Persistence.swift registers 26). Instants are epoch millis,
// journal days are ISO-8601 LocalDate strings, enums keep the Swift raw strings, and
// small value lists are JSON text. See docs/DATA_MODEL_MAP.md.

@Entity(tableName = "user_profile")
@kotlinx.serialization.Serializable
data class ProfileEntity(
    @PrimaryKey val id: String, val createdAt: Long, val birthDate: String, val heightInches: Double,
    val sexRaw: String, val activityRaw: String, val modeRaw: String, val generalHealth: Boolean,
    val cycleTracking: Boolean, val cycleTrackingOffered: Boolean,
)

@Entity(tableName = "plan")
@kotlinx.serialization.Serializable
data class PlanEntity(
    @PrimaryKey val id: String, val createdAt: Long, val startDate: String, val startingWeight: Double,
    val goalWeight: Double, val paceLbsPerWeek: Double, val waterGoalOunces: Int, val waterStepOunces: Int,
    val proteinTargetGrams: Int, val calorieBudgetOverride: Int?, val strictStreak: Boolean, val streakModeRaw: String?,
    val adaptiveBudget: Boolean, val fuelTrainingDays: Boolean, val trainingPeaksFeedURL: String?,
    val trainingPeaksLastSync: Long?, val weatherAwareFueling: Boolean, val eatAtMaintenance: Boolean,
    val preferredStores: String, val dislikedFoods: String, val foodPlanningData: String?,
    val proteinPerPoundTarget: Boolean, val preSessionLeadMinutes: Int, val disabledGoalsRaw: String, val sleepGoalHours: Double,
    // v4
    @ColumnInfo(defaultValue = "0") val waterStepExtra: Double = 0.0, val extraFeedsData: String? = null,
    @ColumnInfo(defaultValue = "[]") val ignoredHealthIDs: String = "[]", val macroGoalsData: String? = null,
    val modeSettingsData: String? = null, val raceGoalData: String? = null,
    /** 1 for anything from before it was kept: those days were scored on the old budget ([com.hunter.steady.domain.TargetHistory]). */
    @ColumnInfo(defaultValue = "1") val targetsMethod: Int = 1,
)

@Entity(tableName = "day_log",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index(value = ["planId", "date"], unique = true)])
@kotlinx.serialization.Serializable
data class DayLogEntity(
    @PrimaryKey val id: String, val planId: String, val date: String, val weight: Double?, val waterOunces: Int,
    val caloriesEaten: Int, val proteinGrams: Int, val standardDrinks: Double, val takenSupplements: String,
    val notes: String?, val wakeHour: Int?, val wakeMinute: Int?, val skippedMealsRaw: String, val bigMealRaw: String?,
    val skippedWorkoutsRaw: String,
    // v4
    @ColumnInfo(defaultValue = "0") val waterExtra: Double = 0.0, @ColumnInfo(defaultValue = "[]") val movedTimesRaw: String = "[]",
    val targetsData: String? = null,
)

@Entity(tableName = "workout_log",
    foreignKeys = [ForeignKey(entity = DayLogEntity::class, parentColumns = ["id"], childColumns = ["dayId"], onDelete = CASCADE)],
    indices = [Index("dayId"), Index(value = ["healthKitID"], unique = true)])
@kotlinx.serialization.Serializable
data class WorkoutLogEntity(
    @PrimaryKey val id: String, val dayId: String, val name: String, val minutes: Int, val outdoor: Boolean,
    val categoryRaw: String, val intensityRaw: String, val startHour: Int?, val startMinute: Int?, val createdAt: Long,
    /** Health-provider record id (Health Connect on Android). Unique: a re-import is a no-op. */
    val healthKitID: String?, val scheduledKey: String?,
    // v4: what a device measured, and how it felt.
    val recordedCalories: Int? = null, val recordedMiles: Double? = null, val recordedHeartRate: Int? = null,
    val effort: Int? = null, val effortNote: String? = null,
)

@Entity(tableName = "food_log",
    foreignKeys = [ForeignKey(entity = DayLogEntity::class, parentColumns = ["id"], childColumns = ["dayId"], onDelete = CASCADE)],
    indices = [Index("dayId"), Index("planningOpID")])
@kotlinx.serialization.Serializable
data class FoodLogEntity(
    @PrimaryKey val id: String, val dayId: String, val name: String, val calories: Int, val proteinGrams: Int,
    val grams: Double?, val source: String, val density: String?, val mealRaw: String, val favorite: Boolean,
    val createdAt: Long, val eatenAt: Long?, val planningOpID: String?, val partialNutrition: Boolean,
    val carbsGrams: Double, val fatGrams: Double, val saturatedFatGrams: Double, val transFatGrams: Double,
    val cholesterolMg: Double, val sodiumMg: Double, val fiberGrams: Double, val sugarGrams: Double,
    val addedSugarGrams: Double, val potassiumMg: Double, val calciumMg: Double, val ironMg: Double,
    // Added in schema v2. Left out of backup JSON while null, so v1 backups keep their checksum and still import.
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER) val portionUnit: String? = null,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER) val portionUnitGrams: Double? = null,
    /** v4: the session this was taken during, for workout fuel. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER) val workoutKey: String? = null,
)

@Entity(tableName = "photo_entry",
    foreignKeys = [ForeignKey(entity = DayLogEntity::class, parentColumns = ["id"], childColumns = ["dayId"], onDelete = CASCADE)],
    indices = [Index("dayId")])
@kotlinx.serialization.Serializable
data class PhotoEntity(@PrimaryKey val id: String, val dayId: String, val filename: String, val createdAt: Long)

@Entity(tableName = "workout_preset",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index("planId")])
@kotlinx.serialization.Serializable
data class PresetEntity(
    @PrimaryKey val id: String, val planId: String, val name: String, val defaultMinutes: Int, val outdoor: Boolean,
    val categoryRaw: String, val notes: String?, val createdAt: Long,
    /** v4: set while this is an unedited copy of an imported session. */
    val importFingerprint: String? = null,
)

@Entity(tableName = "preset_exercise",
    foreignKeys = [ForeignKey(entity = PresetEntity::class, parentColumns = ["id"], childColumns = ["presetId"], onDelete = CASCADE)],
    indices = [Index("presetId")])
@kotlinx.serialization.Serializable
data class PresetExerciseEntity(
    @PrimaryKey val id: String, val presetId: String, val name: String, val orderIndex: Int, val sets: Int, val reps: Int,
    val weightLbs: Double?, val incrementLbs: Double?, val repRangeLow: Int?, val repRangeHigh: Int?, val dropToBottomOnIncrease: Boolean,
    // v4
    val superset: String? = null, val restSeconds: Int? = null,
)

@Entity(tableName = "set_log",
    foreignKeys = [ForeignKey(entity = WorkoutLogEntity::class, parentColumns = ["id"], childColumns = ["workoutId"], onDelete = CASCADE)],
    indices = [Index("workoutId")])
@kotlinx.serialization.Serializable
data class SetLogEntity(
    @PrimaryKey val id: String, val workoutId: String, val exerciseName: String, val setIndex: Int, val reps: Int,
    val weightLbs: Double?, val createdAt: Long,
    /** v3: warm-up / drop / failure. Null on older rows and backups = a normal working set. */
    val setType: String? = null,
    /** v4: shared by exercises done back to back. */
    val superset: String? = null,
)

@Entity(tableName = "workout_schedule_entry",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index("planId")])
@kotlinx.serialization.Serializable
data class ScheduleEntryEntity(
    @PrimaryKey val id: String, val planId: String, val weekday: Int, val name: String, val minutes: Int, val hour: Int,
    val minute: Int, val calendarEventID: String?, val categoryRaw: String, val intensityRaw: String,
)

@Entity(tableName = "supplement",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index("planId")])
@kotlinx.serialization.Serializable
data class SupplementEntity(
    @PrimaryKey val id: String, val planId: String, val name: String, val hour: Int, val minute: Int, val remind: Boolean,
    val frequencyRaw: String, val weekday: Int, val createdAt: Long,
)

@Entity(tableName = "measurement_log",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index("planId")])
@kotlinx.serialization.Serializable
data class MeasurementEntity(
    @PrimaryKey val id: String, val planId: String, val date: String, val waist: Double?, val hips: Double?, val chest: Double?,
    val arm: Double?, val thigh: Double?,
)

@Entity(tableName = "lab_result",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index("planId")])
@kotlinx.serialization.Serializable
data class LabEntity(
    @PrimaryKey val id: String, val planId: String, val date: String, val ldl: Double?, val hdl: Double?, val triglycerides: Double?,
    val fastingGlucose: Double?, val a1c: Double?, val ferritin: Double?, val hemoglobin: Double?, val transferrinSaturation: Double?,
)

@Entity(tableName = "saved_meal")
@kotlinx.serialization.Serializable
data class SavedMealEntity(
    @PrimaryKey val id: String, val name: String, val createdAt: Long, val servings: Double, val sourceURL: String?,
    val notes: String?, val defaultMealRaw: String?, val uidRaw: String?, val inLibrary: Boolean, val summary: String?,
    val ingredientsData: String?, val steps: String, val activeMinutes: Int?, val totalMinutes: Int?, val freezes: Boolean?,
    val packable: Boolean?, val makeFresh: Boolean, val crockPot: Boolean, val serveRaw: String?, val storageNotes: String?,
    val packNotes: String?, val imageURL: String?, val sourceName: String?, val originRaw: String?, val tags: String,
    val equipment: String, val revision: Int, val partialNutrition: Boolean,
)

@Entity(tableName = "saved_meal_item",
    foreignKeys = [ForeignKey(entity = SavedMealEntity::class, parentColumns = ["id"], childColumns = ["mealId"], onDelete = CASCADE)],
    indices = [Index("mealId")])
@kotlinx.serialization.Serializable
data class SavedMealItemEntity(
    @PrimaryKey val id: String, val mealId: String, val name: String, val orderIndex: Int, val calories: Int,
    val proteinGrams: Int, val grams: Double?, val source: String, val density: String?, val factsJson: String,
)

@Entity(tableName = "planned_workout",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index("planId"), Index(value = ["planId", "externalID"], unique = true)])
@kotlinx.serialization.Serializable
data class PlannedWorkoutEntity(
    @PrimaryKey val id: String, val planId: String, val date: String, val name: String, val minutes: Int, val hour: Int,
    val minute: Int, val categoryRaw: String, val intensityRaw: String, val details: String?, val source: String,
    val externalID: String?, val tss: Double?, val distanceMiles: Double?, val completedAt: Long?, val createdAt: Long,
    /** v4 */ @ColumnInfo(defaultValue = "0") val workoutBuilt: Boolean = false,
    @ColumnInfo(defaultValue = "0") val lengthUnknown: Boolean = false, val editsData: String? = null,
)

@Entity(tableName = "sweat_test",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index("planId")])
@kotlinx.serialization.Serializable
data class SweatTestEntity(
    @PrimaryKey val id: String, val planId: String, val date: Long, val preWeightLbs: Double, val postWeightLbs: Double,
    val fluidOunces: Double, val minutes: Int, val categoryRaw: String, val intensityRaw: String, val tempF: Double?,
    val humidityPercent: Double?, val notes: String?, val createdAt: Long,
)

/** Private area: never exported by default, never sent anywhere (spec §3.8). */
@Entity(tableName = "cycle_entry",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index("planId")])
@kotlinx.serialization.Serializable
data class CycleEntity(
    @PrimaryKey val id: String, val planId: String, val startDate: String, val endDate: String?, val flowRaw: String,
    val symptoms: String, val notes: String?, val createdAt: Long,
)

@Entity(tableName = "meal_slot",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index("planId")])
@kotlinx.serialization.Serializable
data class MealSlotEntity(
    @PrimaryKey val id: String, val planId: String, val mealRaw: String, val hour: Int, val minute: Int, val share: Double,
    val enabled: Boolean, val orderIndex: Int, val customName: String?,
)

@Entity(tableName = "custom_exercise",
    foreignKeys = [ForeignKey(entity = PlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = CASCADE)],
    indices = [Index("planId")])
@kotlinx.serialization.Serializable
data class CustomExerciseEntity(
    @PrimaryKey val id: String, val planId: String, val name: String, val category: String, val muscle: String,
    val equipment: String, val steps: String, val photoFile: String?, val createdAt: Long,
)

@Entity(tableName = "meal_assignment", indices = [Index("date"), Index("operationID")])
@kotlinx.serialization.Serializable
data class MealAssignmentEntity(
    @PrimaryKey val uid: String, val date: String, val mealRaw: String, val occurrenceKey: String, val label: String,
    val windowID: String?, val sourceRaw: String, val recipeUID: String?, val recipeRevision: Int, val title: String,
    val restaurant: String?, val orderNote: String?, val sourceURL: String?, val imageURL: String?, val servings: Double,
    val householdPortions: Double, val nutritionData: String, val targetCalories: Int, val targetProtein: Int,
    val pinned: Boolean, val batchID: String?, val storageRaw: String?, val packedAt: Long?, val statusRaw: String,
    val loggedAt: Long?, val operationID: String?, val createdAt: Long, val notes: String?,
)

@Entity(tableName = "prep_session")
@kotlinx.serialization.Serializable
data class PrepSessionEntity(
    @PrimaryKey val uid: String, val windowID: String?, val plannedDate: String, val recipeUID: String, val title: String,
    val portions: Double, val assignmentIDs: String, val completedAt: Long?, val batchID: String?, val stepsDone: String,
    val cancelledAt: Long?, val createdAt: Long,
)

@Entity(tableName = "prepared_batch")
@kotlinx.serialization.Serializable
data class PreparedBatchEntity(
    @PrimaryKey val uid: String, val recipeUID: String?, val sessionID: String?, val title: String, val imageURL: String?,
    val preparedAt: Long, val portionsMade: Double, val fridgePortions: Double, val freezerPortions: Double,
    val freezes: Boolean, val nutritionData: String, val eventsData: String, val finishedAt: Long?,
)

@Entity(tableName = "grocery_purchase", indices = [Index("key"), Index("operationID")])
@kotlinx.serialization.Serializable
data class GroceryPurchaseEntity(
    @PrimaryKey val uid: String, val key: String, val name: String, val quantity: Double, val unitRaw: String,
    val kindRaw: String, val store: String?, val price: Double?, val date: Long, val operationID: String?,
)

@Entity(tableName = "grocery_extra")
@kotlinx.serialization.Serializable
data class GroceryExtraEntity(
    @PrimaryKey val uid: String, val name: String, val quantity: Double, val unitRaw: String, val categoryRaw: String,
    val createdAt: Long, val boughtAt: Long?,
)

@Entity(tableName = "meal_plan_window")
@kotlinx.serialization.Serializable
data class MealPlanWindowEntity(
    @PrimaryKey val uid: String, val startDate: String, val endDate: String, val statusRaw: String, val revision: Int,
    val mealsRaw: String, val cookTimesData: String, val note: String, val warnings: String, val alternativesData: String,
    val createdAt: Long, val reviewed: Boolean, val prepDate: String?, val householdPortions: Double,
)

// ---- Android-only bookkeeping (not source models) ----

/** Widget/notification/shortcut command ids already applied: duplicate delivery is a no-op. */
@Entity(tableName = "processed_op")
@kotlinx.serialization.Serializable
data class ProcessedOpEntity(@PrimaryKey val id: String, val appliedAt: Long)

/** Durable queue for external side effects (Health Connect writes, social uploads). */
@Entity(tableName = "outbox")
@kotlinx.serialization.Serializable
data class OutboxEntity(
    @PrimaryKey val id: String, val kind: String, val payload: String, val createdAt: Long, val attempts: Int, val lastError: String?,
)
