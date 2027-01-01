package dev.forge.fitness.ui.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.domain.Progression
import dev.forge.fitness.domain.Lifting
import dev.forge.fitness.ui.LocalSettings
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.progress.*
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.ui.today.DatePick
import dev.forge.fitness.ui.train.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

data class HistoryFilter(val query: String = "", val from: LocalDate? = null, val to: LocalDate? = null, val workout: String? = null, val exercise: String? = null, val program: String? = null, val muscle: String? = null) {
    val active = listOfNotNull(from, to, workout, exercise, program, muscle).size
    fun matches(d: SessionDetail): Boolean {
        val done = d.exercises.filter { e -> e.sets.any { it.completedAt != null } }
        fun hit(s: String) = s.contains(query.trim(), ignoreCase = true)
        return (query.isBlank() || hit(d.session.name) || hit(d.session.programName) || hit(d.session.notes) || done.any { hit(it.row.name) || hit(it.row.notes) }) &&
            (from == null || d.session.date >= from.toString()) && (to == null || d.session.date <= to.toString()) &&
            (workout == null || d.session.name == workout) && (program == null || d.session.programName == program) &&
            (exercise == null || done.any { it.row.name == exercise }) && (muscle == null || done.any { muscle in it.row.muscles() })
    }
}
fun SessionExercise.muscles() = (listOf(primaryMuscle) + secondaryMuscles.split(',')).filter { it.isNotBlank() }

/** Records beaten in each workout. The first time an exercise is done sets the mark, so it is not a record. */
fun recordsBySession(all: List<SessionDetail>, unit: WeightUnit): Map<String, List<Pair<String, Lifting.PersonalRecord>>> =
    all.byExercise().flatMap { e -> Lifting.timeline(e.performances, unit).groupBy { it.kind }.values.flatMap { it.drop(1) }.map { e.name to it } }.groupBy { it.second.sessionId }

data class HistoryState(val all: List<SessionDetail>, val shown: List<SessionDetail>, val records: Map<String, List<Pair<String, Lifting.PersonalRecord>>>)

class HistoryModel(app: ForgeApp) : ViewModel() {
    val filter = MutableStateFlow(HistoryFilter())
    private val data = combine(app.workouts.completed, app.settings.flow.map { it.unit }.distinctUntilChanged()) { all, unit -> all to recordsBySession(all, unit) }
    val state: StateFlow<HistoryState?> = combine(data, filter) { (all, records), f -> HistoryState(all, all.filter(f::matches), records) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

private val long: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")
fun volumeText(v: Double, u: WeightUnit) = if (v == 0.0) null else "${Math.round(v).toDouble().trim()} ${u.name.lowercase()}"
private fun sets(n: Int) = if (n == 1) "1 set" else "$n sets"

@Composable
fun HistoryScreen(app: ForgeApp, vm: HistoryModel, open: (String) -> Unit, padding: PaddingValues) {
    val state by vm.state.collectAsStateWithLifecycle(); val f by vm.filter.collectAsStateWithLifecycle(); val unit = LocalSettings.current.unit
    var filtering by rememberSaveable { mutableStateOf(false) }
    // Typed text is held here, because a round trip through the flow can lag behind fast typing.
    var query by rememberSaveable { mutableStateOf(f.query) }
    val s = state ?: return
    LazyColumn(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp)) {
        item { ScreenTitle("History") }
        if (s.all.isEmpty()) { item { EmptyState("No workouts yet", "Finished workouts are listed here with every set, your notes and any records.") }; return@LazyColumn }
        item { SearchField(query, { query = it; vm.filter.value = f.copy(query = it) }, "Search workouts, exercises, notes") }
        item { Row(Modifier.fillMaxWidth().padding(Edge, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton(if (f.active == 0) "Filter" else "Filter (${f.active})", { filtering = true }, Modifier.weight(1f))
            if (f.active > 0) QuietButton("Clear filters", { vm.filter.value = HistoryFilter(query) }, Modifier.weight(1f))
        } }
        if (s.shown.isEmpty()) item { EmptyState("No matches", "Nothing in your history fits this search.") }
        s.shown.groupBy { it.session.date.take(7) }.forEach { (month, rows) ->
            item(month) { SectionTitle(LocalDate.parse("$month-01").format(DateTimeFormatter.ofPattern("MMMM yyyy"))) { Text(if (rows.size == 1) "1 workout" else "${rows.size} workouts", Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted) } }
            items(rows, { it.session.id }) { d -> val date = LocalDate.parse(d.session.date); val pr = s.records[d.session.id].orEmpty().size
                ListRow(d.session.name, supporting = listOfNotNull(minutes(d.session.elapsedMs(0)), sets(d.doneSets), volumeText(d.volume(unit), unit), if (pr > 0) "$pr new ${if (pr == 1) "record" else "records"}" else null).joinToString(" · "), onClick = { open(d.session.id) },
                    leading = { Column(Modifier.width(44.dp)) { Text(date.format(DateTimeFormatter.ofPattern("EEE")), style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted); Text("${date.dayOfMonth}", style = MaterialTheme.typography.titleMedium) } }) }
        }
    }
    if (filtering) FilterSheet(s.all, f, { vm.filter.value = it }) { filtering = false }
}

@Composable
private fun FilterSheet(all: List<SessionDetail>, f: HistoryFilter, set: (HistoryFilter) -> Unit, dismiss: () -> Unit) = Sheet(dismiss) {
    var pick by remember { mutableStateOf<Int?>(null) }; var query by remember { mutableStateOf("") }
    Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(6.dp)) {
        Text("Filter history", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { QuietButton(f.from?.let { "From ${it.format(long)}" } ?: "From any date", { pick = 0 }, Modifier.weight(1f)); QuietButton(f.to?.let { "To ${it.format(long)}" } ?: "To any date", { pick = 1 }, Modifier.weight(1f)) }
        Group("Workout", all.map { it.session.name }, f.workout) { set(f.copy(workout = it)) }
        Group("Program", all.map { it.session.programName }, f.program) { set(f.copy(program = it)) }
        Group("Muscle", all.flatMap { d -> d.exercises.flatMap { it.row.muscles() } }, f.muscle) { set(f.copy(muscle = it)) }
        val names = all.flatMap { d -> d.exercises.map { it.row.name } }.distinct().sorted()
        if (names.size > 12) SearchField(query, { query = it }, "Find an exercise")
        Group("Exercise", names.filter { it.contains(query, true) || it == f.exercise }.let { if (query.isBlank()) (listOfNotNull(f.exercise) + it).distinct().take(12) else it }, f.exercise) { set(f.copy(exercise = it)) }
        ForgeButton("Show results", dismiss, Modifier.fillMaxWidth())
    }
    pick?.let { w -> DatePick({ pick = null }, (if (w == 0) f.from else f.to) ?: LocalDate.now()) { d ->
        set(if (w == 0) f.copy(from = d, to = f.to?.let { maxOf(it, d) }) else f.copy(to = d, from = f.from?.let { minOf(it, d) })) } }
}
@Composable
private fun Group(title: String, options: List<String>, selected: String?, pick: (String?) -> Unit) {
    val list = options.filter { it.isNotBlank() }.distinct().sorted()
    if (list.isEmpty()) return
    Text(title, Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    Choices(list, { it == selected }, { it }, { pick(if (it == selected) null else it) })
}

@Composable
fun SessionScreen(app: ForgeApp, id: String, back: () -> Unit) {
    val found by produceState<Pair<Boolean, SessionDetail?>>(false to null, id) { app.workouts.observe(id).collect { value = true to it } }
    var editing by rememberSaveable { mutableStateOf(false) }; var deleting by remember { mutableStateOf(false) }
    val unit = LocalSettings.current.unit
    val records by remember(id, unit) { app.workouts.completed.map { recordsBySession(it, unit)[id].orEmpty() }.flowOn(Dispatchers.Default) }.collectAsStateWithLifecycle(emptyList())
    val next by produceState(emptyMap<String, List<Progression.Advice>>(), found) { value = found.second?.takeIf { it.session.status == SessionStatus.COMPLETED }?.let { app.workouts.nextTime(it) }.orEmpty() }
    if (!found.first) return
    val d = found.second ?: return SubScreen("Workout", back) { p -> Box(Modifier.padding(p)) { EmptyState("This workout was deleted", "It is no longer in your history.") { ForgeButton("Go back", back) } } }
    if (editing) return SessionEditor(app, d) { editing = false }
    val s = d.session; val start = Instant.ofEpochMilli(s.startedAt).atZone(ZoneId.of(s.zoneId))
    SubScreen(s.name, back, actions = { IconAction(ForgeIcons.Edit, "Edit workout", { editing = true }); IconAction(ForgeIcons.Trash, "Delete workout", { deleting = true }) }) { p ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = p) {
            item { Text(listOf(LocalDate.parse(s.date).format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy")), start.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)), s.programName, if (s.easy) "Easier workout" else "").filter { it.isNotBlank() }.joinToString(" · "), Modifier.padding(horizontal = Edge), color = Forge.colors.textMuted) }
            item { Row(Modifier.fillMaxWidth().padding(Edge, 16.dp)) { Figure(minutes(s.elapsedMs(0)), "Time", Modifier.weight(1f)); Figure("${d.doneSets}", "Sets", Modifier.weight(.7f)); Figure(volumeText(d.volume(unit), unit) ?: "–", "Volume", Modifier.weight(1.2f)) } }
            if (s.notes.isNotBlank()) item { Text(s.notes, Modifier.padding(Edge, 4.dp)) }
            if (records.isNotEmpty()) { item { SectionTitle("New records") }; items(records) { (name, r) -> ListRow(name, supporting = "${recordName(r.kind)}: ${recordValue(r.kind, r.value, unit)}", leading = { Icon(ForgeIcons.Up, null, tint = Forge.colors.accent) }) } }
            item { SectionTitle("Exercises") }
            items(d.exercises, { it.row.id }) { e -> ExerciseSummary(e, next[e.row.id].orEmpty()) }
        }
    }
    if (deleting) Confirm("Delete ${s.name}?", "The workout on ${LocalDate.parse(s.date).format(long)} and its ${sets(d.doneSets)} will be removed for good. Records and charts will change to match.", "Delete", { app.launchWrite { app.workouts.delete(id) }; back() }, { deleting = false })
}

@Composable
private fun ExerciseSummary(e: SessionExerciseDetail, next: List<Progression.Advice>) = Column(Modifier.fillMaxWidth().padding(Edge, 10.dp)) {
    Text(e.row.name, style = MaterialTheme.typography.titleMedium)
    if (e.row.substitutedFor.isNotBlank()) Text("Instead of ${e.row.substitutedFor}", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    val done = e.sets.filter { it.completedAt != null }
    if (done.isEmpty()) Text("Skipped", color = Forge.colors.textMuted)
    done.forEachIndexed { i, x -> Row(Modifier.padding(top = 4.dp).semantics(mergeDescendants = true) { }) {
        Text(when (x.type) { SetType.WORKING -> "${done.take(i).count { it.type == SetType.WORKING } + 1}"; SetType.WARMUP -> "Warm-up"; SetType.DROP -> "Drop" }, Modifier.width(76.dp), color = Forge.colors.textMuted)
        Text(setText(e.row, x).ifBlank { "Done" } + if (e.row.perSide) " per side" else "", Modifier.weight(1f))
        listOfNotNull("hurt".takeIf { x.hurt }, x.rpe?.let { "RPE ${it.trim()}" }, x.rir?.let { "$it left" }).joinToString(", ").let { if (it.isNotBlank()) Text(it, color = Forge.colors.textMuted) }
    } }
    next.forEach { a -> Column(Modifier.padding(top = 6.dp).semantics(mergeDescendants = true) {}) {
        Text("Next time" + (if (next.size > 1) ", ${adviceTarget(a.target)}" else "") + ": " + adviceWeight(a), style = MaterialTheme.typography.titleSmall)
        Text(adviceReason(a), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    } }
    if (e.row.notes.isNotBlank()) Text(e.row.notes, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
}

@Composable
private fun SessionEditor(app: ForgeApp, d: SessionDetail, close: () -> Unit) {
    val w = app.workouts; val s = d.session; val scope = rememberMainScope()
    fun run(f: suspend () -> Unit) { scope.launch { f() } }
    val done = { app.launchWrite { w.tidy(s.id) }; close() }
    BackHandler(onBack = done)
    var setId by remember { mutableStateOf<String?>(null) }; var adding by remember { mutableStateOf(false) }; var dating by remember { mutableStateOf(false) }; var removing by remember { mutableStateOf<SessionExercise?>(null) }
    var notes by rememberSaveable { mutableStateOf(s.notes) }; var length by rememberSaveable { mutableStateOf("${s.elapsedMs(0) / 60_000}") }
    val a = SetActions({ id, change -> run { w.updateSet(id, change) } }, { it, fill -> run { w.completeSet(it.id, fill = fill) } }, { run { w.undoSet(it) } }, { run { w.addSet(it) } }, { run { w.removeSet(it) } }, { setId = it.id }, {})
    SubScreen("Edit workout", done, actions = { TextButton(done, Modifier.heightIn(min = 48.dp)) { Text("Done") } }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(top = p.calculateTopPadding()).imePadding(), contentPadding = PaddingValues(bottom = p.calculateBottomPadding() + 24.dp)) {
            item { Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
                Text("Changes are saved as you make them. Sets that are not checked off are removed when you are done.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
                QuietButton(LocalDate.parse(s.date).format(long), { dating = true }, Modifier.fillMaxWidth())
                Field(length, { length = it; it.toIntOrNull()?.takeIf { m -> m in 1..1440 }?.let { m -> run { w.changeLength(s.id, m) } } }, "Time", number = true, suffix = "min", error = if (length.toIntOrNull() in 1..1440) null else "Enter 1 to 1440 minutes")
                Field(notes, { notes = it; run { w.session(s.id)?.let { x -> w.updateSession(x.copy(notes = notes)) } } }, "Workout notes", lines = 2)
            } }
            items(d.exercises, { it.row.id }) { e -> Column(Modifier.padding(top = 12.dp)) {
                ListRow(e.row.name, trailing = { IconAction(ForgeIcons.Trash, "Remove ${e.row.name}", { removing = e.row }, tint = Forge.colors.textMuted) })
                Column(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
                    e.sets.forEachIndexed { i, x -> key(x.id) { SetRow(e.row, x, i, null, a, e.sets.take(i).count { it.type == x.type }) } }
                    TextButton({ a.addSet(e.row.id) }, Modifier.heightIn(min = 48.dp)) { Text("Add set") }
                }
            } }
            item { QuietButton("Add exercise", { adding = true }, Modifier.fillMaxWidth().padding(Edge, 12.dp), ForgeIcons.Add) }
        }
    }
    d.exercises.firstNotNullOfOrNull { e -> e.sets.firstOrNull { it.id == setId }?.let { e to it } }?.let { (e, x) -> SetSheet(e.row, x, { setId = null }, { a.save(x.id, it) }, { a.removeSet(x.id); setId = null }, { a.save(x.id) { it.copy(hurt = true) } }) }
    if (adding) ExercisePicker(app, { adding = false }) { e -> run { w.addExercise(s.id, e, 1) } }
    if (dating) DatePick({ dating = false }, LocalDate.parse(s.date)) { run { w.changeDate(s.id, minOf(it, LocalDate.now())) } }
    removing?.let { r -> Confirm("Remove ${r.name}?", "Its sets will be deleted from this workout.", "Remove", { run { w.removeExercise(r.id) } }, { removing = null }) }
}
