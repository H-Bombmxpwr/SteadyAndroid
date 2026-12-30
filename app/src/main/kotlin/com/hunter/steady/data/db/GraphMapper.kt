package com.hunter.steady.data.db

import com.hunter.steady.domain.*
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Instant
import java.time.LocalDate

/** Every row of the journal, by table. Data-class equality drives the change diff. */
@kotlinx.serialization.Serializable
class Rows(
    val profiles: List<ProfileEntity>, val plans: List<PlanEntity>, val days: List<DayLogEntity>,
    val workouts: List<WorkoutLogEntity>, val foods: List<FoodLogEntity>, val photos: List<PhotoEntity>,
    val presets: List<PresetEntity>, val presetExercises: List<PresetExerciseEntity>, val sets: List<SetLogEntity>,
    val schedule: List<ScheduleEntryEntity>, val supplements: List<SupplementEntity>, val measurements: List<MeasurementEntity>,
    val labs: List<LabEntity>, val savedMeals: List<SavedMealEntity>, val savedMealItems: List<SavedMealItemEntity>,
    val planned: List<PlannedWorkoutEntity>, val sweat: List<SweatTestEntity>, val cycles: List<CycleEntity>,
    val slots: List<MealSlotEntity>, val customExercises: List<CustomExerciseEntity>, val assignments: List<MealAssignmentEntity>,
    val sessions: List<PrepSessionEntity>, val batches: List<PreparedBatchEntity>, val purchases: List<GroceryPurchaseEntity>,
    val extras: List<GroceryExtraEntity>, val windows: List<MealPlanWindowEntity>, val processed: List<ProcessedOpEntity>,
)

object GraphMapper {
    private val json = FoodJSON.json
    private val strings = ListSerializer(String.serializer())
    private val ints = ListSerializer(Int.serializer())
    private fun enc(l: List<String>) = json.encodeToString(strings, l)
    private fun dec(s: String?): MutableList<String> = s?.let { runCatching { json.decodeFromString(strings, it) }.getOrNull() }?.toMutableList() ?: mutableListOf()
    private fun encI(l: List<Int>) = json.encodeToString(ints, l)
    private fun decI(s: String?): MutableList<Int> = s?.let { runCatching { json.decodeFromString(ints, it) }.getOrNull() }?.toMutableList() ?: mutableListOf()
    private fun ms(i: Instant) = i.toEpochMilli()
    private fun ms(i: Instant?) = i?.toEpochMilli()
    private fun inst(l: Long) = Instant.ofEpochMilli(l)
    private fun inst(l: Long?) = l?.let { Instant.ofEpochMilli(it) }
    private fun day(s: String) = LocalDate.parse(s)

    fun toRows(g: SteadyGraph, processedAt: (String) -> Long): Rows {
        val p = g.plan
        val pid = p?.id ?: ""
        val days = p?.days.orEmpty()
        val workouts = days.flatMap { d -> d.workouts.map { d to it } }
        return Rows(
            profiles = listOfNotNull(g.profile?.let {
                ProfileEntity(it.id, ms(it.createdAt), it.birthDate.toString(), it.heightInches, it.sex.raw, it.activityLevel.raw,
                    it.mode.raw, it.generalHealth, it.cycleTracking, it.cycleTrackingOffered)
            }),
            plans = listOfNotNull(p?.let {
                PlanEntity(it.id, ms(it.createdAt), it.startDate.toString(), it.startingWeight, it.goalWeight, it.paceLbsPerWeek,
                    it.waterGoalOunces, it.waterStepOunces, it.proteinTargetGrams, it.calorieBudgetOverride, it.strictStreak,
                    it.streakModeRaw, it.adaptiveBudget, it.fuelTrainingDays, it.trainingPeaksFeedURL, ms(it.trainingPeaksLastSync),
                    it.weatherAwareFueling, it.eatAtMaintenance, enc(it.preferredStores), enc(it.dislikedFoods), it.foodPlanningData,
                    it.proteinPerPoundTarget, it.preSessionLeadMinutes, enc(it.disabledGoalsRaw), it.sleepGoalHours,
                    it.waterStepExtra, it.extraFeedsData, enc(it.ignoredHealthIDs), it.macroGoalsData,
                    it.modeSettingsData, it.raceGoalData, it.targetsMethod)
            }),
            days = days.map { d ->
                DayLogEntity(d.id, pid, d.date.toString(), d.weight, d.waterOunces, d.caloriesEaten, d.proteinGrams, d.standardDrinks,
                    enc(d.takenSupplements), d.notes, d.wakeHour, d.wakeMinute, enc(d.skippedMealsRaw), d.bigMealRaw, enc(d.skippedWorkoutsRaw),
                    d.waterExtra, enc(d.movedTimesRaw), d.targetsData)
            },
            workouts = workouts.map { (d, w) ->
                WorkoutLogEntity(w.id, d.id, w.name, w.minutes, w.outdoor, w.category.raw, w.intensity.raw, w.startHour, w.startMinute,
                    ms(w.createdAt), w.healthKitID, w.scheduledKey, w.recordedCalories, w.recordedMiles, w.recordedHeartRate, w.effort, w.effortNote)
            },
            foods = days.flatMap { d -> d.foods.map { f ->
                val x = f.facts
                FoodLogEntity(f.id, d.id, f.name, f.calories, f.proteinGrams, f.grams, f.source, f.density, f.meal?.raw ?: "", f.favorite,
                    ms(f.createdAt), ms(f.eatenAt), f.planningOpID, f.partialNutrition, x.carbsGrams, x.fatGrams, x.saturatedFatGrams,
                    x.transFatGrams, x.cholesterolMg, x.sodiumMg, x.fiberGrams, x.sugarGrams, x.addedSugarGrams, x.potassiumMg, x.calciumMg, x.ironMg,
                    f.portionUnit, f.portionUnitGrams, f.workoutKey)
            } },
            photos = days.flatMap { d -> d.photos.map { PhotoEntity(it.id, d.id, it.filename, ms(it.createdAt)) } },
            presets = p?.presets.orEmpty().map { PresetEntity(it.id, pid, it.name, it.defaultMinutes, it.outdoor, it.category.raw, it.notes, ms(it.createdAt), it.importFingerprint) },
            presetExercises = p?.presets.orEmpty().flatMap { pr -> pr.exercises.map {
                PresetExerciseEntity(it.id, pr.id, it.name, it.orderIndex, it.sets, it.reps, it.weightLbs, it.incrementLbs,
                    it.repRangeLow, it.repRangeHigh, it.dropToBottomOnIncrease, it.superset, it.restSeconds)
            } },
            sets = workouts.flatMap { (_, w) -> w.sets.map { SetLogEntity(it.id, w.id, it.exerciseName, it.setIndex, it.reps, it.weightLbs, ms(it.createdAt), it.type.raw.takeIf { r -> r != SetType.NORMAL.raw }, it.superset) } },
            schedule = p?.schedule.orEmpty().map {
                ScheduleEntryEntity(it.id, pid, it.weekday, it.name, it.minutes, it.hour, it.minute, it.calendarEventID, it.category.raw, it.intensity.raw)
            },
            supplements = p?.supplements.orEmpty().map {
                SupplementEntity(it.id, pid, it.name, it.hour, it.minute, it.remind, it.frequency.raw, it.weekday, ms(it.createdAt))
            },
            measurements = p?.measurements.orEmpty().map { MeasurementEntity(it.id, pid, it.date.toString(), it.waist, it.hips, it.chest, it.arm, it.thigh) },
            labs = p?.labs.orEmpty().map {
                LabEntity(it.id, pid, it.date.toString(), it.ldl, it.hdl, it.triglycerides, it.fastingGlucose, it.a1c, it.ferritin, it.hemoglobin, it.transferrinSaturation)
            },
            savedMeals = g.savedMeals.map { m ->
                SavedMealEntity(m.id, m.name, ms(m.createdAt), m.servings, m.sourceURL, m.notes, m.defaultMeal?.raw, m.uidRaw, m.inLibrary,
                    m.summary, if (m.ingredients.isEmpty()) null else json.encodeToString(ListSerializer(RecipeIngredient.serializer()), m.ingredients),
                    enc(m.steps), m.activeMinutes, m.totalMinutes, m.freezes, m.packable, m.makeFresh, m.crockPot, m.serve.raw,
                    m.storageNotes, m.packNotes, m.imageURL, m.sourceName, m.origin?.raw, enc(m.tags), enc(m.equipment), m.revision, m.partialNutrition)
            },
            savedMealItems = g.savedMeals.flatMap { m -> m.items.map {
                SavedMealItemEntity(it.id, m.id, it.name, it.orderIndex, it.calories, it.proteinGrams, it.grams, it.source, it.density,
                    json.encodeToString(NutritionFactsSerializer, it.facts))
            } },
            planned = p?.plannedWorkouts.orEmpty().map {
                PlannedWorkoutEntity(it.id, pid, it.date.toString(), it.name, it.minutes, it.hour, it.minute, it.category.raw, it.intensity.raw,
                    it.details, it.source, it.externalID, it.tss, it.distanceMiles, ms(it.completedAt), ms(it.createdAt), it.workoutBuilt,
                    it.lengthUnknown, it.editsData)
            },
            sweat = p?.sweatTests.orEmpty().map {
                SweatTestEntity(it.id, pid, ms(it.date), it.preWeightLbs, it.postWeightLbs, it.fluidOunces, it.minutes, it.category.raw,
                    it.intensity.raw, it.tempF, it.humidityPercent, it.notes, ms(it.createdAt))
            },
            cycles = p?.cycles.orEmpty().map {
                CycleEntity(it.id, pid, it.startDate.toString(), it.endDate?.toString(), it.flow.raw, enc(it.symptoms), it.notes, ms(it.createdAt))
            },
            slots = p?.mealSlots.orEmpty().map {
                MealSlotEntity(it.id, pid, it.meal.raw, it.hour, it.minute, it.share, it.enabled, it.orderIndex, it.customName)
            },
            customExercises = p?.customExercises.orEmpty().map {
                CustomExerciseEntity(it.id, pid, it.name, it.category, it.muscle, it.equipment, enc(it.steps), it.photoFile, ms(it.createdAt))
            },
            assignments = g.assignments.map { a ->
                MealAssignmentEntity(a.uid, a.date.toString(), a.meal.raw, a.occurrenceKey, a.label, a.windowID, a.source.raw, a.recipeUID,
                    a.recipeRevision, a.title, a.restaurant, a.orderNote, a.sourceURL, a.imageURL, a.servings, a.householdPortions,
                    FoodJSON.encode(a.perServing), a.targetCalories, a.targetProtein, a.pinned, a.batchID, a.storage?.raw, ms(a.packedAt),
                    a.status.raw, ms(a.loggedAt), a.operationID, ms(a.createdAt), a.notes)
            },
            sessions = g.prepSessions.map { s ->
                PrepSessionEntity(s.uid, s.windowID, s.plannedDate.toString(), s.recipeUID, s.title, s.portions, enc(s.assignmentIDs),
                    ms(s.completedAt), s.batchID, encI(s.stepsDone), ms(s.cancelledAt), ms(s.createdAt))
            },
            batches = g.batches.map { b ->
                PreparedBatchEntity(b.uid, b.recipeUID, b.sessionID, b.title, b.imageURL, ms(b.preparedAt), b.portionsMade, b.fridgePortions,
                    b.freezerPortions, b.freezes, FoodJSON.encode(b.perServing), json.encodeToString(ListSerializer(BatchEvent.serializer()), b.events),
                    ms(b.finishedAt))
            },
            purchases = g.purchases.map { GroceryPurchaseEntity(it.uid, it.key, it.name, it.quantity, it.unit.raw, it.kind, it.store, it.price, ms(it.date), it.operationID) },
            extras = g.extras.map { GroceryExtraEntity(it.uid, it.name, it.quantity, it.unit.raw, it.category.raw, ms(it.createdAt), ms(it.boughtAt)) },
            windows = g.windows.map { w ->
                MealPlanWindowEntity(w.uid, w.startDate.toString(), w.endDate.toString(), w.status, w.revision, enc(w.meals.map { it.raw }),
                    json.encodeToString(MapSerializer(String.serializer(), Int.serializer()), w.cookTimes), w.note, enc(w.warnings),
                    json.encodeToString(MapSerializer(String.serializer(), ListSerializer(RecipeIdea.serializer())), w.alternatives),
                    ms(w.createdAt), w.reviewed, w.prepDate?.toString(), w.householdPortions)
            },
            processed = g.processedOps.map { ProcessedOpEntity(it, processedAt(it)) },
        )
    }

    fun toGraph(r: Rows): SteadyGraph {
        val g = SteadyGraph()
        g.profile = r.profiles.firstOrNull()?.let {
            UserProfile(it.id, inst(it.createdAt), day(it.birthDate), it.heightInches, BiologicalSex.from(it.sexRaw),
                ActivityLevel.from(it.activityRaw), AppMode.from(it.modeRaw), it.generalHealth, it.cycleTracking, it.cycleTrackingOffered)
        }
        val pe = r.plans.firstOrNull()
        if (pe != null) {
            val p = Plan(pe.id, inst(pe.createdAt), day(pe.startDate), pe.startingWeight, pe.goalWeight, pe.paceLbsPerWeek, pe.waterGoalOunces,
                pe.waterStepOunces, pe.proteinTargetGrams, pe.calorieBudgetOverride, pe.strictStreak, pe.streakModeRaw, pe.adaptiveBudget,
                pe.fuelTrainingDays, pe.trainingPeaksFeedURL, inst(pe.trainingPeaksLastSync), pe.weatherAwareFueling, pe.eatAtMaintenance,
                dec(pe.preferredStores), dec(pe.dislikedFoods), pe.foodPlanningData, pe.proteinPerPoundTarget, pe.preSessionLeadMinutes,
                dec(pe.disabledGoalsRaw), pe.sleepGoalHours, waterStepExtra = pe.waterStepExtra, extraFeedsData = pe.extraFeedsData,
                ignoredHealthIDs = dec(pe.ignoredHealthIDs), macroGoalsData = pe.macroGoalsData,
                modeSettingsData = pe.modeSettingsData, raceGoalData = pe.raceGoalData, targetsMethod = pe.targetsMethod)
            val setsBy = r.sets.groupBy { it.workoutId }
            val workoutsBy = r.workouts.groupBy { it.dayId }
            val foodsBy = r.foods.groupBy { it.dayId }
            val photosBy = r.photos.groupBy { it.dayId }
            r.days.filter { it.planId == p.id }.forEach { d ->
                val log = DayLog(d.id, day(d.date), d.weight, d.waterOunces, d.caloriesEaten, d.proteinGrams, d.standardDrinks,
                    dec(d.takenSupplements), d.notes, d.wakeHour, d.wakeMinute, dec(d.skippedMealsRaw), d.bigMealRaw, dec(d.skippedWorkoutsRaw),
                    waterExtra = d.waterExtra, movedTimesRaw = dec(d.movedTimesRaw), targetsData = d.targetsData)
                workoutsBy[d.id].orEmpty().forEach { w ->
                    val wl = WorkoutLog(w.id, w.name, w.minutes, w.outdoor, WorkoutCategory.from(w.categoryRaw), WorkoutIntensity.from(w.intensityRaw),
                        w.startHour, w.startMinute, inst(w.createdAt), w.healthKitID, w.scheduledKey, recordedCalories = w.recordedCalories,
                        recordedMiles = w.recordedMiles, recordedHeartRate = w.recordedHeartRate, effort = w.effort, effortNote = w.effortNote)
                    setsBy[w.id].orEmpty().forEach { s -> wl.sets.add(SetLog(s.id, s.exerciseName, s.setIndex, s.reps, s.weightLbs, inst(s.createdAt), SetType.from(s.setType), s.superset)) }
                    log.workouts.add(wl)
                }
                foodsBy[d.id].orEmpty().forEach { f ->
                    log.foods.add(FoodLog(f.id, f.name, f.calories, f.proteinGrams, f.grams, f.source, f.density, Meal.from(f.mealRaw), f.favorite,
                        inst(f.createdAt), inst(f.eatenAt), f.planningOpID, f.partialNutrition,
                        NutritionFacts(f.carbsGrams, f.fatGrams, f.saturatedFatGrams, f.transFatGrams, f.cholesterolMg, f.sodiumMg,
                            f.fiberGrams, f.sugarGrams, f.addedSugarGrams, f.potassiumMg, f.calciumMg, f.ironMg),
                        f.portionUnit, f.portionUnitGrams, f.workoutKey))
                }
                photosBy[d.id].orEmpty().forEach { log.photos.add(PhotoEntry(it.id, it.filename, inst(it.createdAt))) }
                p.days.add(log)
            }
            val exBy = r.presetExercises.groupBy { it.presetId }
            r.presets.forEach { pr ->
                val preset = WorkoutPreset(pr.id, pr.name, pr.defaultMinutes, pr.outdoor, WorkoutCategory.from(pr.categoryRaw), pr.notes, inst(pr.createdAt), importFingerprint = pr.importFingerprint)
                exBy[pr.id].orEmpty().forEach { e ->
                    preset.exercises.add(PresetExercise(e.id, e.name, e.orderIndex, e.sets, e.reps, e.weightLbs, e.incrementLbs, e.repRangeLow, e.repRangeHigh, e.dropToBottomOnIncrease, e.superset, e.restSeconds))
                }
                p.presets.add(preset)
            }
            r.schedule.forEach { p.schedule.add(WorkoutScheduleEntry(it.id, it.weekday, it.name, it.minutes, it.hour, it.minute, it.calendarEventID,
                WorkoutCategory.from(it.categoryRaw, WorkoutCategory.CARDIO), WorkoutIntensity.from(it.intensityRaw))) }
            r.supplements.forEach { p.supplements.add(Supplement(it.id, it.name, it.hour, it.minute, it.remind, SupplementFrequency.from(it.frequencyRaw), it.weekday, inst(it.createdAt))) }
            r.measurements.forEach { p.measurements.add(MeasurementLog(it.id, day(it.date), it.waist, it.hips, it.chest, it.arm, it.thigh)) }
            r.labs.forEach { p.labs.add(LabResult(it.id, day(it.date), it.ldl, it.hdl, it.triglycerides, it.fastingGlucose, it.a1c, it.ferritin, it.hemoglobin, it.transferrinSaturation)) }
            r.planned.forEach { p.plannedWorkouts.add(PlannedWorkout(it.id, day(it.date), it.name, it.minutes, it.hour, it.minute,
                WorkoutCategory.from(it.categoryRaw, WorkoutCategory.CARDIO), WorkoutIntensity.from(it.intensityRaw), it.details, it.source,
                it.externalID, it.tss, it.distanceMiles, inst(it.completedAt), inst(it.createdAt), it.workoutBuilt, it.lengthUnknown, it.editsData)) }
            r.sweat.forEach { p.sweatTests.add(SweatTest(it.id, inst(it.date), it.preWeightLbs, it.postWeightLbs, it.fluidOunces, it.minutes,
                WorkoutCategory.from(it.categoryRaw, WorkoutCategory.CARDIO), WorkoutIntensity.from(it.intensityRaw), it.tempF, it.humidityPercent, it.notes, inst(it.createdAt))) }
            r.cycles.forEach { p.cycles.add(CycleEntry(it.id, day(it.startDate), it.endDate?.let(::day), CycleFlow.from(it.flowRaw), dec(it.symptoms), it.notes, inst(it.createdAt))) }
            r.slots.forEach { p.mealSlots.add(MealSlot(it.id, Meal.from(it.mealRaw) ?: Meal.LUNCH, it.hour, it.minute, it.share, it.enabled, it.orderIndex, it.customName)) }
            r.customExercises.forEach { p.customExercises.add(CustomExercise(it.id, it.name, it.category, it.muscle, it.equipment, dec(it.steps), it.photoFile, inst(it.createdAt))) }
            g.plan = p
        }
        val itemsBy = r.savedMealItems.groupBy { it.mealId }
        r.savedMeals.forEach { m ->
            val meal = SavedMeal(m.id, m.name, inst(m.createdAt), m.servings, m.sourceURL, m.notes, Meal.from(m.defaultMealRaw), mutableListOf(),
                m.uidRaw, m.inLibrary, m.summary,
                m.ingredientsData?.let { runCatching { json.decodeFromString(ListSerializer(RecipeIngredient.serializer()), it) }.getOrNull() } ?: emptyList(),
                dec(m.steps), m.activeMinutes, m.totalMinutes, m.freezes, m.packable, m.makeFresh, m.crockPot, ServeStyle.from(m.serveRaw),
                m.storageNotes, m.packNotes, m.imageURL, m.sourceName, RecipeOrigin.from(m.originRaw), dec(m.tags), dec(m.equipment), m.revision, m.partialNutrition)
            itemsBy[m.id].orEmpty().forEach { i ->
                meal.items.add(SavedMealItem(i.id, i.name, i.orderIndex, i.calories, i.proteinGrams, i.grams, i.source, i.density,
                    runCatching { json.decodeFromString(NutritionFactsSerializer, i.factsJson) }.getOrDefault(NutritionFacts())))
            }
            g.savedMeals.add(meal)
        }
        r.assignments.forEach { a ->
            g.assignments.add(MealAssignment(a.uid, day(a.date), Meal.from(a.mealRaw) ?: Meal.LUNCH, a.occurrenceKey, a.label, a.windowID,
                MealSourceKind.from(a.sourceRaw), a.recipeUID, a.recipeRevision, a.title, a.restaurant, a.orderNote, a.sourceURL, a.imageURL,
                a.servings, a.householdPortions, FoodJSON.decode<ServingNutrition>(a.nutritionData) ?: ServingNutrition.ZERO, a.targetCalories,
                a.targetProtein, a.pinned, a.batchID, PortionStorage.from(a.storageRaw), inst(a.packedAt), AssignmentStatus.from(a.statusRaw),
                inst(a.loggedAt), a.operationID, inst(a.createdAt), a.notes))
        }
        r.sessions.forEach { s ->
            g.prepSessions.add(PrepSession(s.uid, s.windowID, day(s.plannedDate), s.recipeUID, s.title, s.portions, dec(s.assignmentIDs),
                inst(s.completedAt), s.batchID, decI(s.stepsDone), inst(s.cancelledAt), inst(s.createdAt)))
        }
        r.batches.forEach { b ->
            g.batches.add(PreparedBatch(b.uid, b.recipeUID, b.sessionID, b.title, b.imageURL, inst(b.preparedAt), b.portionsMade, b.fridgePortions,
                b.freezerPortions, b.freezes, FoodJSON.decode<ServingNutrition>(b.nutritionData) ?: ServingNutrition.ZERO,
                (runCatching { json.decodeFromString(ListSerializer(BatchEvent.serializer()), b.eventsData) }.getOrNull() ?: emptyList()).toMutableList(),
                inst(b.finishedAt)))
        }
        r.purchases.forEach { g.purchases.add(GroceryPurchase(it.uid, it.key, it.name, it.quantity, FoodBaseUnit.from(it.unitRaw) ?: FoodBaseUnit.COUNT,
            it.kindRaw, it.store, it.price, inst(it.date), it.operationID)) }
        r.extras.forEach { g.extras.add(GroceryExtra(it.uid, it.name, it.quantity, FoodBaseUnit.from(it.unitRaw) ?: FoodBaseUnit.COUNT,
            GroceryCategory.from(it.categoryRaw), inst(it.createdAt), inst(it.boughtAt))) }
        r.windows.forEach { w ->
            g.windows.add(MealPlanWindow(w.uid, day(w.startDate), day(w.endDate), w.statusRaw, w.revision, dec(w.mealsRaw).mapNotNull { Meal.from(it) },
                runCatching { json.decodeFromString(MapSerializer(String.serializer(), Int.serializer()), w.cookTimesData) }.getOrDefault(emptyMap()),
                w.note, dec(w.warnings),
                runCatching { json.decodeFromString(MapSerializer(String.serializer(), ListSerializer(RecipeIdea.serializer())), w.alternativesData) }.getOrDefault(emptyMap()),
                inst(w.createdAt), w.reviewed, w.prepDate?.let(::day), w.householdPortions))
        }
        g.processedOps.addAll(r.processed.map { it.id })
        return g
    }
}
