package dev.forge.fitness

import android.content.*
import androidx.room.withTransaction
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import kotlinx.coroutines.flow.first
import java.time.*
import kotlin.random.Random

/** Debug builds only: replaces everything with made-up data, for screenshots and manual checks. */
class SampleDataReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as ForgeApp
        val result = goAsync()
        app.launchWrite { try { SampleData.fill(app) } finally { result.finish() } }
    }
}

object SampleData {
    suspend fun fill(app: ForgeApp, today: LocalDate = LocalDate.now()) {
        app.db.clearAllTables()
        val r = Random(7); val zone = ZoneId.systemDefault(); val start = today.minusDays(100)
        val acts = listOf(
            Triple(Activity(name = "Workout", icon = "workout", linkedToWorkout = true, position = 0), 0b0011011, null),
            Triple(Activity(name = "Mobility", icon = "stretch", position = 1), 127, null),
            Triple(Activity(name = "Water", icon = "water", tracking = ActivityTracking.COUNTER, unitLabel = "glasses", position = 2), 127, 8.0),
            Triple(Activity(name = "Walk", icon = "walk", tracking = ActivityTracking.DURATION, unitLabel = "min", increment = 10.0, position = 3), 127, 30.0),
            Triple(Activity(name = "Read", icon = "book", position = 4), 31, null),
            Triple(Activity(name = "Sleep by 11", icon = "sleep", position = 5), 127, null),
        )
        app.db.withTransaction {
            val dao = app.db.activities()
            acts.forEach { (a, mask, target) ->
                dao.upsert(a); dao.upsertSchedule(ActivitySchedule(activityId = a.id, effectiveFrom = start.toString(), daysMask = mask, target = target))
                generateSequence(start) { it.plusDays(1) }.takeWhile { it < today }.forEach { d ->
                    val scheduled = mask and (1 shl (d.dayOfWeek.value - 1)) != 0
                    val recent = d > today.minusDays(6)
                    if (scheduled && (recent || r.nextInt(100) < 84)) dao.upsertRecord(ActivityRecord(activityId = a.id, date = d.toString(), value = target ?: 1.0, target = target, updatedAt = 0, zoneId = zone.id))
                    else if (scheduled && target != null) dao.upsertRecord(ActivityRecord(activityId = a.id, date = d.toString(), value = target / 2, status = RecordStatus.PARTIAL, target = target, updatedAt = 0, zoneId = zone.id))
                }
            }
            dao.upsertRecord(ActivityRecord(activityId = acts[1].first.id, date = today.toString(), value = 1.0, updatedAt = 0, zoneId = zone.id))
            dao.upsertRecord(ActivityRecord(activityId = acts[2].first.id, date = today.toString(), value = 3.0, status = RecordStatus.PARTIAL, target = 8.0, updatedAt = 0, zoneId = zone.id))
        }
        suspend fun ex(name: String, muscle: String, t: Tracking = Tracking.WEIGHT_REPS, vararg also: String) = app.library.saveExercise(Exercise(name = name, nameKey = "", primaryMuscle = muscle, tracking = t, equipment = if (t == Tracking.WEIGHT_REPS) "Barbell" else ""), also.toList())!!
        val bench = ex("Barbell bench press", "Chest", Tracking.WEIGHT_REPS, "Triceps"); val row = ex("Dumbbell row", "Back"); val press = ex("Overhead press", "Shoulders"); val face = ex("Face pull", "Back")
        val squat = ex("Barbell squat", "Quads", Tracking.WEIGHT_REPS, "Glutes"); val rdl = ex("Romanian deadlift", "Hamstrings"); val plank = ex("Plank", "Core", Tracking.DURATION); val raise = ex("Hanging leg raise", "Core", Tracking.REPS)
        suspend fun template(name: String, vararg groups: List<Exercise>): String { val t = WorkoutTemplate(name = name, category = "Strength", updatedAt = 0)
            app.library.savePlan(TemplatePlan(t, groups.mapIndexed { i, g -> val b = TemplateBlock(templateId = t.id, position = i, type = if (g.size > 1) BlockType.SUPERSET else BlockType.STRAIGHT, restSec = 90)
                BlockPlan(b, g.mapIndexed { j, e -> val x = TemplateExercise(blockId = b.id, exerciseId = e.id, position = j); ExercisePlan(x, e, List(5) { k -> when (e.tracking) { Tracking.DURATION -> PlannedSet(templateExerciseId = x.id, position = k, durationSec = 45); else -> PlannedSet(templateExerciseId = x.id, position = k, repMin = 6, repMax = 8) } }) }) })); return t.id }
        val upper = template("Upper body strength", listOf(bench), listOf(row), listOf(press, face)); val lower = template("Lower body strength", listOf(squat), listOf(rdl), listOf(plank, raise))
        val program = Program(name = "Four day strength", mode = ProgramMode.WEEKLY)
        app.programs.save(program, listOf(0 to upper, 1 to lower, 3 to upper, 4 to lower).map { (d, t) -> ProgramDay(programId = program.id, dayIndex = d, templateId = t) })
        app.programs.activate(program.id, start)
        // Two dailies in the middle of a 90-day season, done in full every day so far.
        suspend fun daily(name: String, e: Exercise, sets: Int, work: Int?, reps: Int?): WorkoutTemplate { val t = WorkoutTemplate(name = name, category = "Daily", updatedAt = 0); val b = TemplateBlock(templateId = t.id, position = 0, type = if (work != null) BlockType.INTERVAL else BlockType.STRAIGHT, workSec = work, restSec = work ?: 60); val x = TemplateExercise(blockId = b.id, exerciseId = e.id, position = 0)
            app.library.savePlan(TemplatePlan(t, listOf(BlockPlan(b, listOf(ExercisePlan(x, e, List(sets) { PlannedSet(templateExerciseId = x.id, position = it, durationSec = work, repMin = reps, repMax = reps) })))))); return t }
        val dailies = listOf(daily("Plank daily", plank, 4, 30, null), daily("Push-up daily", ex("Push-up", "Chest", Tracking.REPS, "Triceps"), 3, null, 20))
        dailies.forEachIndexed { i, t -> val a = Activity(name = t.name, icon = "timer", category = "Daily", workoutIds = t.id, position = 6 + i); app.db.activities().upsert(a)
            app.db.activities().upsertSchedule(ActivitySchedule(activityId = a.id, effectiveFrom = today.minusDays(40).toString(), daysMask = 127, seasonStart = today.minusDays(40).toString(), seasonDays = 90))
            (1L..40L).forEach { d -> val day = today.minusDays(d); app.db.activities().upsertRecord(ActivityRecord(activityId = a.id, date = day.toString(), value = 1.0, updatedAt = 0, zoneId = zone.id)); val at = day.atTime(20, i * 10).atZone(zone).toInstant().toEpochMilli()
                app.db.sessions().upsertSession(WorkoutSession(templateId = t.id, name = t.name, date = day.toString(), zoneId = zone.id, startedAt = at, endedAt = at + 300_000, status = SessionStatus.COMPLETED, level = Level.INTERMEDIATE, full = true)) } }
        // A season that ended two days ago, a test at the start of both, two goals and a recovery plan nobody follows yet.
        val walk = Activity(name = "Ten minute walk", icon = "walk", category = "Daily", position = 9); val first = today.minusDays(91); app.db.activities().upsert(walk)
        app.db.activities().upsertSchedule(ActivitySchedule(activityId = walk.id, effectiveFrom = first.toString(), daysMask = 127, seasonStart = first.toString(), seasonDays = 90))
        (0L..89L).filter { it % 11 != 3L }.forEach { d -> app.db.activities().upsertRecord(ActivityRecord(activityId = walk.id, date = first.plusDays(d).toString(), value = 1.0, updatedAt = 0, zoneId = zone.id)) }
        val pushups = app.db.activities().all().first { it.name == "Push-up daily" }.id
        app.care.saveTest(SeasonTest(pushups, today.minusDays(40).toString(), TestPoint.START, 30.0, "reps", today.minusDays(40).toString()))
        app.care.saveGoal(Goal(kind = GoalKind.WEIGHT, exerciseId = bench.id, target = 225.0, unit = WeightUnit.LB, due = today.plusDays(150).toString(), created = start.toString(), start = 155.0))
        app.care.saveGoal(Goal(kind = GoalKind.BODY_WEIGHT, target = 180.0, unit = WeightUnit.LB, due = today.plusDays(60).toString(), created = start.toString(), start = 188.0))
        val band = ex("Band external rotation", "Shoulders", Tracking.REPS); val light = WorkoutTemplate(name = "Light shoulder work", category = "Recovery", updatedAt = 0); val lb = TemplateBlock(templateId = light.id, position = 0); val lx = TemplateExercise(blockId = lb.id, exerciseId = band.id, position = 0)
        app.library.savePlan(TemplatePlan(light, listOf(BlockPlan(lb, listOf(ExercisePlan(lx, band, List(2) { PlannedSet(templateExerciseId = lx.id, position = it, repMin = 15, repMax = 15) }))))))
        val comeback = RecoveryPlan(name = "Shoulder comeback", area = "SHOULDER"); app.care.savePlan(comeback, listOf(RecoveryStage(planId = comeback.id, position = 0, templateId = light.id, sessions = 2, notes = "Slow and light"), RecoveryStage(planId = comeback.id, position = 1, templateId = upper, sessions = 3)))
        app.library.setFavorite(press.id, true); app.library.setHidden(face.id, true)
        val base = mapOf(bench.id to 155.0, row.id to 55.0, press.id to 85.0, face.id to 40.0, squat.id to 185.0, rdl.id to 155.0)
        val dao = app.db.sessions()
        app.db.withTransaction { generateSequence(start) { it.plusDays(1) }.takeWhile { it < today }.forEach { d ->
            val t = when (d.dayOfWeek) { DayOfWeek.MONDAY, DayOfWeek.THURSDAY -> upper; DayOfWeek.TUESDAY, DayOfWeek.FRIDAY -> lower; else -> null } ?: return@forEach
            if (r.nextInt(100) < 15) return@forEach
            val begin = d.atTime(6, 40).atZone(zone).toInstant().toEpochMilli(); val week = Duration.between(start.atStartOfDay(), d.atStartOfDay()).toDays() / 7
            val s = WorkoutSession(templateId = t, programId = program.id, name = if (t == upper) "Upper body strength" else "Lower body strength", programName = program.name, date = d.toString(), zoneId = zone.id, startedAt = begin, endedAt = begin + (44 + r.nextInt(22)) * 60_000L, status = SessionStatus.COMPLETED, notes = if (r.nextInt(6) == 0) "Felt strong today." else "")
            dao.upsertSession(s)
            (if (t == upper) listOf(bench, row, press, face) else listOf(squat, rdl, plank, raise)).forEachIndexed { i, e ->
                val x = SessionExercise(sessionId = s.id, exerciseId = e.id, position = i, name = e.name, primaryMuscle = e.primaryMuscle, secondaryMuscles = app.library.secondaryMuscles(e.id).joinToString(","), tracking = e.tracking); dao.upsertExercise(x)
                dao.insertSets(List(3) { k -> LoggedSet(sessionExerciseId = x.id, position = k, completedAt = begin + (i * 3 + k + 1) * 180_000L, weight = base[e.id]?.let { it + 2.5 * (week * .8 + r.nextInt(3)).toInt() }, reps = if (e.tracking == Tracking.DURATION) null else 6 + r.nextInt(3), durationSec = if (e.tracking == Tracking.DURATION) 45 + week.toInt() * 2 else null, rpe = if (k == 2) 8.0 else null) })
            }
        }
            listOf(84, 70, 56, 42, 28, 14, 0).forEachIndexed { i, ago -> app.db.misc().upsertMetric(BodyMetric(type = "WEIGHT", date = today.minusDays(ago.toLong()).toString(), value = 188 - i * .8, unit = "lb")) }
        }
        app.refreshWidgets()
    }
}
