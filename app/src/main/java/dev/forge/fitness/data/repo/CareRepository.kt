package dev.forge.fitness.data.repo

import androidx.room.withTransaction
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.*
import kotlinx.coroutines.flow.*
import java.time.Clock
import java.time.LocalDate

/** Time off, minimum days, goals, season tests and recovery plans. */
class CareRepository(private val db: ForgeDatabase, private val clock: () -> Clock = { Clock.systemDefaultZone() }, private val onChanged: suspend () -> Unit = {}) {
    private val dao = db.care()
    private fun today(): LocalDate = LocalDate.now(clock())

    // ---------- Time off ----------
    val pauses: Flow<List<Pause>> = dao.observePauses()
    /** Starts time off on [from], which can be a day that has passed. Time off that is already running is changed instead of doubled. */
    suspend fun pause(kind: PauseKind, from: LocalDate = today()) = write {
        val open = dao.openPauses().firstOrNull()
        dao.upsertPause(open?.copy(kind = kind, started = minOf(open.started, from.toString())) ?: Pause(kind = kind, started = from.toString()))
    }
    /** Today is a normal day again. Time off that started today leaves no trace. */
    suspend fun endPause() = write { dao.openPauses().forEach { if (it.started >= today().toString()) dao.deletePause(it.id) else dao.upsertPause(it.copy(ended = today().toString())) } }

    // ---------- Minimum days ----------
    val minimumDays: Flow<List<MinimumDay>> = dao.observeMinimumDays()
    suspend fun setMinimum(date: LocalDate, activityId: String?) = write { if (activityId == null) dao.deleteMinimumDay(date.toString()) else dao.upsertMinimumDay(MinimumDay(date.toString(), activityId)) }

    val holds: Flow<Holds> = combine(db.misc().observeInjuries(), dao.observePauses(), dao.observeMinimumDays(), ::Holds)

    // ---------- Goals ----------
    val goals: Flow<List<Goal>> = dao.observeGoals()
    suspend fun saveGoal(goal: Goal) = dao.upsertGoal(goal)
    suspend fun deleteGoal(id: String) = dao.deleteGoal(id)

    // ---------- Season tests ----------
    val tests: Flow<List<SeasonTest>> = dao.observeTests()
    suspend fun saveTest(test: SeasonTest) = dao.upsertTest(test)
    suspend fun deleteTest(t: SeasonTest) = dao.deleteTest(t.activityId, t.seasonStart, t.point)

    /** Every season of every activity up to [today], newest first. */
    fun seasons(today: LocalDate): Flow<List<SeasonSummary>> = db.activities().let { a -> combine(a.observeAll(), a.observeSchedules(), a.observeRecords("", today.toString()), tests) { all, rows, records, tests ->
        val byActivity = rows.groupBy { it.activityId }; val done = records.groupBy { it.activityId }
        all.flatMap { Seasons.of(it, byActivity[it.id].orEmpty(), done[it.id].orEmpty(), tests, today) }.sortedByDescending { it.season.start }
    } }

    // ---------- Recovery plans ----------
    val recovery: Flow<List<RecoveryDetail>> = combine(dao.observePlans(), dao.observeStages(), db.library().observeTemplates()) { plans, stages, templates ->
        val byId = templates.associateBy { it.id }; val byPlan = stages.groupBy { it.planId }
        plans.map { p -> RecoveryDetail(p, byPlan[p.id].orEmpty().mapNotNull { s -> byId[s.templateId]?.let { RecoveryStep(s, it) } }) }
    }
    suspend fun savePlan(plan: RecoveryPlan, stages: List<RecoveryStage>) = db.withTransaction {
        dao.upsertPlan(plan.copy(name = plan.name.trim())); dao.clearStages(plan.id)
        dao.insertStages(stages.mapIndexed { i, s -> s.copy(planId = plan.id, position = i) })
    }
    suspend fun deletePlan(id: String) = dao.deletePlan(id)

    private suspend fun write(block: suspend () -> Unit) { db.withTransaction { block() }; onChanged() }
}
