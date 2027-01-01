package dev.forge.fitness.data.repo

import androidx.room.withTransaction
import dev.forge.fitness.data.Settings
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.Area
import dev.forge.fitness.domain.Body
import dev.forge.fitness.domain.Care
import dev.forge.fitness.domain.Finder
import dev.forge.fitness.domain.Levels
import dev.forge.fitness.domain.Lift
import dev.forge.fitness.domain.Lifting
import dev.forge.fitness.domain.Mood
import dev.forge.fitness.domain.PastLift
import dev.forge.fitness.domain.Profile
import dev.forge.fitness.domain.Progression
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate

data class SessionExerciseDetail(val row: SessionExercise, val sets: List<LoggedSet>)
data class SessionDetail(val session: WorkoutSession, val exercises: List<SessionExerciseDetail>) {
    val doneSets = exercises.sumOf { e -> e.sets.count { it.completedAt != null } }
    val totalSets = exercises.filter { !it.row.skipped }.sumOf { it.sets.size }
    fun volume(unit: WeightUnit) = exercises.sumOf { Lifting.volume(it.row.tracking, it.sets, unit) }
}

fun WorkoutSession.elapsedMs(now: Long): Long = ((endedAt ?: pausedAt ?: now) - startedAt - pausedTotalMs).coerceAtLeast(0)

fun PlannedSet.toLogged(sessionExerciseId: String, position: Int, unit: WeightUnit) = LoggedSet(
    sessionExerciseId = sessionExerciseId, position = position, type = type, planRepMin = repMin, planRepMax = topReps, planToFailure = toFailure,
    planDurationSec = durationSec, planDistanceM = distanceM, planRpe = rpe, weight = weight, unit = this.unit ?: unit)

val SHORTER = listOf(15, 20, 30)
/** A shorter version: asked for [limit] minutes, takes about [minutes], with [sets] sets. */
data class Shorter(val limit: Int, val minutes: Int, val sets: Int, val groups: Int)
data class Lengths(val minutes: Int, val sets: Int, val shorter: List<Shorter>)

/** Schedules or cancels the "rest is over" alert. */
interface RestAlarm { fun schedule(at: Long); fun cancel() }

/** Every change is written at once, so a workout survives the process being killed. */
class WorkoutRepository(
    private val db: ForgeDatabase,
    private val library: LibraryRepository,
    private val settings: suspend () -> Settings = { Settings() },
    private val alarm: RestAlarm? = null,
    private val clock: () -> Clock = { Clock.systemDefaultZone() },
    private val onChanged: suspend () -> Unit = {},
) {
    private val dao = db.sessions()
    private fun now() = clock().millis()

    val open: Flow<WorkoutSession?> = dao.observeOpen()
    val completed: Flow<List<SessionDetail>> =
        combine(dao.observeCompleted(), dao.observeCompletedExercises(), dao.observeCompletedSets()) { sessions, exercises, sets ->
            val bySession = exercises.groupBy { it.sessionId }
            val byExercise = sets.groupBy { it.sessionExerciseId }
            sessions.map { s -> SessionDetail(s, bySession[s.id].orEmpty().map { SessionExerciseDetail(it, byExercise[it.id].orEmpty()) }) }
        }

    fun observe(id: String): Flow<SessionDetail?> =
        combine(dao.observe(id), dao.observeExercises(id), dao.observeSets(id)) { session, exercises, sets ->
            val byExercise = sets.groupBy { it.sessionExerciseId }
            session?.let { SessionDetail(it, exercises.map { e -> SessionExerciseDetail(e, byExercise[e.id].orEmpty()) }) }
        }

    suspend fun profile(): Profile {
        val s = settings(); val w = db.misc().latestMetric(MetricType.WEIGHT.name)
        return Profile(s.level, Body.age(s.birthYear, LocalDate.now(clock()).year), w?.value, if (w?.unit == "kg") WeightUnit.KG else WeightUnit.LB)
    }

    /**
     * Starts a workout, or returns the one already in progress. Null template means an empty workout.
     * Exercises that work an active injury start as skipped.
     * Dailies are fitted to the level. [easy] is for a day you are not feeling it: about two thirds of the sets,
     * or for a daily one level down, and lighter weights. [minutes] shortens a normal workout to about that long.
     * [recovery] is for a step of a recovery plan, which is meant to work the injured part, so nothing is skipped.
     */
    suspend fun start(templateId: String?, program: Program? = null, name: String = "Workout", easy: Boolean = false, minutes: Int? = null, recovery: Boolean = false): String {
        val id = db.withTransaction {
            dao.open()?.let { return@withTransaction it.id }
            val saved = templateId?.let { library.plan(it) }
            val c = clock()
            val unit = settings().unit; val level = settings().level
            val normal = saved?.at(level); val down = easy && saved != null && Levels.applies(saved.template) && level != Level.BEGINNER
            val cut = if (easy || minutes == null) null else normal?.let { Finder.shorten(it.blocks, minutes, settings().restSec) }?.takeIf { it != normal.blocks }
            val plan = if (down) saved.at(Levels.easier(level)) else if (cut != null) normal!!.copy(blocks = cut) else normal
            val session = WorkoutSession(
                templateId = plan?.template?.id, programId = program?.id, name = plan?.template?.name ?: name, programName = program?.name.orEmpty(),
                date = LocalDate.now(c).toString(), zoneId = c.zone.id, startedAt = c.millis(), notes = "", easy = easy && plan != null,
                level = level.takeIf { saved != null && Levels.applies(saved.template) }, shortTo = minutes.takeIf { cut != null },
            )
            dao.upsertSession(session)
            var position = 0
            plan?.blocks?.forEachIndexed { bi, b ->
                val grouped = b.block.type != BlockType.STRAIGHT
                b.exercises.forEachIndexed { ei, e ->
                    val row = copyOf(e.exercise, session.id, position++).copy(
                        groupId = if (grouped) b.block.id else null, groupType = b.block.type, groupLabel = b.block.label,
                        restSec = e.row.restSec ?: b.block.restSec ?: e.exercise.defaultRestSec, workSec = b.block.workSec, intervalSec = b.block.intervalSec,
                        // Work and rest intervals already say how they are timed in their notes.
                        planNotes = listOf(b.block.timing().takeIf { b.block.workSec == null || b.block.notes.isBlank() }.orEmpty(), b.block.notes, e.row.notes, e.row.progression).filter { it.isNotBlank() }.joinToString("\n"),
                        skipped = !recovery && care(e.exercise).injury != null,
                    )
                    dao.upsertExercise(row)
                    val rounds = b.block.rounds ?: 1
                    fun rows(x: ExercisePlan) = x.sets.ifEmpty { listOf(PlannedSet(templateExerciseId = x.row.id, position = 0)) }
                        .let { if (it.size == 1 && rounds > 1) List(rounds) { _ -> it[0] } else it }.mapIndexed { i, s -> s.toLogged(row.id, i, unit) }
                    val full = startingWeights(rows(if (cut != null) e else normal!!.blocks[bi].exercises[ei]), e.exercise)
                    dao.insertSets(if (!easy) full else easier(rows(e), full, e.exercise, trim = !down))
                }
            }
            session.id
        }
        onChanged()
        return id
    }

    /** A planned weight is where to start. Once there is a record for that rep target, the suggestion takes over. */
    private suspend fun startingWeights(sets: List<LoggedSet>, e: Exercise): List<LoggedSet> {
        if (e.tracking != Tracking.WEIGHT_REPS || sets.none { it.weight != null }) return sets
        val known = Progression.advise(sets, lift(e.id)).filterValues { it.reason !in Progression.guesses }.keys
        val replaced = Progression.targets(sets).filterKeys { it in known }.values.flatten().map { it.id }.toSet()
        return sets.map { if (it.id in replaced) it.copy(weight = null) else it }
    }

    private suspend fun care(e: Exercise) = Body.care(e, library.secondaryMuscles(e.id), db.misc().injuries(), profile())

    /** The active injuries each library exercise would load, by exercise id. Empty when there are none. */
    suspend fun injured(): Map<String, String> {
        val active = db.misc().injuries().filter { it.healed == null }; if (active.isEmpty()) return emptyMap()
        return library.exercises.first().mapNotNull { e -> Body.care(e, library.secondaryMuscles(e.id), active, Profile()).injury?.let { e.id to it } }.toMap()
    }

    /** Replacements that avoid every active injury, and [sore]: the listed substitutes, then the same main muscle, then muscles the exercise also works. */
    suspend fun safeSwaps(exerciseId: String, sore: Area? = null): List<Exercise> {
        val old = library.exercise(exerciseId) ?: return emptyList(); val also = library.secondaryMuscles(exerciseId)
        val hurt = injured().keys + if (sore == null) emptySet() else library.exercises.first().filter { sore.uses(it, library.secondaryMuscles(it.id)) }.map { it.id }.toSet()
        val all = library.exercises.first().filter { !it.archived }
        return (library.substitutes(exerciseId) + all.filter { it.primaryMuscle == old.primaryMuscle } + all.filter { it.primaryMuscle in also }).distinctBy { it.id }.filter { it.id != exerciseId && it.id !in hurt }.take(8)
    }

    /** What an active injury means for a workout, or null when it does not matter. */
    suspend fun injuryNote(templateId: String): String? {
        val hurt = injured(); if (hurt.isEmpty()) return null
        val all = library.plan(templateId)?.blocks.orEmpty().flatMap { it.exercises }; val hit = all.mapNotNull { hurt[it.exercise.id] }; if (hit.isEmpty()) return null
        val part = hit.flatMap { it.split(" and ") }.distinct().joinToString(" and ")
        return if (hit.size == all.size) "All of this works your injured $part. Skip it, or swap the exercises." else "${hit.size} of ${all.size} exercises work your injured $part. They start as skipped, and you can swap them."
    }

    /** How long a workout takes as planned, and what is left of it at each shorter length: minutes to sets. */
    suspend fun lengths(templateId: String): Lengths? {
        val s = settings(); val blocks = library.plan(templateId)?.at(s.level)?.blocks?.takeIf { it.isNotEmpty() } ?: return null
        fun sets(b: List<BlockPlan>) = b.sumOf { x -> x.exercises.sumOf { e -> if (e.sets.size <= 1) x.block.rounds ?: 1 else e.sets.size } }
        val full = Finder.minutes(blocks, s.restSec)
        return Lengths(full, sets(blocks), SHORTER.filter { it < full }.map { m -> Finder.shorten(blocks, m, s.restSec).let { Shorter(m, Finder.minutes(it, s.restSec), sets(it), it.size) } }.filter { it.sets < sets(blocks) && it.minutes <= it.limit }.distinctBy { it.sets })
    }

    suspend fun thirdEasyDay(): Boolean = Mood.ask(dao.easyDays(), LocalDate.now(clock()))

    /** [sets] with about 20% less weight than a normal day would suggest. [trim] also drops about a third of the working sets. */
    private suspend fun easier(sets: List<LoggedSet>, normal: List<LoggedSet>, e: Exercise, trim: Boolean): List<LoggedSet> {
        val advice = if (e.tracking == Tracking.WEIGHT_REPS) Progression.advise(normal, lift(e.id)) else emptyMap()
        val weights = buildMap { Progression.targets(normal).forEach { (t, group) -> group.forEachIndexed { i, s -> advice[t]?.let { a -> put(s.position, Lifting.convert(a.weights[i], a.unit, s.unit)) } } } }
        val keep = Levels.fewer(sets.count { it.type == SetType.WORKING }); var n = 0
        return sets.filter { !trim || it.type != SetType.WORKING || n++ < keep }.mapIndexed { i, s ->
            val w = normal.getOrNull(s.position)?.weight ?: weights[s.position]
            s.copy(position = i, weight = w?.let { if (s.type == SetType.WARMUP) it else Progression.lighter(it, s.unit, e) })
        }
    }

    /** The exercise and its latest normal workouts, with what is known about the person, for suggesting weights. */
    suspend fun lift(exerciseId: String?, excludeSession: String = ""): Lift {
        val id = exerciseId ?: return Lift(null, emptyList())
        val rows = dao.performances(id, excludeSession, 24).groupBy { it.sessionId }
        val e = library.exercise(id); val who = profile(); val care = e?.let { care(it) } ?: Care()
        val sore = rows.keys.firstOrNull()?.let { dao.hurtSince(id, excludeSession, dao.session(it)!!.startedAt) } == true
        return Lift(e, rows.map { (session, same) ->
            PastLift(session, same.flatMap { dao.sets(it.id) }, if (same.any { it.planSets.isEmpty() }) "" else merge(same.map { it.planSets }), dao.session(session)!!.date)
        }, care, who, sore)
    }
    /** Adds up the plans of an exercise that appears more than once in a workout. */
    private fun merge(plans: List<String>) = plans.flatMap { it.split(' ') }.groupBy({ it.substringBefore(':') }, { it.substringAfter(':').toIntOrNull() ?: 0 }).entries.joinToString(" ") { (k, n) -> "$k:${n.sum()}" }

    /** Suggestions for next time, by exercise row. Only for exercises not done again since this workout. */
    suspend fun nextTime(d: SessionDetail): Map<String, List<Progression.Advice>> = d.exercises.filter { it.row.tracking == Tracking.WEIGHT_REPS }.associate { e ->
        val lift = lift(e.row.exerciseId)
        e.row.id to if (lift.history.firstOrNull()?.sessionId != d.session.id) emptyList() else Progression.advise(e.sets, lift).values.filter { it.reason !in Progression.guesses }
    }

    private suspend fun copyOf(e: Exercise, sessionId: String, position: Int) = SessionExercise(
        sessionId = sessionId, exerciseId = e.id, position = position, name = e.name, primaryMuscle = e.primaryMuscle,
        secondaryMuscles = library.secondaryMuscles(e.id).joinToString(","), tracking = e.tracking, perSide = e.perSide, restSec = e.defaultRestSec,
    )

    /** Completed sets from the last time this exercise was done. */
    suspend fun previousSets(exerciseId: String?, sessionId: String): List<LoggedSet> =
        exerciseId?.let { dao.lastPerformance(it, sessionId) }?.let { dao.sets(it.id) }.orEmpty().filter { it.completedAt != null }

    /** Edits to sets run one at a time in the order they were made, each on the saved row, so quick typing in two boxes cannot undo itself. */
    private val editing = Mutex()
    suspend fun updateSet(id: String, change: (LoggedSet) -> LoggedSet) = editing.withLock { db.withTransaction { dao.set(id)?.let { dao.upsertSet(change(it)) } } }

    /** Checks a set off with the given values and starts the rest timer. */
    suspend fun completeSet(set: LoggedSet) = completeSet(set.id) { set }

    /** [fill] gets the saved set, so it can fill only what is still empty. A paused workout carries on. [rest] is false when a countdown times the rest itself. */
    suspend fun completeSet(id: String, rest: Boolean = true, fill: (LoggedSet) -> LoggedSet) {
        val config = settings(); var resumed = false
        editing.withLock { db.withTransaction {
            val saved = dao.set(id) ?: return@withTransaction; val exercise = dao.exercise(saved.sessionExerciseId) ?: return@withTransaction
            // A countdown may still hold sets of an exercise that was skipped since.
            if (!rest && exercise.skipped) return@withTransaction
            val set = fill(saved)
            dao.upsertSet(set.copy(completedAt = now()))
            val stored = dao.session(exercise.sessionId) ?: return@withTransaction
            if (stored.status == SessionStatus.COMPLETED) return@withTransaction
            resumed = stored.status == SessionStatus.PAUSED
            val session = if (resumed) running(stored).also { dao.upsertSession(it) } else stored
            val all = dao.exercises(session.id)
            // In a superset or circuit, rest only after the last exercise of the round.
            val lastInGroup = exercise.groupId == null || all.last { it.groupId == exercise.groupId && !it.skipped || it.id == exercise.id }.id == exercise.id
            val length = exercise.restSec ?: config.restSec
            val workLeft = all.any { e -> !e.skipped && dao.sets(e.id).any { it.completedAt == null } }
            if (!workLeft) { if (session.restEndsAt != null) setRest(session, null, null) }
            else if (rest && config.restTimer && lastInGroup && length > 0) setRest(session, now() + length * 1000L, length)
        } }
        if (resumed) onChanged()
    }

    /** Marks a set as hurting, or takes the mark off. */
    suspend fun setHurt(id: String, hurt: Boolean) = updateSet(id) { it.copy(hurt = hurt) }

    /** After an injury is added partway: exercises that load it and have not been started are skipped. Ones that were started end where they are. */
    suspend fun skipInjured(sessionId: String) {
        val hurt = injured()
        editing.withLock { db.withTransaction { dao.exercises(sessionId).filter { !it.skipped && it.exerciseId in hurt }.forEach { e ->
            if (dao.sets(e.id).any { it.completedAt != null }) dao.deleteOpenSets(e.id) else dao.upsertExercise(e.copy(skipped = true))
        }
            // Nothing to rest for.
            if (dao.exercises(sessionId).none { e -> !e.skipped && dao.sets(e.id).any { it.completedAt == null } }) dao.session(sessionId)?.let { setRest(it, null, null) }
        } }
    }

    suspend fun undoSet(setId: String) = db.withTransaction {
        val set = dao.set(setId) ?: return@withTransaction
        dao.upsertSet(set.copy(completedAt = null))
        dao.exercise(set.sessionExerciseId)?.let { dao.session(it.sessionId) }?.takeIf { it.status != SessionStatus.COMPLETED }?.let { setRest(it, null, null) }
    }

    private suspend fun setRest(session: WorkoutSession, endsAt: Long?, total: Int?) {
        dao.upsertSession(session.copy(restEndsAt = endsAt, restTotalSec = total))
        if (endsAt == null) alarm?.cancel() else if (settings().restNotify) alarm?.schedule(endsAt)
    }

    suspend fun adjustRest(sessionId: String, deltaSec: Int) = db.withTransaction {
        val s = dao.session(sessionId) ?: return@withTransaction
        val ends = (s.restEndsAt ?: return@withTransaction) + deltaSec * 1000L
        if (ends <= now()) setRest(s, null, null) else setRest(s, ends, ((s.restTotalSec ?: 0) + deltaSec).coerceAtLeast(1))
    }
    suspend fun stopRest(sessionId: String) = db.withTransaction { dao.session(sessionId)?.let { setRest(it, null, null) } }

    suspend fun addSet(exerciseId: String) = db.withTransaction {
        val last = dao.sets(exerciseId).lastOrNull()
        dao.upsertSet(
            last?.copy(id = newId(), position = last.position + 1, completedAt = null, reps = null, durationSec = null, distanceM = null, rpe = null, rir = null, hurt = false)
                ?: LoggedSet(sessionExerciseId = exerciseId, position = 0, unit = settings().unit)
        )
    }
    /** Puts warm-up sets, given as weight to reps, before the other sets. */
    suspend fun addWarmUps(exerciseId: String, warmUps: List<Pair<Double, Int>>, unit: WeightUnit) = db.withTransaction {
        dao.sets(exerciseId).forEach { dao.upsertSet(it.copy(position = it.position + warmUps.size)) }
        dao.insertSets(warmUps.mapIndexed { i, (w, reps) -> LoggedSet(sessionExerciseId = exerciseId, position = i, type = SetType.WARMUP, planRepMin = reps, planRepMax = reps, weight = w, unit = unit) })
    }
    suspend fun removeSet(setId: String) = dao.deleteSet(setId)

    suspend fun addExercise(sessionId: String, exercise: Exercise, sets: Int = 3) = db.withTransaction {
        val row = copyOf(exercise, sessionId, (dao.exercises(sessionId).maxOfOrNull { it.position } ?: -1) + 1)
        dao.upsertExercise(row)
        val unit = settings().unit
        dao.insertSets(List(sets) { LoggedSet(sessionExerciseId = row.id, position = it, unit = unit) })
    }
    suspend fun removeExercise(id: String) = dao.deleteExercise(id)
    suspend fun updateExercise(row: SessionExercise) = dao.upsertExercise(row)
    suspend fun skip(id: String, skipped: Boolean) = db.withTransaction { dao.exercise(id)?.let { dao.upsertExercise(it.copy(skipped = skipped)) } }

    suspend fun reorder(sessionId: String, ids: List<String>) = db.withTransaction {
        val rows = dao.exercises(sessionId).associateBy { it.id }
        ids.forEachIndexed { i, id -> rows[id]?.let { dao.upsertExercise(it.copy(position = i)) } }
    }

    /** Swaps the exercise. Sets already done stay under the original; the rest move to the new one, which always gets at least one. */
    suspend fun substitute(sessionExerciseId: String, replacement: Exercise) = db.withTransaction {
        val old = dao.exercise(sessionExerciseId) ?: return@withTransaction
        val sets = dao.sets(old.id)
        val fresh = copyOf(replacement, old.sessionId, old.position).copy(
            groupId = old.groupId, groupType = old.groupType, groupLabel = old.groupLabel, restSec = old.restSec, workSec = old.workSec, intervalSec = old.intervalSec, planNotes = old.planNotes, substitutedFor = old.name,
        )
        val openSets = sets.filter { it.completedAt == null }.map { it.copy(weight = null, reps = null, hurt = false) }
            .ifEmpty { listOfNotNull(sets.lastOrNull()?.copy(id = newId(), completedAt = null, weight = null, reps = null, durationSec = null, distanceM = null, rpe = null, rir = null, hurt = false)) }
        if (sets.none { it.completedAt != null }) {
            dao.upsertExercise(fresh.copy(id = old.id, notes = old.notes))
            openSets.forEach { dao.upsertSet(it) }
        } else {
            val order = dao.exercises(old.sessionId)
            order.filter { it.position > old.position }.forEach { dao.upsertExercise(it.copy(position = it.position + 1)) }
            dao.upsertExercise(fresh.copy(position = old.position + 1))
            openSets.forEachIndexed { i, s -> dao.upsertSet(s.copy(sessionExerciseId = fresh.id, position = i)) }
        }
    }

    suspend fun pause(id: String) {
        db.withTransaction {
            dao.session(id)?.takeIf { it.status == SessionStatus.ACTIVE }
                ?.let { setRest(it.copy(status = SessionStatus.PAUSED, pausedAt = now()), null, null) }
        }
        onChanged()
    }

    private fun running(s: WorkoutSession) = s.copy(status = SessionStatus.ACTIVE, pausedAt = null, pausedTotalMs = s.pausedTotalMs + now() - (s.pausedAt ?: now()))

    /** For every "Resume" button. Does nothing to a workout that is already running. */
    suspend fun resumeOpen() { dao.open()?.let { resume(it.id) } }

    suspend fun resume(id: String) {
        db.withTransaction {
            dao.session(id)?.takeIf { it.status == SessionStatus.PAUSED }
                ?.let { dao.upsertSession(running(it)) }
        }
        onChanged()
    }

    /** Ends the workout. Sets never checked off are dropped; untouched exercises show as skipped. */
    suspend fun finish(id: String) {
        db.withTransaction {
            val s = dao.session(id)?.takeIf { it.status != SessionStatus.COMPLETED } ?: return@withTransaction
            val end = s.pausedAt ?: now()
            val rows = dao.exercises(id); val full = rows.isNotEmpty() && rows.all { e -> !e.skipped && dao.sets(e.id).let { all -> all.isNotEmpty() && all.all(::asPlanned) } }
            rows.forEach { e ->
                val plan = Progression.plan(dao.sets(e.id))
                dao.deleteOpenSets(e.id)
                dao.upsertExercise(e.copy(skipped = e.skipped || dao.sets(e.id).isEmpty(), planSets = plan))
            }
            setRest(s.copy(status = SessionStatus.COMPLETED, endedAt = end, pausedAt = null, full = full), null, null)
        }
        onChanged()
    }

    private fun asPlanned(s: LoggedSet) = s.completedAt != null && !s.hurt && (s.planRepMin == null || (s.reps ?: 0) >= s.planRepMin) &&
        (s.planDurationSec == null || (s.durationSec ?: 0) >= s.planDurationSec) && (s.planDistanceM == null || (s.distanceM ?: 0.0) >= s.planDistanceM)

    /** After editing a past workout: drops sets that were never checked off, and keeps the marks for skipped exercises and a full workout true. */
    suspend fun tidy(id: String) {
        db.withTransaction {
            val s = dao.session(id)?.takeIf { it.status == SessionStatus.COMPLETED } ?: return@withTransaction
            dao.exercises(id).forEach { e ->
                dao.deleteOpenSets(e.id)
                val empty = dao.sets(e.id).isEmpty()
                if (e.skipped != empty) dao.upsertExercise(e.copy(skipped = empty))
            }
            // The plan kept with each exercise says how many sets there were. Without one, a workout that fell short stays that way.
            val rows = dao.exercises(id); fun planned(e: SessionExercise) = e.planSets.split(' ').sumOf { it.substringAfter(':', "0").toIntOrNull() ?: 0 }
            val full = rows.isNotEmpty() && (s.full || rows.all { planned(it) > 0 }) && rows.all { e -> dao.sets(e.id).let { all -> all.isNotEmpty() && all.all(::asPlanned) && Progression.targets(all).values.sumOf { it.size } >= planned(e) } }
            if (full != s.full) dao.upsertSession(s.copy(full = full))
        }
        onChanged()
    }

    /** Moves a past workout to another day, keeping its time of day and length. */
    suspend fun changeDate(id: String, date: LocalDate) {
        db.withTransaction {
            val s = dao.session(id)?.takeIf { it.status == SessionStatus.COMPLETED } ?: return@withTransaction
            val zone = java.time.ZoneId.of(s.zoneId)
            val start = java.time.Instant.ofEpochMilli(s.startedAt).atZone(zone)
            val moved = start.with(date).toInstant().toEpochMilli()
            dao.upsertSession(s.copy(date = date.toString(), startedAt = moved, endedAt = s.endedAt?.let { it + moved - s.startedAt }))
        }
        onChanged()
    }

    suspend fun changeLength(id: String, minutes: Int) {
        dao.session(id)?.takeIf { it.status == SessionStatus.COMPLETED }
            ?.let { dao.upsertSession(it.copy(endedAt = it.startedAt + it.pausedTotalMs + minutes * 60_000L)) }
        onChanged()
    }

    suspend fun updateSession(session: WorkoutSession) { dao.upsertSession(session); onChanged() }
    suspend fun session(id: String) = dao.session(id)

    /** Discards an unfinished workout or deletes a past one. The UI confirms first. */
    suspend fun delete(id: String) {
        if (dao.open()?.id == id) alarm?.cancel()
        dao.deleteSession(id)
        onChanged()
    }
}
