package dev.forge.fitness.widget

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.glance.*
import androidx.glance.action.*
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.*
import androidx.glance.color.ColorProvider
import androidx.glance.layout.*
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.*
import androidx.glance.unit.ColorProvider
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.MainActivity
import dev.forge.fitness.R
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.*
import dev.forge.fitness.ui.common.trim
import dev.forge.fitness.data.Accent
import dev.forge.fitness.ui.theme.ForgeColors
import dev.forge.fitness.ui.theme.forgeColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class WidgetState(val date: LocalDate, val items: List<DayItem>, val showWorkout: Boolean, val workout: String?, val workoutNote: String, val go: String?) {
    val done = items.count { it.state == ItemState.DONE }
}

/** Reads the same repositories as the app. Widgets keep no completion data of their own. */
@OptIn(ExperimentalCoroutinesApi::class)
fun widgetState(app: ForgeApp, appWidgetId: Int): Flow<WidgetState> = app.today.flatMapLatest { date ->
    val config = combine(app.db.misc().observeWidget(appWidgetId), app.db.misc().observeWidgetActivities(appWidgetId)) { c, rows -> c to rows }
    val done = app.db.sessions().observeCompleted().map { all -> all.filter { it.date == date.toString() } }
    combine(app.activities.observeDay(date), config, app.programs.observePlan(date, 1), app.workouts.open, done) { day, (c, rows), plan, open, sessions ->
        val scheduled = day.scheduled.associateBy { it.activity.id }
        val items = if (c?.customSelection == true) rows.mapNotNull { scheduled[it.activityId] } else day.scheduled.filter { it.activity.showOnWidget }
        val p = plan.single()
        val finished = Days.mainWorkouts(sessions, day.items, p.template?.id).firstOrNull()
        val (name, note, go) = when {
            open != null -> Triple(open.name, if (open.status == SessionStatus.PAUSED) "Paused" else "In progress", MainActivity.GO_WORKOUT)
            finished != null -> Triple(finished.name, "Finished", null)
            p.template != null -> Triple(p.template.name, "Today's workout", MainActivity.GO_START + p.template.id)
            p.plan == PlannedWorkout.Rest -> Triple("Rest day", "Recovery counts", null)
            else -> Triple(null, "", null)
        }
        WidgetState(date, items, c?.showWorkout ?: true, name, note, go)
    }
}

/** The app's colors as pairs, so the widget follows the phone's dark theme by itself. */
private class WidgetColors(accent: Accent) {
    private val day = forgeColors(accent, false); private val night = forgeColors(accent, true)
    private fun pair(f: (ForgeColors) -> Color): ColorProvider = ColorProvider(day = f(day), night = f(night))
    val background = pair { it.background }; val high = pair { it.surfaceHigh }; val text = pair { it.text }; val muted = pair { it.textMuted }
    val line = pair { it.line }; val accent = pair { it.accent }; val onAccent = pair { it.onAccent }; val amber = pair { it.amber }
}

private val LocalColors = staticCompositionLocalOf { WidgetColors(Accent.PURPLE) }
private val W: WidgetColors @Composable get() = LocalColors.current

abstract class ForgeWidget(private val expanded: Boolean) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as ForgeApp
        val flow = widgetState(app, GlanceAppWidgetManager(context).getAppWidgetId(id))
        val first = flow.first(); val accent = app.settings.flow.map { it.accent }.distinctUntilChanged(); val color = accent.first()
        provideContent {
            val state by flow.collectAsState(first)
            val chosen by accent.collectAsState(color)
            CompositionLocalProvider(LocalColors provides remember(chosen) { WidgetColors(chosen) }) { WidgetContent(state, expanded) }
        }
    }

    override val previewSizeMode = SizeMode.Responsive(setOf(if (expanded) DpSize(270.dp, 300.dp) else DpSize(180.dp, 228.dp)))
    override suspend fun providePreview(context: Context, widgetCategory: Int) = provideContent { WidgetContent(sample, expanded) }

    companion object {
        /** Made-up content for the widget picker. */
        private val sample = WidgetState(LocalDate.now(), listOf(
            DayItem(Activity(name = "Mobility"), ItemState.DONE, true, 1.0, null),
            DayItem(Activity(name = "Water", tracking = ActivityTracking.COUNTER, unitLabel = "glasses"), ItemState.PARTIAL, true, 3.0, 8.0),
            DayItem(Activity(name = "Read"), ItemState.OPEN, true, 0.0, null),
        ), true, "Upper body strength", "Today's workout", MainActivity.GO_START)

        /** The system keeps these and limits how often they can be set, so this runs once per app version. */
        suspend fun publishPreviews(context: Context) {
            val prefs = context.getSharedPreferences("widget-previews", Context.MODE_PRIVATE)
            val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
            if (prefs.getLong("version", 0) == version) return
            val manager = GlanceAppWidgetManager(context)
            val results = listOf(manager.setWidgetPreviews(CompactWidgetReceiver::class), manager.setWidgetPreviews(ExpandedWidgetReceiver::class))
            if (results.all { it == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS }) prefs.edit().putLong("version", version).apply()
        }
    }
}
class CompactWidget : ForgeWidget(false)
class ExpandedWidget : ForgeWidget(true)

private val dateKey = ActionParameters.Key<String>("date")
private val idKey = ActionParameters.Key<String>("activity")

/** How many 48 dp rows fit, keeping room for "+N more" when some do not. */
fun rowsThatFit(available: Float, total: Int): Int {
    val all = (available / ROW).toInt()
    return if (total <= all) total else ((available - MORE) / ROW).toInt().coerceAtLeast(1)
}
private const val ROW = 48f
private const val MORE = 20f

@Composable
fun WidgetContent(s: WidgetState, expanded: Boolean) {
    val context = LocalContext.current
    val size = LocalSize.current
    val wide = size.width >= 220.dp
    val workout = expanded && s.showWorkout && s.workout != null && size.height >= 200.dp
    val header = 62f
    val rows = rowsThatFit(size.height.value - 24f - header - (if (workout) 60f else 0f), s.items.size)
    val percent = if (s.items.isEmpty()) 0 else s.done * 100 / s.items.size
    Column(GlanceModifier.fillMaxSize().appWidgetBackground().background(W.background).cornerRadius(24.dp).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Column(GlanceModifier.fillMaxWidth().height(header.dp).clickable(go(context, MainActivity.GO_TODAY))) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(if (s.items.isEmpty()) "Rest" else "${s.done} of ${s.items.size}", GlanceModifier.defaultWeight(), TextStyle(W.text, 24.sp, FontWeight.Bold), maxLines = 1)
                Text(if (wide || s.items.isEmpty()) s.date.format(DateTimeFormatter.ofPattern("EEE d")) else "$percent%", style = TextStyle(W.muted, 13.sp, FontWeight.Medium), maxLines = 1)
            }
            Spacer(GlanceModifier.height(6.dp))
            LinearProgressIndicator(percent / 100f, GlanceModifier.fillMaxWidth().height(8.dp).semantics { contentDescription = "$percent percent done" }, W.accent, W.line)
        }
        if (workout) WorkoutLine(context, s)
        if (s.items.isEmpty()) Text("Nothing scheduled", style = TextStyle(W.muted, 14.sp))
        s.items.take(rows).forEach { ItemRow(context, it, s.date) }
        if (s.items.size > rows) Text("+${s.items.size - rows} more", GlanceModifier.fillMaxWidth().height(MORE.dp).clickable(go(context, MainActivity.GO_TODAY)), TextStyle(W.muted, 13.sp, FontWeight.Medium))
    }
}

@Composable
private fun WorkoutLine(context: Context, s: WidgetState) = Row(GlanceModifier.fillMaxWidth().height(60.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Row(GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.w_button), colorFilter = ColorFilter.tint(W.high)).padding(start = 12.dp, end = 4.dp)
        .clickable(go(context, s.go ?: MainActivity.GO_TODAY)), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight()) {
            Text(s.workout.orEmpty(), style = TextStyle(W.text, 14.sp, FontWeight.Bold), maxLines = 1)
            Text(s.workoutNote, style = TextStyle(W.muted, 12.sp), maxLines = 1)
        }
        if (s.go != null) Box(GlanceModifier.size(40.dp).background(ImageProvider(R.drawable.w_button), colorFilter = ColorFilter.tint(W.accent)), Alignment.Center) {
            Image(ImageProvider(R.drawable.ic_w_play), if (s.go == MainActivity.GO_WORKOUT) "Resume workout" else "Start workout", GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(W.onAccent))
        }
    }
}

@Composable
private fun ItemRow(context: Context, item: DayItem, date: LocalDate) {
    val a = item.activity
    val name = a.widgetLabel.ifBlank { a.name }
    val numeric = a.tracking != ActivityTracking.BOOLEAN
    val params = actionParametersOf(dateKey to date.toString(), idKey to a.id)
    val (icon, tint, word) = when (item.state) {
        ItemState.DONE -> Triple(R.drawable.ic_w_done, W.accent, "done"); ItemState.PARTIAL -> Triple(R.drawable.ic_w_partial, W.amber, "partly done")
        ItemState.SKIPPED -> Triple(R.drawable.ic_w_skip, W.muted, "skipped"); else -> Triple(R.drawable.ic_w_open, W.muted, "not done")
    }
    // The whole row is the target: check off a yes/no activity, add one step to a counted one.
    val action = if (numeric) actionRunCallback<AddAction>(params) else actionRunCallback<ToggleAction>(params)
    Row(GlanceModifier.fillMaxWidth().height(ROW.dp).clickable(action).semantics { contentDescription = "$name, $word" + if (numeric) ", ${item.value.trim()} ${a.unitLabel}. Tap to add ${a.increment.trim()}" else "" }, verticalAlignment = Alignment.CenterVertically) {
        Image(ImageProvider(icon), null, GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(tint))
        Spacer(GlanceModifier.width(10.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(name, style = TextStyle(if (item.state == ItemState.DONE) W.muted else W.text, 15.sp, FontWeight.Medium), maxLines = 1)
            if (numeric) Text(item.value.trim() + (item.target?.let { " of ${it.trim()}" } ?: "") + " " + a.unitLabel, style = TextStyle(W.muted, 12.sp), maxLines = 1)
        }
        if (numeric) Image(ImageProvider(R.drawable.ic_w_add), null, GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(W.text))
    }
}

private fun go(context: Context, where: String) = actionStartActivity(MainActivity.intent(context, where))

/** A tap on a widget still showing an earlier day records nothing; it only brings the widget up to date. */
private suspend fun onToday(context: Context, p: ActionParameters, block: suspend (ForgeApp, String, LocalDate) -> Unit) {
    val app = context.applicationContext as ForgeApp
    val shown = p[dateKey]?.let(LocalDate::parse)
    val id = p[idKey]
    if (shown == null || id == null || shown != app.activities.today()) app.refreshWidgets() else block(app, id, shown)
}
class ToggleAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = onToday(context, parameters) { app, id, date -> app.activities.toggle(id, date) }
}
class AddAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = onToday(context, parameters) { app, id, date ->
        app.activities.byId(id)?.let { app.activities.add(id, date, it.increment) }
    }
}

abstract class ForgeWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val app = context.applicationContext as ForgeApp
        app.launchWrite { appWidgetIds.forEach { app.db.misc().deleteWidget(it) } }
    }
}
class CompactWidgetReceiver : ForgeWidgetReceiver() { override val glanceAppWidget = CompactWidget() }
class ExpandedWidgetReceiver : ForgeWidgetReceiver() { override val glanceAppWidget = ExpandedWidget() }
