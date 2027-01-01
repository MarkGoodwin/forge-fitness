package dev.forge.fitness.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import androidx.navigation.toRoute
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.MainActivity
import dev.forge.fitness.data.db.ProgramStatus
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import dev.forge.fitness.ui.common.rememberMainScope
import dev.forge.fitness.data.Settings
import dev.forge.fitness.ui.common.ForgeIcons
import dev.forge.fitness.ui.theme.Forge
import dev.forge.fitness.ui.history.*
import dev.forge.fitness.ui.progress.*
import dev.forge.fitness.ui.quotes.QuoteList
import dev.forge.fitness.ui.settings.*
import dev.forge.fitness.ui.today.*
import dev.forge.fitness.ui.train.*
import kotlinx.serialization.Serializable

val LocalSettings = staticCompositionLocalOf { Settings() }

@Serializable object TodayRoute
@Serializable object TrainRoute
@Serializable object HistoryRoute
@Serializable object ProgressRoute
@Serializable object SettingsRoute
@Serializable object WorkoutRoute
@Serializable object ActivitiesRoute
@Serializable data class ActivityRoute(val id: String? = null)
@Serializable data class SessionRoute(val id: String)
@Serializable object ProgramsRoute
@Serializable object ExercisesRoute
@Serializable object PresetsRoute
@Serializable object DataRoute
@Serializable object ImportRoute
@Serializable object MetricsRoute
@Serializable object YouRoute
@Serializable object GuideRoute
@Serializable object QuotesRoute
@Serializable data class RecoveryRoute(val id: String? = null)
/** One program to read, start or stop. */
@Serializable data class ProgramRoute(val id: String)
@Serializable data class ProgramEditRoute(val id: String? = null)
@Serializable data class ExerciseRoute(val id: String? = null)
@Serializable data class TemplateRoute(val id: String)
@Serializable data class TemplateEditRoute(val id: String? = null)

private data class Tab(val route: Any, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
private val tabs = listOf(Tab(TodayRoute, "Today", ForgeIcons.Today), Tab(TrainRoute, "Train", ForgeIcons.Train), Tab(HistoryRoute, "History", ForgeIcons.History), Tab(ProgressRoute, "Progress", ForgeIcons.Progress))

@Composable
fun ForgeRoot(app: ForgeApp, go: String? = null, onGone: () -> Unit = {}, nav: NavHostController = rememberNavController()) {
    // New installs see the walkthrough first. Anyone who already has data never does, unless they open it from Settings.
    val welcomed = LocalSettings.current.welcomed
    val fresh by produceState<Boolean?>(if (welcomed) false else null) { if (value == null) value = app.isEmpty().also { if (!it) app.settings.update { s -> s.copy(welcomed = true) } } }
    var toImport by rememberSaveable { mutableStateOf(false) }
    if (!welcomed) { if (fresh == true) Walkthrough(app, setup = true) { import -> toImport = import; app.launchWrite { app.settings.update { it.copy(welcomed = true) } } }; return }
    LaunchedEffect(toImport) { if (toImport) { toImport = false; nav.navigate(ImportRoute) } }
    var showToday by remember { mutableStateOf(false) }
    LaunchedEffect(go) {
        when {
            go == null -> return@LaunchedEffect
            go == MainActivity.GO_TODAY -> { nav.popBackStack<TodayRoute>(inclusive = false); showToday = true }
            go == MainActivity.GO_WORKOUT -> { app.workouts.resumeOpen(); nav.navigate(WorkoutRoute) { launchSingleTop = true } }
            go.startsWith(MainActivity.GO_START) -> {
                // Only templates that exist can be started; anything else just opens the app.
                app.library.plan(go.removePrefix(MainActivity.GO_START))?.let {
                    app.workouts.start(it.template.id, app.programs.current.first()?.takeIf { p -> p.status == ProgramStatus.ACTIVE })
                    nav.navigate(WorkoutRoute) { launchSingleTop = true }
                }
            }
        }
        onGone()
    }
    val scope = rememberMainScope()
    // A second quick tap on Back must not remove the last screen.
    val back: () -> Unit = { if (nav.previousBackStackEntry != null) nav.popBackStack() }
    val resume: () -> Unit = { scope.launch { app.workouts.resumeOpen(); nav.navigate(WorkoutRoute) { launchSingleTop = true } } }
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination
    val snack = remember { SnackbarHostState() }
    // Editors and workouts have buttons at the bottom, where the message would cover them.
    LaunchedEffect(entry?.id) { if (current != null && tabs.none { current.hasRoute(it.route::class) }) snack.currentSnackbarData?.dismiss() }
    // A newer change takes the place of the one on screen.
    LaunchedEffect(Unit) { app.undo.collectLatest { u -> if (snack.showSnackbar(u.text, "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) app.launchWrite(u.back) } }
    Scaffold(snackbarHost = { SnackbarHost(snack) { Snackbar(it, containerColor = Forge.colors.surfaceHigh, contentColor = Forge.colors.text, actionColor = Forge.colors.accent) } }, containerColor = Forge.colors.background, contentWindowInsets = WindowInsets.safeDrawing, bottomBar = {
        if (tabs.any { current?.hasRoute(it.route::class) == true }) NavigationBar(containerColor = Forge.colors.surface, tonalElevation = 0.dp) {
            tabs.forEach { t ->
                NavigationBarItem(current?.hasRoute(t.route::class) == true, {
                    if (t.route == TodayRoute && current?.hasRoute<TodayRoute>() == true) showToday = true
                    nav.navigate(t.route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
                }, { Icon(t.icon, null) }, label = { Text(t.label, maxLines = 1, autoSize = TextAutoSize.StepBased(6.sp, 12.sp, .5.sp)) }, colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Forge.colors.accent, selectedTextColor = Forge.colors.text, indicatorColor = Forge.colors.surfaceHigh, unselectedIconColor = Forge.colors.textMuted, unselectedTextColor = Forge.colors.textMuted))
            }
        }
    }) { p ->
        NavHost(nav, TodayRoute, Modifier.fillMaxSize(), enterTransition = { fadeIn(tween(160)) }, exitTransition = { fadeOut(tween(120)) }) {
            composable<TodayRoute> {
                val vm = viewModel { TodayViewModel(app) }
                LaunchedEffect(showToday) { if (showToday) { showToday = false; vm.showToday() } }
                val state by vm.state.collectAsStateWithLifecycle(); var season by rememberSaveable { mutableStateOf<String?>(null) }
                state?.let { s ->
                    TodayScreen(s, TodayActions(
                        vm::pick, { vm.toggle(it, s.date) }, { id, d -> vm.add(id, s.date, d) }, { id, v -> vm.setAmount(id, s.date, v) }, { id, v -> vm.skip(id, s.date, v) },
                        { nav.navigate(ActivityRoute(it)) }, { nav.navigate(ActivitiesRoute) }, { t, easy -> vm.start(t, easy) { nav.navigate(WorkoutRoute) } }, resume,
                        { vm.setWorkout(s.date, it) }, { vm.setRest(s.date) }, { vm.usePlan(s.date) }, { vm.moveToNextDay(s.date) },
                        { nav.navigate(SessionRoute(it)) }, { nav.navigate(SettingsRoute) }, vm::addSuggested, vm::startSeason, vm::levelNotes, { nav.navigate(YouRoute) }, app.workouts::injuryNote,
                        { t, m -> vm.start(t, minutes = m) { nav.navigate(WorkoutRoute) } }, app.workouts::lengths, { ids -> vm.startAll(ids) { nav.navigate(WorkoutRoute) } }, vm::restartProgram,
                        { vm.setMinimum(s.date, it) }, vm::timeOff, vm::back, vm::levelUp, vm::levelLater, { nav.navigate(DataRoute) }, vm::backupLater,
                        { id, start -> season = "$id|$start" }, { t -> vm.start(t, recovery = true) { nav.navigate(WorkoutRoute) } }, vm::skipTest,
                        vm::favoriteQuote, vm::moreQuotes, { nav.navigate(QuotesRoute) },
                    ), p)
                    season?.let { SeasonSheet(app, it.substringBefore('|'), it.substringAfter('|')) { season = null } }
                }
            }
            composable<TrainRoute> { TrainScreen(app, TrainNav({ nav.navigate(ProgramRoute(it)) }, { nav.navigate(ProgramsRoute) }, { nav.navigate(PresetsRoute) }, { nav.navigate(ExercisesRoute) }, { nav.navigate(TemplateRoute(it)) }, { nav.navigate(TemplateEditRoute()) }, { nav.navigate(WorkoutRoute) }, { nav.navigate(ImportRoute) }, { nav.navigate(SettingsRoute) }), p) }
            composable<PresetsRoute> { PresetList(app, { nav.navigate(ImportRoute) }, back) }
            composable<ProgramsRoute> { ProgramList(app, { nav.navigate(ProgramRoute(it)) }, { nav.navigate(ProgramEditRoute()) }, back) }
            composable<ProgramRoute> { val id = it.toRoute<ProgramRoute>().id; ProgramDetail(app, id, { nav.navigate(ProgramEditRoute(id)) }, { t -> nav.navigate(TemplateRoute(t)) }, back) }
            composable<ProgramEditRoute> { val id = it.toRoute<ProgramEditRoute>().id
                // A new program opens after it is saved, so the next step, starting it, is in front of you.
                ProgramEditor(viewModel { ProgramEditorModel(app, id) }, app, back) { saved -> if (id != null) back() else nav.navigate(ProgramRoute(saved)) { popUpTo<ProgramEditRoute> { inclusive = true } } } }
            composable<ExercisesRoute> { ExerciseList(app, { nav.navigate(ExerciseRoute(it)) }, back) }
            composable<ExerciseRoute> { ExerciseEditor(app, it.toRoute<ExerciseRoute>().id, back) }
            composable<TemplateRoute> { WorkoutDetail(app, it.toRoute<TemplateRoute>().id, { t -> nav.navigate(TemplateEditRoute(t)) }, { e -> nav.navigate(ExerciseRoute(e)) }, { nav.navigate(WorkoutRoute) }, back) }
            composable<TemplateEditRoute> { val id = it.toRoute<TemplateEditRoute>().id; TemplateEditor(app, viewModel { TemplateEditorModel(app, id) }, back) { back() } }
            composable<DataRoute> { DataScreen(app, { nav.navigate(ImportRoute) }, back) }
            composable<ImportRoute> { ImportScreen(app, back) }
            composable<MetricsRoute> { MetricsScreen(app, back) }
            composable<HistoryRoute> { HistoryScreen(app, viewModel { HistoryModel(app) }, { nav.navigate(SessionRoute(it)) }, p) }
            composable<ProgressRoute> { ProgressScreen(app, viewModel { ProgressModel(app) }, { nav.navigate(SessionRoute(it)) }, { nav.navigate(MetricsRoute) }, p) }
            composable<SettingsRoute> { SettingsScreen(app, { nav.navigate(ActivitiesRoute) }, { nav.navigate(DataRoute) }, { nav.navigate(MetricsRoute) }, { nav.navigate(YouRoute) }, { nav.navigate(GuideRoute) }, back) }
            composable<GuideRoute> { Walkthrough(app, setup = false) { import -> back(); if (import) nav.navigate(ImportRoute) } }
            composable<QuotesRoute> { QuoteList(app, back) }
            composable<YouRoute> { YouScreen(app, { nav.navigate(RecoveryRoute(it)) }, { nav.navigate(WorkoutRoute) }, back) }
            composable<RecoveryRoute> { val id = it.toRoute<RecoveryRoute>().id; RecoveryEditor(app, viewModel { RecoveryEditorModel(app, id) }, { nav.navigate(TemplateEditRoute()) }, back) }
            composable<WorkoutRoute> { ActiveWorkout(app, back) { id -> nav.navigate(SessionRoute(id)) { popUpTo<WorkoutRoute> { inclusive = true } } } }
            composable<SessionRoute> { SessionScreen(app, it.toRoute<SessionRoute>().id, back) }
            composable<ActivitiesRoute> { ManageActivities(app, { nav.navigate(ActivityRoute(it)) }, back) }
            composable<ActivityRoute> { ActivityEditor(app, it.toRoute<ActivityRoute>().id, back) }
        }
    }
}
