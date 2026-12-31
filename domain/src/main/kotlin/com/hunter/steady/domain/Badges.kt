package com.hunter.steady.domain

import java.util.Locale

/**
 * A badge you can earn, and how close you are to it. Port of 75/Services/Badges.swift, without the friends families
 * (friends aren't available on Android).
 */
data class Milestone(
    /** The family's name and the number: "workouts50". */
    val id: String, val family: String, val label: String, val group: Group, val earned: Boolean,
    /** How far along, 0 to 1. */
    val progress: Double, /** "34 of 50". */ val soFar: String,
) {
    enum class Group(val label: String) { SHOWING_UP("Showing up"), TRAINING("Training"), GOALS("Daily goals"), FOOD("Food and cooking"), WEIGHT("Weight") }

    private class Family(val name: String, val group: Group, val steps: List<Int>, val label: (Int) -> String)

    companion object {
        private fun f(n: Int) = String.format(Locale.getDefault(), "%,d", n)

        private val families = listOf(
            Family("streak", Group.SHOWING_UP, listOf(3, 7, 14, 30, 50, 75, 100, 200, 365)) { "$it-day streak" },
            Family("tracked", Group.SHOWING_UP, listOf(7, 30, 75, 100, 200, 365)) { "$it days tracked" },
            Family("workouts", Group.TRAINING, listOf(1, 10, 25, 50, 100, 250, 500)) { if (it == 1) "First workout" else "$it workouts" },
            Family("miles", Group.TRAINING, listOf(26, 100, 250, 500, 1000, 2500)) { "${f(it)} miles" },
            Family("km", Group.TRAINING, listOf(42, 100, 250, 500, 1000, 2500, 5000)) { "${f(it)} km" },
            Family("lifted", Group.TRAINING, listOf(10_000, 50_000, 100_000, 250_000, 500_000, 1_000_000)) { "${f(it)} lb lifted" },
            Family("liftedkg", Group.TRAINING, listOf(5_000, 25_000, 50_000, 100_000, 250_000, 500_000)) { "${f(it)} kg lifted" },
            Family("records", Group.TRAINING, listOf(1, 5, 10, 25, 50, 100)) { if (it == 1) "First lifting record" else "$it lifting records" },
            Family("perfect", Group.GOALS, listOf(1, 7, 30, 75, 100, 200)) { if (it == 1) "First perfect day" else "$it perfect days" },
            Family("protein", Group.GOALS, listOf(7, 30, 100, 200)) { "Protein goal, $it days" },
            Family("water", Group.GOALS, listOf(7, 30, 100, 200)) { "Water goal, $it days" },
            Family("photos", Group.GOALS, listOf(1, 10, 30, 75)) { if (it == 1) "First progress photo" else "Photos on $it days" },
            Family("foods", Group.FOOD, listOf(25, 100, 500, 1000, 2500)) { "${f(it)} foods logged" },
            Family("recipes", Group.FOOD, listOf(1, 5, 25, 50)) { if (it == 1) "First recipe saved" else "$it recipes saved" },
            Family("cooked", Group.FOOD, listOf(1, 5, 10, 25, 50)) { if (it == 1) "First batch cooked" else "$it batches cooked" },
            Family("planned", Group.FOOD, listOf(1, 4, 12, 26)) { if (it == 1) "First meal plan" else "$it meal plans" },
            Family("lost", Group.WEIGHT, listOf(5, 10, 15, 20, 25)) { "$it lb down" },
            Family("lostkg", Group.WEIGHT, listOf(2, 4, 6, 8, 10, 12)) { "$it kg down" },
        )

        /** Every badge on offer, given how far along each family is. One in [kept] stays earned: a streak ends, but it happened. */
        fun all(counts: Map<String, Double>, kept: Set<String> = emptySet()): List<Milestone> = families.flatMap { fam ->
            val have = counts[fam.name] ?: return@flatMap emptyList()
            fam.steps.map { step ->
                val id = "${fam.name}$step"
                val earned = have >= step || (fam.group != Group.WEIGHT && id in kept)
                Milestone(id, fam.name, fam.label(step), fam.group, earned, if (earned) 1.0 else (have / step).coerceIn(0.0, 1.0), "${f(have.toInt())} of ${f(step)}")
            }
        }

        /** One a friend has, from its ID. Null when it isn't one this version knows. */
        fun badge(id: String): Milestone? { val m = Regex("([a-z]+)(\\d+)").matchEntire(id) ?: return null; val step = m.groupValues[2].toIntOrNull() ?: return null
            val fam = families.firstOrNull { it.name == m.groupValues[1] && step in it.steps } ?: return null
            return Milestone(id, fam.name, fam.label(step), fam.group, true, 1.0, "${f(step)} of ${f(step)}") }

        /** For a short row: the best badge of each family, then the closest ones still to earn. */
        fun highlights(all: List<Milestone>): List<Milestone> {
            val best = linkedMapOf<String, Milestone>()
            all.filter { it.earned }.forEach { best[it.family] = it }
            return best.values.toList() + all.filter { !it.earned }.distinctBy { it.family }.sortedByDescending { it.progress }.take(3)
        }

        /** One walk of the log for all of it. */
        fun counts(g: SteadyGraph, targets: TargetBook, tc: TimeContext): Map<String, Double> {
            val plan = g.plan ?: return emptyMap()
            val out = mutableMapOf("workouts" to 0.0, "perfect" to 0.0, "protein" to 0.0, "water" to 0.0, "photos" to 0.0, "foods" to 0.0, "tracked" to 0.0)
            fun add(k: String, n: Double = 1.0) { out[k] = (out[k] ?: 0.0) + n }
            var miles = 0.0; var pounds = 0.0
            for (day in plan.days.filter { it.hasActivity }) {
                add("tracked"); add("workouts", day.workouts.size.toDouble()); add("foods", day.foods.size.toDouble())
                if (day.photos.isNotEmpty()) add("photos")
                for (log in day.workouts) {
                    miles += log.recordedMiles ?: 0.0
                    log.sets.filter { it.type != SetType.WARMUP }.forEach { pounds += (it.weightLbs ?: 0.0) * it.reps }
                }
                val goals = CalorieEngine.goalProgress(day, plan, targets.targets(day.date), tc)
                if (goals.isNotEmpty() && goals.all { it.met }) add("perfect")
                goals.filter { it.met }.forEach { if (it.goal == DailyGoal.PROTEIN) add("protein"); if (it.goal == DailyGoal.WATER) add("water") }
            }
            // Goals nobody tracks aren't badges anyone can earn.
            for ((goal, name) in listOf(DailyGoal.PROTEIN to "protein", DailyGoal.WATER to "water", DailyGoal.PHOTO to "photos"))
                if (!plan.tracks(goal) && out[name] == 0.0) out.remove(name)
            out["streak"] = CalorieEngine.streakStats(plan, targets, tc).current.toDouble()
            out[if (Units.use.distance == DistanceUnit.KM) "km" else "miles"] = Units.shownDistance(miles)
            out[if (Units.use.weight == WeightUnit.KG) "liftedkg" else "lifted"] = Units.shownWeight(pounds)
            out["records"] = LiftHistory.all(plan).sumOf { it.records }.toDouble()
            out[if (Units.use.weight == WeightUnit.KG) "lostkg" else "lost"] = Units.shownWeight(maxOf(0.0, plan.startingWeight - CalorieEngine.trendWeight(plan)))
            out["recipes"] = g.savedMeals.count { it.inLibrary && it.isRecipe }.toDouble()
            out["cooked"] = g.prepSessions.count { it.completedAt != null }.toDouble()
            out["planned"] = g.windows.size.toDouble()
            return out
        }
    }
}
