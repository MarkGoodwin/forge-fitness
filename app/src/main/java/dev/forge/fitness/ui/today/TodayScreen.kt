package dev.forge.fitness.ui.today

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.*
import dev.forge.fitness.ui.LocalSettings
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.quotes.QuoteCard
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.ui.train.WorkoutChoices
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class TodayActions(
    val pick: (LocalDate) -> Unit = {}, val toggle: (String) -> Unit = {}, val add: (String, Double) -> Unit = { _, _ -> }, val setAmount: (String, Double) -> Unit = { _, _ -> },
    val skip: (String, Boolean) -> Unit = { _, _ -> }, val edit: (String?) -> Unit = {}, val manage: () -> Unit = {}, val start: (String?, Boolean) -> Unit = { _, _ -> }, val resume: () -> Unit = {},
    val setWorkout: (String) -> Unit = {}, val setRest: () -> Unit = {}, val usePlan: () -> Unit = {}, val moveToNextDay: (String) -> Unit = {},
    val openSession: (String) -> Unit = {}, val settings: () -> Unit = {}, val addSuggested: (List<Suggestion>) -> Unit = {}, val startSeason: (String) -> Unit = {}, val levelNotes: suspend (String) -> List<String> = { emptyList() }, val you: () -> Unit = {}, val injuryNote: suspend (String) -> String? = { null },
    val startShort: (String, Int) -> Unit = { _, _ -> }, val lengths: suspend (String) -> dev.forge.fitness.data.repo.Lengths? = { null }, val startAll: (List<String>) -> Unit = {}, val restartProgram: (String) -> Unit = {},
    val setMinimum: (String?) -> Unit = {}, val timeOff: (PauseKind, LocalDate) -> Unit = { _, _ -> }, val back: () -> Unit = {},
    val levelUp: (Level) -> Unit = {}, val levelLater: () -> Unit = {}, val backup: () -> Unit = {}, val backupLater: () -> Unit = {},
    val season: (String, String) -> Unit = { _, _ -> }, val startRecovery: (String) -> Unit = {}, val skipTest: (SeasonSummary) -> Unit = {},
    val favoriteQuote: (String, Boolean) -> Unit = { _, _ -> }, val moreQuotes: (LocalDate, Int) -> Unit = { _, _ -> }, val quotes: () -> Unit = {},
)

private val dayMonth = DateTimeFormatter.ofPattern("MMMM d")

@Composable
fun TodayScreen(s: TodayState, a: TodayActions, padding: PaddingValues) {
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }; var resting by rememberSaveable { mutableStateOf(false) }
    val (scheduled, other) = s.day.items.partition { it.scheduled }

    LazyColumn(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).testTag("today"), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp)) {
        item { Header(s, a) }
        item { WeekStrip(s, a.pick) }
        if (s.day.items.isNotEmpty()) item { Score(s, a) { resting = true } }
        if (s.date == s.today) s.quotes?.let { q -> item(key = "quote") { QuoteCard(q, a.favoriteQuote, a.moreQuotes, a.quotes) } }
        s.milestone?.let { n -> item { Milestone(n) } }
        item { WorkoutRow(s, a) { choosing = true } }
        if (s.date == s.today) items(s.recovery, { "recovery-" + it.injury.id }) { RecoveryRow(it, s, a) }
        if (s.day.items.isEmpty() && s.date == s.today) item { Suggestions(a) }
        else {
            item { SectionTitle("Activities") { IconAction(ForgeIcons.Edit, "Manage activities", a.manage); IconAction(ForgeIcons.Add, "Add activity", { a.edit(null) }) } }
            if (s.date == s.today && s.open == null && s.dailies.size > 1) item { QuietButton(if (s.dailies.size == 2) "Start both dailies" else "Start all ${s.dailies.size} dailies", { a.startAll(s.dailies) }, Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 4.dp), ForgeIcons.Play) }
            if (scheduled.isEmpty()) item { Text("Nothing scheduled.", Modifier.padding(Edge, 8.dp), color = Forge.colors.textMuted) }
            items(scheduled, { it.activity.id }) { ActivityRow(it, a, s.date > s.today) { detail = it.activity.id } }
            if (other.isNotEmpty()) {
                item { Text("Not scheduled", Modifier.padding(start = Edge, top = 20.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted) }
                items(other, { it.activity.id }) { ActivityRow(it, a, s.date > s.today) { detail = it.activity.id } }
            }
            if (s.date == s.today) item { Prompt(s, a) }
        }
    }
    s.day.items.firstOrNull { it.activity.id == detail }?.let { DetailSheet(it, s, a) { detail = null } }
    if (choosing) WorkoutSheet(s, a) { choosing = false }
    if (resting) OffSheet(s, a) { resting = false }
}

@Composable
private fun Header(s: TodayState, a: TodayActions) = Row(Modifier.fillMaxWidth().padding(start = Edge, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    LogoMark(); Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
        val name = when (s.date) { s.today -> "Today"; s.today.minusDays(1) -> "Yesterday"; s.today.plusDays(1) -> "Tomorrow"; else -> s.date.format(DateTimeFormatter.ofPattern("EEEE")) }
        Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text(s.date.format(if (s.date == s.today) DateTimeFormatter.ofPattern("EEEE, MMMM d") else dayMonth), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    }
    if (s.date != s.today) TextButton({ a.pick(s.today) }) { Text("Today") }
    IconAction(ForgeIcons.Settings, "Settings", a.settings)
}

@Composable
private fun WeekStrip(s: TodayState, pick: (LocalDate) -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val shown by rememberUpdatedState(s.date); val go by rememberUpdatedState(pick)
    IconAction(ForgeIcons.Left, "Previous week", { pick(s.date.minusDays(7)) }, tint = Forge.colors.textMuted)
    AnimatedContent(s.week, Modifier.weight(1f).testTag("week").pointerInput(Unit) {
        var moved = 0f
        detectHorizontalDragGestures({ moved = 0f }, { if (moved > 48.dp.toPx()) go(shown.minusDays(7)) else if (moved < -48.dp.toPx()) go(shown.plusDays(7)) }) { _, by -> moved += by }
    }, {
        val way = if (targetState.first().date > initialState.first().date) 1 else -1
        (slideInHorizontally(tween(200)) { it * way } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(tween(200)) { -it * way } + fadeOut(tween(120)))
    }, contentKey = { it.first().date }, label = "week") { week -> Row { week.forEach { d ->
        val selected = d.date == s.date
        val future = d.date > s.today
        val say = d.date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")) + when { future -> ""; d.fraction == null -> ", nothing scheduled"; else -> ", ${d.done} of ${d.total} done" } + if (d.date in s.streak.frozen) ", covered by a streak freeze" else if (d.date in s.streak.held) ", streak on hold" else if (d.date in s.streak.kept) ", streak kept by a minimum day" else ""
        Column(
            Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(if (selected) Forge.colors.surfaceHigh else Color.Transparent)
                .clickable { pick(d.date) }.clearAndSetSemantics { contentDescription = say; this.selected = selected; role = Role.Tab }.padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(d.date.format(DateTimeFormatter.ofPattern("EEEEE")), style = MaterialTheme.typography.labelSmall, color = Forge.colors.textMuted)
            Text("${d.date.dayOfMonth}", style = MaterialTheme.typography.titleSmall, fontWeight = if (d.date == s.today) FontWeight.Bold else FontWeight.Medium,
                color = if (d.date == s.today) Forge.colors.accent else Forge.colors.text)
            // Fill height is the share done. Days with nothing scheduled have no track at all.
            Box(Modifier.size(20.dp, 24.dp)) {
                if (!future && d.fraction != null) Box(Modifier.fillMaxSize().clip(MaterialTheme.shapes.extraSmall).background(Forge.colors.line), Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(d.fraction).background(Forge.colors.accent))
                    val mark = when (d.date) { in s.streak.held -> ForgeIcons.Pause; in s.streak.frozen -> ForgeIcons.Freeze; in s.streak.kept -> ForgeIcons.Check; else -> null }
                    if (mark != null) Icon(mark, null, Modifier.align(Alignment.Center).size(18.dp), tint = if (d.fraction >= .5f) Forge.colors.onAccent else Forge.colors.text)
                }
            }
        }
    } } }
    IconAction(ForgeIcons.Right, "Next week", { pick(s.date.plusDays(7)) }, tint = Forge.colors.textMuted)
}

fun freezeText(s: Streak): String {
    val have = when (s.freezes) { 0 -> "No streak freeze yet"; 1 -> "1 streak freeze"; else -> "${s.freezes} streak freezes" }
    return have + (s.toNext?.let { ". Next one after $it more full ${if (it == 1) "day" else "days"}." } ?: ", the most you can hold.")
}

@Composable
private fun Score(s: TodayState, a: TodayActions, off: () -> Unit) = Column(Modifier.padding(Edge, 12.dp)) {
    val percent = s.day.fraction?.let { (it * 100).toInt() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        if (percent == null) Text("Rest", Modifier.weight(1f), style = MaterialTheme.typography.displayLarge)
        else Row(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text("${s.day.done}", Modifier.alignByBaseline(), style = MaterialTheme.typography.displayLarge)
            Text(" of ${s.day.total} done", Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge, color = Forge.colors.textMuted)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (percent != null) Text("$percent%", style = MaterialTheme.typography.titleLarge)
            Text("${s.streak.days} day streak", style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted)
        }
    }
    if (percent != null) { Spacer(Modifier.height(12.dp)); SegmentBar(s.day.done, s.day.total) }
    val pause = s.holds.off; val minimum = s.minimum
    if (s.date == s.today && pause != null) Row(Modifier.fillMaxWidth().clickable(onClickLabel = "End the time off", onClick = off).heightIn(min = 48.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(ForgeIcons.Pause, null, Modifier.size(16.dp), tint = Forge.colors.text); Spacer(Modifier.width(6.dp))
        Text("${if (pause.kind == PauseKind.VACATION) "On vacation" else "Sick"} since ${LocalDate.parse(pause.started).format(dayMonth)}. Your streak is on hold. Tap when you are back.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    } else if (s.date == s.today && s.injury != null) Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Update the injury", onClick = a.you).heightIn(min = 48.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(ForgeIcons.Pause, null, Modifier.size(16.dp), tint = Forge.colors.text); Spacer(Modifier.width(6.dp))
        Text("Streak on hold for your ${s.injury} injury. Missed days do not break it. Tap when it has healed.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    } else if (s.date == s.today) Row(Modifier.padding(top = 10.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Icon(ForgeIcons.Freeze, null, Modifier.size(16.dp), tint = if (s.streak.freezes > 0) Forge.colors.text else Forge.colors.textMuted); Spacer(Modifier.width(6.dp))
        Text(freezeText(s.streak), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    }
    if (s.date == s.today && pause == null) TextButton(off, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) { Text(when {
        s.day.complete || s.day.scheduled.isEmpty() -> "Time off"
        minimum == null -> "Bad day or time off"
        minimum.state == ItemState.DONE -> "Minimum day: ${minimum.activity.name} is done, so your streak is safe"
        else -> "Minimum day: finish ${minimum.activity.name} to keep your streak"
    }, color = if (minimum == null || s.day.complete) Forge.colors.textMuted else Forge.colors.text) }
}

@Composable
private fun Milestone(n: Int) = Column(Modifier.padding(horizontal = Edge)) { Card {
    Text("$n day streak", style = MaterialTheme.typography.headlineSmall, color = Forge.colors.accent)
    Text(Days.MILESTONES.firstOrNull { it > n }?.let { "$n full days. ${it - n} more to the next milestone." } ?: "A year of full days.", color = Forge.colors.textMuted)
} }

/** One question at a time, below the checklist so it is never in the way. */
@Composable
private fun Prompt(s: TodayState, a: TodayActions) = Column(Modifier.padding(Edge, 20.dp)) {
    val level = s.nextLevel; val backup = s.backup; val t = s.test
    if (t != null) Card {
        Text(if (t.season.finished) "${t.activity.name}: ${t.season.length} days finished" else "Test yourself: ${t.activity.name}", style = MaterialTheme.typography.titleMedium)
        Text(if (t.season.finished) "You did ${t.done} of ${t.scheduled} days." + (if (t.start != null) " Test yourself again and compare it with the start." else " See how the season went.") else "The season just began. Record your best in one go now, and test again at the end to see the change.", color = Forge.colors.textMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { QuietButton("Not now", { a.skipTest(t) }, Modifier.weight(1f).heightIn(min = 52.dp)); ForgeButton(if (t.season.finished) "See the season" else "Record a test", { a.season(t.activity.id, t.season.start.toString()) }, Modifier.weight(1f)) }
    } else if (level != null) Card {
        Text("Ready for ${Levels.name(level).lowercase()} dailies?", style = MaterialTheme.typography.titleMedium)
        Text("On your last ${LevelUp.DAYS} days of dailies, you finished every set. The next level has longer sets and more reps.", color = Forge.colors.textMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { QuietButton("Not yet", a.levelLater, Modifier.weight(1f).heightIn(min = 52.dp)); ForgeButton("Move up", { a.levelUp(level) }, Modifier.weight(1f)) }
    } else if (backup != null) Card {
        Text("Save a backup", style = MaterialTheme.typography.titleMedium)
        Text((if (backup.isEmpty()) "You have not saved one yet." else "The last one is from ${LocalDate.parse(backup).format(dayMonth)}.") + " Your history is only on this phone.", color = Forge.colors.textMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { QuietButton("Later", a.backupLater, Modifier.weight(1f).heightIn(min = 52.dp)); ForgeButton("Back up", a.backup, Modifier.weight(1f)) }
    }
}
@Composable private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Forge.colors.surface).border(1.dp, Forge.colors.line, MaterialTheme.shapes.medium).padding(16.dp), Arrangement.spacedBy(8.dp), content = content)

/** A minimum day, or time off. Both keep the streak. */
@Composable
private fun OffSheet(s: TodayState, a: TodayActions, dismiss: () -> Unit) = Sheet(dismiss) {
    var asking by remember { mutableStateOf<String?>(null) }; var from by remember { mutableStateOf(s.today) }; var picking by remember { mutableStateOf(false) }
    val pause = s.holds.off; val chosen = s.minimum?.activity?.id
    Column(Modifier.padding(horizontal = Edge), Arrangement.spacedBy(10.dp)) {
        if (pause == null) {
            if (!s.day.complete && s.day.scheduled.isNotEmpty()) {
            Text("Minimum day", style = MaterialTheme.typography.headlineSmall)
            Text("Pick one small thing. Finish it today and you keep your streak, even if you miss the rest. The day does not add to the streak.", color = Forge.colors.textMuted)
            Choices(s.day.scheduled.map { it.activity }, { it.id == chosen }, { it.name }, { x -> when { x.id == chosen -> a.setMinimum(null); chosen == null && s.thirdMinimum -> asking = x.id; else -> { a.setMinimum(x.id); dismiss() } } })
            }
            Text("Time off", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.headlineSmall)
            Text("Your streak waits until you come back.", color = Forge.colors.textMuted)
            QuietButton(if (from == s.today) "Starting today" else "Since ${from.format(dayMonth)}", { picking = true }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { QuietButton("Vacation", { a.timeOff(PauseKind.VACATION, from); dismiss() }, Modifier.weight(1f)); QuietButton("Sick", { a.timeOff(PauseKind.SICK, from); dismiss() }, Modifier.weight(1f)) }
        } else {
            Text(if (pause.kind == PauseKind.VACATION) "On vacation" else "Sick", style = MaterialTheme.typography.headlineSmall)
            Text("Since ${LocalDate.parse(pause.started).format(dayMonth)}. Days you finish still count. Days you miss do not break your streak.", color = Forge.colors.textMuted)
            ForgeButton("I am back", { a.back(); dismiss() }, Modifier.fillMaxWidth())
            Text("Today counts as a normal day again.", style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
        }
    }
    if (picking) DatePick({ picking = false }, from) { from = minOf(it, s.today) }
    asking?.let { id -> AlertDialog({ asking = null }, { TextButton({ asking = null; dismiss() }) { Text("Push past it") } }, dismissButton = { TextButton({ asking = null; a.setMinimum(id); dismiss() }) { Text("I need it", color = Forge.colors.text) } },
        title = { Text("Do you really need this?") }, text = { Text("This is your third minimum day in a week. Should you push past it? If you are sick, take time off instead.") }) }
}

@Composable
private fun WorkoutRow(s: TodayState, a: TodayActions, choose: () -> Unit) = Column(Modifier.padding(top = 12.dp)) {
    HorizontalDivider(color = Forge.colors.line)
    val done = s.doneToday.firstOrNull()
    val isToday = s.date == s.today
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Change workout", onClick = choose).padding(start = Edge, end = 16.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            val (title, note) = when {
                isToday && s.open != null -> s.open.name to if (s.open.status == SessionStatus.PAUSED) "Paused" else "In progress"
                done != null -> done.name to "Finished"
                s.plan.template != null -> s.plan.template.name to if ((s.plan.plan as? PlannedWorkout.Workout)?.movedFrom != null) "Moved here" else "Workout"
                isToday && s.finished != null -> "Program finished" to "${s.finished.name} is complete. Start it again, or tap to choose something else."
                s.plan.plan == PlannedWorkout.Rest -> "Rest day" to (s.restBreaks?.let { "$it is still on your list and counts toward your streak." } ?: "Recovery counts. Your streak is safe.")
                else -> "No workout planned" to "Tap to choose one"
            }
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            Text(note, style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
        }
        when {
            isToday && s.open != null -> ForgeButton("Resume", a.resume, icon = ForgeIcons.Play)
            done != null -> QuietButton("View", { a.openSession(done.id) })
            isToday && s.plan.template != null -> ForgeButton("Start", { a.start(s.plan.template.id, false) }, icon = ForgeIcons.Play)
            isToday && s.finished != null && s.plan.template == null -> ForgeButton("Start again", { a.restartProgram(s.finished.id) })
            else -> Icon(ForgeIcons.Right, null, tint = Forge.colors.textMuted)
        }
    }
    val template = s.plan.template
    if (isToday && template != null && s.open == null && done == null) InjuryNote(template.id, a, Modifier.padding(horizontal = Edge))
    if (isToday && template != null && s.open == null && done == null) Row(Modifier.padding(start = 8.dp, bottom = 6.dp)) { EasyButton(s, { a.start(template.id, it) }); dev.forge.fitness.ui.train.ShortButton(template.id, a.lengths, { a.startShort(template.id, it) }) }
    HorizontalDivider(color = Forge.colors.line)
}

/** The current step of a recovery plan, next to the workout of the day. */
@Composable
private fun RecoveryRow(r: RecoveryNow, s: TodayState, a: TodayActions) = Column {
    val step = r.step
    ListRow(if (step == null) "${r.detail.plan.name} is finished" else "Recovery: ${step.template.name}", supporting = dev.forge.fitness.ui.settings.recoveryText(r), onClick = a.you,
        trailing = { if (step != null && s.open == null) QuietButton("Start", { a.startRecovery(step.template.id) }, Modifier.padding(end = 8.dp)) else Icon(ForgeIcons.Right, null, Modifier.padding(end = 8.dp), tint = Forge.colors.textMuted) })
    HorizontalDivider(color = Forge.colors.line)
}

@Composable
private fun InjuryNote(templateId: String, a: TodayActions, modifier: Modifier = Modifier) {
    val note by produceState<String?>(null, templateId) { value = a.injuryNote(templateId) }
    note?.let { Text(it, modifier, style = MaterialTheme.typography.bodyMedium, color = Forge.colors.amber) }
}

@Composable
private fun EasyButton(s: TodayState, start: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    var asking by remember { mutableStateOf(false) }
    TextButton({ asking = true }, modifier.heightIn(min = 48.dp)) { Text("Not feeling it today", color = Forge.colors.textMuted) }
    if (asking) EasyDialog(s.thirdEasy, { start(false) }, { start(true) }) { asking = false }
}

fun amountOnly(item: DayItem): String = ((if (item.target != null) "${item.value.trim()} of ${item.target.trim()}" else item.value.trim()) + " ${item.activity.unitLabel}").trim()

fun amountText(item: DayItem): String? {
    val amount = when { item.state == ItemState.SKIPPED -> "Skipped"; item.activity.tracking == ActivityTracking.BOOLEAN -> null; else -> amountOnly(item) }
    val season = item.season?.let { if (it.finished) "${it.length} days finished" else "Day ${it.day} of ${it.length}" }
    return listOfNotNull(season, amount).joinToString(" · ").ifEmpty { null }
}

@Composable
private fun ActivityRow(item: DayItem, a: TodayActions, future: Boolean, open: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val buzz = LocalSettings.current.haptics
    val act = item.activity
    val stateWord = when (item.state) { ItemState.DONE -> "Done"; ItemState.PARTIAL -> "Partly done"; ItemState.SKIPPED -> "Skipped"; ItemState.OPEN -> "Not done"; ItemState.UNSCHEDULED -> "Not scheduled" }
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.padding(start = 8.dp).size(52.dp).clip(MaterialTheme.shapes.medium).testTag("check-${act.name}")
                .clickable(enabled = !future, role = Role.Checkbox) { if (buzz && item.state != ItemState.DONE) haptic.performHapticFeedback(HapticFeedbackType.Confirm); a.toggle(act.id) }
                .semantics {
                    contentDescription = act.name; stateDescription = stateWord
                    toggleableState = when (item.state) { ItemState.DONE -> ToggleableState.On; ItemState.PARTIAL -> ToggleableState.Indeterminate; else -> ToggleableState.Off }
                }, Alignment.Center,
        ) { StateBox(item.state, fraction = ((item.value / (item.target ?: 1.0))).toFloat()) }
        Row(Modifier.weight(1f).clickable(onClickLabel = "Details", onClick = open).heightIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(act.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = if (item.state == ItemState.SKIPPED || item.state == ItemState.UNSCHEDULED) Forge.colors.textMuted else Forge.colors.text)
                amountText(item)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (item.state == ItemState.PARTIAL) Forge.colors.amber else Forge.colors.textMuted) }
            }
            Icon(ForgeIcons.activity[act.icon] ?: ForgeIcons.Check, null, Modifier.size(20.dp), tint = act.color?.let(::Color) ?: Forge.colors.textMuted)
        }
        if (act.tracking != ActivityTracking.BOOLEAN) IconAction(ForgeIcons.Add, "Add ${act.increment.trim()} ${act.unitLabel} to ${act.name}", {
            if (buzz) haptic.performHapticFeedback(HapticFeedbackType.Confirm); a.add(act.id, act.increment)
        }, Modifier.padding(end = 8.dp), enabled = !future) else Spacer(Modifier.width(12.dp))
    }
}

@Composable
private fun DetailSheet(item: DayItem, s: TodayState, a: TodayActions, dismiss: () -> Unit) = Sheet(dismiss) {
    Column(Modifier.padding(horizontal = Edge), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(item.activity.name, style = MaterialTheme.typography.headlineSmall)
        if (item.activity.description.isNotBlank()) Text(item.activity.description, color = Forge.colors.textMuted)
        item.season?.let { Text(if (it.finished) "This season ended on ${it.end.format(dayMonth)}." else "Day ${it.day} of ${it.length}. Ends ${it.end.format(dayMonth)}.", style = MaterialTheme.typography.titleSmall) }
        item.season?.let { x -> QuietButton("Season and tests", { dismiss(); a.season(item.activity.id, x.start.toString()) }, Modifier.fillMaxWidth()) }
        if (item.season?.finished == true && s.date == s.today) QuietButton("Start another ${item.season.length} days", { a.startSeason(item.activity.id); dismiss() }, Modifier.fillMaxWidth())
        val workout = item.activity.workouts.firstNotNullOfOrNull { id -> s.templates.find { it.id == id } }
        if (workout != null) InjuryNote(workout.id, a)
        if (workout != null && Levels.applies(workout)) {
            val level = LocalSettings.current.level
            val notes by produceState(emptyList<String>(), workout.id, level) { value = a.levelNotes(workout.id) }
            notes.forEach { Text(it, style = MaterialTheme.typography.titleSmall) }
            TextButton({ dismiss(); a.you() }, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) { Text("Level: ${Levels.name(level)}. Change") }
        }
        if (workout != null && s.date == s.today && item.state != ItemState.DONE) when {
            s.open == null -> {
                ForgeButton("Start workout", { dismiss(); a.start(workout.id, false) }, Modifier.fillMaxWidth(), icon = ForgeIcons.Play)
                Row { EasyButton(s, { dismiss(); a.start(workout.id, it) }); dev.forge.fitness.ui.train.ShortButton(workout.id, a.lengths, { dismiss(); a.startShort(workout.id, it) }) }
            }
            s.open.templateId in item.activity.workouts -> ForgeButton("Resume workout", { dismiss(); a.resume() }, Modifier.fillMaxWidth(), icon = ForgeIcons.Play)
            else -> Text("Finish ${s.open.name} before you start this workout.", color = Forge.colors.textMuted)
        }
        if (s.date > s.today) Text("You can check this off on the day.", color = Forge.colors.textMuted)
        else if (item.activity.tracking != ActivityTracking.BOOLEAN) {
            var text by remember(item.value) { mutableStateOf(if (item.value == 0.0) "" else item.value.field()) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconAction(ForgeIcons.Remove, "Less", { a.add(item.activity.id, -item.activity.increment) })
                Field(text, { text = it }, "Amount", Modifier.weight(1f), number = true, suffix = item.activity.unitLabel)
                IconAction(ForgeIcons.Add, "More", { a.add(item.activity.id, item.activity.increment) })
            }
            ForgeButton("Save amount", { a.setAmount(item.activity.id, text.number() ?: 0.0); dismiss() }, Modifier.fillMaxWidth(), enabled = text.isBlank() || text.number() != null)
        } else {
            val label = if (item.state == ItemState.DONE) "Mark not done" else "Mark done"; val toggle = { a.toggle(item.activity.id); dismiss() }
            // One main button per sheet: a daily's main action is its workout.
            if (workout != null) QuietButton(label, toggle, Modifier.fillMaxWidth()) else ForgeButton(label, toggle, Modifier.fillMaxWidth())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val skipped = item.state == ItemState.SKIPPED
            QuietButton(if (skipped) "Undo skip" else "Skip", { a.skip(item.activity.id, !skipped); dismiss() }, Modifier.weight(1f))
            QuietButton("Edit activity", { dismiss(); a.edit(item.activity.id) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun WorkoutSheet(s: TodayState, a: TodayActions, dismiss: () -> Unit) = Sheet(dismiss) {
    Text("Workout for ${s.date.format(DateTimeFormatter.ofPattern("EEEE"))}", Modifier.padding(Edge, 4.dp), style = MaterialTheme.typography.headlineSmall)
    fun pick(f: () -> Unit): () -> Unit = { f(); dismiss() }
    ListRow("Rest day", supporting = "Your daily activities stay on the list", onClick = pick(a.setRest))
    s.plan.template?.let { t -> if (s.date >= s.today) ListRow("Move ${t.name} to the next day", supporting = "Workouts after it move too, up to the next free day", onClick = pick { a.moveToNextDay(t.id) }) }
    ListRow("Follow the program", supporting = "Undo any change for this day", onClick = pick(a.usePlan))
    if (s.date == s.today && s.open == null) ListRow("Start an empty workout", supporting = "Add exercises as you go", onClick = pick { a.start(null, false) })
    if (s.templates.isNotEmpty()) Text("Or use a workout from your library", Modifier.padding(start = Edge, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted)
    WorkoutChoices(s.templates) { id -> a.setWorkout(id); dismiss() }
}

@Composable
private fun Suggestions(a: TodayActions) {
    val chosen = remember { mutableStateListOf<Int>() }
    Column(Modifier.padding(top = 24.dp)) {
        Text("What do you want to do every day?", Modifier.padding(horizontal = Edge), style = MaterialTheme.typography.titleLarge)
        Text("Pick a few to start. You can change everything later.", Modifier.padding(Edge, 4.dp), color = Forge.colors.textMuted)
        suggestions.forEachIndexed { i, s ->
            val on = i in chosen
            Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { if (on) chosen.remove(i) else chosen.add(i) }.semantics { toggleableState = ToggleableState(on) }
                .heightIn(min = 52.dp).padding(horizontal = Edge), verticalAlignment = Alignment.CenterVertically) {
                StateBox(if (on) ItemState.DONE else ItemState.OPEN, size = 24.dp); Spacer(Modifier.width(14.dp))
                Text(s.activity.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                s.target?.let { Text("${it.trim()} ${s.activity.unitLabel}", color = Forge.colors.textMuted, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        ForgeButton(if (chosen.isEmpty()) "Add activities" else "Add ${chosen.size}", { a.addSuggested(chosen.sorted().map { suggestions[it] }) }, Modifier.fillMaxWidth().padding(Edge, 16.dp), enabled = chosen.isNotEmpty())
        QuietButton("Create my own", { a.edit(null) }, Modifier.fillMaxWidth().padding(horizontal = Edge))
    }
}
