package dev.forge.fitness.data.repo

import androidx.room.withTransaction
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.ProgramSchedule
import dev.forge.fitness.domain.Season
import dev.forge.fitness.domain.Schedules
import kotlinx.coroutines.flow.*
import java.time.LocalDate

/** A preset with the program and dailies it names, as they are now. [on] means all of it is running. */
data class PresetDetail(val preset: Preset, val program: Program?, val dailies: List<Activity>, val on: Boolean)

/** What is switched on today, whether or not a preset did it. */
data class Running(val program: Program?, val dailies: List<Activity>)

class PresetRepository(private val db: ForgeDatabase, private val programs: ProgramRepository, private val activities: ActivityRepository) {
    private val dao = db.presets()

    /** Dailies are the activities with their own workout. One whose season is over does not count as running. */
    val running: Flow<Running> = combine(programs.current, activities.activities, db.activities().observeSchedules()) { program, all, schedules ->
        val rows = schedules.groupBy { it.activityId }; val today = activities.today()
        Running(program?.takeIf { !ProgramSchedule.finished(it, today) }, all.filter { it.workouts.isNotEmpty() && !it.archived && season(rows[it.id].orEmpty(), today)?.finished != true })
    }

    val presets: Flow<List<PresetDetail>> = combine(dao.observeAll(), programs.programs, activities.activities, running) { presets, allPrograms, allActivities, now ->
        val byId = allActivities.associateBy { it.id }; val on = now.dailies.map { it.id }.toSet()
        presets.map { p ->
            val dailies = p.activities.mapNotNull { byId[it] }
            val program = allPrograms.firstOrNull { it.id == p.programId }
            val programOn = program == null || program.id == now.program?.id && now.program.status == ProgramStatus.ACTIVE
            PresetDetail(p, program, dailies, programOn && (program != null || dailies.isNotEmpty()) && dailies.all { it.id in on })
        }
    }

    private fun season(rows: List<ActivitySchedule>, date: LocalDate): Season? = Schedules.season(Schedules.effective(rows, date), date)

    suspend fun save(preset: Preset) = dao.upsert(preset.copy(name = preset.name.trim()))
    suspend fun delete(id: String) = dao.delete(id)

    /** Starts the program unless it is already running, and turns the dailies on. All or nothing. */
    suspend fun switchOn(id: String, stopOthers: Boolean) = db.withTransaction {
        val p = dao.byId(id) ?: return@withTransaction
        p.programId?.let { programs.program(it) }?.let { if (it.status == ProgramStatus.PAUSED) programs.resume(it.id) else if (it.status != ProgramStatus.ACTIVE || ProgramSchedule.finished(it, activities.today())) programs.activate(it.id) }
        activities.switchOn(p.activities, stopOthers)
    }

    companion object { const val MAX_DAILIES = 3 }
}
