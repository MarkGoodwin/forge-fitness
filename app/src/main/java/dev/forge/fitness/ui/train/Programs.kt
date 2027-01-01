package dev.forge.fitness.ui.train

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.ProgramSchedule
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private fun String.day() = LocalDate.parse(this).format(DateTimeFormatter.ofPattern("MMMM d"))
private fun dayName(mode: ProgramMode, i: Int) = if (mode == ProgramMode.WEEKLY) DayOfWeek.of(i + 1).getDisplayName(TextStyle.FULL, Locale.getDefault()) else "Day ${i + 1}"

/** Whether a program is in use, in one line. */
fun programStatus(p: Program, today: LocalDate): String = when {
    ProgramSchedule.finished(p, today) -> "Finished"
    p.status == ProgramStatus.ACTIVE -> "On now" + (p.startDate?.let { s -> p.lengthDays?.let { ", day ${ChronoUnit.DAYS.between(LocalDate.parse(s), today) + 1} of $it" } ?: ", since ${s.day()}" } ?: "")
    p.status == ProgramStatus.PAUSED -> "Paused" + (p.pausedOn?.let { " since ${it.day()}" } ?: "")
    else -> "Not in use"
}

private fun shape(p: Program, days: List<ProgramDay>): String {
    val n = days.count { it.templateId != null }; val workouts = if (n == 1) "1 workout" else "$n workouts"
    return if (p.mode == ProgramMode.WEEKLY) "$workouts a week" else "$workouts in ${(days.maxOfOrNull { it.dayIndex } ?: 0) + 1} days, then it repeats"
}

@Composable
fun ProgramList(app: ForgeApp, open: (String) -> Unit, add: () -> Unit, back: () -> Unit) {
    val all by app.programs.programs.collectAsState(null); val days by app.programs.days.collectAsState(emptyList()); val today by app.today.collectAsState(LocalDate.now())
    SubScreen("Programs", back, bottom = { if (all?.isNotEmpty() == true) Box(Modifier.background(Forge.colors.background).navigationBarsPadding().padding(Edge, 12.dp)) { QuietButton("New program", add, Modifier.fillMaxWidth().heightIn(min = 52.dp), ForgeIcons.Add) } }) { p -> LazyColumn(Modifier.fillMaxSize(), contentPadding = p) {
        val list = all ?: return@LazyColumn
        if (list.isEmpty()) item { EmptyState("No programs yet", "A program puts your workouts on days of the week, or in a cycle that repeats.") { ForgeButton("New program", add, Modifier.fillMaxWidth()) } }
        else item { Text("You follow one program at a time. Tap one to see its days, start it or change it.", Modifier.padding(Edge, 4.dp), color = Forge.colors.textMuted) }
        val (now, others) = list.partition { it.status != ProgramStatus.INACTIVE }
        fun rows(title: String, some: List<Program>) { if (some.isEmpty()) return
            item(title) { SectionTitle(title) }
            items(some, { it.id }) { x -> ListRow(x.name, Modifier.animateItem(), listOf(if (x.status == ProgramStatus.INACTIVE) "" else programStatus(x, today), shape(x, days.filter { it.programId == x.id }), x.sourceRef).filter { it.isNotBlank() }.joinToString(" · "), { open(x.id) }, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp), Forge.colors.textMuted) }) }
        }
        rows("Your program", now); rows(if (now.isEmpty()) "Saved programs" else "Other programs", others)
    } }
}

/** One program: its days, and every action on it. Changing the days happens in [ProgramEditor]. */
@Composable
fun ProgramDetail(app: ForgeApp, id: String, edit: () -> Unit, workout: (String) -> Unit, back: () -> Unit) {
    val programs by app.programs.programs.collectAsState(null); val allDays by app.programs.days.collectAsState(emptyList()); val templates by app.library.templates.collectAsState(emptyList())
    val today by app.today.collectAsState(LocalDate.now()); val scope = rememberMainScope()
    var starting by remember { mutableStateOf(false) }; var stopping by remember { mutableStateOf(false) }; var deleting by remember { mutableStateOf(false) }
    val p = programs?.find { it.id == id }; val days = allDays.filter { it.programId == id }.associateBy { it.dayIndex }; val names = templates.associate { it.id to it.name }
    val other = programs?.firstOrNull { it.status != ProgramStatus.INACTIVE && it.id != id }
    fun start() { scope.launch { app.programs.activate(id) } }
    SubScreen(p?.name.orEmpty(), back, bottom = { if (p != null) Row(Modifier.background(Forge.colors.background).navigationBarsPadding().padding(Edge, 12.dp), Arrangement.spacedBy(8.dp)) {
        val size = Modifier.weight(1f).heightIn(min = 52.dp)
        when {
            p.status == ProgramStatus.INACTIVE -> ForgeButton("Start program", { if (other != null) starting = true else start() }, size, ForgeIcons.Play)
            ProgramSchedule.finished(p, today) -> { QuietButton("Stop", { stopping = true }, size); ForgeButton("Start again", ::start, size) }
            p.status == ProgramStatus.PAUSED -> { QuietButton("Stop", { stopping = true }, size); ForgeButton("Resume", { scope.launch { app.programs.resume(id) } }, size) }
            else -> { QuietButton("Stop", { stopping = true }, size); QuietButton("Pause", { scope.launch { app.programs.pause(id) } }, size) }
        }
    } }) { pad -> LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        if (p == null) return@LazyColumn
        item { Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(8.dp)) {
            Text(programStatus(p, today), style = MaterialTheme.typography.titleMedium, color = if (p.status == ProgramStatus.ACTIVE) Forge.colors.accent else if (p.status == ProgramStatus.PAUSED) Forge.colors.amber else Forge.colors.text)
            Text(listOf(p.description, if (p.sourceRef.isBlank()) "" else "Source: ${p.sourceRef}").filter { it.isNotBlank() }.joinToString("\n").ifBlank { shape(p, days.values.toList()) }, color = Forge.colors.textMuted)
            Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) { QuietButton("Edit", edit, Modifier.weight(1f), ForgeIcons.Edit); QuietButton("Delete", { deleting = true }, Modifier.weight(1f), ForgeIcons.Trash, danger = true) }
        } }
        item { SectionTitle(if (p.mode == ProgramMode.WEEKLY) "Your week" else "The cycle") }
        val now = if (p.status == ProgramStatus.ACTIVE) ProgramSchedule.dayIndex(p, days.values.toList(), today) else null
        items(if (p.mode == ProgramMode.WEEKLY) 7 else (days.keys.maxOrNull() ?: 0) + 1) { i ->
            val t = days[i]?.templateId
            ListRow(names[t] ?: days[i]?.label.orEmpty().ifBlank { "Rest" }, supporting = dayName(p.mode, i) + if (i == now) ", today" else "", onClick = if (t != null && t in names) ({ workout(t) }) else null, trailing = { if (t != null && t in names) Icon(ForgeIcons.Right, null, Modifier.padding(12.dp), Forge.colors.textMuted) })
        }
    } }
    if (starting && p != null && other != null) Confirm("Switch to ${p.name}?", "You can follow one program at a time, so ${other.name} stops today. It stays in your list, and your history stays. Changes you made to single days from today on are cleared.", "Switch", ::start, { starting = false }, danger = false)
    if (stopping && p != null) Confirm("Stop ${p.name}?", "Today stops showing its workouts. The program and your history stay. If you start it again, it runs from the beginning.", "Stop", { scope.launch { app.programs.stop(id) } }, { stopping = false })
    if (deleting && p != null) Confirm("Delete ${p.name}?", (if (p.status != ProgramStatus.INACTIVE) "You are on this program, so Today stops showing its workouts. " else "") + "The workouts in it and your history stay.", "Delete", { scope.launch { app.programs.delete(id); back() } }, { deleting = false })
}

class ProgramEditorModel(private val app: ForgeApp, val id: String?) : ViewModel() {
    var program by mutableStateOf(Program(name = "")); var days by mutableStateOf(List(7) { ProgramDay(programId = "", dayIndex = it) }); var loaded by mutableStateOf(id == null); private set
    private var clean by mutableStateOf(program to days)
    val dirty get() = clean != (program to days)
    init { if (id != null) viewModelScope.launch { app.programs.program(id)?.let { p -> program = p; val d = app.programs.days(id).associateBy { it.dayIndex }; days = List(if (p.mode == ProgramMode.WEEKLY) 7 else maxOf(1, (d.keys.maxOrNull() ?: 0) + 1)) { d[it] ?: ProgramDay(programId = id, dayIndex = it) } }; clean = program to days; loaded = true } }
    fun mode(m: ProgramMode) { program = program.copy(mode = m); if (m == ProgramMode.WEEKLY) resize(7) }
    fun resize(n: Int) { days = List(n.coerceIn(1, 60)) { days.getOrNull(it) ?: ProgramDay(programId = program.id, dayIndex = it) } }
    fun set(i: Int, template: String?) { days = days.mapIndexed { n, d -> if (n == i) d.copy(templateId = template, label = if (template == null) d.label else "") else d } }
    /** Whether the program is running is decided on its own page, so saving never changes that. */
    fun save(done: (String) -> Unit) { viewModelScope.launch { val stored = app.programs.program(program.id); app.programs.save(program.copy(name = program.name.trim(), status = stored?.status ?: program.status, startDate = stored?.startDate, pausedOn = stored?.pausedOn), days); done(program.id) } }
}

@Composable
fun ProgramEditor(m: ProgramEditorModel, app: ForgeApp, back: () -> Unit, saved: (String) -> Unit) {
    val templates by app.library.templates.collectAsState(emptyList()); val names = templates.associate { it.id to it.name }
    var picking by remember { mutableStateOf<Int?>(null) }; var error by remember { mutableStateOf<String?>(null) }; var saving by remember { mutableStateOf(false) }
    SubScreen(if (m.id == null) "New program" else "Edit program", askToLeave(m.dirty && !saving, "program", back), bottom = { Column(Modifier.background(Forge.colors.background).navigationBarsPadding().imePadding().padding(Edge, 12.dp), Arrangement.spacedBy(8.dp)) {
        error?.let { Text(it, color = Forge.colors.error) }
        ForgeButton("Save program", { when {
            m.program.name.isBlank() -> error = "Enter a name first."
            m.id == null && m.days.none { it.templateId != null } -> error = "Choose a workout for at least one day."
            else -> { saving = true; m.save(saved) }
        } }, Modifier.fillMaxWidth(), enabled = m.loaded && !saving)
    } }) { p -> LazyColumn(Modifier.fillMaxSize(), contentPadding = p) {
        item { Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(8.dp)) {
            if (m.program.status == ProgramStatus.ACTIVE) Text("You are on this program. Today follows your changes as soon as you save.", color = Forge.colors.textMuted)
            Field(m.program.name, { m.program = m.program.copy(name = it); error = null }, "Name"); Field(m.program.description, { m.program = m.program.copy(description = it) }, "Notes", lines = 2)
            Text("How does it repeat?", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
            Choices(ProgramMode.entries, { it == m.program.mode }, { if (it == ProgramMode.WEEKLY) "Every week" else "In a cycle" }, m::mode)
            Text(if (m.program.mode == ProgramMode.WEEKLY) "Each workout has its own weekday." else "The days follow each other and then start over, whatever the weekday.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
            if (m.program.mode == ProgramMode.ROTATING) Row(verticalAlignment = Alignment.CenterVertically) { Text("${m.days.size} day cycle", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); IconAction(ForgeIcons.Remove, "Shorter cycle", { m.resize(m.days.size - 1) }, enabled = m.days.size > 1); IconAction(ForgeIcons.Add, "Longer cycle", { m.resize(m.days.size + 1) }) }
        } }
        item { SectionTitle("Tap a day to choose its workout") }
        itemsIndexed(m.days) { i, d ->
            val name = d.templateId?.let { names[it] }
            ListRow(dayName(m.program.mode, i), supporting = name ?: d.label.ifBlank { "Rest" }, onClick = { picking = i }, trailing = { Icon(if (name == null) ForgeIcons.Add else ForgeIcons.Edit, null, Modifier.padding(12.dp), Forge.colors.textMuted) })
        }
    } }
    picking?.let { i -> Sheet({ picking = null }) {
        Text(dayName(m.program.mode, i), Modifier.padding(Edge, 4.dp), style = MaterialTheme.typography.headlineSmall)
        if (templates.isEmpty()) Text("You have no workouts yet. Add one on Train first.", Modifier.padding(Edge, 8.dp), color = Forge.colors.textMuted)
        ListRow("Rest", onClick = { m.set(i, null); picking = null })
        WorkoutChoices(templates) { m.set(i, it); picking = null; error = null }
    } }
}
