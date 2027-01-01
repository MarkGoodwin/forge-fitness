package dev.forge.fitness.data.db

import androidx.room.*

/** Whole-table reads and writes for backup and restore. Order follows the foreign keys: parents first. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM exercises") suspend fun exercises(): List<Exercise>
    @Insert suspend fun insertExercise(rows: List<Exercise>)
    @Query("SELECT * FROM exercise_muscles") suspend fun exerciseMuscles(): List<ExerciseMuscle>
    @Insert suspend fun insertExerciseMuscle(rows: List<ExerciseMuscle>)
    @Query("SELECT * FROM exercise_substitutions") suspend fun exerciseSubstitutions(): List<ExerciseSubstitution>
    @Insert suspend fun insertExerciseSubstitution(rows: List<ExerciseSubstitution>)
    @Query("SELECT * FROM workout_templates") suspend fun workoutTemplates(): List<WorkoutTemplate>
    @Insert suspend fun insertWorkoutTemplate(rows: List<WorkoutTemplate>)
    @Query("SELECT * FROM template_blocks") suspend fun templateBlocks(): List<TemplateBlock>
    @Insert suspend fun insertTemplateBlock(rows: List<TemplateBlock>)
    @Query("SELECT * FROM template_exercises") suspend fun templateExercises(): List<TemplateExercise>
    @Insert suspend fun insertTemplateExercise(rows: List<TemplateExercise>)
    @Query("SELECT * FROM planned_sets") suspend fun plannedSets(): List<PlannedSet>
    @Insert suspend fun insertPlannedSet(rows: List<PlannedSet>)
    @Query("SELECT * FROM programs") suspend fun programs(): List<Program>
    @Insert suspend fun insertProgram(rows: List<Program>)
    @Query("SELECT * FROM program_days") suspend fun programDays(): List<ProgramDay>
    @Insert suspend fun insertProgramDay(rows: List<ProgramDay>)
    @Query("SELECT * FROM schedule_overrides") suspend fun scheduleOverrides(): List<ScheduleOverride>
    @Insert suspend fun insertScheduleOverride(rows: List<ScheduleOverride>)
    @Query("SELECT * FROM workout_sessions") suspend fun workoutSessions(): List<WorkoutSession>
    @Insert suspend fun insertWorkoutSession(rows: List<WorkoutSession>)
    @Query("SELECT * FROM session_exercises") suspend fun sessionExercises(): List<SessionExercise>
    @Insert suspend fun insertSessionExercise(rows: List<SessionExercise>)
    @Query("SELECT * FROM logged_sets") suspend fun loggedSets(): List<LoggedSet>
    @Insert suspend fun insertLoggedSet(rows: List<LoggedSet>)
    @Query("SELECT * FROM activities") suspend fun activities(): List<Activity>
    @Insert suspend fun insertActivity(rows: List<Activity>)
    @Query("SELECT * FROM activity_schedules") suspend fun activitySchedules(): List<ActivitySchedule>
    @Insert suspend fun insertActivitySchedule(rows: List<ActivitySchedule>)
    @Query("SELECT * FROM activity_records") suspend fun activityRecords(): List<ActivityRecord>
    @Insert suspend fun insertActivityRecord(rows: List<ActivityRecord>)
    @Query("SELECT * FROM presets") suspend fun presets(): List<Preset>
    @Insert suspend fun insertPreset(rows: List<Preset>)
    @Query("SELECT * FROM body_metrics") suspend fun bodyMetrics(): List<BodyMetric>
    @Insert suspend fun insertBodyMetric(rows: List<BodyMetric>)
    @Query("SELECT * FROM injuries") suspend fun injuries(): List<Injury>
    @Insert suspend fun insertInjury(rows: List<Injury>)
    @Query("SELECT * FROM pauses") suspend fun pauses(): List<Pause>
    @Insert suspend fun insertPause(rows: List<Pause>)
    @Query("SELECT * FROM minimum_days") suspend fun minimumDays(): List<MinimumDay>
    @Insert suspend fun insertMinimumDay(rows: List<MinimumDay>)
    @Query("SELECT * FROM goals") suspend fun goals(): List<Goal>
    @Insert suspend fun insertGoal(rows: List<Goal>)
    @Query("SELECT * FROM season_tests") suspend fun seasonTests(): List<SeasonTest>
    @Insert suspend fun insertSeasonTest(rows: List<SeasonTest>)
    @Query("SELECT * FROM recovery_plans") suspend fun recoveryPlans(): List<RecoveryPlan>
    @Insert suspend fun insertRecoveryPlan(rows: List<RecoveryPlan>)
    @Query("SELECT * FROM recovery_stages") suspend fun recoveryStages(): List<RecoveryStage>
    @Insert suspend fun insertRecoveryStage(rows: List<RecoveryStage>)
    @Query("SELECT * FROM quote_days") suspend fun quoteDays(): List<QuoteDay>
    @Insert suspend fun insertQuoteDay(rows: List<QuoteDay>)
    @Query("SELECT * FROM favorite_quotes") suspend fun favoriteQuotes(): List<FavoriteQuote>
    @Insert suspend fun insertFavoriteQuote(rows: List<FavoriteQuote>)
    @Query("SELECT * FROM import_batches") suspend fun importBatches(): List<ImportBatch>
    @Insert suspend fun insertImportBatch(rows: List<ImportBatch>)
    @Query("SELECT * FROM import_items") suspend fun importItems(): List<ImportItem>
    @Insert suspend fun insertImportItem(rows: List<ImportItem>)
    @Query("SELECT * FROM widget_configs") suspend fun widgetConfigs(): List<WidgetConfig>
    @Query("SELECT * FROM widget_activities") suspend fun widgetActivities(): List<WidgetActivity>
    @Insert suspend fun insertWidgetActivity(rows: List<WidgetActivity>)
}
