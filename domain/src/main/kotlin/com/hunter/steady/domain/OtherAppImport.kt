package com.hunter.steady.domain

import java.nio.charset.Charset
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale
import kotlin.math.abs

// Port of 75/Services/Import/{CSVFile,OtherAppImport}.swift.

/** A table from another app. Reads quotes, any of the usual separators, and files with a byte-order mark or Windows line ends. */
class CSVFile private constructor(val headers: List<String>, val rows: List<List<String>>, private val separator: Char) {
    private val plain = headers.map(::plain)
    /** The first header that's one of [names]. */
    fun column(vararg names: String): Int? = names.firstNotNullOfOrNull { n -> plain.indexOf(n).takeIf { it >= 0 } }
    fun value(row: List<String>, column: Int?): String? = column?.let { row.getOrNull(it) }?.trim()?.takeIf { it.isNotEmpty() }
    fun number(row: List<String>, column: Int?): Double? = value(row, column)?.let { number(it, separator == ';') }

    companion object {
        fun read(data: ByteArray): CSVFile? {
            val text = text(data); val first = text.lineSequence().firstOrNull() ?: return null
            val separator = listOf(',', ';', '\t').maxByOrNull { s -> first.count { it == s } }!!
            val all = parse(text, separator).filter { r -> r.any { it.isNotBlank() } }
            if (all.isEmpty() || all[0].size < 2) return null
            return CSVFile(all[0].map { it.trim() }, all.drop(1), separator)
        }
        private fun text(d: ByteArray): String {
            val utf16 = d.size > 1 && (d[0] == 0xFF.toByte() && d[1] == 0xFE.toByte() || d[0] == 0xFE.toByte() && d[1] == 0xFF.toByte())
            val s = if (utf16) String(d, Charsets.UTF_16) else runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(d)).toString() }.getOrElse { String(d, Charset.forName("windows-1252")) }
            return s.removePrefix("\uFEFF")
        }
        private fun parse(text: String, separator: Char): List<List<String>> {
            val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val field = StringBuilder(); var quoted = false; var i = 0
            fun cell() { row.add(field.toString()); field.clear() }
            while (i < text.length) {
                val c = text[i]
                if (quoted) { if (c == '"') { if (text.getOrNull(i + 1) == '"') { field.append('"'); i++ } else quoted = false } else field.append(c) }
                else if (c == '"' && field.isEmpty()) quoted = true
                else if (c == separator) cell()
                else if (c == '\n' || c == '\r') { if (c == '\r' && text.getOrNull(i + 1) == '\n') i++; cell(); rows.add(row); row = mutableListOf() }
                else field.append(c)
                i++
            }
            if (field.isNotEmpty() || row.isNotEmpty()) { cell(); rows.add(row) }
            return rows
        }
        /** "Fat (g)", "fat_g" and "Fat G" are one column; case and marks don't count. */
        fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        /** "3,436mg" is thousands, "82,5" is a decimal, and "--" is nothing. */
        fun number(raw: String, commaIsDecimal: Boolean = false): Double? {
            var t = raw.filter { it in '0'..'9' || it in ".,-" }
            if (',' in t && '.' in t) { val decimalComma = t.lastIndexOf(',') > t.lastIndexOf('.'); t = t.filter { it != if (decimalComma) '.' else ',' } }
            else if (!commaIsDecimal && Regex("-?\\d{1,3}(,\\d{3})+").matches(t)) t = t.filter { it != ',' }
            return t.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
        }
    }
}

/** Dates as other apps write them. 03/04 is two different days, so the whole column decides which. */
class CSVDates(samples: List<String>, private val now: LocalDateTime = LocalDateTime.now(), country: String = Locale.getDefault().country) {
    private val formats: List<DateTimeFormatter>
    init {
        val slashes = samples.mapNotNull { Regex("^(\\d{1,2})[/.](\\d{1,2})[/.]\\d{2,4}").find(it)?.groupValues }
        val dayFirst = slashes.any { it[1].toInt() > 12 } || slashes.none { it[2].toInt() > 12 } && country != "US" && slashes.isNotEmpty()
        val day = if (dayFirst) "d/M" else "M/d"
        formats = listOf(Locale.ENGLISH, Locale.getDefault()).distinct().flatMap { l -> listOf("uuuu-MM-dd HH:mm:ss", "uuuu-MM-dd'T'HH:mm:ssXXX", "uuuu-MM-dd'T'HH:mm:ss", "uuuu-MM-dd HH:mm", "uuuu-MM-dd", "d MMM uuuu, HH:mm", "d MMM uuuu, h:mm a", "MMM d, uuuu, h:mm a", "MMM d, uuuu h:mm a",
            "MMM d, uuuu, HH:mm", "MMM d, uuuu", "MMMM d, uuuu", "$day/uuuu HH:mm:ss", "$day/uuuu HH:mm", "$day/uuuu h:mm a", "$day/uuuu", "$day/uu", "d.M.uuuu HH:mm", "d.M.uuuu").map { p ->
            DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(p).apply { if ('H' !in p && 'h' !in p) parseDefaulting(ChronoField.SECOND_OF_DAY, 0) }.toFormatter(l).withResolverStyle(ResolverStyle.SMART) } }
    }
    fun date(text: String?): LocalDateTime? {
        val t = text?.replace('\u202F', ' ')?.trim() ?: return null
        val d = formats.firstNotNullOfOrNull { f -> runCatching { LocalDateTime.parse(t, f) }.getOrNull() } ?: return null
        return d.takeIf { it.year >= 1970 && it.isBefore(now.plusDays(1)) }
    }
}

/**
 * Finds the database's name for an exercise when it's the same words in another order: "Squat (Barbell)" is "Barbell
 * Squat". Anything less certain keeps the name it came with.
 */
class ExerciseNames(names: List<String>) {
    private val known = HashMap<Set<String>, String>().also { m -> names.forEach { m.putIfAbsent(words(it), it) } }
    fun match(name: String): String? = known[words(name)]
    private fun words(name: String) = name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.map { if (it.length > 3 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }.toSet()
}

/** History from another app's export, read and ready to look over. Nothing is sent anywhere, and nothing is kept until [apply]. */
class OtherAppImport {
    enum class Source(val label: String) { STRONG("Strong"), HEVY("Hevy"), MY_FITNESS_PAL("MyFitnessPal") }
    /** [weight] is in whichever unit the file uses. */
    data class Lift(val exercise: String, val reps: Int, val weight: Double? = null, val type: SetType = SetType.NORMAL, val superset: String? = null)
    class Workout(val start: LocalDateTime, val name: String, val minutes: Int, val lifts: MutableList<Lift> = mutableListOf(), var miles: Double? = null, val calories: Int? = null, val hasTime: Boolean = true)
    data class Food(val day: LocalDate, val meal: Meal, val name: String, val calories: Int, val protein: Double, val facts: NutritionFacts)
    data class Weight(val day: LocalDate, val amount: Double)

    val sources = mutableListOf<Source>(); val workouts = mutableListOf<Workout>(); val foods = mutableListOf<Food>(); val weights = mutableListOf<Weight>()
    /** Rows that couldn't be read. */
    var skipped = 0
    /** Null when the file doesn't say, which is when the person is asked. */
    var unit: WeightUnit? = null

    val isEmpty get() = workouts.isEmpty() && foods.isEmpty() && weights.isEmpty()
    val hasWeights get() = weights.isNotEmpty() || workouts.any { w -> w.lifts.any { it.weight != null } }
    val setCount get() = workouts.sumOf { it.lifts.size }
    val dates: Pair<LocalDate, LocalDate>? get() { val all = workouts.map { it.start.toLocalDate() } + foods.map { it.day } + weights.map { it.day }; return if (all.isEmpty()) null else all.min() to all.max() }

    /** Several files at once, as MyFitnessPal sends them. */
    fun add(o: OtherAppImport) {
        sources += o.sources.filter { it !in sources }; if (o.hasWeights) unit = unit ?: o.unit
        workouts += o.workouts; foods += o.foods; weights += o.weights; skipped += o.skipped
    }

    companion object {
        /** Null when it isn't an export this knows. */
        fun read(data: ByteArray): OtherAppImport? {
            val c = CSVFile.read(data) ?: return null
            if (c.column("exercisetitle") != null && c.column("starttime") != null) return hevy(c)
            if (c.column("exercisename") != null && c.column("setorder") != null) return strong(c)
            if (c.column("date") == null) return null
            if (c.column("calories") != null && c.column("meal", "entry") != null) return diary(c)
            if (c.column("exercise") != null && c.column("exerciseminutes", "minutes") != null) return exercise(c)
            if (c.column("weight", "weightlbs", "weightlb", "weightkg", "weightkgs") != null) return weighIns(c)
            return null
        }
        private fun dates(c: CSVFile, column: Int?) = CSVDates(c.rows.mapNotNull { c.value(it, column) })

        private fun hevy(c: CSVFile) = OtherAppImport().apply {
            sources += Source.HEVY
            val title = c.column("title"); val start = c.column("starttime"); val end = c.column("endtime"); val exercise = c.column("exercisetitle"); val group = c.column("supersetid"); val type = c.column("settype"); val reps = c.column("reps")
            val km = c.column("distancekm"); val mi = c.column("distancemiles"); val kilos = c.column("weightkg"); val pounds = c.column("weightlbs", "weightlb")
            // Some exports carry both, with one left at nothing.
            val usesKilos = kilos != null && (pounds == null || c.rows.any { (c.number(it, kilos) ?: 0.0) > 0 }); unit = if (usesKilos) WeightUnit.KG else WeightUnit.LB
            val weight = if (usesKilos) kilos else pounds; val dates = dates(c, start); val found = HashMap<String, Workout>()
            for (row in c.rows) {
                val at = dates.date(c.value(row, start)); val name = c.value(row, exercise); if (at == null || name == null) { skipped++; continue }
                val called = c.value(row, title) ?: "Workout"
                val w = found.getOrPut("$at|$called") { Workout(at, called, sane(dates.date(c.value(row, end))?.let { java.time.Duration.between(at, it).toMinutes().toInt() } ?: 0)).also { workouts += it } }
                (c.number(row, mi) ?: c.number(row, km)?.div(1.609344))?.takeIf { it > 0 }?.let { w.miles = (w.miles ?: 0.0) + it }
                val n = c.number(row, reps)?.takeIf { it >= 1 && it < 1000 } ?: continue
                w.lifts += Lift(name, n.toInt(), positive(c.number(row, weight)), setType(c.value(row, type)), c.value(row, group)?.let { "$at-$it" })
            }
        }

        private fun strong(c: CSVFile) = OtherAppImport().apply {
            sources += Source.STRONG
            val date = c.column("date"); val title = c.column("workoutname"); val length = c.column("duration", "workoutduration"); val exercise = c.column("exercisename"); val order = c.column("setorder"); val type = c.column("settype"); val reps = c.column("reps")
            val kilos = c.column("weightkg", "weightkgs"); val pounds = c.column("weightlbs", "weightlb"); val weight = kilos ?: pounds ?: c.column("weight"); val said = c.column("weightunit")
            unit = if (kilos != null) WeightUnit.KG else if (pounds != null) WeightUnit.LB else c.rows.firstNotNullOfOrNull { c.value(it, said) }?.let { if (it.lowercase().startsWith("k")) WeightUnit.KG else WeightUnit.LB }
            val dates = dates(c, date); val found = HashMap<String, Workout>()
            for (row in c.rows) {
                val at = dates.date(c.value(row, date)); val name = c.value(row, exercise); if (at == null || name == null) { skipped++; continue }
                val called = c.value(row, title) ?: "Workout"
                val w = found.getOrPut("$at|$called") { Workout(at, called, sane(minutes(c.value(row, length)))).also { workouts += it } }
                val place = c.value(row, order) ?: ""
                if (place.contains("rest", true) || place.contains("note", true)) continue // these sit among the sets
                val n = c.number(row, reps)?.takeIf { it >= 1 && it < 1000 } ?: continue
                w.lifts += Lift(name, n.toInt(), positive(c.number(row, weight)), setType(c.value(row, type) ?: place.takeIf { it.toIntOrNull() == null }))
            }
        }

        /** The official export has a row per meal; other tools give one per food. */
        private fun diary(c: CSVFile) = OtherAppImport().apply {
            sources += Source.MY_FITNESS_PAL
            val date = c.column("date"); val mealCol = c.column("meal", "entry"); val name = c.column("foodname", "item", "food", "name"); val calories = c.column("calories"); val protein = c.column("proteing", "protein"); val dates = dates(c, date)
            for (row in c.rows) {
                val label = c.value(row, mealCol) ?: ""
                if (label.startsWith("total", true) || c.value(row, date)?.startsWith("total", true) == true) continue
                val day = dates.date(c.value(row, date)); val cal = c.number(row, calories)?.takeIf { it >= 0 && it < 20_000 }; if (day == null || cal == null) { skipped++; continue }
                fun n(vararg names: String) = names.firstNotNullOfOrNull { c.number(row, c.column(it)) }?.coerceAtLeast(0.0) ?: 0.0
                val f = NutritionFacts(carbsGrams = n("carbohydratesg", "carbohydrates", "carbsg", "carbs"), fatGrams = n("fatg", "fat"), saturatedFatGrams = n("saturatedfatg", "saturatedfat"), transFatGrams = n("transfatg", "transfat"),
                    cholesterolMg = n("cholesterolmg", "cholesterol", "cholest"), sodiumMg = n("sodiummg", "sodium"), fiberGrams = n("fiberg", "fiber"), sugarGrams = n("sugarg", "sugar", "sugars"), potassiumMg = n("potassiummg", "potassium"))
                val g = c.number(row, protein)?.coerceAtLeast(0.0) ?: 0.0
                if (cal <= 0 && g <= 0 && f.carbsGrams <= 0 && f.fatGrams <= 0) continue // an empty meal is nothing to log
                foods += Food(day.toLocalDate(), meal(label), c.value(row, name) ?: "${label.ifEmpty { "Food" }} (MyFitnessPal)", cal.roundToIntSwift(), g, f)
            }
        }

        private fun exercise(c: CSVFile) = OtherAppImport().apply {
            sources += Source.MY_FITNESS_PAL
            val date = c.column("date"); val name = c.column("exercise"); val length = c.column("exerciseminutes", "minutes"); val burn = c.column("exercisecalories", "calories"); val dates = dates(c, date)
            for (row in c.rows) {
                val day = dates.date(c.value(row, date)); val title = c.value(row, name); if (day == null || title == null) { skipped++; continue }
                val m = c.number(row, length)?.takeIf { it >= 1 } ?: continue; if (title.contains("adjustment", true)) continue // a step counter's correction
                workouts += Workout(day.toLocalDate().atStartOfDay(), title, sane(m.toInt()), calories = c.number(row, burn)?.takeIf { it >= 1 && it < 10_000 }?.toInt(), hasTime = false)
            }
        }

        private fun weighIns(c: CSVFile) = OtherAppImport().apply {
            sources += Source.MY_FITNESS_PAL
            val kilos = c.column("weightkg", "weightkgs"); val pounds = c.column("weightlbs", "weightlb"); val date = c.column("date"); val dates = dates(c, date)
            unit = if (kilos != null) WeightUnit.KG else if (pounds != null) WeightUnit.LB else null
            for (row in c.rows) {
                val day = dates.date(c.value(row, date)); if (day == null) { skipped++; continue }
                val w = c.number(row, kilos ?: pounds ?: c.column("weight"))?.takeIf { it > 20 && it < 1000 } ?: continue // days with only a waist have no weight
                weights += Weight(day.toLocalDate(), w)
            }
        }

        private fun positive(v: Double?) = v?.takeIf { it > 0 && it < 5000 }
        private fun sane(minutes: Int) = if (minutes < 1) 45 else minOf(minutes, 600)
        fun setType(raw: String?) = when (CSVFile.plain(raw ?: "")) { "warmup", "w" -> SetType.WARMUP; "drop", "dropset", "d" -> SetType.DROP; "failure", "f" -> SetType.FAILURE; else -> SetType.NORMAL }
        /** "1h 23m", "55m", "01:23:45", "3600". */
        fun minutes(raw: String?): Int {
            val r = raw?.lowercase() ?: return 0
            if (':' in r) { val p = r.split(':').mapNotNull { it.trim().toIntOrNull() }; return if (p.size == 3) p[0] * 60 + p[1] else p.firstOrNull() ?: 0 }
            r.toDoubleOrNull()?.let { return (it / 60).toInt() }
            fun part(u: String) = Regex("(\\d+)\\s*$u").find(r)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            return part("h") * 60 + part("m")
        }
        fun meal(label: String): Meal { val l = label.lowercase(); return when { "breakfast" in l -> Meal.BREAKFAST; "lunch" in l -> Meal.LUNCH; "dinner" in l || "supper" in l -> Meal.DINNER; "morning" in l -> Meal.MORNING_SNACK; else -> Meal.AFTERNOON_SNACK } }
    }

    /** What an import added, so it can be taken back. Everything is found again by id, since the journal may have been reloaded since. */
    class Receipt {
        var workouts = 0; var sets = 0; var foods = 0; var weights = 0
        /** Left alone because Steady already had something there. */
        var alreadyThere = 0
        internal val undo = mutableListOf<(Plan) -> Unit>()
        val isEmpty get() = undo.isEmpty()
        fun takeBack(plan: Plan) { undo.asReversed().forEach { it(plan) }; undo.clear() }
    }

    /** Adds what isn't there yet. What's already logged always wins, so importing twice, or over days logged in both, doubles nothing. */
    fun apply(plan: Plan, chosen: WeightUnit, tc: TimeContext, exercises: List<String>): Receipt {
        val r = Receipt(); val unit = this.unit ?: chosen; fun pounds(w: Double) = if (unit == WeightUnit.KG) w / 0.45359237 else w
        val days = plan.days.associateByTo(HashMap()) { it.date }
        fun day(d: LocalDate) = days.getOrPut(d) { DayLog(date = d).also { made -> plan.days.add(made)
            r.undo += { p -> p.days.removeAll { it.id == made.id && it.isBlank && it.foods.isEmpty() && it.workouts.isEmpty() } } } } // unless something else has been logged on it since
        val names = ExerciseNames(plan.customExercises.map { it.name } + exercises); val renamed = HashMap<String, String>()
        fun exercise(name: String) = renamed.getOrPut(name.lowercase()) { names.match(name) ?: run {
            val mine = CustomExercise(name = name, createdAt = tc.now()); plan.customExercises.add(mine); r.undo += { p -> p.customExercises.removeAll { it.id == mine.id } }; name } } // so it can be picked like any other

        for (w in workouts) {
            val log = day(w.start.toLocalDate()); val at = w.start.hour * 60 + w.start.minute; val made = (if (w.hasTime) w.start else w.start.with(LocalTime.NOON)).atZone(tc.zone).toInstant()
            fun sets(): List<SetLog> { val counts = HashMap<String, Int>(); return w.lifts.map { l -> val n = exercise(l.exercise); val i = counts[n] ?: 0; counts[n] = i + 1
                SetLog(exerciseName = n, setIndex = i, reps = l.reps, weightLbs = l.weight?.let(::pounds), createdAt = made, type = l.type, superset = l.superset) } }
            val same = log.workouts.firstOrNull { it.name.equals(w.name, true) && (!w.hasTime || abs(it.minutesOfDay(tc.zone) - at) <= 2) }
            // The same session, counted by a watch: the sets belong with it.
            val recorded = log.workouts.firstOrNull { h -> when {
                h.healthKitID == null -> false
                !w.hasTime -> abs(h.minutes - w.minutes) * 4 <= maxOf(h.minutes, w.minutes) // only a day and a length to go on
                h.category == WorkoutCategory.STRENGTH && w.lifts.isNotEmpty() && abs(h.minutesOfDay(tc.zone) - at) <= 30 -> true
                else -> { val from = h.minutesOfDay(tc.zone); val overlaps = from < at + w.minutes && at < from + h.minutes; val cat = if (w.lifts.isEmpty()) WorkoutCategory.CARDIO else WorkoutCategory.STRENGTH
                    overlaps && (h.category == cat || abs(from - at) <= 10 && abs(h.minutes - w.minutes) * 4 <= maxOf(h.minutes, w.minutes)) }
            } }
            val target = same ?: recorded
            if (target != null) {
                if (target.sets.isNotEmpty() || w.lifts.isEmpty()) { r.alreadyThere++; continue }
                val s = sets(); target.sets.addAll(s); r.sets += s.size; r.workouts++; val ids = s.map { it.id }.toSet()
                r.undo += { p -> p.days.flatMap { it.workouts }.firstOrNull { it.id == target.id }?.sets?.removeAll { it.id in ids } }; continue
            }
            val new = WorkoutLog(name = w.name, minutes = w.minutes, category = if (w.lifts.isEmpty()) WorkoutCategory.CARDIO else WorkoutCategory.STRENGTH, startHour = if (w.hasTime) at / 60 else 12, startMinute = if (w.hasTime) at % 60 else 0,
                createdAt = made, sets = sets().toMutableList(), recordedCalories = w.calories, recordedMiles = w.miles)
            log.workouts.add(new); r.workouts++; r.sets += new.sets.size
            r.undo += { p -> p.days.forEach { d -> d.workouts.removeAll { it.id == new.id } } }
        }

        // Decided before any are added: a meal already logged stays as it is.
        val logged = days.values.flatMap { d -> d.foods.map { d.date to it.meal } }.toSet()
        for (f in foods) {
            if (f.day to f.meal in logged) { r.alreadyThere++; continue }
            val new = FoodLog(name = f.name, calories = f.calories, proteinGrams = f.protein.roundToIntSwift(), source = "custom", createdAt = tc.at(f.day, f.meal.typicalMinutesOfDay), facts = f.facts)
            day(f.day).appendFoods(listOf(new), f.meal, null, tc); r.foods++
            r.undo += { p -> p.days.forEach { d -> d.foods.removeAll { it.id == new.id } } }
        }
        for (w in weights) {
            val log = day(w.day); if (log.weight != null) { r.alreadyThere++; continue }
            val lb = pounds(w.amount); log.weight = lb; r.weights++
            r.undo += { p -> p.dayLog(w.day)?.let { if (it.weight == lb) it.weight = null } }
        }
        return r
    }
}
