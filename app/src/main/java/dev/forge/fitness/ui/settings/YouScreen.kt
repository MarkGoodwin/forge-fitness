package dev.forge.fitness.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.MetricType
import dev.forge.fitness.domain.*
import dev.forge.fitness.ui.LocalSettings
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.ui.today.DatePick
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val day = DateTimeFormatter.ofPattern("MMM d, yyyy")

/** Level, age, body weight and injuries: what the dailies and suggested weights take into account. */
@Composable
fun YouScreen(app: ForgeApp, plan: (String?) -> Unit, workout: () -> Unit, back: () -> Unit) {
    val plans by app.care.recovery.collectAsStateWithLifecycle(emptyList()); val following by app.recovery.collectAsStateWithLifecycle(emptyList()); val open by app.workouts.open.collectAsStateWithLifecycle(null); val scope = rememberMainScope()
    val s = LocalSettings.current; val today = LocalDate.now()
    val metrics by app.metrics.all.collectAsStateWithLifecycle(null); val injuries by app.metrics.injuries.collectAsStateWithLifecycle(emptyList())
    var editing by remember { mutableStateOf<Injury?>(null) }
    SubScreen("About you", back) { p -> Column(Modifier.fillMaxSize().padding(p).consumeWindowInsets(p).imePadding().verticalScroll(rememberScrollState())) {
        SectionTitle("Level")
        Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(4.dp)) {
            Choices(Level.entries, { it == s.level }, Levels::name, { l -> app.launchWrite { app.settings.update { it.copy(level = l) } } })
            Text(when (s.level) {
                Level.BEGINNER -> "Dailies use 20 seconds on and 40 off, and about 60% of the reps."
                Level.INTERMEDIATE -> "Dailies use 30 seconds on and 30 off, with the reps as the guide gives them."
                Level.ADVANCED -> "Dailies use 40 seconds on and 20 off, and about 25% more reps."
            } + " Your other workouts keep their sets and reps.", color = Forge.colors.textMuted)
        }
        SectionTitle("Age and body weight")
        val all = metrics
        if (all != null) Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
            val unit = MetricType.WEIGHT.unit(s.unit); val last = all.firstOrNull { it.type == MetricType.WEIGHT.name }
            val known = last?.let { Math.round(MetricType.convert(it.value, it.unit, unit) * 10) / 10.0 }
            var year by remember(s.birthYear) { mutableStateOf(s.birthYear?.toString().orEmpty()) }; var weight by remember(known) { mutableStateOf(known?.field().orEmpty()) }
            val age = Body.age(year.toIntOrNull(), today.year); val badYear = year.isNotBlank() && age == null; val w = weight.number()?.takeIf { it > 0 }
            Field(year, { year = it.filter(Char::isDigit).take(4) }, "Birth year", number = true, error = if (badYear && year.length == 4) "Check the year" else null, suffix = age?.let { "age $it" })
            Field(weight, { weight = it }, "Body weight", number = true, suffix = unit)
            last?.let { Text("Last saved ${LocalDate.parse(it.date).format(day)}.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted) }
            val newWeight = w != null && w != known; val newYear = year.toIntOrNull() != s.birthYear
            ForgeButton("Save", { app.launchWrite { if (newYear) app.settings.update { it.copy(birthYear = year.toIntOrNull()) }; if (newWeight) app.metrics.setWeight(w, s.unit, today) } }, Modifier.fillMaxWidth(), enabled = !badYear && (newWeight || newYear))
            Text("Both are optional. Body weight and level give a first weight for the main barbell lifts when you have no record. From age ${Profile.OLDER}, weights go up in half steps.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
        }
        SectionTitle("Injuries") { IconAction(ForgeIcons.Add, "Add injury", { editing = Injury(area = "", started = today.toString()) }) }
        if (injuries.isEmpty()) Text("None listed.", Modifier.padding(horizontal = Edge), color = Forge.colors.textMuted)
        injuries.forEach { i -> val now = following.find { it.injury.id == i.id }; ListRow(Area.of(i.area)?.label ?: i.area, supporting = listOf(if (i.healed == null) "Active since ${LocalDate.parse(i.started).format(day)}" else "Healed ${LocalDate.parse(i.healed).format(day)}", i.notes).filter { it.isNotBlank() }.joinToString("\n"), onClick = { editing = i })
            if (now != null) ListRow(now.step?.template?.name ?: "Plan finished", supporting = recoveryText(now), trailing = { val step = now.step; if (step != null && open == null) QuietButton("Start", { scope.launch { app.workouts.start(step.template.id, recovery = true); workout() } }) else Spacer(Modifier.width(12.dp)) })
        }
        Text("Active: exercises that work that part start as skipped, and you can swap them for ones that avoid it. Your streak is on hold, so missed days do not break it. Past: you train as normal. The first workout back is about 20% lighter, then weights go up in half steps. This is not medical advice.", Modifier.padding(Edge, 12.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
        SectionTitle("Recovery plans") { IconAction(ForgeIcons.Add, "Add recovery plan", { plan(null) }) }
        if (plans.isEmpty()) Text("Light work for an injury that builds back up, step by step. Write one yourself or import it, then choose it on the injury.", Modifier.padding(horizontal = Edge), color = Forge.colors.textMuted)
        plans.forEach { d -> ListRow(d.plan.name, supporting = "${Area.of(d.plan.area)?.label ?: d.plan.area} · ${if (d.steps.size == 1) "1 step" else "${d.steps.size} steps"}", onClick = { plan(d.plan.id) }) }
        Spacer(Modifier.height(24.dp))
    } }
    editing?.let { i -> InjurySheet(i, plans, injuries.any { it.id == i.id }, { app.launchWrite { app.metrics.saveInjury(it) }; editing = null }, { app.launchWrite { app.metrics.deleteInjury(i.id) }; editing = null }) { editing = null } }
}

@Composable
private fun InjurySheet(i: Injury, plans: List<RecoveryDetail>, saved: Boolean, save: (Injury) -> Unit, delete: () -> Unit, dismiss: () -> Unit) {
    var row by remember { mutableStateOf(i) }; var pick by remember { mutableStateOf<String?>(null) }; var deleting by remember { mutableStateOf(false) }; val today = LocalDate.now()
    Sheet(dismiss) { Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
        Text(if (saved) "Injury" else "Add an injury", style = MaterialTheme.typography.headlineSmall)
        Choices(Area.entries, { it.name == row.area }, { it.label }, { row = row.copy(area = it.name) })
        Choices(listOf(true, false), { it == (row.healed == null) }, { if (it) "Active now" else "In the past" }, { row = row.copy(healed = if (it) null else row.healed ?: today.toString()) })
        QuietButton("Started ${LocalDate.parse(row.started).format(day)}", { pick = "started" }, Modifier.fillMaxWidth())
        row.healed?.let { QuietButton("Healed ${LocalDate.parse(it).format(day)}", { pick = "healed" }, Modifier.fillMaxWidth()) }
        if (row.healed == null && plans.isNotEmpty()) {
            Text("Recovery plan", style = MaterialTheme.typography.titleSmall)
            Choices(listOf(null) + plans.sortedByDescending { it.plan.area == row.area }, { it?.plan?.id == row.planId?.takeIf { id -> plans.any { p -> p.plan.id == id } } }, { it?.plan?.name ?: "None" }, { row = row.copy(planId = it?.plan?.id) })
        }
        Field(row.notes, { row = row.copy(notes = it) }, "Notes", lines = 2)
        ForgeButton("Save injury", { save(row.copy(notes = row.notes.trim())) }, Modifier.fillMaxWidth(), enabled = row.area.isNotBlank())
        if (saved) QuietButton("Delete", { deleting = true }, Modifier.fillMaxWidth(), ForgeIcons.Trash, danger = true)
    } }
    pick?.let { which -> DatePick({ pick = null }, LocalDate.parse(if (which == "healed") row.healed ?: row.started else row.started)) { d ->
        val to = minOf(d, today).toString()
        row = if (which == "healed") row.copy(healed = maxOf(to, row.started)) else row.copy(started = to, healed = row.healed?.let { maxOf(it, to) })
    } }
    if (deleting) Confirm("Delete this injury?", "Suggested weights will no longer take it into account.", "Delete", delete, { deleting = false })
}
