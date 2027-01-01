package dev.forge.fitness.ui.progress

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.domain.*
import dev.forge.fitness.ui.LocalSettings
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.ui.theme.ForgeColors
import dev.forge.fitness.ui.today.DatePick
import dev.forge.fitness.ui.train.Figure
import dev.forge.fitness.ui.train.ScreenTitle
import dev.forge.fitness.ui.train.SearchField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

enum class Span(val label: String, val days: Long?) { WEEK("7 days", 7), MONTH("30 days", 30), QUARTER("90 days", 90), ALL("All time", null), CUSTOM("Custom", null) }
data class Range(val span: Span = Span.MONTH, val from: LocalDate? = null, val to: LocalDate? = null)

/** One exercise across every finished workout. Keyed by library id, or by name once the library entry is gone. */
data class ExerciseHistory(val key: String, val name: String, val performances: List<Lifting.Performance>)
fun List<SessionDetail>.byExercise(): List<ExerciseHistory> = flatMap { s -> s.exercises.filter { e -> e.sets.any { it.completedAt != null } }.map { s to it } }
    .groupBy { (_, e) -> e.row.exerciseId ?: ("name:" + LibraryRepository.nameKey(e.row.name)) }
    .map { (k, v) -> ExerciseHistory(k, v.maxBy { it.first.session.startedAt }.second.row.name, v.groupBy { it.first.session.id to it.second.row.tracking }.map { (id, rows) ->
        Lifting.Performance(id.first, rows[0].first.session.startedAt, id.second, rows.flatMap { it.second.sets }) }.sortedBy { it.at }) }

data class ProgressState(val today: LocalDate, val from: LocalDate, val to: LocalDate, val days: List<DaySummary>, val inRange: List<DaySummary>, val streak: Streak,
    val sessions: List<SessionDetail>, val all: List<SessionDetail>, val exercises: List<ExerciseHistory>, val rates: List<Pair<Activity, Rate>>,
    val goals: List<GoalRow> = emptyList(), val seasons: List<SeasonSummary> = emptyList(), val muscles: List<MuscleWeek> = emptyList(), val weight: BodyMetric? = null)

class ProgressModel(app: ForgeApp) : ViewModel() {
    val range = MutableStateFlow(Range())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val days = combine(app.today, app.activities.observeEarliest()) { t, e -> t to e }.flatMapLatest { (today, first) ->
        app.activities.observeRange(minOf(first ?: today, today), today).map { Triple(today, first, it) }
    }
    private data class More(val goals: List<Goal>, val exercises: Map<String, Exercise>, val seasons: List<SeasonSummary>, val weight: BodyMetric?)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val more = combine(app.care.goals, app.library.exercises, app.today.flatMapLatest(app.care::seasons), app.metrics.all) { goals, exercises, seasons, metrics -> More(goals, exercises.associateBy { it.id }, seasons, metrics.firstOrNull { it.type == MetricType.WEIGHT.name }) }
    val state: StateFlow<ProgressState?> = combine(days, app.workouts.completed, range, app.care.holds, more) { (today, first, days), sessions, r, holds, m ->
        val earliest = listOfNotNull(first, sessions.lastOrNull()?.let { LocalDate.parse(it.session.date) }).minOrNull() ?: today
        val to = if (r.span == Span.CUSTOM) minOf(r.to ?: today, today) else today
        val from = minOf(to, when (r.span) { Span.CUSTOM -> r.from ?: today.minusDays(29); Span.ALL -> earliest; else -> today.minusDays(r.span.days!! - 1) })
        val inRange = days.filter { it.date in from..to }
        ProgressState(today, from, to, days, inRange, Days.streak(days, today, holds),
            sessions.filter { LocalDate.parse(it.session.date) in from..to }, sessions, sessions.byExercise().sortedByDescending { it.performances.size }, Analytics.byActivity(inRange, today),
            m.goals.map { g -> GoalRow(g, m.exercises[g.exerciseId], Goals.progress(g, if (g.kind == GoalKind.BODY_WEIGHT) m.weight?.let { MetricType.convert(it.value, it.unit, (g.unit ?: WeightUnit.LB).name.lowercase()) } else Goals.best(g, sessions), today)) }.sortedWith(compareBy({ it.progress.reached }, { it.goal.due })),
            m.seasons, Muscles.week(sessions, today), m.weight)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")
private val longFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")
private fun slotMarks(slots: List<Slot>, bucket: Bucket, value: (Slot) -> Double?) = slots.mapIndexed { i, s ->
    Mark(when (bucket) { Bucket.DAY -> s.start.format(DateTimeFormatter.ofPattern(if (slots.size <= 7) "EEE" else "d")); Bucket.WEEK -> s.start.format(dayFormat); Bucket.MONTH -> s.start.format(DateTimeFormatter.ofPattern(if (slots.size > 12) "MMM yy" else "MMM")) },
        if (s.start == s.end) s.start.format(DateTimeFormatter.ofPattern("EEE, MMM d")) else "${s.start.format(dayFormat)} to ${s.end.format(longFormat)}", value(s), (i + .5f) / slots.size)
}
private fun timeMarks(points: List<Pair<LocalDate, Double>>): List<Mark> {
    val first = points.firstOrNull()?.first ?: return emptyList(); val span = ChronoUnit.DAYS.between(first, points.last().first)
    return points.map { (d, v) -> Mark(d.format(if (span > 365) DateTimeFormatter.ofPattern("MMM yy") else dayFormat), d.format(longFormat), v, if (span == 0L) .5f else .02f + .96f * ChronoUnit.DAYS.between(first, d) / span) }
}

@Composable
fun ProgressScreen(app: ForgeApp, vm: ProgressModel, session: (String) -> Unit, metrics: () -> Unit, padding: PaddingValues) {
    val state by vm.state.collectAsStateWithLifecycle(); val range by vm.range.collectAsStateWithLifecycle()
    val unit = LocalSettings.current.unit; val body = LocalSettings.current.bodyMetrics
    var picking by remember { mutableStateOf<Int?>(null) }
    var exercise by rememberSaveable { mutableStateOf<String?>(null) }; var choosing by remember { mutableStateOf(false) }
    var goal by rememberSaveable { mutableStateOf<String?>(null) }; var season by rememberSaveable { mutableStateOf<String?>(null) }; var older by rememberSaveable { mutableStateOf(false) }
    val s = state ?: return
    LazyColumn(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp)) {
        item { ScreenTitle("Progress") }
        item { SectionTitle("Goals") { IconAction(ForgeIcons.Add, "Add goal", { goal = "" }) } }
        if (s.goals.isEmpty()) item { Text("Set one with a date, such as bench 225 lb by June.", Modifier.padding(horizontal = Edge).padding(bottom = 12.dp), color = Forge.colors.textMuted) }
        items(s.goals, { "goal-" + it.goal.id }) { g -> GoalItem(g) { goal = g.goal.id } }
        if (s.days.none { it.total > 0 } && s.all.isEmpty()) {
            item { EmptyState("Nothing to show yet", "Your completion rate, streaks, workout trends and records appear here once you check off an activity or finish a workout.") }
            if (body) item { ListRow("Body measurements", onClick = metrics, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp)) }) }
            return@LazyColumn
        }
        item { Choices(Span.entries, { it == range.span }, { it.label }, { if (it == Span.CUSTOM) picking = 0 else vm.range.value = Range(it) }, Modifier.padding(horizontal = Edge)) }
        if (range.span == Span.CUSTOM) item { Row(Modifier.padding(Edge, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { QuietButton("From ${s.from.format(longFormat)}", { picking = 0 }, Modifier.weight(1f)); QuietButton("To ${s.to.format(longFormat)}", { picking = 1 }, Modifier.weight(1f)) } }
        val bucket = Analytics.bucket(s.from, s.to); val slots = Analytics.slots(s.from, s.to)

        if (s.days.any { it.total > 0 }) {
            item { SectionTitle("Daily checklist") }
            item { Column(Modifier.padding(horizontal = Edge)) {
                val rate = Analytics.completion(s.inRange, s.today)
                Column(Modifier.semantics(mergeDescendants = true) { }) {
                    Text(rate.fraction?.let { "${(it * 100).toInt()}%" } ?: "–", style = MaterialTheme.typography.displayMedium)
                    Text(if (rate.total == 0) "No finished days in this range" else "${rate.done} of ${rate.total} done. Today counts once it is complete.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp)) { Figure(days(s.streak.days), "Current streak", Modifier.weight(1f)); Figure(days(s.streak.best), "Best streak", Modifier.weight(1f)) }
                Text(dev.forge.fitness.ui.today.freezeText(s.streak) + " A freeze keeps your streak on a day you miss. An injury, time off or a minimum day keeps it without using one.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
                if (s.streak.reached.isNotEmpty()) Text("Milestones: " + s.streak.reached.entries.sortedBy { it.key }.joinToString(", ") { (n, d) -> "$n days (${d.format(longFormat)})" } + ".", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            } }
            item { MonthHeat(s) }
            item { Chart(when (bucket) { Bucket.DAY -> "Completion by day"; Bucket.WEEK -> "Completion by week"; Bucket.MONTH -> "Completion by month" },
                slotMarks(slots, bucket) { slot -> Analytics.completion(s.inRange.filter { it.date in slot }, s.today).fraction?.let { it * 100.0 } }, { "${it.toInt()}%" }, max = 100.0, axisFormat = { "${it.toInt()}%" }) }
            if (s.rates.isNotEmpty()) item { Text("By activity", Modifier.padding(start = Edge, top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall) }
            items(s.rates, { "rate-" + it.first.id }) { (a, r) -> RateRow(a.name, r) }
        }

        if (s.seasons.isNotEmpty()) {
            item { SectionTitle("Seasons") }
            val shown = if (older) s.seasons else s.seasons.take(5)
            items(shown, { "season-" + it.activity.id + it.season.start }) { x -> ListRow(x.activity.name, supporting = seasonText(x), onClick = { season = x.activity.id + "|" + x.season.start }, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp)) }) }
            if (shown.size < s.seasons.size) item { TextButton({ older = true }, Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) { Text("Show ${s.seasons.size - shown.size} more") } }
        }

        item { SectionTitle("Workouts") }
        if (s.sessions.isEmpty()) item { Text(if (s.all.isEmpty()) "Finish a workout to see frequency, time and volume." else "No workouts in this range.", Modifier.padding(horizontal = Edge), color = Forge.colors.textMuted) }
        else {
            fun of(slot: Slot) = s.sessions.filter { LocalDate.parse(it.session.date) in slot }
            val ms = s.sessions.sumOf { it.session.elapsedMs(0) }; val volume = s.sessions.sumOf { it.volume(unit) }; val weeks = (ChronoUnit.DAYS.between(s.from, s.to) + 1) / 7.0
            item { Row(Modifier.fillMaxWidth().padding(Edge, 4.dp)) { Figure("${s.sessions.size}", if (weeks > 1.01) "Workouts, ${(s.sessions.size / weeks).trim()} a week" else "Workouts", Modifier.weight(1f)); Figure(minutes(ms / s.sessions.size), "Average time", Modifier.weight(1f)) } }
            val per = when (bucket) { Bucket.DAY -> "day"; Bucket.WEEK -> "week"; Bucket.MONTH -> "month" }
            item { Chart("Workouts per $per", slotMarks(slots, bucket) { of(it).size.toDouble() }, { if (it == 1.0) "1 workout" else "${it.toInt()} workouts" }, whole = true) }
            item { Chart("Time per $per", slotMarks(slots, bucket) { slot -> of(slot).sumOf { it.session.elapsedMs(0) } / 60_000.0 }, { minutes((it * 60_000).toLong()) }, whole = true, axisFormat = { "${it.toInt()} min" }) }
            if (volume > 0) { item { Chart("Volume per $per", slotMarks(slots, bucket) { slot -> of(slot).sumOf { it.volume(unit) } }, { "${Math.round(it).toDouble().trim()} ${unit.name.lowercase()}" }) }
                item { Text("Volume is weight times reps for weighted sets, without warm-ups.", Modifier.padding(horizontal = Edge), style = MaterialTheme.typography.bodySmall, color = Forge.colors.textMuted) } }
        }

        if (s.all.isNotEmpty()) item { MuscleSets(s.muscles, s.today) }

        if (s.exercises.isNotEmpty()) {
            val e = s.exercises.firstOrNull { it.key == exercise } ?: s.exercises.first()
            item { SectionTitle("Exercise progress") { TextButton({ choosing = true }, Modifier.heightIn(min = 48.dp)) { Text("Change") } } }
            item { ExerciseProgress(e, s, unit, session) }
        }
        if (body) item { SectionTitle("Body"); ListRow("Body measurements", onClick = metrics, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp)) }) }
    }
    picking?.let { which -> DatePick({ picking = null }, if (which == 0) s.from else s.to) { d ->
        val day = minOf(d, s.today)
        // Choosing a start after the end, or the reverse, moves the other end along with it.
        vm.range.value = if (which == 0) Range(Span.CUSTOM, day, maxOf(s.to, day)) else Range(Span.CUSTOM, minOf(s.from, day), day) } }
    goal?.let { id -> val g = s.goals.find { it.goal.id == id }; if (id.isEmpty() || g != null) key(id) { GoalSheet(app, g, s) { goal = null } } }
    season?.let { SeasonSheet(app, it.substringBefore('|'), it.substringAfter('|')) { season = null } }
    if (choosing) Sheet({ choosing = false }) {
        var query by remember { mutableStateOf("") }
        SearchField(query, { query = it }, "Search exercises")
        s.exercises.filter { it.name.contains(query, true) }.forEach { e -> ListRow(e.name, supporting = if (e.performances.size == 1) "1 workout" else "${e.performances.size} workouts", onClick = { exercise = e.key; choosing = false }) }
    }
}
private fun days(n: Int) = if (n == 1) "1 day" else "$n days"

@Composable
private fun RateRow(name: String, r: Rate) = Column(Modifier.fillMaxWidth().padding(Edge, 8.dp).semantics(mergeDescendants = true) { }) {
    Row { Text(name, Modifier.weight(1f).padding(end = 12.dp)); Text("${r.done} of ${r.total}", color = Forge.colors.textMuted) }
    Meter(r.fraction ?: 0f)
}

/** Fill and ink for one calendar day. Null fraction means nothing was scheduled. */
fun heat(c: ForgeColors, fraction: Float?): Pair<Color, Color> = when {
    fraction == null -> Color.Transparent to c.textMuted
    fraction <= 0f -> c.surfaceHigh to c.text
    fraction < .5f -> lerp(c.background, c.accent, .22f) to c.text
    fraction < 1f -> lerp(c.background, c.accent, .45f) to c.text
    else -> c.accent to c.onAccent
}

@Composable
private fun MonthHeat(s: ProgressState) {
    var back by rememberSaveable { mutableIntStateOf(0) }; var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val month = YearMonth.from(s.today).minusMonths(back.toLong())
    val first = listOfNotNull(s.days.firstOrNull { it.total > 0 }?.date, s.all.lastOrNull()?.let { LocalDate.parse(it.session.date) }).minOrNull() ?: s.today
    val byDate = remember(s.days) { s.days.associateBy { it.date } }; val workouts = remember(s.all) { s.all.groupBy { it.session.date } }
    fun describe(d: LocalDate): String { val day = byDate[d]; val w = workouts[d.toString()].orEmpty()
        return listOfNotNull(d.format(DateTimeFormatter.ofPattern("EEEE, MMM d")), if (day == null || day.total == 0) "nothing scheduled" else "${day.done} of ${day.total} done", w.joinToString { it.session.name }.ifBlank { null }).joinToString(", ") }
    Column(Modifier.padding(top = 20.dp)) {
        Row(Modifier.padding(start = Edge, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            IconAction(ForgeIcons.Left, "Previous month", { back++ }, enabled = month > YearMonth.from(first)); IconAction(ForgeIcons.Right, "Next month", { back-- }, enabled = back > 0)
        }
        Column(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(3.dp)) {
            Row(Modifier.clearAndSetSemantics { }) { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Box(Modifier.weight(1f), Alignment.Center) { Text(it, style = MaterialTheme.typography.labelSmall, color = Forge.colors.textMuted) } } }
            val lead = month.atDay(1).dayOfWeek.value - 1
            (0 until (lead + month.lengthOfMonth() + 6) / 7).forEach { w -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { repeat(7) { i ->
                val d = (w * 7 + i - lead + 1).takeIf { it in 1..month.lengthOfMonth() }?.let(month::atDay)
                if (d == null || d > s.today) Box(Modifier.weight(1f).height(48.dp).clearAndSetSemantics { }, Alignment.Center) { if (d != null) Text("${d.dayOfMonth}", style = MaterialTheme.typography.labelMedium, color = Forge.colors.line) }
                else { val (fill, ink) = heat(Forge.colors, byDate[d]?.fraction); val on = picked == d.toString()
                    Column(Modifier.weight(1f).height(48.dp).clip(MaterialTheme.shapes.small).background(fill).then(if (on) Modifier.border(2.dp, Forge.colors.text, MaterialTheme.shapes.small) else Modifier)
                        .clickable { picked = if (on) null else d.toString() }.semantics { contentDescription = describe(d); selected = on }, Arrangement.Center, Alignment.CenterHorizontally) {
                        Text("${d.dayOfMonth}", Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.labelMedium, color = ink)
                        if (workouts[d.toString()] != null) Box(Modifier.size(5.dp).background(ink, CircleShapeDot))
                    } }
            } } }
        }
        Text(picked?.let { describe(LocalDate.parse(it)) } ?: "Stronger color means more of the day was done. A dot marks a workout.", Modifier.padding(Edge, 10.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    }
}
private val CircleShapeDot = androidx.compose.foundation.shape.CircleShape

fun recordName(k: Lifting.RecordKind) = when (k) { Lifting.RecordKind.WEIGHT -> "Heaviest set"; Lifting.RecordKind.ESTIMATED_1RM -> "Estimated 1-rep max"; Lifting.RecordKind.REPS -> "Most reps"; Lifting.RecordKind.DURATION -> "Longest"; Lifting.RecordKind.DISTANCE -> "Farthest" }
fun recordValue(k: Lifting.RecordKind, v: Double, u: WeightUnit) = when (k) { Lifting.RecordKind.WEIGHT, Lifting.RecordKind.ESTIMATED_1RM -> "${v.trim()} ${u.name.lowercase()}"; Lifting.RecordKind.REPS -> "${v.toInt()} reps"; Lifting.RecordKind.DURATION -> clock(v.toLong()); Lifting.RecordKind.DISTANCE -> "${v.trim()} m" }

@Composable
private fun ExerciseProgress(e: ExerciseHistory, s: ProgressState, unit: WeightUnit, session: (String) -> Unit) = Column {
    val dates = remember(s.all) { s.all.associate { it.session.id to LocalDate.parse(it.session.date) } }
    val points = remember(e, unit, s.from, s.to) { e.performances.filter { dates[it.sessionId]!! in s.from..s.to }.flatMap { p -> Lifting.bests(p, unit).map { (k, v) -> Triple(k, dates[p.sessionId]!!, v) } }.groupBy { it.first } }
    var kind by rememberSaveable(e.key) { mutableStateOf<Lifting.RecordKind?>(null) }
    Text(e.name, Modifier.padding(horizontal = Edge), style = MaterialTheme.typography.titleLarge)
    if (points.size > 1) Choices(points.keys.toList(), { it == (kind?.takeIf(points::containsKey) ?: points.keys.first()) }, ::recordName, { kind = it }, Modifier.padding(horizontal = Edge))
    val k = kind?.takeIf(points::containsKey) ?: points.keys.firstOrNull()
    if (k == null) Text("No sets in this range.", Modifier.padding(Edge, 8.dp), color = Forge.colors.textMuted)
    else {
        Chart(recordName(k), timeMarks(points[k]!!.map { it.second to it.third }), { recordValue(k, it, unit) }, line = true, whole = k == Lifting.RecordKind.REPS || k == Lifting.RecordKind.DURATION, axisFormat = { if (k == Lifting.RecordKind.DURATION) clock(it.toLong()) else compact(it) })
        if (k == Lifting.RecordKind.ESTIMATED_1RM) Text("Calculated from sets of 1 to 10 reps (Epley formula). It is an estimate, not a tested lift.", Modifier.padding(horizontal = Edge), style = MaterialTheme.typography.bodySmall, color = Forge.colors.textMuted)
    }
    val records = remember(e, unit) { Lifting.records(e.performances, unit).values.toList() }
    if (records.isNotEmpty()) Text("Personal records, all time", Modifier.padding(start = Edge, top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    records.forEach { r -> ListRow(recordValue(r.kind, r.value, unit), supporting = "${recordName(r.kind)}, ${dates[r.sessionId]!!.format(longFormat)}", onClick = { session(r.sessionId) }, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp)) }) }
}

@Composable
fun MetricsScreen(app: ForgeApp, back: () -> Unit) {
    val all by app.metrics.all.collectAsStateWithLifecycle(null); val unit = LocalSettings.current.unit; val scope = rememberMainScope()
    var type by rememberSaveable { mutableStateOf(MetricType.WEIGHT) }; var editing by remember { mutableStateOf<BodyMetric?>(null) }; var deleting by remember { mutableStateOf<BodyMetric?>(null) }
    val u = type.unit(unit); val today = LocalDate.now()
    fun run(f: suspend () -> Unit) { app.launchWrite(f) }
    SubScreen("Body measurements", back, bottom = { Box(Modifier.background(Forge.colors.background).navigationBarsPadding().padding(Edge, 12.dp)) { ForgeButton("Add ${type.label.lowercase()}", { editing = BodyMetric(type = type.name, date = today.toString(), value = 0.0, unit = u) }, Modifier.fillMaxWidth(), ForgeIcons.Add) } }) { p ->
        val rows = all?.filter { it.type == type.name } ?: return@SubScreen
        LazyColumn(Modifier.fillMaxSize(), contentPadding = p) {
            item { Choices(MetricType.entries, { it == type }, { it.label }, { type = it }, Modifier.padding(horizontal = Edge)) }
            if (rows.isEmpty()) item { EmptyState("No entries yet", "Add one whenever you like. Nothing here is required.") }
            else {
                item { Chart(type.label, timeMarks(rows.reversed().map { LocalDate.parse(it.date) to MetricType.convert(it.value, it.unit, u) }), { "${it.trim()} $u" }, line = true) }
                items(rows, { it.id }) { m -> ListRow("${MetricType.convert(m.value, m.unit, u).trim()} $u", supporting = listOf(LocalDate.parse(m.date).format(longFormat), m.notes).filter { it.isNotBlank() }.joinToString(" · "), onClick = { editing = m }, trailing = { IconAction(ForgeIcons.Trash, "Delete entry", { deleting = m }, tint = Forge.colors.textMuted) }) }
            }
        }
    }
    editing?.let { m -> Sheet({ editing = null }) {
        var text by remember { mutableStateOf(if (m.value == 0.0) "" else m.value.field()) }; var notes by remember { mutableStateOf(m.notes) }; var date by remember { mutableStateOf(LocalDate.parse(m.date)) }; var pick by remember { mutableStateOf(false) }
        Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
            Text(type.label, style = MaterialTheme.typography.headlineSmall)
            Field(text, { text = it }, "Value", number = true, suffix = m.unit)
            QuietButton(date.format(longFormat), { pick = true }, Modifier.fillMaxWidth())
            Field(notes, { notes = it }, "Notes")
            ForgeButton("Save", { text.number()?.let { v -> run { app.metrics.save(m.copy(value = v, notes = notes.trim(), date = date.toString())) }; editing = null } }, Modifier.fillMaxWidth(), enabled = (text.number() ?: 0.0) > 0)
        }
        if (pick) DatePick({ pick = false }, date) { date = minOf(it, today) }
    } }
    deleting?.let { m -> Confirm("Delete this entry?", "${m.value.trim()} ${m.unit} on ${LocalDate.parse(m.date).format(longFormat)} will be removed.", "Delete", { run { app.metrics.delete(m.id) } }, { deleting = null }) }
}
