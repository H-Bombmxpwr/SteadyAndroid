package com.hunter.steady.domain

import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Importer for the iOS `BackupPayload` (BackupService.swift), versions 1–3.
 *
 * - Dates are Swift `JSONEncoder` defaults: seconds since 2001-01-01T00:00:00Z (+978,307,200 → Unix).
 * - A day's `date` is the start of day in the *source* phone's zone, so the importer asks for that zone
 *   instead of guessing; otherwise a midnight diary entry could land on the previous day.
 * - The file does not contain every model. The report lists what was present and what must be re-entered;
 *   nothing absent is invented (spec §10.1).
 * - Record ids are derived from the file's hash + position, so importing the same file twice is a no-op.
 */
object LegacyBackup {
    data class Report(
        val version: Int, val exportedAt: Instant?, val days: Int, val foods: Int, val workouts: Int, val photos: Int,
        val presets: Int, val schedule: Int, val supplements: Int, val hasFoodSection: Boolean,
        val missing: List<String>, val warnings: List<String>,
    )
    data class Result(val graph: SteadyGraph, val photos: List<Pair<String, ByteArray>>, val report: Report)
    class Invalid(message: String) : Exception(message)

    val MISSING_FROM_V3 = listOf(
        "Mode (weight loss / athlete / general health) and the general-health add-on",
        "Cycle tracking choice and cycle log", "Adaptive budget, training-day fuel, maintenance and protein settings",
        "Streak style and daily-goal choices", "Sleep goal", "Exercises inside built workouts, logged sets and progression",
        "Weekly schedule session type/intensity and calendar links", "Weekly supplement frequency",
        "Dated/TrainingPeaks sessions and the feed link", "Sweat tests", "Body measurements", "Blood work",
        "Custom exercises", "Meal schedule (slot times and sizes)", "Theme, widget, privacy and notification settings",
        "Health-provider workout links (re-import from Health Connect instead)",
    )

    private fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.i(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    private fun ref(v: Double?) = v?.let { swiftReferenceSecondsToInstant(it) }

    fun parse(bytes: ByteArray, sourceZone: ZoneId, now: Instant): Result {
        if (bytes.size > 200 * 1024 * 1024) throw Invalid("This file is larger than any Steady backup should be.")
        val root = runCatching { Json.parseToJsonElement(bytes.decodeToString()).jsonObject }.getOrElse { throw Invalid("This isn't a Steady backup file (not JSON).") }
        val version = root.i("version") ?: throw Invalid("This file has no backup version — it isn't a Steady backup.")
        if (version > 3) throw Invalid("This backup is version $version, newer than this app understands. Nothing was imported.")
        val fileKey = MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
        fun id(vararg parts: Any) = "ios-$fileKey-" + parts.joinToString("-")
        val warnings = mutableListOf<String>()
        fun day(v: Double?): LocalDate? = ref(v)?.atZone(sourceZone)?.toLocalDate()

        val pr = root["profile"] as? JsonObject ?: throw Invalid("The backup has no profile section.")
        val profile = UserProfile(id = id("profile"), createdAt = ref(root.d("createdAt")) ?: now,
            birthDate = day(pr.d("birthDate")) ?: throw Invalid("The profile has no birth date."),
            heightInches = pr.d("heightInches") ?: throw Invalid("The profile has no height."),
            sex = BiologicalSex.from(pr.s("sex")), activityLevel = ActivityLevel.from(pr.s("activityLevel")))
        // Mode is not in v3; weight loss is the source default for profiles without one.
        val plan = Plan(id = id("plan"), createdAt = ref(root.d("createdAt")) ?: now,
            startDate = day(root.d("startDate")) ?: throw Invalid("The plan has no start date."),
            startingWeight = root.d("startingWeight") ?: 0.0, goalWeight = root.d("goalWeight") ?: 0.0,
            paceLbsPerWeek = root.d("paceLbsPerWeek") ?: 0.0, waterGoalOunces = root.i("waterGoalOunces") ?: 96,
            waterStepOunces = root.i("waterStepOunces") ?: 8, proteinTargetGrams = root.i("proteinTargetGrams") ?: 0,
            calorieBudgetOverride = root.i("calorieBudgetOverride"))

        val photos = mutableListOf<Pair<String, ByteArray>>()
        var foods = 0; var workouts = 0
        val seenDates = mutableSetOf<LocalDate>()
        root.arr("days").forEachIndexed { di, d ->
            val date = day(d.d("date")) ?: run { warnings.add("Skipped a day with no date (#${di + 1})."); return@forEachIndexed }
            if (!seenDates.add(date)) { warnings.add("Two entries for $date — merged into one day."); }
            val log = plan.dayLog(date) ?: DayLog(id = id("day", date), date = date).also { plan.days.add(it) }
            d.d("weight")?.let { log.weight = it }
            log.waterOunces += d.i("waterOunces") ?: 0; log.caloriesEaten += d.i("caloriesEaten") ?: 0; log.proteinGrams += d.i("proteinGrams") ?: 0
            log.standardDrinks += d.d("standardDrinks") ?: 0.0
            (d["takenSupplements"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.forEach { if (it !in log.takenSupplements) log.takenSupplements.add(it) }
            d.s("notes")?.let { log.notes = it }
            log.wakeHour = d.i("wakeHour"); log.wakeMinute = d.i("wakeMinute")
            (d["skippedMealsRaw"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.let { log.skippedMealsRaw.addAll(it) }
            log.bigMealRaw = d.s("bigMealRaw")
            (d["skippedWorkoutsRaw"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.let { log.skippedWorkoutsRaw.addAll(it) }
            d.arr("workouts").forEachIndexed { wi, w ->
                workouts++
                log.workouts.add(WorkoutLog(id = id("w", di, wi), name = w.s("name") ?: "Workout", minutes = w.i("minutes") ?: 0, outdoor = w.b("outdoor") ?: false,
                    category = WorkoutCategory.from(w.s("categoryRaw")), intensity = WorkoutIntensity.from(w.s("intensityRaw")),
                    startHour = w.i("startHour"), startMinute = w.i("startMinute"), createdAt = ref(w.d("createdAt")) ?: plan.createdAt))
            }
            d.arr("foods").forEachIndexed { fi, f ->
                foods++
                val facts = (f["facts"] as? JsonObject)?.let { x -> NutritionFacts(x.d("carbsGrams") ?: 0.0, x.d("fatGrams") ?: 0.0, x.d("saturatedFatGrams") ?: 0.0,
                    x.d("transFatGrams") ?: 0.0, x.d("cholesterolMg") ?: 0.0, x.d("sodiumMg") ?: 0.0, x.d("fiberGrams") ?: 0.0, x.d("sugarGrams") ?: 0.0,
                    x.d("addedSugarGrams") ?: 0.0, x.d("potassiumMg") ?: 0.0, x.d("calciumMg") ?: 0.0, x.d("ironMg") ?: 0.0) }
                // A v1/v2 food carried only headline numbers: its micronutrients are unknown, not zero.
                log.foods.add(FoodLog(id = id("f", di, fi), name = f.s("name") ?: "Food", calories = f.i("calories") ?: 0, proteinGrams = f.i("proteinGrams") ?: 0,
                    grams = f.d("grams"), source = f.s("source") ?: "custom", density = f.s("density"), meal = Meal.from(f.s("mealRaw")),
                    favorite = f.b("favorite") ?: false, createdAt = ref(f.d("createdAt")) ?: plan.startOfDayInstant(date, sourceZone),
                    eatenAt = ref(f.d("eatenAt")), planningOpID = f.s("planningOpID"), partialNutrition = f.b("partialNutrition") ?: (facts == null),
                    facts = facts ?: NutritionFacts()))
            }
            d.arr("photos").forEachIndexed { pi, p ->
                val b64 = p.s("base64JPEG") ?: return@forEachIndexed
                val bytesOf = runCatching { java.util.Base64.getDecoder().decode(b64) }.getOrNull()
                if (bytesOf == null || bytesOf.size < 4 || !(bytesOf[0] == 0xFF.toByte() && bytesOf[1] == 0xD8.toByte())) { warnings.add("A photo on $date wasn't a readable JPEG and was skipped."); return@forEachIndexed }
                val name = "${id("p", di, pi)}.jpg" // never trust the backup's filename/path
                photos.add(name to bytesOf)
                log.photos.add(PhotoEntry(id = id("p", di, pi), filename = name, createdAt = ref(p.d("createdAt")) ?: plan.createdAt))
            }
        }
        root.arr("presets").forEachIndexed { i, p -> plan.presets.add(WorkoutPreset(id = id("preset", i), name = p.s("name") ?: "Workout",
            defaultMinutes = p.i("defaultMinutes") ?: 45, outdoor = p.b("outdoor") ?: false, notes = p.s("notes"), createdAt = plan.createdAt)) }
        root.arr("schedule").forEachIndexed { i, e -> plan.schedule.add(WorkoutScheduleEntry(id = id("sched", i), weekday = (e.i("weekday") ?: 2).coerceIn(1, 7),
            name = e.s("name") ?: "Workout", minutes = e.i("minutes") ?: 45, hour = e.i("hour") ?: 7, minute = e.i("minute") ?: 0)) }
        root.arr("supplements").forEachIndexed { i, s -> plan.supplements.add(Supplement(id = id("supp", i), name = s.s("name") ?: "Supplement",
            hour = s.i("hour") ?: 8, minute = s.i("minute") ?: 0, remind = s.b("remind") ?: true, createdAt = plan.createdAt)) }
        plan.ensureMealSchedule(); plan.ensureRestDayPreset(now)
        val hasFood = root["food"] is JsonObject
        if (hasFood) warnings.add("The meal-planning section was found; recipes, plans and leftovers are imported when meal planning is restored.")
        val g = SteadyGraph(profile = profile, plan = plan)
        return Result(g, photos, Report(version, ref(root.d("exportedAt")), plan.days.size, foods, workouts, photos.size, plan.presets.size - 1,
            plan.schedule.size, plan.supplements.size, hasFood, MISSING_FROM_V3, warnings))
    }

    private fun Plan.startOfDayInstant(d: LocalDate, z: ZoneId) = d.atStartOfDay(z).toInstant()
}
