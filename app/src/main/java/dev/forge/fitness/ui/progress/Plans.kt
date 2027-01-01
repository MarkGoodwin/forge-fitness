package dev.forge.fitness.ui.progress

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.MetricType
import dev.forge.fitness.domain.*
import dev.forge.fitness.ui.LocalSettings
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.ui.today.DatePick
import dev.forge.fitness.ui.train.ExercisePicker
import dev.forge.fitness.ui.train.Figure
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val full: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")
private fun String.day() = LocalDate.parse(this).format(full)

@Composable
internal fun Meter(fraction: Float) = Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).clip(MaterialTheme.shapes.extraSmall).background(Forge.colors.line)) { Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Forge.colors.chart)) }

// ---------- Goals ----------

data class GoalRow(val goal: Goal, val exercise: Exercise?, val progress: GoalProgress)

private fun suffix(kind: GoalKind, unit: WeightUnit) = when (kind) { GoalKind.WEIGHT, GoalKind.BODY_WEIGHT -> unit.name.lowercase(); GoalKind.REPS -> "reps"; GoalKind.SECONDS -> "sec" }
private fun Goal.amount(v: Double) = "${v.trim()} ${suffix(kind, unit ?: WeightUnit.LB)}"
private fun kinds(t: Tracking?) = when (t) { Tracking.WEIGHT_REPS -> listOf(GoalKind.WEIGHT, GoalKind.REPS); Tracking.REPS -> listOf(GoalKind.REPS); null -> listOf(GoalKind.BODY_WEIGHT); else -> listOf(GoalKind.SECONDS) }

fun goalTitle(r: GoalRow) = (r.exercise?.name ?: "Body weight") + ", " + r.goal.amount(r.goal.target)
fun goalText(r: GoalRow): String {
    val now = r.progress.now?.let(r.goal::amount); val days = r.progress.daysLeft
    return when {
        r.progress.reached -> if (r.goal.kind == GoalKind.BODY_WEIGHT) "Reached. You are at $now." else "Reached. Your best is $now."
        days < 0 -> "Ended ${r.goal.due.day()}." + (now?.let { " You got to $it." } ?: "") + " Tap to pick a new date."
        else -> (now?.let { if (r.goal.kind == GoalKind.BODY_WEIGHT) "$it now. " else "$it so far. " } ?: "Nothing logged yet. ") + when (days) { 0L -> "Today is the last day."; 1L -> "1 day left."; else -> "$days days left, until ${r.goal.due.day()}." }
    }
}

@Composable
fun GoalItem(r: GoalRow, open: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Edit goal", onClick = open).padding(Edge, 10.dp).semantics(mergeDescendants = true) { }) {
    Text(goalTitle(r), style = MaterialTheme.typography.bodyLarge)
    Text(goalText(r), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    Meter(r.progress.fraction)
}

/** Adds a goal, or changes [old]. Where you stand now is saved with a new goal, so the bar starts there. */
@Composable
fun GoalSheet(app: ForgeApp, old: GoalRow?, s: ProgressState, dismiss: () -> Unit) {
    val mine = LocalSettings.current.unit; val unit = old?.goal?.unit ?: mine
    var exerciseId by rememberSaveable { mutableStateOf(old?.goal?.exerciseId) }; val known by app.library.exercises.collectAsState(emptyList()); val exercise = known.find { it.id == exerciseId } ?: old?.exercise?.takeIf { it.id == exerciseId }
    var kind by rememberSaveable { mutableStateOf(old?.goal?.kind ?: GoalKind.WEIGHT) }
    var target by rememberSaveable { mutableStateOf(old?.goal?.target?.field().orEmpty()) }; var until by rememberSaveable { mutableStateOf(old?.goal?.due ?: s.today.plusMonths(3).toString()) }; val due = LocalDate.parse(until)
    var weight by rememberSaveable { mutableStateOf("") }; var picking by remember { mutableStateOf(false) }; var dating by remember { mutableStateOf(false) }; var deleting by remember { mutableStateOf(false) }
    val body = kind == GoalKind.BODY_WEIGHT; val needsWeight = body && s.weight == null
    val ready = (target.number() ?: 0.0) > 0 && (body || exercise != null) && (!needsWeight || (weight.number() ?: 0.0) > 0)
    fun save() {
        val t = target.number() ?: return; val now = weight.number()
        var g = Goal(old?.goal?.id ?: newId(), kind, exerciseId.takeIf { !body }, t, unit.takeIf { body || kind == GoalKind.WEIGHT }, due.toString(), old?.goal?.created ?: s.today.toString())
        val same = old != null && old.goal.kind == kind && old.goal.exerciseId == g.exerciseId
        g = g.copy(start = if (same) old.goal.start else if (body) s.weight?.let { MetricType.convert(it.value, it.unit, unit.name.lowercase()) } ?: now else Goals.best(g, s.all))
        app.launchWrite { if (needsWeight && now != null) app.metrics.setWeight(now, unit, s.today); app.care.saveGoal(g) }; dismiss()
    }
    Sheet(dismiss) { Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
        Text(if (old == null) "New goal" else "Goal", style = MaterialTheme.typography.headlineSmall)
        Choices(listOf(false, true), { it == body }, { if (it) "Body weight" else "An exercise" }, { kind = if (it) GoalKind.BODY_WEIGHT else kinds(exercise?.tracking ?: Tracking.WEIGHT_REPS).first() })
        if (!body) QuietButton(exercise?.name ?: "Choose an exercise", { picking = true }, Modifier.fillMaxWidth())
        val options = kinds(exercise?.tracking)
        if (!body && exercise != null && options.size > 1) Choices(options, { it == kind }, { if (it == GoalKind.WEIGHT) "Weight" else "Reps in one set" }, { kind = it })
        if (needsWeight) Field(weight, { weight = it }, "Your weight now", number = true, suffix = unit.name.lowercase())
        Field(target, { target = it }, when (kind) { GoalKind.WEIGHT -> "Weight to lift"; GoalKind.REPS -> "Reps to reach"; GoalKind.SECONDS -> "Time to reach"; GoalKind.BODY_WEIGHT -> "Weight to reach" }, number = true, suffix = suffix(kind, unit))
        QuietButton("By ${due.format(full)}", { dating = true }, Modifier.fillMaxWidth())
        Text(if (body) "Forge compares it with the last body weight you saved." else if (kind == GoalKind.WEIGHT) "It counts once you log a set with this weight for one rep or more. Warm-ups do not count." else "It counts once you log it in one set. Warm-ups do not count.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
        ForgeButton("Save goal", ::save, Modifier.fillMaxWidth(), enabled = ready)
        if (old != null) QuietButton("Delete", { deleting = true }, Modifier.fillMaxWidth(), ForgeIcons.Trash, danger = true)
    } }
    if (picking) ExercisePicker(app, { picking = false }) { e -> exerciseId = e.id; if (kind !in kinds(e.tracking)) kind = kinds(e.tracking).first() }
    if (dating) DatePick({ dating = false }, due) { until = maxOf(it, s.today).toString() }
    if (deleting && old != null) Confirm("Delete this goal?", "Your workouts stay.", "Delete", { app.launchWrite { app.care.deleteGoal(old.goal.id) }; dismiss() }, { deleting = false })
}

// ---------- Sets per muscle ----------

/** One bar for each muscle trained this week, then the ones that had nothing. */
@Composable
fun MuscleSets(rows: List<MuscleWeek>, today: LocalDate) = Column(Modifier.padding(horizontal = Edge)) {
    Text("Sets per muscle, last 7 days", Modifier.padding(top = 20.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    val (some, none) = rows.partition { it.sets > 0 }; val top = some.maxOfOrNull { it.sets } ?: 1.0
    some.forEach { m -> Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { }) {
        Row { Text(m.muscle, Modifier.weight(1f).padding(end = 12.dp)); Text(if (m.sets == 1.0) "1 set" else "${m.sets.trim()} sets", color = Forge.colors.textMuted) }
        Meter((m.sets / top).toFloat())
    } }
    if (none.isNotEmpty()) {
        Text("Nothing this week", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelMedium, color = Forge.colors.amber)
        none.forEach { m -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) { }) {
            Text(m.muscle, Modifier.weight(1f)); Text(m.last?.let { d -> "${java.time.temporal.ChronoUnit.DAYS.between(d, today)} days ago" } ?: "Never", color = Forge.colors.textMuted)
        } }
    }
    Text("A muscle an exercise also works gets half a set. Warm-ups do not count.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Forge.colors.textMuted)
}

// ---------- Seasons ----------

fun SeasonTest.text() = "${value.trim()} $unit"
fun seasonText(s: SeasonSummary): String = listOfNotNull(
    if (s.stopped) "Turned off after ${s.season.length} days" else if (s.season.finished) "Finished ${s.season.end.format(full)}" else "Day ${s.season.day} of ${s.season.length}", if (s.scheduled > 0) "${s.percent}% done" else null,
    if (s.start != null && s.end != null) "${s.start.text()}, then ${s.end.text()}" else s.start?.let { "started at ${it.text()}" }).joinToString(" · ")

/** One season: how it went, and a maximum test at each end. Opened from Today and from Progress. */
@Composable
fun SeasonSheet(app: ForgeApp, activityId: String, start: String, dismiss: () -> Unit) {
    val today = remember { app.activities.today() }; val all by remember { app.care.seasons(today) }.collectAsState(null)
    val s = all?.find { it.activity.id == activityId && it.season.start.toString() == start } ?: return
    val latest = all.orEmpty().first { it.activity.id == activityId } == s
    val guess by produceState("reps", activityId) { value = app.testUnit(activityId) }
    Sheet(dismiss) { Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(12.dp)) {
        Text(s.activity.name, style = MaterialTheme.typography.headlineSmall)
        Text("${s.season.start.format(full)} to ${s.season.end.format(full)}. " + if (s.stopped) "You turned this season off." else if (s.season.finished) "This season is over." else "Day ${s.season.day} of ${s.season.length}.", color = Forge.colors.textMuted)
        Row(Modifier.fillMaxWidth()) { Figure("${s.percent}%", "${s.done} of ${s.scheduled} days done", Modifier.weight(1f)); Figure("${s.bestRun}", if (s.bestRun == 1) "Day in a row, at best" else "Days in a row, at best", Modifier.weight(1f)) }
        Text("Your best in one go", Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text("Do as many as you can, or hold as long as you can. Test at the start and again in the last week.", color = Forge.colors.textMuted)
        TestRow(app, s, TestPoint.START, s.start, s.end?.unit ?: guess, today)
        if (s.canRetest || s.end != null) TestRow(app, s, TestPoint.END, s.end, s.start?.unit ?: guess, today)
        s.change?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Forge.colors.accent) }
        if (s.season.finished && !s.stopped && latest && !s.activity.archived) ForgeButton("Start another ${s.season.length} days", { app.launchWrite { app.activities.startSeason(activityId) }; dismiss() }, Modifier.fillMaxWidth())
    } }
}

@Composable
private fun TestRow(app: ForgeApp, s: SeasonSummary, point: TestPoint, saved: SeasonTest?, guess: String, today: LocalDate) {
    var open by rememberSaveable { mutableStateOf(false) }; val name = if (point == TestPoint.START) "At the start" else "At the end"
    if (!open) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.bodyLarge); Text(saved?.let { "${it.text()} on ${it.date.day()}" } ?: "Not recorded", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted) }
        QuietButton(if (saved == null) "Record" else "Change", { open = true })
    } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var text by rememberSaveable { mutableStateOf(saved?.value?.field().orEmpty()) }; var unit by rememberSaveable(guess) { mutableStateOf(saved?.unit ?: guess) }
        Field(text, { text = it }, name, number = true, suffix = unit)
        Choices(listOf("reps", "sec"), { it == unit }, { if (it == "reps") "Reps" else "Seconds" }, { unit = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (saved != null) QuietButton("Remove", { app.launchWrite { app.care.deleteTest(saved) }; open = false }, Modifier.weight(1f).heightIn(min = 52.dp)) else QuietButton("Cancel", { open = false }, Modifier.weight(1f).heightIn(min = 52.dp))
            ForgeButton("Save", { text.number()?.let { v -> app.launchWrite { app.care.saveTest(SeasonTest(s.activity.id, s.season.start.toString(), point, v, unit, saved?.date ?: today.toString())) } }; open = false }, Modifier.weight(1f), enabled = (text.number() ?: 0.0) > 0)
        }
    }
}
