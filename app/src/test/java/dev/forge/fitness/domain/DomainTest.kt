package dev.forge.fitness.domain

import dev.forge.fitness.ui.common.number
import dev.forge.fitness.data.db.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DomainTest {
    private val monday = LocalDate.of(2027, 1, 4)
    private fun sched(from: String, mask: Int = 127, target: Double? = null) = ActivitySchedule("s$from", "a", from, daysMask = mask, target = target)

    @Test fun recurringSchedules() {
        val weekdays = sched("2027-01-01", Schedules.WEEKDAYS)
        val weekends = sched("2027-01-01", Schedules.WEEKENDS)
        assertTrue(Schedules.isScheduled(weekdays, monday))
        assertFalse(Schedules.isScheduled(weekdays, monday.plusDays(5)))
        assertTrue(Schedules.isScheduled(weekends, monday.plusDays(6)))
        assertTrue(Schedules.isScheduled(sched("2027-01-01", 0b101), monday.plusDays(2)))
        assertFalse(Schedules.isScheduled(sched("2027-01-01", 0b101), monday.plusDays(1)))
        val dates = ActivitySchedule("s", "a", "2027-01-01", ScheduleType.DATES, 0, "2027-01-04, 2027-02-01")
        assertTrue(Schedules.isScheduled(dates, monday))
        assertFalse(Schedules.isScheduled(dates, monday.plusDays(1)))
    }

    @Test fun editingScheduleLeavesPastDaysAlone() {
        val rows = listOf(sched("2027-01-01", 127, 8.0), sched("2027-01-10", 0, 10.0))
        assertEquals(8.0, Schedules.effective(rows, monday)!!.target!!, 0.0)
        assertFalse(Schedules.isScheduled(Schedules.effective(rows, LocalDate.of(2027, 1, 10)), LocalDate.of(2027, 1, 10)))
        assertNull(Schedules.effective(rows, LocalDate.of(2026, 12, 31)))
    }

    @Test fun summaryDistinguishesEveryState() {
        val acts = listOf("done", "skip", "part", "open", "off").mapIndexed { i, id -> Activity(id, id, position = i) }
        val rows = acts.associate { it.id to listOf(ActivitySchedule(it.id, it.id, "2027-01-01", daysMask = if (it.id == "off") 0 else 127)) }
        fun rec(id: String, s: RecordStatus) = id to ActivityRecord(id, id, monday.toString(), 1.0, s, null, 0, "UTC")
        val day = Days.summarize(monday, acts, rows, mapOf(rec("done", RecordStatus.DONE), rec("skip", RecordStatus.SKIPPED), rec("part", RecordStatus.PARTIAL)))
        assertEquals(listOf(ItemState.DONE, ItemState.SKIPPED, ItemState.PARTIAL, ItemState.OPEN, ItemState.UNSCHEDULED), day.items.map { it.state })
        assertEquals(4, day.total)
        assertEquals(.25f, day.fraction!!, 0f)
        assertNull(Days.summarize(monday, emptyList(), emptyMap(), emptyMap()).fraction)
    }

    @Test fun streakTreatsRestAsNeutralAndTodayAsPending() {
        val start = monday
        val today = monday.plusDays(5)
        // done, MISS, done, rest, done, today open
        val days = listOf(true, false, true, null, true, false)
        val f = { d: LocalDate -> days[(d.toEpochDay() - start.toEpochDay()).toInt()] }
        val s = Days.streak(start, today, isComplete = f)
        assertEquals(2 to 2, s.days to s.best); assertEquals(emptySet<LocalDate>(), s.frozen)
    }

    @Test fun streakCrossesDaylightSavingDays() {
        // US clocks change on 2027-03-14; the local calendar still has one of each date.
        val from = LocalDate.of(2027, 3, 10)
        assertEquals(10, Days.streak(from, from.plusDays(9)) { true }.days)
    }

    /** x done, o missed, - nothing scheduled. The last day is today. */
    private fun streak(days: String) = Days.streak(monday, monday.plusDays(days.length - 1L)) { d -> when (days[(d.toEpochDay() - monday.toEpochDay()).toInt()]) { 'x' -> true; 'o' -> false; else -> null } }

    @Test fun aFullWeekEarnsAFreezeForOneMissedDay() {
        assertEquals(Triple(6, 0, 1), streak("xxxxxx").let { Triple(it.days, it.freezes, it.toNext) })
        assertEquals(Triple(7, 1, 7), streak("xxxxxxx").let { Triple(it.days, it.freezes, it.toNext) })
        val used = streak("xxxxxxxox")
        assertEquals("kept, not raised, by the missed day", Triple(8, 0, 6), Triple(used.days, used.freezes, used.toNext))
        assertEquals(setOf(monday.plusDays(7)), used.frozen)
        assertEquals("one freeze covers one day", 1 to 7, streak("xxxxxxxoox").let { it.days to it.best })
        assertEquals("six days earn nothing", 1, streak("xxxxxxox").days)
        assertEquals("rest days neither count nor break the week", 1, streak("xxx-xxxx").freezes)
        assertEquals("today is not over", 1 to 7, streak("xxxxxxxo").let { it.freezes to it.days })
    }

    @Test fun atMostTwoFreezesAreHeld() {
        val s = streak("x".repeat(30)); assertEquals(2 to null, s.freezes to s.toNext)
        val t = streak("x".repeat(30) + "oo" + "x"); assertEquals(Triple(31, 0, 2), Triple(t.days, t.freezes, t.frozen.size))
        assertEquals("a used freeze takes a full new week to replace", 1, streak("x".repeat(30) + "o" + "x".repeat(6)).freezes)
        assertEquals(2, streak("x".repeat(30) + "o" + "x".repeat(7)).freezes)
    }

    @Test fun anActiveInjuryHoldsTheStreak() {
        val hurt = listOf(Injury(area = "KNEE", started = monday.plusDays(8).toString(), healed = monday.plusDays(11).toString()))
        fun run(days: String, injuries: List<Injury>) = Days.streak(monday, monday.plusDays(days.length - 1L), { Body.hurt(injuries, it) }) { d -> days[(d.toEpochDay() - monday.toEpochDay()).toInt()] == 'x' }
        val s = run("xxxxxxxx" + "ooo" + "xx", hurt)
        assertEquals("no freeze used", Triple(10, 1, 0), Triple(s.days, s.freezes, s.frozen.size)); assertEquals(3, s.held.size); assertEquals("the week carries on", 4, s.toNext)
        assertEquals("the day it healed counts again", 1 to 0, run("xxxxxxxx" + "oooo" + "x", hurt).let { it.frozen.size to it.freezes })
        assertEquals("days done while injured still count", 9, run("xxxxxxxx" + "xo", hurt + Injury(area = "HIP", started = monday.plusDays(8).toString())).days)
        assertFalse("no known dates, no hold", Body.hurt(listOf(Injury(area = "KNEE", started = "$monday", healed = "$monday")), monday))
        assertEquals("knee", Body.active(hurt.map { it.copy(healed = null) })); assertNull(Body.active(hurt))
    }

    @Test fun rotatingProgram() {
        val p = Program("p", "PPL", mode = ProgramMode.ROTATING, status = ProgramStatus.ACTIVE, startDate = monday.toString())
        val days = listOf(ProgramDay("0", "p", 0, "push"), ProgramDay("1", "p", 1, "pull"), ProgramDay("2", "p", 2, null))
        fun at(n: Long) = ProgramSchedule.resolve(monday.plusDays(n), p, days, null)
        assertEquals(PlannedWorkout.Workout("push", "p"), at(0))
        assertEquals(PlannedWorkout.Rest, at(2))
        assertEquals(PlannedWorkout.Workout("pull", "p"), at(4))
        assertEquals(PlannedWorkout.None, at(-1))
        assertEquals(PlannedWorkout.None, ProgramSchedule.resolve(monday, p.copy(status = ProgramStatus.PAUSED), days, null))
    }

    @Test fun overrideWinsAndPauseKeepsPlaceInCycle() {
        val p = Program("p", "W", status = ProgramStatus.ACTIVE)
        val days = listOf(ProgramDay("0", "p", 0, "push"))
        assertEquals(PlannedWorkout.Rest, ProgramSchedule.resolve(monday, p, days, ScheduleOverride(monday.toString())))
        assertEquals(PlannedWorkout.Workout("legs", "p"), ProgramSchedule.resolve(monday, p, days, ScheduleOverride(monday.toString(), "legs")))
        val paused = p.copy(mode = ProgramMode.ROTATING, startDate = monday.toString(), pausedOn = monday.plusDays(1).toString())
        val cycle = (0..2).map { ProgramDay("$it", "p", it, "t$it") }
        val back = monday.plusDays(9)
        val resumed = paused.copy(startDate = ProgramSchedule.resumedStart(paused, back))
        assertEquals(1, ProgramSchedule.dayIndex(resumed, cycle, back))
    }

    private fun set(w: Double?, r: Int?, type: SetType = SetType.WORKING, done: Boolean = true, unit: WeightUnit = WeightUnit.LB, sec: Int? = null) =
        LoggedSet(sessionExerciseId = "e", position = 0, type = type, weight = w, reps = r, unit = unit, durationSec = sec, completedAt = if (done) 1 else null)

    @Test fun volumeCountsOnlyRealTonnage() {
        val sets = listOf(set(100.0, 10), set(45.0, 10, SetType.WARMUP), set(100.0, 5, done = false), set(80.0, 5, SetType.DROP))
        assertEquals(1400.0, Lifting.volume(Tracking.WEIGHT_REPS, sets, WeightUnit.LB), 1e-6)
        assertEquals(0.0, Lifting.volume(Tracking.REPS, sets, WeightUnit.LB), 0.0)
        assertEquals(0.0, Lifting.volume(Tracking.WEIGHT_DURATION, sets, WeightUnit.LB), 0.0)
        assertEquals(2204.6226, Lifting.volume(Tracking.WEIGHT_REPS, listOf(set(100.0, 10, unit = WeightUnit.KG)), WeightUnit.LB), 1e-3)
    }

    @Test fun oneRepMaxOnlyWhereItMakesSense() {
        assertEquals(225.0, Lifting.estimatedOneRepMax(225.0, 1)!!, 0.0)
        assertEquals(262.5, Lifting.estimatedOneRepMax(225.0, 5)!!, 1e-9)
        assertNull(Lifting.estimatedOneRepMax(135.0, 11))
        assertNull(Lifting.estimatedOneRepMax(0.0, 5))
        assertNull(Lifting.estimatedOneRepMax(null, 5))
    }

    @Test fun personalRecords() {
        fun perf(id: String, at: Long, t: Tracking, vararg s: LoggedSet) = Lifting.Performance(id, at, t, s.toList())
        val history = listOf(
            perf("b", 2, Tracking.WEIGHT_REPS, set(200.0, 5)),
            perf("a", 1, Tracking.WEIGHT_REPS, set(185.0, 8), set(300.0, 1, SetType.WARMUP), set(400.0, 1, done = false)),
            perf("c", 3, Tracking.WEIGHT_REPS, set(200.0, 5)),
        )
        val best = Lifting.records(history, WeightUnit.LB)
        assertEquals("b", best[Lifting.RecordKind.WEIGHT]!!.sessionId)
        assertEquals(200.0, best[Lifting.RecordKind.WEIGHT]!!.value, 0.0)
        assertEquals("a", best[Lifting.RecordKind.ESTIMATED_1RM]!!.sessionId)
        val timed = Lifting.records(listOf(perf("t", 1, Tracking.DURATION, set(null, null, sec = 60))), WeightUnit.LB)
        assertEquals(setOf(Lifting.RecordKind.DURATION), timed.keys)
    }

    @Test fun typedNumbersAreReadAsMeant() {
        fun n(t: String) = t.number()
        assertEquals(8000.0, n("8,000")!!, 0.0); assertEquals(1234567.5, n("1,234,567.5")!!, 0.0); assertEquals(7.5, n("7,5")!!, 0.0); assertEquals(0.125, n("0,125")!!, 0.0)
        assertEquals(150.0, n(" 150 ")!!, 0.0); assertNull(n("")); assertNull(n("8 000 steps")); assertNull(n("-5"))
    }
}
