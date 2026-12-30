package com.hunter.steady.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.*

/** Port of 75Tests/OtherAppImportTests.swift. */
class OtherAppImportTest {
    private fun read(t: String) = OtherAppImport.read(t.toByteArray())!!
    private val hevy = """
"title","start_time","end_time","description","exercise_title","superset_id","exercise_notes","set_index","set_type","weight_kg","reps","distance_km","duration_seconds","rpe"
"Lower, heavy","15 Sep 2025, 07:48","15 Sep 2025, 09:13","","Squat (Barbell)",0,"",0,"warmup",37.5,10,,0,6
"Lower, heavy","15 Sep 2025, 07:48","15 Sep 2025, 09:13","","Squat (Barbell)",0,"",1,"normal",100,5,,0,9
"Lower, heavy","15 Sep 2025, 07:48","15 Sep 2025, 09:13","","Seated Leg Curl (Machine)",0,"",0,"failure",78,12,,0,9.5
"Lower, heavy","15 Sep 2025, 07:48","15 Sep 2025, 09:13","","Plank",,"",0,"normal",,,,60,
"Run","16 Sep 2025, 07:00","16 Sep 2025, 07:30","","Running",,"",0,"normal",,,5,1800,
""".trimStart()

    @Test fun readsHevy() {
        val g = read(hevy); assertEquals(listOf(OtherAppImport.Source.HEVY), g.sources); assertEquals(WeightUnit.KG, g.unit); assertEquals(listOf("Lower, heavy", "Run"), g.workouts.map { it.name }); assertEquals(85, g.workouts[0].minutes)
        val l = g.workouts[0].lifts; assertEquals(listOf(SetType.WARMUP, SetType.NORMAL, SetType.FAILURE), l.map { it.type }); assertNotNull(l[0].superset); assertEquals(l[0].superset, l[2].superset)
        assertEquals(3.107, g.workouts[1].miles!!, .001); assertEquals(0, g.skipped)
    }
    @Test fun readsStrongOldAndNew() {
        val old = read("Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,RPE\n2024-11-28 17:36:08,\"B\",1h 5m,\"Bent Over Row (Barbell)\",W,10.0,13.0,0,0.0,\n2024-11-28 17:36:08,\"B\",1h 5m,\"Bent Over Row (Barbell)\",1,20.0,5.0,0,0.0,\n2024-11-28 17:36:08,\"B\",1h 5m,\"Bent Over Row (Barbell)\",Rest Timer,,,0,90.0,\n")
        assertNull(old.unit); assertEquals(1, old.workouts.size); assertEquals(65, old.workouts[0].minutes)
        assertEquals(listOf(OtherAppImport.Lift("Bent Over Row (Barbell)", 13, 10.0, SetType.WARMUP), OtherAppImport.Lift("Bent Over Row (Barbell)", 5, 20.0)), old.workouts[0].lifts)
        val new = read("\uFEFFDate;Workout Name;Exercise Name;Set Order;Weight;Weight Unit;Reps\r\n2024-01-15 10:30:00;A;Squat;1;82,5;kg;5\r\n"); assertEquals(WeightUnit.KG, new.unit); assertEquals(82.5, new.workouts[0].lifts[0].weight!!, 0.0)
    }
    @Test fun readsMyFitnessPal() {
        val m = read("Date,Meal,Calories,Fat (g),Saturated Fat,Polyunsaturated Fat,Cholesterol,Sodium (mg),Potassium,Carbohydrates (g),Fiber,Sugar,Protein (g),Note\n2025-03-01,Breakfast,412.6,12,3,1,40,\"1,436\",200,50,6,12,24.6,\n2025-03-01,Snacks,150,5,1,0,0,80,0,20,2,8,4,\n2025-03-02,Lunch,0,0,0,0,0,0,0,0,0,0,0,\n")
        assertEquals(2, m.foods.size); assertEquals(413, m.foods[0].calories); assertEquals(1436.0, m.foods[0].facts.sodiumMg, 0.0); assertEquals(3.0, m.foods[0].facts.saturatedFatGrams, 0.0); assertEquals(Meal.AFTERNOON_SNACK, m.foods[1].meal)
        val f = read("Date,Entry,Item,Amount,Calories,Carbs,Fat,Protein,Cholest,Sodium,Sugars,Fiber\n\"January 1, 2019\",Breakfast,Sweet Potato Soup,2 serving(s),638,103g,15g,32g,52mg,\"3,436mg\",40g,17g\nTOTAL:,,,,638,,,,,,,\n")
        assertEquals(listOf("Sweet Potato Soup"), f.foods.map { it.name }); assertEquals(103.0, f.foods[0].facts.carbsGrams, 0.0); assertEquals(52.0, f.foods[0].facts.cholesterolMg, 0.0); assertEquals(0, f.skipped)
        val w = read("Date,Weight\n2025-03-01,181.4\n2025-03-02,\n"); assertEquals(listOf(181.4), w.weights.map { it.amount }); assertNull(w.unit)
        val x = read("Date,Exercise,Type,Exercise Calories,Exercise Minutes,Sets\n2025-03-01,Running,Cardio,300,30,\n2025-03-01,Garmin calorie adjustment,Cardio,120,1,\n"); assertEquals(listOf("Running"), x.workouts.map { it.name }); assertEquals(300, x.workouts[0].calories)
        assertNull(OtherAppImport.read("hello, there\n1,2\n".toByteArray()))
    }
    @Test fun numbersAndDates() {
        assertEquals(3436.0, CSVFile.number("3,436mg")!!, 0.0); assertEquals(82.5, CSVFile.number("82,5")!!, 0.0); assertEquals(1234.5, CSVFile.number("1.234,5")!!, 0.0); assertEquals(1.234, CSVFile.number("1,234", true)!!, 0.0); assertNull(CSVFile.number("--"))
        val d = CSVDates(listOf("03/04/2025", "25/04/2025")); assertEquals(LocalDate.of(2025, 4, 3), d.date("03/04/2025")!!.toLocalDate()); assertNull(d.date("2999-01-01"))
        assertEquals(LocalDate.of(2025, 3, 4), CSVDates(listOf("03/04/2025"), country = "US").date("03/04/2025")!!.toLocalDate())
        assertEquals(LocalDateTime.of(2025, 9, 15, 19, 48), CSVDates(emptyList()).date("Sep 15, 2025, 7:48 PM"))
        assertEquals(listOf(83, 55, 83, 23, 60, 120, 0), listOf("1h 23m", "55m", "01:23:45", "23:45", "3600", "2h", null).map(OtherAppImport::minutes))
    }
    @Test fun exerciseNamesMatchOnlyWhenTheWordsDo() {
        val n = ExerciseNames(listOf("Barbell Squat", "Hammer Curls", "Front Barbell Squat")); assertEquals("Barbell Squat", n.match("Squat (Barbell)")); assertEquals("Hammer Curls", n.match("Hammer Curl")); assertNull(n.match("Squat (Smith Machine)"))
    }
    @Test fun addsOnceKeepsWhatsThereAndCanBeUndone() {
        val tc = TimeContext(Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC), ZoneOffset.UTC, DayOfWeek.MONDAY)
        val plan = Plan(createdAt = tc.now(), startDate = LocalDate.of(2025, 1, 1), startingWeight = 180.0, goalWeight = 170.0, paceLbsPerWeek = 1.0, proteinTargetGrams = 150)
        val mine = DayLog(date = LocalDate.of(2025, 3, 1), weight = 180.0); plan.days.add(mine); mine.appendFoods(listOf(FoodLog(name = "Eggs", calories = 200, proteinGrams = 18, createdAt = tc.now())), Meal.BREAKFAST, null, tc)
        val watch = WorkoutLog(name = "Traditional Strength Training", minutes = 84, category = WorkoutCategory.STRENGTH, startHour = 7, startMinute = 50, createdAt = tc.now(), healthKitID = "x")
        val september = DayLog(date = LocalDate.of(2025, 9, 15)); plan.days.add(september); september.workouts.add(watch)
        val all = read(hevy); all.add(read("Date,Meal,Calories,Fat (g),Carbohydrates (g),Protein (g)\n2025-03-01,Breakfast,412,12,50,24\n2025-03-01,Lunch,600,20,70,40\n2025-03-01,Lunch,100,0,25,0\n")); all.add(read("Date,Weight\n2025-03-01,79\n2025-03-02,80\n"))
        assertEquals(WeightUnit.KG, all.unit)
        val first = all.apply(plan, WeightUnit.LB, tc, listOf("Barbell Squat")); assertEquals(listOf(2, 3, 2, 1, 2), listOf(first.workouts, first.sets, first.foods, first.weights, first.alreadyThere))
        assertEquals(1, september.workouts.size); val squat = watch.sets.first { it.reps == 5 }; assertEquals("Barbell Squat", squat.exerciseName); assertEquals(220.46, squat.weightLbs!!, .01)
        assertEquals(180.0, mine.weight!!, 0.0); assertEquals(3, mine.foods.size); assertEquals(4, plan.days.size)
        assertTrue(all.apply(plan, WeightUnit.LB, tc, listOf("Barbell Squat")).isEmpty); assertEquals(4, plan.days.size)
        first.takeBack(plan); assertEquals(2, plan.days.size); assertEquals(listOf("Eggs"), mine.foods.map { it.name }); assertTrue(watch.sets.isEmpty()); assertTrue(plan.customExercises.isEmpty())
    }
}
