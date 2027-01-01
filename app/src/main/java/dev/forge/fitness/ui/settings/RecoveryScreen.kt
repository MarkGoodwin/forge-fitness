package dev.forge.fitness.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.*
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.ui.train.SearchField
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** "Step 2 of 4. 1 of 3 workouts done without pain." */
fun recoveryText(r: RecoveryNow): String = r.step.let { s ->
    if (s == null) "Every step is done. Mark the injury as healed when it no longer hurts."
    else "${r.detail.plan.name}, step ${r.progress.index + 1} of ${r.detail.steps.size}. ${r.progress.done} of ${s.stage.sessions.coerceAtLeast(1)} done without pain." + if (s.stage.notes.isBlank()) "" else "\n${s.stage.notes}"
}

/** Holds unsaved edits across rotation, and while you make a workout for a step. */
class RecoveryEditorModel(private val app: ForgeApp, val id: String?) : ViewModel() {
    var plan by mutableStateOf(RecoveryPlan(name = "", area = "")); var steps by mutableStateOf<List<RecoveryStep>>(emptyList()); var loaded by mutableStateOf(id == null); private set
    private var clean by mutableStateOf(plan to steps)
    val dirty get() = clean != (plan to steps)
    init { viewModelScope.launch {
        if (id != null) { app.care.recovery.first().find { it.plan.id == id }?.let { plan = it.plan; steps = it.steps }; clean = plan to steps; loaded = true }
        else app.metrics.injuries.first().firstOrNull { it.healed == null }?.let { plan = plan.copy(area = it.area); clean = plan to steps }
    } }
    fun add(t: WorkoutTemplate) { steps = steps + RecoveryStep(RecoveryStage(planId = plan.id, position = steps.size, templateId = t.id), t) }
    fun set(s: RecoveryStage) { steps = steps.map { if (it.stage.id == s.id) it.copy(stage = s) else it } }
    fun move(i: Int, to: Int) { steps = steps.toMutableList().apply { add(to, removeAt(i)) } }
    fun remove(id: String) { steps = steps.filter { it.stage.id != id } }
    fun save(done: () -> Unit) { viewModelScope.launch {
        // A workout can be deleted while this screen waits in the background.
        val have = app.library.templates.first().map { it.id }.toSet()
        app.care.savePlan(plan, steps.map { it.stage }.filter { it.templateId in have }); done()
    } }
}

/** Light work for an injury, step by step. The user decides what is in it. */
@Composable
fun RecoveryEditor(app: ForgeApp, m: RecoveryEditorModel, newWorkout: () -> Unit, back: () -> Unit) {
    val templates by app.library.templates.collectAsState(emptyList()); var adding by remember { mutableStateOf(false) }; var deleting by remember { mutableStateOf(false) }
    SubScreen(if (m.id == null) "New recovery plan" else "Recovery plan", askToLeave(m.dirty, "plan", back), actions = { if (m.id != null) IconAction(ForgeIcons.Trash, "Delete plan", { deleting = true }) }, bottom = {
        Box(Modifier.background(Forge.colors.background).navigationBarsPadding().imePadding().padding(Edge, 12.dp)) { ForgeButton("Save plan", { m.save(back) }, Modifier.fillMaxWidth(), enabled = m.loaded && m.plan.name.isNotBlank() && m.plan.area.isNotBlank() && m.steps.isNotEmpty()) }
    }) { p -> Column(Modifier.fillMaxSize().padding(p).consumeWindowInsets(p).verticalScroll(rememberScrollState()).padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
        Text("Follow what your doctor or physical therapist gave you. This is not medical advice.", color = Forge.colors.textMuted)
        Field(m.plan.name, { m.plan = m.plan.copy(name = it) }, "Name"); Field(m.plan.notes, { m.plan = m.plan.copy(notes = it) }, "Notes", lines = 2)
        Text("For which part?", style = MaterialTheme.typography.titleSmall); Choices(Area.entries, { it.name == m.plan.area }, { it.label }, { m.plan = m.plan.copy(area = it.name) })
        Text("Steps, lightest first", Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text("You move on after doing a step's workout enough times without marking a set as painful.", color = Forge.colors.textMuted)
        m.steps.forEachIndexed { i, s -> key(s.stage.id) { Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = Forge.colors.line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}. ${s.template.name}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconAction(ForgeIcons.Up, "Move step ${i + 1} up", { m.move(i, i - 1) }, enabled = i > 0); IconAction(ForgeIcons.Down, "Move step ${i + 1} down", { m.move(i, i + 1) }, enabled = i < m.steps.lastIndex); IconAction(ForgeIcons.Close, "Remove step ${i + 1}", { m.remove(s.stage.id) })
            }
            val n = s.stage.sessions.coerceAtLeast(1)
            Row(verticalAlignment = Alignment.CenterVertically) { Text(if (n == 1) "Do it once" else "Do it $n times", Modifier.weight(1f)); IconAction(ForgeIcons.Remove, "Fewer times", { m.set(s.stage.copy(sessions = n - 1)) }, enabled = n > 1); IconAction(ForgeIcons.Add, "More times", { m.set(s.stage.copy(sessions = n + 1)) }, enabled = n < 30) }
            Field(s.stage.notes, { m.set(s.stage.copy(notes = it)) }, "Notes for this step")
        } } }
        QuietButton("Add step", { adding = true }, Modifier.fillMaxWidth(), ForgeIcons.Add); Spacer(Modifier.height(16.dp))
    } }
    if (adding) Sheet({ adding = false }) {
        var query by remember { mutableStateOf("") }
        Text("Choose a workout", Modifier.padding(Edge, 4.dp), style = MaterialTheme.typography.headlineSmall)
        QuietButton("Make a new workout", { adding = false; newWorkout() }, Modifier.fillMaxWidth().padding(Edge, 8.dp), ForgeIcons.Add)
        if (templates.size > 8) SearchField(query, { query = it }, "Search workouts")
        templates.filter { !it.archived && it.name.contains(query.trim(), true) }.forEach { t -> ListRow(t.name, supporting = t.category, onClick = { m.add(t); adding = false }) }
    }
    if (deleting) Confirm("Delete ${m.plan.name}?", "Your workouts and history stay.", "Delete", { app.launchWrite { app.care.deletePlan(m.plan.id) }; back() }, { deleting = false })
}
