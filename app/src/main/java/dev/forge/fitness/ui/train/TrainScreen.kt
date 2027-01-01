package dev.forge.fitness.ui.train

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.domain.*
import dev.forge.fitness.ui.LocalSettings
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.ui.today.DatePick
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class TrainNav(val program: (String) -> Unit, val programs: () -> Unit, val presets: () -> Unit, val exercises: () -> Unit, val workout: (String) -> Unit, val newWorkout: () -> Unit, val active: () -> Unit, val import: () -> Unit, val settings: () -> Unit)

/** Days of the plan shown before "Show the whole week". */
private const val SOON = 3

@Composable
fun TrainScreen(app: ForgeApp, nav: TrainNav, padding: PaddingValues) {
    val today by app.today.collectAsState(LocalDate.now())
    val programs by app.programs.programs.collectAsState(null); val programDays by app.programs.days.collectAsState(emptyList())
    val program = programs?.firstOrNull { it.status != ProgramStatus.INACTIVE }
    val days by remember(today) { app.programs.observePlan(today, 7) }.collectAsState(emptyList())
    val templates by app.library.templates.collectAsState(null)
    val open by app.workouts.open.collectAsState(null)
    var query by rememberSaveable { mutableStateOf("") }
    val outlines by app.library.outlines.collectAsState(null); val rest = LocalSettings.current.restSec
    var muscle by rememberSaveable { mutableStateOf<String?>(null) }; var have by rememberSaveable { mutableStateOf(listOf<String>()) }; var limit by rememberSaveable { mutableStateOf<Int?>(null) }; var more by rememberSaveable { mutableStateOf(false) }
    var day by remember { mutableStateOf<PlannedDay?>(null) }; var moving by remember { mutableStateOf<PlannedDay?>(null) }
    var wholeWeek by rememberSaveable { mutableStateOf(false) }; var turned by rememberSaveable { mutableStateOf(listOf<String>()) }
    val scope = rememberMainScope()
    LazyColumn(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp)) {
        item { ScreenTitle("Train") { IconAction(ForgeIcons.Settings, "Settings", nav.settings) } }
        open?.let { o -> item { ListRow(o.name, Modifier.background(Forge.colors.surfaceHigh), if (o.status == SessionStatus.PAUSED) "Paused" else "In progress", nav.active, trailing = { ForgeButton("Resume", { scope.launch { app.workouts.resumeOpen(); nav.active() } }, icon = ForgeIcons.Play) }) } }

        if (programs != null) item { Column {
            SectionTitle("Program", Modifier.offset(y = (-8).dp))
            if (program == null) Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(8.dp)) {
                Text("You are not on a program. A program decides which workout you do on which day.", color = Forge.colors.textMuted)
                ForgeButton(if (programs!!.isEmpty()) "Add a program" else "Choose a program", nav.programs, Modifier.fillMaxWidth())
            } else {
                ListRow(program.name, supporting = programStatus(program, today), onClick = { nav.program(program.id) }, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp), Forge.colors.textMuted) })
                Row(Modifier.padding(horizontal = Edge, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
                    QuietButton("Change program", nav.programs, Modifier.weight(1f))
                    val over = ProgramSchedule.finished(program, today)
                    QuietButton(if (over) "Start again" else if (program.status == ProgramStatus.PAUSED) "Resume" else "Pause", { scope.launch { if (over) app.programs.activate(program.id) else if (program.status == ProgramStatus.PAUSED) app.programs.resume(program.id) else app.programs.pause(program.id) } }, Modifier.weight(1f))
                }
            }
        } }
        if (days.any { it.plan != PlannedWorkout.None }) {
            item { SectionTitle("Coming up") }
            items(if (wholeWeek) days else days.take(SOON), { it.date.toString() }) { d ->
                ListRow(d.template?.name ?: if (d.plan == PlannedWorkout.Rest) "Rest" else "Nothing planned", Modifier.animateItem(), onClick = { day = d },
                    leading = { Column(Modifier.width(44.dp)) { Text(if (d.date == today) "Today" else d.date.format(DateTimeFormatter.ofPattern("EEE")), style = MaterialTheme.typography.labelMedium, color = if (d.date == today) Forge.colors.accent else Forge.colors.textMuted); Text("${d.date.dayOfMonth}", style = MaterialTheme.typography.titleMedium) } })
            }
            item { TextButton({ wholeWeek = !wholeWeek }, Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) { Text(if (wholeWeek) "Show fewer days" else "Show the whole week"); Icon(if (wholeWeek) ForgeIcons.Up else ForgeIcons.Down, null) } }
        }

        item { SectionTitle("Workouts") { IconAction(ForgeIcons.Add, "New workout", nav.newWorkout) } }
        val all = templates
        if (all != null && all.isEmpty()) item { EmptyState("No workouts yet", "Import your programs from a library file, or build a workout yourself.") { ForgeButton("Import a library file", nav.import, Modifier.fillMaxWidth()); QuietButton("New workout", nav.newWorkout, Modifier.fillMaxWidth()) } }
        else if (all != null) {
            val found = outlines.orEmpty(); val equipment = found.flatMap { o -> o.exercises.map { it.equipment }.distinct() }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
            if (all.size > SMALL) {
                item { SearchField(query, { query = it }, "Search workouts") }
                item { ChoiceRow(muscles.filter { m -> found.any { m in it.muscles } }, { it == muscle }, { it }, { muscle = if (muscle == it) null else it }) }
                item { Column {
                    val set = have.size + if (limit == null) 0 else 1
                    TextButton({ more = !more }, Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) { Text("Equipment and time" + if (set > 0) " ($set)" else ""); Icon(if (more) ForgeIcons.Up else ForgeIcons.Down, null) }
                    if (more) {
                        Text("What you have", Modifier.padding(horizontal = Edge), style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted)
                        ChoiceRow(listOf(Finder.NOTHING) + equipment, { it in have }, { it }, { have = when { it in have -> have - it; it == Finder.NOTHING -> listOf(it); else -> have - Finder.NOTHING + it } })
                        Text("Time you have", Modifier.padding(start = Edge, top = 4.dp), style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted)
                        ChoiceRow(listOf(10, 20, 30, 45, 60), { it == limit }, { "$it min" }, { limit = if (limit == it) null else it })
                    }
                } }
            }
            val m = muscle; val filtered = query.isNotBlank() || m != null || have.isNotEmpty() || limit != null
            val hits = found.filter { o -> (o.template.name.contains(query.trim(), true) || o.template.category.contains(query.trim(), true)) && Finder.possible(o, have.toSet()) && (limit == null || o.minutes(rest) <= limit!!) }
            val byId = hits.associateBy { it.template.id }
            val main = if (m == null) hits else hits.filter { it.mainly(m).isNotEmpty() }.sortedByDescending { it.mainly(m).size }; val partly = if (m == null) emptyList() else hits.filter { it !in main && it.partly(m).isNotEmpty() }
            val inProgram = programDays.filter { it.programId == program?.id }.mapNotNull { it.templateId }.toSet()
            val groups = Groups.of(main.map { it.template }, program?.name, inProgram) + listOfNotNull(partly.takeIf { it.isNotEmpty() }?.let { l -> WorkoutGroup("Also works ${m!!.lowercase()}", l.map { it.template }) })
            groups(groups, turned, { turned = if (it in turned) turned - it else turned + it }, filtered || all.size <= SMALL) { t ->
                val o = byId.getValue(t.id); val why = if (m == null) emptyList() else if (o in partly) o.partly(m) else o.mainly(m)
                ListRow(t.name, Modifier.animateItem(), (if (why.isEmpty()) "" else why.joinToString(", ") { it.name } + "\n") + "About ${o.minutes(rest)} min", { nav.workout(t.id) })
            }
            if (outlines != null && groups.isEmpty()) item { EmptyState("No workouts match", "Try fewer filters.") { QuietButton("Clear filters", { query = ""; muscle = null; have = emptyList(); limit = null }) } }
        }

        item { SectionTitle("More") }
        item { ListRow("Exercises", supporting = "Look one up, add your own, or hide the ones you never use", onClick = nav.exercises, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp), Forge.colors.textMuted) }) }
        item { ListRow("Presets", supporting = "Switch to another program and its dailies in one tap", onClick = nav.presets, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp), Forge.colors.textMuted) }) }
    }
    day?.let { d -> DaySheet(d, templates.orEmpty(), { day = null }, { t -> scope.launch { app.changePlan(d.date) { app.programs.setWorkout(d.date, t); "Workout changed" } } }, { scope.launch { app.changePlan(d.date) { app.programs.setRest(d.date); "Rest day set" } } }, { scope.launch { app.changePlan(d.date) { app.programs.clearOverride(d.date); "Back to the program" } } }, { moving = d }) }
    moving?.let { d -> DatePick({ moving = null }, d.date.plusDays(1)) { to -> d.template?.let { t -> if (to != d.date) scope.launch { app.changePlan(minOf(d.date, to)) { app.programs.move(t.id, d.date, to); "Moved to ${to.format(DateTimeFormatter.ofPattern("EEEE, MMM d"))}" } } } } }
}

/** With this many workouts or fewer, nothing is folded away and there is nothing to search. */
private const val SMALL = 6

/** Groups that open and close. All but the program's own start closed, unless [open]. [turned] holds the ones that were switched by hand. */
private fun LazyListScope.groups(groups: List<WorkoutGroup>, turned: List<String>, turn: (String) -> Unit, open: Boolean, row: @Composable androidx.compose.foundation.lazy.LazyItemScope.(WorkoutTemplate) -> Unit) = groups.forEach { g ->
    // Searching opens every group. Closing one then does not close it for good.
    val key = "$open ${g.title}"; val shown = (open || g.title.startsWith("In ")) != (key in turned)
    item(key = "group-${g.title}") { GroupHeader(g, shown) { turn(key) } }
    if (shown) items(g.templates, { it.id }) { row(it) }
}

@Composable
private fun GroupHeader(g: WorkoutGroup, open: Boolean, turn: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close" else "Open", onClick = turn).heightIn(min = 56.dp).padding(start = Edge, end = 8.dp)
    .semantics(mergeDescendants = true) { heading(); stateDescription = if (open) "Open" else "Closed" }, verticalAlignment = Alignment.CenterVertically) {
    Text(g.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Forge.colors.accent)
    Text("${g.templates.size}", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    Icon(if (open) ForgeIcons.Up else ForgeIcons.Down, null, Modifier.padding(12.dp), Forge.colors.textMuted)
}

/** The list of workouts to pick from inside a sheet, in the same groups as on Train. */
@Composable
fun WorkoutChoices(templates: List<WorkoutTemplate>, pick: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }; var turned by rememberSaveable { mutableStateOf(listOf<String>()) }; val few = templates.size <= SMALL
    if (!few) SearchField(query, { query = it }, "Search workouts")
    val hits = templates.filter { it.name.contains(query.trim(), true) || it.category.contains(query.trim(), true) }
    if (hits.isEmpty() && templates.isNotEmpty()) Text("No workouts match.", Modifier.padding(Edge, 12.dp), color = Forge.colors.textMuted)
    Groups.of(hits).forEach { g -> key(g.title) {
        val open = few || query.isNotBlank(); val name = "$open ${g.title}"; val shown = open != (name in turned)
        GroupHeader(g, shown) { turned = if (name in turned) turned - name else turned + name }
        if (shown) g.templates.forEach { t -> ListRow(t.name, onClick = { pick(t.id) }) }
    } }
}

@Composable
private fun DaySheet(d: PlannedDay, templates: List<WorkoutTemplate>, dismiss: () -> Unit, set: (String) -> Unit, rest: () -> Unit, reset: () -> Unit, move: () -> Unit) = Sheet(dismiss) {
    fun then(f: () -> Unit): () -> Unit = { f(); dismiss() }
    Text(d.date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), Modifier.padding(Edge, 4.dp), style = MaterialTheme.typography.headlineSmall)
    Text("This changes only this day. To change every week, edit the program.", Modifier.padding(Edge, 4.dp), color = Forge.colors.textMuted)
    if (d.template != null) ListRow("Move ${d.template.name}", supporting = "If the new day has a workout, the two trade places", onClick = then(move))
    ListRow("Rest day", onClick = then(rest)); ListRow("Follow the program", supporting = "Undo any change for this day", onClick = then(reset))
    SectionTitle("Use another workout")
    WorkoutChoices(templates) { set(it); dismiss() }
}
