package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CareTest {
    private val today = LocalDate.of(2027, 3, 31)
    private fun day(ago: Long) = today.minusDays(ago)
    private val pushups = Activity(id = "p", name = "Push-ups"); private val water = Activity(id = "w", name = "Water", widgetLabel = "W")
    private fun days(vararg done: Set<String>): List<DaySummary> = done.mapIndexed { i, ids -> DaySummary(day(done.size - 1L - i), listOf(pushups, water).map { DayItem(it, if (it.id in ids) ItemState.DONE else ItemState.OPEN, true, 0.0, null) }) }
    private val all = setOf("p", "w"); private val none = emptySet<String>()

    @Test fun timeOffAndMinimumDaysHoldTheStreak() {
        val week = days(all, all, none, setOf("p"), all, none)
        assertEquals("two missed days end it", 1, Days.streak(week, today, Holds()).days)
        val holds = Holds(pauses = listOf(Pause(kind = PauseKind.SICK, started = day(3).toString(), ended = day(2).toString())), minimums = listOf(MinimumDay(day(2).toString(), "p")))
        val s = Days.streak(week, today, holds)
        assertEquals(3, s.days); assertEquals(setOf(day(3)), s.held); assertEquals(setOf(day(2)), s.kept)
        assertEquals("the chosen one must be done", 1, Days.streak(week, today, holds.copy(minimums = listOf(MinimumDay(day(2).toString(), "w")))).days)
        assertEquals("open time off covers every day since", 3, Days.streak(week, today, Holds(pauses = listOf(Pause(kind = PauseKind.VACATION, started = day(4).toString())))).days)
    }

    @Test fun milestonesKeepTheFirstDay() {
        val s = Days.streak(days(*Array(31) { all }), today, Holds())
        assertEquals(mapOf(7 to day(24), 30 to day(1)), s.reached)
    }

    private fun set(reps: Int? = null, weight: Double? = null, hurt: Boolean = false, sec: Int? = null, type: SetType = SetType.WORKING) = LoggedSet(sessionExerciseId = "", position = 0, reps = reps, weight = weight, hurt = hurt, durationSec = sec, type = type, completedAt = 1)
    private fun done(date: LocalDate, template: String? = null, exercise: String = "bench", main: String = "Chest", also: String = "Triceps,Shoulders", vararg sets: LoggedSet) =
        SessionDetail(WorkoutSession(templateId = template, name = "", date = date.toString(), zoneId = "", startedAt = date.toEpochDay(), status = SessionStatus.COMPLETED), listOf(SessionExerciseDetail(SessionExercise(sessionId = "", exerciseId = exercise, position = 0, name = exercise, primaryMuscle = main, secondaryMuscles = also), sets.toList())))

    @Test fun recoveryMovesOnOnlyAfterPainFreeWorkouts() {
        val steps = listOf(RecoveryStage(planId = "", position = 0, templateId = "a", sessions = 2), RecoveryStage(planId = "", position = 1, templateId = "b", sessions = 1))
        fun at(vararg h: SessionDetail) = Recovery.progress(steps, day(10).toString(), h.toList())
        assertEquals(RecoveryProgress(0, 0, false), at(done(day(20), "a", sets = arrayOf(set(5)))))
        assertEquals(RecoveryProgress(0, 1, false), at(done(day(9), "a", sets = arrayOf(set(5))), done(day(8), "a", sets = arrayOf(set(5, hurt = true))), done(day(7), "b", sets = arrayOf(set(5)))))
        assertEquals(RecoveryProgress(1, 0, false), at(done(day(9), "a", sets = arrayOf(set(5))), done(day(8), "a", sets = arrayOf(set(5)))))
        assertEquals(RecoveryProgress(2, 0, true), at(done(day(9), "a", sets = arrayOf(set(5))), done(day(8), "a", sets = arrayOf(set(5))), done(day(7), "b", sets = arrayOf(set(5)))))
    }

    @Test fun recoveryCountsOneWorkoutADayAndFollowsActiveInjuriesOnly() {
        val step = RecoveryStep(RecoveryStage(planId = "r", position = 0, templateId = "a", sessions = 2), WorkoutTemplate(id = "a", name = "Light"))
        val plan = RecoveryDetail(RecoveryPlan("r", "Knee", "KNEE"), listOf(step)); val twice = listOf(done(day(1), "a", sets = arrayOf(set(5))), done(day(1), "a", sets = arrayOf(set(5))))
        val hurt = Injury(area = "KNEE", started = day(3).toString(), planId = "r")
        val now = Recovery.active(listOf(hurt, hurt.copy(id = "old", healed = day(2).toString()), hurt.copy(id = "gone", planId = "deleted")), listOf(plan), twice).single()
        assertEquals(hurt, now.injury); assertEquals(RecoveryProgress(0, 1, false), now.progress); assertEquals(step, now.step)
        assertNull("no step is left", Recovery.active(listOf(hurt), listOf(plan), twice + done(day(0), "a", sets = arrayOf(set(5)))).single().step)
    }

    @Test fun theSecondTestIsComparedWithTheFirst() {
        fun test(v: Double, unit: String = "reps") = SeasonTest("p", "", TestPoint.START, v, unit, "")
        fun season(day: Int, a: SeasonTest?, b: SeasonTest?) = SeasonSummary(pushups, Season(day(0), day, 90), 0, 0, 0, a, b)
        assertEquals("15 reps more than at the start, up 50%", season(90, test(30.0), test(45.0)).change)
        assertEquals("5 sec less than at the start", season(90, test(60.0, "sec"), test(55.0, "sec")).change)
        assertEquals("The same as at the start", season(90, test(30.0), test(30.0)).change)
        assertNull(season(90, test(30.0), test(45.0, "sec")).change); assertNull(season(90, test(30.0), null).change)
        assertEquals(listOf(false, true, true), listOf(83, 84, 95).map { season(it, null, null).canRetest })
    }

    @Test fun goalsGoUpAndBodyWeightCanGoDown() {
        val g = Goal(kind = GoalKind.WEIGHT, exerciseId = "bench", target = 225.0, unit = WeightUnit.LB, due = today.plusDays(30).toString(), created = today.toString(), start = 185.0)
        val best = Goals.best(g, listOf(done(day(3), sets = arrayOf(set(5, 205.0), set(1, 300.0, type = SetType.WARMUP), set(0, 400.0)))))
        assertEquals(205.0, best!!, 0.0)
        Goals.progress(g, best, today).let { assertEquals(.5f, it.fraction, .01f); assertFalse(it.reached); assertEquals(30, it.daysLeft) }
        assertTrue(Goals.progress(g, 225.0, today).reached); assertNull(Goals.best(g.copy(exerciseId = "row"), listOf(done(day(3), sets = arrayOf(set(5, 205.0))))))
        val lose = Goal(kind = GoalKind.BODY_WEIGHT, target = 180.0, unit = WeightUnit.LB, due = g.due, created = g.created, start = 200.0)
        assertEquals(.25f, Goals.progress(lose, 195.0, today).fraction, .01f); assertTrue(Goals.progress(lose, 179.0, today).reached); assertFalse(Goals.progress(lose, 210.0, today).reached)
        assertEquals("no record yet", 0f, Goals.progress(g, null, today).fraction, 0f)
    }

    @Test fun weeklySetsCountOtherMusclesAsHalf() {
        val w = Muscles.week(listOf(done(day(1), sets = arrayOf(set(5), set(5), set(5, type = SetType.WARMUP))), done(day(10), main = "Back", also = "", sets = arrayOf(set(5)))), today)
        assertEquals(listOf("Chest" to 2.0, "Shoulders" to 1.0, "Triceps" to 1.0), w.filter { it.sets > 0 }.sortedBy { it.muscle }.map { it.muscle to it.sets })
        assertEquals(day(10), w.single { it.muscle == "Back" }.last); assertEquals("trained once, but not this week", "Back", w.last().muscle)
    }

    @Test fun seasonsAreSummedUp() {
        fun row(from: LocalDate) = ActivitySchedule(activityId = "p", effectiveFrom = from.toString(), seasonStart = from.toString(), seasonDays = 5)
        fun rec(d: LocalDate) = ActivityRecord(activityId = "p", date = d.toString(), updatedAt = 0, zoneId = "")
        val test = SeasonTest("p", day(20).toString(), TestPoint.START, 12.0, "reps", day(20).toString())
        val s = Seasons.of(pushups, listOf(row(day(20)), row(day(2))), listOf(20L, 19, 17, 2, 1).map { rec(day(it)) }, listOf(test), today)
        assertEquals(listOf(2 to 2, 3 to 5), s.map { it.done to it.scheduled }); assertEquals(2, s[1].bestRun); assertEquals(60, s[1].percent)
        assertTrue(s[1].season.finished); assertFalse(s[0].season.finished); assertEquals(12.0, s[1].start!!.value, 0.0); assertNull(s[1].end)
    }

    @Test fun aSeasonThatWasTurnedOffEndsThere() {
        val on = ActivitySchedule(activityId = "p", effectiveFrom = day(6).toString(), seasonStart = day(6).toString(), seasonDays = 90); val off = ActivitySchedule(activityId = "p", effectiveFrom = day(2).toString())
        val s = Seasons.of(pushups, listOf(on, off), emptyList(), emptyList(), today).single()
        assertTrue(s.stopped); assertTrue(s.season.finished); assertEquals(4, s.season.length); assertFalse(Seasons.of(pushups, listOf(on), emptyList(), emptyList(), today).single().stopped)
        val done = on.copy(effectiveFrom = day(20).toString(), seasonStart = day(20).toString(), seasonDays = 5); assertFalse("turned off after it was over", Seasons.of(pushups, listOf(done, off), emptyList(), emptyList(), today).single().stopped)
    }

    @Test fun shorteningKeepsVolumeWorkAsVolumeWork() {
        fun left(b: BlockPlan) = Finder.shorten(listOf(b), 5, 90).single().exercises[0].sets.size
        assertEquals(Progression.MANY + 1, left(block("squat", 10))); assertTrue(left(block("curl", 6)) < 6)
        assertTrue("no weight to work out", left(block("push-up", 10).let { b -> b.copy(exercises = b.exercises.map { it.copy(exercise = it.exercise.copy(tracking = Tracking.REPS)) }) }) < 8)
    }

    @Test fun workoutsAreGrouped() {
        fun t(name: String, category: String) = WorkoutTemplate(id = name, name = name, category = category)
        val all = listOf(t("a", "Strength"), t("b", "Daily"), t("c", "strength "), t("d", "Recovery"), t("e", "daily"), t("f", ""), t("g", "Strength"))
        fun shape(l: List<WorkoutGroup>) = l.map { g -> g.title to g.templates.joinToString("") { it.name } }
        assertEquals(listOf("Dailies" to "be", "Strength" to "acg", "Other" to "f", "Recovery" to "d"), shape(Groups.of(all)))
        assertEquals(listOf("In Plan" to "ae", "Dailies" to "b", "More strength" to "cg", "Other" to "f", "Recovery" to "d"), shape(Groups.of(all, "Plan", setOf("a", "e"))))
        assertEquals(emptyList<WorkoutGroup>(), Groups.of(emptyList(), "Plan", setOf("a")))
    }

    @Test fun theNextLevelIsOfferedAfterSevenFullDays() {
        fun daily(ago: Long, full: Boolean = true) = WorkoutSession(name = "", date = day(ago).toString(), zoneId = "", startedAt = 0, full = full, level = Level.BEGINNER)
        val week = (0L..6).map { daily(it) }
        assertEquals(Level.INTERMEDIATE, LevelUp.next(Level.BEGINNER, week, null, today)); assertNull(LevelUp.next(Level.BEGINNER, week.drop(1), null, today))
        assertNull(LevelUp.next(Level.BEGINNER, week + daily(3, full = false), null, today)); assertNull("at the old level", LevelUp.next(Level.INTERMEDIATE, week, null, today))
        assertNull(LevelUp.next(Level.BEGINNER, week, day(5), today)); assertEquals(Level.INTERMEDIATE, LevelUp.next(Level.BEGINNER, week, day(14), today))
        assertNull(LevelUp.next(Level.ADVANCED, week.map { it.copy(level = Level.ADVANCED) }, null, today))
    }

    private fun block(name: String, sets: Int, rest: Int = 90) = TemplateBlock(templateId = "", position = 0, restSec = rest).let { b -> TemplateExercise(blockId = b.id, exerciseId = "", position = 0).let { x ->
        BlockPlan(b, listOf(ExercisePlan(x, Exercise(name = name, nameKey = name, primaryMuscle = ""), List(sets) { PlannedSet(templateExerciseId = x.id, position = it, repMin = 10) }))) } }

    @Test fun shorteningKeepsTheFirstExercisesLongest() {
        val blocks = listOf(block("a", 5), block("b", 4), block("c", 3), block("d", 3), block("e", 3))
        fun shape(m: Int) = Finder.shorten(blocks, m, 90).map { it.exercises[0].exercise.name to it.exercises[0].sets.size }
        assertEquals("already short enough", blocks, Finder.shorten(blocks, 60, 90))
        for (m in listOf(30, 20, 15)) { val s = Finder.shorten(blocks, m, 90); assertTrue("$m: ${Finder.minutes(s, 90)}", Finder.minutes(s, 90) <= m); assertEquals("a", s[0].exercises[0].exercise.name) }
        assertTrue(shape(30).size == 5); assertTrue(shape(15).size < 5)
        val circuit = block("x", 1, 60).let { BlockPlan(it.block.copy(type = BlockType.CIRCUIT, rounds = 20), it.exercises) }
        assertTrue(Finder.shorten(listOf(circuit), 15, 90).single().block.rounds!! < 20)
        val capped = BlockPlan(circuit.block.copy(timeCapSec = 3600), circuit.exercises); assertEquals("a fixed time cannot be cut", listOf(capped), Finder.shorten(listOf(capped), 15, 90))
    }

    @Test fun theEveningReminderOnlySpeaksWhenItMatters() {
        val d = days(setOf("p")).single()
        assertEquals("1 thing left today" to "W", Evening.text(d, held = false, kept = false)); assertNull(Evening.text(d, held = true, kept = false)); assertNull(Evening.text(d, held = false, kept = true)); assertNull(Evening.text(days(all).single(), false, false))
    }
}
