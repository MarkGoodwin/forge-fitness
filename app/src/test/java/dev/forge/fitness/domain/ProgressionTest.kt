package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.domain.Progression.Reason.*
import org.junit.Assert.*
import org.junit.Test

class ProgressionTest {
    private val bench = Exercise("b", "Barbell bench press", "barbell bench press", "Chest", "Barbell")
    private val squat = Exercise("s", "Barbell squat", "barbell squat", "Quads", "Barbell")
    private fun sets(n: Int, min: Int, max: Int? = min, weight: Double? = null, reps: List<Int> = emptyList(), unit: WeightUnit = WeightUnit.LB) =
        List(n) { LoggedSet(sessionExerciseId = "e", position = it, planRepMin = min, planRepMax = max, weight = weight, reps = reps.getOrNull(it) ?: min, unit = unit, completedAt = 1L.takeIf { weight != null }) }
    private fun past(vararg s: List<LoggedSet>, planned: String = "") = PastLift("p", s.toList().flatten(), planned)
    private fun next(today: List<LoggedSet>, e: Exercise?, vararg history: PastLift) = Progression.advise(today, Lift(e, history.toList())).values.toList()
    private fun Progression.Advice.sum() = Triple(reason, weights.distinct(), reps)

    /** The example the feature was asked for: 5 sets of 5 bench press, starting at 185. */
    @Test fun fiveByFiveFrom185() {
        val plan = sets(5, 5); val done = past(sets(5, 5, weight = 185.0))
        assertEquals(Triple(UP, listOf(190.0), List(5) { 5 }), next(plan, bench, done).single().sum())
        val missed = past(sets(5, 5, weight = 185.0, reps = listOf(5, 5, 5, 4, 3)))
        assertEquals(HOLD to listOf(185.0), next(plan, bench, missed).single().let { it.reason to it.weights.distinct() })
        assertEquals(HOLD, next(plan, bench, missed, missed, done).single().reason)
        assertEquals(DELOAD to listOf(165.0), next(plan, bench, missed, missed, missed).single().let { it.reason to it.weights.distinct() })
        assertEquals("builds back up", listOf(170.0), next(plan, bench, past(sets(5, 5, weight = 165.0)), missed, missed, missed).single().weights.distinct())
        assertEquals(listOf(45.0 to 5, 95.0 to 5, 130.0 to 3, 160.0 to 2), Progression.warmUps(185.0, WeightUnit.LB))
        assertTrue(next(plan, bench).isEmpty())
    }

    @Test fun setsThatWereNeverDoneCountAsMissed() {
        assertEquals(HOLD, next(sets(5, 5), bench, past(sets(4, 5, weight = 185.0), planned = "5-5:5")).single().reason)
        assertEquals("older workouts do not know their plan", UP, next(sets(5, 5), bench, past(sets(4, 5, weight = 185.0))).single().reason)
    }

    @Test fun rangesAddRepsBeforeWeight() {
        val plan = sets(3, 8, 12)
        assertEquals(Triple(REPS, listOf(100.0), listOf(11, 10, 9)), next(plan, bench, past(sets(3, 8, 12, 100.0, listOf(10, 9, 8)))).single().sum())
        assertEquals(REPS, next(plan, bench, past(sets(3, 8, 12, 100.0, listOf(12, 12, 11)))).single().reason)
        assertEquals(Triple(UP, listOf(105.0), listOf(8, 8, 8)), next(plan, bench, past(sets(3, 8, 12, 100.0, listOf(12, 12, 12)))).single().sum())
        assertEquals(HOLD, next(plan, bench, past(sets(3, 8, 12, 100.0, listOf(9, 8, 7)))).single().reason)
    }

    @Test fun eachRepTargetIsJudgedOnItsOwn() {
        val p = past(sets(1, 30, weight = 95.0), sets(2, 10, 12, 135.0, listOf(12, 12)), sets(1, 3, 6, 185.0, listOf(2)))
        val a = next(sets(1, 30) + sets(2, 10, 12) + sets(1, 3, 6), bench, p)
        assertEquals(listOf(UP to 100.0, UP to 140.0, HOLD to 185.0), a.map { it.reason to it.weights.first() })
        assertEquals("10 sets of 10 never uses the 3 sets of 10 weight", emptyList<Progression.Advice>(), next(sets(10, 10), null, past(sets(3, 10, weight = 135.0))))
    }

    @Test fun lastSetToFailureUsesItsMinimum() {
        val plan = sets(4, 5) + sets(1, 5, null).map { it.copy(planToFailure = true) }
        val p = past(sets(4, 5, weight = 185.0) + sets(1, 5, null, 185.0, listOf(9)).map { it.copy(planToFailure = true) })
        assertEquals(listOf(UP to 5), next(plan, bench, p).map { it.reason to it.weights.size })
    }

    @Test fun weightsThatChangeWithinAWorkout() {
        val climb = sets(3, 5).mapIndexed { i, s -> s.copy(weight = 135.0 + i * 20, completedAt = 1) }
        assertEquals("a climb is kept", listOf(140.0, 160.0, 180.0), next(sets(3, 5), bench, past(climb)).single().weights)
        val drop = climb.reversed(); assertEquals(LOWERED to listOf(175.0), next(sets(3, 5), bench, past(drop)).single().let { it.reason to it.weights.distinct() })
        val heavyMiddle = sets(10, 10, weight = 135.0).mapIndexed { i, s -> if (i in 3..5) s.copy(weight = 185.0, reps = 2) else s }
        assertEquals("heavy middle sets are extras", UP to listOf(140.0), next(sets(10, 10), bench, past(heavyMiddle)).single().let { it.reason to it.weights.distinct() })
    }

    @Test fun stepsAndUnits() {
        assertEquals(listOf(10.0, 5.0, 5.0, 2.5), listOf(Progression.step(squat, WeightUnit.LB), Progression.step(bench, WeightUnit.LB), Progression.step(squat, WeightUnit.KG), Progression.step(bench, WeightUnit.KG)))
        assertEquals(5.0, Progression.step(squat.copy(name = "Dumbbell goblet squat", nameKey = "dumbbell goblet squat", equipment = "Dumbbell"), WeightUnit.LB), 0.0)
        val mine = bench.copy(stepWeight = 2.5, stepUnit = WeightUnit.LB)
        assertEquals(listOf(187.5), next(sets(5, 5), mine, past(sets(5, 5, weight = 185.0))).single().weights.distinct())
        assertEquals("record in lb, workout in kg", listOf(86.5), next(sets(5, 5, unit = WeightUnit.KG), bench, past(sets(5, 5, weight = 185.0))).single().weights.distinct())
        assertEquals("bodyweight stays bodyweight", listOf(0.0), List(3) { past(sets(3, 5, weight = 0.0, reps = listOf(1))) }.let { next(sets(3, 5), bench, *it.toTypedArray()) }.single().weights.distinct())
    }

    @Test fun newRepTargetsGetACarefulEstimate() {
        val a = next(sets(3, 8, 12), bench, past(sets(5, 5, weight = 185.0))).single()
        assertEquals(Triple(ESTIMATE, 145.0, 5), Triple(a.reason, a.weights.first(), a.fromReps))
        assertTrue(next(sets(1, 30), bench, past(sets(5, 5, weight = 185.0))).isEmpty())
        assertTrue(next(sets(3, 8, 12), bench.copy(equipment = "Dip bars"), past(sets(5, 5, weight = 45.0))).isEmpty())
    }

    @Test fun lightLiftsNeedFewWarmUps() {
        assertTrue(Progression.warmUps(50.0, WeightUnit.LB).isEmpty())
        for (w in 45..600 step 5) { val u = Progression.warmUps(w.toDouble(), WeightUnit.LB).map { it.first }; assertEquals("$w", u.sorted().distinct(), u); assertTrue("$w", u.all { it < w }) }
        assertEquals(listOf(20.0, 50.0, 70.0, 87.5), Progression.warmUps(100.0, WeightUnit.KG).map { it.first })
    }

    @Test fun workoutsAreFoundByEquipmentAndTime() {
        fun plan(e: Exercise, n: Int, block: TemplateBlock = TemplateBlock(templateId = "t", position = 0)) = BlockPlan(block, listOf(ExercisePlan(TemplateExercise(blockId = "b", exerciseId = e.id, position = 0), e, List(n) { PlannedSet(templateExerciseId = "x", position = it, repMin = 10) })))
        fun outline(vararg b: BlockPlan) = WorkoutOutline(WorkoutTemplate(name = "W"), b.toList(), mapOf("b" to listOf("Triceps")))
        val push = Exercise("p", "Push-up", "push up", "Chest", tracking = Tracking.REPS); val curl = Exercise("c", "Curl", "curl", "Biceps")
        assertTrue(Finder.possible(outline(plan(push, 3)), setOf(Finder.NOTHING)))
        assertFalse("a curl needs some weight", Finder.possible(outline(plan(curl, 3)), setOf(Finder.NOTHING)))
        assertTrue(Finder.possible(outline(plan(curl, 3)), setOf("Dumbbell")))
        assertFalse(Finder.possible(outline(plan(curl, 3), plan(bench, 5)), setOf("Dumbbell")))
        assertTrue(Finder.possible(outline(plan(curl, 3), plan(bench, 5)), setOf("Dumbbell", "Barbell")))
        assertEquals(listOf("Barbell bench press"), outline(plan(bench, 1)).partly("Triceps").map { it.name })
        // 5 sets of 30 seconds and 4 rests of 90 seconds.
        assertEquals(9, outline(plan(bench, 5)).minutes(90))
        assertEquals("a set every 2 minutes", 20, outline(plan(bench, 10, TemplateBlock(templateId = "t", position = 0, intervalSec = 120))).minutes(90))
    }

    private val row = Exercise("r", "Barbell row", "barbell row", "Back", "Barbell")
    private fun on(date: String, weight: Double, reps: List<Int> = emptyList()) = PastLift(date, sets(5, 5, weight = weight, reps = reps), "5-5:5", date)
    private fun with(care: Care, vararg history: PastLift) = Progression.advise(sets(5, 5), Lift(bench, history.toList(), care)).values.single().let { it.reason to it.weights[0] }

    @Test fun aCurrentInjuryLowersTheWeightOnceAndHoldsIt() {
        val care = Care(injury = "shoulder", since = "2027-01-10")
        val before = on("2027-01-08", 185.0)
        assertEquals(EASED to 150.0, with(care, before))
        assertEquals("not lowered again", STEADY to 150.0, with(care, on("2027-01-12", 150.0), before))
        assertEquals("hurt in that day's workout", EASED to 150.0, with(care, on("2027-01-10", 185.0), before))
        assertEquals("already light on the first day", STEADY to 150.0, with(care, on("2027-01-10", 150.0), before))
        assertEquals("nothing to compare with", EASED to 150.0, with(care, on("2027-01-10", 185.0)))
        assertEquals("never under the empty bar", 45.0, Progression.lighter(50.0, WeightUnit.LB, bench), 0.0)
        assertEquals(5.0, Progression.lighter(5.0, WeightUnit.LB, null), 0.0)
    }

    @Test fun theFirstWorkoutAfterAnInjuryIsLighter() {
        val care = Care(healed = "shoulder", back = "2027-02-01"); val before = on("2027-01-08", 185.0)
        assertEquals(RETURN to 150.0, with(care, before)); assertEquals("then half steps up", UP to 152.5, with(care, on("2027-02-03", 150.0), before))
        assertEquals("trained the day it healed", UP to 152.5, with(care, on("2027-02-01", 150.0), before))
        fun care(from: String, to: String) = Body.care(bench, emptyList(), listOf(Injury(area = "SHOULDER", started = from, healed = to)), Profile())
        assertEquals("2027-02-01", care("2027-01-10", "2027-02-01").back); assertEquals("dates not known", "", care("2027-02-01", "2027-02-01").back)
        assertEquals("an old injury only makes the steps smaller", UP to 187.5, with(care("2020-01-01", "2020-06-01"), before))
    }

    @Test fun aHealedInjuryOrAgeMeansSmallerSteps() {
        val miss = on("2027-01-08", 185.0, listOf(5, 5, 5, 4, 3))
        for (care in listOf(Care(healed = "shoulder"), Care(older = true))) {
            assertEquals(UP to 187.5, with(care, on("2027-01-08", 185.0)))
            assertEquals(HOLD to 185.0, with(care, miss)); assertEquals(DELOAD, with(care, miss, miss).first)
        }
        val own = bench.copy(stepWeight = 5.0, stepUnit = WeightUnit.LB)
        assertEquals("a step you chose stays", 190.0, Progression.advise(sets(5, 5), Lift(own, listOf(on("2027-01-08", 185.0)), Care(older = true))).values.single().weights[0], 0.0)
    }

    @Test fun bodyWeightAndLevelGiveAFirstWeight() {
        fun first(e: Exercise, p: Profile, care: Care = Care(), reps: Int = 5) = Progression.advise(sets(5, reps), Lift(e, emptyList(), care, p)).values.singleOrNull()?.also { assertEquals(FIRST, it.reason) }?.weights?.get(0)
        val p = Profile(Level.INTERMEDIATE, 30, 180.0)
        assertEquals(100.0, first(bench, p)!!, 0.0)
        assertEquals("never under the empty bar", 45.0, first(bench, p.copy(level = Level.BEGINNER, weight = 100.0))!!, 0.0)
        assertTrue(first(bench, p.copy(level = Level.ADVANCED))!! > 100.0); assertTrue(first(bench, p.copy(age = 60))!! < 100.0)
        assertNull("no body weight", first(bench, p.copy(weight = null))); assertNull("under 18", first(bench, p.copy(age = 17)))
        assertNull("injured", first(bench, p, Care(injury = "chest"))); assertNull("high reps", first(bench, p, reps = 15))
        assertNull("not a main barbell lift", first(bench.copy(name = "Incline barbell bench press", nameKey = "incline barbell bench press"), p)); assertNotNull(first(row, p))
    }

    @Test fun injuriesMatchTheExercisesThatLoadThem() {
        fun hit(a: Area, name: String, main: String, vararg also: String) = a.uses(Exercise(name = name, nameKey = "", primaryMuscle = main), also.toList())
        assertTrue(hit(Area.SHOULDER, "Pull-up", "Back", "Biceps")); assertTrue(hit(Area.SHOULDER, "Barbell bench press", "Chest")); assertFalse(hit(Area.SHOULDER, "Barbell squat", "Quads", "Glutes"))
        assertTrue(hit(Area.KNEE, "Box step-up", "Glutes")); assertTrue(hit(Area.LOWER_BACK, "Romanian deadlift", "Hamstrings")); assertFalse(hit(Area.KNEE, "Bicycle crunch", "Core"))
        val i = Injury(area = "KNEE", started = "2027-01-01"); val squatCare = Body.care(squat, emptyList(), listOf(i, Injury(area = "HIP", started = "2020-01-01", healed = "2020-06-01"), Injury(area = "NEW_KIND", started = "2027-01-01")), Profile(age = 30))
        assertEquals(Care("knee", "2027-01-01", "hip or groin", false, "2020-06-01"), squatCare)
    }

    @Test fun levelsChangeTheDailies() {
        val b = TemplateBlock(templateId = "t", position = 0, type = BlockType.INTERVAL, workSec = 30, restSec = 30, intervalSec = 60, notes = "Start a set every minute: 30 seconds on, 30 seconds off.")
        assertEquals(listOf(20 to 40, null, 40 to 20), Level.entries.map { Levels.onOff(b, it) })
        assertEquals("Start a set every minute: 20 seconds on, 40 seconds off.", Levels.block(b, Level.BEGINNER).notes)
        assertNull("other timings are left alone", Levels.onOff(b.copy(workSec = 40, restSec = 20), Level.BEGINNER))
        assertEquals(listOf(6, 9, 10, 15, 20, 60), listOf(10, 15, 20, 25, 30, 100).map { Levels.amount(it, Level.BEGINNER) })
        assertEquals(listOf(12, 18, 25, 30, 35, 125), listOf(10, 15, 20, 25, 30, 100).map { Levels.amount(it, Level.ADVANCED) })
        val reps = PlannedSet(templateExerciseId = "x", position = 0, repMin = 20, repMax = 20); val plain = b.copy(workSec = null, restSec = 0)
        assertEquals("Beginner: 10 reps a set. The plan says 20.", Levels.note(listOf(reps), plain, Level.BEGINNER)); assertNull(Levels.note(listOf(reps), plain, Level.INTERMEDIATE))
        assertEquals("Advanced: 40 seconds on and 20 off. The plan says 30 and 30.", Levels.note(listOf(PlannedSet(templateExerciseId = "x", position = 0, durationSec = 30)), b, Level.ADVANCED))
        assertEquals(listOf(1, 2, 2, 3, 4, 7), listOf(1, 2, 3, 4, 5, 10).map(Levels::fewer))
    }

    @Test fun theThirdEasyDayInAWeekAsks() {
        val t = java.time.LocalDate.of(2027, 1, 10)
        assertFalse(Mood.ask(listOf("2027-01-09"), t)); assertTrue(Mood.ask(listOf("2027-01-09", "2027-01-04"), t))
        assertFalse("a week ago", Mood.ask(listOf("2027-01-09", "2027-01-03"), t)); assertFalse("same day twice", Mood.ask(listOf("2027-01-09", "2027-01-09"), t))
        assertFalse("asked already today", Mood.ask(listOf("2027-01-10", "2027-01-09", "2027-01-08"), t))
    }

    /** Ranges saved backwards by 1.4.0 and earlier are in old workouts, so advice has to cope with them. */
    @Test fun aBackwardsRepRangeDoesNotCrash() {
        val odd = sets(2, 12, weight = 100.0).map { it.copy(planRepMin = 12, planRepMax = 1) }
        val a = Progression.advise(odd, Lift(null, listOf(PastLift("p", odd.map { it.copy(completedAt = 1) })))).values.single()
        assertEquals(Progression.Target(12, 12, false), a.target); assertEquals(105.0, a.weights.first(), 0.0)
    }
}
