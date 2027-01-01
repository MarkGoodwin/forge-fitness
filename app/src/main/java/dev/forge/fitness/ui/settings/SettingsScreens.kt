package dev.forge.fitness.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import dev.forge.fitness.data.Accent
import dev.forge.fitness.ui.theme.forgeColors
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import dev.forge.fitness.BuildConfig
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.ThemeMode
import dev.forge.fitness.data.db.WeightUnit
import dev.forge.fitness.data.transfer.*
import dev.forge.fitness.domain.ItemState
import dev.forge.fitness.ui.LocalSettings
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.widget.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun SettingsScreen(app: ForgeApp, activities: () -> Unit, data: () -> Unit, metrics: () -> Unit, you: () -> Unit, guide: () -> Unit, back: () -> Unit) {
    val s = LocalSettings.current; val scope = rememberMainScope(); val m = GlanceAppWidgetManager(app)
    var timing by remember { mutableStateOf(false) }; var refused by remember { mutableStateOf(false) }
    fun set(f: (dev.forge.fitness.data.Settings) -> dev.forge.fitness.data.Settings) { scope.launch { app.settings.update(f) } }
    SubScreen("Settings", back) { p -> Column(Modifier.fillMaxSize().padding(p).verticalScroll(rememberScrollState())) {
        ListRow("About you", supporting = "Level, age, body weight and injuries. Used for your dailies and suggested weights.", onClick = you, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp)) })
        ListRow("How to use Forge", supporting = "The walkthrough again. Six short steps.", onClick = guide, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp)) })
        SectionTitle("General")
        Setting("Weight unit") { Choices(WeightUnit.entries, { it == s.unit }, { if (it == WeightUnit.LB) "Pounds" else "Kilograms" }, { u -> set { it.copy(unit = u) } }) }
        Setting("Appearance") { Choices(ThemeMode.entries, { it == s.theme }, { when (it) { ThemeMode.SYSTEM -> "Follow phone"; ThemeMode.DARK -> "Dark"; ThemeMode.LIGHT -> "Light" } }, { t -> set { it.copy(theme = t) } }) }
        Setting("Color") { ColorChoice(s.accent) { c -> set { it.copy(accent = c) } } }
        SwitchRow("Vibrate when I check something off", null, s.haptics) { v -> set { it.copy(haptics = v) } }
        ListRow("Activities", supporting = "Order, archive and restore", onClick = activities)
        SectionTitle("During a workout")
        SwitchRow("One-handed mode", "Bigger buttons, and one at the bottom that finishes the next set", s.oneHanded) { v -> set { it.copy(oneHanded = v) } }
        SwitchRow("Keep the screen on", null, s.keepOn) { v -> set { it.copy(keepOn = v) } }
        SwitchRow("Speak the cues", "Says \"Go\", \"Rest\" and \"Last set\"", s.voice) { v -> set { it.copy(voice = v) } }
        SectionTitle("Reminders")
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) { set { it.copy(eveningAt = null) }; refused = true } }
        SwitchRow("Evening reminder", "Only if something on your list is still open", s.eveningAt != null) { v ->
            set { it.copy(eveningAt = if (v) 20 * 60 else null) }
            if (v && app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        if (refused) Text("Notifications are off for Forge. Turn them on in the phone's settings first.", Modifier.padding(horizontal = Edge), color = Forge.colors.error)
        s.eveningAt?.let { at -> ListRow("Remind me at ${clockTime(at)}", onClick = { timing = true }, trailing = { Icon(ForgeIcons.Right, null, Modifier.padding(12.dp)) }) }
        SwitchRow("Weekly backup reminder", "Shown on Today when the last backup is a week old", s.backupReminder) { v -> set { it.copy(backupReminder = v) } }
        SectionTitle("Rest timer")
        SwitchRow("Start rest after each set", null, s.restTimer) { v -> set { it.copy(restTimer = v) } }
        SwitchRow("Notify me when rest is over", "When the app is not in front", s.restNotify) { v -> set { it.copy(restNotify = v) } }
        Setting("Rest when a workout does not say") { Choices(listOf(45, 60, 90, 120, 180), { it == s.restSec }, { "$it sec" }, { r -> set { it.copy(restSec = r) } }) }
        SectionTitle("Widgets")
        ListRow("Add the 2 × 2 checklist", supporting = "Progress and a few activities", onClick = { scope.launch { m.requestPinGlanceAppWidget(CompactWidgetReceiver::class.java) } }, leading = { Icon(ForgeIcons.Add, null) })
        ListRow("Add the 3 × 3 checklist and workout", supporting = "More activities and today's workout", onClick = { scope.launch { m.requestPinGlanceAppWidget(ExpandedWidgetReceiver::class.java) } }, leading = { Icon(ForgeIcons.Add, null) })
        Text("To choose a widget's activities, touch and hold it on the home screen, then tap Settings.", Modifier.padding(Edge, 4.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
        SectionTitle("Body")
        SwitchRow("Track body measurements", "Weight, measurements, resting heart rate and sleep", s.bodyMetrics) { v -> set { it.copy(bodyMetrics = v) } }
        if (s.bodyMetrics) ListRow("Body measurements", onClick = metrics)
        SectionTitle("Your data")
        ListRow("Backup, restore, import and export", onClick = data)
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.forge.fitness.R.drawable.logo), "Forge Fitness", Modifier.padding(top = 24.dp).size(140.dp).align(Alignment.CenterHorizontally))
        if (timing) s.eveningAt?.let { at -> TimePick(at, { timing = false }) { t -> set { it.copy(eveningAt = t) } } }
        Text("Version ${BuildConfig.VERSION_NAME}. Everything stays on this phone unless you export it.", Modifier.padding(Edge, 16.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    } }
}
/** Each choice shows its own color and its name. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorChoice(now: Accent, pick: (Accent) -> Unit) = FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(4.dp)) { Accent.entries.forEach { a ->
    val c = forgeColors(a, Forge.colors.dark); val on = a == now
    Column(Modifier.widthIn(min = 60.dp).clip(MaterialTheme.shapes.medium).selectable(on, role = Role.RadioButton) { pick(a) }.padding(6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp).then(if (on) Modifier.border(2.dp, Forge.colors.text, MaterialTheme.shapes.medium) else Modifier).padding(4.dp).clip(MaterialTheme.shapes.small).background(c.accent), Alignment.Center) { if (on) Icon(ForgeIcons.Check, null, Modifier.size(20.dp), tint = c.onAccent) }
        Text(a.label, style = MaterialTheme.typography.labelMedium, color = if (on) Forge.colors.text else Forge.colors.textMuted)
    }
} }

private fun clockTime(minutes: Int) = java.time.LocalTime.of(minutes / 60 % 24, minutes % 60).format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePick(minutes: Int, dismiss: () -> Unit, pick: (Int) -> Unit) {
    val state = rememberTimePickerState(minutes / 60, minutes % 60)
    AlertDialog(dismiss, { TextButton({ pick(state.hour * 60 + state.minute); dismiss() }) { Text("OK") } }, dismissButton = { TextButton(dismiss) { Text("Cancel", color = Forge.colors.text) } }, text = { TimeInput(state) }, title = { Text("Remind me at") })
}

@Composable private fun Setting(title: String, content: @Composable () -> Unit) = Column(Modifier.padding(Edge, 8.dp)) { Text(title, style = MaterialTheme.typography.bodyLarge); content() }

@Composable
fun DataScreen(app: ForgeApp, import: () -> Unit, back: () -> Unit) {
    val scope = rememberMainScope(); var message by remember { mutableStateOf<Pair<String, String>?>(null) }; var pending by remember { mutableStateOf<BackupFile?>(null) }; var busy by remember { mutableStateOf(false) }
    fun run(title: String, f: suspend () -> String?) { scope.launch { busy = true; try { f()?.let { message = title to it } } catch (e: TransferException) { message = "Nothing was changed" to e.message!! } catch (e: java.io.IOException) { message = "The file could not be used" to "Check that the location is available, then try again." } catch (e: SecurityException) { message = "The file could not be used" to "Access to that location was refused." }; busy = false } }
    @Composable fun saver(mime: String, saved: suspend () -> Unit = {}, text: suspend () -> String) = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri: Uri? -> if (uri != null) run("Saved") { app.backup.write(uri, text()); saved(); "The file is where you chose to save it." } }
    val backup = saver("application/json", { app.settings.updatePhone { it.copy(backedUp = app.activities.today().toString(), backupLater = null) } }) { app.backup.export() }; val library = saver("application/json") { app.importer.export() }
    val workouts = saver("text/csv") { Csv.workouts(app.workouts.completed.first()) }; val activity = saver("text/csv") { app.backup.snapshot().let { Csv.activities(it.activities, it.activityRecords) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) run("") { pending = app.backup.parse(app.backup.read(uri)); null } }
    val day = LocalDate.now()
    SubScreen("Your data", back) { p -> Column(Modifier.fillMaxSize().padding(p).verticalScroll(rememberScrollState())) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Forge.colors.accent, trackColor = Forge.colors.line)
        SectionTitle("Backup"); ListRow("Save a backup", supporting = "Everything in one file. Google Drive appears in the file picker if it is installed.", onClick = { backup.launch("forge-backup-$day.json") })
        ListRow("Restore a backup", supporting = "Replaces what is on this phone. Asks first.", onClick = { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) })
        ListRow("Undo the last restore", supporting = "Uses the copy saved just before it", onClick = { run("") { val f = app.backup.newestSafetyCopy() ?: throw TransferException("There is no saved copy yet. One is made before every restore."); pending = app.backup.parse(f.readText()); null } })
        SectionTitle("Workout library"); ListRow("Import a library file", supporting = "Preview it and choose what to add", onClick = import); ListRow("Export the library", supporting = "Workouts, programs and exercises", onClick = { library.launch("forge-library-$day.json") })
        SectionTitle("Spreadsheets"); ListRow("Export workout history", supporting = "CSV, one row per set", onClick = { workouts.launch("forge-workouts-$day.csv") }); ListRow("Export activity history", supporting = "CSV, one row per activity and day", onClick = { activity.launch("forge-activities-$day.csv") })
    } }
    pending?.let { b -> Confirm("Replace everything on this phone?", "The backup from ${b.createdAt.take(10)} has ${b.data.summary}. It replaces all current data. A copy of the current data is saved first.", "Replace", { run("Restored") { app.backup.restore(b); app.refreshWidgets(); "Your data is back: ${b.data.summary}." } }, { pending = null }) }
    message?.let { (t, m) -> AlertDialog({ message = null }, { TextButton({ message = null }) { Text("OK") } }, title = { Text(t) }, text = { Text(m) }) }
}

@Composable
fun ImportScreen(app: ForgeApp, back: () -> Unit) {
    val scope = rememberMainScope(); var preview by remember { mutableStateOf<ImportPreview?>(null) }; var error by remember { mutableStateOf<String?>(null) }; var added by remember { mutableStateOf<Int?>(null) }; var name by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val chosen = remember { mutableStateListOf<String>() }; val expanded = remember { mutableStateListOf<String>() }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch {
        error = null; added = null; preview = null
        try { val v = app.importer.preview(app.importer.parse(app.backup.read(uri))); chosen.clear(); chosen.addAll(v.entries.filter { it.selected }.map { it.id }); name = uri.lastPathSegment.orEmpty().substringAfterLast('/'); preview = v } catch (e: TransferException) { error = e.message } catch (e: java.io.IOException) { error = "The file could not be read." } catch (e: SecurityException) { error = "Access to that file was refused." } } }
    val pick = { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }; val v = preview
    SubScreen("Import library", back, bottom = { if (v != null && added == null) Box(Modifier.background(Forge.colors.background).navigationBarsPadding().padding(Edge, 12.dp)) {
        ForgeButton(if (chosen.isEmpty()) "Nothing selected" else "Add ${chosen.size} to my library", { busy = true; scope.launch { try { added = app.importer.import(v, chosen.toSet(), name) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; error = "The import failed, so nothing was added."; preview = null }; busy = false } }, Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty() && !busy) } }) { p ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = p) {
            if (added != null) item { EmptyState("Added $added to your library", "Find workouts, programs and presets under Train, and activities on Today.") { ForgeButton("Done", back, Modifier.fillMaxWidth()) } }
            else if (v == null) { item { EmptyState("Add workouts from a file", "Choose a Forge library file. You will see what is inside before anything is added.") { ForgeButton("Choose file", pick) } }; error?.let { e -> item { Text(e, Modifier.padding(Edge), color = Forge.colors.error) } } }
            else {
                item { Text("${v.newExercises} new exercises. ${v.reusedExercises} are already in your library and will be reused as they are.", Modifier.padding(Edge, 8.dp), color = Forge.colors.textMuted) }
                val updates = v.entries.filter { it.status == ImportStatus.CHANGED }.map { it.id }
                if (updates.isNotEmpty()) item { QuietButton(if (updates.size == 1) "Select the 1 update" else "Select all ${updates.size} updates", { chosen.addAll(updates - chosen.toSet()) }, Modifier.fillMaxWidth().padding(horizontal = Edge), enabled = !chosen.containsAll(updates)) }
                listOf(ImportKind.GUIDE, ImportKind.PRESET, ImportKind.RECOVERY, ImportKind.ACTIVITY, ImportKind.WORKOUT, ImportKind.PROGRAM).forEach { kind -> val list = v.entries.filter { it.kind == kind }; if (list.isNotEmpty()) {
                    item(kind) { SectionTitle(when (kind) { ImportKind.WORKOUT -> "Workouts"; ImportKind.PROGRAM -> "Programs"; ImportKind.RECOVERY -> "Recovery plans"; ImportKind.ACTIVITY -> "Daily activities"; ImportKind.PRESET -> "Presets"; ImportKind.GUIDE -> "How-to text" }) { val ids = list.filter { it.status != ImportStatus.UNCHANGED }.map { it.id }; if (ids.isNotEmpty()) TextButton({ if (chosen.containsAll(ids)) chosen.removeAll(ids) else chosen.addAll(ids - chosen.toSet()) }) { Text(if (chosen.containsAll(ids)) "Select none" else "Select all") } } }
                    items(list, { it.id }) { e -> EntryRow(e, e.id in chosen, e.id in expanded, { if (e.id in chosen) chosen.remove(e.id) else chosen.add(e.id) }) { if (e.id in expanded) expanded.remove(e.id) else expanded.add(e.id) } }
                } }
            }
        }
    }
}

@Composable
private fun EntryRow(e: ImportEntry, on: Boolean, open: Boolean, toggle: () -> Unit, expand: () -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp)) {
    val fixed = e.status == ImportStatus.UNCHANGED
    Box(Modifier.size(52.dp).clickable(!fixed, role = Role.Checkbox, onClick = toggle).semantics { contentDescription = "Add ${e.name}"; toggleableState = ToggleableState(on) }, Alignment.Center) { StateBox(if (fixed) ItemState.SKIPPED else if (on) ItemState.DONE else ItemState.OPEN, size = 24.dp) }
    Column(Modifier.weight(1f).clickable(onClickLabel = if (open) "Hide details" else "Show details", onClick = expand).padding(8.dp)) {
        Text(e.name, style = MaterialTheme.typography.titleSmall)
        Text(listOf(when (e.status) { ImportStatus.NEW -> ""; ImportStatus.CHANGED -> "Different from yours. Selecting it replaces your version."; ImportStatus.UNCHANGED -> "Already in your library" }, e.detail, e.source).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
        if (e.review.isNotEmpty() && !open) Text("${e.review.size} to review", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.amber)
        if (open) { e.review.forEach { Text("Review: $it", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.amber) }; e.lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) } }
    }
}
