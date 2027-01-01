package dev.forge.fitness.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

// Dates are ISO-8601 local dates (yyyy-MM-dd): they sort correctly as text and never shift with
// the time zone. Instants are epoch milliseconds. Rows are @Serializable because the JSON backup
// writes them directly.

enum class Tracking { WEIGHT_REPS, REPS, DURATION, WEIGHT_DURATION, DISTANCE }
enum class BlockType { STRAIGHT, SUPERSET, CIRCUIT, INTERVAL }
enum class SetType { WARMUP, WORKING, DROP }
enum class WeightUnit { LB, KG }
enum class ProgramMode { WEEKLY, ROTATING }
enum class ProgramStatus { ACTIVE, PAUSED, INACTIVE }
enum class SessionStatus { ACTIVE, PAUSED, COMPLETED }
enum class ActivityTracking { BOOLEAN, COUNTER, DURATION, NUMERIC }
enum class ScheduleType { DAYS, DATES }
enum class RecordStatus { PARTIAL, DONE, SKIPPED }

// ---------- Exercise library ----------

@Serializable
@Entity(tableName = "exercises", indices = [Index("nameKey", unique = true), Index("primaryMuscle")])
data class Exercise(
    @PrimaryKey val id: String = newId(),
    val name: String,
    /** Lower-cased, punctuation-free name. Blocks accidental duplicates. */
    val nameKey: String,
    val primaryMuscle: String,
    val equipment: String = "",
    val category: String = "Strength",
    val instructions: String = "",
    val notes: String = "",
    val defaultRestSec: Int? = null,
    val tracking: Tracking = Tracking.WEIGHT_REPS,
    val perSide: Boolean = false,
    val archived: Boolean = false,
    val sourceRef: String = "",
    /** How much weight to add when every rep was done. Null uses the default for the exercise. */
    val stepWeight: Double? = null,
    val stepUnit: WeightUnit? = null,
    /** Listed first when you pick an exercise. */
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
)

@Serializable
@Entity(
    tableName = "exercise_muscles", primaryKeys = ["exerciseId", "muscle"],
    foreignKeys = [ForeignKey(Exercise::class, ["id"], ["exerciseId"], onDelete = ForeignKey.CASCADE)],
)
data class ExerciseMuscle(val exerciseId: String, val muscle: String)

@Serializable
@Entity(
    tableName = "exercise_substitutions", primaryKeys = ["exerciseId", "substituteId"],
    foreignKeys = [
        ForeignKey(Exercise::class, ["id"], ["exerciseId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Exercise::class, ["id"], ["substituteId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("substituteId")],
)
data class ExerciseSubstitution(val exerciseId: String, val substituteId: String)

// ---------- Templates ----------

@Serializable
@Entity(tableName = "workout_templates", indices = [Index("importKey", unique = true)])
data class WorkoutTemplate(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val category: String = "Strength",
    val notes: String = "",
    val archived: Boolean = false,
    val importKey: String? = null,
    val sourceRef: String = "",
    val updatedAt: Long = 0,
)

@Serializable
@Entity(
    tableName = "template_blocks",
    foreignKeys = [ForeignKey(WorkoutTemplate::class, ["id"], ["templateId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("templateId")],
)
data class TemplateBlock(
    @PrimaryKey val id: String = newId(),
    val templateId: String,
    val position: Int,
    val type: BlockType = BlockType.STRAIGHT,
    val label: String = "",
    val rounds: Int? = null,
    val workSec: Int? = null,
    val restSec: Int? = null,
    /** Start a set every N seconds. */
    val intervalSec: Int? = null,
    val timeCapSec: Int? = null,
    val notes: String = "",
)

@Serializable
@Entity(
    tableName = "template_exercises",
    foreignKeys = [
        ForeignKey(TemplateBlock::class, ["id"], ["blockId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Exercise::class, ["id"], ["exerciseId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("blockId"), Index("exerciseId")],
)
data class TemplateExercise(
    @PrimaryKey val id: String = newId(),
    val blockId: String,
    val exerciseId: String,
    val position: Int,
    val restSec: Int? = null,
    val notes: String = "",
    val progression: String = "",
)

@Serializable
@Entity(
    tableName = "planned_sets",
    foreignKeys = [ForeignKey(TemplateExercise::class, ["id"], ["templateExerciseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("templateExerciseId")],
)
data class PlannedSet(
    @PrimaryKey val id: String = newId(),
    val templateExerciseId: String,
    val position: Int,
    val type: SetType = SetType.WORKING,
    val repMin: Int? = null,
    val repMax: Int? = null,
    /** "5+" is repMin = 5 with toFailure. */
    val toFailure: Boolean = false,
    val durationSec: Int? = null,
    val distanceM: Double? = null,
    val weight: Double? = null,
    val unit: WeightUnit? = null,
    val rpe: Double? = null,
)

// ---------- Programs ----------

@Serializable
@Entity(tableName = "programs", indices = [Index("importKey", unique = true), Index("status")])
data class Program(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val description: String = "",
    val mode: ProgramMode = ProgramMode.WEEKLY,
    val status: ProgramStatus = ProgramStatus.INACTIVE,
    /** Rotation day 0 falls on this date. */
    val startDate: String? = null,
    /** Set while paused, so a rotation resumes on the same day of its cycle. */
    val pausedOn: String? = null,
    val lengthDays: Int? = null,
    val importKey: String? = null,
    val sourceRef: String = "",
)

@Serializable
@Entity(
    tableName = "program_days",
    foreignKeys = [
        ForeignKey(Program::class, ["id"], ["programId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(WorkoutTemplate::class, ["id"], ["templateId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("programId", "dayIndex", unique = true), Index("templateId")],
)
data class ProgramDay(
    @PrimaryKey val id: String = newId(),
    val programId: String,
    /** Weekly: 0 = Monday … 6 = Sunday. Rotating: 0-based place in the cycle. */
    val dayIndex: Int,
    /** Null means rest. */
    val templateId: String? = null,
    val label: String = "",
)

/** A one-date change to the plan: another workout, a rest day, or a moved workout. */
@Serializable
@Entity(
    tableName = "schedule_overrides",
    foreignKeys = [ForeignKey(WorkoutTemplate::class, ["id"], ["templateId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("templateId")],
)
data class ScheduleOverride(
    @PrimaryKey val date: String,
    /** Null means rest. */
    val templateId: String? = null,
    val movedFrom: String? = null,
)

// ---------- Logged workouts: copies, never live links to templates ----------

@Serializable
@Entity(
    tableName = "workout_sessions",
    foreignKeys = [
        ForeignKey(WorkoutTemplate::class, ["id"], ["templateId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(Program::class, ["id"], ["programId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("templateId"), Index("programId"), Index("date"), Index("status")],
)
data class WorkoutSession(
    @PrimaryKey val id: String = newId(),
    val templateId: String? = null,
    val programId: String? = null,
    val name: String,
    val programName: String = "",
    val date: String,
    val zoneId: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val pausedAt: Long? = null,
    val pausedTotalMs: Long = 0,
    val status: SessionStatus = SessionStatus.ACTIVE,
    val notes: String = "",
    val restEndsAt: Long? = null,
    val restTotalSec: Int? = null,
    /** Started as "not feeling it today". Such workouts never change suggested weights. */
    @ColumnInfo(defaultValue = "0") val easy: Boolean = false,
    /** The level a daily was fitted to when it started. Null for other workouts and older ones. */
    val level: Level? = null,
    /** Every planned set was done, with at least the planned reps or time. */
    @ColumnInfo(name = "finished_all", defaultValue = "0") val full: Boolean = false,
    /** Shortened at the start to about this many minutes. */
    val shortTo: Int? = null,
)

@Serializable
@Entity(
    tableName = "session_exercises",
    foreignKeys = [
        ForeignKey(WorkoutSession::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Exercise::class, ["id"], ["exerciseId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("sessionId"), Index("exerciseId")],
)
data class SessionExercise(
    @PrimaryKey val id: String = newId(),
    val sessionId: String,
    val exerciseId: String? = null,
    val position: Int,
    val name: String,
    val primaryMuscle: String = "",
    val secondaryMuscles: String = "",
    val tracking: Tracking = Tracking.WEIGHT_REPS,
    val perSide: Boolean = false,
    /** Exercises sharing a groupId form one superset or circuit. */
    val groupId: String? = null,
    val groupType: BlockType = BlockType.STRAIGHT,
    val groupLabel: String = "",
    val restSec: Int? = null,
    val planNotes: String = "",
    val notes: String = "",
    val skipped: Boolean = false,
    val substitutedFor: String = "",
    /** Planned sets per rep target when the workout ended, such as "5-5:5". Empty for workouts from before version 1.3. */
    @ColumnInfo(defaultValue = "") val planSets: String = "",
    /** The group's timing, copied from the template for the countdown: seconds of work, and a new set every so many seconds. */
    val workSec: Int? = null,
    val intervalSec: Int? = null,
)

@Serializable
@Entity(
    tableName = "logged_sets",
    foreignKeys = [ForeignKey(SessionExercise::class, ["id"], ["sessionExerciseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionExerciseId")],
)
data class LoggedSet(
    @PrimaryKey val id: String = newId(),
    val sessionExerciseId: String,
    val position: Int,
    val type: SetType = SetType.WORKING,
    val planRepMin: Int? = null,
    val planRepMax: Int? = null,
    val planToFailure: Boolean = false,
    val planDurationSec: Int? = null,
    val planDistanceM: Double? = null,
    val planRpe: Double? = null,
    val weight: Double? = null,
    val unit: WeightUnit = WeightUnit.LB,
    val reps: Int? = null,
    val durationSec: Int? = null,
    val distanceM: Double? = null,
    val rpe: Double? = null,
    val rir: Int? = null,
    /** Null until the set is checked off. */
    val completedAt: Long? = null,
    /** Marked "that hurt". The next suggested weight is no higher. */
    @ColumnInfo(defaultValue = "0") val hurt: Boolean = false,
)

// ---------- Daily activities ----------

@Serializable
@Entity(tableName = "activities", indices = [Index("importKey", unique = true)])
data class Activity(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val description: String = "",
    val icon: String = "check",
    val category: String = "General",
    val color: Int? = null,
    val position: Int = 0,
    val archived: Boolean = false,
    val tracking: ActivityTracking = ActivityTracking.BOOLEAN,
    val unitLabel: String = "",
    val increment: Double = 1.0,
    val showOnWidget: Boolean = true,
    /** Shown on widgets instead of the name, for anything private. */
    val widgetLabel: String = "",
    /** Finishing a workout offers to complete this activity. */
    val linkedToWorkout: Boolean = false,
    val importKey: String? = null,
    /** Template ids separated by spaces. Finishing any of them completes this activity. The first one is started from the checklist. */
    @ColumnInfo(defaultValue = "") val workoutIds: String = "",
) { val workouts get() = workoutIds.split(' ').filter { it.isNotEmpty() } }

/** The newest row with effectiveFrom <= date applies, so edits never rewrite past days. */
@Serializable
@Entity(
    tableName = "activity_schedules",
    foreignKeys = [ForeignKey(Activity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("activityId", "effectiveFrom", unique = true)],
)
data class ActivitySchedule(
    @PrimaryKey val id: String = newId(),
    val activityId: String,
    val effectiveFrom: String,
    val type: ScheduleType = ScheduleType.DAYS,
    /** Bit 0 = Monday … bit 6 = Sunday. Zero means not scheduled. */
    val daysMask: Int = 127,
    /** Comma-separated ISO dates when type is DATES. */
    val dates: String = "",
    val target: Double? = null,
    /** A season runs for a fixed number of days from its start. After that the activity is no longer scheduled. */
    val seasonStart: String? = null,
    val seasonDays: Int? = null,
)

@Serializable
@Entity(
    tableName = "activity_records",
    foreignKeys = [
        ForeignKey(Activity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(WorkoutSession::class, ["id"], ["sessionId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("activityId", "date", unique = true), Index("date"), Index("sessionId")],
)
data class ActivityRecord(
    @PrimaryKey val id: String = newId(),
    val activityId: String,
    val date: String,
    @ColumnInfo(name = "amount") val value: Double = 0.0,
    val status: RecordStatus = RecordStatus.DONE,
    val target: Double? = null,
    val updatedAt: Long,
    val zoneId: String,
    val sessionId: String? = null,
)

/** A main program and a few dailies that are switched on together. */
@Serializable
@Entity(
    tableName = "presets",
    foreignKeys = [ForeignKey(Program::class, ["id"], ["programId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("programId"), Index("importKey", unique = true)],
)
data class Preset(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val description: String = "",
    /** Null leaves the current program alone. */
    val programId: String? = null,
    /** Activity ids separated by spaces. Ids of deleted activities are ignored. */
    val activityIds: String = "",
    val importKey: String? = null,
) { val activities get() = activityIds.split(' ').filter { it.isNotEmpty() } }

// ---------- Body metrics, widgets, imports ----------

@Serializable
@Entity(tableName = "body_metrics", indices = [Index("type", "date")])
data class BodyMetric(
    @PrimaryKey val id: String = newId(),
    val type: String,
    val date: String,
    @ColumnInfo(name = "amount") val value: Double,
    val unit: String,
    val notes: String = "",
)

/** How hard the dailies are. INTERMEDIATE is the plan as written. */
enum class Level { BEGINNER, INTERMEDIATE, ADVANCED }

/** One entry in the injury history. [healed] is null while it still hurts. */
@Serializable
@Entity(tableName = "injuries")
data class Injury(
    @PrimaryKey val id: String = newId(),
    /** Name of a domain Area. Unknown names are kept and ignored. */
    val area: String,
    val started: String,
    val healed: String? = null,
    val notes: String = "",
    /** The recovery plan being followed, if any. An id that no longer exists counts as none. */
    val planId: String? = null,
)

enum class PauseKind { VACATION, SICK }

/** Time off that holds the streak, like an injury does. [ended] is the first normal day again, or null while it lasts. */
@Serializable
@Entity(tableName = "pauses")
data class Pause(@PrimaryKey val id: String = newId(), val kind: PauseKind, val started: String, val ended: String? = null)

/** A bad day on which finishing one chosen activity keeps the streak. */
@Serializable
@Entity(
    tableName = "minimum_days",
    foreignKeys = [ForeignKey(Activity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("activityId")],
)
data class MinimumDay(@PrimaryKey val date: String, val activityId: String)

enum class GoalKind { WEIGHT, REPS, SECONDS, BODY_WEIGHT }

/** Something to reach by a date, such as "bench 225 lb by June 1". Whether it is reached is worked out from the workouts. */
@Serializable
@Entity(
    tableName = "goals",
    foreignKeys = [ForeignKey(Exercise::class, ["id"], ["exerciseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("exerciseId")],
)
data class Goal(
    @PrimaryKey val id: String = newId(),
    val kind: GoalKind,
    /** Null only for body weight. */
    val exerciseId: String? = null,
    val target: Double,
    /** Only for weights. */
    val unit: WeightUnit? = null,
    val due: String,
    val created: String,
    /** Where it stood when the goal was made, in the same unit. Null when there was no record. */
    val start: Double? = null,
)

enum class TestPoint { START, END }

/** A maximum test at the start or the end of a season, such as the most push-ups in one go. */
@Serializable
@Entity(
    tableName = "season_tests", primaryKeys = ["activityId", "seasonStart", "point"],
    foreignKeys = [ForeignKey(Activity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)],
)
data class SeasonTest(
    val activityId: String,
    val seasonStart: String,
    val point: TestPoint,
    @ColumnInfo(name = "amount") val value: Double,
    /** "reps" or "sec". */
    val unit: String,
    val date: String,
)

/** Light work for an injury that builds back up. The user writes it or imports it. */
@Serializable
@Entity(tableName = "recovery_plans", indices = [Index("importKey", unique = true)])
data class RecoveryPlan(
    @PrimaryKey val id: String = newId(),
    val name: String,
    /** Name of a domain Area. */
    val area: String,
    val notes: String = "",
    val importKey: String? = null,
)

/** One step of a plan: a workout, and how many times to do it without pain before the next step. */
@Serializable
@Entity(
    tableName = "recovery_stages",
    foreignKeys = [
        ForeignKey(RecoveryPlan::class, ["id"], ["planId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(WorkoutTemplate::class, ["id"], ["templateId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("planId"), Index("templateId")],
)
data class RecoveryStage(@PrimaryKey val id: String = newId(), val planId: String, val position: Int, val templateId: String, val sessions: Int = 3, val notes: String = "")

@Serializable
@Entity(tableName = "widget_configs")
data class WidgetConfig(
    @PrimaryKey val appWidgetId: Int,
    /** False until the user picks: show every activity marked for widgets. */
    val customSelection: Boolean = false,
    val showWorkout: Boolean = true,
)

@Serializable
@Entity(
    tableName = "widget_activities", primaryKeys = ["appWidgetId", "activityId"],
    foreignKeys = [
        ForeignKey(WidgetConfig::class, ["appWidgetId"], ["appWidgetId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Activity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("activityId")],
)
data class WidgetActivity(val appWidgetId: Int, val activityId: String, val position: Int)

@Serializable
@Entity(tableName = "import_batches")
data class ImportBatch(
    @PrimaryKey val id: String = newId(),
    val fileName: String,
    val schemaVersion: Int,
    val importedAt: Long,
)

@Serializable
@Entity(
    tableName = "import_items",
    foreignKeys = [ForeignKey(ImportBatch::class, ["id"], ["batchId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("batchId"), Index("importKey")],
)
data class ImportItem(
    @PrimaryKey val id: String = newId(),
    val batchId: String,
    val kind: String,
    val importKey: String,
    val localId: String,
    /** Hash of the imported content, to tell unchanged from changed next time. */
    val contentHash: String,
)

/** A quote shown on one day. Position 0 is the quote of the day, and the ones you paged to come after it. Quotes themselves are in `assets/forge_quotes.json`. */
@Serializable
@Entity(tableName = "quote_days", primaryKeys = ["date", "position"])
data class QuoteDay(val date: String, val quoteId: String, val position: Int = 0)

@Serializable
@Entity(tableName = "favorite_quotes")
data class FavoriteQuote(@PrimaryKey val quoteId: String, val addedAt: Long)
