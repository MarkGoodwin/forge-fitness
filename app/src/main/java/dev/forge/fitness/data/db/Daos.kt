package dev.forge.fitness.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ActivityDao {
    @Query("SELECT * FROM activities ORDER BY position, name") fun observeAll(): Flow<List<Activity>>
    @Query("SELECT * FROM activities ORDER BY position, name") suspend fun all(): List<Activity>
    @Query("SELECT * FROM activities WHERE id = :id") suspend fun byId(id: String): Activity?
    @Query("SELECT * FROM activities WHERE importKey = :key") suspend fun byImportKey(key: String): Activity?
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM activities") suspend fun nextPosition(): Int
    @Query("UPDATE activities SET position = :position WHERE id = :id") suspend fun setPosition(id: String, position: Int)
    @Upsert suspend fun upsert(activity: Activity)
    @Query("DELETE FROM activities WHERE id = :id") suspend fun delete(id: String)

    @Query("SELECT * FROM activity_schedules") fun observeSchedules(): Flow<List<ActivitySchedule>>
    @Query("SELECT * FROM activity_schedules WHERE activityId = :id ORDER BY effectiveFrom") suspend fun schedules(id: String): List<ActivitySchedule>
    @Upsert suspend fun upsertSchedule(row: ActivitySchedule)

    @Query("SELECT * FROM activity_records WHERE date BETWEEN :from AND :to") fun observeRecords(from: String, to: String): Flow<List<ActivityRecord>>
    @Query("SELECT * FROM activity_records WHERE activityId = :id AND date = :date") suspend fun record(id: String, date: String): ActivityRecord?
    @Upsert suspend fun upsertRecord(record: ActivityRecord)
    @Query("DELETE FROM activity_records WHERE activityId = :id AND date = :date") suspend fun deleteRecord(id: String, date: String)
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM exercises ORDER BY name COLLATE NOCASE") fun observeExercises(): Flow<List<Exercise>>
    @Query("SELECT * FROM exercises WHERE id = :id") suspend fun exercise(id: String): Exercise?
    @Query("SELECT * FROM exercises WHERE nameKey = :key") suspend fun exerciseByKey(key: String): Exercise?
    @Upsert suspend fun upsertExercise(exercise: Exercise)
    @Query("SELECT * FROM exercise_muscles") fun observeMuscles(): Flow<List<ExerciseMuscle>>
    @Query("SELECT muscle FROM exercise_muscles WHERE exerciseId = :id ORDER BY muscle") suspend fun muscles(id: String): List<String>
    @Query("DELETE FROM exercise_muscles WHERE exerciseId = :id") suspend fun clearMuscles(id: String)
    @Upsert suspend fun upsertMuscles(rows: List<ExerciseMuscle>)
    @Query("SELECT substituteId FROM exercise_substitutions WHERE exerciseId = :id") suspend fun substitutes(id: String): List<String>
    @Query("DELETE FROM exercise_substitutions WHERE exerciseId = :id") suspend fun clearSubstitutes(id: String)
    @Upsert suspend fun upsertSubstitutes(rows: List<ExerciseSubstitution>)

    @Query("SELECT * FROM workout_templates ORDER BY name COLLATE NOCASE") fun observeTemplates(): Flow<List<WorkoutTemplate>>
    @Query("SELECT * FROM workout_templates WHERE id = :id") suspend fun template(id: String): WorkoutTemplate?
    @Query("SELECT * FROM workout_templates WHERE importKey = :key") suspend fun templateByImportKey(key: String): WorkoutTemplate?
    @Query("SELECT * FROM template_blocks WHERE templateId = :id ORDER BY position") suspend fun blocks(id: String): List<TemplateBlock>
    @Query("SELECT e.* FROM template_exercises e JOIN template_blocks b ON b.id = e.blockId WHERE b.templateId = :id ORDER BY b.position, e.position")
    suspend fun templateExercises(id: String): List<TemplateExercise>
    @Query("SELECT s.* FROM planned_sets s JOIN template_exercises e ON e.id = s.templateExerciseId JOIN template_blocks b ON b.id = e.blockId WHERE b.templateId = :id ORDER BY s.position")
    suspend fun plannedSets(id: String): List<PlannedSet>
    @Query("SELECT * FROM template_blocks ORDER BY position") fun observeBlocks(): Flow<List<TemplateBlock>>
    @Query("SELECT * FROM template_exercises ORDER BY position") fun observeTemplateExercises(): Flow<List<TemplateExercise>>
    @Query("SELECT * FROM planned_sets ORDER BY position") fun observePlannedSets(): Flow<List<PlannedSet>>
    @Upsert suspend fun upsertTemplate(template: WorkoutTemplate)
    @Query("DELETE FROM template_blocks WHERE templateId = :id") suspend fun clearBlocks(id: String)
    @Insert suspend fun insertBlocks(rows: List<TemplateBlock>)
    @Insert suspend fun insertTemplateExercises(rows: List<TemplateExercise>)
    @Insert suspend fun insertPlannedSets(rows: List<PlannedSet>)
    @Query("DELETE FROM workout_templates WHERE id = :id") suspend fun deleteTemplate(id: String)
}

@Dao
interface ProgramDao {
    @Query("SELECT * FROM programs ORDER BY name COLLATE NOCASE") fun observePrograms(): Flow<List<Program>>
    @Query("SELECT * FROM programs WHERE id = :id") suspend fun program(id: String): Program?
    @Query("SELECT * FROM programs WHERE importKey = :key") suspend fun programByImportKey(key: String): Program?
    @Query("SELECT * FROM program_days ORDER BY dayIndex") fun observeDays(): Flow<List<ProgramDay>>
    @Query("SELECT * FROM program_days WHERE programId = :id ORDER BY dayIndex") suspend fun days(id: String): List<ProgramDay>
    @Upsert suspend fun upsertProgram(program: Program)
    @Query("DELETE FROM programs WHERE id = :id") suspend fun deleteProgram(id: String)
    @Query("DELETE FROM program_days WHERE programId = :id") suspend fun clearDays(id: String)
    @Insert suspend fun insertDays(days: List<ProgramDay>)
    @Query("UPDATE programs SET status = 'INACTIVE', pausedOn = NULL WHERE id != :keep") suspend fun deactivateOthers(keep: String)
    @Query("SELECT * FROM schedule_overrides") fun observeOverrides(): Flow<List<ScheduleOverride>>
    @Upsert suspend fun upsertOverride(row: ScheduleOverride)
    @Query("DELETE FROM schedule_overrides WHERE date = :date") suspend fun clearOverride(date: String)
    @Query("DELETE FROM schedule_overrides WHERE date >= :from") suspend fun clearOverridesFrom(from: String)
    @Query("SELECT * FROM schedule_overrides WHERE date >= :from ORDER BY date") suspend fun overridesFrom(from: String): List<ScheduleOverride>
    @Query("SELECT * FROM programs WHERE status = 'ACTIVE' LIMIT 1") suspend fun active(): Program?
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM workout_sessions WHERE status != 'COMPLETED' ORDER BY startedAt DESC LIMIT 1") fun observeOpen(): Flow<WorkoutSession?>
    @Query("SELECT * FROM workout_sessions WHERE status != 'COMPLETED' ORDER BY startedAt DESC LIMIT 1") suspend fun open(): WorkoutSession?
    @Query("SELECT * FROM workout_sessions WHERE status = 'COMPLETED' ORDER BY startedAt DESC") fun observeCompleted(): Flow<List<WorkoutSession>>
    @Query("SELECT DISTINCT date FROM workout_sessions WHERE easy = 1 AND status = 'COMPLETED'") suspend fun easyDays(): List<String>
    @Query("SELECT * FROM workout_sessions WHERE id = :id") fun observe(id: String): Flow<WorkoutSession?>
    @Query("SELECT * FROM workout_sessions WHERE id = :id") suspend fun session(id: String): WorkoutSession?
    @Query("SELECT * FROM session_exercises WHERE sessionId = :id ORDER BY position") fun observeExercises(id: String): Flow<List<SessionExercise>>
    @Query("SELECT * FROM session_exercises WHERE sessionId = :id ORDER BY position") suspend fun exercises(id: String): List<SessionExercise>
    @Query("SELECT * FROM session_exercises WHERE id = :id") suspend fun exercise(id: String): SessionExercise?
    @Query("SELECT s.* FROM logged_sets s JOIN session_exercises e ON e.id = s.sessionExerciseId WHERE e.sessionId = :id ORDER BY s.position") fun observeSets(id: String): Flow<List<LoggedSet>>
    @Query("SELECT * FROM logged_sets WHERE sessionExerciseId = :id ORDER BY position") suspend fun sets(id: String): List<LoggedSet>
    @Query("SELECT * FROM logged_sets WHERE id = :id") suspend fun set(id: String): LoggedSet?
    @Query("SELECT e.* FROM session_exercises e JOIN workout_sessions w ON w.id = e.sessionId WHERE w.status = 'COMPLETED' ORDER BY e.position") fun observeCompletedExercises(): Flow<List<SessionExercise>>
    @Query("SELECT s.* FROM logged_sets s JOIN session_exercises e ON e.id = s.sessionExerciseId JOIN workout_sessions w ON w.id = e.sessionId WHERE w.status = 'COMPLETED' ORDER BY s.position") fun observeCompletedSets(): Flow<List<LoggedSet>>
    /** Last finished performance with at least one completed set. Easier workouts are left out. */
    @Query("""SELECT e.* FROM session_exercises e JOIN workout_sessions w ON w.id = e.sessionId
        WHERE e.exerciseId = :exerciseId AND w.status = 'COMPLETED' AND w.easy = 0 AND w.id != :excludeSession
        AND EXISTS (SELECT 1 FROM logged_sets s WHERE s.sessionExerciseId = e.id AND s.completedAt IS NOT NULL)
        ORDER BY w.startedAt DESC LIMIT 1""")
    suspend fun lastPerformance(exerciseId: String, excludeSession: String): SessionExercise?
    /** Newest first. An exercise that appears twice in a workout gives two rows. */
    @Query("""SELECT e.* FROM session_exercises e JOIN workout_sessions w ON w.id = e.sessionId
        WHERE e.exerciseId = :exerciseId AND w.status = 'COMPLETED' AND w.easy = 0 AND w.id != :excludeSession
        AND EXISTS (SELECT 1 FROM logged_sets s WHERE s.sessionExerciseId = e.id AND s.completedAt IS NOT NULL)
        ORDER BY w.startedAt DESC, e.position LIMIT :limit""")
    suspend fun performances(exerciseId: String, excludeSession: String, limit: Int): List<SessionExercise>
    /** True when a set of this exercise hurt in an easier workout that started after [after]. */
    @Query("""SELECT EXISTS(SELECT 1 FROM logged_sets s JOIN session_exercises e ON e.id = s.sessionExerciseId JOIN workout_sessions w ON w.id = e.sessionId
        WHERE e.exerciseId = :exerciseId AND w.status = 'COMPLETED' AND w.easy = 1 AND w.id != :excludeSession AND w.startedAt > :after AND s.hurt = 1)""")
    suspend fun hurtSince(exerciseId: String, excludeSession: String, after: Long): Boolean
    @Upsert suspend fun upsertSession(session: WorkoutSession)
    @Upsert suspend fun upsertExercise(exercise: SessionExercise)
    @Insert suspend fun insertExercises(rows: List<SessionExercise>)
    @Upsert suspend fun upsertSet(set: LoggedSet)
    @Insert suspend fun insertSets(rows: List<LoggedSet>)
    @Query("DELETE FROM logged_sets WHERE id = :id") suspend fun deleteSet(id: String)
    @Query("DELETE FROM logged_sets WHERE sessionExerciseId = :id AND completedAt IS NULL") suspend fun deleteOpenSets(id: String)
    @Query("DELETE FROM session_exercises WHERE id = :id") suspend fun deleteExercise(id: String)
    @Query("DELETE FROM workout_sessions WHERE id = :id") suspend fun deleteSession(id: String)
}

/** Time off, minimum days, goals, season tests and recovery plans. */
@Dao
interface CareDao {
    @Query("SELECT * FROM pauses ORDER BY started DESC") fun observePauses(): Flow<List<Pause>>
    @Query("SELECT * FROM pauses WHERE ended IS NULL") suspend fun openPauses(): List<Pause>
    @Upsert suspend fun upsertPause(row: Pause)
    @Query("DELETE FROM pauses WHERE id = :id") suspend fun deletePause(id: String)

    @Query("SELECT * FROM minimum_days ORDER BY date") fun observeMinimumDays(): Flow<List<MinimumDay>>
    @Upsert suspend fun upsertMinimumDay(row: MinimumDay)
    @Query("DELETE FROM minimum_days WHERE date = :date") suspend fun deleteMinimumDay(date: String)

    @Query("SELECT * FROM goals ORDER BY due") fun observeGoals(): Flow<List<Goal>>
    @Upsert suspend fun upsertGoal(row: Goal)
    @Query("DELETE FROM goals WHERE id = :id") suspend fun deleteGoal(id: String)

    @Query("SELECT * FROM season_tests") fun observeTests(): Flow<List<SeasonTest>>
    @Upsert suspend fun upsertTest(row: SeasonTest)
    @Query("DELETE FROM season_tests WHERE activityId = :activityId AND seasonStart = :seasonStart AND point = :point") suspend fun deleteTest(activityId: String, seasonStart: String, point: TestPoint)

    @Query("SELECT * FROM recovery_plans ORDER BY name COLLATE NOCASE") fun observePlans(): Flow<List<RecoveryPlan>>
    @Query("SELECT * FROM recovery_stages ORDER BY position") fun observeStages(): Flow<List<RecoveryStage>>
    @Query("SELECT * FROM recovery_plans WHERE id = :id") suspend fun plan(id: String): RecoveryPlan?
    @Query("SELECT * FROM recovery_plans WHERE importKey = :key") suspend fun planByImportKey(key: String): RecoveryPlan?
    @Query("SELECT * FROM recovery_stages WHERE planId = :id ORDER BY position") suspend fun stages(id: String): List<RecoveryStage>
    @Upsert suspend fun upsertPlan(row: RecoveryPlan)
    @Query("DELETE FROM recovery_plans WHERE id = :id") suspend fun deletePlan(id: String)
    @Query("DELETE FROM recovery_stages WHERE planId = :id") suspend fun clearStages(id: String)
    @Insert suspend fun insertStages(rows: List<RecoveryStage>)
}

@Dao
interface PresetDao {
    @Query("SELECT * FROM presets ORDER BY name COLLATE NOCASE") fun observeAll(): Flow<List<Preset>>
    @Query("SELECT * FROM presets WHERE id = :id") suspend fun byId(id: String): Preset?
    @Query("SELECT * FROM presets WHERE importKey = :key") suspend fun byImportKey(key: String): Preset?
    @Upsert suspend fun upsert(preset: Preset)
    @Query("DELETE FROM presets WHERE id = :id") suspend fun delete(id: String)
}

@Dao
interface MiscDao {
    @Query("SELECT * FROM body_metrics ORDER BY date DESC") fun observeMetrics(): Flow<List<BodyMetric>>
    @Upsert suspend fun upsertMetric(metric: BodyMetric)
    @Query("DELETE FROM body_metrics WHERE id = :id") suspend fun deleteMetric(id: String)
    @Query("SELECT * FROM body_metrics WHERE type = :type ORDER BY date DESC LIMIT 1") suspend fun latestMetric(type: String): BodyMetric?

    @Query("SELECT * FROM injuries ORDER BY healed IS NOT NULL, started DESC") fun observeInjuries(): Flow<List<Injury>>
    @Query("SELECT * FROM injuries") suspend fun injuries(): List<Injury>
    @Upsert suspend fun upsertInjury(injury: Injury)
    @Query("DELETE FROM injuries WHERE id = :id") suspend fun deleteInjury(id: String)

    @Query("SELECT * FROM widget_configs WHERE appWidgetId = :id") fun observeWidget(id: Int): Flow<WidgetConfig?>
    @Query("SELECT * FROM widget_configs WHERE appWidgetId = :id") suspend fun widget(id: Int): WidgetConfig?
    @Query("SELECT * FROM widget_activities WHERE appWidgetId = :id ORDER BY position") fun observeWidgetActivities(id: Int): Flow<List<WidgetActivity>>
    @Query("SELECT * FROM widget_activities WHERE appWidgetId = :id ORDER BY position") suspend fun widgetActivities(id: Int): List<WidgetActivity>
    @Upsert suspend fun upsertWidget(config: WidgetConfig)
    @Query("DELETE FROM widget_activities WHERE appWidgetId = :id") suspend fun clearWidgetActivities(id: Int)
    @Insert suspend fun insertWidgetActivities(rows: List<WidgetActivity>)
    @Query("DELETE FROM widget_configs WHERE appWidgetId = :id") suspend fun deleteWidget(id: Int)

    @Insert suspend fun insertBatch(batch: ImportBatch)
    @Insert suspend fun insertItems(items: List<ImportItem>)
    @Query("SELECT i.* FROM import_items i JOIN import_batches b ON b.id = i.batchId WHERE i.kind = :kind AND i.importKey = :key ORDER BY b.importedAt DESC LIMIT 1")
    suspend fun lastImport(kind: String, key: String): ImportItem?
}

@Dao
interface QuoteDao {
    @Query("SELECT * FROM quote_days WHERE date = :date ORDER BY position") fun observeDay(date: String): Flow<List<QuoteDay>>
    @Query("SELECT * FROM quote_days ORDER BY date DESC, position DESC") fun observeDays(): Flow<List<QuoteDay>>
    @Query("SELECT * FROM quote_days") suspend fun days(): List<QuoteDay>
    @Upsert suspend fun upsertDay(day: QuoteDay)
    @Query("SELECT * FROM favorite_quotes ORDER BY addedAt DESC") fun observeFavorites(): Flow<List<FavoriteQuote>>
    @Upsert suspend fun addFavorite(row: FavoriteQuote)
    @Query("DELETE FROM favorite_quotes WHERE quoteId = :id") suspend fun removeFavorite(id: String)
}
