package dev.forge.fitness.data.repo

import androidx.room.withTransaction
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.*
import kotlinx.coroutines.flow.*
import java.time.Clock
import java.time.LocalDate

/** The only path that changes activity data. The app and the widgets both use it. */
class ActivityRepository(
    private val db: ForgeDatabase,
    /** Read on every call, so a zone change takes effect immediately. */
    private val clock: () -> Clock = { Clock.systemDefaultZone() },
    private val onChanged: suspend () -> Unit = {},
) {
    private val dao = db.activities()

    fun today(): LocalDate = LocalDate.now(clock())
    val activities: Flow<List<Activity>> = dao.observeAll()

    fun observeDay(date: LocalDate): Flow<DaySummary> = observeRange(date, date).map { it.single() }

    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<DaySummary>> =
        combine(dao.observeAll(), dao.observeSchedules(), dao.observeRecords(from.toString(), to.toString())) { acts, rows, recs ->
            val schedules = rows.groupBy { it.activityId }
            val byDate = recs.groupBy { it.date }
            generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.map { day ->
                Days.summarize(day, acts, schedules, byDate[day.toString()].orEmpty().associateBy { it.activityId })
            }.toList()
        }

    fun observeEarliest(): Flow<LocalDate?> =
        dao.observeSchedules().map { rows -> rows.minOfOrNull { it.effectiveFrom }?.let(LocalDate::parse) }

    /** Done becomes not done, anything else becomes done. */
    suspend fun toggle(activityId: String, date: LocalDate) = write {
        val activity = dao.byId(activityId) ?: return@write
        if (dao.record(activityId, date.toString())?.status == RecordStatus.DONE) dao.deleteRecord(activityId, date.toString())
        else {
            val target = target(activityId, date)
            save(activity, date, if (activity.tracking == ActivityTracking.BOOLEAN) 1.0 else target ?: activity.increment, RecordStatus.DONE, target)
        }
    }

    suspend fun add(activityId: String, date: LocalDate, delta: Double) = write {
        val activity = dao.byId(activityId) ?: return@write
        val current = dao.record(activityId, date.toString())?.value ?: 0.0
        putAmount(activity, date, current + delta)
    }

    suspend fun setAmount(activityId: String, date: LocalDate, amount: Double) = write {
        dao.byId(activityId)?.let { putAmount(it, date, amount) }
    }

    suspend fun setSkipped(activityId: String, date: LocalDate, skipped: Boolean) = write {
        val activity = dao.byId(activityId) ?: return@write
        if (skipped) save(activity, date, 0.0, RecordStatus.SKIPPED, target(activityId, date))
        else if (dao.record(activityId, date.toString())?.status == RecordStatus.SKIPPED) dao.deleteRecord(activityId, date.toString())
    }

    /** Safe to call twice: one record per activity and date. */
    suspend fun completeFromWorkout(activityId: String, date: LocalDate, sessionId: String) = write {
        val activity = dao.byId(activityId) ?: return@write
        if (dao.record(activityId, date.toString())?.status == RecordStatus.DONE) return@write
        val target = target(activityId, date)
        save(activity, date, if (activity.tracking == ActivityTracking.BOOLEAN) 1.0 else target ?: activity.increment, RecordStatus.DONE, target, sessionId)
    }

    /**
     * Schedule changes start today, or at creation. Earlier days keep the schedule they had.
     * A season that is already running keeps its start. Otherwise it starts on [seasonStart], or today.
     */
    suspend fun save(activity: Activity, type: ScheduleType, daysMask: Int, dates: String, target: Double?, seasonDays: Int? = null, seasonStart: String? = null) = write {
        val existing = dao.byId(activity.id)
        dao.upsert(if (existing == null) activity.copy(position = dao.nextPosition()) else activity)
        // An archived activity stays off the checklist. The new schedule is used when it is restored.
        if (existing?.archived == true && activity.archived) return@write putSchedule(activity.id, asleep(ActivitySchedule(activityId = activity.id, effectiveFrom = "", type = type, daysMask = daysMask, dates = dates, target = target, seasonDays = seasonDays)))
        val now = Schedules.effective(dao.schedules(activity.id), today())
        if (now == null || now.type != type || now.daysMask != daysMask || now.dates != dates || now.target != target || now.seasonDays != seasonDays) {
            val start = seasonDays?.let { now?.seasonStart?.takeIf { now.seasonDays == seasonDays } ?: seasonStart ?: today().toString() }
            putSchedule(activity.id, type, daysMask, dates, target, start, seasonDays)
            // Today's unfinished progress is judged against the new target.
            dao.record(activity.id, today().toString())?.takeIf { it.status != RecordStatus.SKIPPED && activity.tracking != ActivityTracking.BOOLEAN }
                ?.let { putAmount(activity, today(), it.value) }
        }
    }

    /** Starts the season again from today. Earlier days and the earlier season stay as they were. */
    suspend fun startSeason(activityId: String) = write {
        val now = Schedules.effective(dao.schedules(activityId), today())?.takeIf { it.seasonDays != null } ?: return@write
        putSchedule(activityId, now.type, now.daysMask, now.dates, now.target, today().toString(), now.seasonDays)
    }

    suspend fun firstDay(activityId: String): String? = dao.schedules(activityId).minOfOrNull { it.effectiveFrom }
    /** The schedule an activity has, or the one it gets back when it is restored. */
    suspend fun scheduleFor(activityId: String): ActivitySchedule? = Schedules.effective(dao.schedules(activityId), today())?.let { if (stopped(it) || it.daysMask == 0 && it.dates.isBlank()) awake(activityId) else it }

    /** While archived, a row has the type that schedules nothing, and keeps its weekdays, dates and season for [restore]. */
    private fun stopped(s: ActivitySchedule) = if (s.type == ScheduleType.DATES) s.dates.isBlank() else s.daysMask == 0 && s.dates.isNotBlank()
    private fun asleep(s: ActivitySchedule) = if (s.type == ScheduleType.DAYS) s.copy(type = ScheduleType.DATES, dates = "") else s.copy(type = ScheduleType.DAYS, daysMask = 0)
    private suspend fun awake(id: String): ActivitySchedule? = dao.schedules(id).lastOrNull { it.daysMask != 0 || it.dates.isNotBlank() }
        ?.let { if (stopped(it)) it.copy(type = if (it.type == ScheduleType.DATES) ScheduleType.DAYS else ScheduleType.DATES) else it }

    suspend fun record(activityId: String, date: LocalDate): ActivityRecord? = dao.record(activityId, date.toString())

    /** Undo: puts a day's record back exactly as it was. Null means there was none. */
    suspend fun putBack(activityId: String, date: LocalDate, record: ActivityRecord?) = write {
        if (dao.byId(activityId) == null) return@write
        dao.deleteRecord(activityId, date.toString())
        record?.let { r -> dao.upsertRecord(if (r.sessionId != null && db.sessions().session(r.sessionId) == null) r.copy(sessionId = null) else r) }
    }
    suspend fun byId(activityId: String): Activity? = dao.byId(activityId)

    /** Stops scheduling from today. Past days and their records stay as they were. */
    suspend fun archive(activityId: String) = write {
        val activity = dao.byId(activityId) ?: return@write
        val now = Schedules.effective(dao.schedules(activityId), today())
        if (activity.archived) return@write
        dao.upsert(activity.copy(archived = true))
        if (now != null) putSchedule(activityId, asleep(now))
    }

    /** Adds an activity that stays off the checklist until it is restored or a preset switches it on. Its season has no start yet. */
    suspend fun addStopped(activity: Activity, daysMask: Int, target: Double?, seasonDays: Int?) = write {
        dao.upsert(activity.copy(archived = true, position = dao.nextPosition()))
        putSchedule(activity.id, ScheduleType.DATES, daysMask, "", target, null, seasonDays)
    }

    /**
     * Turns these activities on. One that was off, or whose season is over, starts a new season today.
     * With [stopOthers], every other activity that has its own workout is archived.
     */
    suspend fun switchOn(ids: List<String>, stopOthers: Boolean) = write {
        if (stopOthers) dao.all().filter { it.workouts.isNotEmpty() && !it.archived && it.id !in ids }.forEach { archive(it.id) }
        ids.mapNotNull { dao.byId(it) }.forEach { a ->
            val over = Schedules.season(Schedules.effective(dao.schedules(a.id), today()), today())?.finished == true
            if (a.archived) restore(a.id)
            if (a.archived || over) startSeason(a.id)
        }
    }

    suspend fun restore(activityId: String, daysMask: Int = Schedules.EVERY_DAY) = write {
        val activity = dao.byId(activityId) ?: return@write
        val last = awake(activityId)
        dao.upsert(activity.copy(archived = false))
        putSchedule(activityId, last?.type ?: ScheduleType.DAYS, last?.daysMask ?: daysMask, last?.dates.orEmpty(), last?.target,
            last?.seasonDays?.let { last.seasonStart.takeIf { Schedules.season(last, today())?.finished == false } ?: today().toString() }, last?.seasonDays)
    }

    /** Permanently removes the activity and its history. The UI confirms first. */
    suspend fun delete(activityId: String) = write { dao.delete(activityId) }

    suspend fun reorder(ids: List<String>) = write { ids.forEachIndexed { i, id -> dao.setPosition(id, i) } }

    private suspend fun target(id: String, date: LocalDate) = Schedules.effective(dao.schedules(id), date)?.target

    private suspend fun putSchedule(id: String, s: ActivitySchedule) = putSchedule(id, s.type, s.daysMask, s.dates, s.target, s.seasonStart, s.seasonDays)
    private suspend fun putSchedule(id: String, type: ScheduleType, mask: Int, dates: String, target: Double?, seasonStart: String? = null, seasonDays: Int? = null) {
        val from = today().toString()
        val rowId = dao.schedules(id).firstOrNull { it.effectiveFrom == from }?.id ?: newId()
        dao.upsertSchedule(ActivitySchedule(rowId, id, from, type, mask, dates, target, seasonStart, seasonDays))
    }

    private suspend fun putAmount(activity: Activity, date: LocalDate, amount: Double) {
        if (amount <= 0) return dao.deleteRecord(activity.id, date.toString())
        val target = target(activity.id, date)
        save(activity, date, amount, if (target == null || amount >= target) RecordStatus.DONE else RecordStatus.PARTIAL, target)
    }

    private suspend fun save(a: Activity, date: LocalDate, value: Double, status: RecordStatus, target: Double?, sessionId: String? = null) {
        val old = dao.record(a.id, date.toString())
        val c = clock()
        dao.upsertRecord(ActivityRecord(old?.id ?: newId(), a.id, date.toString(), value, status, target, c.millis(), c.zone.id, sessionId ?: old?.sessionId))
    }

    private suspend fun write(block: suspend () -> Unit) {
        db.withTransaction { block() }
        onChanged()
    }
}
