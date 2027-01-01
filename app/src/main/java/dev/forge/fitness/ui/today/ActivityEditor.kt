package dev.forge.fitness.ui.today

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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.Schedules
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import kotlinx.coroutines.launch
import java.time.LocalDate

private val longDate = java.time.format.DateTimeFormatter.ofPattern("MMMM d, yyyy")
private val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val palette = listOf(null, 0xFFB7D36B, 0xFFE3B25B, 0xFFE58F72, 0xFF7FB8C9, 0xFFA79BD6, 0xFFD48FB0)
private val colorNames = listOf("No color", "Lime", "Amber", "Clay", "Blue", "Violet", "Pink")

fun scheduleText(s: ActivitySchedule?): String = when {
    s == null -> "Not scheduled"
    s.type == ScheduleType.DATES -> "On chosen dates"
    s.daysMask == Schedules.EVERY_DAY -> "Every day"
    s.daysMask == Schedules.WEEKDAYS -> "Weekdays"
    s.daysMask == Schedules.WEEKENDS -> "Weekends"
    s.daysMask == 0 -> "Not scheduled"
    else -> dayNames.filterIndexed { i, _ -> s.daysMask shr i and 1 == 1 }.joinToString(", ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityEditor(app: ForgeApp, id: String?, back: () -> Unit) {
    var loaded by rememberSaveable { mutableStateOf(id == null) }
    var name by rememberSaveable { mutableStateOf("") }; var description by rememberSaveable { mutableStateOf("") }
    var icon by rememberSaveable { mutableStateOf("check") }; var category by rememberSaveable { mutableStateOf("General") }
    var color by rememberSaveable { mutableStateOf<Int?>(null) }; var tracking by rememberSaveable { mutableStateOf(ActivityTracking.BOOLEAN) }
    var unit by rememberSaveable { mutableStateOf("") }; var increment by rememberSaveable { mutableStateOf("1") }; var target by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(ScheduleType.DAYS) }; var mask by rememberSaveable { mutableIntStateOf(127) }; var dates by rememberSaveable { mutableStateOf("") }
    var onWidget by rememberSaveable { mutableStateOf(true) }; var widgetLabel by rememberSaveable { mutableStateOf("") }; var linked by rememberSaveable { mutableStateOf(false) }
    var season by rememberSaveable { mutableStateOf<Int?>(null) }; var seasonText by rememberSaveable { mutableStateOf<String?>(null) }
    var original by remember { mutableStateOf<Activity?>(null) }
    var tried by rememberSaveable { mutableStateOf(false) }; var confirmDelete by remember { mutableStateOf(false) }; var pickDate by remember { mutableStateOf(false) }
    val scope = rememberMainScope()

    LaunchedEffect(id) {
        if (id == null) return@LaunchedEffect
        val a = app.activities.byId(id) ?: return@LaunchedEffect back()
        original = a
        if (!loaded) {
            val s = app.activities.scheduleFor(id)
            name = a.name; description = a.description; icon = a.icon; category = a.category; color = a.color; tracking = a.tracking; unit = a.unitLabel; increment = a.increment.field()
            target = s?.target?.field().orEmpty(); type = s?.type ?: ScheduleType.DAYS; mask = s?.daysMask ?: 127; dates = s?.dates.orEmpty(); onWidget = a.showOnWidget; widgetLabel = a.widgetLabel; linked = a.linkedToWorkout
            season = s?.seasonDays; seasonText = Schedules.season(s, app.activities.today())?.let { if (it.finished) "Finished on ${it.end.format(longDate)}" else "Day ${it.day} of ${it.length}. Ends ${it.end.format(longDate)}" }
            loaded = true
        }
    }
    // What the form held before any edit. Kept through rotation.
    var clean by rememberSaveable { mutableStateOf<String?>(null) }
    fun form() = listOf(name, description, icon, category, color, tracking, unit, increment, target, type, mask, dates, onWidget, widgetLabel, linked, season).joinToString("\u0001")
    LaunchedEffect(loaded) { if (loaded && clean == null) clean = form() }
    val nameError = if (tried && name.isBlank()) "Enter a name" else null
    val scheduleError = (type == ScheduleType.DAYS && mask == 0) || (type == ScheduleType.DATES && dates.isBlank())
    fun save() {
        tried = true
        if (name.isBlank() || scheduleError) return
        val a = (original ?: Activity(name = "")).copy(name = name.trim(), description = description.trim(), icon = icon, category = category.trim().ifEmpty { "General" }, color = color, tracking = tracking,
            unitLabel = unit.trim(), increment = increment.number()?.takeIf { it > 0 } ?: 1.0, showOnWidget = onWidget, widgetLabel = widgetLabel.trim(), linkedToWorkout = linked)
        scope.launch { app.activities.save(a, type, mask, dates, if (tracking == ActivityTracking.BOOLEAN) null else target.number()?.takeIf { it > 0 }, season); back() }
    }

    SubScreen(if (id == null) "New activity" else "Edit activity", askToLeave(clean != null && clean != form(), "activity", back), bottom = {
        Box(Modifier.background(Forge.colors.background).navigationBarsPadding().imePadding().padding(Edge, 12.dp)) { ForgeButton("Save activity", ::save, Modifier.fillMaxWidth(), enabled = loaded) }
    }) { p ->
        Column(Modifier.fillMaxSize().padding(p).consumeWindowInsets(p).verticalScroll(rememberScrollState()).padding(horizontal = Edge), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (original?.archived == true) Text("Archived. It stays off your list until you restore it.", color = Forge.colors.amber)
            Field(name, { name = it }, "Name", error = nameError)
            Field(description, { description = it }, "Description (optional)", lines = 2)

            Label("How do you track it?")
            Choices(ActivityTracking.entries, { it == tracking }, { when (it) { ActivityTracking.BOOLEAN -> "Done or not"; ActivityTracking.COUNTER -> "Count"; ActivityTracking.DURATION -> "Minutes"; ActivityTracking.NUMERIC -> "Number" } }, {
                tracking = it; if (it == ActivityTracking.DURATION) { unit = "min"; if (increment == "1") increment = "5" } })
            if (tracking != ActivityTracking.BOOLEAN) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(target, { target = it }, "Daily target", Modifier.weight(1f), number = true); Field(unit, { unit = it }, "Unit", Modifier.weight(1f))
                }
                Field(increment, { increment = it }, "Amount added by the + button", number = true)
            }

            Label("When?")
            Choices(listOf("Every day" to 127, "Weekdays" to 31, "Weekends" to 96), { type == ScheduleType.DAYS && mask == it.second }, { it.first }, { type = ScheduleType.DAYS; mask = it.second })
            Choices(dayNames.indices.toList(), { type == ScheduleType.DAYS && mask shr it and 1 == 1 }, { dayNames[it] }, { if (type != ScheduleType.DAYS) { type = ScheduleType.DAYS; mask = 0 }; mask = mask xor (1 shl it) })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (type == ScheduleType.DATES) dates.split(',').filter { it.isNotBlank() }.forEach { d ->
                    InputChip(true, { dates = dates.split(',').filter { it != d }.joinToString(",") }, { Text(d) }, trailingIcon = { Icon(ForgeIcons.Close, "Remove", Modifier.size(16.dp)) })
                }
                TextButton({ pickDate = true }) { Text("Add a specific date") }
            }
            SwitchRow("${season ?: 90}-day season", if (season == null) "Counts the days and stops at the end" else seasonText ?: "Starts today", season != null) { on -> season = if (on) 90 else null; seasonText = null }
            if (tried && scheduleError) Text("Choose at least one day", color = Forge.colors.error, style = MaterialTheme.typography.bodyMedium)
            if (id != null) Text("Schedule and target changes start today. Past days stay as they were.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)

            Label("Icon")
            FlowRow { ForgeIcons.activity.forEach { (key, v) ->
                Box(Modifier.size(52.dp).clip(MaterialTheme.shapes.medium).then(if (key == icon) Modifier.background(Forge.colors.surfaceHigh).border(2.dp, Forge.colors.accent, MaterialTheme.shapes.medium) else Modifier)
                    .clickable { icon = key }.semantics { contentDescription = "$key icon"; selected = key == icon; role = Role.RadioButton }, Alignment.Center) { Icon(v, null) }
            } }
            Label("Icon color")
            FlowRow { palette.forEachIndexed { i, v ->
                val value = v?.toInt(); val on = value == color
                Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.medium).clickable { color = value }.semantics { contentDescription = colorNames[i]; selected = on; role = Role.RadioButton }, Alignment.Center) {
                    Box(Modifier.size(28.dp).clip(MaterialTheme.shapes.small).background(value?.let(::Color) ?: Forge.colors.surfaceHigh), Alignment.Center) { if (on) Icon(ForgeIcons.Check, null, Modifier.size(18.dp), tint = if (v == null) Forge.colors.text else Color(0xFF171D08)) }
                }
            } }
            Field(category, { category = it }, "Category")
            Column(Modifier.fillMaxWidth()) {
                SwitchRow("Complete when I finish a workout", "Forge asks at the end of each workout", linked) { linked = it }
                SwitchRow("Show on widgets", null, onWidget) { onWidget = it }
            }
            if (onWidget) Field(widgetLabel, { widgetLabel = it }, "Different name on widgets (optional)")
            if (id != null) QuietButton("Delete activity", { confirmDelete = true }, Modifier.fillMaxWidth(), ForgeIcons.Trash, danger = true)
            Spacer(Modifier.height(16.dp))
        }
    }
    if (pickDate) DatePick({ pickDate = false }) { d -> type = ScheduleType.DATES; dates = (dates.split(',').filter { it.isNotBlank() } + d.toString()).distinct().sorted().joinToString(",") }
    if (confirmDelete) Confirm("Delete $name?", "This also deletes every past record of it. To keep the history, archive it instead.", "Delete", { scope.launch { app.activities.delete(id!!); back() } }, { confirmDelete = false })
}

@Composable private fun Label(text: String) = Text(text, Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePick(dismiss: () -> Unit, initial: LocalDate = LocalDate.now(), onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.toEpochDay() * 86_400_000L)
    DatePickerDialog(dismiss, { TextButton({ state.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(it / 86_400_000L)) }; dismiss() }) { Text("OK") } },
        dismissButton = { TextButton(dismiss) { Text("Cancel", color = Forge.colors.text) } }) { DatePicker(state) }
}

/** Order, archive and restore. */
@Composable
fun ManageActivities(app: ForgeApp, edit: (String?) -> Unit, back: () -> Unit) {
    val all by app.activities.activities.collectAsState(emptyList())
    val scope = rememberMainScope()
    val (archived, active) = all.partition { it.archived }
    var menu by remember { mutableStateOf<Activity?>(null) }; var deleting by remember { mutableStateOf<Activity?>(null) }
    fun move(from: Int, to: Int) { val ids = active.map { it.id }.toMutableList(); ids.add(to, ids.removeAt(from)); scope.launch { app.activities.reorder(ids + archived.map { it.id }) } }
    SubScreen("Activities", back, actions = { IconAction(ForgeIcons.Add, "Add activity", { edit(null) }) }) { p ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = p) {
            if (all.isEmpty()) item { EmptyState("No activities yet", "Add the things you want to do regularly, such as stretching or drinking water.") { ForgeButton("Add activity", { edit(null) }) } }
            items(active, { it.id }) { a ->
                val i = active.indexOf(a)
                ListRow(a.name, Modifier.animateItem(), a.category, { menu = a }, { Icon(ForgeIcons.activity[a.icon] ?: ForgeIcons.Check, null, tint = a.color?.let(::Color) ?: Forge.colors.textMuted) }) {
                    IconAction(ForgeIcons.Up, "Move ${a.name} up", { move(i, i - 1) }, enabled = i > 0); IconAction(ForgeIcons.Down, "Move ${a.name} down", { move(i, i + 1) }, enabled = i < active.lastIndex)
                }
            }
            if (archived.isNotEmpty()) item { SectionTitle("Archived") }
            items(archived, { it.id }) { a -> ListRow(a.name, Modifier.animateItem(), "History kept", { menu = a }) }
        }
    }
    menu?.let { a -> Sheet({ menu = null }) {
        Text(a.name, Modifier.padding(Edge, 4.dp), style = MaterialTheme.typography.headlineSmall)
        ListRow("Edit", onClick = { menu = null; edit(a.id) }, leading = { Icon(ForgeIcons.Edit, null) })
        if (a.archived) ListRow("Restore", supporting = "Schedules it again from today", onClick = { menu = null; scope.launch { app.activities.restore(a.id) } })
        else ListRow("Archive", supporting = "Stops from today and keeps the history", onClick = { menu = null; scope.launch { app.activities.archive(a.id) } })
        ListRow("Delete", supporting = "Removes the activity and its history", onClick = { menu = null; deleting = a }, leading = { Icon(ForgeIcons.Trash, null, tint = Forge.colors.error) })
    } }
    deleting?.let { a -> Confirm("Delete ${a.name}?", "This also deletes every past record of it. To keep the history, archive it instead.", "Delete", { scope.launch { app.activities.delete(a.id) } }, { deleting = null }) }
}
