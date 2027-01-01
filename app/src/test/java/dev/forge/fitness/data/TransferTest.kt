package dev.forge.fitness.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.data.transfer.*
import dev.forge.fitness.domain.Days
import dev.forge.fitness.domain.ItemState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class TransferTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val opened = mutableListOf<ForgeDatabase>()
    private inner class Phone {
        val db = Room.inMemoryDatabaseBuilder(context, ForgeDatabase::class.java).allowMainThreadQueries().build().also { opened += it }
        val activities = ActivityRepository(db); val library = LibraryRepository(db); val workouts = WorkoutRepository(db, library)
        val backup = BackupManager(context, db, SettingsStore(context)); val importer = LibraryImporter(db, library, activities)
        suspend fun load(text: String, all: Boolean = false): Int { val p = importer.preview(importer.parse(text)); return importer.import(p, p.entries.filter { all || it.selected }.map { it.id }.toSet(), "f.json") }
    }
    @After fun close() = opened.forEach { it.close() }

    private fun library(reps: Int = 8) = """{"format":"forge-library","version":1,"title":"Test","sources":[{"id":"doc","title":"My doc"}],
      "exercises":[{"key":"bench","name":"Bench Press","primaryMuscle":"Chest","secondaryMuscles":["Triceps"]},{"key":"raise","name":"Lat Raises","primaryMuscle":"Shoulders"}],
      "workouts":[{"key":"push","name":"Push","source":{"id":"doc","location":"p. 2"},"review":["Rest not stated"],"blocks":[
        {"exercises":[{"exercise":"bench","sets":[{"count":4,"repMin":5},{"repMin":5,"toFailure":true}]}]},
        {"type":"SUPERSET","exercises":[{"exercise":"bench","sets":[{"count":3,"repMin":$reps,"repMax":12}]},{"exercise":"raise","sets":[{"count":3,"repMin":15,"repMax":20}]}]}]}],
      "programs":[{"key":"ppl","name":"PPL","mode":"ROTATING","days":[{"workout":"push"},{"label":"Rest"}]}],
      "activities":[{"key":"stretch","name":"Stretch"},{"key":"fast","name":"Fast","selectedByDefault":false}]}"""

    @Test fun importKeepsStructureAndSource() = runBlocking {
        val p = Phone(); assertEquals(3, p.load(library()))
        val plan = p.library.plan(p.library.templates.first().single().id)!!
        assertEquals("My doc, p. 2", plan.template.sourceRef); assertTrue(plan.template.notes.contains("Rest not stated"))
        assertEquals(listOf(BlockType.STRAIGHT, BlockType.SUPERSET), plan.blocks.map { it.block.type })
        assertEquals(5, plan.blocks[0].exercises[0].sets.size); assertTrue(plan.blocks[0].exercises[0].sets.last().toFailure)
        assertEquals(listOf("Bench Press", "Lat Raises"), plan.blocks[1].exercises.map { it.exercise.name })
        assertEquals(listOf("Stretch"), p.activities.activities.first().map { it.name })
    }

    @Test fun importingTwiceAddsNothing() = runBlocking {
        val p = Phone(); p.load(library())
        assertEquals(ImportStatus.UNCHANGED, p.importer.preview(p.importer.parse(library())).entries.first().status)
        assertEquals(1, p.load(library(), all = true).also { }.let { p.activities.activities.first().count { a -> a.name == "Fast" } })
        assertEquals(1, p.library.templates.first().size); assertEquals(2, p.library.exercises.first().size)
    }

    @Test fun changedFileIsOfferedButNotForcedAndHistoryIsSafe() = runBlocking {
        val p = Phone(); p.load(library()); val t = p.library.templates.first().single().id
        val s = p.workouts.start(t); val set = p.workouts.observe(s).first()!!.exercises[0].sets[0]; p.workouts.completeSet(set.copy(weight = 100.0, reps = 5)); p.workouts.finish(s)
        val before = p.workouts.observe(s).first()
        val preview = p.importer.preview(p.importer.parse(library(6))); val push = preview.entries.first()
        assertEquals(ImportStatus.CHANGED, push.status); assertFalse(push.selected)
        assertEquals(1, p.importer.import(preview, setOf(push.id), "f"))
        assertEquals(6, p.library.plan(t)!!.blocks[1].exercises[0].sets[0].repMin); assertEquals(before, p.workouts.observe(s).first())
    }

    /** A daily is a checklist activity with its own small workout. */
    @Test fun finishingADailyTicksOnlyItsActivityAndLeavesTheMainWorkout() = runBlocking {
        val text = library().replace("""{"key":"stretch","name":"Stretch"}""", """{"key":"stretch","name":"Stretch"},{"key":"d","name":"Daily","workouts":["push"]}""")
        val p = Phone(); val preview = p.importer.preview(p.importer.parse(text)); p.importer.import(preview, setOf("ACTIVITY/d"), "f")
        val daily = p.activities.activities.first().single(); val t = p.library.templates.first().single().id; assertEquals(listOf(t), daily.workouts)
        p.activities.save(Activity(name = "Strength", linkedToWorkout = true), ScheduleType.DAYS, 127, "", null)
        val s = p.workouts.start(t); p.workouts.finish(s); val session = p.workouts.session(s)!!; val items = p.activities.observeDay(p.activities.today()).first().items
        assertEquals(listOf("Daily"), Days.completedBy(session, items).map { it.activity.name })
        assertEquals(listOf("Strength"), Days.completedBy(session.copy(templateId = "other"), items).map { it.activity.name })
        assertEquals(emptyList<WorkoutSession>(), Days.mainWorkouts(listOf(session), items, "leg day")); assertEquals(1, Days.mainWorkouts(listOf(session), items, t).size)
        val extra = listOf(session.copy(templateId = "other"))
        assertEquals("a planned workout can still be started", 0, Days.mainWorkouts(extra, items, "leg day").size)
        assertEquals(1, Days.mainWorkouts(extra, items, "leg day", past = true).size); assertEquals(1, Days.mainWorkouts(extra, items, null).size)
        val e = assertThrows(TransferException::class.java) { p.importer.parse(text.replace("[\"push\"]", "[\"ghost\"]")) }; assertTrue(e.message!!.contains("unknown workout"))
    }

    @Test fun aSeasonAddedByANewerFileCountsFromTheFirstDay() = runBlocking {
        fun file(extra: String) = library().replace("""{"key":"stretch","name":"Stretch"}""", """{"key":"stretch","name":"Stretch"$extra}""")
        val p = Phone(); p.load(file("")); val a = p.activities.activities.first().single(); val today = p.activities.today()
        p.activities.toggle(a.id, today)
        // As if it had been added 9 days ago.
        p.db.activities().upsertSchedule(p.activities.scheduleFor(a.id)!!.copy(effectiveFrom = today.minusDays(9).toString()))
        val v = p.importer.preview(p.importer.parse(file(""","description":"10 sets","seasonDays":90"""))); val e = v.entries.first(); assertEquals(a.name to ImportStatus.CHANGED, e.name to e.status)
        p.importer.import(v, setOf(e.id), "f")
        val item = p.activities.observeDay(today).first().items.single { it.activity.id == a.id }
        assertEquals(10 to 90, item.season!!.day to item.season.length); assertEquals("10 sets", item.activity.description); assertEquals("the check is kept", ItemState.DONE, item.state)
        assertThrows(TransferException::class.java) { p.importer.parse(file(""","seasonDays":0""")) }; Unit
    }

    @Test fun existingExerciseIsReusedUntouched() = runBlocking {
        val p = Phone(); p.library.saveExercise(Exercise(name = "bench-press", nameKey = "", primaryMuscle = "Mine", notes = "keep"), emptyList()); p.load(library())
        assertEquals("Mine", p.library.exercises.first().single { it.nameKey == "bench press" }.primaryMuscle)
    }

    @Test fun badFilesAreRefusedWithAReason() {
        val i = Phone().importer
        fun fails(text: String, part: String) { val e = assertThrows(TransferException::class.java) { i.parse(text) }; assertTrue(e.message, e.message!!.contains(part)) }
        fails("nope", "not valid JSON"); fails("""{"format":"other","version":1}""", "not a Forge library"); fails(library().replace("\"version\":1", "\"version\":9"), "version 9")
        fails(library().replace("\"exercise\":\"raise\"", "\"exercise\":\"ghost\""), "unknown exercise"); fails(library(13), "backwards"); fails(library().replace("\"count\":4", "\"count\":0"), "out of range")
    }

    @Test fun backupRestoresExactlyAndKeepsASafetyCopy() = runBlocking {
        val a = Phone(); a.load(library(), all = true); val act = a.activities.activities.first()[0]; a.activities.toggle(act.id, a.activities.today())
        val s = a.workouts.start(a.library.templates.first().single().id); a.workouts.completeSet(a.workouts.observe(s).first()!!.exercises[0].sets[0].copy(weight = 102.5, reps = 5)); a.workouts.finish(s)
        a.db.misc().upsertMetric(BodyMetric(type = "Weight", date = "2027-01-01", value = 180.0, unit = "lb"))
        val text = a.backup.export(); val b = Phone(); val own = Activity(name = "Own"); b.activities.save(own, ScheduleType.DAYS, 127, "", null)
        b.backup.restore(b.backup.parse(text))
        assertEquals(a.backup.snapshot(), b.backup.snapshot())
        assertTrue(b.backup.newestSafetyCopy()!!.readText().contains("\"Own\""))
    }

    @Test fun brokenBackupChangesNothing() = runBlocking {
        val p = Phone(); p.load(library()); val before = p.backup.snapshot()
        val bad = p.backup.parse(p.backup.export()).let { it.copy(data = it.data.copy(exercises = emptyList())) }
        assertThrows(TransferException::class.java) { runBlocking { p.backup.restore(bad) } }
        assertEquals(before, p.backup.snapshot())
        assertThrows(TransferException::class.java) { p.backup.parse(p.backup.export2().replace("\"version\":1", "\"version\":99")) }; Unit
    }
    private fun BackupManager.export2() = runBlocking { export() }

    @Test fun libraryExportCanBeImportedElsewhere() = runBlocking {
        val a = Phone(); a.load(library()); val b = Phone(); b.load(a.importer.export())
        fun shape(t: TemplatePlan) = t.blocks.map { x -> x.block.type to x.exercises.map { e -> e.exercise.name to e.sets.map { s -> listOf(s.repMin, s.repMax, s.toFailure) } } }
        assertEquals(shape(a.library.plan(a.library.templates.first()[0].id)!!), shape(b.library.plan(b.library.templates.first()[0].id)!!))
    }

    @Test fun csvQuotesTextAndDisarmsFormulas() {
        assertEquals("\"a, \"\"b\"\"\"", Csv.cell("a, \"b\"")); assertEquals("'=SUM(A1)", Csv.cell("=SUM(A1)")); assertEquals("-5", Csv.cell(-5)); assertEquals("", Csv.cell(null))
    }

    private fun withPreset(how: String = "Press up.") = library().replace("\"primaryMuscle\":\"Chest\"", "\"primaryMuscle\":\"Chest\",\"instructions\":\"$how\",\"step\":2.5,\"stepUnit\":\"LB\"").replace("\"version\":1", "\"version\":2").trimEnd().removeSuffix("}") +
        ""","presets":[{"key":"w","name":"Winter","program":"ppl","activities":["fast"]}]}"""

    @Test fun aPresetBringsItsPartsButSwitchesNothingOn() = runBlocking {
        val p = Phone(); val v = p.importer.preview(p.importer.parse(withPreset())); assertEquals(1, p.importer.import(v, setOf("PRESET/w"), "f"))
        val preset = p.db.presets().byImportKey("w")!!; val fast = p.activities.activities.first().single()
        assertEquals("PPL", p.db.programs().program(preset.programId!!)!!.name); assertEquals(listOf(fast.id), preset.activities); assertTrue(fast.archived)
        assertEquals(0, p.activities.observeDay(p.activities.today()).first().total)
        assertEquals(2.5, p.library.exercises.first().first { it.name == "Bench Press" }.stepWeight!!, 0.0)
        PresetRepository(p.db, ProgramRepository(p.db), p.activities).switchOn(preset.id, true); assertEquals(1, p.activities.observeDay(p.activities.today()).first().total)
        assertTrue(p.importer.preview(p.importer.parse(withPreset())).entries.filter { it.id in setOf("PRESET/w", "PROGRAM/ppl", "ACTIVITY/fast") }.all { it.status == ImportStatus.UNCHANGED })
        val e = assertThrows(TransferException::class.java) { p.importer.parse(withPreset().replace("[\"fast\"]", "[\"ghost\"]")) }; assertTrue(e.message!!.contains("unknown activity"))
    }

    @Test fun howToTextFillsOnlyEmptyExercises() = runBlocking {
        val p = Phone(); p.load(library()); val v = p.importer.preview(p.importer.parse(withPreset()))
        assertTrue(v.entries.single { it.kind == ImportKind.GUIDE }.selected); p.importer.import(v, setOf("GUIDE/how-to"), "f")
        suspend fun bench() = p.library.exercises.first().first { it.name == "Bench Press" }
        assertEquals("Press up.", bench().instructions); assertTrue("nothing else was added", p.db.presets().observeAll().first().isEmpty())
        assertTrue(p.importer.preview(p.importer.parse(withPreset("Other."))).entries.none { it.kind == ImportKind.GUIDE }); assertEquals("Press up.", bench().instructions)
    }

    @Test fun anArchivedDailyStaysArchivedWhenItIsUpdated() = runBlocking {
        fun file(extra: String) = library().replace("""{"key":"stretch","name":"Stretch"}""", """{"key":"stretch","name":"Stretch"$extra}""")
        val p = Phone(); p.load(file("")); val a = p.activities.activities.first().single(); p.activities.archive(a.id)
        p.importer.import(p.importer.preview(p.importer.parse(file(""","seasonDays":90"""))), setOf("ACTIVITY/stretch"), "f")
        assertTrue(p.activities.byId(a.id)!!.archived); assertEquals(0, p.activities.observeDay(p.activities.today()).first().total)
        p.activities.restore(a.id); assertEquals(90, p.activities.scheduleFor(a.id)!!.seasonDays)
    }

    @Test fun backupsKeepPresetsAndOldBackupsStillOpen() = runBlocking {
        val a = Phone(); a.load(withPreset(), all = true); MetricRepository(a.db).saveInjury(Injury(area = "KNEE", started = "2027-01-01")); a.workouts.start(a.library.templates.first().first().id, easy = true)
        val act = a.activities.activities.first().first(); CareRepository(a.db).run { pause(PauseKind.SICK); setMinimum(a.activities.today(), act.id); saveGoal(Goal(kind = GoalKind.WEIGHT, exerciseId = a.library.exercises.first().first().id, target = 225.0, unit = WeightUnit.LB, due = "2027-06-01", created = "2027-01-01"))
            saveTest(SeasonTest(act.id, "2027-01-01", TestPoint.START, 20.0, "reps", "2027-01-01")); RecoveryPlan(name = "Shoulder", area = "SHOULDER").let { savePlan(it, listOf(RecoveryStage(planId = it.id, position = 0, templateId = a.library.templates.first().first().id))) } }
        val b = Phone(); b.backup.restore(b.backup.parse(a.backup.export())); assertEquals(a.backup.snapshot(), b.backup.snapshot()); assertEquals(1, b.db.presets().observeAll().first().size)
        val old = a.backup.export().replace(Regex(",\"(presets|injuries|pauses|minimumDays|goals|seasonTests|recoveryPlans|recoveryStages)\":\\[.*?]"), "").replace(Regex(",\"(easy|level|birthYear|favorite|hurt|full|shortTo|planId|accent|keepOn|voice|oneHanded|eveningAt|backupReminder)\":(null|true|false|\"[A-Z]*\"|[0-9]+)"), "").replace(Regex(",\"(stepWeight|stepUnit|planSets)\":(null|\"[^\"]*\"|[0-9.]+)"), "")
        assertFalse(listOf("presets", "stepWeight", "injuries", "\"easy\"", "\"level\"").any { it in old }); b.backup.restore(b.backup.parse(old)); assertTrue(b.db.presets().observeAll().first().isEmpty())
    }

    @Test fun theExampleFileInTheDocsWorks() = runBlocking {
        val p = Phone(); val file = listOf("docs/example-library.json", "../docs/example-library.json").map { java.io.File(it) }.first { it.exists() }; p.load(file.readText(), all = true)
        assertEquals(1, p.db.presets().observeAll().first().size)
    }

    @Test fun aRecoveryPlanIsImportedExportedAndChecked() = runBlocking {
        fun file(area: String = "SHOULDER", workout: String = "push") = library().replace("\"version\":1", "\"version\":3").trimEnd().removeSuffix("}") +
            ""","recovery":[{"key":"sh","name":"Shoulder comeback","area":"$area","stages":[{"workout":"$workout","sessions":4}]}]}"""
        val p = Phone(); val v = p.importer.preview(p.importer.parse(file())); assertEquals(1, p.importer.import(v, setOf("RECOVERY/sh"), "f"))
        val plan = CareRepository(p.db).recovery.first().single(); assertEquals("Push" to 4, plan.steps.single().let { it.template.name to it.stage.sessions })
        assertEquals(ImportStatus.UNCHANGED, p.importer.preview(p.importer.parse(file())).entries.single { it.kind == ImportKind.RECOVERY }.status)
        val q = Phone(); q.load(p.importer.export()); assertEquals("Shoulder comeback" to 1, CareRepository(q.db).recovery.first().single().let { it.plan.name to it.steps.size })
        assertTrue(assertThrows(TransferException::class.java) { p.importer.parse(file(area = "TAIL")) }.message!!.contains("unknown body part"))
        assertTrue(assertThrows(TransferException::class.java) { p.importer.parse(file(workout = "ghost")) }.message!!.contains("unknown workout"))
    }

    @Test fun aSubstituteListedLaterInTheFileIsKept() = runBlocking {
        val p = Phone(); p.load(library().replace("\"secondaryMuscles\":[\"Triceps\"]", "\"secondaryMuscles\":[\"Triceps\"],\"substitutes\":[\"raise\"]"))
        assertEquals(listOf("Lat Raises"), p.library.substitutes(p.library.exercises.first().first { it.name == "Bench Press" }.id).map { it.name })
    }
}
