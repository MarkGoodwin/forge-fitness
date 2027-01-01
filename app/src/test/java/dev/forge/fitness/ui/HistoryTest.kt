package dev.forge.fitness.ui

import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.domain.Lifting
import dev.forge.fitness.ui.history.*
import dev.forge.fitness.ui.progress.byExercise
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HistoryTest {
    private fun session(id: String, date: String, name: String, program: String, exercise: String, muscle: String, weight: Double, done: Boolean = true): SessionDetail {
        val s = WorkoutSession(id = id, name = name, programName = program, date = date, zoneId = "UTC", startedAt = LocalDate.parse(date).toEpochDay() * 86_400_000, status = SessionStatus.COMPLETED)
        val e = SessionExercise(id = "e$id", sessionId = id, exerciseId = exercise, position = 0, name = exercise, primaryMuscle = muscle, secondaryMuscles = "Core,Glutes")
        return SessionDetail(s, listOf(SessionExerciseDetail(e, listOf(LoggedSet(sessionExerciseId = e.id, position = 0, weight = weight, reps = 12, completedAt = if (done) 1 else null)))))
    }
    private val all = listOf(
        session("3", "2026-12-20", "Lower", "Split", "Squat", "Quads", 200.0), session("2", "2026-12-10", "Lower", "Split", "Squat", "Quads", 185.0),
        session("1", "2026-12-01", "Upper", "", "Bench", "Chest", 150.0), session("0", "2026-11-30", "Upper", "", "Row", "Back", 90.0, done = false))
    private fun ids(f: HistoryFilter) = all.filter(f::matches).map { it.session.id }

    @Test fun filtersCombine() {
        assertEquals(4, ids(HistoryFilter()).size)
        assertEquals(listOf("3", "2"), ids(HistoryFilter(query = " squat ")))
        assertEquals(listOf("2"), ids(HistoryFilter(workout = "Lower", to = LocalDate.of(2026, 12, 10))))
        assertEquals(listOf("3"), ids(HistoryFilter(program = "Split", from = LocalDate.of(2026, 12, 11))))
        assertEquals(listOf("1"), ids(HistoryFilter(exercise = "Bench")))
        assertEquals("secondary muscles count", listOf("3", "2", "1"), ids(HistoryFilter(muscle = "Core")))
        assertEquals("an exercise with no finished set is not a match", emptyList<String>(), ids(HistoryFilter(exercise = "Row")))
    }
    @Test fun firstResultIsNotARecord() {
        val r = recordsBySession(all, WeightUnit.LB)
        assertEquals(setOf("3"), r.keys)
        assertEquals(Lifting.RecordKind.WEIGHT to 200.0, r["3"]!!.single().second.let { it.kind to it.value })
    }
    @Test fun renamedExerciseKeepsOneHistory() {
        val renamed = all[0].copy(exercises = all[0].exercises.map { it.copy(row = it.row.copy(name = "Back squat")) })
        val h = (listOf(renamed) + all.drop(1)).byExercise().single { it.key == "Squat" }
        assertEquals("Back squat", h.name); assertEquals(2, h.performances.size)
    }
}
