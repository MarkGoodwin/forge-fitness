package dev.forge.fitness.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.Undo
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.PlannedDay
import dev.forge.fitness.data.repo.DayQuotes
import dev.forge.fitness.domain.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate

data class TodayState(
    val today: LocalDate, val date: LocalDate, val day: DaySummary, val week: List<DaySummary>, val streak: Streak,
    val plan: PlannedDay, val open: WorkoutSession?, val doneToday: List<WorkoutSession>, val templates: List<WorkoutTemplate>,
    /** An easier workout now would be the third day of them in a week. */
    val thirdEasy: Boolean = false,
    /** Active injuries by name. They hold the streak. */
    val injury: String? = null,
    val holds: Holds = Holds(),
    /** A program of fixed length that has run out. */
    val finished: Program? = null,
    /** Offered once the dailies have become easy. */
    val nextLevel: Level? = null,
    /** A backup is due. The day of the last one, or an empty text when there was none. */
    val backup: String? = null,
    /** The newest season of each activity that is in use. */
    val seasons: List<SeasonSummary> = emptyList(),
    val recovery: List<RecoveryNow> = emptyList(),
    val testsSkipped: Set<String> = emptySet(),
    /** Today's quotes, whichever day you are looking at. */
    val quotes: DayQuotes? = null,
) {
    val minimum = holds.minimums.find { it.date == date.toString() }?.let { m -> day.items.find { it.activity.id == m.activityId } }
    /** A minimum day now would be the third in a week. */
    val thirdMinimum get() = Mood.ask(holds.minimums.map { it.date }, today)
    /** The workouts of the dailies that are still open, in checklist order. */
    val dailies: List<String> = day.items.filter { it.scheduled && (it.state == ItemState.OPEN || it.state == ItemState.PARTIAL) }.mapNotNull { i -> i.activity.workouts.firstOrNull { id -> templates.any { it.id == id } } }.distinct()
    /** A season to test yourself for: one that just ended, or one that just began. */
    val test: SeasonSummary? = seasons.filter { !it.stopped && it.activity.workouts.isNotEmpty() && testKey(it) !in testsSkipped }.let { all ->
        all.find { it.season.finished && it.end == null && it.season.end >= today.minusDays(7) } ?: all.find { it.season.day <= 3 && it.start == null } }
    val milestone: Int? = streak.reached.entries.find { it.value == date }?.key
    /** An unfinished activity that needs a workout, on a day without one. It would break the streak. */
    val restBreaks: String? = day.items.firstOrNull { it.scheduled && it.activity.linkedToWorkout && it.state == ItemState.OPEN }?.activity?.name
}

/** The start and the end of a season are asked about once each. */
private fun testKey(s: SeasonSummary) = "${s.activity.id} ${s.season.start} ${if (s.season.finished) "end" else "start"}"

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(private val app: ForgeApp) : ViewModel() {
    /** The day you are looking at, and the day you chose it on. Null follows today. A choice from an earlier day is dropped. */
    private val picked = MutableStateFlow<Pair<LocalDate, LocalDate>?>(null)

    val state: StateFlow<TodayState?> = combine(app.today, picked) { today, p -> today to (p?.takeIf { it.second == today }?.first ?: today) }
        .flatMapLatest { (today, date) ->
            val monday = date.minusDays(date.dayOfWeek.value - 1L)
            val history = app.activities.observeEarliest().flatMapLatest { first ->
                val from = maxOf(first ?: today, today.minusYears(2))
                combine(app.activities.observeRange(minOf(from, today), today), app.care.holds) { days, holds ->
                    Past(holds, Days.streak(days, today, holds), first)
                }
            }
            val workouts = combine(app.programs.observePlan(date, 1), app.workouts.open, app.db.sessions().observeCompleted(), app.library.templates) { plan, open, done, templates ->
                Workouts(plan.single(), open, done.filter { it.date == date.toString() }, templates.filter { !it.archived }, Mood.ask(done.filter { it.easy }.map { it.date }, today))
            }
            val extra = combine(app.care.seasons(today), app.recovery) { seasons, recovery -> seasons.filter { !it.activity.archived }.distinctBy { it.activity.id } to recovery }
            val other = combine(app.programs.current, app.settings.flow, app.settings.phone, app.db.sessions().observeCompleted(), extra) { p, s, phone, done, (seasons, recovery) ->
                Other(seasons, recovery, p?.takeIf { it.status == ProgramStatus.ACTIVE && ProgramSchedule.finished(it, today) }, LevelUp.next(s.level, done.filter { it.level != null }, phone.levelAsked?.let(LocalDate::parse), today), s.backupReminder, phone)
            }
            combine(app.activities.observeDay(date), app.activities.observeRange(monday, monday.plusDays(6)), history, workouts, other) { day, week, past, w, o ->
                val saved = o.phone.backedUp; val week0 = today.minusDays(7).toString()
                val due = o.remind && (past.first != null && past.first.toString() <= week0) && (saved == null || saved <= week0) && o.phone.backupLater.let { it == null || it <= week0 }
                TodayState(today, date, day, week, past.streak, w.plan, w.open, Days.mainWorkouts(w.done.filter { x -> o.recovery.none { r -> r.detail.steps.any { it.template.id == x.templateId } } }, day.items, w.plan.template?.id, past = date < today), w.templates, w.thirdEasy, Body.active(past.holds.injuries), past.holds, o.finished, o.next, if (due) saved.orEmpty() else null, o.seasons, o.recovery, o.phone.testsSkipped)
            }
        }.combine(app.today.flatMapLatest(app.quotes::on)) { s, q -> s.copy(quotes = q) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private data class Past(val holds: Holds, val streak: Streak, val first: LocalDate?)
    private data class Other(val seasons: List<SeasonSummary>, val recovery: List<RecoveryNow>, val finished: Program?, val next: Level?, val remind: Boolean, val phone: dev.forge.fitness.data.PhoneState)
    private data class Workouts(val plan: PlannedDay, val open: WorkoutSession?, val done: List<WorkoutSession>, val templates: List<WorkoutTemplate>, val thirdEasy: Boolean)

    fun pick(date: LocalDate) { val today = app.activities.today(); picked.value = if (date == today) null else date to today }
    fun showToday() { picked.value = null }
    private fun act(block: suspend () -> Unit) { viewModelScope.launch { block() } }
    /** Makes a change to one activity and offers to undo it. */
    private fun change(id: String, date: LocalDate, f: suspend () -> Unit) = act {
        val old = app.activities.record(id, date); f()
        val item = app.activities.observeDay(date).first().items.find { it.activity.id == id } ?: return@act
        app.undo.emit(Undo(when (item.state) {
            ItemState.DONE -> "${item.activity.name} done"
            ItemState.SKIPPED -> "${item.activity.name} skipped"
            ItemState.PARTIAL -> "${item.activity.name}: ${amountOnly(item)}"
            else -> "${item.activity.name} not done"
        }) { app.activities.putBack(id, date, old) })
    }
    fun toggle(id: String, date: LocalDate) = change(id, date) { app.activities.toggle(id, date) }
    fun add(id: String, date: LocalDate, delta: Double) = change(id, date) { app.activities.add(id, date, delta) }
    fun setAmount(id: String, date: LocalDate, amount: Double) = change(id, date) { app.activities.setAmount(id, date, amount) }
    fun skip(id: String, date: LocalDate, skipped: Boolean) = change(id, date) { app.activities.setSkipped(id, date, skipped) }
    fun favoriteQuote(id: String, on: Boolean) = act { app.quotes.setFavorite(id, on) }
    fun moreQuotes(date: LocalDate, have: Int) = act { app.quotes.more(date, have) }
    fun startSeason(id: String) = act { app.activities.startSeason(id) }
    private fun plan(date: LocalDate, change: suspend () -> String) = act { app.changePlan(date, change) }
    fun setWorkout(date: LocalDate, templateId: String) = plan(date) { app.programs.setWorkout(date, templateId); "Workout changed" }
    fun setRest(date: LocalDate) = plan(date) { app.programs.setRest(date); "Rest day set" }
    fun usePlan(date: LocalDate) = plan(date) { app.programs.clearOverride(date); "Back to the program" }
    fun moveToNextDay(from: LocalDate) = plan(from) { app.programs.moveToNextDay(from).let { m -> when {
        m.count == 0 -> "There is no workout to move"
        m.swapped -> "Moved. The two days traded workouts."
        m.count == 1 -> "Moved to the next day"
        else -> "Moved. ${m.count - 1} later ${if (m.count == 2) "workout" else "workouts"} moved a day too."
    } } }
    fun restartProgram(id: String) = act { app.programs.activate(id) }
    fun setMinimum(date: LocalDate, id: String?) = act { app.care.setMinimum(date, id) }
    fun timeOff(kind: PauseKind, from: LocalDate) = act { app.care.pause(kind, from) }
    fun back() = act { app.care.endPause() }
    fun levelUp(level: Level) = act { app.settings.update { it.copy(level = level) } }
    fun skipTest(s: SeasonSummary) = act { app.settings.updatePhone { it.copy(testsSkipped = it.testsSkipped + testKey(s)) } }
    fun levelLater() = act { app.settings.updatePhone { it.copy(levelAsked = app.activities.today().toString()) } }
    fun backupLater() = act { app.settings.updatePhone { it.copy(backupLater = app.activities.today().toString()) } }
    fun startAll(ids: List<String>, onReady: () -> Unit) = act { if (app.dailies.start(ids)) onReady() }
    /** What the level changes in a daily. Empty for other workouts. */
    suspend fun levelNotes(templateId: String): List<String> = app.library.plan(templateId)?.levelNotes(app.settings.get().level).orEmpty()
    fun start(templateId: String?, easy: Boolean = false, minutes: Int? = null, recovery: Boolean = false, onReady: () -> Unit) = act {
        // A daily started from the checklist is not part of the program.
        val planned = templateId == null || templateId == state.value?.plan?.template?.id
        app.workouts.start(templateId, app.programs.current.first()?.takeIf { planned && it.status == ProgramStatus.ACTIVE }, easy = easy, minutes = minutes, recovery = recovery); onReady()
    }
    fun addSuggested(items: List<Suggestion>) = act { items.forEach { app.activities.save(it.activity.copy(id = newId()), ScheduleType.DAYS, it.days, "", it.target) } }
}

data class Suggestion(val activity: Activity, val target: Double? = null, val days: Int = Schedules.EVERY_DAY)

val suggestions = listOf(
    Suggestion(Activity(name = "Strength training", icon = "strength", category = "Training", linkedToWorkout = true), days = 0b0011011),
    Suggestion(Activity(name = "Morning stretch", icon = "stretch", category = "Mobility")),
    Suggestion(Activity(name = "Evening stretch", icon = "stretch", category = "Mobility")),
    Suggestion(Activity(name = "Mobility work", icon = "stretch", category = "Mobility", tracking = ActivityTracking.DURATION, unitLabel = "min", increment = 5.0), 10.0),
    Suggestion(Activity(name = "Wrestling conditioning", icon = "run", category = "Training"), days = 0b0100100),
    Suggestion(Activity(name = "Cardio", icon = "heart", category = "Training", tracking = ActivityTracking.DURATION, unitLabel = "min", increment = 5.0), 20.0),
    Suggestion(Activity(name = "Walk", icon = "walk", category = "Training")),
    Suggestion(Activity(name = "Steps", icon = "walk", category = "Training", tracking = ActivityTracking.NUMERIC, unitLabel = "steps", increment = 1000.0), 8000.0),
    Suggestion(Activity(name = "Creatine", icon = "pill", category = "Nutrition")),
    Suggestion(Activity(name = "Water", icon = "water", category = "Nutrition", tracking = ActivityTracking.COUNTER, unitLabel = "glasses"), 8.0),
    Suggestion(Activity(name = "Protein", icon = "food", category = "Nutrition", tracking = ActivityTracking.NUMERIC, unitLabel = "g", increment = 25.0), 150.0),
    Suggestion(Activity(name = "Sleep", icon = "sleep", category = "Recovery", tracking = ActivityTracking.NUMERIC, unitLabel = "hours", increment = 0.5), 8.0),
)
