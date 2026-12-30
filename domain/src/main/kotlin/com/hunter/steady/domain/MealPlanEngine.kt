package com.hunter.steady.domain

import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs

/**
 * Port of Shared/MealPlanEngine.swift — the deterministic day scheduler.
 * Translated line-for-line; constants, rounding direction and ordering are the source's.
 */
object MealPlanEngine {

    enum class MealRole(val raw: String, val badge: String?) {
        PRE_WORKOUT("preWorkout", "PRE"), RECOVERY("recovery", "RECOVERY"), NORMAL("normal", null)
    }

    data class MealTarget(
        val id: String, val meal: Meal, val label: String, val minutesOfDay: Int, val role: MealRole,
        val isBig: Boolean, val isIronFocus: Boolean, val skipped: Boolean, val isSynthetic: Boolean,
        val isLocked: Boolean, val movedFrom: Int?, val calories: Int, val carbGrams: Int, val proteinGrams: Int,
        val fatGrams: Int, val eatenCalories: Int, val eatenProtein: Int, val why: String, val notes: List<String>,
        /** Someone dragged it there, rather than training moving it. */
        val movedByHand: Boolean = false,
    ) {
        val timeString get() = ClockText.format(minutesOfDay)
        val aim get() = if (skipped) "Skipped — spread across the rest of the day" else "Aim to eat about $calories cal"
        val macroLine get() = "$carbGrams g carbs · $proteinGrams g protein · $fatGrams g fat"
        val progress get() = if (calories <= 0) 0.0 else eatenCalories.toDouble() / calories
        val hasLoggedFood get() = eatenCalories > 0
        val movedNote: String? get() {
            val from = movedFrom ?: return null
            val was = ClockText.format(from)
            if (movedByHand && !isLocked) return "Moved from $was."
            if (isLocked) return "Planned for $was — this is when you ate."
            if (role == MealRole.RECOVERY && from > minutesOfDay) return "Moved up from $was to land in the window after you train."
            return if (from > minutesOfDay) "Moved up from $was so it's cleared before you train."
            else "Pushed back from $was — the day shifted around it."
        }
    }

    data class SessionBlock(val id: String, val session: TrainingSession, val fuel: FuelingPlan, val isSkipped: Boolean = false) {
        val minutesOfDay get() = session.hour * 60 + session.minute
        val endMinutesOfDay get() = minutesOfDay + session.minutes
        val subtitle get() = session.subtitle(ClockText.format(minutesOfDay))
        val duringLine: String? get() = if (!fuel.needsInWorkoutFuel) null
            else "${fuel.carbsPerHour} g carbs/hr during — about ${fuel.duringCarbs} g across the session"
        val hydrationLine: String get() {
            var line = Units.perHour(fuel.fluidOzPerHour.toDouble())
            if (fuel.sodiumMgPerHour > 0) line += " · ${fuel.sodiumMgPerHour} mg sodium/hr"
            if (fuel.fluidIsMeasured) line += " · from your sweat tests"
            return line
        }
    }

    sealed class Item {
        data class MealItem(val meal: MealTarget) : Item()
        data class SessionItem(val block: SessionBlock) : Item()
        val id: String get() = when (this) { is MealItem -> "meal-${meal.id}"; is SessionItem -> "session-${block.id}" }
        val minutesOfDay: Int get() = when (this) { is MealItem -> meal.minutesOfDay; is SessionItem -> block.minutesOfDay }
        val sortRank: Int get() = if (this is MealItem) 0 else 1
    }

    data class DayPlan(
        val date: LocalDate, val items: List<Item>, val targets: DailyTargets, val headline: String, val subhead: String,
        val advisories: List<String>, val iron: IronCoach.Finding?, val duringSessionCarbs: Int,
    ) {
        val meals get() = items.filterIsInstance<Item.MealItem>().map { it.meal }
        val sessions get() = items.filterIsInstance<Item.SessionItem>().map { it.block }
        val plannedMeals get() = meals.filter { !it.skipped }
        val plannedCalories get() = plannedMeals.sumOf { it.calories }
        fun next(after: Int): Item? = items.firstOrNull { it.minutesOfDay >= after && !isSkippedItem(it) }
        private fun isSkippedItem(i: Item) = when (i) { is Item.MealItem -> i.meal.skipped; is Item.SessionItem -> i.block.isSkipped }
    }

    // MARK: Tuning
    const val MAX_SHARE_OF_DAY = 0.45
    const val MAX_SHARE_OF_DAY_BIG = 0.65
    const val MIN_PROTEIN_PER_MEAL = 15.0
    const val MAX_PROTEIN_PER_MEAL = 55.0
    const val PRE_WORKOUT_WINDOW_MINUTES = 180
    const val RECOVERY_WINDOW_MINUTES = 150
    fun recoveryWindow(intensity: WorkoutIntensity) = when (intensity) {
        WorkoutIntensity.HARD -> 60; WorkoutIntensity.MODERATE -> 120; WorkoutIntensity.EASY -> RECOVERY_WINDOW_MINUTES
    }
    const val SYNTHETIC_RECOVERY_OFFSET_MINUTES = 30
    const val RECOVERY_PULL_REACH = 60
    const val TIME_GRANULARITY_MINUTES = 15

    enum class Rounding { DOWN, UP, NEAREST }

    fun snapped(minutes: Int, rounding: Rounding = Rounding.NEAREST): Int {
        val step = TIME_GRANULARITY_MINUTES
        // Swift Int division truncates toward zero, as Kotlin's does.
        val result = when (rounding) {
            Rounding.DOWN -> (minutes / step) * step
            Rounding.UP -> ((minutes + step - 1) / step) * step
            Rounding.NEAREST -> ((minutes + step / 2) / step) * step
        }
        return minOf(maxOf(result, 0), 23 * 60 + 45)
    }

    const val PRE_WORKOUT_FAT_FACTOR = 0.35
    const val BIG_MEAL_WEIGHT_FACTOR = 1.9

    private const val EARLIEST_TOP_UP_MINUTES = 5 * 60 + 30
    private const val MINIMUM_TOP_UP_LEAD = 15
    private const val EARLIEST_MEAL_MINUTES = 6 * 60
    private const val POST_SESSION_GAP = 20
    private const val MINIMUM_MEAL_GAP = 60
    private const val EARLIER_BIAS = 45
    private const val MAX_WORKOUT_FLOOR_SHARE = 0.7
    private const val BEDTIME_MINUTES = 22 * 60
    private const val MINIMUM_MEAL_SPACING = 150

    data class Macros(var calories: Double, var carbs: Double, var protein: Double, var fat: Double)

    // MARK: Entry point

    fun plan(date: LocalDate, day: DayLog, plan: Plan, targets: DailyTargets, sessions: List<TrainingSession>,
             fuels: List<FuelingPlan>, skipped: List<SessionBlock> = emptyList(), iron: IronCoach.Finding? = null,
             now: Instant, tc: TimeContext): DayPlan {
        val isToday = date == tc.dayOf(now)
        val nowMinutes = tc.minutesOfDay(now)
        val blocks = sessions.zip(fuels).map { SessionBlock(it.first.id, it.first, it.second) }.sortedBy { it.minutesOfDay }
        val skippedBlocks = skipped.map { it.copy(isSkipped = true) }
        val duringCarbs = blocks.sumOf { it.fuel.duringCarbs }

        val macros = resolveMacros(targets, plan.currentWeight)
        macros.carbs = maxOf(0.0, macros.carbs - duringCarbs)
        macros.calories = maxOf(0.0, macros.calories - duringCarbs * 4.0)

        var entries = buildEntries(day, plan, blocks)
        if (entries.isEmpty()) {
            return DayPlan(date, (blocks + skippedBlocks).sortedBy { it.minutesOfDay }.map { Item.SessionItem(it) }, targets,
                headline(targets, 0, blocks), "No meals are switched on. Add some under Settings → Food → Meal schedule.",
                emptyList(), iron, duringCarbs)
        }

        val baseLead = maxOf(15, plan.preSessionLeadMinutes)
        assignRoles(entries, blocks, day.bigMeal, baseLead)

        val advisories = mutableListOf<String>()
        if (isToday) {
            entries = lockPastMeals(entries, day, nowMinutes, blocks, tc)
            entries = reassignSessionRoles(entries, blocks, day, baseLead)
        }
        for (e in entries) { e.eatenCalories = day.calories(e.meal); e.eatenProtein = day.protein(e.meal) }

        val locked = entries.filter { it.isLocked }
        val lockedCalories = locked.sumOf { it.eatenCalories.toDouble() }
        val lockedProtein = locked.sumOf { it.eatenProtein.toDouble() }
        val lockedFacts = NutritionFacts().also { f -> locked.forEach { f.add(day.facts(it.meal)) } }

        val openIndices = entries.indices.filter { !entries[it].skipped && !entries[it].isLocked }
        val remaining = reconciled(Macros(macros.calories - lockedCalories, macros.carbs - lockedFacts.carbs(targets.netCarbs),
            macros.protein - lockedProtein, macros.fat - lockedFacts.fatGrams))

        if (openIndices.isEmpty()) advisories.add("Every meal today is eaten or skipped. The numbers below are what you ate.")
        else if (remaining.calories <= 0) advisories.add("Today's budget is already spent. What's left of the plan is protein and vegetables.")

        allocate(entries, openIndices, remaining, macros, maxOf(1, plan.activeMealSlots.size), advisories)

        if (iron != null && iron.status.steersMeals) markIronFocus(entries, openIndices)

        val ironNote = if (iron?.status?.steersMeals == true) iron.mealNote else ""
        val mealTargets = entries.map { it.finish(blocks, ironNote) }
        val items: MutableList<Item> = (mealTargets.map { Item.MealItem(it) } + (blocks + skippedBlocks).map { Item.SessionItem(it) }).toMutableList()
        items.sortWith(compareBy({ it.minutesOfDay }, { it.sortRank }))

        for (b in blocks) for (a in b.fuel.advisories) if (a !in advisories) advisories.add(a)
        val stale = iron?.staleness
        if (stale != null && iron.status.isActionable) advisories.add(stale)

        return DayPlan(date, items, targets, headline(targets, mealTargets.count { !it.skipped }, blocks),
            subhead(day, entries, blocks), advisories, iron, duringCarbs)
    }

    // MARK: Macros

    fun reconciled(macros: Macros): Macros {
        val m = macros.copy()
        m.protein = maxOf(0.0, m.protein)
        val forCarbsAndFat = m.calories - m.protein * 4
        if (forCarbsAndFat <= 0) { m.carbs = 0.0; m.fat = 0.0; return m }
        val current = maxOf(0.0, m.carbs) * 4 + maxOf(0.0, m.fat) * 9
        if (current <= 0) { m.carbs = forCarbsAndFat / 4; m.fat = 0.0; return m }
        val factor = forCarbsAndFat / current
        if (abs(factor - 1) <= 0.005) return m
        m.carbs = maxOf(0.0, m.carbs) * factor
        m.fat = maxOf(0.0, m.fat) * factor
        return m
    }

    fun resolveMacros(targets: DailyTargets, bodyweightLbs: Double): Macros {
        val calories = targets.calories.toDouble(); val protein = targets.proteinGrams.toDouble()
        val c = targets.carbGrams; val f = targets.fatGrams
        if (c != null && f != null) return Macros(calories, c.toDouble(), protein, f.toDouble())
        val kg = maxOf(30.0, bodyweightLbs * LB_TO_KG)
        val fat = maxOf(kg * 0.7, calories * 0.27 / 9)
        val carbs = maxOf(0.0, (calories - protein * 4 - fat * 9) / 4)
        return Macros(calories, carbs, protein, fat)
    }

    // MARK: Entries

    private class Entry(
        var id: String, var meal: Meal, var label: String, var minutesOfDay: Int, var weight: Double,
        var skipped: Boolean, var isSynthetic: Boolean,
    ) {
        var isLocked = false
        var shiftedFrom: Int? = null
        /** Dragged to a time on purpose. Training works around it, not the other way round. */
        var pinned = false
        var role = MealRole.NORMAL
        var isBig = false
        var isIronFocus = false
        var carbFloor = 0.0
        var proteinFloor = 0.0
        var carbs = 0.0
        var protein = 0.0
        var fat = 0.0
        var eatenCalories = 0
        var eatenProtein = 0
        var lockedCalories: Int? = null

        fun digestionLead(base: Int): Int = when {
            weight < 0.7 -> maxOf(15, (base * 0.4).toInt())
            weight < 1.3 -> base
            else -> (base * 1.5).toInt()
        }

        val calories: Double get() = lockedCalories?.toDouble() ?: (carbs * 4 + protein * 4 + fat * 9)

        fun copy(): Entry = Entry(id, meal, label, minutesOfDay, weight, skipped, isSynthetic).also {
            it.isLocked = isLocked; it.shiftedFrom = shiftedFrom; it.pinned = pinned; it.role = role; it.isBig = isBig; it.isIronFocus = isIronFocus
            it.carbFloor = carbFloor; it.proteinFloor = proteinFloor; it.carbs = carbs; it.protein = protein; it.fat = fat
            it.eatenCalories = eatenCalories; it.eatenProtein = eatenProtein; it.lockedCalories = lockedCalories
        }

        fun finish(blocks: List<SessionBlock>, ironNote: String): MealTarget {
            val notes = mutableListOf<String>()
            if (isIronFocus && ironNote.isNotEmpty()) notes.add(ironNote)
            shiftedFrom?.takeIf { !pinned }?.let { from ->
                val t = ClockText.format(from)
                notes.add(if (from > minutesOfDay) "Normally $t — moved so it has time to clear before training."
                else "Normally $t — moved because you're training then.")
            }
            if (role == MealRole.PRE_WORKOUT) notes.add("Keep the fat and fiber low here, because both slow digestion.")
            return MealTarget(id, meal, label, minutesOfDay, role, isBig, isIronFocus, skipped, isSynthetic, isLocked, shiftedFrom,
                calories.roundToIntSwift(), carbs.roundToIntSwift(), protein.roundToIntSwift(), fat.roundToIntSwift(),
                eatenCalories, eatenProtein, why(this, blocks), notes, pinned)
        }
    }

    private fun buildEntries(day: DayLog, plan: Plan, blocks: List<SessionBlock>): MutableList<Entry> {
        val baseLead = maxOf(15, plan.preSessionLeadMinutes)
        var entries = plan.activeMealSlots.map {
            Entry("slot-${it.meal.raw}", it.meal, it.label, it.minutesOfDay, maxOf(0.1, it.share),
                // Food in it is a better answer than an earlier "skip".
                day.isSkipped(it.meal) && day.calories(it.meal) == 0, false)
        }.toMutableList()
        day.wakeMinutesOfDay?.let { entries = recompressed(entries, it) }
        for (e in entries) {
            val to = day.movedTime(DayLog.moveKey(e.meal)) ?: continue
            if (to != e.minutesOfDay) e.shiftedFrom = e.minutesOfDay
            e.minutesOfDay = to; e.pinned = true
        }
        entries = shiftedAroundTraining(entries, blocks, day.wakeMinutesOfDay, baseLead)
        entries = pulledIntoRecovery(entries, blocks)

        for (block in blocks) {
            val start = block.minutesOfDay; val end = block.endMinutesOfDay
            if (block.fuel.preCarbs > 0) {
                val hasPre = entries.any { !it.skipped && it.minutesOfDay <= start && it.minutesOfDay >= start - maxOf(PRE_WORKOUT_WINDOW_MINUTES, baseLead) }
                if (!hasPre && hasFreeMeal(entries)) {
                    val earliest = maxOf(EARLIEST_TOP_UP_MINUTES, day.wakeMinutesOfDay ?: 0)
                    val latest = snapped(start - MINIMUM_TOP_UP_LEAD, Rounding.DOWN)
                    val at = minOf(latest, maxOf(snapped(earliest, Rounding.UP), snapped(start - baseLead, Rounding.DOWN)))
                    entries.add(Entry("pre-${block.id}", availableMeal(at, entries.map { it.meal }.toSet()), "Pre-Session Fuel", at, 0.45, false, true))
                }
            }
            if (block.fuel.recoveryProtein > 0 || block.fuel.recoveryCarbs > 0) {
                val window = recoveryWindow(block.session.intensity)
                val hasPost = entries.any { !it.skipped && it.minutesOfDay >= end && it.minutesOfDay <= end + window }
                if (!hasPost && hasFreeMeal(entries)) {
                    val at = minOf(23 * 60 + 30, snapped(end + SYNTHETIC_RECOVERY_OFFSET_MINUTES, Rounding.UP))
                    entries.add(Entry("recovery-${block.id}", availableMeal(at, entries.map { it.meal }.toSet()), "Recovery Snack", at, 0.55, false, true))
                }
            }
        }
        return entries.sortedBy { it.minutesOfDay }.toMutableList()
    }

    private fun shiftedAroundTraining(entries: MutableList<Entry>, blocks: List<SessionBlock>, wake: Int?, baseLead: Int): MutableList<Entry> {
        if (blocks.isEmpty() || entries.isEmpty()) return entries
        val result = entries
        val floor = maxOf(EARLIEST_MEAL_MINUTES, wake?.let { it + 15 } ?: EARLIEST_MEAL_MINUTES)
        fun clash(time: Int, lead: Int) = blocks.firstOrNull { time > it.minutesOfDay - lead && time < it.endMinutesOfDay + POST_SESSION_GAP }
        for (e in result) {
            if (e.skipped || e.pinned) continue
            val original = e.minutesOfDay
            var time = original
            val lead = e.digestionLead(baseLead)
            for (pass in blocks.indices) {
                val block = clash(time, lead) ?: break
                val earlier = snapped(block.minutesOfDay - lead, Rounding.DOWN)
                val later = snapped(block.endMinutesOfDay + POST_SESSION_GAP, Rounding.UP)
                val canEarlier = earlier >= floor
                val canLater = later <= BEDTIME_MINUTES
                time = if (canEarlier && canLater) {
                    val earlierCost = (time - earlier) - EARLIER_BIAS
                    if (earlierCost <= (later - time)) earlier else later
                } else if (canEarlier) earlier else if (canLater) later else break
            }
            if (time != original) { e.minutesOfDay = time; e.shiftedFrom = original }
        }
        return spaced(result, blocks)
    }

    private fun spaced(entries: List<Entry>, blocks: List<SessionBlock>): MutableList<Entry> {
        val result = entries.sortedBy { it.minutesOfDay }.toMutableList()
        for (i in 1 until result.size) {
            val e = result[i]
            if (e.skipped || e.isLocked || e.pinned) continue
            val earliest = result[i - 1].minutesOfDay + MINIMUM_MEAL_GAP
            if (e.minutesOfDay >= earliest) continue
            var time = snapped(earliest, Rounding.UP)
            blocks.firstOrNull { time >= it.minutesOfDay && time < it.endMinutesOfDay + POST_SESSION_GAP }?.let {
                time = snapped(it.endMinutesOfDay + POST_SESSION_GAP, Rounding.UP)
            }
            time = minOf(time, 23 * 60 + 30)
            if (e.shiftedFrom == null && time != e.minutesOfDay) e.shiftedFrom = e.minutesOfDay
            e.minutesOfDay = time
        }
        return result.sortedBy { it.minutesOfDay }.toMutableList()
    }

    private fun pulledIntoRecovery(entries: List<Entry>, blocks: List<SessionBlock>): MutableList<Entry> {
        var result = entries.sortedBy { it.minutesOfDay }.toMutableList()
        for (block in blocks.filter { it.session.intensity == WorkoutIntensity.HARD }) {
            if (!(block.fuel.recoveryCarbs > 0 || block.fuel.recoveryProtein > 0)) continue
            val end = block.endMinutesOfDay
            val window = recoveryWindow(block.session.intensity)
            if (result.any { !it.skipped && it.minutesOfDay >= end && it.minutesOfDay <= end + window }) continue
            val i = result.indices.firstOrNull {
                val e = result[it]
                !e.skipped && !e.isLocked && !e.pinned && e.minutesOfDay > end + window && e.minutesOfDay <= end + window + RECOVERY_PULL_REACH
            } ?: continue
            val floor = if (i > 0) result[i - 1].minutesOfDay + MINIMUM_MEAL_GAP else end
            val target = snapped(maxOf(end + SYNTHETIC_RECOVERY_OFFSET_MINUTES, floor), Rounding.UP)
            if (!(target < result[i].minutesOfDay && target <= end + window)) continue
            if (result[i].shiftedFrom == null) result[i].shiftedFrom = result[i].minutesOfDay
            result[i].minutesOfDay = target
        }
        result = result.sortedBy { it.minutesOfDay }.toMutableList()
        return result
    }

    private fun recompressed(entries: MutableList<Entry>, wake: Int): MutableList<Entry> {
        val displaced = entries.filter { it.minutesOfDay < wake - 15 }
        if (displaced.isEmpty()) return entries
        val start = wake + 30
        val end = maxOf(start, BEDTIME_MINUTES)
        val capacity = maxOf(1, (end - start) / MINIMUM_MEAL_SPACING + 1)
        val survivors = entries.filter { it.minutesOfDay >= wake - 15 }
        val room = maxOf(0, capacity - survivors.size)
        val rescued = displaced.takeLast(room)
        val kept = (survivors + rescued).sortedBy { it.minutesOfDay }.toMutableList()
        if (kept.isEmpty()) {
            val last = entries.lastOrNull()
            if (last != null) { val c = last.copy(); c.minutesOfDay = minOf(23 * 60 + 30, start); return mutableListOf(c) }
        }
        if (kept.size == 1) kept[0].minutesOfDay = snapped(maxOf(kept[0].minutesOfDay, start))
        else {
            val step = (end - start).toDouble() / (kept.size - 1)
            kept.forEachIndexed { i, e -> e.minutesOfDay = snapped(start + (i * step).roundToIntSwift()) }
        }
        return kept
    }

    /** A meal no entry has yet, for an invented slot to log under. */
    private fun hasFreeMeal(entries: List<Entry>) = entries.map { it.meal }.toSet().size < Meal.entries.size

    private fun availableMeal(minutes: Int, taken: Set<Meal>): Meal {
        val free = Meal.entries.filter { it !in taken }
        val suggested = Meal.suggested(minutes)
        if (free.isEmpty()) return suggested
        if (suggested in free) return suggested
        return free.minByOrNull { abs(it.typicalMinutesOfDay - minutes) } ?: suggested
    }

    private fun assignRoles(entries: MutableList<Entry>, blocks: List<SessionBlock>, bigMeal: Meal?, baseLead: Int) {
        assignSessionRoles(entries, blocks, baseLead)
        if (bigMeal != null) entries.firstOrNull { it.meal == bigMeal && !it.skipped }?.let { it.isBig = true; it.weight *= BIG_MEAL_WEIGHT_FACTOR }
    }

    private fun reassignSessionRoles(entries: MutableList<Entry>, blocks: List<SessionBlock>, day: DayLog, baseLead: Int): MutableList<Entry> {
        for (e in entries) { e.role = MealRole.NORMAL; e.carbFloor = 0.0; e.proteinFloor = 0.0 }
        assignSessionRoles(entries, blocks, baseLead)
        entries.removeAll { it.isSynthetic && it.role == MealRole.NORMAL && !it.isLocked && day.calories(it.meal) == 0 }
        for (e in entries) if (e.isSynthetic) e.label = when (e.role) {
            MealRole.PRE_WORKOUT -> "Pre-Session Fuel"; MealRole.RECOVERY -> "Recovery Snack"; else -> e.meal.label
        }
        return entries
    }

    private fun assignSessionRoles(entries: MutableList<Entry>, blocks: List<SessionBlock>, baseLead: Int) {
        for (block in blocks) {
            val start = block.minutesOfDay; val end = block.endMinutesOfDay
            if (block.fuel.preCarbs > 0) {
                // With every meal taken there's no slot to invent, so the nearest one before it does the job.
                entries.filter { !it.skipped && it.minutesOfDay <= start && it.minutesOfDay >= start - maxOf(PRE_WORKOUT_WINDOW_MINUTES, baseLead) }
                    .ifEmpty { if (hasFreeMeal(entries)) emptyList() else entries.filter { !it.skipped && it.minutesOfDay <= start } }
                    .maxByOrNull { it.minutesOfDay }?.let { it.role = MealRole.PRE_WORKOUT; it.carbFloor = maxOf(it.carbFloor, block.fuel.preCarbs.toDouble()) }
            }
            if (block.fuel.recoveryProtein > 0 || block.fuel.recoveryCarbs > 0) {
                entries.filter { !it.skipped && it.minutesOfDay >= end && it.minutesOfDay <= end + recoveryWindow(block.session.intensity) }
                    .ifEmpty { if (hasFreeMeal(entries)) emptyList() else entries.filter { !it.skipped && it.minutesOfDay >= end } }
                    .minByOrNull { it.minutesOfDay }?.let {
                        it.role = MealRole.RECOVERY
                        it.carbFloor = maxOf(it.carbFloor, block.fuel.recoveryCarbs.toDouble())
                        it.proteinFloor = maxOf(it.proteinFloor, block.fuel.recoveryProtein.toDouble())
                    }
            }
        }
    }

    private fun lockPastMeals(entries: MutableList<Entry>, day: DayLog, nowMinutes: Int, blocks: List<SessionBlock>, tc: TimeContext): MutableList<Entry> {
        for (e in entries) {
            if (e.skipped || e.minutesOfDay >= nowMinutes) continue
            val eaten = day.calories(e.meal)
            if (eaten <= 0) continue
            val facts = day.facts(e.meal)
            e.isLocked = true; e.lockedCalories = eaten; e.carbs = facts.carbsGrams; e.fat = facts.fatGrams
            e.protein = day.protein(e.meal).toDouble()
            val first = day.foods(e.meal).firstOrNull()
            if (first != null && tc.dayOf(first.occurredAt) == day.date) {
                val actual = tc.minutesOfDay(first.occurredAt)
                if (abs(actual - e.minutesOfDay) >= 20) { e.shiftedFrom = e.minutesOfDay; e.minutesOfDay = actual }
            }
        }
        return spaced(entries, blocks)
    }

    // MARK: Allocation

    private fun allocate(entries: List<Entry>, openIndices: List<Int>, remaining: Macros, dayTotal: Macros,
                         normalMealCount: Int, advisories: MutableList<String>) {
        if (openIndices.isEmpty()) return
        val weights = openIndices.map { entries[it].weight }
        val evenShare = 1.0 / maxOf(1, normalMealCount)
        fun ceilingShare(i: Int) = maxOf(if (entries[i].isBig) MAX_SHARE_OF_DAY_BIG else MAX_SHARE_OF_DAY, evenShare)

        val proteinCeilings = openIndices.map { maxOf(remaining.protein, 1.0) }
        val proteinFloors = openIndices.map { i ->
            val wanted = if (entries[i].weight >= 0.6) MIN_PROTEIN_PER_MEAL else 0.0
            minOf(maxOf(entries[i].proteinFloor, wanted), maxOf(remaining.protein, 1.0))
        }
        val proteinWeights = openIndices.map { maxOf(0.35, entries[it].weight) }
        val proteinResult = distribute(maxOf(0.0, remaining.protein), proteinWeights, proteinFloors, proteinCeilings)

        var carbFloors = openIndices.map { entries[it].carbFloor }
        val floorTotal = carbFloors.sum()
        val floorCeiling = if (openIndices.size > 2) maxOf(0.0, remaining.carbs) * MAX_WORKOUT_FLOOR_SHARE else maxOf(0.0, remaining.carbs)
        if (floorTotal > floorCeiling && floorTotal > 0) {
            val factor = floorCeiling / floorTotal
            carbFloors = carbFloors.map { it * factor }
            advisories.add("Today's carb target doesn't cover what the session needs, so the fuel around it was scaled down. If this happens often, raise the day's target.")
        }
        val carbCeilings = openIndices.mapIndexed { n, i -> maxOf(carbFloors[n], dayTotal.carbs * ceilingShare(i)) }
        val carbResult = distribute(maxOf(0.0, remaining.carbs), weights, carbFloors, carbCeilings)

        val fatWeights = openIndices.map { i -> if (entries[i].role == MealRole.PRE_WORKOUT) entries[i].weight * PRE_WORKOUT_FAT_FACTOR else entries[i].weight }
        val fatCeilings = openIndices.map { maxOf(1.0, dayTotal.fat * ceilingShare(it)) }
        val fatResult = distribute(maxOf(0.0, remaining.fat), fatWeights, List(openIndices.size) { 0.0 }, fatCeilings)

        openIndices.forEachIndexed { n, i ->
            entries[i].protein = proteinResult.first[n]; entries[i].carbs = carbResult.first[n]; entries[i].fat = fatResult.first[n]
        }
        val overflow = carbResult.second * 4 + proteinResult.second * 4 + fatResult.second * 9
        if (overflow > 150) advisories.add("About ${overflow.roundToIntSwift()} calories more than fits sensibly in the meals you have left. Eat what you can. Adding a snack would make room for the rest.")
    }

    /** Water-filling distribution; returns (allocation, overflow). */
    fun distribute(total: Double, weights: List<Double>, floors: List<Double>, ceilings: List<Double>): Pair<List<Double>, Double> {
        val n = weights.size
        if (n == 0) return emptyList<Double>() to total
        val allocation = DoubleArray(n) { minOf(maxOf(0.0, floors[it]), maxOf(0.0, ceilings[it])) }
        var remaining = total - allocation.sum()
        if (remaining <= 0.0001) return allocation.toList() to remaining
        val open = (0 until n).filter { allocation[it] < ceilings[it] - 0.0001 }.toMutableSet()
        for (pass in 0 until n + 1) {
            if (remaining <= 0.0001 || open.isEmpty()) break
            val weightSum = open.sumOf { maxOf(0.0, weights[it]) }
            if (weightSum <= 0) break
            var spill = 0.0
            val saturated = mutableListOf<Int>()
            val pool = remaining
            for (i in open.sorted()) {
                val want = pool * maxOf(0.0, weights[i]) / weightSum
                val room = ceilings[i] - allocation[i]
                if (want >= room) { allocation[i] = ceilings[i]; spill += want - room; saturated.add(i) }
                else allocation[i] += want
            }
            saturated.forEach { open.remove(it) }
            remaining = spill
        }
        return allocation.toList() to maxOf(0.0, remaining)
    }

    private fun markIronFocus(entries: List<Entry>, openIndices: List<Int>) {
        openIndices.maxByOrNull { entries[it].protein }?.let { entries[it].isIronFocus = true }
    }

    // MARK: Words

    private fun why(e: Entry, blocks: List<SessionBlock>): String {
        if (e.skipped) return "Skipped. Its share went to the meals still ahead of you."
        if (e.isLocked) return "Already eaten. The rest of the day is planned around it."
        return when (e.role) {
            MealRole.PRE_WORKOUT -> {
                val session = blocks.firstOrNull { it.minutesOfDay >= e.minutesOfDay }
                val gap = session?.let { maxOf(0, it.minutesOfDay - e.minutesOfDay) } ?: 0
                val whenText = if (gap >= 60) "about ${gap / 60} hr${if (gap % 60 >= 30) "½" else ""} before" else "$gap min before"
                "This one sits $whenText your session — carbs are the priority, and they need time to land."
            }
            MealRole.RECOVERY -> "Straight after the session. Carbs to refill, protein to repair."
            MealRole.NORMAL -> when {
                e.isBig -> "The meal you're planning around. The others are smaller to make room for it."
                e.isSynthetic -> "Added because the training needed fuel here and no scheduled meal was close enough."
                else -> "A normal meal — carbs, protein, and fat in the day's usual proportions."
            }
        }
    }

    private fun headline(targets: DailyTargets, mealCount: Int, blocks: List<SessionBlock>): String {
        val parts = mutableListOf<String>()
        targets.trainingLoad?.let { parts.add("${it.label} day") }
        parts.add("${targets.calories} cal")
        if (mealCount > 0) parts.add("$mealCount meal${if (mealCount == 1) "" else "s"}")
        if (blocks.isNotEmpty()) parts.add("${blocks.size} session${if (blocks.size == 1) "" else "s"}")
        return parts.joinToString(" · ")
    }

    private fun subhead(day: DayLog, entries: List<Entry>, blocks: List<SessionBlock>): String {
        val big = day.bigMeal
        if (big != null && entries.any { it.meal == big && it.isBig }) return "Built around ${big.label.lowercase()} — the rest of the day makes room for it."
        val skipped = entries.filter { it.skipped }
        if (skipped.isNotEmpty()) {
            val names = skipped.joinToString(" and ") { it.label.lowercase() }
            return "${names.take(1).uppercase()}${names.drop(1)} skipped — spread across what's left."
        }
        if (day.wakeMinutesOfDay != null) return "Late start, so the day's food is spread over the hours left."
        val first = blocks.firstOrNull()
        if (first != null && first.fuel.needsInWorkoutFuel) return "Fuel is built around ${first.session.name.lowercase()} — eat before it, refill after."
        return "Close to these targets is fine."
    }

    // MARK: Convenience

    fun runningLate(sessions: List<TrainingSession>, day: DayLog, date: LocalDate, now: Instant, tc: TimeContext): List<TrainingSession> {
        if (date != tc.dayOf(now)) return sessions
        val nowMinutes = tc.minutesOfDay(now)
        fun ateDuring(start: Int, end: Int) = day.foods.any {
            // A gel at the start time means they are training.
            if (it.workoutKey != null || tc.dayOf(it.occurredAt) != date) false else { val m = tc.minutesOfDay(it.occurredAt); m >= start && m < end }
        }
        var cursor = snapped(nowMinutes, Rounding.UP)
        val result = sessions.toMutableList()
        val order = sessions.indices.sortedWith(compareBy({ sessions[it].hour }, { sessions[it].minute }))
        for (i in order) {
            val s = sessions[i]
            if (s.completed || day.isWorkoutSkipped(s.skipKey) || day.foods.any { it.workoutKey == s.skipKey }) continue
            val start = s.hour * 60 + s.minute; val end = start + s.minutes
            val overdue = nowMinutes >= end || (nowMinutes > start && ateDuring(start, minOf(end, nowMinutes + 1)))
            if (!overdue) continue
            val newStart = maxOf(cursor, snapped(nowMinutes, Rounding.UP))
            if (newStart + s.minutes > 23 * 60) continue
            result[i] = s.moved(newStart)
            cursor = snapped(newStart + s.minutes + 15, Rounding.UP)
        }
        return result
    }

    /** Build the day plan from everything the app knows (`plan(for:day:plan:profile:targets:…)`). */
    fun planFor(date: LocalDate, day: DayLog, planModel: Plan, profile: UserProfile, targets: DailyTargets,
                weather: WeatherContext? = null, cyclePhase: CyclePhase? = null, now: Instant, tc: TimeContext): DayPlan {
        planModel.ensureMealSchedule()
        fun fuel(s: TrainingSession) = FuelingEngine.plan(s, planModel.currentWeight, planModel.sweatProfile(s.category, s.intensity, tc.zone),
            if (planModel.weatherAwareFueling) weather else null, cyclePhase)
        val (paired, unmatched) = TrainingSession.reconciled(planModel.bookedSessions(date), day.workouts, tc.zone)
        val everything = runningLate(paired + unmatched.filter { it.minutes > 0 }.map { TrainingSession.of(it, tc.zone) }, day, date, now, tc)
            .sortedWith(compareBy({ it.hour }, { it.minute }))
        fun isOff(s: TrainingSession) = !s.completed && day.isWorkoutSkipped(s.skipKey)
        val sessions = everything.filter { !isOff(it) }
        val skipped = everything.filter { isOff(it) }.map { SessionBlock(it.id, it, fuel(it), true) }
        val iron = IronCoach.evaluate(planModel.latestIronLabs, profile.sex, tc.dayOf(now))
        return plan(date, day, planModel, targets, sessions, sessions.map { fuel(it) }, skipped, iron, now, tc)
    }
}
