package dev.forge.fitness.ui.train

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.domain.*
import dev.forge.fitness.ui.LocalSettings
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class SetActions(
    val save: (String, (LoggedSet) -> LoggedSet) -> Unit, val complete: (LoggedSet, (LoggedSet) -> LoggedSet) -> Unit, val undo: (String) -> Unit, val addSet: (String) -> Unit, val removeSet: (String) -> Unit, val details: (LoggedSet) -> Unit, val menu: (SessionExerciseDetail) -> Unit)

@Composable
fun ActiveWorkout(app: ForgeApp, back: () -> Unit, finished: (String) -> Unit) {
    val open by produceState<Pair<Boolean, String?>>(false to null) { app.workouts.open.collect { value = true to it?.id } }
    val id = open.second
    if (!open.first) return
    if (id == null) return SubScreen("Workout", back) { p -> Box(Modifier.padding(p)) { EmptyState("No workout in progress", "Start one from Today or Train.") { ForgeButton("Go back", back) } } }
    val detail by remember(id) { app.workouts.observe(id) }.collectAsState(null)
    // A new screen for each workout, so nothing is left over when a run moves on to the next daily.
    key(id) { detail?.takeIf { it.session.id == id }?.let { WorkoutContent(app, it, back, finished) } }
}

@Composable
private fun WorkoutContent(app: ForgeApp, d: SessionDetail, back: () -> Unit, finished: (String) -> Unit) {
    val s = d.session; val w = app.workouts; val scope = rememberMainScope(); val settings = LocalSettings.current; val haptic = LocalHapticFeedback.current
    fun run(f: suspend () -> Unit) { scope.launch { f() } }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(200) } }
    LifecycleResumeEffect(Unit) { app.workoutVisible = true; app.getSystemService(android.app.NotificationManager::class.java).cancel(dev.forge.fitness.system.RestReceiver.ID); onPauseOrDispose { app.workoutVisible = false } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (settings.restNotify && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
    val resting = s.restEndsAt != null && s.restEndsAt > now
    val left by rememberUpdatedState(d.exercises.filter { !it.row.skipped }.sumOf { e -> e.sets.count { it.completedAt == null } })
    LaunchedEffect(s.restEndsAt) { val end = s.restEndsAt ?: return@LaunchedEffect; val wait = end - System.currentTimeMillis(); if (wait > 0) { delay(wait); if (settings.haptics) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); delay(250); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        if (app.workoutVisible && left > 0) { app.cues.say(if (left == 1) "Last set. Go." else "Go."); app.cues.release() } } }

    // Sweat and chalk do not go well with a lock screen.
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(settings.keepOn, s.status) { view.keepScreenOn = settings.keepOn && s.status == SessionStatus.ACTIVE; onDispose { view.keepScreenOn = false } }
    val counting = app.countdown.state.collectAsState().value?.takeIf { it.sessionId == s.id }
    val step by app.dailies.step.collectAsState(null)
    val previous by produceState(emptyMap<String, List<LoggedSet>>(), d.exercises.map { it.row.exerciseId }) { value = d.exercises.mapNotNull { it.row.exerciseId }.distinct().associateWith { w.previousSets(it, s.id) } }
    var changed by remember { mutableIntStateOf(0) }
    val lifts by produceState(emptyMap<String, Lift>(), d.exercises.map { it.row.exerciseId }, changed) { value = d.exercises.mapNotNull { it.row.exerciseId }.distinct().associateWith { w.lift(it, s.id) } }
    var about by remember { mutableStateOf<String?>(null) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    // In a superset or circuit, "current" moves to whichever exercise is furthest behind.
    val auto = d.exercises.firstOrNull { e -> !e.row.skipped && e.sets.any { it.completedAt == null } }?.let { first ->
        if (first.row.groupId == null) first else d.exercises.filter { it.row.groupId == first.row.groupId && !it.row.skipped && it.sets.any { x -> x.completedAt == null } }.minBy { it.sets.count { x -> x.completedAt != null } } }
    val current = d.exercises.firstOrNull { it.row.id == chosen } ?: auto
    val list = rememberLazyListState()
    LaunchedEffect(current?.row?.id) { val i = d.exercises.indexOfFirst { it.row.id == current?.row?.id }; if (i > 0) list.animateScrollToItem(i) }

    var adding by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf<String?>(null) }; var setId by remember { mutableStateOf<String?>(null) }; var options by remember { mutableStateOf(false) }; var finishing by rememberSaveable { mutableStateOf(false) }; var discarding by remember { mutableStateOf(false) }; var swapping by remember { mutableStateOf<SessionExerciseDetail?>(null) }
    var hurting by remember { mutableStateOf<String?>(null) }; var avoiding by remember { mutableStateOf<Area?>(null) }; var finishingRun by remember { mutableStateOf(false) }
    // Without a finished set, the one being done is the one that hurts.
    fun hurt(e: SessionExerciseDetail, set: LoggedSet?) { if (counting != null) app.countdown.pause(); (set ?: e.sets.firstOrNull())?.let { x -> run { w.setHurt(x.id, true) } }; hurting = e.row.id }
    val a = SetActions({ id, change -> run { w.updateSet(id, change) } }, { it, fill ->
        if (settings.haptics) haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        // Finishing the exercise you opened by hand hands control back to automatic order.
        val mine = d.exercises.firstOrNull { e -> e.row.id == it.sessionExerciseId }
        if (mine?.row?.groupId != null || mine?.sets?.count { x -> x.completedAt == null } == 1) chosen = null
        run { w.completeSet(it.id, fill = fill) }
    }, { run { w.undoSet(it) } }, { run { w.addSet(it) } }, { run { w.removeSet(it) } }, { setId = it.id }, { menu = it.row.id })

    SubScreen(s.name, back, actions = {
        Text(clock(s.elapsedMs(now) / 1000), Modifier.semantics { contentDescription = "Elapsed " + minutes(s.elapsedMs(now)) }, style = MaterialTheme.typography.titleMedium, color = if (s.status == SessionStatus.PAUSED) Forge.colors.amber else Forge.colors.textMuted)
        if (s.status == SessionStatus.PAUSED) IconAction(ForgeIcons.Play, "Resume workout", { run { w.resume(s.id) } }, tint = Forge.colors.amber) else IconAction(ForgeIcons.Pause, "Pause workout", { if (counting != null) app.countdown.pause(); run { w.pause(s.id) } })
        IconAction(ForgeIcons.More, "Workout options", { options = true })
    }, bottom = {
        Column(Modifier.background(Forge.colors.surface).navigationBarsPadding().imePadding().padding(Edge, 12.dp), Arrangement.spacedBy(10.dp)) {
            val next = (current?.takeIf { e -> !e.row.skipped && e.sets.any { it.completedAt == null } } ?: auto)?.let { e -> e to e.sets.first { it.completedAt == null } }
            if (counting != null) CountdownBar(counting, now, settings.oneHanded, app.countdown) { if (s.status == SessionStatus.PAUSED) run { w.resume(s.id) } }
            else if (resting && left > 0) RestBar(s, now, settings.oneHanded, { run { w.adjustRest(s.id, it) } }) { run { w.stopRest(s.id) } }
            else if (settings.oneHanded && next != null) {
                val (e, set) = next; val filled = filled(e.row, set, hintFor(e, e.sets.indexOf(set), previous[e.row.exerciseId].orEmpty(), lifts[e.row.exerciseId], s.easy, adviceFor(e, lifts[e.row.exerciseId], s.easy)))
                Row(verticalAlignment = Alignment.CenterVertically) { Text("${d.doneSets} of ${d.totalSets} sets", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); QuietButton("Finish", { finishing = true }) }
                Button({ a.complete(set) { now -> filled(e.row, now, filled) } }, Modifier.fillMaxWidth().heightIn(min = 96.dp).testTag("big-done"), shape = MaterialTheme.shapes.large) { Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Done: set ${e.sets.indexOf(set) + 1} of ${e.sets.size}", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Text(listOf(e.row.name, setText(e.row, filled)).filter { it.isNotBlank() }.joinToString(", "), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                } }
            }
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("${d.doneSets} of ${d.totalSets} sets", style = MaterialTheme.typography.titleMedium); Text(if (s.status == SessionStatus.PAUSED) "Paused" else d.exercises.count { e -> !e.row.skipped && e.sets.any { it.completedAt == null } }.let { if (it == 0) "Every set is done" else if (it == 1) "1 exercise left" else "$it exercises left" }, style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted) }
                val all = left == 0 && d.doneSets > 0; val run = step
                // Every exercise was skipped, for an injury for example. There is nothing to save, but the run goes on.
                if (left == 0 && d.doneSets == 0 && run != null) ForgeButton(run.next?.let { "Skip to $it" } ?: "Skip this daily", { finishingRun = true; app.launchWrite { app.countdown.stop(); w.delete(s.id); if (app.dailies.next() == null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { back() } } }, Modifier.widthIn(max = 220.dp), enabled = !finishingRun)
                else if (all && run != null) ForgeButton(run.next?.let { "Next: $it" } ?: "Finish", { finishingRun = true; app.launchWrite { finishDaily(app, d, finished) } }, Modifier.widthIn(max = 220.dp).then(if (settings.oneHanded) Modifier.heightIn(min = 96.dp) else Modifier), enabled = !finishingRun)
                else if (all) ForgeButton("Finish", { finishing = true }, if (settings.oneHanded) Modifier.heightIn(min = 96.dp) else Modifier) else QuietButton("Finish", { finishing = true })
            }
            SegmentBar(d.doneSets, d.totalSets, height = 6.dp)
        }
    }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(top = p.calculateTopPadding()).testTag("workout"), list, PaddingValues(bottom = p.calculateBottomPadding() + 16.dp)) {
            step?.let { r -> item { Text("Daily ${r.at} of ${r.of}" + (r.next?.let { ". Next: $it" } ?: ""), Modifier.padding(Edge, 8.dp), style = MaterialTheme.typography.titleSmall) } }
            s.shortTo?.let { item { Text("Shortened to fit $it minutes. The saved workout is unchanged.", Modifier.padding(Edge, 8.dp), color = Forge.colors.textMuted) } }
            if (s.easy) item { Text("Easier today. This one does not change your next weights.", Modifier.padding(Edge, 8.dp), color = Forge.colors.textMuted) }
            if (d.exercises.isEmpty()) item { EmptyState("Add your first exercise", "Your sets are saved as you enter them.") }
            items(d.exercises, { it.row.id }) { e ->
                val first = e.row.groupId != null && d.exercises.first { it.row.groupId == e.row.groupId }.row.id == e.row.id
                Column(Modifier.animateItem()) {
                    if (first) Text(e.row.groupLabel.ifBlank { if (e.row.groupType == BlockType.CIRCUIT) "Circuit" else if (e.row.groupType == BlockType.INTERVAL) "Intervals" else "Superset" }, Modifier.padding(start = Edge, top = 16.dp), style = MaterialTheme.typography.labelMedium, color = Forge.colors.accent)
                    ExerciseSection(e, e.row.id == current?.row?.id, previous[e.row.exerciseId].orEmpty(), lifts[e.row.exerciseId], s.easy, a, { swapping = e }, { run { w.skip(e.row.id, false) }; chosen = e.row.id }, { about = e.row.exerciseId }, { list, unit -> run { w.addWarmUps(e.row.id, list, unit) } },
                        if (counting != null || e.row.skipped) emptyList() else Countdown.steps(d.exercises, e, settings.restSec), { steps -> countdownSets(d, steps, previous, lifts, s.easy)?.let { sets ->
                            // The suggested weights and reps are saved first, because the countdown checks sets off by itself.
                            run { sets.forEach { f -> w.updateSet(f.id) { it.copy(weight = it.weight ?: f.weight, reps = it.reps ?: f.reps) } }; w.stopRest(s.id); w.resume(s.id) }; app.countdown.start(s.id, steps) } }, { steps -> countdownSets(d, steps, previous, lifts, s.easy) != null }, { hurt(e, e.sets.filter { it.completedAt != null }.maxByOrNull { it.completedAt!! }) }) { chosen = e.row.id }
                }
            }
            item { QuietButton("Add exercise", { adding = true }, Modifier.fillMaxWidth().padding(Edge, 16.dp), ForgeIcons.Add) }
        }
    }

    if (adding) ExercisePicker(app, { adding = false }) { e -> run { w.addExercise(s.id, e) } }
    d.exercises.firstOrNull { it.row.id == menu }?.let { e -> ExerciseMenu(d, e, { menu = null }, ::run, w, app.countdown::stop) { menu = null; swapping = e } }
    about?.let { ExerciseSheet(app, it, { changed++ }) { about = null } }
    swapping?.let { e -> val sore = avoiding; val part = sore?.label?.lowercase() ?: lifts[e.row.exerciseId]?.care?.injury; val subs by produceState(emptyList<Exercise>()) { value = e.row.exerciseId?.let { if (part == null) app.library.substitutes(it) else w.safeSwaps(it, sore) }.orEmpty() }; ExercisePicker(app, { swapping = null; avoiding = null }, subs, part) { x -> app.countdown.stop(); run { w.substitute(e.row.id, x) } } }
    d.exercises.firstNotNullOfOrNull { e -> e.sets.firstOrNull { it.id == setId }?.let { e to it } }?.let { (e, x) -> SetSheet(e.row, x, { setId = null }, { run { w.updateSet(x.id, it) } }, { run { w.removeSet(x.id) }; setId = null }, { setId = null; hurt(e, x) }) }
    d.exercises.firstOrNull { it.row.id == hurting }?.let { e -> HurtSheet(app, e, lifts[e.row.exerciseId]?.exercise, { hurting = null }, { area -> hurting = null; avoiding = area; swapping = e }) { area ->
        hurting = null; app.countdown.stop(); run { val today = java.time.LocalDate.now().toString(); if (app.metrics.injuries.first().none { it.healed == null && it.area == area.name }) app.metrics.saveInjury(Injury(area = area.name, started = today, notes = "Hurt during ${e.row.name}")); w.skipInjured(s.id); changed++ }
    } }
    if (options) Sheet({ options = false }) {
        var notes by remember { mutableStateOf(s.notes) }
        Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
            Field(notes, { notes = it; run { w.session(s.id)?.let { f -> w.updateSession(f.copy(notes = notes)) } } }, "Workout notes", lines = 3)
            QuietButton("Discard workout", { options = false; discarding = true }, Modifier.fillMaxWidth(), ForgeIcons.Trash, danger = true)
        }
    }
    if (discarding) Confirm("Discard this workout?", "The ${d.doneSets} sets you recorded will be deleted.", "Discard", { app.countdown.stop(); app.launchWrite { app.dailies.stop(); w.delete(s.id) }; back() }, { discarding = false })
    if (finishing) FinishSheet(app, d, now, { finishing = false }, finished)
}

@Composable
private fun CountdownBar(c: dev.forge.fitness.system.CountdownState, now: Long, big: Boolean, runner: dev.forge.fitness.system.CountdownRunner, resumed: () -> Unit) = Column(Modifier.fillMaxWidth().testTag("countdown"), Arrangement.spacedBy(8.dp)) {
    val left = (c.left(now) + 999) / 1000; val paused = c.pausedLeft != null; val go = c.phase.kind == Countdown.Kind.GO
    val word = when { paused -> "Paused"; go -> "Go"; c.phase.kind == Countdown.Kind.READY -> "Get ready"; else -> "Rest" }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(word, style = MaterialTheme.typography.headlineMedium, color = if (paused) Forge.colors.amber else if (go) Forge.colors.accent else Forge.colors.text)
            Text("${if (go) "" else "Next: "}${c.step.exercise}, set ${c.step.set} of ${c.step.of}", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
        }
        Text(clock(left), Modifier.semantics { contentDescription = "$left seconds left" }, style = if (big) MaterialTheme.typography.displayLarge else MaterialTheme.typography.displayMedium)
    }
    val size = Modifier.heightIn(min = if (big) 80.dp else 52.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuietButton("Stop", { runner.stop() }, size.weight(1f).semantics { contentDescription = "Stop the countdown" })
        QuietButton(if (go) "End set" else "Skip", { runner.skip() }, size.weight(1f), enabled = !paused)
        ForgeButton(if (paused) "Resume" else "Pause", { if (paused) { resumed(); runner.resume() } else runner.pause() }, size.weight(1.2f))
    }
}

/** Finishes one daily of a run without asking anything, and goes straight to the next. */
private suspend fun finishDaily(app: ForgeApp, d: SessionDetail, finished: (String) -> Unit) {
    val date = java.time.LocalDate.parse(d.session.date); val own = Days.completedBy(d.session, app.activities.observeDay(date).first().items)
    app.countdown.stop(); app.workouts.finish(d.session.id); own.forEach { app.activities.completeFromWorkout(it.activity.id, date, d.session.id) }
    if (app.dailies.next() == null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { finished(d.session.id) }
}

/** Opens after "That hurt". The set is marked already. Everything here is optional. */
@Composable
private fun HurtSheet(app: ForgeApp, e: SessionExerciseDetail, exercise: Exercise?, dismiss: () -> Unit, swap: (Area?) -> Unit, injury: (Area) -> Unit) = Sheet(dismiss) {
    val also by produceState(emptyList<String>()) { value = e.row.exerciseId?.let { app.library.secondaryMuscles(it) }.orEmpty() }
    val areas = remember(exercise, also) { Area.guess(exercise, also) }; var area by remember { mutableStateOf<Area?>(null) }
    Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
        Text("Stop if it still hurts", style = MaterialTheme.typography.headlineSmall)
        Text(if (e.row.tracking == Tracking.WEIGHT_REPS) "The set is marked. Forge will not raise the weight for ${e.row.name} next time." else "The set is marked.", color = Forge.colors.textMuted)
        Text("Where does it hurt?", style = MaterialTheme.typography.titleSmall)
        Choices(areas, { it == area }, { it.label }, { area = if (area == it) null else it })
        ForgeButton("Swap ${e.row.name}", { swap(area) }, Modifier.fillMaxWidth(), ForgeIcons.Swap)
        QuietButton("Add it as an injury", { injury(area!!) }, Modifier.fillMaxWidth(), enabled = area != null)
        Text(if (area == null) "Pick a place to add an injury." else "This holds your streak and skips the exercises that work your ${area!!.label.lowercase()}, until you mark it healed.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
        QuietButton("Carry on", dismiss, Modifier.fillMaxWidth())
    }
}

@Composable
private fun RestBar(s: WorkoutSession, now: Long, big: Boolean, adjust: (Int) -> Unit, skip: () -> Unit) {
    val left = ((s.restEndsAt!! - now + 999) / 1000).coerceAtLeast(0)
    Row(Modifier.fillMaxWidth().testTag("rest"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) { Text("Rest", style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted); Text(clock(left), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(14.sp, 36.sp, 1.sp), style = MaterialTheme.typography.displaySmall) }
        val size = Modifier.heightIn(min = if (big) 96.dp else 52.dp)
        QuietButton("−15", { adjust(-15) }, size.semantics { contentDescription = "15 seconds less rest" }); QuietButton("+15", { adjust(15) }, size.semantics { contentDescription = "15 seconds more rest" }); ForgeButton("Skip", skip, size)
    }
}

fun setText(e: SessionExercise, s: LoggedSet): String {
    val w = s.weight?.let { "${it.trim()} ${s.unit.name.lowercase()}" }
    return when (e.tracking) {
        Tracking.WEIGHT_REPS -> listOfNotNull(w, s.reps?.toString()).joinToString(" × ") + if (w == null && s.reps != null) " reps" else ""
        Tracking.REPS -> (s.reps?.let { "$it reps" } ?: "") + (w?.let { " + $it" } ?: ""); Tracking.DURATION -> s.durationSec?.let { clock(it.toLong()) }.orEmpty()
        Tracking.WEIGHT_DURATION -> listOfNotNull(w, s.durationSec?.let { clock(it.toLong()) }).joinToString(" × "); Tracking.DISTANCE -> listOfNotNull(s.distanceM?.let { "${it.trim()} m" }, s.durationSec?.let { clock(it.toLong()) }).joinToString(" in ")
    }
}
private fun planned(s: LoggedSet) = dev.forge.fitness.data.transfer.LibraryImporter.describe(dev.forge.fitness.data.transfer.PlanLike(SetType.WORKING, s.planRepMin, s.planRepMax, s.planToFailure, s.planDurationSec, s.planDistanceM, s.planRpe))

@Composable
private fun ExerciseSection(e: SessionExerciseDetail, open: Boolean, previous: List<LoggedSet>, lift: Lift?, easy: Boolean, a: SetActions, swap: () -> Unit, doAnyway: () -> Unit, about: () -> Unit, warmUp: (List<Pair<Double, Int>>, WeightUnit) -> Unit, timer: List<Countdown.Step>, startTimer: (List<Countdown.Step>) -> Unit, canTime: (List<Countdown.Step>) -> Boolean, hurt: () -> Unit, choose: () -> Unit) {
    val done = e.sets.count { it.completedAt != null }; val all = done == e.sets.size && done > 0
    Column(Modifier.fillMaxWidth().then(if (open) Modifier.background(Forge.colors.surface) else Modifier)) {
        ListRow(e.row.name, supporting = when { e.row.skipped -> "Skipped"; open -> listOf(e.sets.firstOrNull { it.type == SetType.WORKING }?.let(::planned)?.let { if (it.isBlank()) "" else "Plan: $it" + if (e.row.perSide) " per side" else "" }.orEmpty(), if (previous.isEmpty()) "No earlier record" else "Last time: " + previous.filter { it.type != SetType.WARMUP }.joinToString(", ") { setText(e.row, it) }).filter { it.isNotBlank() }.joinToString("\n"); else -> "$done of ${e.sets.size} sets" },
            onClick = choose, leading = { StateBox(if (e.row.skipped) ItemState.SKIPPED else if (all) ItemState.DONE else if (done > 0) ItemState.PARTIAL else ItemState.OPEN, size = 22.dp, fraction = if (e.sets.isEmpty()) 0f else done.toFloat() / e.sets.size) },
            trailing = { if (open) IconAction(ForgeIcons.More, "Options for ${e.row.name}", { a.menu(e) }) })
        if (e.row.skipped) lift?.care?.injury?.let { part -> Column(Modifier.padding(horizontal = Edge)) {
            Text("It works your injured $part.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.amber)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(swap, Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Swap ${e.row.name}" }) { Text("Swap") }
                TextButton(doAnyway, Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Do ${e.row.name} anyway" }) { Text("Do it anyway", color = Forge.colors.textMuted) }
            }
        } }
        AnimatedVisibility(open && !e.row.skipped) { Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
            if (e.row.planNotes.isNotBlank()) Text(e.row.planNotes, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
            if (e.row.notes.isNotBlank()) Text(e.row.notes, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium)
            val advice = remember(lift, e.sets, easy) { adviceFor(e, lift, easy) }
            lift?.care?.injury?.let { part -> Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("This works your injured $part. Stop if it hurts, or swap it.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.amber)
                TextButton(swap, Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Swap ${e.row.name}" }) { Text("Swap") }
            } }
            if (e.row.tracking == Tracking.WEIGHT_REPS && lift != null && !easy) WeightAdvice(e, lift, advice, warmUp)
            e.sets.forEachIndexed { i, s -> key(s.id) {
                SetRow(e.row, s, i, hintFor(e, i, previous, lift, easy, advice), a, e.sets.take(i).count { it.type == s.type })
            } }
            if (timer.isNotEmpty() && !canTime(timer)) Text("Enter a weight for the first set to use the countdown.", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
            else if (timer.isNotEmpty()) QuietButton("Start countdown: ${Countdown.describe(timer)}", { startTimer(timer) }, Modifier.fillMaxWidth().padding(horizontal = 8.dp), ForgeIcons.Timer)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ a.addSet(e.row.id) }, Modifier.heightIn(min = 48.dp)) { Icon(ForgeIcons.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add set") }
                if (e.row.exerciseId != null) TextButton(about, Modifier.heightIn(min = 48.dp)) { Icon(ForgeIcons.File, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("How to") }
                TextButton(hurt, Modifier.heightIn(min = 48.dp).semantics { contentDescription = "That hurt, ${e.row.name}" }) { Text("That hurt", color = Forge.colors.textMuted) }
            }
        } }
    }
}

/** An easier workout has its weights filled in when it starts, so it gets no advice. */
private fun adviceFor(e: SessionExerciseDetail, lift: Lift?, easy: Boolean) = lift?.takeIf { !easy && e.row.tracking == Tracking.WEIGHT_REPS }?.let { Progression.advise(e.sets, it) }.orEmpty().filterValues { it.reason != Progression.Reason.FIRST || e.sets.none { s -> s.weight != null } }

/** The values shown in grey for set [i]: the suggestion, else this set from last time, else the last set done today. */
private fun hintFor(e: SessionExerciseDetail, i: Int, previous: List<LoggedSet>, lift: Lift?, easy: Boolean, advice: Map<Progression.Target, Progression.Advice>): LoggedSet? {
    val s = e.sets[i]; val nth = e.sets.take(i).count { it.type == s.type }
    val group = Progression.targets(e.sets).entries.firstOrNull { s in it.value }
    if (e.row.tracking == Tracking.WEIGHT_REPS && group != null) return suggested(s, group.value, advice[group.key])
    return previous.filter { it.type == s.type }.ifEmpty { null }?.let { it.getOrNull(nth) ?: it.last() }?.let { if (easy) it.copy(weight = it.weight?.let { w -> Progression.lighter(w, it.unit, lift?.exercise) }) else it } ?: e.sets.take(i).lastOrNull { it.completedAt != null && it.type == s.type }
}

/** [s] with everything left empty taken from [hint], and then from the plan. */
private fun filled(e: SessionExercise, s: LoggedSet, hint: LoggedSet?): LoggedSet {
    val t = e.tracking
    val weight = hint?.weight?.let { Lifting.convert(it, hint.unit, s.unit).let { v -> if (hint.unit == s.unit) v else Math.round(v * 2) / 2.0 } }
    // Last time only counts when the plan was the same. At a new level the plan's own numbers lead.
    val same = hint?.takeIf { it.planRepMin == s.planRepMin && it.planDurationSec == s.planDurationSec && it.planDistanceM == s.planDistanceM }
    return s.copy(weight = s.weight ?: weight.takeIf { t == Tracking.WEIGHT_REPS || t == Tracking.WEIGHT_DURATION }, reps = s.reps ?: (same?.reps ?: s.planRepMin).takeIf { t == Tracking.WEIGHT_REPS || t == Tracking.REPS },
        durationSec = s.durationSec ?: (same?.durationSec ?: s.planDurationSec).takeIf { t == Tracking.DURATION || t == Tracking.WEIGHT_DURATION || t == Tracking.DISTANCE }, distanceM = s.distanceM ?: (same?.distanceM ?: s.planDistanceM).takeIf { t == Tracking.DISTANCE })
}

/** The sets of a countdown with the weights and reps they will be saved with. Null when a weight is needed and not known yet. */
private fun countdownSets(d: SessionDetail, steps: List<Countdown.Step>, previous: Map<String, List<LoggedSet>>, lifts: Map<String, Lift>, easy: Boolean): List<LoggedSet>? {
    val ids = steps.map { it.setId }.toSet(); val out = mutableListOf<LoggedSet>()
    for (e in d.exercises) {
        if (e.sets.none { it.id in ids }) continue
        val lift = lifts[e.row.exerciseId]; val advice = adviceFor(e, lift, easy); var last: LoggedSet? = null
        e.sets.forEachIndexed { i, s ->
            var f = if (s.completedAt != null) s else filled(e.row, s, hintFor(e, i, previous[e.row.exerciseId].orEmpty(), lift, easy, advice))
            if (e.row.tracking == Tracking.WEIGHT_REPS && f.weight == null) f = f.copy(weight = last?.let { Lifting.convert(it.weight!!, it.unit, f.unit) })
            if (f.weight != null) last = f
            if (s.id in ids) { if (e.row.tracking == Tracking.WEIGHT_REPS && f.weight == null) return null; out += f }
        }
    }
    return out
}

/** The suggestion for one set. A weight you changed by hand earlier today carries on to the sets after it. */
private fun suggested(s: LoggedSet, group: List<LoggedSet>, advice: Progression.Advice?): LoggedSet {
    val n = group.indexOf(s); val last = group.take(n).lastOrNull { it.weight != null }
    val changed = last != null && last.weight != advice?.weights?.getOrNull(group.indexOf(last))
    return s.copy(weight = if (changed) Lifting.convert(last.weight!!, last.unit, s.unit) else advice?.weights?.getOrNull(n)?.let { Lifting.convert(it, advice.unit, s.unit) }, reps = advice?.reps?.getOrNull(n) ?: s.planRepMin)
}

fun adviceWeight(a: Progression.Advice): String = a.weights.distinct().joinToString(", ") { it.field() } + " " + a.unit.name.lowercase()
fun adviceReason(a: Progression.Advice): String { val u = a.unit.name.lowercase(); val t = a.target; return when (a.reason) {
    Progression.Reason.UP -> "Up ${a.step.field()} $u, because every set reached ${t.max} reps." + if (t.max > t.min) " Start again at ${t.min} reps." else ""
    Progression.Reason.REPS -> "Same weight. Add a rep where you can, until every set reaches ${t.max}."
    Progression.Reason.HOLD -> "Same weight, because some reps were missed."
    Progression.Reason.LOWERED -> "Back to ${a.from.field()} $u, because the weight went down partway."
    Progression.Reason.DELOAD -> "Down about 10%, because reps were missed ${a.misses} times in a row at ${a.from.field()} $u. Build up again from here."
    Progression.Reason.EASED -> "About 20% less than ${a.from.field()} $u, because of your injury."
    Progression.Reason.HURT -> "Same weight, because a set hurt last time."
    Progression.Reason.STEADY -> "Same weight until your injury has healed."
    Progression.Reason.RETURN -> "About 20% less than ${a.from.field()} $u for your first workout back. It goes up in smaller steps from here."
    Progression.Reason.FIRST -> "A careful guess from your body weight and level. Change it if it feels wrong."
    Progression.Reason.ESTIMATE -> "An estimate from ${a.from.field()} $u × ${a.fromReps}. Change it if it feels wrong."
} }
fun adviceTarget(t: Progression.Target) = if (t.min == t.max) "${t.min} reps" else "${t.min}–${t.max} reps"

@Composable
private fun WeightAdvice(e: SessionExerciseDetail, lift: Lift, advice: Map<Progression.Target, Progression.Advice>, warmUp: (List<Pair<Double, Int>>, WeightUnit) -> Unit) = Column(Modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp)) {
    val targets = Progression.targets(e.sets)
    advice.values.forEach { a -> Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text((if (targets.size > 1) adviceTarget(a.target) + ": " else "Today: ") + adviceWeight(a), style = MaterialTheme.typography.titleMedium)
        Text(adviceReason(a), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    } }
    if (targets.isNotEmpty() && advice.isEmpty() && e.sets.none { it.weight != null }) Text("Enter a weight for the first set. Next time, Forge suggests one from it.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    // Warm-ups lead up to the first working weight, and only make sense before it.
    val first = targets.entries.firstOrNull { it.key.max <= 12 }
    val set = first?.value?.first(); val weight = set?.weight ?: first?.let { advice[it.key] }?.weights?.firstOrNull()
    if (lift.exercise?.equipment.equals("barbell", true) && set != null && weight != null && e.sets.none { it.completedAt != null || it.type == SetType.WARMUP }) {
        val list = Progression.warmUps(weight, set.unit)
        if (list.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Warm up: " + list.joinToString(", ") { (w, r) -> "${w.field()} × $r" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton({ warmUp(list, set.unit) }, Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Add warm-up sets" }) { Text("Add") }
        }
    }
}

/** What an exercise is, how to do it, and how fast its weight goes up. */
@Composable
fun ExerciseSheet(app: ForgeApp, id: String, changed: () -> Unit = {}, edit: ((String) -> Unit)? = null, dismiss: () -> Unit) {
    val all by app.library.exercises.collectAsState(emptyList()); val e = all.firstOrNull { it.id == id } ?: return
    val also by produceState(emptyList<String>(), id) { value = app.library.secondaryMuscles(id) }
    val unit = LocalSettings.current.unit; val scope = rememberMainScope()
    Sheet(dismiss) { Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
        Text(e.name, style = MaterialTheme.typography.headlineSmall)
        Text(listOf(e.primaryMuscle + if (also.isEmpty()) "" else ", also " + also.joinToString(", ").lowercase(), e.equipment).filter { it.isNotBlank() }.joinToString(" · "), color = Forge.colors.textMuted)
        Text(e.instructions.ifBlank { "No how-to text yet. You can write your own under Exercises." }, style = MaterialTheme.typography.bodyLarge)
        if (e.notes.isNotBlank()) Text(e.notes, color = Forge.colors.textMuted)
        if (e.tracking == Tracking.WEIGHT_REPS) {
            val now = Progression.step(e, unit)
            Text("When every rep is done, add", style = MaterialTheme.typography.titleSmall)
            Choices((if (unit == WeightUnit.LB) listOf(2.5, 5.0, 10.0) else listOf(1.0, 2.5, 5.0)).plus(now).distinct().sorted(), { it == now }, { "${it.field()} ${unit.name.lowercase()}" }, { scope.launch { app.library.setStep(id, it, unit); changed() } })
        }
        if (edit != null) QuietButton("Edit exercise", { dismiss(); edit(id) }, Modifier.fillMaxWidth(), ForgeIcons.Edit)
    } }
}

/** [nth] counts sets of the same type, so the first working set is set 1 even after warm-ups. */
@Composable
fun SetRow(e: SessionExercise, s: LoggedSet, i: Int, hint: LoggedSet?, a: SetActions, nth: Int = i) {
    val done = s.completedAt != null; val t = e.tracking
    val spoken = when (s.type) { SetType.WORKING -> "set"; SetType.WARMUP -> "warm-up"; SetType.DROP -> "drop set" } + " ${nth + 1}"
    val grey = filled(e, s.copy(weight = null, reps = null, durationSec = null, distanceM = null), hint); val big = LocalSettings.current.oneHanded
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val label = if (s.hurt) "!" else when (s.type) { SetType.WORKING -> "${nth + 1}"; SetType.WARMUP -> "W"; SetType.DROP -> "D" }
        Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.small).clickable(onClickLabel = if (s.hurt) "Set details, marked as hurting" else "Set details") { a.details(s) }, Alignment.Center) { Text(label, style = MaterialTheme.typography.titleMedium, color = if (s.hurt) Forge.colors.error else if (s.type == SetType.WORKING) Forge.colors.textMuted else Forge.colors.amber) }
        if (t == Tracking.WEIGHT_REPS || t == Tracking.WEIGHT_DURATION) NumberCell(s.weight, grey.weight, s.unit.name.lowercase(), "Weight, $spoken", Modifier.weight(1f)) { v -> a.save(s.id) { it.copy(weight = v) } }
        if (t == Tracking.WEIGHT_REPS || t == Tracking.REPS) NumberCell(s.reps?.toDouble(), grey.reps?.toDouble(), "reps", "Reps, $spoken", Modifier.weight(1f)) { v -> a.save(s.id) { it.copy(reps = v?.toInt()) } }
        if (t == Tracking.DISTANCE) NumberCell(s.distanceM, grey.distanceM, "m", "Distance, $spoken", Modifier.weight(1f)) { v -> a.save(s.id) { it.copy(distanceM = v) } }
        if (t == Tracking.DURATION || t == Tracking.WEIGHT_DURATION || t == Tracking.DISTANCE) NumberCell(s.durationSec?.toDouble(), grey.durationSec?.toDouble(), "sec", "Seconds, $spoken", Modifier.weight(1f)) { v -> a.save(s.id) { it.copy(durationSec = v?.toInt()) } }
        // One tap records the set, filling anything left empty with the value shown in grey.
        Box(Modifier.size(if (big) 76.dp else 56.dp).clip(MaterialTheme.shapes.medium).testTag("set-${e.name}-${i + 1}").clickable(role = Role.Checkbox) {
            if (done) a.undo(s.id) else a.complete(s) { now -> now.copy(weight = now.weight ?: grey.weight, reps = now.reps ?: grey.reps, durationSec = now.durationSec ?: grey.durationSec.takeIf { t != Tracking.DISTANCE }, distanceM = now.distanceM ?: grey.distanceM) }
        }.semantics { contentDescription = "${spoken.replaceFirstChar(Char::uppercase)} of ${e.name}"; toggleableState = ToggleableState(done) }, Alignment.Center) { StateBox(if (done) ItemState.DONE else ItemState.OPEN, size = if (big) 48.dp else 34.dp) }
    }
}

/** Saves on every change. Shows the suggested value in grey until something is typed. */
@Composable
private fun NumberCell(value: Double?, hint: Double?, unit: String, label: String, modifier: Modifier, onChange: (Double?) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(value?.field().orEmpty())) }; var focused by remember { mutableStateOf(false) }
    // Accept outside changes, such as one-tap completion, but never while typing.
    LaunchedEffect(value, focused) { if (!focused && text.text.number() != value) text = TextFieldValue(value?.field().orEmpty()) }
    val style = MaterialTheme.typography.titleLarge.copy(color = Forge.colors.text, textAlign = TextAlign.Center)
    BasicTextField(text, { n -> if (n.text.length <= 7 && n.text.all { it.isDigit() || it == '.' || it == ',' }) { val changed = n.text != text.text; text = n; if (changed) onChange(n.text.number()) } },
        modifier.semantics { contentDescription = label }.onFocusChanged { f -> if (f.isFocused && !focused) text = text.copy(selection = TextRange(0, text.text.length)); focused = f.isFocused },
        textStyle = style, singleLine = true, cursorBrush = SolidColor(Forge.colors.accent), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)) { inner ->
        Row(Modifier.heightIn(min = if (LocalSettings.current.oneHanded) 72.dp else 56.dp).clip(MaterialTheme.shapes.small).background(Forge.colors.surfaceHigh).then(if (focused) Modifier.border(2.dp, Forge.colors.accent, MaterialTheme.shapes.small) else Modifier).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), Alignment.Center) { if (text.text.isEmpty()) Text(hint?.field() ?: "–", style = style, color = Forge.colors.textMuted); inner() }
            Text(unit, style = MaterialTheme.typography.labelSmall, color = Forge.colors.textMuted)
        }
    }
}

@Composable
fun SetSheet(e: SessionExercise, s: LoggedSet, dismiss: () -> Unit, save: ((LoggedSet) -> LoggedSet) -> Unit, remove: () -> Unit, hurt: () -> Unit) = Sheet(dismiss) {
    Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
        Text("Set ${s.position + 1}, ${e.name}", style = MaterialTheme.typography.headlineSmall)
        Choices(SetType.entries, { it == s.type }, { when (it) { SetType.WARMUP -> "Warm-up"; SetType.WORKING -> "Working"; SetType.DROP -> "Drop set" } }, { v -> save { it.copy(type = v) } })
        Text("Unit", style = MaterialTheme.typography.titleSmall); Choices(WeightUnit.entries, { it == s.unit }, { it.name.lowercase() }, { v -> save { it.copy(unit = v) } })
        Text("Effort (RPE, 10 is the hardest)", style = MaterialTheme.typography.titleSmall); Choices((12..20).map { it / 2.0 }, { it == s.rpe }, { it.trim() }, { v -> save { it.copy(rpe = if (it.rpe == v) null else v) } })
        Text("Reps left in the tank", style = MaterialTheme.typography.titleSmall); Choices((0..5).toList(), { it == s.rir }, { "$it" }, { v -> save { it.copy(rir = if (it.rir == v) null else v) } })
        QuietButton(if (s.hurt) "It did not hurt" else "That hurt", { if (s.hurt) save { it.copy(hurt = false) } else hurt() }, Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { QuietButton("Remove set", remove, Modifier.weight(1f).heightIn(min = 52.dp), ForgeIcons.Trash, danger = true); ForgeButton("Done", dismiss, Modifier.weight(1f)) }
    }
}

@Composable
private fun ExerciseMenu(d: SessionDetail, e: SessionExerciseDetail, dismiss: () -> Unit, run: (suspend () -> Unit) -> Unit, w: WorkoutRepository, stop: () -> Unit, swap: () -> Unit) = Sheet(dismiss) {
    var notes by remember { mutableStateOf(e.row.notes) }; val ids = d.exercises.map { it.row.id }; val i = ids.indexOf(e.row.id); var removing by remember { mutableStateOf(false) }
    fun move(to: Int) { run { w.reorder(d.session.id, ids.toMutableList().apply { add(to, removeAt(i)) }) }; dismiss() }
    Text(e.row.name, Modifier.padding(Edge, 4.dp), style = MaterialTheme.typography.headlineSmall)
    Field(notes, { notes = it; run { w.updateExercise(e.row.copy(notes = notes)) } }, "Exercise notes", Modifier.padding(horizontal = Edge), lines = 2)
    ListRow("Swap for another exercise", onClick = swap, leading = { Icon(ForgeIcons.Swap, null) })
    ListRow(if (e.row.skipped) "Do this exercise after all" else "Skip this exercise", onClick = { stop(); run { w.skip(e.row.id, !e.row.skipped) }; dismiss() }, leading = { Icon(ForgeIcons.Right, null) })
    if (i > 0) ListRow("Move up", onClick = { move(i - 1) }, leading = { Icon(ForgeIcons.Up, null) }); if (i < ids.lastIndex) ListRow("Move down", onClick = { move(i + 1) }, leading = { Icon(ForgeIcons.Down, null) })
    ListRow("Remove from this workout", onClick = { if (e.sets.any { it.completedAt != null }) removing = true else { stop(); run { w.removeExercise(e.row.id) }; dismiss() } }, leading = { Icon(ForgeIcons.Trash, null, tint = Forge.colors.error) })
    if (removing) Confirm("Remove ${e.row.name}?", "Its recorded sets will be deleted.", "Remove", { stop(); run { w.removeExercise(e.row.id) }; dismiss() }, { removing = false })
}

@Composable
private fun FinishSheet(app: ForgeApp, d: SessionDetail, now: Long, dismiss: () -> Unit, finished: (String) -> Unit) {
    val settings = LocalSettings.current; val date = java.time.LocalDate.parse(d.session.date)
    val linked by produceState<List<DayItem>>(emptyList()) { value = Days.completedBy(d.session, app.activities.observeDay(date).first().items) }
    val off = remember { mutableStateListOf<String>() }; var notes by rememberSaveable { mutableStateOf(d.session.notes) }; var busy by remember { mutableStateOf(false) }
    Sheet(dismiss) { Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(12.dp)) {
        Text("Finish ${d.session.name}?", style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.fillMaxWidth()) { Figure(minutes(d.session.elapsedMs(now)), "Time", Modifier.weight(1f)); Figure("${d.doneSets}", "Sets", Modifier.weight(.7f)); Figure(d.volume(settings.unit).let { if (it == 0.0) "–" else Math.round(it).toDouble().trim() }, "Volume, ${settings.unit.name.lowercase()}", Modifier.weight(1f)) }
        if (d.doneSets < d.totalSets) Text("${d.totalSets - d.doneSets} sets are not checked off. They will not be saved.", color = Forge.colors.amber)
        Field(notes, { notes = it }, "Workout notes", lines = 2)
        linked.forEach { l -> SwitchRow("Mark ${l.activity.name} done", "On today's checklist", l.activity.id !in off) { on -> if (on) off.remove(l.activity.id) else off.add(l.activity.id) } }
        ForgeButton("Finish workout", { busy = true; val ids = linked.map { it.activity.id } - off.toSet(); app.countdown.stop(); app.launchWrite {
            val inRun = app.dailies.step.first() != null
            app.workouts.session(d.session.id)?.let { app.workouts.updateSession(it.copy(notes = notes)) }; app.workouts.finish(d.session.id); ids.forEach { app.activities.completeFromWorkout(it, date, d.session.id) }
            // In a run of dailies, the next one starts by itself.
            if (inRun && app.dailies.next() != null) return@launchWrite
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { finished(d.session.id) } } }, Modifier.fillMaxWidth(), enabled = !busy && d.doneSets > 0)
        if (d.doneSets == 0) Text("Check off at least one set first, or discard the workout from its options.", color = Forge.colors.textMuted)
    } }
}

@Composable fun Figure(value: String, label: String, modifier: Modifier = Modifier) = Column(modifier.semantics(mergeDescendants = true) {}) { Text(value, style = MaterialTheme.typography.headlineSmall); Text(label, style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted) }
