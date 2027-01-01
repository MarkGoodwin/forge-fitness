package dev.forge.fitness.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.*

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class RepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var clock: Clock = Clock.fixed(Instant.parse("2027-01-05T04:30:00Z"), ZoneId.of("America/New_York")) // Jan 4, 23:30
    private lateinit var db: ForgeDatabase
    private lateinit var activities: ActivityRepository
    private lateinit var library: LibraryRepository
    private lateinit var workouts: WorkoutRepository
    private lateinit var programs: ProgramRepository
    private var changes = 0
    private var settings = Settings()
    private var alarmAt: Long? = null

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, ForgeDatabase::class.java).allowMainThreadQueries().build()
        activities = ActivityRepository(db, { clock }) { changes++ }
        library = LibraryRepository(db)
        workouts = WorkoutRepository(db, library, { settings }, object : RestAlarm {
            override fun schedule(at: Long) { alarmAt = at }
            override fun cancel() { alarmAt = null }
        }, { clock })
        programs = ProgramRepository(db, { LocalDate.now(clock) })
    }
    @After fun close() = db.close()

    private fun advance(d: Duration) { clock = Clock.offset(clock, d) }
    private suspend fun add(name: String, tracking: ActivityTracking = ActivityTracking.BOOLEAN, target: Double? = null): Activity =
        Activity(name = name, tracking = tracking).also { activities.save(it, ScheduleType.DAYS, 127, "", target) }
    private suspend fun day(d: LocalDate = activities.today()) = activities.observeDay(d).first()

    @Test fun toggleCompletesAndUndoes() = runBlocking {
        val a = add("Stretch"); changes = 0
        activities.toggle(a.id, activities.today())
        assertEquals(1f, day().fraction!!, 0f)
        activities.toggle(a.id, activities.today())
        assertEquals(ItemState.OPEN, day().items.single().state)
        assertEquals("widgets are told about each change", 2, changes)
    }

    @Test fun counterReachesTarget() = runBlocking {
        val a = add("Water", ActivityTracking.COUNTER, 3.0); val t = activities.today()
        repeat(2) { activities.add(a.id, t, 1.0) }
        assertEquals(ItemState.PARTIAL, day().items.single().state)
        activities.add(a.id, t, 1.0)
        assertEquals(ItemState.DONE, day().items.single().state)
        activities.setAmount(a.id, t, 0.0)
        assertEquals(ItemState.OPEN, day().items.single().state)
    }

    @Test fun midnightStartsFreshAndKeepsYesterday() = runBlocking {
        val a = add("Stretch"); val first = activities.today()
        assertEquals(LocalDate.of(2027, 1, 4), first)
        activities.toggle(a.id, first)
        advance(Duration.ofHours(1))
        assertEquals(first.plusDays(1), activities.today())
        assertEquals(ItemState.OPEN, day().items.single().state)
        assertEquals(ItemState.DONE, day(first).items.single().state)
    }

    @Test fun changingTimeZoneNeverMovesRecords() = runBlocking {
        val a = add("Stretch"); val ny = activities.today()
        activities.toggle(a.id, ny)
        clock = clock.withZone(ZoneId.of("Asia/Tokyo"))
        assertEquals(ny.plusDays(1), activities.today())
        assertEquals(ItemState.DONE, day(ny).items.single().state)
        clock = clock.withZone(ZoneId.of("America/Los_Angeles"))
        assertEquals(ny, activities.today())
        assertEquals(ItemState.DONE, day().items.single().state)
    }

    @Test fun daylightSavingDayRollsOverOnce() = runBlocking {
        clock = Clock.fixed(Instant.parse("2027-03-14T05:30:00Z"), ZoneId.of("America/New_York")) // 00:30, clocks jump at 02:00
        val d = activities.today()
        advance(Duration.ofHours(22)); assertEquals(d, activities.today())   // 23:30 on a 23-hour day
        advance(Duration.ofHours(1)); assertEquals(d.plusDays(1), activities.today())
        clock = Clock.fixed(Instant.parse("2027-11-07T04:30:00Z"), ZoneId.of("America/New_York"))
        val f = activities.today()
        advance(Duration.ofHours(24)); assertEquals(f, activities.today())   // 23:30 on a 25-hour day
        advance(Duration.ofHours(1)); assertEquals(f.plusDays(1), activities.today())
    }

    @Test fun archiveKeepsHistoryAndRestoreBringsScheduleBack() = runBlocking {
        val a = Activity(name = "Run"); activities.save(a, ScheduleType.DAYS, Schedules.WEEKDAYS, "", null)
        val first = activities.today(); activities.toggle(a.id, first)
        advance(Duration.ofDays(1)); activities.archive(a.id)
        assertTrue(day().items.isEmpty())
        assertEquals(1, day(first).total)
        activities.restore(a.id)
        assertEquals(Schedules.WEEKDAYS, activities.scheduleFor(a.id)!!.daysMask)
    }

    @Test fun aSeasonRunsNinetyDaysThenStopsUntilRestarted() = runBlocking {
        val a = Activity(name = "Bar hang"); activities.save(a, ScheduleType.DAYS, 127, "", null, 90); val first = activities.today()
        fun Season?.text() = "${this!!.day} of $length"
        assertEquals("1 of 90", day().items.single().season.text())
        advance(Duration.ofDays(20)); activities.save(a.copy(name = "Hang"), ScheduleType.DAYS, 31, "", null, 90)
        assertEquals("editing does not restart it", "21 of 90", day().items.single().season.text())
        activities.save(a, ScheduleType.DAYS, 127, "", null, 90); activities.archive(a.id); advance(Duration.ofDays(1)); activities.restore(a.id)
        assertEquals("neither does archiving", "22 of 90", day().items.single().season.text())
        assertEquals(1, day(first.plusDays(89)).total); assertEquals(0, day(first.plusDays(90)).total)
        advance(Duration.ofDays(74)); assertTrue(day().items.single().season!!.finished)
        activities.startSeason(a.id); assertEquals("1 of 90", day().items.single().season.text()); assertEquals(1, day().total)
        assertEquals("the gap is still not counted", 0, day(first.plusDays(92)).total); assertEquals("89 of 90", day(first.plusDays(88)).items.single().season.text())
    }

    @Test fun newTargetAppliesFromTodayOnly() = runBlocking {
        val a = add("Water", ActivityTracking.COUNTER, 2.0); val first = activities.today()
        activities.add(a.id, first, 2.0); advance(Duration.ofDays(1)); activities.add(a.id, activities.today(), 2.0)
        activities.save(a, ScheduleType.DAYS, 127, "", 4.0)
        assertEquals(ItemState.DONE, day(first).items.single().state)
        assertEquals(ItemState.PARTIAL, day().items.single().state)
    }

    // ---- Workouts ----

    private suspend fun exercise(name: String, tracking: Tracking = Tracking.WEIGHT_REPS) = library.saveExercise(Exercise(name = name, nameKey = "", primaryMuscle = "Chest", tracking = tracking), listOf("Triceps"))!!
    private fun plan(name: String, type: BlockType = BlockType.STRAIGHT, rounds: Int? = null, vararg ex: Exercise): TemplatePlan {
        val t = WorkoutTemplate(name = name); val b = TemplateBlock(templateId = t.id, position = 0, type = type, rounds = rounds, restSec = 60)
        return TemplatePlan(t, listOf(BlockPlan(b, ex.mapIndexed { i, e ->
            val row = TemplateExercise(blockId = b.id, exerciseId = e.id, position = i)
            ExercisePlan(row, e, List(if (rounds == null) 3 else 1) { PlannedSet(templateExerciseId = row.id, position = it, repMin = 6, repMax = 8) })
        })))
    }
    private suspend fun detail(id: String) = workouts.observe(id).first()!!

    @Test fun duplicateExerciseNamesAreRefused() = runBlocking {
        exercise("Pull-Ups")
        assertNull(library.saveExercise(Exercise(name = "pull ups", nameKey = "", primaryMuscle = "Back"), emptyList()))
    }

    @Test fun sessionIsSavedAsItHappens() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench"))); library.savePlan(p)
        val id = workouts.start(p.template.id)
        assertEquals("starting again returns the open workout", id, workouts.start(p.template.id))
        val set = detail(id).exercises[0].sets[0]
        workouts.completeSet(set.copy(weight = 185.0, reps = 8))
        // A new repository on the same database stands in for a restarted process.
        val again = WorkoutRepository(db, library, clock = { clock })
        val saved = again.observe(again.open.first()!!.id).first()!!
        assertEquals(185.0, saved.exercises[0].sets[0].weight!!, 0.0)
        assertEquals(clock.millis() + 60_000, saved.session.restEndsAt)
        assertEquals(saved.session.restEndsAt, alarmAt)
        workouts.undoSet(set.id)
        assertNull(detail(id).exercises[0].sets[0].completedAt); assertNull(alarmAt)
    }

    @Test fun historySurvivesTemplateEditAndDelete() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench"))); library.savePlan(p)
        val id = workouts.start(p.template.id)
        workouts.completeSet(detail(id).exercises[0].sets[0].copy(weight = 100.0, reps = 8)); workouts.finish(id)
        library.savePlan(plan("x", ex = arrayOf(exercise("Dips"))).copy(template = p.template.copy(name = "Renamed")))
        assertEquals("Push", detail(id).session.name)
        library.deleteTemplate(p.template.id)
        val d = detail(id)
        assertEquals("Push", d.session.name); assertNull(d.session.templateId)
        assertEquals("Bench", d.exercises.single().row.name); assertEquals(800.0, d.volume(WeightUnit.LB), 1e-6)
        assertEquals("unchecked sets are dropped", 1, d.exercises[0].sets.size)
    }

    @Test fun circuitRepeatsRoundsAndRestsAfterTheLastExercise() = runBlocking {
        val p = plan("Core", BlockType.CIRCUIT, 3, exercise("Raises", Tracking.REPS), exercise("Twists", Tracking.REPS)); library.savePlan(p)
        val id = workouts.start(p.template.id); val d = detail(id)
        assertEquals(listOf(3, 3), d.exercises.map { it.sets.size })
        workouts.completeSet(d.exercises[0].sets[0]); assertNull(detail(id).session.restEndsAt)
        workouts.completeSet(d.exercises[1].sets[0]); assertNotNull(detail(id).session.restEndsAt)
    }

    @Test fun pausedTimeIsNotCounted() = runBlocking {
        val id = workouts.start(null)
        advance(Duration.ofMinutes(10)); workouts.pause(id)
        advance(Duration.ofMinutes(30)); assertEquals(600_000, workouts.session(id)!!.elapsedMs(clock.millis()))
        workouts.resume(id); advance(Duration.ofMinutes(5)); workouts.finish(id)
        assertEquals(900_000, workouts.session(id)!!.elapsedMs(clock.millis()))
    }

    @Test fun checkingASetResumesAPausedWorkout() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench"))); library.savePlan(p); val id = workouts.start(p.template.id)
        advance(Duration.ofMinutes(10)); workouts.pause(id); advance(Duration.ofMinutes(30))
        workouts.completeSet(detail(id).exercises[0].sets[0].copy(weight = 100.0, reps = 5))
        assertEquals(SessionStatus.ACTIVE, detail(id).session.status); assertNotNull(detail(id).session.restEndsAt)
        advance(Duration.ofMinutes(5)); assertEquals(900_000, workouts.session(id)!!.elapsedMs(clock.millis()))
        workouts.pause(id); workouts.resumeOpen(); assertEquals(SessionStatus.ACTIVE, detail(id).session.status)
        workouts.resumeOpen(); assertEquals(900_000, workouts.session(id)!!.elapsedMs(clock.millis()))
    }

    /** Each box only knows the set as it was last drawn, so edits must build on the saved one. */
    @Test fun quickEditsToOneSetAllCount() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench"))); library.savePlan(p); val id = workouts.start(p.template.id); val set = detail(id).exercises[0].sets[0]
        coroutineScope {
            launch { workouts.updateSet(set.id) { it.copy(weight = 185.0) } }; launch { workouts.updateSet(set.id) { it.copy(reps = 6) } }
            launch { workouts.completeSet(set.id) { it.copy(weight = it.weight ?: 100.0, reps = it.reps ?: 8) } }
        }
        val saved = detail(id).exercises[0].sets[0]
        assertEquals(185.0, saved.weight!!, 0.0); assertEquals(6, saved.reps); assertNotNull(saved.completedAt)
    }

    @Test fun backwardsRepRangesAreRepairedAndTimingIsShown() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench"))); val b = p.blocks[0]
        library.savePlan(p.copy(blocks = listOf(b.copy(block = b.block.copy(intervalSec = 60, timeCapSec = 600), exercises = b.exercises.map { e -> e.copy(sets = e.sets.map { it.copy(repMin = 12, repMax = 1) }) }))))
        assertEquals(12, library.plan(p.template.id)!!.blocks[0].exercises[0].sets[0].repMax)
        val row = detail(workouts.start(p.template.id)).exercises[0]
        assertEquals(12, row.sets[0].planRepMax); assertTrue(row.row.planNotes, row.row.planNotes.startsWith("A set every 60 sec, within 10 min"))
    }

    @Test fun substitutionKeepsCompletedSets() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench"))); library.savePlan(p); val dips = exercise("Dips")
        val id = workouts.start(p.template.id)
        workouts.completeSet(detail(id).exercises[0].sets[0].copy(weight = 100.0, reps = 5))
        workouts.substitute(detail(id).exercises[0].row.id, dips)
        assertEquals(listOf("Bench" to 1, "Dips" to 2), detail(id).exercises.map { it.row.name to it.sets.size })
    }

    @Test fun previousValuesComeFromLastFinishedWorkout() = runBlocking {
        val e = exercise("Bench"); val p = plan("Push", ex = arrayOf(e)); library.savePlan(p)
        val one = workouts.start(p.template.id); workouts.completeSet(detail(one).exercises[0].sets[0].copy(weight = 135.0, reps = 8)); workouts.finish(one)
        advance(Duration.ofDays(2)); val two = workouts.start(p.template.id)
        assertEquals(listOf(135.0), workouts.previousSets(e.id, two).map { it.weight })
    }

    @Test fun finishingTwiceNeverDuplicatesTheActivity() = runBlocking {
        val a = add("Strength"); val id = workouts.start(null); workouts.finish(id)
        repeat(2) { activities.completeFromWorkout(a.id, activities.today(), id) }
        assertEquals(1, db.activities().observeRecords("2027-01-01", "2027-12-31").first().size)
        workouts.delete(id)
        assertEquals("deleting the workout keeps the check", ItemState.DONE, day().items.single().state)
    }

    @Test fun programPlanMoveAndRest() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench"))); library.savePlan(p); val today = activities.today()
        val prog = Program(name = "W"); programs.save(prog, listOf(ProgramDay(programId = prog.id, dayIndex = 0, templateId = p.template.id)))
        programs.activate(prog.id)
        suspend fun names() = programs.observePlan(today, 3).first().map { it.template?.name ?: if (it.plan == PlannedWorkout.Rest) "rest" else "-" }
        assertEquals(listOf("Push", "rest", "rest"), names())
        programs.move(p.template.id, today, today.plusDays(1)); assertEquals(listOf("rest", "Push", "rest"), names())
        programs.pause(prog.id); programs.clearOverride(today); assertEquals("-", names()[0])
        programs.resume(prog.id); assertEquals("Push", names()[0])
    }

    @Test fun editingAPastWorkout() = runBlocking {
        val bench = library.saveExercise(Exercise(name = "Bench", nameKey = "", primaryMuscle = "Chest"), emptyList())!!
        val row = library.saveExercise(Exercise(name = "Row", nameKey = "", primaryMuscle = "Back"), emptyList())!!
        val id = workouts.start(null); workouts.addExercise(id, bench, 2); workouts.addExercise(id, row, 1)
        suspend fun detail() = workouts.observe(id).first()!!
        workouts.completeSet(detail().exercises[0].sets[0].copy(weight = 100.0, reps = 5))
        advance(Duration.ofMinutes(30)); workouts.finish(id); alarmAt = null
        assertEquals(listOf(false, true), detail().exercises.map { it.row.skipped })
        // Add a set to the skipped exercise, and leave another one unchecked.
        val skipped = detail().exercises[1].row.id
        repeat(2) { workouts.addSet(skipped) }
        workouts.completeSet(detail().exercises[1].sets[0].copy(weight = 60.0, reps = 8))
        assertNull("no rest alert for a past workout", alarmAt)
        workouts.tidy(id)
        assertEquals(listOf(1, 1), detail().exercises.map { it.sets.size })
        assertEquals(listOf(false, false), detail().exercises.map { it.row.skipped })
        val before = detail().session
        workouts.changeDate(id, LocalDate.of(2026, 12, 25)); workouts.changeLength(id, 45)
        val after = detail().session
        assertEquals("2026-12-25", after.date)
        assertEquals(45 * 60_000L, after.elapsedMs(0))
        assertEquals(before.startedAt - Duration.ofDays(10).toMillis(), after.startedAt)
        assertEquals(SessionStatus.COMPLETED, after.status)
    }

    private suspend fun fiveByFive(weight: Double? = null): Pair<Exercise, String> {
        val e = library.saveExercise(Exercise(name = "Bench", nameKey = "", primaryMuscle = "Chest", equipment = "Barbell"), emptyList())!!
        val t = WorkoutTemplate(name = "Push"); val b = TemplateBlock(templateId = t.id, position = 0); val x = TemplateExercise(blockId = b.id, exerciseId = e.id, position = 0)
        library.savePlan(TemplatePlan(t, listOf(BlockPlan(b, listOf(ExercisePlan(x, e, List(5) { PlannedSet(templateExerciseId = x.id, position = it, repMin = 5, repMax = 5, weight = weight, unit = WeightUnit.LB.takeIf { weight != null }) })))))); return e to t.id
    }
    private suspend fun lift(t: String, sets: Int = 5, weight: Double = 185.0): String {
        val s = workouts.start(t); workouts.observe(s).first()!!.exercises[0].sets.take(sets).forEach { workouts.completeSet(it.copy(weight = weight, reps = 5)) }; workouts.finish(s); advance(Duration.ofDays(2)); return s
    }

    @Test fun suggestionsFollowRealWorkouts() = runBlocking {
        val (e, t) = fiveByFive(weight = 185.0)
        assertEquals("the planned weight is the start", listOf(185.0), workouts.start(t).let { id -> workouts.observe(id).first()!!.exercises[0].sets.map { it.weight }.distinct().also { workouts.delete(id) } })
        val first = lift(t); val d = workouts.observe(first).first()!!
        assertEquals("5-5:5", d.exercises[0].row.planSets); assertEquals(190.0, workouts.nextTime(d).values.single().single().weights[0], 0.0)
        val open = workouts.start(t); val live = workouts.observe(open).first()!!.exercises[0]
        assertEquals("then the suggestion takes over", listOf(null), live.sets.map { it.weight }.distinct())
        assertEquals(190.0, Progression.advise(live.sets, workouts.lift(e.id, open)).values.single().weights[0], 0.0); workouts.delete(open)
        val short = lift(t, sets = 4, weight = 190.0)
        assertEquals(Progression.Reason.HOLD, workouts.nextTime(workouts.observe(short).first()!!).values.single().single().reason)
        assertEquals("only the newest workout says what is next", emptyList<Progression.Advice>(), workouts.nextTime(workouts.observe(first).first()!!).values.single())
        library.setStep(e.id, 2.5, WeightUnit.LB); lift(t, weight = 190.0)
        assertEquals(192.5, Progression.advise(live.sets, workouts.lift(e.id)).values.single().weights[0], 0.0)
    }

    @Test fun warmUpsGoFirstAndDoNotChangeTheSuggestion() = runBlocking {
        val (e, t) = fiveByFive(); val s = workouts.start(t); val row = workouts.observe(s).first()!!.exercises[0]
        workouts.addWarmUps(row.row.id, Progression.warmUps(185.0, WeightUnit.LB), WeightUnit.LB)
        val sets = workouts.observe(s).first()!!.exercises[0].sets
        assertEquals(List(4) { SetType.WARMUP } + List(5) { SetType.WORKING }, sets.map { it.type }); assertEquals((0..8).toList(), sets.map { it.position })
        sets.forEach { workouts.completeSet(it.copy(weight = it.weight ?: 185.0, reps = it.planRepMin)) }; workouts.finish(s)
        assertEquals(185.0 * 25, workouts.observe(s).first()!!.volume(WeightUnit.LB), 0.0)
        assertEquals(190.0, Progression.advise(sets, workouts.lift(e.id)).values.single().weights[0], 0.0)
    }

    @Test fun archivingOnTheFirstDayKeepsTheSeason() = runBlocking {
        val a = Activity(name = "Hang"); activities.save(a, ScheduleType.DAYS, Schedules.WEEKDAYS, "", null, 90)
        activities.archive(a.id); assertEquals(0, day().total); assertEquals("shown with the days it gets back", Schedules.WEEKDAYS, activities.scheduleFor(a.id)!!.daysMask)
        activities.restore(a.id); val s = activities.scheduleFor(a.id)!!
        assertEquals(Triple(ScheduleType.DAYS, Schedules.WEEKDAYS, 90), Triple(s.type, s.daysMask, s.seasonDays))
    }

    @Test fun presetsSwitchEverythingTogether() = runBlocking {
        val presets = PresetRepository(db, programs, activities)
        suspend fun daily(n: String) = Activity(name = n, workoutIds = "w$n").also { activities.save(it, ScheduleType.DAYS, 127, "", null, 90) }
        val hang = daily("Hang"); val curl = daily("Curl"); val water = add("Water"); val stopped = Activity(name = "Row", workoutIds = "wr"); activities.addStopped(stopped, 127, null, 90)
        assertEquals(3, day().total)
        val a = Program(name = "A"); val b = Program(name = "B"); programs.save(a, emptyList()); programs.save(b, emptyList()); programs.activate(a.id)
        val winter = Preset(name = "Winter", programId = a.id, activityIds = "${hang.id} ${curl.id}"); val spring = Preset(name = "Spring", programId = b.id, activityIds = "${stopped.id} ${hang.id} gone"); presets.save(winter); presets.save(spring)
        suspend fun on() = presets.presets.first().filter { it.on }.map { it.preset.name }
        assertEquals(listOf("Winter"), on())
        activities.toggle(curl.id, activities.today()); advance(Duration.ofDays(10)); presets.switchOn(spring.id, true)
        assertEquals(listOf("Spring"), on()); assertEquals("B", programs.current.first()!!.name)
        val items = day().items.associateBy { it.activity.name }
        assertEquals(setOf("Row", "Hang", "Water"), items.keys); assertEquals("new", 1, items["Row"]!!.season!!.day); assertEquals("already running", 11, items["Hang"]!!.season!!.day)
        assertEquals("history stays", ItemState.DONE, day(activities.today().minusDays(10)).items.single { it.activity.name == "Curl" }.state)
        presets.switchOn(winter.id, false); assertEquals(1, day().items.single { it.activity.name == "Curl" }.season!!.day)
        assertTrue("Row was left on", day().items.any { it.activity.name == "Row" })
        advance(Duration.ofDays(95)); assertEquals("finished seasons are not on", emptyList<String>(), on())
        presets.switchOn(winter.id, true); assertEquals(1, day().items.single { it.activity.name == "Hang" }.season!!.day)
        programs.delete(a.id); assertNull(presets.presets.first().single { it.preset.name == "Winter" }.program)
    }

    @Test fun outlinesListMuscles() = runBlocking {
        fiveByFive(); val o = library.outlines.first().single(); assertEquals(setOf("Chest"), o.muscles); assertEquals(5, o.blocks[0].exercises[0].sets.size)
    }

    private suspend fun daily(): String {
        val bike = library.saveExercise(Exercise(name = "Ab bike", nameKey = "", primaryMuscle = "Core", tracking = Tracking.DURATION), emptyList())!!; val push = library.saveExercise(Exercise(name = "Push-up", nameKey = "", primaryMuscle = "Chest", tracking = Tracking.REPS), emptyList())!!
        val t = WorkoutTemplate(name = "Daily", category = "Daily"); val a = TemplateBlock(templateId = t.id, position = 0, type = BlockType.INTERVAL, workSec = 30, restSec = 30, intervalSec = 60, notes = "30 seconds on, 30 seconds off."); val b = TemplateBlock(templateId = t.id, position = 1, type = BlockType.INTERVAL, intervalSec = 60, restSec = 0)
        val x = TemplateExercise(blockId = a.id, exerciseId = bike.id, position = 0); val y = TemplateExercise(blockId = b.id, exerciseId = push.id, position = 0)
        library.savePlan(TemplatePlan(t, listOf(BlockPlan(a, listOf(ExercisePlan(x, bike, List(10) { PlannedSet(templateExerciseId = x.id, position = it, durationSec = 30) }))), BlockPlan(b, listOf(ExercisePlan(y, push, List(10) { PlannedSet(templateExerciseId = y.id, position = it, repMin = 20, repMax = 20) })))))); return t.id
    }
    /** Seconds on, seconds off, push-ups, and sets of each, as started. */
    private suspend fun numbers(t: String, easy: Boolean = false): List<Int?> { val id = workouts.start(t, easy = easy); val d = workouts.observe(id).first()!!; workouts.delete(id)
        return listOf(d.exercises[0].sets[0].planDurationSec, d.exercises[0].row.restSec, d.exercises[1].sets[0].planRepMin, d.exercises[0].sets.size) }

    @Test fun dailiesFollowTheLevelAndTheMood() = runBlocking {
        val t = daily(); val saved = library.plan(t)
        assertEquals(listOf(30, 30, 20, 10), numbers(t)); assertEquals("one level down", listOf(20, 40, 10, 10), numbers(t, easy = true))
        settings = Settings(level = Level.BEGINNER); assertEquals(listOf(20, 40, 10, 10), numbers(t)); assertEquals("no level below, so fewer sets", listOf(20, 40, 10, 7), numbers(t, easy = true))
        settings = Settings(level = Level.ADVANCED); assertEquals(listOf(40, 20, 25, 10), numbers(t)); assertEquals(listOf(30, 30, 20, 10), numbers(t, easy = true))
        val id = workouts.start(t); assertTrue(workouts.observe(id).first()!!.exercises[0].row.planNotes.startsWith("40 seconds on, 20 seconds off.\nAdvanced: 40 seconds on"))
        assertEquals("the saved workout is untouched", saved, library.plan(t))
    }

    @Test fun anEasierWorkoutDoesNotChangeTheNextWeight() = runBlocking {
        val (e, t) = fiveByFive(); lift(t); settings = Settings(level = Level.ADVANCED)
        val id = workouts.start(t, easy = true); val d = workouts.observe(id).first()!!
        assertTrue(d.session.easy); assertEquals("4 of 5 sets, 20% under the 190 that was due", List(4) { 150.0 }, d.exercises[0].sets.map { it.weight })
        d.exercises[0].sets.forEach { workouts.completeSet(it.copy(reps = 5)) }; workouts.finish(id)
        val open = workouts.start(t); assertEquals(5, workouts.observe(open).first()!!.exercises[0].sets.size)
        assertEquals(190.0, Progression.advise(workouts.observe(open).first()!!.exercises[0].sets, workouts.lift(e.id, open)).values.single().weights[0], 0.0)
        assertEquals(emptyList<Progression.Advice>(), workouts.nextTime(workouts.observe(id).first()!!).values.single()); assertEquals(185.0, workouts.previousSets(e.id, open)[0].weight!!, 0.0)
    }

    @Test fun thirdEasyDayIsCountedFromHistory() = runBlocking {
        val (_, t) = fiveByFive()
        suspend fun easy() { val s = workouts.start(t, easy = true); workouts.completeSet(workouts.observe(s).first()!!.exercises[0].sets[0].copy(reps = 5)); workouts.finish(s) }
        easy(); easy(); advance(Duration.ofDays(1)); assertFalse("two on one day are one", workouts.thirdEasyDay())
        easy(); advance(Duration.ofDays(1)); assertTrue(workouts.thirdEasyDay()); advance(Duration.ofDays(6)); assertFalse(workouts.thirdEasyDay())
    }

    @Test fun anActiveInjurySkipsAndOffersSafeSwaps() = runBlocking {
        val metrics = MetricRepository(db); val (bench, t) = fiveByFive()
        suspend fun ex(name: String, main: String, also: List<String> = emptyList()) = library.saveExercise(Exercise(name = name, nameKey = "", primaryMuscle = main), also)!!
        val pushdown = ex("Triceps pushdown", "Triceps"); ex("Dip", "Chest"); ex("Squat", "Quads"); library.saveExercise(bench, listOf("Triceps"))
        assertNull(workouts.injuryNote(t)); assertEquals(emptyMap<String, String>(), workouts.injured())
        val hurt = Injury(area = "SHOULDER", started = "2027-01-01"); metrics.saveInjury(hurt)
        assertEquals("All of this works your injured shoulder. Skip it, or swap the exercises.", workouts.injuryNote(t))
        val id = workouts.start(t); suspend fun row() = workouts.observe(id).first()!!.exercises.single().row
        assertTrue(row().skipped); assertEquals(0, workouts.observe(id).first()!!.totalSets)
        assertEquals(listOf(pushdown.id), workouts.safeSwaps(bench.id).map { it.id })
        workouts.substitute(row().id, pushdown); assertEquals("Triceps pushdown" to false, row().let { it.name to it.skipped }); workouts.delete(id)
        metrics.saveInjury(hurt.copy(healed = "2027-01-03")); assertNull("a past injury does not stop you", workouts.injuryNote(t))
        assertFalse(workouts.start(t).let { workouts.observe(it).first()!!.exercises.single().row.skipped })
    }

    @Test fun suggestionsUseInjuriesAndBodyWeight() = runBlocking {
        val metrics = MetricRepository(db); val (e, t) = fiveByFive(); val today = LocalDate.now(clock)
        // The name has to say which lift it is.
        val named = library.saveExercise(e.copy(name = "Barbell bench press"), emptyList())!!
        suspend fun advice() = workouts.start(t).let { id -> val s = workouts.observe(id).first()!!.exercises[0].sets; workouts.delete(id); Progression.advise(s, workouts.lift(named.id)).values.singleOrNull() }
        assertNull(advice()); metrics.setWeight(81.6466, WeightUnit.KG, today); assertEquals(100.0, advice()!!.weights[0], 0.0)
        metrics.setWeight(180.0, WeightUnit.LB, today); assertEquals("one entry a day", 1, metrics.all.first().size); assertEquals(100.0, advice()!!.weights[0], 0.0)
        lift(t); val hurt = Injury(area = "SHOULDER", started = LocalDate.now(clock).toString()); metrics.saveInjury(hurt)
        assertEquals(Progression.Reason.EASED to 150.0, advice()!!.let { it.reason to it.weights[0] })
        metrics.saveInjury(hurt.copy(healed = hurt.started)); assertEquals(187.5, advice()!!.weights[0], 0.0)
        metrics.deleteInjury(hurt.id); assertEquals(190.0, advice()!!.weights[0], 0.0)
        settings = Settings(birthYear = 1960); assertEquals(187.5, advice()!!.weights[0], 0.0)
    }

    @Test fun undoPutsTheAmountBack() = runBlocking {
        val a = add("Water", ActivityTracking.COUNTER, 8.0); val t = activities.today(); activities.add(a.id, t, 5.0); val before = activities.record(a.id, t)
        activities.toggle(a.id, t); activities.toggle(a.id, t); assertEquals(ItemState.OPEN, day().items.single().state)
        activities.putBack(a.id, t, before); assertEquals(5.0 to ItemState.PARTIAL, day().items.single().let { it.value to it.state })
        activities.putBack(a.id, t, null); assertEquals(ItemState.OPEN, day().items.single().state)
    }

    @Test fun editingAnArchivedActivityLeavesItArchived() = runBlocking {
        val a = add("Stretch"); advance(Duration.ofDays(1)); activities.archive(a.id); val off = activities.byId(a.id)!!
        assertEquals(127, activities.scheduleFor(a.id)!!.daysMask)
        activities.save(off.copy(name = "Long stretch"), ScheduleType.DAYS, Schedules.WEEKDAYS, "", null); assertTrue(day().items.isEmpty())
        activities.restore(a.id); assertEquals(Schedules.WEEKDAYS, activities.scheduleFor(a.id)!!.daysMask); assertEquals("Long stretch", day().items.single().activity.name)
        val tomorrow = activities.today().plusDays(1).toString(); val d = Activity(name = "Once"); activities.save(d, ScheduleType.DATES, 0, tomorrow, null); activities.archive(d.id); assertFalse(day(activities.today().plusDays(1)).items.any { it.activity.id == d.id })
        activities.restore(d.id); assertTrue(day(activities.today().plusDays(1)).items.any { it.activity.id == d.id && it.scheduled })
    }

    @Test fun movingAWorkoutNeverDropsAnother() = runBlocking {
        val x = exercise("Bench"); val (push, pull) = listOf("Push", "Pull").map { n -> plan(n, ex = arrayOf(x)).also { library.savePlan(it) }.template.id }; val today = activities.today() // a Monday
        val prog = Program(name = "W"); programs.save(prog, listOf(push, pull, push).mapIndexed { i, t -> ProgramDay(programId = prog.id, dayIndex = i, templateId = t) }); programs.activate(prog.id)
        suspend fun names(n: Int = 5) = programs.observePlan(today, n).first().map { it.template?.name ?: "-" }
        val before = programs.changes(today)
        assertEquals(Moved(3, false), programs.moveToNextDay(today)); assertEquals(listOf("-", "Push", "Pull", "Push", "-"), names())
        programs.putBack(today, before); assertEquals(listOf("Push", "Pull", "Push", "-", "-"), names())
        programs.move(push, today, today.plusDays(1)); assertEquals(listOf("Pull", "Push", "Push"), names(3))
        programs.activate(prog.id); assertEquals("a fresh start clears old changes", listOf("Push", "Pull", "Push"), names(3))
        programs.save(prog.copy(status = ProgramStatus.ACTIVE, startDate = today.toString()), List(7) { ProgramDay(programId = prog.id, dayIndex = it, templateId = if (it % 2 == 0) push else pull) })
        assertEquals("no free day, so the two trade places", Moved(1, true), programs.moveToNextDay(today)); assertEquals(listOf("Pull", "Push", "Push"), names(3))
    }

    @Test fun aFinishedProgramCanBeStartedAgainByItsPreset() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench"))); library.savePlan(p); val prog = Program(name = "Two days", lengthDays = 2); programs.save(prog, listOf(ProgramDay(programId = prog.id, dayIndex = 0, templateId = p.template.id)))
        val presets = PresetRepository(db, programs, activities); presets.save(Preset(id = "x", name = "P", programId = prog.id)); presets.switchOn("x", false); assertTrue(presets.presets.first().single().on)
        advance(Duration.ofDays(2)); assertTrue(ProgramSchedule.finished(programs.program(prog.id)!!, activities.today())); assertFalse(presets.presets.first().single().on)
        presets.switchOn("x", false); assertEquals(activities.today().toString(), programs.program(prog.id)!!.startDate)
    }

    @Test fun aSetThatHurtHoldsTheWeight() = runBlocking {
        val (e, t) = fiveByFive(); val id = workouts.start(t); detail(id).exercises[0].sets.forEach { workouts.completeSet(it.copy(weight = 185.0, reps = 5)) }
        workouts.setHurt(detail(id).exercises[0].sets[1].id, true); workouts.finish(id); assertFalse(workouts.session(id)!!.full)
        val next = Progression.advise(detail(id).exercises[0].sets, workouts.lift(e.id)).values.single(); assertEquals(Progression.Reason.HURT to 185.0, next.reason to next.weights[0])
    }

    @Test fun addingAnInjuryPartwaySkipsWhatIsLeft() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench press"), exercise("Chest fly"))); library.savePlan(p); val id = workouts.start(p.template.id)
        workouts.completeSet(detail(id).exercises[0].sets[0].copy(reps = 8)); db.misc().upsertInjury(Injury(area = "CHEST", started = "2027-01-04")); workouts.skipInjured(id)
        assertEquals(listOf(1 to false, 1 to true), detail(id).exercises.map { x -> x.sets.count { it.completedAt != null || x.row.skipped } .coerceAtMost(1) to x.row.skipped }); assertEquals(1, detail(id).exercises[0].sets.size); workouts.delete(id)
        assertTrue(detail(workouts.start(p.template.id, recovery = true)).exercises.none { it.row.skipped })
    }

    @Test fun aShortenedWorkoutSaysSoAndKeepsTheTemplate() = runBlocking {
        val (_, t) = fiveByFive(); val id = workouts.start(t, minutes = 5); val n = detail(id).exercises[0].sets.size; assertTrue("$n", n in 1..4); assertEquals(5, workouts.session(id)!!.shortTo); workouts.delete(id)
        assertEquals(5, library.plan(t)!!.blocks[0].exercises[0].sets.size); val long = workouts.start(t, minutes = 60); assertNull(workouts.session(long)!!.shortTo); assertEquals(5, detail(long).exercises[0].sets.size)
    }

    @Test fun fullWorkoutsRememberTheirLevel() = runBlocking {
        settings = Settings(level = Level.BEGINNER); val t = daily()
        val id = workouts.start(t); detail(id).exercises.forEach { e -> e.sets.forEach { workouts.completeSet(it.copy(reps = it.planRepMin, durationSec = it.planDurationSec, distanceM = it.planDistanceM)) } }; workouts.finish(id)
        assertEquals(true to Level.BEGINNER, workouts.session(id)!!.let { it.full to it.level })
        val two = workouts.start(t); workouts.finish(two); assertFalse(workouts.session(two)!!.full)
    }

    @Test fun timeOffCanBeBackdatedAndEnds() = runBlocking {
        val care = CareRepository(db, { clock }); val today = activities.today(); care.pause(PauseKind.SICK, today.minusDays(1)); care.pause(PauseKind.VACATION)
        assertEquals(listOf(today.minusDays(1).toString() to null), care.pauses.first().map { it.started to it.ended }); care.endPause(); assertEquals(today.toString(), care.pauses.first().single().ended)
        care.pause(PauseKind.SICK); care.endPause(); assertEquals("a mistake leaves no trace", 1, care.pauses.first().size)
    }

    /** Dailies back to back: in order, skipping ones finished meanwhile, and never mixed up with another workout. */
    @Test fun dailiesRunOneAfterAnother() = runBlocking {
        val store = SettingsStore(context); val run = DailyRun(store, workouts, library, activities); run.stop()
        val plans = listOf("Plank", "Squat", "Push").map { plan(it, ex = arrayOf(exercise("$it move"))).also { p -> library.savePlan(p) } }
        plans.forEach { p -> activities.save(Activity(name = p.template.name, workoutIds = p.template.id), ScheduleType.DAYS, 127, "", null) }
        assertFalse("nothing to start", run.start(listOf("gone"))); assertNull(run.step.first())
        assertTrue(run.start(plans.map { it.template.id })); assertEquals(RunStep(1, 3, "Squat"), run.step.first())
        // Squat was checked off by hand in the meantime.
        activities.toggle(activities.activities.first().first { it.name == "Squat" }.id, activities.today())
        val first = workouts.open.first()!!; workouts.completeSet(detail(first.id).exercises[0].sets[0].copy(weight = 10.0, reps = 5)); workouts.finish(first.id)
        assertNotNull(run.next()); assertEquals("Push", workouts.open.first()!!.name); assertEquals(RunStep(3, 3, null), run.step.first())
        workouts.finish(workouts.open.first()!!.id); assertNull(run.next()); assertNull(workouts.open.first())
        workouts.start(plans[0].template.id); assertNull("a workout started by itself is not part of a run", run.step.first())
    }

    /** An injury added in the middle of a rest leaves nothing to rest for. */
    @Test fun restEndsWhenAnInjurySkipsTheRest() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench press"))); library.savePlan(p); val id = workouts.start(p.template.id)
        workouts.completeSet(detail(id).exercises[0].sets[0].copy(weight = 100.0, reps = 5)); assertNotNull(detail(id).session.restEndsAt)
        db.misc().upsertInjury(Injury(area = "CHEST", started = activities.today().toString())); workouts.skipInjured(id)
        assertNull(detail(id).session.restEndsAt); assertNull(alarmAt); assertEquals(1, detail(id).totalSets)
    }

    @Test fun aSetThatHurtOnAnEasierDayHoldsTheWeightToo() = runBlocking {
        val (e, t) = fiveByFive(); lift(t); val id = workouts.start(t, easy = true); detail(id).exercises[0].sets.forEach { workouts.completeSet(it.copy(reps = 5)) }
        workouts.setHurt(detail(id).exercises[0].sets[0].id, true); workouts.finish(id); advance(Duration.ofDays(2))
        fun next() = runBlocking { Progression.advise(List(5) { LoggedSet(sessionExerciseId = "", position = it, planRepMin = 5, planRepMax = 5) }, workouts.lift(e.id)).values.single().let { it.reason to it.weights[0] } }
        assertEquals(Progression.Reason.HURT to 185.0, next()); lift(t); assertEquals("over after a normal workout", Progression.Reason.UP to 190.0, next())
    }

    @Test fun aCountdownLeavesSkippedExercisesAlone() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Plank", Tracking.DURATION))); library.savePlan(p); val id = workouts.start(p.template.id); val e = detail(id).exercises[0]
        workouts.skip(e.row.id, true); workouts.completeSet(e.sets[0].id, rest = false) { it.copy(durationSec = 30) }; assertNull(detail(id).exercises[0].sets[0].completedAt)
        workouts.skip(e.row.id, false); workouts.completeSet(e.sets[0].id, rest = false) { it.copy(durationSec = 30) }; assertEquals(30, detail(id).exercises[0].sets[0].durationSec)
    }

    @Test fun theLastSetEndsTheRest() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench"))); library.savePlan(p); val id = workouts.start(p.template.id); val sets = detail(id).exercises[0].sets
        sets.dropLast(1).forEach { workouts.completeSet(it.copy(reps = 5)) }; assertNotNull(detail(id).session.restEndsAt); workouts.completeSet(sets.last().copy(reps = 5)); assertNull(detail(id).session.restEndsAt); assertNull(alarmAt)
    }

    @Test fun swappingAFinishedExerciseGivesTheNewOneASet() = runBlocking {
        val p = plan("Push", ex = arrayOf(exercise("Bench"))); library.savePlan(p); val dips = exercise("Dips"); val id = workouts.start(p.template.id)
        detail(id).exercises[0].sets.forEach { workouts.completeSet(it.copy(weight = 100.0, reps = 5)) }; workouts.substitute(detail(id).exercises[0].row.id, dips)
        assertEquals(listOf("Bench" to 3, "Dips" to 1), detail(id).exercises.map { it.row.name to it.sets.size }); assertNull(detail(id).exercises[1].sets[0].let { it.completedAt ?: it.weight })
    }

    @Test fun correctingAPastWorkoutUpdatesWhetherItWasFull() = runBlocking {
        val (_, t) = fiveByFive(); val id = workouts.start(t); val sets = detail(id).exercises[0].sets; sets.forEachIndexed { i, s -> workouts.completeSet(s.copy(weight = 100.0, reps = if (i == 0) 3 else 5)) }; workouts.finish(id)
        assertFalse(workouts.session(id)!!.full); workouts.updateSet(sets[0].id) { it.copy(reps = 5) }; workouts.tidy(id); assertTrue(workouts.session(id)!!.full)
        workouts.removeSet(sets[4].id); workouts.tidy(id); assertFalse(workouts.session(id)!!.full)
    }

    @Test fun eveningReminderRingsAtTheNextSuchTime() {
        val zone = ZoneId.of("America/New_York"); fun at(text: String) = LocalDateTime.parse(text).atZone(zone)
        fun next(now: String, minutes: Int) = Instant.ofEpochMilli(dev.forge.fitness.system.EveningReceiver.next(at(now), minutes)).atZone(zone).toLocalDateTime().toString()
        assertEquals("2027-01-04T20:00", next("2027-01-04T09:00", 1200)); assertEquals("2027-01-05T20:00", next("2027-01-04T20:00", 1200))
        assertEquals("the clock change does not move it", "2027-03-14T20:00", next("2027-03-13T21:00", 1200))
    }
}
