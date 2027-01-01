package dev.forge.fitness.ui.train

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import kotlinx.coroutines.launch

/** Holds unsaved edits across rotation. Nothing is written until Save. */
class TemplateEditorModel(private val app: ForgeApp, id: String?) : ViewModel() {
    var template by mutableStateOf(WorkoutTemplate(name = ""))
    var blocks by mutableStateOf<List<BlockPlan>>(emptyList()); private set
    var loaded by mutableStateOf(id == null); private set
    var dirty by mutableStateOf(false); private set
    init { if (id != null) viewModelScope.launch { app.library.plan(id)?.let { template = it.template; blocks = it.blocks }; loaded = true } }

    private fun set(value: List<BlockPlan>) { blocks = value.filter { it.exercises.isNotEmpty() }; dirty = true }
    fun rename(t: WorkoutTemplate) { template = t; dirty = true }
    fun add(e: Exercise) {
        val block = TemplateBlock(templateId = template.id, position = 0)
        val row = TemplateExercise(blockId = block.id, exerciseId = e.id, position = 0)
        val s = PlannedSet(templateExerciseId = row.id, position = 0, repMin = if (e.tracking in listOf(Tracking.WEIGHT_REPS, Tracking.REPS)) 8 else null, repMax = if (e.tracking in listOf(Tracking.WEIGHT_REPS, Tracking.REPS)) 12 else null, durationSec = if (e.tracking in listOf(Tracking.DURATION, Tracking.WEIGHT_DURATION)) 30 else null)
        set(blocks + BlockPlan(block, listOf(ExercisePlan(row, e, List(3) { s.copy(id = newId(), position = it) }))))
    }
    fun update(e: ExercisePlan) = set(blocks.map { b -> b.copy(exercises = b.exercises.map { if (it.row.id == e.row.id) e else it }) })
    fun remove(id: String) = set(blocks.map { b -> b.copy(exercises = b.exercises.filter { it.row.id != id }) })
    fun updateBlock(block: TemplateBlock) = set(blocks.map { if (it.block.id == block.id) it.copy(block = block) else it })
    fun moveBlock(i: Int, to: Int) = set(blocks.toMutableList().apply { add(to, removeAt(i)) })
    fun moveInside(b: Int, i: Int, to: Int) = set(blocks.mapIndexed { n, x -> if (n == b) x.copy(exercises = x.exercises.toMutableList().apply { add(to, removeAt(i)) }) else x })
    fun joinPrevious(i: Int) { val a = blocks[i - 1]; val b = blocks[i]; set(blocks.toMutableList().apply { this[i - 1] = BlockPlan(a.block.copy(type = if (a.block.type == BlockType.STRAIGHT) BlockType.SUPERSET else a.block.type), a.exercises + b.exercises); removeAt(i) }) }
    fun split(i: Int) { val b = blocks[i]; set(blocks.take(i) + b.exercises.map { BlockPlan(TemplateBlock(templateId = template.id, position = 0, restSec = b.block.restSec), listOf(it)) } + blocks.drop(i + 1)) }
    fun save(done: (String) -> Unit) { viewModelScope.launch { app.library.savePlan(TemplatePlan(template.copy(name = template.name.trim()), blocks)); done(template.id) } }
}

@Composable
fun TemplateEditor(app: ForgeApp, m: TemplateEditorModel, back: () -> Unit, saved: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }; var editing by remember { mutableStateOf<String?>(null) }; var block by remember { mutableStateOf<String?>(null) }
    val leave = askToLeave(m.dirty, "workout", back)
    SubScreen(if (m.template.name.isBlank()) "New workout" else "Edit workout", leave, bottom = { Box(Modifier.background(Forge.colors.background).navigationBarsPadding().imePadding().padding(Edge, 12.dp)) {
        ForgeButton("Save workout", { m.save(saved) }, Modifier.fillMaxWidth(), enabled = m.loaded && m.template.name.isNotBlank() && m.blocks.isNotEmpty()) } }) { p ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = p) {
            item { Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(8.dp)) { Field(m.template.name, { m.rename(m.template.copy(name = it)) }, "Name"); Field(m.template.category, { m.rename(m.template.copy(category = it)) }, "Category"); Field(m.template.notes, { m.rename(m.template.copy(notes = it)) }, "Notes", lines = 2) } }
            item { SectionTitle("Exercises") }
            itemsIndexed(m.blocks, { _, b -> b.block.id }) { i, b ->
                Column(Modifier.animateItem()) {
                    val grouped = b.exercises.size > 1 || b.block.type != BlockType.STRAIGHT || b.block.label.isNotBlank()
                    if (grouped) ListRow(blockTitle(b.block).ifBlank { "Group" }, onClick = { block = b.block.id }, trailing = { Mover(i, m.blocks.lastIndex, "group") { m.moveBlock(i, it) } })
                    b.exercises.forEachIndexed { j, e -> ListRow(e.exercise.name, Modifier.padding(start = if (grouped) 16.dp else 0.dp), planText(e.sets), { editing = e.row.id }, trailing = {
                        if (grouped) Mover(j, b.exercises.lastIndex, e.exercise.name) { m.moveInside(i, j, it) } else Mover(i, m.blocks.lastIndex, e.exercise.name) { m.moveBlock(i, it) } }) }
                }
            }
            item { QuietButton("Add exercise", { adding = true }, Modifier.fillMaxWidth().padding(Edge, 12.dp), ForgeIcons.Add) }
        }
    }
    if (adding) ExercisePicker(app, { adding = false }, onPick = m::add)
    val at = m.blocks.indexOfFirst { b -> b.exercises.any { it.row.id == editing } }
    if (at >= 0) PlanSheet(app, m, at, m.blocks[at].exercises.first { it.row.id == editing }) { editing = null }
    m.blocks.withIndex().firstOrNull { it.value.block.id == block }?.let { (i, b) -> BlockSheet(m, i, b.block) { block = null } }
}

@Composable private fun Mover(i: Int, last: Int, name: String, move: (Int) -> Unit) { IconAction(ForgeIcons.Up, "Move $name up", { move(i - 1) }, enabled = i > 0); IconAction(ForgeIcons.Down, "Move $name down", { move(i + 1) }, enabled = i < last) }

@Composable
private fun BlockSheet(m: TemplateEditorModel, i: Int, b: TemplateBlock, dismiss: () -> Unit) = Sheet(dismiss) {
    Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
        Text("Group", style = MaterialTheme.typography.headlineSmall)
        Choices(BlockType.entries, { it == b.type }, { when (it) { BlockType.STRAIGHT -> "One by one"; BlockType.SUPERSET -> "Superset"; BlockType.CIRCUIT -> "Circuit"; BlockType.INTERVAL -> "Intervals" } }, { m.updateBlock(b.copy(type = it)) })
        Field(b.label, { m.updateBlock(b.copy(label = it)) }, "Label")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { IntField(b.rounds, "Rounds", Modifier.weight(1f)) { m.updateBlock(b.copy(rounds = it)) }; IntField(b.restSec, "Rest (sec)", Modifier.weight(1f)) { m.updateBlock(b.copy(restSec = it)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { IntField(b.intervalSec, "New set every (sec)", Modifier.weight(1f)) { m.updateBlock(b.copy(intervalSec = it)) }; IntField(b.workSec, "Work (sec)", Modifier.weight(1f)) { m.updateBlock(b.copy(workSec = it)) } }
        Field(b.notes, { m.updateBlock(b.copy(notes = it)) }, "Notes", lines = 2)
        QuietButton("Split into separate exercises", { m.split(i); dismiss() }, Modifier.fillMaxWidth()); ForgeButton("Done", dismiss, Modifier.fillMaxWidth())
    }
}

@Composable
private fun WeightField(value: Double?, label: String, unit: String, onChange: (Double?) -> Unit) { var t by remember { mutableStateOf(value?.field().orEmpty()) }; Field(t, { s -> t = s.filter { it.isDigit() || it in ".," }.take(7); onChange(t.number()) }, label, number = true, suffix = unit) }

@Composable
fun IntField(value: Int?, label: String, modifier: Modifier = Modifier, onChange: (Int?) -> Unit) { var t by remember { mutableStateOf(value?.toString().orEmpty()) }; Field(t, { s -> t = s.filter(Char::isDigit).take(6); onChange(t.toIntOrNull()?.takeIf { it > 0 }) }, label, modifier, number = true) }

@Composable
private fun PlanSheet(app: ForgeApp, m: TemplateEditorModel, at: Int, e: ExercisePlan, dismiss: () -> Unit) {
    var swapping by remember { mutableStateOf(false) }
    Sheet(dismiss) { Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
        Text(e.exercise.name, style = MaterialTheme.typography.headlineSmall)
        fun set(s: PlannedSet) = m.update(e.copy(sets = e.sets.map { if (it.id == s.id) s else it }))
        val t = e.exercise.tracking
        e.sets.forEachIndexed { i, s -> key(s.id) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SetTypeButton(s.type, i) { set(s.copy(type = it)) }
                if (t == Tracking.WEIGHT_REPS || t == Tracking.REPS) { IntField(s.repMin, "Reps", Modifier.weight(1f)) { set(s.copy(repMin = it)) }; IntField(s.repMax, "To", Modifier.weight(1f)) { set(s.copy(repMax = it)) } }
                else { IntField(s.durationSec, "Seconds", Modifier.weight(1f)) { set(s.copy(durationSec = it)) }; if (t == Tracking.DISTANCE) IntField(s.distanceM?.toInt(), "Meters", Modifier.weight(1f)) { set(s.copy(distanceM = it?.toDouble())) } }
                IconAction(ForgeIcons.Close, "Remove set ${i + 1}", { m.update(e.copy(sets = e.sets - s)) })
            }
        } }
        QuietButton("Add set", { m.update(e.copy(sets = e.sets + (e.sets.lastOrNull()?.copy(id = newId()) ?: PlannedSet(templateExerciseId = e.row.id, position = 0)))) }, Modifier.fillMaxWidth(), ForgeIcons.Add)
        e.sets.lastOrNull()?.let { s -> SwitchRow("Last set to failure", "Do as many reps as you can", s.toFailure) { set(s.copy(toFailure = it)) } }
        if (t == Tracking.WEIGHT_REPS) {
            val unit = e.sets.firstNotNullOfOrNull { it.unit } ?: dev.forge.fitness.ui.LocalSettings.current.unit
            val groups = e.sets.filter { it.type == SetType.WORKING && it.repMin != null }.groupBy { it.repMin!! to (it.repMax ?: it.repMin) }
            groups.forEach { (k, sets) -> key(k) { WeightField(sets.firstNotNullOfOrNull { it.weight }, "Starting weight" + if (groups.size > 1) ", ${k.first}–${k.second} reps" else "", unit.name.lowercase()) { v ->
                val ids = sets.map { it.id }; m.update(e.copy(sets = e.sets.map { if (it.id in ids) it.copy(weight = v, unit = if (v == null) null else unit) else it })) } } }
            if (groups.isNotEmpty()) Text("Used the first time. After that, Forge suggests a weight from your last workout.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { IntField(e.row.restSec, "Rest (sec)", Modifier.weight(1f)) { m.update(e.copy(row = e.row.copy(restSec = it))) }
            IntField(e.sets.firstOrNull { it.type == SetType.WORKING }?.rpe?.toInt(), "Target RPE", Modifier.weight(1f)) { v -> m.update(e.copy(sets = e.sets.map { if (it.type == SetType.WORKING) it.copy(rpe = v?.coerceIn(1, 10)?.toDouble()) else it })) } }
        Field(e.row.notes, { m.update(e.copy(row = e.row.copy(notes = it))) }, "Notes"); Field(e.row.progression, { m.update(e.copy(row = e.row.copy(progression = it))) }, "How to progress")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { QuietButton("Swap", { swapping = true }, Modifier.weight(1f), ForgeIcons.Swap); QuietButton("Remove", { m.remove(e.row.id); dismiss() }, Modifier.weight(1f), ForgeIcons.Trash, danger = true) }
        if (at > 0 && m.blocks[at].exercises.size == 1) QuietButton("Superset with the exercise above", { m.joinPrevious(at); dismiss() }, Modifier.fillMaxWidth())
        ForgeButton("Done", dismiss, Modifier.fillMaxWidth())
    } }
    if (swapping) ExercisePicker(app, { swapping = false }) { m.update(e.copy(exercise = it, row = e.row.copy(exerciseId = it.id))) }
}

@Composable
fun SetTypeButton(type: SetType, index: Int, onChange: (SetType) -> Unit) {
    val (short, long) = when (type) { SetType.WORKING -> "${index + 1}" to "Working set"; SetType.WARMUP -> "W" to "Warm-up set"; SetType.DROP -> "D" to "Drop set" }
    Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(Forge.colors.surfaceHigh).clickable(onClickLabel = "$long. Change type") { onChange(SetType.entries[(type.ordinal + 1) % 3]) }, Alignment.Center) { Text(short, style = MaterialTheme.typography.titleMedium, color = if (type == SetType.WORKING) Forge.colors.text else Forge.colors.amber) }
}
