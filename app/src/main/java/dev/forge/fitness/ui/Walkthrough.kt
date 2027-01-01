package dev.forge.fitness.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.R
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.*
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import java.time.LocalDate

private enum class Step(val title: String, val setup: Boolean = false) {
    LEVEL("Pick your level", true), WEIGHT("Add your weight, if you want", true),
    CHECK("Tap the box when you finish"), SET("Log a set with one tap"), OFF("On a bad day"), PLACES("Where things are")
}

/**
 * Explains the app one idea at a time. Every page can be skipped, and the practice rows save nothing.
 * [setup] adds the welcome page and the two questions for a new install. [done] gets true to open the library import next.
 */
@Composable
fun Walkthrough(app: ForgeApp, setup: Boolean, done: (Boolean) -> Unit) {
    val steps = Step.entries.filter { setup || !it.setup }
    // -1 is the welcome page.
    var at by rememberSaveable { mutableIntStateOf(if (setup) -1 else 0) }
    BackHandler(at > (if (setup) -1 else 0)) { at-- }
    if (at < 0) return Welcome({ at = 0 }) { done(false) }
    val step = steps[at]; val last = at == steps.lastIndex
    Scaffold(containerColor = Forge.colors.background, contentWindowInsets = WindowInsets.safeDrawing, topBar = {
        Column(Modifier.statusBarsPadding().padding(start = Edge, end = 8.dp, top = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Step ${at + 1} of ${steps.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Forge.colors.textMuted)
                TextButton({ done(false) }, Modifier.heightIn(min = 48.dp)) { Text(if (setup) "Skip" else "Close", color = Forge.colors.text) }
            }
            SegmentBar(at + 1, steps.size, Modifier.padding(end = 12.dp), height = 6.dp)
        }
    }, bottomBar = {
        Column(Modifier.navigationBarsPadding().imePadding().padding(Edge, 12.dp), Arrangement.spacedBy(8.dp)) {
            ForgeButton(when { !last -> "Next"; setup -> "Add my first dailies"; else -> "Done" }, { if (last) done(false) else at++ }, Modifier.fillMaxWidth())
            if (last && setup) QuietButton("I have a workout file to import", { done(true) }, Modifier.fillMaxWidth())
        }
    }) { p ->
        key(step) { Column(Modifier.fillMaxSize().padding(p).consumeWindowInsets(p).verticalScroll(rememberScrollState()).padding(Edge, 24.dp).semantics { paneTitle = step.title }, Arrangement.spacedBy(16.dp)) {
            Text(step.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            when (step) { Step.LEVEL -> LevelStep(app); Step.WEIGHT -> WeightStep(app); Step.CHECK -> CheckStep(); Step.SET -> SetStep(); Step.OFF -> OffStep(); Step.PLACES -> PlacesStep() }
        } }
    }
}

@Composable
private fun Welcome(next: () -> Unit, skip: () -> Unit) = Surface(color = Forge.colors.background, contentColor = Forge.colors.text) { Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Edge, 24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
    Spacer(Modifier.height(24.dp))
    Image(painterResource(R.drawable.logo), "Forge Fitness", Modifier.size(260.dp))
    Text("Small workouts every day, plus your main training", Modifier.padding(top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Text("Six short steps show you how Forge works. You can skip them and come back later from Settings.", color = Forge.colors.textMuted, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    ForgeButton("Show me how", next, Modifier.fillMaxWidth())
    QuietButton("Skip", skip, Modifier.fillMaxWidth())
} }

@Composable private fun Say(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = Forge.colors.textMuted)
@Composable private fun Practice(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Forge.colors.surface).padding(12.dp), Arrangement.spacedBy(8.dp)) {
    Text("Try it. Nothing is saved.", style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted); content()
}

@Composable
private fun LevelStep(app: ForgeApp) {
    val level = LocalSettings.current.level
    Say("This sets how hard your daily workouts are.")
    Level.entries.forEach { l -> val on = l == level
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (on) Forge.colors.surfaceHigh else Forge.colors.surface).selectable(l, on) { app.launchWrite { app.settings.update { it.copy(level = l) } } }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Levels.name(l), style = MaterialTheme.typography.titleMedium)
                Text(when (l) { Level.BEGINNER -> "20 seconds on, 40 off"; Level.INTERMEDIATE -> "30 seconds on, 30 off"; Level.ADVANCED -> "40 seconds on, 20 off" }, color = Forge.colors.textMuted)
            }
            if (on) Icon(ForgeIcons.Check, null, tint = Forge.colors.accent)
        }
    }
    Say("Not sure? Start with Beginner. You can change it any time.")
}
private fun Modifier.selectable(l: Level, on: Boolean, pick: () -> Unit) = clickable(role = Role.RadioButton, onClick = pick).semantics { selected = on; contentDescription = Levels.name(l) }

@Composable
private fun WeightStep(app: ForgeApp) {
    val s = LocalSettings.current; var text by rememberSaveable { mutableStateOf("") }; val w = text.number()?.takeIf { it > 0 }
    Say("Forge uses it to suggest a first weight for lifts such as bench press and squat.")
    Choices(WeightUnit.entries, { it == s.unit }, { if (it == WeightUnit.LB) "Pounds" else "Kilograms" }, { u -> app.launchWrite { app.settings.update { it.copy(unit = u) } } })
    Field(text, { text = it }, "Body weight (optional)", number = true, suffix = s.unit.name.lowercase())
    // Saved on leaving the page, so a half-typed number is never kept.
    val save by rememberUpdatedState { if (w != null) app.launchWrite { app.metrics.setWeight(w, s.unit, LocalDate.now()) } }
    DisposableEffect(Unit) { onDispose { save() } }
    Say("Hurt right now? Add the injury later under Settings, then About you. Forge will skip the exercises that work it.")
}

@Composable
private fun CheckStep() {
    var on by rememberSaveable { mutableStateOf(false) }
    Say("Today is your checklist. Tap a box to mark it done. Tap it again to undo.")
    Practice {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Checkbox) { on = !on }.semantics { contentDescription = "Practice: Push-ups"; toggleableState = ToggleableState(on) }, verticalAlignment = Alignment.CenterVertically) {
            StateBox(if (on) ItemState.DONE else ItemState.OPEN); Spacer(Modifier.width(14.dp)); Text("Push-ups, 10 min", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        }
        if (on) Text("Done. That is all it takes.", style = MaterialTheme.typography.titleSmall)
    }
    Say("Tap the name instead of the box to see what to do and start its workout.")
    Say("Finish everything on a day and your streak goes up by one.")
}

@Composable
private fun SetStep() {
    var on by rememberSaveable { mutableStateOf(false) }
    Say("The grey numbers are the weight and reps to aim for. Tap the box to save them. If you did something else, type it first.")
    Practice {
        Text("Bench press, set 1", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Checkbox) { on = !on }.semantics(mergeDescendants = true) { toggleableState = ToggleableState(on) }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            listOf("95 lb", "8 reps").forEach { Box(Modifier.weight(1f).heightIn(min = 56.dp).clip(MaterialTheme.shapes.small).background(Forge.colors.surfaceHigh), Alignment.Center) { Text(it, style = MaterialTheme.typography.titleLarge, color = if (on) Forge.colors.text else Forge.colors.textMuted) } }
            Box(Modifier.size(56.dp), Alignment.Center) { StateBox(if (on) ItemState.DONE else ItemState.OPEN, size = 34.dp) }
        }
        if (on) Text("Saved. In a workout, your rest timer starts now.", style = MaterialTheme.typography.titleSmall)
    }
    Say("Do every rep and next time the weight goes up. Miss some and it stays the same.")
}

@Composable
private fun Point(icon: ImageVector, title: String, text: String) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
    Icon(icon, null, Modifier.padding(top = 2.dp).size(22.dp), tint = Forge.colors.text); Spacer(Modifier.width(14.dp))
    Column { Text(title, style = MaterialTheme.typography.titleMedium); Text(text, style = MaterialTheme.typography.bodyLarge, color = Forge.colors.textMuted) }
}

@Composable
private fun OffStep() {
    Point(ForgeIcons.Down, "Low energy", "Tap \"Not feeling it today\" for an easier workout. It still counts.")
    Point(ForgeIcons.Freeze, "Missed a day", "Seven full days in a row earn a streak freeze. Forge uses it for you.")
    Point(ForgeIcons.Pause, "Injured", "Add it under About you. Your streak waits until you mark it healed.")
}

@Composable
private fun PlacesStep() {
    Point(ForgeIcons.Today, "Today", "Your checklist and today's workout.")
    Point(ForgeIcons.Train, "Train", "Every workout, and programs that plan your week.")
    Point(ForgeIcons.History, "History", "What you did. Tap a workout to fix a mistake.")
    Point(ForgeIcons.Progress, "Progress", "Streaks, charts and personal records.")
    Say("There is also a home screen widget. Add it from Settings and check things off without opening Forge.")
}
