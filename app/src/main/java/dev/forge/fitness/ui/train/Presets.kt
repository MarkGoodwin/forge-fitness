package dev.forge.fitness.ui.train

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import kotlinx.coroutines.launch

@Composable
fun PresetList(app: ForgeApp, import: () -> Unit, back: () -> Unit) {
    val all by app.presets.presets.collectAsState(null); val now by app.presets.running.collectAsState(null)
    var opened by remember { mutableStateOf<String?>(null) }; var editing by remember { mutableStateOf<Preset?>(null) }; var deleting by remember { mutableStateOf<Preset?>(null) }
    val scope = rememberMainScope()
    // A new preset starts as a copy of what is switched on now.
    val draft = { editing = Preset(name = "", programId = now?.program?.id, activityIds = now?.dailies.orEmpty().take(PresetRepository.MAX_DAILIES).joinToString(" ") { it.id }) }
    SubScreen("Presets", back, actions = { IconAction(ForgeIcons.Add, "New preset", draft) }) { p -> LazyColumn(Modifier.fillMaxSize(), contentPadding = p) {
        if (all?.isEmpty() == true) item { EmptyState("No presets yet", "A preset switches on a program and up to three dailies together. Save what you do now, or import some from a library file.") { ForgeButton("Save what is on now", draft, Modifier.fillMaxWidth()); QuietButton("Import a library file", import, Modifier.fillMaxWidth()) } }
        items(all.orEmpty(), { it.preset.id }) { d -> ListRow(d.preset.name, supporting = parts(d).joinToString(" · "), onClick = { opened = d.preset.id }, trailing = { if (d.on) { Icon(ForgeIcons.Check, null, Modifier.size(18.dp), Forge.colors.accent); Text("On", Modifier.padding(start = 4.dp, end = 12.dp), style = MaterialTheme.typography.labelMedium) } else Icon(ForgeIcons.Right, null, Modifier.padding(12.dp), Forge.colors.textMuted) }) }
    } }
    all?.firstOrNull { it.preset.id == opened }?.let { d -> PresetSheet(d, now, { opened = null }, { others -> opened = null; scope.launch { app.presets.switchOn(d.preset.id, others) } }, { opened = null; editing = d.preset }, { opened = null; deleting = d.preset }) }
    editing?.let { e -> PresetEditor(app, e, { editing = null }) { scope.launch { app.presets.save(it) }; editing = null } }
    deleting?.let { d -> Confirm("Delete ${d.name}?", "Your program, dailies and history stay as they are.", "Delete", { scope.launch { app.presets.delete(d.id) } }, { deleting = null }) }
}
private fun parts(d: PresetDetail) = (listOfNotNull(d.program?.name) + d.dailies.map { it.name }).ifEmpty { listOf("Nothing in it any more") }

@Composable
private fun PresetSheet(d: PresetDetail, now: Running?, dismiss: () -> Unit, switchOn: (Boolean) -> Unit, edit: () -> Unit, delete: () -> Unit) = Sheet(dismiss) {
    val others = now?.dailies.orEmpty().filter { a -> d.dailies.none { it.id == a.id } }; var stop by remember { mutableStateOf(true) }
    Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(8.dp)) {
        Text(d.preset.name, style = MaterialTheme.typography.headlineSmall)
        if (d.preset.description.isNotBlank()) Text(d.preset.description, color = Forge.colors.textMuted)
    }
    val from = now?.program
    d.program?.let { p -> ListRow(p.name, supporting = if (from?.id == p.id) (if (from.status == ProgramStatus.PAUSED) "Continues where you paused it" else "Already on") else if (from != null) "Replaces ${from.name}" else "Starts today") }
    d.dailies.forEach { a -> ListRow(a.name, supporting = if (now?.dailies.orEmpty().any { it.id == a.id }) "Already on" else "Starts today") }
    if (others.isNotEmpty()) SwitchRow("Stop my other dailies", others.joinToString(" · ") { it.name } + "\nTheir history stays.", stop) { stop = it }
    Column(Modifier.padding(Edge, 8.dp), Arrangement.spacedBy(8.dp)) {
        ForgeButton(if (d.on && (others.isEmpty() || !stop)) "Already on" else "Switch on", { switchOn(stop) }, Modifier.fillMaxWidth(), enabled = !(d.on && (others.isEmpty() || !stop)) && (d.program != null || d.dailies.isNotEmpty()))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { QuietButton("Edit", edit, Modifier.weight(1f), ForgeIcons.Edit); QuietButton("Delete", delete, Modifier.weight(1f), ForgeIcons.Trash, danger = true) }
    }
}

@Composable
private fun PresetEditor(app: ForgeApp, start: Preset, dismiss: () -> Unit, save: (Preset) -> Unit) = Sheet(dismiss) {
    val programs by app.programs.programs.collectAsState(emptyList()); val activities by app.activities.activities.collectAsState(emptyList())
    var name by remember { mutableStateOf(start.name) }; var program by remember { mutableStateOf(start.programId) }; var chosen by remember { mutableStateOf(start.activities) }
    val dailies = activities.filter { it.workouts.isNotEmpty() || it.id in start.activities }; val kept = chosen.filter { id -> activities.any { it.id == id } }
    Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
        Text(if (start.name.isBlank()) "New preset" else "Edit preset", style = MaterialTheme.typography.headlineSmall)
        Field(name, { name = it }, "Name")
        Text("Program", style = MaterialTheme.typography.titleSmall)
        Choices(listOf(null) + programs.map { it.id }, { it == program }, { id -> programs.firstOrNull { it.id == id }?.name ?: "Keep the current one" }, { program = it })
        Text("Dailies, ${kept.size} of ${PresetRepository.MAX_DAILIES}", style = MaterialTheme.typography.titleSmall)
        if (dailies.isEmpty()) Text("Dailies are activities with their own workout. Import some from a library file first.", color = Forge.colors.textMuted)
        Choices(dailies.map { it.id }, { it in kept }, { id -> dailies.first { it.id == id }.name }, { chosen = if (it in kept) kept - it else if (kept.size < PresetRepository.MAX_DAILIES) kept + it else kept })
        ForgeButton("Save preset", { save(start.copy(name = name, programId = program, activityIds = kept.joinToString(" "))) }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && (program != null || kept.isNotEmpty()))
    }
}
