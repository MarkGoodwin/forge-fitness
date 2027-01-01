package dev.forge.fitness.ui.train

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.data.transfer.LibraryImporter
import dev.forge.fitness.data.transfer.PlanLike
import dev.forge.fitness.domain.*
import dev.forge.fitness.ui.LocalSettings
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.ui.today.DatePick
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

val muscles = listOf("Chest", "Back", "Shoulders", "Biceps", "Triceps", "Forearms", "Core", "Quads", "Hamstrings", "Glutes", "Calves", "Neck", "Full body", "Cardio")
fun trackingName(t: Tracking) = when (t) { Tracking.WEIGHT_REPS -> "Weight and reps"; Tracking.REPS -> "Reps only"; Tracking.DURATION -> "Time"; Tracking.WEIGHT_DURATION -> "Weight and time"; Tracking.DISTANCE -> "Distance and time" }

fun planText(sets: List<PlannedSet>): String {
    if (sets.isEmpty()) return "Sets not stated"
    val groups = mutableListOf<Pair<String, Int>>()
    sets.forEach { s ->
        val d = LibraryImporter.describe(PlanLike(s.type, s.repMin, s.repMax, s.toFailure, s.durationSec, s.distanceM, s.rpe))
        if (groups.lastOrNull()?.first == d) groups[groups.lastIndex] = d to groups.last().second + 1 else groups += d to 1
    }
    return groups.joinToString("; ") { (d, n) -> if (d.isBlank()) "$n sets" else "$n × $d" }
}

@Composable
fun ScreenTitle(text: String, actions: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(start = Edge, end = 8.dp, top = 8.dp, bottom = 8.dp).heightIn(min = 48.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium); actions()
}
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) = OutlinedTextField(value, onChange, modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 4.dp), singleLine = true, shape = MaterialTheme.shapes.medium,
    placeholder = { Text(hint) }, leadingIcon = { Icon(ForgeIcons.Search, null) }, trailingIcon = { if (value.isNotEmpty()) IconAction(ForgeIcons.Close, "Clear search", { onChange("") }) })

/** "Short on time": fits a workout into fewer minutes. Hidden when the workout is short already. */
@Composable
fun ShortButton(id: String, lengths: suspend (String) -> Lengths?, start: (Int) -> Unit, modifier: Modifier = Modifier) {
    val all by produceState<Lengths?>(null, id) { value = lengths(id) }; var asking by remember { mutableStateOf(false) }
    val l = all?.takeIf { it.shorter.isNotEmpty() } ?: return
    TextButton({ asking = true }, modifier.heightIn(min = 48.dp)) { Text("Short on time", color = Forge.colors.textMuted) }
    if (asking) AlertDialog({ asking = false }, { TextButton({ asking = false }) { Text("Cancel", color = Forge.colors.text) } }, title = { Text("How long do you have?") }, text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Text("The full workout takes about ${l.minutes} minutes. A shorter one has fewer sets. If that is not enough, the last exercises go too.")
        l.shorter.forEach { s -> QuietButton("${s.limit} min: ${s.sets} of ${l.sets} sets", { asking = false; start(s.limit) }, Modifier.fillMaxWidth()) }
    } })
}

/** Reads one workout. Start, edit, duplicate or delete it from here. */
@Composable
fun WorkoutDetail(app: ForgeApp, id: String, edit: (String) -> Unit, exercise: (String) -> Unit, started: () -> Unit, back: () -> Unit) {
    val revision by app.library.templates.collectAsState(emptyList())
    var plan by remember { mutableStateOf<TemplatePlan?>(null) }
    LaunchedEffect(id, revision) { if (revision.isNotEmpty()) plan = app.library.plan(id) }
    var asking by remember { mutableStateOf(false) }; var third by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf<String?>(null) }; var changed by remember { mutableIntStateOf(0) }; val settings = LocalSettings.current
    // A daily shows the numbers it will start with.
    val shown = remember(plan, settings.level) { plan?.at(settings.level) }
    val hurt by produceState(emptyMap<String, String>(), plan) { value = app.workouts.injured() }
    val next by produceState(emptyMap<String, List<Progression.Advice>>(), shown, changed) { value = shown?.blocks.orEmpty().flatMap { it.exercises }.filter { it.exercise.tracking == Tracking.WEIGHT_REPS }
        .associate { e -> e.row.id to Progression.advise(e.sets.mapIndexed { i, s -> s.toLogged("", i, settings.unit) }, app.workouts.lift(e.exercise.id)).values.toList() } }
    var deleting by remember { mutableStateOf(false) }
    val scope = rememberMainScope()
    val open by app.workouts.open.collectAsState(null)
    SubScreen(plan?.template?.name.orEmpty(), back, actions = {
        IconAction(ForgeIcons.Edit, "Edit", { edit(id) }); IconAction(ForgeIcons.Copy, "Duplicate", { scope.launch { app.library.duplicate(id)?.let(edit) } }); IconAction(ForgeIcons.Trash, "Delete", { deleting = true })
    }, bottom = { Column(Modifier.background(Forge.colors.background).navigationBarsPadding().padding(Edge, 12.dp)) {
        fun start(easy: Boolean) { scope.launch { app.workouts.start(id, app.programs.current.first()?.takeIf { it.status == ProgramStatus.ACTIVE }, easy = easy); started() } }
        ForgeButton(if (open != null) "Resume ${open!!.name}" else "Start workout", { start(false) }, Modifier.fillMaxWidth(), ForgeIcons.Play)
        if (open == null) Row(Modifier.fillMaxWidth(), Arrangement.Center) {
            TextButton({ scope.launch { third = app.workouts.thirdEasyDay(); asking = true } }, Modifier.heightIn(min = 48.dp)) { Text("Not feeling it today", color = Forge.colors.textMuted) }
            ShortButton(id, app.workouts::lengths, { m -> scope.launch { app.workouts.start(id, app.programs.current.first()?.takeIf { it.status == ProgramStatus.ACTIVE }, minutes = m); started() } })
        }
        if (asking) EasyDialog(third, { start(false) }, { start(true) }) { asking = false }
    } }) { p ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = p) {
            val t = shown ?: return@LazyColumn
            if (t.template.notes.isNotBlank() || t.template.sourceRef.isNotBlank()) item { Text(listOf(t.template.notes, t.template.sourceRef.let { if (it.isBlank()) "" else "Source: $it" }).filter { it.isNotBlank() }.joinToString("\n"), Modifier.padding(Edge, 8.dp), color = Forge.colors.textMuted) }
            t.blocks.forEach { b ->
                if (b.block.type != BlockType.STRAIGHT || b.block.label.isNotBlank()) item(b.block.id) { Text(blockTitle(b.block), Modifier.padding(start = Edge, top = 16.dp, end = Edge), style = MaterialTheme.typography.titleSmall, color = Forge.colors.accent) }
                if (b.block.notes.isNotBlank()) item { Text(b.block.notes, Modifier.padding(Edge, 4.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted) }
                items(b.exercises, { it.row.id }) { e -> ListRow(e.exercise.name, onClick = { about = e.exercise.id }, supporting = listOf(hurt[e.exercise.id]?.let { "Skipped while your $it is injured" }.orEmpty(), planText(e.sets), next[e.row.id].takeIf { e.exercise.id !in hurt }.orEmpty().let { a -> if (a.isEmpty()) "" else "Next: " + a.joinToString("; ") { (if (a.size > 1) adviceTarget(it.target) + " " else "") + adviceWeight(it) } }, (e.row.restSec ?: b.block.restSec)?.let { "Rest $it sec" }.orEmpty(), e.row.notes, e.row.progression).filter { it.isNotBlank() }.joinToString("\n")) }
            }
        }
    }
    about?.let { ExerciseSheet(app, it, { changed++ }, exercise) { about = null } }
    if (deleting) Confirm("Delete ${plan?.template?.name}?", "Programs that use it will show a rest day instead. Workouts you already logged stay in your history.", "Delete", { scope.launch { app.library.deleteTemplate(id); back() } }, { deleting = false })
}

fun blockTitle(b: TemplateBlock) = listOfNotNull(b.label.ifBlank { when (b.type) { BlockType.SUPERSET -> "Superset"; BlockType.CIRCUIT -> "Circuit"; BlockType.INTERVAL -> "Intervals"; BlockType.STRAIGHT -> "" } }.ifBlank { null },
    b.rounds?.let { "$it rounds" }, b.timing().replaceFirstChar(Char::lowercase).ifBlank { null }).joinToString(", ")

private enum class Shelf(val label: String) { ALL("All"), FAVORITES("Favorites"), HIDDEN("Hidden") }
private fun about(e: Exercise, more: String = "") = listOf(e.primaryMuscle, e.equipment, more).filter { it.isNotBlank() }.joinToString(" · ")
private fun Exercise.matches(query: String) = query.trim().let { q -> name.contains(q, true) || primaryMuscle.contains(q, true) || equipment.contains(q, true) }

@Composable
private fun Star(app: ForgeApp, e: Exercise) = IconAction(if (e.favorite) ForgeIcons.StarOn else ForgeIcons.Star, if (e.favorite) "Remove ${e.name} from favorites" else "Make ${e.name} a favorite",
    { app.launchWrite { app.library.setFavorite(e.id, !e.favorite) } }, tint = if (e.favorite) Forge.colors.accent else Forge.colors.textMuted)

@Composable
fun ExerciseList(app: ForgeApp, edit: (String?) -> Unit, back: () -> Unit) {
    val all by app.library.exercises.collectAsState(null)
    var query by rememberSaveable { mutableStateOf("") }; var muscle by rememberSaveable { mutableStateOf<String?>(null) }; var shelf by rememberSaveable { mutableStateOf(Shelf.ALL) }
    fun hide(e: Exercise) = app.launchWrite { app.library.setHidden(e.id, !e.archived); app.undo.emit(dev.forge.fitness.Undo(if (e.archived) "${e.name} is back in your lists" else "${e.name} hidden") { app.library.setHidden(e.id, e.archived) }) }
    SubScreen("Exercises", back, actions = { IconAction(ForgeIcons.Add, "New exercise", { edit(null) }) }) { p ->
        val list = all ?: return@SubScreen
        LazyColumn(Modifier.fillMaxSize().padding(top = p.calculateTopPadding()), contentPadding = PaddingValues(bottom = p.calculateBottomPadding() + 16.dp)) {
            if (list.isEmpty()) item { EmptyState("No exercises yet", "They arrive when you import workouts, or you can add your own.") { ForgeButton("New exercise", { edit(null) }) } }
            else {
                item { SearchField(query, { query = it }, "Search exercises") }
                item { Choices(Shelf.entries, { it == shelf }, { it.label }, { shelf = it }, Modifier.padding(horizontal = Edge)) }
                item { ChoiceRow(list.map { it.primaryMuscle }.distinct().sorted(), { it == muscle }, { it }, { muscle = if (muscle == it) null else it }) }
                val hits = list.filter { it.archived == (shelf == Shelf.HIDDEN) && (shelf != Shelf.FAVORITES || it.favorite) && it.matches(query) && (muscle == null || it.primaryMuscle == muscle) }.sortedByDescending { it.favorite }
                if (hits.isEmpty()) item { Text(if (query.isNotBlank() || muscle != null) "No exercises match." else if (shelf == Shelf.FAVORITES) "Tap the star next to an exercise. Favorites come first when you choose one." else "Nothing is hidden. Hide exercises you never use, and they stay out of every list.", Modifier.padding(Edge, 16.dp), color = Forge.colors.textMuted) }
                items(hits, { it.id }) { e -> ListRow(e.name, Modifier.animateItem(), about(e), { edit(e.id) }, trailing = {
                    Star(app, e); IconAction(if (e.archived) ForgeIcons.Show else ForgeIcons.Hide, if (e.archived) "Show ${e.name} in lists" else "Hide ${e.name}", { hide(e) }, tint = Forge.colors.textMuted)
                }) }
            }
        }
    }
}

@Composable
fun ExerciseEditor(app: ForgeApp, id: String?, back: () -> Unit) {
    var original by remember { mutableStateOf<Exercise?>(null) }; var loaded by rememberSaveable { mutableStateOf(id == null) }
    var name by rememberSaveable { mutableStateOf("") }; var muscle by rememberSaveable { mutableStateOf("Chest") }; var secondary by rememberSaveable { mutableStateOf(listOf<String>()) }
    var equipment by rememberSaveable { mutableStateOf("") }; var category by rememberSaveable { mutableStateOf("Strength") }; var tracking by rememberSaveable { mutableStateOf(Tracking.WEIGHT_REPS) }
    var perSide by rememberSaveable { mutableStateOf(false) }; var rest by rememberSaveable { mutableStateOf("") }; var step by rememberSaveable { mutableStateOf("") }; var instructions by rememberSaveable { mutableStateOf("") }; var notes by rememberSaveable { mutableStateOf("") }; var favorite by rememberSaveable { mutableStateOf(false) }; var hidden by rememberSaveable { mutableStateOf(false) }
    var subIds by rememberSaveable { mutableStateOf(listOf<String>()) }; val known by app.library.exercises.collectAsState(emptyList()); val subs = subIds.mapNotNull { s -> known.find { it.id == s } }; var picking by remember { mutableStateOf(false) }; var error by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberMainScope(); val unit = original?.stepUnit ?: LocalSettings.current.unit
    LaunchedEffect(id) { if (id != null) app.library.exercise(id)?.let { e ->
        original = e
        if (!loaded) { subIds = app.library.substitutes(id).map { it.id }; name = e.name; muscle = e.primaryMuscle; secondary = app.library.secondaryMuscles(id); equipment = e.equipment; category = e.category; tracking = e.tracking; perSide = e.perSide; rest = e.defaultRestSec?.toString().orEmpty(); step = e.stepWeight?.field().orEmpty(); instructions = e.instructions; notes = e.notes; favorite = e.favorite; hidden = e.archived; loaded = true }
    } }
    // What the form held before any edit. Kept through rotation.
    var clean by rememberSaveable { mutableStateOf<String?>(null) }
    fun form() = listOf(name, muscle, secondary, equipment, category, tracking, perSide, rest, step, instructions, notes, favorite, hidden, subIds).joinToString("\u0001")
    LaunchedEffect(loaded) { if (loaded && clean == null) clean = form() }
    fun save() { scope.launch {
        if (name.isBlank()) { error = "Enter a name"; return@launch }
        val e = (original ?: Exercise(name = "", nameKey = "", primaryMuscle = "")).copy(name = name, primaryMuscle = muscle, equipment = equipment.trim(), category = category.trim(), tracking = tracking, perSide = perSide, defaultRestSec = rest.toIntOrNull(), stepWeight = step.number()?.takeIf { it > 0 }, stepUnit = unit.takeIf { (step.number() ?: 0.0) > 0 }, instructions = instructions.trim(), notes = notes.trim(), favorite = favorite, archived = hidden)
        if (app.library.saveExercise(e, secondary, subIds) == null) error = "You already have an exercise with this name" else back()
    } }
    SubScreen(if (id == null) "New exercise" else "Edit exercise", askToLeave(clean != null && clean != form(), "exercise", back), bottom = { Box(Modifier.background(Forge.colors.background).navigationBarsPadding().imePadding().padding(Edge, 12.dp)) { ForgeButton("Save exercise", ::save, Modifier.fillMaxWidth(), enabled = loaded) } }) { p ->
        Column(Modifier.fillMaxSize().padding(p).consumeWindowInsets(p).verticalScroll(rememberScrollState()).padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
            Field(name, { name = it; error = null }, "Name", error = error)
            Text("What do you record?", style = MaterialTheme.typography.titleSmall); Choices(Tracking.entries, { it == tracking }, ::trackingName, { tracking = it })
            Text("Main muscle", style = MaterialTheme.typography.titleSmall); Choices((muscles + muscle).distinct(), { it == muscle }, { it }, { muscle = it; secondary = secondary - it })
            Text("Also works", style = MaterialTheme.typography.titleSmall); Choices((muscles + secondary).distinct() - muscle, { it in secondary }, { it }, { secondary = if (it in secondary) secondary - it else secondary + it })
            Field(equipment, { equipment = it }, "Equipment"); Field(category, { category = it }, "Category"); Field(rest, { rest = it }, "Default rest", number = true, suffix = "sec")
            if (tracking == Tracking.WEIGHT_REPS) Field(step, { step = it }, "Add when every rep is done. Empty: ${Progression.defaultStep(Exercise(name = name, nameKey = LibraryRepository.nameKey(name), primaryMuscle = muscle, equipment = equipment.trim()), unit).field()}", number = true, suffix = unit.name.lowercase())
            SwitchRow("Favorite", "Comes first when you choose an exercise", favorite) { favorite = it }
            if (id != null) SwitchRow("Hide from lists", "Workouts that use it keep it", hidden) { hidden = it }
            SwitchRow("Each side separately", "Reps and time are per side", perSide) { perSide = it }
            Field(instructions, { instructions = it }, "How to do it", lines = 3); Field(notes, { notes = it }, "Notes", lines = 2)
            Text("Substitutes", style = MaterialTheme.typography.titleSmall)
            subs.forEach { s -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Text(s.name, Modifier.weight(1f)); IconAction(ForgeIcons.Close, "Remove ${s.name}", { subIds = subIds - s.id }) } }
            QuietButton("Add substitute", { picking = true }); Spacer(Modifier.height(16.dp))
        }
    }
    if (picking) ExercisePicker(app, { picking = false }) { e -> if (e.id != id && e.id !in subIds) subIds = subIds + e.id }
}

/** Search, pick, or create an exercise without leaving the current screen. */
@Composable
fun ExercisePicker(app: ForgeApp, dismiss: () -> Unit, suggested: List<Exercise> = emptyList(), avoid: String? = null, onPick: (Exercise) -> Unit) {
    val all by app.library.exercises.collectAsState(emptyList())
    var query by rememberSaveable { mutableStateOf("") }; var muscle by rememberSaveable { mutableStateOf<String?>(null) }; var tracking by rememberSaveable { mutableStateOf(Tracking.WEIGHT_REPS) }
    var only by rememberSaveable { mutableStateOf<String?>(null) }; var shown by rememberSaveable { mutableIntStateOf(40) }; var unhide by rememberSaveable { mutableStateOf(false) }
    val scope = rememberMainScope(); val hurt by produceState(emptyMap<String, String>()) { value = app.workouts.injured() }
    Sheet(dismiss) {
        Text("Choose an exercise", Modifier.padding(Edge, 4.dp), style = MaterialTheme.typography.headlineSmall)
        SearchField(query, { query = it }, "Search or type a new name")
        fun pick(e: Exercise) { onPick(e); dismiss() }
        if (query.isBlank() && suggested.isEmpty()) ChoiceRow(all.filter { !it.archived }.map { it.primaryMuscle }.distinct().sorted(), { it == only }, { it }, { only = if (only == it) null else it; shown = 40 })
        if (query.isBlank() && suggested.isNotEmpty()) { SectionTitle(if (avoid == null) "Substitutes" else "These avoid your injured $avoid"); suggested.forEach { e -> ListRow(e.name, supporting = e.primaryMuscle, onClick = { pick(e) }) }; SectionTitle("All exercises") }
        if (avoid != null && suggested.isEmpty()) Text("No exercise for the same muscles avoids your injured $avoid. Skipping is the safer choice.", Modifier.padding(Edge, 8.dp), color = Forge.colors.textMuted)
        val found = all.filter { it.matches(query) && (only == null || query.isNotBlank() || it.primaryMuscle == only) }; val hits = found.filter { !it.archived || unhide }.sortedByDescending { it.favorite }
        hits.take(shown).forEach { e -> key(e.id) { ListRow(e.name, supporting = about(e, hurt[e.id]?.let { "works your injured $it" }.orEmpty()), onClick = { pick(e) }, trailing = { Star(app, e) }) } }
        if (hits.size > shown) QuietButton("Show more (${hits.size - shown})", { shown += 60 }, Modifier.fillMaxWidth().padding(Edge, 8.dp))
        val out = found.count { it.archived }
        if (query.isNotBlank() && out > 0 && !unhide) TextButton({ unhide = true }, Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) { Text(if (out == 1) "Show 1 hidden exercise" else "Show $out hidden exercises") }
        if (query.isNotBlank() && all.none { it.nameKey == LibraryRepository.nameKey(query) }) Column(Modifier.padding(Edge, 12.dp), Arrangement.spacedBy(8.dp)) {
            Text("Create \"${query.trim()}\"", style = MaterialTheme.typography.titleMedium)
            Choices(Tracking.entries, { it == tracking }, ::trackingName, { tracking = it }); Choices(muscles, { it == muscle }, { it }, { muscle = it })
            ForgeButton("Create and add", { scope.launch { app.library.saveExercise(Exercise(name = query, nameKey = "", primaryMuscle = muscle!!, tracking = tracking), emptyList())?.let(::pick) } }, Modifier.fillMaxWidth(), enabled = muscle != null)
        }
    }
}
