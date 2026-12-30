package com.hunter.steady.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert

interface RowDao<T> {
    @Upsert suspend fun upsert(rows: List<T>)
    @Delete suspend fun delete(rows: List<T>)
}

@Dao interface ProfileDao : RowDao<ProfileEntity> { @Query("SELECT * FROM user_profile") suspend fun all(): List<ProfileEntity> }
@Dao interface PlanDao : RowDao<PlanEntity> { @Query("SELECT * FROM plan") suspend fun all(): List<PlanEntity> }
@Dao interface DayDao : RowDao<DayLogEntity> { @Query("SELECT * FROM day_log") suspend fun all(): List<DayLogEntity> }
@Dao interface WorkoutLogDao : RowDao<WorkoutLogEntity> { @Query("SELECT * FROM workout_log") suspend fun all(): List<WorkoutLogEntity> }
@Dao interface FoodLogDao : RowDao<FoodLogEntity> { @Query("SELECT * FROM food_log") suspend fun all(): List<FoodLogEntity> }
@Dao interface PhotoDao : RowDao<PhotoEntity> { @Query("SELECT * FROM photo_entry") suspend fun all(): List<PhotoEntity> }
@Dao interface PresetDao : RowDao<PresetEntity> { @Query("SELECT * FROM workout_preset") suspend fun all(): List<PresetEntity> }
@Dao interface PresetExerciseDao : RowDao<PresetExerciseEntity> { @Query("SELECT * FROM preset_exercise") suspend fun all(): List<PresetExerciseEntity> }
@Dao interface SetLogDao : RowDao<SetLogEntity> { @Query("SELECT * FROM set_log") suspend fun all(): List<SetLogEntity> }
@Dao interface ScheduleDao : RowDao<ScheduleEntryEntity> { @Query("SELECT * FROM workout_schedule_entry") suspend fun all(): List<ScheduleEntryEntity> }
@Dao interface SupplementDao : RowDao<SupplementEntity> { @Query("SELECT * FROM supplement") suspend fun all(): List<SupplementEntity> }
@Dao interface MeasurementDao : RowDao<MeasurementEntity> { @Query("SELECT * FROM measurement_log") suspend fun all(): List<MeasurementEntity> }
@Dao interface LabDao : RowDao<LabEntity> { @Query("SELECT * FROM lab_result") suspend fun all(): List<LabEntity> }
@Dao interface SavedMealDao : RowDao<SavedMealEntity> { @Query("SELECT * FROM saved_meal") suspend fun all(): List<SavedMealEntity> }
@Dao interface SavedMealItemDao : RowDao<SavedMealItemEntity> { @Query("SELECT * FROM saved_meal_item") suspend fun all(): List<SavedMealItemEntity> }
@Dao interface PlannedWorkoutDao : RowDao<PlannedWorkoutEntity> { @Query("SELECT * FROM planned_workout") suspend fun all(): List<PlannedWorkoutEntity> }
@Dao interface SweatDao : RowDao<SweatTestEntity> { @Query("SELECT * FROM sweat_test") suspend fun all(): List<SweatTestEntity> }
@Dao interface CycleDao : RowDao<CycleEntity> { @Query("SELECT * FROM cycle_entry") suspend fun all(): List<CycleEntity> }
@Dao interface MealSlotDao : RowDao<MealSlotEntity> { @Query("SELECT * FROM meal_slot") suspend fun all(): List<MealSlotEntity> }
@Dao interface CustomExerciseDao : RowDao<CustomExerciseEntity> { @Query("SELECT * FROM custom_exercise") suspend fun all(): List<CustomExerciseEntity> }
@Dao interface AssignmentDao : RowDao<MealAssignmentEntity> { @Query("SELECT * FROM meal_assignment") suspend fun all(): List<MealAssignmentEntity> }
@Dao interface PrepSessionDao : RowDao<PrepSessionEntity> { @Query("SELECT * FROM prep_session") suspend fun all(): List<PrepSessionEntity> }
@Dao interface BatchDao : RowDao<PreparedBatchEntity> { @Query("SELECT * FROM prepared_batch") suspend fun all(): List<PreparedBatchEntity> }
@Dao interface PurchaseDao : RowDao<GroceryPurchaseEntity> { @Query("SELECT * FROM grocery_purchase") suspend fun all(): List<GroceryPurchaseEntity> }
@Dao interface ExtraDao : RowDao<GroceryExtraEntity> { @Query("SELECT * FROM grocery_extra") suspend fun all(): List<GroceryExtraEntity> }
@Dao interface WindowDao : RowDao<MealPlanWindowEntity> { @Query("SELECT * FROM meal_plan_window") suspend fun all(): List<MealPlanWindowEntity> }
@Dao interface ProcessedOpDao : RowDao<ProcessedOpEntity> {
    @Query("SELECT * FROM processed_op") suspend fun all(): List<ProcessedOpEntity>
    @Query("DELETE FROM processed_op WHERE appliedAt < :before") suspend fun prune(before: Long)
}
@Dao interface OutboxDao : RowDao<OutboxEntity> {
    @Query("SELECT * FROM outbox ORDER BY createdAt") suspend fun all(): List<OutboxEntity>
}

@Database(
    version = 4,
    exportSchema = true,
    // v2: food_log.portionUnit / portionUnitGrams (nullable, so existing rows need no backfill).
    // v3: set_log.setType (nullable — null is a normal working set).
    // v4: the iOS 2.x catch-up (fractional water, own goals, more calendars, moved times, recorded stats, effort, workout
    //     fuel, supersets and rest). Every new column is nullable or has a default, so nothing is backfilled.
    autoMigrations = [androidx.room.AutoMigration(from = 1, to = 2), androidx.room.AutoMigration(from = 2, to = 3),
        androidx.room.AutoMigration(from = 3, to = 4)],
    entities = [
        ProfileEntity::class, PlanEntity::class, DayLogEntity::class, WorkoutLogEntity::class, FoodLogEntity::class,
        PhotoEntity::class, PresetEntity::class, PresetExerciseEntity::class, SetLogEntity::class, ScheduleEntryEntity::class,
        SupplementEntity::class, MeasurementEntity::class, LabEntity::class, SavedMealEntity::class, SavedMealItemEntity::class,
        PlannedWorkoutEntity::class, SweatTestEntity::class, CycleEntity::class, MealSlotEntity::class, CustomExerciseEntity::class,
        MealAssignmentEntity::class, PrepSessionEntity::class, PreparedBatchEntity::class, GroceryPurchaseEntity::class,
        GroceryExtraEntity::class, MealPlanWindowEntity::class, ProcessedOpEntity::class, OutboxEntity::class,
    ],
)
abstract class SteadyDatabase : RoomDatabase() {
    abstract fun profiles(): ProfileDao
    abstract fun plans(): PlanDao
    abstract fun days(): DayDao
    abstract fun workoutLogs(): WorkoutLogDao
    abstract fun foodLogs(): FoodLogDao
    abstract fun photos(): PhotoDao
    abstract fun presets(): PresetDao
    abstract fun presetExercises(): PresetExerciseDao
    abstract fun setLogs(): SetLogDao
    abstract fun schedule(): ScheduleDao
    abstract fun supplements(): SupplementDao
    abstract fun measurements(): MeasurementDao
    abstract fun labs(): LabDao
    abstract fun savedMeals(): SavedMealDao
    abstract fun savedMealItems(): SavedMealItemDao
    abstract fun plannedWorkouts(): PlannedWorkoutDao
    abstract fun sweatTests(): SweatDao
    abstract fun cycles(): CycleDao
    abstract fun mealSlots(): MealSlotDao
    abstract fun customExercises(): CustomExerciseDao
    abstract fun assignments(): AssignmentDao
    abstract fun prepSessions(): PrepSessionDao
    abstract fun batches(): BatchDao
    abstract fun purchases(): PurchaseDao
    abstract fun extras(): ExtraDao
    abstract fun windows(): WindowDao
    abstract fun processedOps(): ProcessedOpDao
    abstract fun outbox(): OutboxDao

    companion object {
        const val NAME = "steady.db"
        /**
         * No `fallbackToDestructiveMigration` — ever (spec §5). A future schema bump must ship a
         * Migration plus a test; an unopenable store is reported, not wiped.
         */
        fun open(context: Context): SteadyDatabase =
            Room.databaseBuilder(context, SteadyDatabase::class.java, NAME).build()
    }
}
