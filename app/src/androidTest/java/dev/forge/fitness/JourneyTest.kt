package dev.forge.fitness

import android.Manifest
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.widget.widgetState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

/** The main journeys, on a device, against the real database. Runs on the debug app only, whose data it erases. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class JourneyTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<ForgeApp>()
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun clean() {
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        app.db.clearAllTables()
        runBlocking { app.settings.update { it.copy(welcomed = true) } }
    }
    @After fun close() { if (::scenario.isInitialized) scenario.close() }

    private fun open() { scenario = ActivityScenario.launch(MainActivity::class.java) }
    private fun see(text: String) = try { rule.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000) } catch (e: ComposeTimeoutException) {
        throw AssertionError("No \"$text\". On screen: " + rule.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().map { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString() }, e)
    }
    private fun tap(text: String) { see(text); rule.onAllNodesWithText(text).filterToOne(hasClickAction()).performClick() }
    private fun tapLabel(label: String) { rule.waitUntilAtLeastOneExists(hasContentDescription(label), 5_000); rule.onAllNodesWithContentDescription(label).onFirst().performClick() }

    private suspend fun exercise(name: String) = app.library.saveExercise(Exercise(name = name, nameKey = "", primaryMuscle = "Chest"), emptyList())!!
    private suspend fun template(): String {
        val t = WorkoutTemplate(name = "Push day", category = "Strength", updatedAt = 0)
        app.library.savePlan(TemplatePlan(t, listOf("Bench press", "Overhead press").mapIndexed { i, n ->
            val b = TemplateBlock(templateId = t.id, position = i, restSec = 60); val x = TemplateExercise(blockId = b.id, exerciseId = "", position = 0)
            BlockPlan(b, listOf(ExercisePlan(x, exercise(n), List(2) { PlannedSet(templateExerciseId = x.id, position = it, repMin = 8, weight = 100.0, unit = WeightUnit.LB) })))
        }))
        return t.id
    }

    @Test fun checklistStaysInStepWithWidgets() {
        val a = Activity(name = "Stretch")
        runBlocking { app.activities.save(a, ScheduleType.DAYS, 127, "", null) }
        open(); see("Stretch")
        tapLabel("Stretch")
        rule.waitUntil(5_000) { runBlocking { widgetState(app, 1).first().done == 1 } }
        // The same call a widget tap makes.
        runBlocking { app.activities.toggle(a.id, app.activities.today()) }
        see("of 1 done"); rule.waitUntil(5_000) { rule.onAllNodesWithText("0%").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Typing fast used to lose digits, because each save came back and replaced what was in the box. */
    @Test fun quickTypingInASetIsKept() {
        runBlocking { app.workouts.start(template()) }
        open(); tap("Resume"); rule.waitUntilAtLeastOneExists(hasContentDescription("Weight, set 1"), 5_000)
        val weight = rule.onNode(hasContentDescription("Weight, set 1") and hasSetTextAction()); weight.performTextReplacement("")
        "137".forEach { weight.performTextInput("$it") }
        rule.onNode(hasContentDescription("Reps, set 1") and hasSetTextAction()).performTextInput("6")
        rule.onAllNodesWithContentDescription("Set 1 of Bench press").onFirst().performClick()
        fun set() = runBlocking { app.workouts.observe(app.workouts.open.first()!!.id).first()!!.exercises[0].sets[0] }
        rule.waitUntil(5_000) { set().completedAt != null }
        assertEquals(137.0, set().weight!!, 0.0); assertEquals(6, set().reps)
    }

    @Test fun resumeStartsAPausedWorkoutAndTheWidgetOpensToday() {
        runBlocking { app.activities.save(Activity(name = "Stretch"), ScheduleType.DAYS, 127, "", null); app.workouts.pause(app.workouts.start(template())) }
        open(); tap("Resume"); rule.waitUntil(5_000) { runBlocking { app.workouts.open.first()!!.status == SessionStatus.ACTIVE } }
        tapLabel("Back"); tapLabel("Next week"); rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("check-Stretch") and isNotEnabled()).fetchSemanticsNodes().isNotEmpty() }
        // What tapping the widget does.
        lateinit var first: android.content.Intent
        scenario.onActivity { first = it.intent; it.startActivity(MainActivity.intent(it, MainActivity.GO_TODAY)) }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("check-Stretch") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        // ActivityScenario finds the screen again by the intent that opened it.
        scenario.onActivity { it.intent = first }
    }

    @Test fun workoutSurvivesRecreationAndReachesHistory() {
        runBlocking { template() }
        open(); tap("Train"); tap("Push day"); tap("Start workout")
        tapLabel("Set 1 of Bench press")
        see("Rest")
        scenario.recreate()
        rule.waitUntil(5_000) { runBlocking { app.workouts.open.first()?.let { app.workouts.observe(it.id).first()!!.doneSets } == 1 } }
        tap("Skip"); see("1 of 4 sets")
        rule.onNode(hasText("Finish") and hasClickAction()).performClick()
        see("3 sets are not checked off"); tap("Finish workout")
        see("100 lb × 8")
        tapLabel("Back"); tapLabel("Back"); tap("History"); see("1 workout")
        tap("Push day"); tapLabel("Delete workout"); see("will be removed for good")
        rule.onNode(hasText("Delete") and hasClickAction()).performClick()
        see("No workouts yet")
        assertTrue(runBlocking { app.workouts.completed.first().isEmpty() })
    }

    /** Lift 100 for every rep, and the next workout fills in 105 with one tap. */
    @Test fun suggestedWeightIsRecordedWithOneTap() {
        val t = runBlocking { val t = template(); val id = app.workouts.start(t); app.workouts.observe(id).first()!!.exercises.forEach { e -> e.sets.forEach { app.workouts.completeSet(it.copy(reps = 8)) } }; app.workouts.finish(id); t }
        open(); tap("Train"); tap("Push day"); see("Next: 105 lb"); tap("Start workout"); see("Today: 105 lb"); see("every set reached 8 reps")
        tapLabel("Set 1 of Bench press")
        rule.waitUntil(5_000) { runBlocking { app.workouts.observe(app.workouts.open.first()!!.id).first()!!.exercises[0].sets[0].let { it.completedAt != null && it.weight == 105.0 } } }
        tap("How to"); see("When every rep is done, add"); assertEquals(t, runBlocking { app.workouts.open.first()!!.templateId })
    }

    /** An easier workout has fewer sets and lighter weights, and the third day of them asks first. */
    @Test fun notFeelingItToday() {
        val t = runBlocking { val t = template(); val id = app.workouts.start(t); app.workouts.observe(id).first()!!.exercises.forEach { e -> e.sets.forEach { app.workouts.completeSet(it.copy(reps = 8)) } }; app.workouts.finish(id); app.workouts.changeDate(id, java.time.LocalDate.now().minusDays(10)); t }
        fun easyDay(ago: Long) = runBlocking { val id = app.workouts.start(t, easy = true); app.workouts.completeSet(app.workouts.observe(id).first()!!.exercises[0].sets[0].copy(reps = 8)); app.workouts.finish(id); app.workouts.changeDate(id, java.time.LocalDate.now().minusDays(ago)) }
        easyDay(1)
        open(); tap("Train"); tap("Push day"); tap("Not feeling it today"); tap("Start easier"); see("Easier today")
        runBlocking { val d = app.workouts.observe(app.workouts.open.first()!!.id).first()!!; assertTrue(d.session.easy); assertEquals(85.0, d.exercises[0].sets[0].weight!!, 0.0); app.workouts.delete(d.session.id) }
        easyDay(2)
        tap("Go back"); tap("Not feeling it today"); see("Do you really need this?"); tap("Push past it"); see("Today: 105 lb")
        assertFalse(runBlocking { app.workouts.open.first()!!.easy })
    }

    @Test fun newUsersGetAWalkthroughTheyCanSkip() {
        runBlocking { app.settings.update { it.copy(welcomed = false, level = Level.INTERMEDIATE) } }
        open(); see("Six short steps"); tap("Show me how"); see("Step 1 of 6"); tapLabel("Beginner"); tap("Next")
        rule.onNode(hasSetTextAction()).performTextInput("180"); rule.waitForIdle(); Thread.sleep(600); tap("Next"); tapLabel("Practice: Push-ups"); see("That is all it takes")
        rule.runOnIdle { scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }; see("Step 2 of 6"); tap("Next"); tap("Next"); see("Step 4 of 6"); tap("Skip")
        see("What do you want to do every day?")
        runBlocking { assertTrue(app.settings.get().welcomed); assertEquals(Level.BEGINNER, app.settings.get().level); assertEquals(180.0, app.metrics.all.first().single().value, 0.0); assertTrue(app.activities.activities.first().isEmpty()) }
        tapLabel("Settings"); tap("How to use Forge"); see("Step 1 of 4"); tap("Close"); see("About you")
        runBlocking { app.settings.update { it.copy(level = Level.INTERMEDIATE) } }
    }

    @Test fun peopleWithDataDoNotGetTheWalkthrough() {
        runBlocking { template(); app.settings.update { it.copy(welcomed = false) } }
        open(); tap("Train"); see("Push day"); assertTrue(runBlocking { app.settings.get().welcomed })
    }

    @Test fun levelAndInjuriesAreSavedFromAboutYou() {
        runBlocking { app.settings.update { it.copy(level = Level.INTERMEDIATE, birthYear = null) } }
        try {
            open(); tapLabel("Settings"); tap("About you"); tap("Beginner"); see("20 seconds on and 40 off")
            rule.waitUntil(5_000) { runBlocking { app.settings.get().level == Level.BEGINNER } }
            tapLabel("Add injury"); tap("Shoulder"); tap("Save injury"); see("Active since")
            assertEquals("SHOULDER", runBlocking { app.metrics.injuries.first().single().area })
        } finally { runBlocking { app.settings.update { it.copy(level = Level.INTERMEDIATE) } } }
    }

    @Test fun anActiveInjuryStartsTheExerciseSkipped() {
        runBlocking { template(); app.library.saveExercise(Exercise(name = "Chest squeeze", nameKey = "", primaryMuscle = "Chest"), emptyList()); app.metrics.saveInjury(Injury(area = "WRIST", started = "2027-01-01")) }
        open(); tap("Train"); tap("Push day"); see("Skipped while your wrist or hand is injured"); tap("Start workout")
        tapLabel("Swap Bench press"); see("These avoid your injured wrist or hand"); rule.onAllNodes(hasText("Chest squeeze") and hasClickAction()).onFirst().performClick()
        tapLabel("Do Overhead press anyway"); see("Stop if it hurts")
        rule.waitUntil(5_000) { runBlocking { app.workouts.observe(app.workouts.open.first()!!.id).first()!!.exercises.map { it.row.name to it.row.skipped } == listOf("Chest squeeze" to false, "Overhead press" to false) } }
    }

    @Test fun workoutsAreFoundByMuscle() {
        runBlocking { template(); List(7) { WorkoutTemplate(name = "Filler $it", updatedAt = 0) }.forEach { app.library.savePlan(TemplatePlan(it, emptyList())) } }
        open(); tap("Train")
        rule.onNode(hasScrollAction() and hasScrollToIndexAction()).performScrollToNode(hasText("Chest") and hasClickAction()); tap("Chest")
        rule.onNode(hasScrollAction() and hasScrollToIndexAction()).performScrollToNode(hasText("Push day")); see("Bench press, Overhead press")
        assertTrue(rule.onAllNodesWithText("Filler 0").fetchSemanticsNodes().isEmpty())
    }

    @Test fun historySearchAndEdit() {
        runBlocking { val id = app.workouts.start(template()); app.workouts.observe(id).first()!!.exercises[0].sets.forEach { app.workouts.completeSet(it.copy(reps = 8)) }; app.workouts.finish(id) }
        open(); tap("History"); see("Push day")
        rule.onNode(hasSetTextAction()).performTextInput("squat"); see("No matches")
        rule.onNode(hasSetTextAction()).performTextReplacement("bench"); tap("Push day")
        tapLabel("Edit workout"); rule.onNodeWithContentDescription("Weight, set 1").performTextReplacement("120")
        tap("Done"); see("120 lb × 8")
    }

    private fun scrollTo(text: String) { rule.waitUntilAtLeastOneExists(hasScrollToNodeAction(), 5_000); rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, substring = true)) }

    /** One wrong tap on a counted activity used to erase its amount. */
    @Test fun undoBringsBackAnAmount() {
        val a = Activity(name = "Steps", tracking = ActivityTracking.NUMERIC, unitLabel = "steps", increment = 1000.0)
        runBlocking { app.activities.save(a, ScheduleType.DAYS, 127, "", 10_000.0); app.activities.setAmount(a.id, app.activities.today(), 10_000.0) }
        fun amount() = runBlocking { app.activities.record(a.id, app.activities.today())?.value }
        open(); tapLabel("Steps"); rule.waitUntil(5_000) { amount() == null }
        tap("Undo"); rule.waitUntil(5_000) { amount() == 10_000.0 }
    }

    @Test fun aMinimumDayAndTimeOffAreSetFromToday() {
        runBlocking { listOf("Stretch", "Read").forEach { app.activities.save(Activity(name = it), ScheduleType.DAYS, 127, "", null) } }
        open(); tap("Bad day or time off"); rule.onAllNodes(hasText("Stretch") and hasClickAction()).onLast().performClick()
        see("finish Stretch to keep your streak"); assertEquals(1, runBlocking { app.care.minimumDays.first().size })
        tap("Minimum day: finish Stretch to keep your streak"); tap("Vacation"); see("On vacation since")
        rule.onNode(hasText("On vacation since", substring = true)).performClick(); tap("I am back"); see("No streak freeze yet")
        assertTrue("time off that ended the same day leaves nothing", runBlocking { app.care.pauses.first().isEmpty() })
    }

    @Test fun aGoalShowsHowFarYouAre() {
        runBlocking { val id = app.workouts.start(template()); app.workouts.observe(id).first()!!.exercises[0].sets.forEach { app.workouts.completeSet(it.copy(reps = 8, weight = 100.0)) }; app.workouts.finish(id) }
        open(); tap("Progress"); tapLabel("Add goal"); tap("Choose an exercise"); rule.onAllNodes(hasText("Bench press") and hasClickAction()).onLast().performClick()
        rule.onNode(hasSetTextAction()).performTextInput("225"); rule.waitForIdle(); Thread.sleep(600); rule.onNode(hasText("Save goal")).performScrollTo().performClick(); rule.waitUntil(5_000) { runBlocking { app.care.goals.first().size == 1 } }; see("Bench press, 225 lb"); see("100 lb so far")
        assertEquals(100.0, runBlocking { app.care.goals.first().single().start!! }, 0.0)
    }

    @Test fun aSeasonCanBeTestedAtTheStart() {
        val a = Activity(name = "Push-ups"); runBlocking { app.activities.save(a, ScheduleType.DAYS, 127, "", null, 90) }
        open(); tap("Push-ups"); tap("Season and tests"); see("Day 1 of 90"); tap("Record")
        rule.onNode(hasSetTextAction()).performTextInput("30"); tap("Save"); see("30 reps on")
        assertEquals(30.0, runBlocking { app.care.tests.first().single().value }, 0.0)
    }

    /** Write a plan, follow it for an injury, and do its first step without the exercises being skipped. */
    @Test fun aRecoveryPlanIsWrittenFollowedAndDone() {
        runBlocking { template() }
        open(); tapLabel("Settings"); tap("About you"); rule.onNodeWithContentDescription("Add recovery plan").performScrollTo().performClick()
        rule.waitUntilAtLeastOneExists(hasSetTextAction(), 5_000); rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Wrist plan")
        rule.onNode(hasText("Wrist or hand")).performScrollTo().performClick(); rule.onNode(hasText("Add step")).performScrollTo().performClick(); tap("Push day")
        rule.onNodeWithContentDescription("Fewer times").performScrollTo().performClick(); tap("Save plan")
        rule.onNodeWithContentDescription("Add injury").performScrollTo().performClick(); tap("Wrist or hand"); rule.onAllNodes(hasText("Wrist plan") and hasClickAction()).onLast().performScrollTo().performClick(); rule.onNode(hasText("Save injury")).performScrollTo().performClick()
        tapLabel("Back"); see("How to use Forge"); rule.waitUntilExactlyOneExists(hasContentDescription("Back"), 5_000); tapLabel("Back"); see("Wrist plan, step 1 of 1. 0 of 2 done"); tap("Start"); see("0 of 4 sets")
        runBlocking { val w = app.workouts.observe(app.workouts.open.first()!!.id).first()!!; assertTrue(w.exercises.none { it.row.skipped }); w.exercises[0].sets.forEach { app.workouts.completeSet(it.copy(reps = 8)) }; app.workouts.finish(w.session.id)
            assertEquals(1, app.recovery.first().single().progress.done) }
    }

    @Test fun hiddenExercisesLeaveTheListsAndFavoritesComeFirst() {
        runBlocking { template() }
        open(); tap("Train"); scrollTo("Look one up"); tap("Exercises"); tapLabel("Make Overhead press a favorite"); tapLabel("Hide Bench press"); see("Bench press hidden")
        rule.waitUntil(5_000) { runBlocking { app.library.exercises.first().associate { it.name to (it.favorite to it.archived) } == mapOf("Bench press" to (false to true), "Overhead press" to (true to false)) } }
        tap("Hidden"); tapLabel("Show Bench press in lists"); rule.waitUntil(5_000) { runBlocking { app.library.exercises.first().none { it.archived } } }
    }

    /** Add, start, change, switch and delete, each from where the last step leaves you. */
    @Test fun aProgramIsAddedStartedChangedAndDeleted() {
        runBlocking { template(); app.programs.save(Program(name = "Old plan"), emptyList()); app.programs.activate(app.programs.programs.first().single().id) }
        fun status(name: String) = runBlocking { app.programs.programs.first().find { it.name == name }?.status }
        open(); tap("Train"); see("Old plan"); tap("Change program"); tap("New program"); tap("Save program"); see("Enter a name first")
        rule.onNode(hasSetTextAction() and hasText("Name")).performTextInput("Push plan"); tap("Save program"); see("Choose a workout for at least one day")
        scrollTo("Monday"); tap("Monday"); tap("Push day"); tap("Save program"); see("Not in use"); assertEquals(ProgramStatus.ACTIVE, status("Old plan"))
        tap("Start program"); see("Switch to Push plan?"); tap("Switch"); see("On now"); assertEquals(ProgramStatus.INACTIVE, status("Old plan"))
        tap("Edit"); see("You are on this program"); scrollTo("Tuesday"); tap("Tuesday"); rule.onAllNodesWithText("Push day").onLast().performClick(); tap("Save program"); see("Tuesday")
        runBlocking { val p = app.programs.programs.first().single { it.name == "Push plan" }; assertEquals(ProgramStatus.ACTIVE, p.status); assertEquals(2, app.programs.days(p.id).count { it.templateId != null }) }
        tap("Pause"); see("Paused since"); tap("Resume"); see("On now"); tap("Delete"); see("Delete Push plan?"); rule.onAllNodesWithText("Delete").onLast().performClick()
        see("Saved programs"); assertNull(status("Push plan")); assertEquals("its workouts stay", 1, runBlocking { app.library.templates.first().size })
    }

    @Test fun dailiesAreFoldedAwayUntilOpenedOrSearched() {
        runBlocking { template(); repeat(8) { app.library.savePlan(TemplatePlan(WorkoutTemplate(name = "Daily number $it", category = "Daily"), emptyList())) } }
        open(); tap("Train"); scrollTo("Dailies"); rule.onNodeWithText("Daily number 1").assertDoesNotExist(); tap("Dailies"); scrollTo("Daily number 1"); scrollTo("Dailies"); tap("Dailies"); rule.waitUntilDoesNotExist(hasText("Daily number 1"), 5_000)
        scrollTo("Search workouts"); rule.onNode(hasSetTextAction()).performTextInput("number 7"); scrollTo("Daily number 7")
    }

    /** The countdown checks sets off by itself, so the suggested weight has to be saved with them. */
    @Test fun aCountdownSavesTheWeight() {
        val id = runBlocking {
            exercise("Swing"); val t = WorkoutTemplate(name = "Swings", updatedAt = 0); val b = TemplateBlock(templateId = t.id, position = 0, type = BlockType.INTERVAL, intervalSec = 60); val x = TemplateExercise(blockId = b.id, exerciseId = "", position = 0)
            app.library.savePlan(TemplatePlan(t, listOf(BlockPlan(b, listOf(ExercisePlan(x, app.library.exercises.first().single(), List(3) { PlannedSet(templateExerciseId = x.id, position = it, repMin = 10, repMax = 10) })))))); app.workouts.start(t.id)
        }
        fun weights() = runBlocking { app.workouts.observe(id).first()!!.exercises[0].sets.map { it.weight to (it.completedAt != null) } }
        open(); tap("Resume"); see("Enter a weight for the first set"); rule.onNodeWithContentDescription("Weight, set 1").performTextInput("50"); rule.onNodeWithText("Start countdown", substring = true).performScrollTo().performClick(); see("Get ready")
        rule.waitUntil(5_000) { weights() == List(3) { 50.0 to false } }; tap("Skip"); tap("End set"); rule.waitUntil(5_000) { weights()[0] == 50.0 to true }; tap("Stop"); app.countdown.stop()
    }

    /** Every exercise of the second daily works the injured part. The run has to get past it. */
    @Test fun aRunSkipsADailyWithNothingLeftToDo() {
        runBlocking {
            val e = app.library.saveExercise(Exercise(name = "Curl", nameKey = "", primaryMuscle = "Biceps"), emptyList())!!; val s = app.library.saveExercise(Exercise(name = "Squat", nameKey = "", primaryMuscle = "Quads"), emptyList())!!
            val ids = listOf("Curl daily" to e, "Squat daily" to s).map { (n, x) -> val t = WorkoutTemplate(name = n, category = "Daily", updatedAt = 0); val b = TemplateBlock(templateId = t.id, position = 0); val r = TemplateExercise(blockId = b.id, exerciseId = "", position = 0)
                app.library.savePlan(TemplatePlan(t, listOf(BlockPlan(b, listOf(ExercisePlan(r, x, listOf(PlannedSet(templateExerciseId = r.id, position = 0, repMin = 5)))))))); app.activities.save(Activity(name = n, workoutIds = t.id), ScheduleType.DAYS, 127, "", null); t.id }
            app.dailies.start(ids); val w = app.workouts.open.first()!!; app.workouts.skip(app.workouts.observe(w.id).first()!!.exercises[0].row.id, true)
        }
        open(); tap("Resume"); tap("Skip to Squat daily"); see("Daily 2 of 2"); assertEquals("Squat daily", runBlocking { app.workouts.open.first()!!.name }); assertTrue(runBlocking { app.workouts.completed.first().isEmpty() })
    }

    @Test fun leavingAnEditorWithChangesAsksFirst() {
        runBlocking { app.activities.save(Activity(name = "Stretch"), ScheduleType.DAYS, 127, "", null) }
        open(); tap("Stretch"); tap("Edit activity"); see("Save activity"); tapLabel("Back"); see("Bad day or time off")
        tap("Stretch"); tap("Edit activity"); rule.waitUntilAtLeastOneExists(hasText("Stretch") and hasSetTextAction(), 5_000); rule.onNode(hasText("Stretch") and hasSetTextAction()).performTextReplacement("Yoga")
        scenario.recreate(); see("Yoga"); tapLabel("Back"); see("Leave without saving?"); tap("Cancel"); tapLabel("Back"); tap("Leave"); see("Bad day or time off")
        assertEquals("Stretch", runBlocking { app.activities.activities.first().single().name })
    }

    @Test fun swipingTheWeekMovesSevenDays() {
        runBlocking { app.activities.save(Activity(name = "Stretch"), ScheduleType.DAYS, 127, "", null) }
        open(); rule.waitUntilAtLeastOneExists(hasTestTag("week"), 5_000); rule.onNodeWithTag("week").performTouchInput { swipeLeft() }
        val next = app.activities.today().plusDays(7).format(java.time.format.DateTimeFormatter.ofPattern("MMMM d")); see(next)
        rule.onNodeWithTag("week").performTouchInput { swipeRight() }; rule.waitUntil(5_000) { rule.onAllNodesWithText("Today").fetchSemanticsNodes().size >= 2 }
    }

    /** The whole countdown of a short timed set runs on a device, with sound and voice on. */
    @Test fun aTimedSetCountsDownAndChecksItselfOff() {
        runBlocking { val e = app.library.saveExercise(Exercise(name = "Plank", nameKey = "", primaryMuscle = "Core", tracking = Tracking.DURATION), emptyList())!!; val t = WorkoutTemplate(name = "Hold", updatedAt = 0); val b = TemplateBlock(templateId = t.id, position = 0); val x = TemplateExercise(blockId = b.id, exerciseId = e.id, position = 0)
            app.library.savePlan(TemplatePlan(t, listOf(BlockPlan(b, listOf(ExercisePlan(x, e, listOf(PlannedSet(templateExerciseId = x.id, position = 0, durationSec = 3)))))))); app.workouts.start(t.id) }
        open(); tap("Resume"); see("Start countdown:"); rule.onNode(hasText("Start countdown:", substring = true)).performClick(); rule.waitUntilAtLeastOneExists(hasTestTag("countdown"), 5_000)
        rule.waitUntil(20_000) { runBlocking { app.workouts.observe(app.workouts.open.first()!!.id).first()!!.exercises[0].sets[0].let { it.completedAt != null && it.durationSec == 3 } } }
    }

    @Test fun progressShowsChartsWithSpokenSummaries() {
        runBlocking { SampleData.fill(app) }
        open(); tap("Progress"); see("Daily checklist")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Workouts per week chart", substring = true))
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Personal records, all time"))
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("7 days")); tap("7 days"); rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Completion by day chart", substring = true))
    }

    @Test fun theDailyQuoteStaysCanBeFavoritedAndIsListed() {
        val q = runBlocking { app.quotes.on(app.activities.today()).first().quotes.single().quote }
        open(); see(q.quote); see(q.attribution); rule.waitUntilAtLeastOneExists(hasContentDescription("Add to favorites"), 5_000)
        scenario.recreate(); see(q.quote); tapLabel("Add to favorites"); rule.waitUntilAtLeastOneExists(hasContentDescription("Remove from favorites"), 5_000)
        tapLabel("Past quotes"); see("Past quotes"); see(q.quote); tap("Sports figures"); see("No quote from this group"); tap(q.kind.label); see(q.quote)
        tap("Favorites"); see(q.quote); tapLabel("Remove from favorites"); see("None of your favorites")
    }

    @Test fun moreQuotesAreOneTapOrSwipeAway() {
        fun today() = runBlocking { app.quotes.on(app.activities.today()).first().quotes.map { it.quote.quote } }
        val first = today().single(); open(); see(first)
        tapLabel("Next quote"); see("2 of 2 today"); see(today()[1]); rule.onNodeWithTag("quote").performTouchInput { swipeLeft() }; see("3 of 3 today"); see(today()[2])
        rule.onNodeWithTag("quote").performTouchInput { swipeRight() }; see("2 of 3 today"); tapLabel("Previous quote"); see("Daily inspiration"); see(first)
        scenario.close(); open(); see(first); tapLabel("Past quotes"); see(today()[2])
    }

    @Test fun iconButtonsAndRowsAreBigEnoughAndNamed() {
        runBlocking { SampleData.fill(app) }
        open()
        for (tab in listOf("Today", "Train", "History", "Progress")) {
            rule.waitUntilAtLeastOneExists(hasText(tab) and hasClickAction(), 5_000)
            rule.onAllNodes(hasText(tab) and hasClickAction()).onLast().performClick(); rule.waitForIdle(); Thread.sleep(400)
            val min = 48 * rule.density.density
            rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().forEach { n ->
                val name = n.config.toString()
                assertTrue("$tab: no label on $name", n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text) || n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) || n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.EditableText))
                val t = n.touchBoundsInRoot
                // Items cut off by the edge of the list report only their visible part.
                val root = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().size
                if (t.top > 1 && t.bottom < root.height * .85f) assertTrue("$tab: ${t.height}px tall: $name", t.height >= min - 1)
            }
        }
    }
}

/** Opens a database created from the exported schema. Add one case here for each new schema version. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), ForgeDatabase::class.java)

    /** An early build of 1.1 had one quote a day. */
    @Test fun aQuotePerDayBecomesTheFirstOfTheDay() {
        val name = "migration-quotes"; helper.createDatabase(name, 7).use { it.execSQL("INSERT INTO quote_days (date, quoteId) VALUES ('2027-01-01', 'forge-001')") }
        helper.runMigrationsAndValidate(name, 8, true, *ForgeDatabase.MIGRATIONS).use { db -> db.query("SELECT quoteId, position FROM quote_days").use { c -> assertTrue(c.moveToFirst()); assertEquals("forge-001" to 0, c.getString(0) to c.getInt(1)); assertEquals(1, c.count) } }
        ApplicationProvider.getApplicationContext<ForgeApp>().deleteDatabase(name)
    }

    @Test fun exportedSchemaMatchesTheCodeAndKeepsRows() {
        val name = "migration-test"
        helper.createDatabase(name, 1).use { it.execSQL("INSERT INTO body_metrics (id, type, date, amount, unit, notes) VALUES ('m', 'WEIGHT', '2027-01-01', 180.5, 'lb', '')")
            it.execSQL("INSERT INTO activities (id, name, description, icon, category, position, archived, tracking, unitLabel, increment, showOnWidget, widgetLabel, linkedToWorkout) VALUES ('a', 'Stretch', '', 'check', 'General', 0, 0, 'BOOLEAN', '', 1.0, 1, '', 0)")
            it.execSQL("INSERT INTO exercises (id, name, nameKey, primaryMuscle, equipment, category, instructions, notes, tracking, perSide, archived, sourceRef) VALUES ('e', 'Bench', 'bench', 'Chest', '', 'Strength', '', '', 'WEIGHT_REPS', 0, 0, '')")
            it.execSQL("INSERT INTO workout_sessions (id, name, programName, date, zoneId, startedAt, pausedTotalMs, status, notes) VALUES ('w', 'Push', '', '2027-01-01', 'UTC', 1, 0, 'COMPLETED', '')")
            it.execSQL("INSERT INTO session_exercises (id, sessionId, exerciseId, position, name, primaryMuscle, secondaryMuscles, tracking, perSide, groupType, groupLabel, planNotes, notes, skipped, substitutedFor) VALUES ('x', 'w', 'e', 0, 'Bench', 'Chest', '', 'WEIGHT_REPS', 0, 'STRAIGHT', '', '', '', 0, '')")
            it.execSQL("INSERT INTO logged_sets (id, sessionExerciseId, position, type, planToFailure, unit, reps, completedAt) VALUES ('g', 'x', 0, 'WORKING', 0, 'LB', 8, 1)")
            it.execSQL("INSERT INTO activity_schedules (id, activityId, effectiveFrom, type, daysMask, dates) VALUES ('s', 'a', '2027-01-01', 'DAYS', 31, '')") }
        val context = ApplicationProvider.getApplicationContext<ForgeApp>()
        val db = androidx.room.Room.databaseBuilder(context, ForgeDatabase::class.java, name).addMigrations(*ForgeDatabase.MIGRATIONS).build()
        try { runBlocking { assertEquals(180.5, db.misc().observeMetrics().first().single().value, 0.0); assertEquals("Stretch" to "", db.activities().byId("a")!!.let { it.name to it.workoutIds }); assertEquals(31 to null, db.activities().schedules("a").single().let { it.daysMask to it.seasonDays })
            assertNull(db.library().exercise("e")!!.stepWeight); assertEquals("", db.sessions().exercise("x")!!.planSets); assertFalse(db.sessions().session("w")!!.easy); db.misc().upsertInjury(Injury(area = "KNEE", started = "2027-01-01")); assertEquals(1, db.misc().injuries().size); db.presets().upsert(Preset(name = "P")); assertEquals(1, db.presets().observeAll().first().size)
            assertFalse(db.library().exercise("e")!!.favorite); assertFalse(db.sessions().set("g")!!.hurt); db.sessions().session("w")!!.let { assertNull(it.level); assertNull(it.shortTo); assertFalse(it.full) }; assertNull(db.misc().injuries().single().planId)
            CareRepository(db).run { pause(PauseKind.VACATION); setMinimum(java.time.LocalDate.now(), "a"); saveGoal(Goal(kind = GoalKind.REPS, exerciseId = "e", target = 20.0, due = "2027-06-01", created = "2027-01-01")); saveTest(SeasonTest("a", "2027-01-01", TestPoint.START, 9.0, "reps", "2027-01-01")); savePlan(RecoveryPlan(name = "P", area = "KNEE"), emptyList())
                assertEquals(listOf(1, 1, 1, 1, 1), listOf(pauses.first().size, minimumDays.first().size, goals.first().size, tests.first().size, recovery.first().size)) }
            db.quotes().upsertDay(QuoteDay("2027-01-01", "forge-001")); db.quotes().addFavorite(FavoriteQuote("forge-001", 1)); assertEquals(1 to 1, db.quotes().days().size to db.quotes().observeFavorites().first().size) } } finally { db.close(); context.deleteDatabase(name) }
    }
}
