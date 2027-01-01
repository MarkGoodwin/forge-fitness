package dev.forge.fitness

import android.app.Application
import dev.forge.fitness.data.SettingsStore
import dev.forge.fitness.data.db.ForgeDatabase
import dev.forge.fitness.data.repo.*
import androidx.glance.appwidget.updateAll
import dev.forge.fitness.domain.Recovery
import dev.forge.fitness.domain.RecoveryNow
import dev.forge.fitness.data.transfer.*
import dev.forge.fitness.system.*
import dev.forge.fitness.widget.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate

/** What just happened, and how to take it back. */
class Undo(val text: String, val back: suspend () -> Unit)

/** Holds the app's single instances. A single-user app needs no injection framework. */
class ForgeApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db by lazy { ForgeDatabase.open(this) }
    val settings by lazy { SettingsStore(this) }
    val activities by lazy { ActivityRepository(db, onChanged = ::refreshWidgets) }
    val library by lazy { LibraryRepository(db) }
    val programs by lazy { ProgramRepository(db, onChanged = ::refreshWidgets) }
    val workouts by lazy { WorkoutRepository(db, library, settings::get, restAlarm, onChanged = ::refreshWidgets) }
    val presets by lazy { PresetRepository(db, programs, activities) }
    val metrics by lazy { MetricRepository(db) }
    val care by lazy { CareRepository(db, onChanged = ::refreshWidgets) }
    val quotes by lazy { QuoteRepository(db) { assets.open(QuoteRepository.FILE).bufferedReader().use { it.readText() } } }
    val restAlarm by lazy { RestAlarmScheduler(this) }
    val backup by lazy { BackupManager(this, db, settings) }
    val importer by lazy { LibraryImporter(db, library, activities) }
    val dailies by lazy { DailyRun(settings, workouts, library, activities) }
    @Volatile private var known = dev.forge.fitness.data.Settings()
    val cues by lazy { PhoneCues(this) { known } }
    val countdown by lazy { CountdownRunner(scope, cues) { id, seconds -> workouts.completeSet(id, rest = false) { s -> s.copy(durationSec = seconds ?: s.durationSec, reps = s.reps ?: s.planRepMin, distanceM = s.distanceM ?: s.planDistanceM) } } }
    /** True while the workout screen is in front, which shows the end of rest itself. */
    @Volatile var workoutVisible = false

    /** Changes that can still be taken back. The newest one replaces the one before. */
    val undo = MutableSharedFlow<Undo>(extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    /** Changes the plan from [from] on, and offers to undo it. [change] returns what to say. */
    suspend fun changePlan(from: LocalDate, change: suspend () -> String) { val old = programs.changes(from); val said = change(); undo.emit(Undo(said) { programs.putBack(from, old) }) }

    override fun onCreate() {
        super.onCreate()
        DateReceiver.scheduleMidnight(this)
        scope.launch { settings.flow.collect { known = it } }
        scope.launch { settings.flow.map { it.accent }.distinctUntilChanged().drop(1).collect { refreshWidgets() } }
        scope.launch { settings.flow.map { it.eveningAt }.distinctUntilChanged().collect { EveningReceiver.schedule(this@ForgeApp, it) } }
        scope.launch { runCatching { ForgeWidget.publishPreviews(this@ForgeApp) }.onFailure { android.util.Log.w("Forge", "Widget previews not set", it) } }
    }

    /** The recovery plans in use. Only reads the history when there is one. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val recovery: Flow<List<RecoveryNow>> by lazy { combine(metrics.injuries, care.recovery) { i, p -> i to p }.flatMapLatest { (injuries, plans) ->
        if (injuries.none { it.healed == null && it.planId != null }) flowOf(emptyList()) else workouts.completed.map { Recovery.active(injuries, plans, it) }
    } }

    /** Today's date. Notices midnight and zone changes within seconds while a screen is open. */
    val today: Flow<LocalDate> = flow { while (true) { emit(LocalDate.now()); delay(5_000) } }.distinctUntilChanged()

    /** "sec" for an activity whose workout holds a position, and "reps" for anything else. */
    suspend fun testUnit(activityId: String): String = activities.byId(activityId)?.workouts?.firstNotNullOfOrNull { library.plan(it) }?.blocks?.firstOrNull()?.exercises?.firstOrNull()?.exercise?.tracking
        .let { if (it == dev.forge.fitness.data.db.Tracking.DURATION || it == dev.forge.fitness.data.db.Tracking.WEIGHT_DURATION) "sec" else "reps" }

    /** True before anything has been added or imported. */
    suspend fun isEmpty() = activities.activities.first().isEmpty() && library.templates.first().isEmpty() && workouts.open.first() == null && workouts.completed.first().isEmpty()

    suspend fun refreshWidgets() {
        CompactWidget().updateAll(this)
        ExpandedWidget().updateAll(this)
    }

    /** For writes that must finish even if the screen or receiver that asked has gone. */
    fun launchWrite(block: suspend () -> Unit) { scope.launch { block() } }
}
