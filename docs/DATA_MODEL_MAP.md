# Data model map (26 source models → Room)

Conventions: ids are UUID strings (models that relied on SwiftData identity got one); `Instant` → epoch ms `Long`;
journal day `Date` (start of day) → ISO `LocalDate` `String`; enums keep the Swift raw string; `[String]`/`[Int]`
→ JSON text; nested Codable blobs (FoodJSON, epoch-seconds dates) → JSON text. FK `ON DELETE CASCADE` mirrors
`@Relationship(deleteRule: .cascade)`. Privacy: **P** personal, **S** sensitive (health), **X** private area.

| Source model | Table | Identity / relations | Notable fields & defaults | Privacy | iOS v3 backup |
|---|---|---|---|---|---|
| UserProfile | user_profile | id | birthDate, heightInches (in), sexRaw, activityRaw, modeRaw=weightLoss, generalHealth=false, cycleTracking=false, cycleTrackingOffered=false | P | partial (no mode/flags) |
| Plan | plan | id | weights lb, pace lb/wk, water oz, protein g, calorieBudgetOverride?, strictStreak, streakModeRaw?, adaptiveBudget=true, fuelTrainingDays=true, trainingPeaksFeedURL? (secret), weatherAwareFueling=true, eatAtMaintenance=true, preferredStores, dislikedFoods, foodPlanningData (JSON), proteinPerPoundTarget=true, preSessionLeadMinutes=120, disabledGoalsRaw, sleepGoalHours=8 | P | partial |
| DayLog | day_log | id; plan FK; **unique (planId, date)** | weight lb?, waterOunces, caloriesEaten/proteinGrams (quick-add), standardDrinks, takenSupplements, notes, wake h/m, skippedMealsRaw, bigMealRaw, skippedWorkoutsRaw | S | yes |
| WorkoutLog | workout_log | id; day FK; **unique healthKitID** | name, minutes, outdoor, category, intensity, startHour/Minute?, createdAt, healthKitID (provider id), scheduledKey | S | partial |
| FoodLog | food_log | id; day FK; index planningOpID | 12-nutrient panel (g/mg), grams?, source, density, mealRaw, favorite, createdAt, eatenAt?, planningOpID?, partialNutrition | S | yes (v3) |
| PhotoEntry | photo_entry | id; day FK | filename (private, generated) | X | yes (base64) |
| WorkoutPreset | workout_preset | id; plan FK | name, defaultMinutes, outdoor, category, notes, createdAt | P | partial |
| PresetExercise | preset_exercise | id; preset FK | sets, reps, weightLbs?, incrementLbs?, repRangeLow/High?, dropToBottomOnIncrease=true | P | no |
| SetLog | set_log | id; workout FK | exerciseName, setIndex, reps, weightLbs? | S | no |
| WorkoutScheduleEntry | workout_schedule_entry | id; plan FK | weekday 1=Sun…7, name, minutes, hour, minute, calendarEventID?, category=cardio, intensity=moderate | P | partial |
| Supplement | supplement | id; plan FK | hour, minute, remind, frequencyRaw=daily, weekday=2 | S | partial |
| MeasurementLog | measurement_log | id; plan FK | waist/hips/chest/arm/thigh in? | S | no |
| LabResult | lab_result | id; plan FK | LDL/HDL/TG/glucose mg/dL, A1C %, ferritin ng/mL, hemoglobin g/dL, TSAT % | S | no |
| SavedMeal | saved_meal | id + uidRaw (stable plan link) | servings (≥0.25), recipe fields, ingredientsData JSON, steps, flags, originRaw, revision, partialNutrition | P | via FoodBackup (not imported yet) |
| SavedMealItem | saved_meal_item | id; meal FK | nutrition + factsJson | P | via FoodBackup |
| PlannedWorkout | planned_workout | id; plan FK; **unique (planId, externalID)** | date, source manual/trainingpeaks, externalID (ICS UID), tss?, distanceMiles?, completedAt? | P | no |
| SweatTest | sweat_test | id; plan FK | pre/post lb, fluid oz, minutes, tempF?, humidity? | S | no |
| CycleEntry | cycle_entry | id; plan FK | startDate, endDate?, flowRaw, symptoms | X (never exported by default) | no |
| MealSlot | meal_slot | id; plan FK | mealRaw, hour, minute, share, enabled, orderIndex, customName? | P | no |
| CustomExercise | custom_exercise | id; plan FK | category, muscle, equipment, steps, photoFile? | P | no |
| MealAssignment | meal_assignment | uid; index date, operationID | occurrenceKey, sourceRaw, recipeUID/revision, servings, householdPortions, nutrition snapshot JSON, batchID, storageRaw, statusRaw, operationID | P | via FoodBackup |
| PrepSession | prep_session | uid | plannedDate, recipeUID, portions, assignmentIDs JSON, completedAt?, batchID?, stepsDone, cancelledAt? | P | via FoodBackup |
| PreparedBatch | prepared_batch | uid | fridge/freezer portions, nutrition JSON, eventsData JSON ledger, finishedAt? | P | via FoodBackup |
| GroceryPurchase | grocery_purchase | uid; index key, operationID | quantity, unitRaw, kind bought/used, store, price? | P | via FoodBackup |
| GroceryExtra | grocery_extra | uid | quantity, unit, category, boughtAt? | P | via FoodBackup |
| MealPlanWindow | meal_plan_window | uid | dates, meals, cookTimes JSON, warnings, alternatives JSON, prepDate?, householdPortions | P | via FoodBackup |

Android-only: `processed_op` (applied command ids), `outbox` (reserved for durable external writes).

## Settings (DataStore `steady_settings`)
theme.palette, theme.mode, privacy.hideWeight, lock.photos/cycle/weight, fasting.enabled/targetHours,
sweat.saltLoss, schedule.placeholderCleanup.v1, display.24h, reminders.*, status.ongoing, ai.model/fast/labAware,
weather.manualTempF/Humidity, health.connect, calendar.syncId, widget.layout.*, widget.buttons, widget.protein.tap.
Secrets (Keystore-encrypted prefs, excluded from backup): ai.geminiKey. PIN hash/salt/throttle: `steady_lock` prefs.

Schema: Room v1 exported to `app/schemas/`. No destructive migration fallback.
