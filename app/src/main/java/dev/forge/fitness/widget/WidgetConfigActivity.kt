package dev.forge.fitness.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.room.withTransaction
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.Settings
import dev.forge.fitness.data.db.*
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.ui.theme.ForgeTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Chooses and orders the activities for one widget. Each placed widget has its own settings. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        val app = application as ForgeApp
        val expanded = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className == ExpandedWidgetReceiver::class.java.name
        setContent {
            val settings by app.settings.flow.collectAsState(Settings())
            ForgeTheme(settings.theme, settings.accent) { ConfigScreen(app, id, expanded, ::finish) { config, chosen ->
                lifecycleScope.launch {
                    app.db.withTransaction {
                        app.db.misc().upsertWidget(config); app.db.misc().clearWidgetActivities(id)
                        app.db.misc().insertWidgetActivities(chosen.mapIndexed { i, a -> WidgetActivity(id, a, i) })
                    }
                    app.refreshWidgets()
                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)); finish()
                }
            } }
        }
    }
}

@Composable
private fun ConfigScreen(app: ForgeApp, id: Int, expanded: Boolean, close: () -> Unit, save: (WidgetConfig, List<String>) -> Unit) {
    var all by remember { mutableStateOf<List<Activity>?>(null) }
    var custom by remember { mutableStateOf(false) }; var workout by remember { mutableStateOf(true) }
    val chosen = remember { mutableStateListOf<String>() }
    LaunchedEffect(id) {
        app.db.misc().widget(id)?.let { custom = it.customSelection; workout = it.showWorkout }
        val active = app.activities.activities.first().filter { !it.archived }
        chosen.addAll(if (custom) app.db.misc().widgetActivities(id).map { it.activityId } else active.filter { it.showOnWidget }.map { it.id })
        all = active
    }
    SubScreen("Widget", close, bottom = {
        Box(Modifier.background(Forge.colors.background).navigationBarsPadding().padding(Edge, 12.dp)) { ForgeButton("Save widget", { save(WidgetConfig(id, custom, workout), if (custom) chosen.toList() else emptyList()) }, Modifier.fillMaxWidth(), enabled = all != null) }
    }) { p ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = p) {
            if (expanded) item { SwitchRow("Show today's workout", null, workout) { workout = it } }
            item { SwitchRow("Choose activities for this widget", if (custom) "Only the ones below, in this order" else "Showing every activity marked for widgets", custom) { custom = it } }
            if (custom) {
                val byId = all.orEmpty().associateBy { it.id }
                items(chosen.toList(), { it }) { a -> byId[a]?.let { act ->
                    val i = chosen.indexOf(a)
                    ListRow(act.name, Modifier.animateItem(), trailing = {
                        IconAction(ForgeIcons.Up, "Move ${act.name} up", { chosen.add(i - 1, chosen.removeAt(i)) }, enabled = i > 0)
                        IconAction(ForgeIcons.Down, "Move ${act.name} down", { chosen.add(i + 1, chosen.removeAt(i)) }, enabled = i < chosen.lastIndex)
                        IconAction(ForgeIcons.Close, "Remove ${act.name}", { chosen.remove(a) })
                    })
                } }
                val rest = all.orEmpty().filter { it.id !in chosen }
                if (rest.isNotEmpty()) item { SectionTitle("Add") }
                items(rest, { "add" + it.id }) { act -> ListRow(act.name, Modifier.animateItem(), onClick = { chosen.add(act.id) }, trailing = { Icon(ForgeIcons.Add, null, Modifier.padding(12.dp)) }) }
            }
            if (all?.isEmpty() == true) item { EmptyState("No activities yet", "Add activities in ${app.getString(dev.forge.fitness.R.string.app_name)} first. They will appear here.") }
        }
    }
}
