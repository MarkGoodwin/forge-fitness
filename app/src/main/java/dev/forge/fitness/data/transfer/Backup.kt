package dev.forge.fitness.data.transfer

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import dev.forge.fitness.BuildConfig
import dev.forge.fitness.data.Settings
import dev.forge.fitness.data.SettingsStore
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.SessionDetail
import dev.forge.fitness.data.repo.elapsedMs
import dev.forge.fitness.domain.Lifting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.File
import java.time.Instant

/** A problem the user can act on. */
class TransferException(message: String) : Exception(message)

@Serializable
data class BackupData(
    val exercises: List<Exercise> = emptyList(),
    val exerciseMuscles: List<ExerciseMuscle> = emptyList(),
    val exerciseSubstitutions: List<ExerciseSubstitution> = emptyList(),
    val workoutTemplates: List<WorkoutTemplate> = emptyList(),
    val templateBlocks: List<TemplateBlock> = emptyList(),
    val templateExercises: List<TemplateExercise> = emptyList(),
    val plannedSets: List<PlannedSet> = emptyList(),
    val programs: List<Program> = emptyList(),
    val programDays: List<ProgramDay> = emptyList(),
    val scheduleOverrides: List<ScheduleOverride> = emptyList(),
    val workoutSessions: List<WorkoutSession> = emptyList(),
    val sessionExercises: List<SessionExercise> = emptyList(),
    val loggedSets: List<LoggedSet> = emptyList(),
    val activities: List<Activity> = emptyList(),
    val activitySchedules: List<ActivitySchedule> = emptyList(),
    val activityRecords: List<ActivityRecord> = emptyList(),
    val bodyMetrics: List<BodyMetric> = emptyList(),
    val importBatches: List<ImportBatch> = emptyList(),
    val importItems: List<ImportItem> = emptyList(),
    val presets: List<Preset> = emptyList(),
    val injuries: List<Injury> = emptyList(),
    val pauses: List<Pause> = emptyList(),
    val minimumDays: List<MinimumDay> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val seasonTests: List<SeasonTest> = emptyList(),
    val recoveryPlans: List<RecoveryPlan> = emptyList(),
    val recoveryStages: List<RecoveryStage> = emptyList(),
    val quoteDays: List<QuoteDay> = emptyList(),
    val favoriteQuotes: List<FavoriteQuote> = emptyList(),
) {
    val summary get() = listOf(count(workoutSessions.size, "workout"), count(activityRecords.size, "activity record"), count(workoutTemplates.size, "workout template")).joinToString()
}

@Serializable
data class BackupFile(val format: String, val version: Int, val createdAt: String, val appVersion: String, val settings: Settings, val data: BackupData)

/** Widget settings are left out of backups: widget ids only mean something on one phone. */
class BackupManager(private val context: Context, private val db: ForgeDatabase, private val settings: SettingsStore) {
    private val dao = db.backup()

    suspend fun snapshot(): BackupData = db.withTransaction { BackupData(
        dao.exercises(),
        dao.exerciseMuscles(),
        dao.exerciseSubstitutions(),
        dao.workoutTemplates(),
        dao.templateBlocks(),
        dao.templateExercises(),
        dao.plannedSets(),
        dao.programs(),
        dao.programDays(),
        dao.scheduleOverrides(),
        dao.workoutSessions(),
        dao.sessionExercises(),
        dao.loggedSets(),
        dao.activities(),
        dao.activitySchedules(),
        dao.activityRecords(),
        dao.bodyMetrics(),
        dao.importBatches(),
        dao.importItems(),
        dao.presets(),
        dao.injuries(),
        dao.pauses(),
        dao.minimumDays(),
        dao.goals(),
        dao.seasonTests(),
        dao.recoveryPlans(),
        dao.recoveryStages(),
        dao.quoteDays(),
        dao.favoriteQuotes(),
    ) }

    suspend fun export(): String = json.encodeToString(BackupFile(FORMAT, VERSION, Instant.now().toString(), BuildConfig.VERSION_NAME, settings.get(), snapshot()))

    fun parse(text: String): BackupFile {
        val root = try { json.parseToJsonElement(text) as? JsonObject } catch (_: SerializationException) { null } ?: throw TransferException("This file is not valid JSON.")
        if (root["format"]?.let { (it as? JsonPrimitive)?.contentOrNull } != FORMAT) throw TransferException("This is not a Forge backup.")
        val version = (root["version"] as? JsonPrimitive)?.intOrNull ?: throw TransferException("The backup has no version number.")
        if (version > VERSION) throw TransferException("This backup was made by a newer version of the app. Update the app first.")
        if (version < 1) throw TransferException("The backup version is not valid.")
        // Older versions are upgraded here, one step at a time, when VERSION goes up.
        return try { json.decodeFromJsonElement<BackupFile>(root) } catch (e: IllegalArgumentException) { throw TransferException("The backup is damaged or incomplete: ${e.message?.lineSequence()?.first()}") }
    }

    /**
     * Replaces everything with the backup. First saves a safety copy of the current data on the phone.
     * It is one transaction: if any row is invalid, nothing changes.
     */
    suspend fun restore(file: BackupFile) {
        val dir = File(context.filesDir, "safety").apply { mkdirs() }
        withContext(Dispatchers.IO) {
            File(dir, "before-restore-${System.currentTimeMillis()}.json").writeText(export())
            dir.listFiles().orEmpty().sortedByDescending { it.name }.drop(3).forEach { it.delete() }
        }
        val d = file.data
        try {
            db.withTransaction {
                val widgets = dao.widgetActivities()
                val sql = db.openHelper.writableDatabase
                TABLES.asReversed().forEach { sql.execSQL("DELETE FROM $it") }
                dao.insertExercise(d.exercises)
                dao.insertExerciseMuscle(d.exerciseMuscles)
                dao.insertExerciseSubstitution(d.exerciseSubstitutions)
                dao.insertWorkoutTemplate(d.workoutTemplates)
                dao.insertTemplateBlock(d.templateBlocks)
                dao.insertTemplateExercise(d.templateExercises)
                dao.insertPlannedSet(d.plannedSets)
                dao.insertProgram(d.programs)
                dao.insertProgramDay(d.programDays)
                dao.insertScheduleOverride(d.scheduleOverrides)
                dao.insertWorkoutSession(d.workoutSessions)
                dao.insertSessionExercise(d.sessionExercises)
                dao.insertLoggedSet(d.loggedSets)
                dao.insertActivity(d.activities)
                dao.insertActivitySchedule(d.activitySchedules)
                dao.insertActivityRecord(d.activityRecords)
                dao.insertBodyMetric(d.bodyMetrics)
                dao.insertImportBatch(d.importBatches)
                dao.insertImportItem(d.importItems)
                dao.insertPreset(d.presets)
                dao.insertInjury(d.injuries)
                dao.insertPause(d.pauses)
                dao.insertMinimumDay(d.minimumDays)
                dao.insertGoal(d.goals)
                dao.insertSeasonTest(d.seasonTests)
                dao.insertRecoveryPlan(d.recoveryPlans)
                dao.insertRecoveryStage(d.recoveryStages)
                dao.insertQuoteDay(d.quoteDays)
                dao.insertFavoriteQuote(d.favoriteQuotes)
                val ids = d.activities.map { it.id }.toSet()
                dao.insertWidgetActivity(widgets.filter { it.activityId in ids })
            }
        } catch (e: android.database.sqlite.SQLiteException) {
            throw TransferException("The backup contains inconsistent records, so nothing was changed.")
        }
        settings.update { file.settings }
    }

    suspend fun newestSafetyCopy(): File? = withContext(Dispatchers.IO) { File(context.filesDir, "safety").listFiles()?.maxByOrNull { it.name } }

    suspend fun write(uri: Uri, text: String) = withContext(Dispatchers.IO) {
        // "wt" truncates, so replacing a longer file cannot leave old text at the end.
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: throw TransferException("Could not write to that location.")
    }

    suspend fun read(uri: Uri): String = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readNBytes(MAX_BYTES + 1)
            if (bytes.size > MAX_BYTES) throw TransferException("That file is too large to be a Forge file.")
            bytes.decodeToString()
        } ?: throw TransferException("Could not open that file.")
    }

    companion object {
        const val FORMAT = "forge-backup"
        const val VERSION = 1
        private const val MAX_BYTES = 100 * 1024 * 1024
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private val TABLES = listOf("exercises", "exercise_muscles", "exercise_substitutions", "workout_templates", "template_blocks", "template_exercises", "planned_sets", "programs", "program_days", "schedule_overrides", "workout_sessions", "session_exercises", "logged_sets", "activities", "activity_schedules", "activity_records", "body_metrics", "import_batches", "import_items", "presets", "injuries", "pauses", "minimum_days", "goals", "season_tests", "recovery_plans", "recovery_stages", "quote_days", "favorite_quotes")
    }
}

object Csv {
    /** Quotes text and disarms leading = + - @, which spreadsheets would run as formulas. */
    fun cell(value: Any?): String {
        if (value == null) return ""
        if (value is Number) return value.toString()
        val s = value.toString().let { if (it.firstOrNull() in setOf('=', '+', '-', '@', '\t', '\r')) "'$it" else it }
        return if (s.any { it in ",\"\n\r" }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }
    private fun rows(header: String, rows: List<List<Any?>>) = (listOf(header) + rows.map { r -> r.joinToString(",") { cell(it) } }).joinToString("\r\n", postfix = "\r\n")

    fun workouts(history: List<SessionDetail>): String = rows(
        "date,workout,program,duration_min,exercise,muscle,set,set_type,weight,unit,reps,seconds,distance_m,rpe,rir,estimated_1rm,exercise_notes,workout_notes",
        history.sortedBy { it.session.startedAt }.flatMap { d -> d.exercises.flatMap { e -> e.sets.filter { it.completedAt != null }.mapIndexed { i, s ->
            listOf(d.session.date, d.session.name, d.session.programName, d.session.elapsedMs(0) / 60000, e.row.name, e.row.primaryMuscle, i + 1, s.type.name.lowercase(), s.weight, s.unit.name.lowercase(), s.reps, s.durationSec, s.distanceM, s.rpe, s.rir,
                if (e.row.tracking == Tracking.WEIGHT_REPS) Lifting.estimatedOneRepMax(s.weight, s.reps)?.let { Math.round(it * 10) / 10.0 } else null, e.row.notes, d.session.notes)
        } } })

    fun activities(activities: List<Activity>, records: List<ActivityRecord>): String {
        val names = activities.associateBy { it.id }
        return rows("date,activity,category,status,amount,target,unit", records.sortedBy { it.date }.map { r ->
            val a = names[r.activityId]; listOf(r.date, a?.name, a?.category, r.status.name.lowercase(), r.value, r.target, a?.unitLabel) })
    }
}
