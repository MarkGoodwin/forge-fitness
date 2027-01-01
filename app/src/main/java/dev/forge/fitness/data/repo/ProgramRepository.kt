package dev.forge.fitness.data.repo

import androidx.room.withTransaction
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate

/** What a move did: how many workouts moved, or that it traded places with the next day. */
data class Moved(val count: Int, val swapped: Boolean)

data class PlannedDay(val date: LocalDate, val plan: PlannedWorkout, val template: WorkoutTemplate?)

class ProgramRepository(
    private val db: ForgeDatabase,
    private val today: () -> LocalDate = LocalDate::now,
    private val onChanged: suspend () -> Unit = {},
) {
    private val dao = db.programs()
    val programs: Flow<List<Program>> = dao.observePrograms()
    val days: Flow<List<ProgramDay>> = dao.observeDays()
    /** Active or paused: the program the user is on. */
    val current: Flow<Program?> = dao.observePrograms().map { all -> all.firstOrNull { it.status != ProgramStatus.INACTIVE } }

    fun observePlan(from: LocalDate, days: Int): Flow<List<PlannedDay>> =
        combine(dao.observePrograms(), dao.observeDays(), dao.observeOverrides(), db.library().observeTemplates()) { programs, allDays, overrides, templates ->
            val active = programs.firstOrNull { it.status == ProgramStatus.ACTIVE }
            val programDays = allDays.filter { it.programId == active?.id }
            val byDate = overrides.associateBy { it.date }
            val byId = templates.associateBy { it.id }
            (0 until days).map { from.plusDays(it.toLong()) }.map { date ->
                val plan = ProgramSchedule.resolve(date, active, programDays, byDate[date.toString()])
                PlannedDay(date, plan, (plan as? PlannedWorkout.Workout)?.let { byId[it.templateId] })
            }
        }

    suspend fun program(id: String) = dao.program(id)
    suspend fun days(id: String) = dao.days(id)

    suspend fun save(program: Program, days: List<ProgramDay>) = write {
        dao.upsertProgram(program)
        dao.clearDays(program.id)
        dao.insertDays(days.map { it.copy(programId = program.id) })
    }

    suspend fun activate(id: String, start: LocalDate = today()) = write {
        val p = dao.program(id) ?: return@write
        dao.deactivateOthers(id)
        // Changes made to the old plan's days mean nothing in the new one.
        dao.clearOverridesFrom(today().toString())
        dao.upsertProgram(p.copy(status = ProgramStatus.ACTIVE, startDate = start.toString(), pausedOn = null))
    }

    suspend fun pause(id: String) = write {
        dao.program(id)?.let { dao.upsertProgram(it.copy(status = ProgramStatus.PAUSED, pausedOn = today().toString())) }
    }

    suspend fun resume(id: String) = write {
        val p = dao.program(id) ?: return@write
        dao.deactivateOthers(id)
        dao.upsertProgram(p.copy(status = ProgramStatus.ACTIVE, startDate = ProgramSchedule.resumedStart(p, today()), pausedOn = null))
    }

    suspend fun stop(id: String) = write { dao.clearOverridesFrom(today().toString()); dao.program(id)?.let { dao.upsertProgram(it.copy(status = ProgramStatus.INACTIVE, pausedOn = null)) } }
    suspend fun delete(id: String) = write { dao.deleteProgram(id) }

    suspend fun setWorkout(date: LocalDate, templateId: String) = write { dao.upsertOverride(ScheduleOverride(date.toString(), templateId)) }
    suspend fun setRest(date: LocalDate) = write { dao.upsertOverride(ScheduleOverride(date.toString())) }
    suspend fun clearOverride(date: LocalDate) = write { dao.clearOverride(date.toString()) }

    /**
     * Moves a day's workout to the next day. Workouts already there move back one day too, until the first free day takes the last one.
     * With no free day in the next week, the two days trade workouts instead. Nothing is dropped either way.
     */
    suspend fun moveToNextDay(from: LocalDate): Moved {
        var moved = Moved(0, false)
        write {
            val active = dao.active(); val days = active?.let { dao.days(it.id) }.orEmpty(); val changed = dao.overridesFrom(from.toString()).associateBy { it.date }
            fun workout(d: LocalDate) = (ProgramSchedule.resolve(d, active, days, changed[d.toString()]) as? PlannedWorkout.Workout)?.templateId
            val first = workout(from) ?: return@write
            val line = generateSequence(from) { it.plusDays(1) }.take(8).takeWhile { workout(it) != null }.toList()
            if (line.size > 7) {
                dao.upsertOverride(ScheduleOverride(from.toString(), workout(line[1]), line[1].toString()))
                dao.upsertOverride(ScheduleOverride(line[1].toString(), first, from.toString()))
                moved = Moved(1, true)
            } else {
                dao.upsertOverride(ScheduleOverride(from.toString()))
                line.forEach { dao.upsertOverride(ScheduleOverride(it.plusDays(1).toString(), workout(it), it.toString())) }
                moved = Moved(line.size, false)
            }
        }
        return moved
    }

    /** Moves a workout to any other day. If that day has a workout of its own, the two trade places. */
    suspend fun move(templateId: String, from: LocalDate, to: LocalDate) = write {
        val active = dao.active(); val other = ProgramSchedule.resolve(to, active, active?.let { dao.days(it.id) }.orEmpty(), dao.overridesFrom(minOf(from, to).toString()).find { it.date == to.toString() }) as? PlannedWorkout.Workout
        dao.upsertOverride(ScheduleOverride(from.toString(), other?.templateId, to.toString().takeIf { other != null }))
        dao.upsertOverride(ScheduleOverride(to.toString(), templateId, from.toString()))
    }

    /** The one-day changes from [from] on, for undo. */
    suspend fun changes(from: LocalDate): List<ScheduleOverride> = dao.overridesFrom(from.toString())
    suspend fun putBack(from: LocalDate, rows: List<ScheduleOverride>) = write { dao.clearOverridesFrom(from.toString()); rows.forEach { dao.upsertOverride(it) } }

    private suspend fun write(block: suspend () -> Unit) { db.withTransaction { block() }; onChanged() }
}
