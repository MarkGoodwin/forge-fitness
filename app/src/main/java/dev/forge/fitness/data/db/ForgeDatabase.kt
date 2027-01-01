package dev.forge.fitness.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    version = 8,
    exportSchema = true,
    entities = [
        Exercise::class, ExerciseMuscle::class, ExerciseSubstitution::class,
        WorkoutTemplate::class, TemplateBlock::class, TemplateExercise::class, PlannedSet::class,
        Program::class, ProgramDay::class, ScheduleOverride::class,
        WorkoutSession::class, SessionExercise::class, LoggedSet::class,
        Activity::class, ActivitySchedule::class, ActivityRecord::class, Preset::class,
        BodyMetric::class, Injury::class, WidgetConfig::class, WidgetActivity::class,
        ImportBatch::class, ImportItem::class,
        Pause::class, MinimumDay::class, Goal::class, SeasonTest::class, RecoveryPlan::class, RecoveryStage::class,
        QuoteDay::class, FavoriteQuote::class,
    ],
)
abstract class ForgeDatabase : RoomDatabase() {
    abstract fun activities(): ActivityDao
    abstract fun library(): LibraryDao
    abstract fun programs(): ProgramDao
    abstract fun sessions(): SessionDao
    abstract fun presets(): PresetDao
    abstract fun misc(): MiscDao
    abstract fun care(): CareDao
    abstract fun quotes(): QuoteDao
    abstract fun backup(): BackupDao

    companion object {
        const val NAME = "forge.db"

        private val TO_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE activities ADD COLUMN workoutIds TEXT NOT NULL DEFAULT ''")
        }
        private val TO_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE activity_schedules ADD COLUMN seasonStart TEXT")
                db.execSQL("ALTER TABLE activity_schedules ADD COLUMN seasonDays INTEGER")
            }
        }
        private val TO_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE exercises ADD COLUMN stepWeight REAL")
                db.execSQL("ALTER TABLE exercises ADD COLUMN stepUnit TEXT")
                db.execSQL("ALTER TABLE session_exercises ADD COLUMN planSets TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS `presets` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `programId` TEXT, `activityIds` TEXT NOT NULL, `importKey` TEXT, PRIMARY KEY(`id`), FOREIGN KEY(`programId`) REFERENCES `programs`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_presets_programId` ON `presets` (`programId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_presets_importKey` ON `presets` (`importKey`)")
            }
        }
        private val TO_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workout_sessions ADD COLUMN easy INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `injuries` (`id` TEXT NOT NULL, `area` TEXT NOT NULL, `started` TEXT NOT NULL, `healed` TEXT, `notes` TEXT NOT NULL, PRIMARY KEY(`id`))")
            }
        }
        private val TO_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE exercises ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE workout_sessions ADD COLUMN level TEXT")
                db.execSQL("ALTER TABLE workout_sessions ADD COLUMN finished_all INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE workout_sessions ADD COLUMN shortTo INTEGER")
                db.execSQL("ALTER TABLE logged_sets ADD COLUMN hurt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE injuries ADD COLUMN planId TEXT")
                db.execSQL("ALTER TABLE session_exercises ADD COLUMN workSec INTEGER")
                db.execSQL("ALTER TABLE session_exercises ADD COLUMN intervalSec INTEGER")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pauses` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `started` TEXT NOT NULL, `ended` TEXT, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `minimum_days` (`date` TEXT NOT NULL, `activityId` TEXT NOT NULL, PRIMARY KEY(`date`), FOREIGN KEY(`activityId`) REFERENCES `activities`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_minimum_days_activityId` ON `minimum_days` (`activityId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `exerciseId` TEXT, `target` REAL NOT NULL, `unit` TEXT, `due` TEXT NOT NULL, `created` TEXT NOT NULL, `start` REAL, PRIMARY KEY(`id`), FOREIGN KEY(`exerciseId`) REFERENCES `exercises`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_goals_exerciseId` ON `goals` (`exerciseId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `season_tests` (`activityId` TEXT NOT NULL, `seasonStart` TEXT NOT NULL, `point` TEXT NOT NULL, `amount` REAL NOT NULL, `unit` TEXT NOT NULL, `date` TEXT NOT NULL, PRIMARY KEY(`activityId`, `seasonStart`, `point`), FOREIGN KEY(`activityId`) REFERENCES `activities`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE TABLE IF NOT EXISTS `recovery_plans` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `area` TEXT NOT NULL, `notes` TEXT NOT NULL, `importKey` TEXT, PRIMARY KEY(`id`))")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recovery_plans_importKey` ON `recovery_plans` (`importKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `recovery_stages` (`id` TEXT NOT NULL, `planId` TEXT NOT NULL, `position` INTEGER NOT NULL, `templateId` TEXT NOT NULL, `sessions` INTEGER NOT NULL, `notes` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`planId`) REFERENCES `recovery_plans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`templateId`) REFERENCES `workout_templates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovery_stages_planId` ON `recovery_stages` (`planId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovery_stages_templateId` ON `recovery_stages` (`templateId`)")
            }
        }
        private val TO_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `quote_days` (`date` TEXT NOT NULL, `quoteId` TEXT NOT NULL, PRIMARY KEY(`date`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `favorite_quotes` (`quoteId` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`quoteId`))")
            }
        }
        private val TO_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE `quote_days_new` (`date` TEXT NOT NULL, `quoteId` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`date`, `position`))")
                db.execSQL("INSERT INTO quote_days_new (date, quoteId, position) SELECT date, quoteId, 0 FROM quote_days")
                db.execSQL("DROP TABLE quote_days")
                db.execSQL("ALTER TABLE quote_days_new RENAME TO quote_days")
            }
        }
        val MIGRATIONS = arrayOf<Migration>(TO_2, TO_3, TO_4, TO_5, TO_6, TO_7, TO_8)

        // No destructive fallback, on purpose: a missing migration must fail loudly, not erase history.
        fun open(context: Context): ForgeDatabase =
            Room.databaseBuilder(context, ForgeDatabase::class.java, NAME).addMigrations(*MIGRATIONS).build()
    }
}
