package dev.forge.fitness.data.transfer

import androidx.room.withTransaction
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.*
import dev.forge.fitness.domain.Area
import dev.forge.fitness.domain.Schedules
import kotlinx.coroutines.flow.first
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import java.security.MessageDigest

// The file format is documented in IMPORT_SCHEMA.md. Keep the two in step.

@Serializable data class LibraryFile(
    val format: String = LibraryImporter.FORMAT, val version: Int = LibraryImporter.VERSION, val title: String = "",
    val sources: List<SourceDoc> = emptyList(), val exercises: List<ExerciseDto> = emptyList(), val workouts: List<WorkoutDto> = emptyList(),
    val programs: List<ProgramDto> = emptyList(), val activities: List<ActivityDto> = emptyList(), val presets: List<PresetDto> = emptyList(), val recovery: List<RecoveryDto> = emptyList(),
)
@Serializable data class SourceDoc(val id: String, val title: String, val url: String = "")
@Serializable data class SourceRef(val id: String, val location: String = "")
@Serializable data class ExerciseDto(
    val key: String, val name: String, val primaryMuscle: String, val secondaryMuscles: List<String> = emptyList(), val equipment: String = "", val category: String = "Strength",
    val tracking: Tracking = Tracking.WEIGHT_REPS, val perSide: Boolean = false, val restSec: Int? = null, val instructions: String = "", val notes: String = "", val substitutes: List<String> = emptyList(),
    /** Weight to add when every rep was done. */
    val step: Double? = null, val stepUnit: WeightUnit? = null,
)
@Serializable data class SetDto(
    val count: Int = 1, val type: SetType = SetType.WORKING, val repMin: Int? = null, val repMax: Int? = null, val toFailure: Boolean = false,
    val durationSec: Int? = null, val distanceM: Double? = null, val weight: Double? = null, val unit: WeightUnit? = null, val rpe: Double? = null,
)
@Serializable data class WorkoutExerciseDto(val exercise: String, val sets: List<SetDto> = emptyList(), val restSec: Int? = null, val notes: String = "", val progression: String = "")
@Serializable data class BlockDto(
    val type: BlockType = BlockType.STRAIGHT, val label: String = "", val rounds: Int? = null, val workSec: Int? = null, val restSec: Int? = null, val intervalSec: Int? = null,
    val timeCapSec: Int? = null, val notes: String = "", val exercises: List<WorkoutExerciseDto>,
)
@Serializable data class WorkoutDto(val key: String, val name: String, val category: String = "Strength", val notes: String = "", val source: SourceRef? = null, val review: List<String> = emptyList(), val blocks: List<BlockDto>)
@Serializable data class ProgramDayDto(val workout: String? = null, val label: String = "")
@Serializable data class ProgramDto(
    val key: String, val name: String, val description: String = "", val mode: ProgramMode = ProgramMode.WEEKLY, val lengthDays: Int? = null,
    val source: SourceRef? = null, val review: List<String> = emptyList(), val days: List<ProgramDayDto>,
)
@Serializable data class ActivityDto(
    val key: String, val name: String, val description: String = "", val category: String = "General", val icon: String = "check", val tracking: ActivityTracking = ActivityTracking.BOOLEAN,
    val unit: String = "", val target: Double? = null, val increment: Double = 1.0, val days: List<Int> = (1..7).toList(), val widgetLabel: String = "",
    val source: SourceRef? = null, val review: List<String> = emptyList(), val selectedByDefault: Boolean = true,
    /** Workout keys. Finishing any of them completes the activity. */
    val workouts: List<String> = emptyList(),
    /** Runs for this many days, then stops being scheduled. */
    val seasonDays: Int? = null,
)

/** A program and up to three activities that are switched on together. */
@Serializable data class PresetDto(val key: String, val name: String, val description: String = "", val program: String? = null, val activities: List<String> = emptyList())

/** One step of a recovery plan. */
@Serializable data class RecoveryStageDto(val workout: String, val sessions: Int = 3, val notes: String = "")
/** Light work for an injury that builds back up. [area] is one of the names in IMPORT_SCHEMA.md, such as SHOULDER. */
@Serializable data class RecoveryDto(val key: String, val name: String, val area: String, val notes: String = "", val stages: List<RecoveryStageDto>)

/** GUIDE is one entry for all how-to text that is missing on this phone. */
enum class ImportKind { WORKOUT, PROGRAM, ACTIVITY, PRESET, RECOVERY, GUIDE }
enum class ImportStatus { NEW, CHANGED, UNCHANGED }
data class ImportEntry(
    val kind: ImportKind, val key: String, val name: String, val detail: String, val lines: List<String>, val review: List<String>, val source: String,
    val status: ImportStatus, val selected: Boolean, internal val hash: String, internal val localId: String?,
) { val id get() = "$kind/$key" }
data class ImportPreview(val file: LibraryFile, val entries: List<ImportEntry>, val newExercises: Int, val reusedExercises: Int)

class LibraryImporter(private val db: ForgeDatabase, private val library: LibraryRepository, private val activities: ActivityRepository) {

    fun parse(text: String): LibraryFile {
        val root = try { json.parseToJsonElement(text) as? JsonObject } catch (_: SerializationException) { null } ?: throw TransferException("This file is not valid JSON.")
        if ((root["format"] as? JsonPrimitive)?.contentOrNull != FORMAT) throw TransferException("This is not a Forge library file.")
        val version = (root["version"] as? JsonPrimitive)?.intOrNull ?: throw TransferException("The file has no version number.")
        if (version !in 1..VERSION) throw TransferException("This file uses library version $version. This app reads up to version $VERSION.")
        val file = try { json.decodeFromJsonElement<LibraryFile>(root) } catch (e: IllegalArgumentException) { throw TransferException("The file does not match the library format: ${e.message?.lineSequence()?.first()}") }
        val problems = validate(file)
        if (problems.isNotEmpty()) throw TransferException("The file has ${problems.size} ${if (problems.size == 1) "problem" else "problems"}:\n" + problems.take(5).joinToString("\n"))
        return file
    }

    private fun text(f: LibraryFile, s: SourceRef?) = s?.let { r -> listOfNotNull(f.sources.find { it.id == r.id }?.title ?: r.id, r.location.ifBlank { null }).joinToString(", ") }.orEmpty()

    suspend fun preview(f: LibraryFile): ImportPreview {
        val names = f.exercises.associate { it.key to it.name }
        val dao = db.misc()
        suspend fun entry(kind: ImportKind, key: String, name: String, detail: String, lines: List<String>, review: List<String>, source: SourceRef?, hash: String, localId: String?, default: Boolean = true): ImportEntry {
            val last = dao.lastImport(kind.name, key)
            val status = when { localId == null -> ImportStatus.NEW; last?.contentHash == hash -> ImportStatus.UNCHANGED; else -> ImportStatus.CHANGED }
            return ImportEntry(kind, key, name, detail, lines, review, text(f, source), status, status == ImportStatus.NEW && default, hash, localId)
        }
        val entries = f.workouts.map { w ->
            val lines = w.blocks.flatMap { b ->
                val head = if (b.type == BlockType.STRAIGHT && b.label.isBlank()) emptyList() else listOf(listOfNotNull(b.label.ifBlank { b.type.name.lowercase().replaceFirstChar(Char::uppercase) }, b.rounds?.let { "$it rounds" }).joinToString(", "))
                head + b.exercises.map { e -> "${names[e.exercise]}: ${describe(e.sets)}" }
            }
            // Exercise names are part of the hash because the workout shows them.
            entry(ImportKind.WORKOUT, w.key, w.name, count(w.blocks.sumOf { it.exercises.size }, "exercise"), lines, w.review, w.source, hash(json.encodeToString(w) + w.blocks.flatMap { it.exercises }.map { names[it.exercise] }), db.library().templateByImportKey(w.key)?.id)
        } + f.programs.map { p ->
            val workouts = f.workouts.associateBy { it.key }
            entry(ImportKind.PROGRAM, p.key, p.name, "${count(p.days.count { it.workout != null }, "workout")} per ${if (p.mode == ProgramMode.WEEKLY) "week" else "${p.days.size}-day cycle"}",
                p.days.mapIndexed { i, d -> "${if (p.mode == ProgramMode.WEEKLY) java.time.DayOfWeek.of(i + 1).name.lowercase().replaceFirstChar(Char::uppercase) else "Day ${i + 1}"}: ${d.workout?.let { workouts[it]?.name } ?: d.label.ifBlank { "Rest" }}" },
                p.review, p.source, hash(json.encodeToString(p)), db.programs().programByImportKey(p.key)?.id)
        } + f.activities.map { a ->
            entry(ImportKind.ACTIVITY, a.key, a.name, a.target?.let { "${if (it % 1 == 0.0) it.toLong() else it} ${a.unit}" }.orEmpty(), (listOf(a.description) + a.workouts.take(1).map { k -> "Opens: ${f.workouts.first { it.key == k }.name}" }).filter { it.isNotBlank() }, a.review, a.source, hash(json.encodeToString(a)), db.activities().byImportKey(a.key)?.id, a.selectedByDefault)
        } + f.presets.map { p ->
            val parts = listOfNotNull(p.program?.let { k -> f.programs.first { it.key == k }.name }) + p.activities.map { k -> f.activities.first { it.key == k }.name }
            entry(ImportKind.PRESET, p.key, p.name, parts.joinToString(" · "), listOf(p.description, "Adding it switches nothing on.").filter { it.isNotBlank() }, emptyList(), null, hash(json.encodeToString(p)), db.presets().byImportKey(p.key)?.id)
        } + f.recovery.map { r ->
            entry(ImportKind.RECOVERY, r.key, r.name, "${Area.of(r.area)!!.label} · ${count(r.stages.size, "step")}",
                listOf(r.notes).filter { it.isNotBlank() } + r.stages.mapIndexed { i, s -> "Step ${i + 1}: ${f.workouts.first { it.key == s.workout }.name}, ${count(s.sessions, "time")}" }, emptyList(), null, hash(json.encodeToString(r)), db.care().planByImportKey(r.key)?.id)
        } + listOfNotNull(missing(f).size.takeIf { it > 0 }?.let { n ->
            ImportEntry(ImportKind.GUIDE, "how-to", "How-to text for ${count(n, "exercise")}", "Only for exercises that have none", emptyList(), emptyList(), "", ImportStatus.NEW, true, "", null)
        })
        val reused = f.exercises.count { db.library().exerciseByKey(LibraryRepository.nameKey(it.name)) != null }
        // Changed entries come first, because they are only replaced if they are picked.
        return ImportPreview(f, entries.sortedBy { it.status != ImportStatus.CHANGED }, f.exercises.size - reused, reused)
    }

    /** How-to text in the file for exercises that are on this phone without any, by name key. */
    private suspend fun missing(f: LibraryFile): Map<String, String> = f.exercises.filter { it.instructions.isNotBlank() }.associate { LibraryRepository.nameKey(it.name) to it.instructions }
        .filterKeys { db.library().exerciseByKey(it)?.instructions?.isBlank() == true }

    /**
     * Adds the chosen entries. Existing exercises are reused and never overwritten. A chosen "changed"
     * entry replaces the earlier import. Logged workouts are never touched. All or nothing.
     */
    suspend fun import(preview: ImportPreview, selected: Set<String>, fileName: String): Int = db.withTransaction {
        val f = preview.file
        val chosen = preview.entries.filter { it.id in selected && it.status != ImportStatus.UNCHANGED }
        if (chosen.isEmpty()) return@withTransaction 0
        val byId = preview.entries.associateBy { it.id }
        val batch = ImportBatch(fileName = fileName, schemaVersion = f.version, importedAt = System.currentTimeMillis())
        db.misc().insertBatch(batch)
        val done = mutableListOf<ImportItem>()
        val dtos = f.exercises.associateBy { it.key }
        val exercises = mutableMapOf<String, Exercise>()
        val added = mutableListOf<Pair<Exercise, ExerciseDto>>()
        suspend fun exercise(key: String): Exercise = exercises.getOrPut(key) {
            val d = dtos.getValue(key)
            db.library().exerciseByKey(LibraryRepository.nameKey(d.name)) ?: library.saveExercise(
                Exercise(name = d.name, nameKey = "", primaryMuscle = d.primaryMuscle, equipment = d.equipment, category = d.category, instructions = d.instructions, notes = d.notes, defaultRestSec = d.restSec, tracking = d.tracking, perSide = d.perSide, sourceRef = f.title, stepWeight = d.step, stepUnit = d.stepUnit),
                d.secondaryMuscles)!!.also { added += it to d }
        }
        val workouts = mutableMapOf<String, String>()
        suspend fun workout(key: String): String = workouts.getOrPut(key) {
            val e = byId.getValue("${ImportKind.WORKOUT}/$key")
            // A program or activity brings its workouts along, but only replaces a changed one if that was chosen too.
            if (e.localId != null && e.id !in selected || e.status == ImportStatus.UNCHANGED) return@getOrPut e.localId!!
            val w = f.workouts.first { it.key == key }
            val id = e.localId ?: newId()
            val notes = (listOf(w.notes) + w.review.map { "To review: $it" }).filter { it.isNotBlank() }.joinToString("\n")
            library.savePlan(TemplatePlan(WorkoutTemplate(id, w.name, w.category, notes, importKey = key, sourceRef = e.source), w.blocks.map { b ->
                val block = TemplateBlock(templateId = id, position = 0, type = b.type, label = b.label, rounds = b.rounds, workSec = b.workSec, restSec = b.restSec, intervalSec = b.intervalSec, timeCapSec = b.timeCapSec, notes = b.notes)
                BlockPlan(block, b.exercises.map { x ->
                    val row = TemplateExercise(blockId = block.id, exerciseId = "", position = 0, restSec = x.restSec, notes = x.notes, progression = x.progression)
                    ExercisePlan(row, exercise(x.exercise), x.sets.flatMap { s -> List(s.count) { PlannedSet(templateExerciseId = row.id, position = 0, type = s.type, repMin = s.repMin, repMax = s.repMax, toFailure = s.toFailure, durationSec = s.durationSec, distanceM = s.distanceM, weight = s.weight, unit = s.unit, rpe = s.rpe) } })
                })
            }))
            done += ImportItem(batchId = batch.id, kind = e.kind.name, importKey = key, localId = id, contentHash = e.hash)
            id
        }
        chosen.filter { it.kind == ImportKind.WORKOUT }.forEach { workout(it.key) }
        // Returns the local id. A preset brings its program and activities along, but never replaces a changed one.
        suspend fun program(key: String): String {
            val e = byId.getValue("${ImportKind.PROGRAM}/$key")
            if (e.localId != null && e.id !in selected || e.status == ImportStatus.UNCHANGED) return e.localId!!
            done.firstOrNull { it.kind == e.kind.name && it.importKey == key }?.let { return it.localId }
            val p = f.programs.first { it.key == key }
            val old = e.localId?.let { db.programs().program(it) }
            val description = (listOf(p.description) + p.review.map { "To review: $it" }).filter { it.isNotBlank() }.joinToString("\n")
            val row = (old ?: Program(name = "")).copy(name = p.name, description = description, mode = p.mode, lengthDays = p.lengthDays, importKey = p.key, sourceRef = e.source)
            db.programs().upsertProgram(row); db.programs().clearDays(row.id)
            db.programs().insertDays(p.days.mapIndexed { i, d -> ProgramDay(programId = row.id, dayIndex = i, templateId = d.workout?.let { workout(it) }, label = d.label) })
            done += ImportItem(batchId = batch.id, kind = e.kind.name, importKey = e.key, localId = row.id, contentHash = e.hash)
            return row.id
        }
        // An activity that only comes along with a preset stays off the checklist until the preset is switched on.
        suspend fun activity(key: String): String {
            val e = byId.getValue("${ImportKind.ACTIVITY}/$key")
            if (e.localId != null && e.id !in selected || e.status == ImportStatus.UNCHANGED) return e.localId!!
            done.firstOrNull { it.kind == e.kind.name && it.importKey == key }?.let { return it.localId }
            val a = f.activities.first { it.key == key }
            val old = e.localId?.let { activities.byId(it) }
            val row = (old ?: Activity(name = "", icon = a.icon, widgetLabel = a.widgetLabel)).copy(name = a.name, description = a.description, category = a.category, tracking = a.tracking, unitLabel = a.unit, increment = a.increment, importKey = a.key, workoutIds = a.workouts.map { workout(it) }.joinToString(" "))
            val days = a.days.fold(0) { m, d -> m or (1 shl (d - 1)) }
            // An archived one gets the new text but stays archived, with the new schedule ready for when it is restored.
            if (old?.archived == true || e.id !in selected) activities.addStopped(row, days, a.target, a.seasonDays)
            else activities.save(row, ScheduleType.DAYS, days, "", a.target, a.seasonDays, old?.let { activities.firstDay(it.id) })
            done += ImportItem(batchId = batch.id, kind = e.kind.name, importKey = e.key, localId = row.id, contentHash = e.hash)
            return row.id
        }
        chosen.filter { it.kind == ImportKind.PROGRAM }.forEach { program(it.key) }
        chosen.filter { it.kind == ImportKind.ACTIVITY }.forEach { activity(it.key) }
        chosen.filter { it.kind == ImportKind.PRESET }.forEach { e ->
            val p = f.presets.first { it.key == e.key }
            val row = (e.localId?.let { db.presets().byId(it) } ?: Preset(name = "")).copy(name = p.name, description = p.description, programId = p.program?.let { program(it) }, activityIds = p.activities.map { activity(it) }.joinToString(" "), importKey = p.key)
            db.presets().upsert(row)
            done += ImportItem(batchId = batch.id, kind = e.kind.name, importKey = e.key, localId = row.id, contentHash = e.hash)
        }
        chosen.filter { it.kind == ImportKind.RECOVERY }.forEach { e ->
            val r = f.recovery.first { it.key == e.key }; val id = e.localId ?: newId()
            val care = CareRepository(db)
            care.savePlan(RecoveryPlan(id, r.name, r.area, r.notes, r.key), r.stages.map { RecoveryStage(planId = id, position = 0, templateId = workout(it.workout), sessions = it.sessions, notes = it.notes) })
            done += ImportItem(batchId = batch.id, kind = e.kind.name, importKey = e.key, localId = id, contentHash = e.hash)
        }
        // Last, so a substitute that came later in the file is found too.
        added.forEach { (e, d) -> db.library().upsertSubstitutes(d.substitutes.mapNotNull { db.library().exerciseByKey(LibraryRepository.nameKey(dtos.getValue(it).name))?.id }.distinct().filter { it != e.id }.map { ExerciseSubstitution(e.id, it) }) }
        val guide = chosen.any { it.kind == ImportKind.GUIDE }
        if (guide) library.fillInstructions(missing(f))
        db.misc().insertItems(done)
        // Only what was asked for is counted, not what came along with it.
        chosen.size
    }

    /** The whole library in the same format, so it can be imported on another phone. */
    suspend fun export(): String {
        val exercises = library.exercises.first(); val templates = library.templates.first()
        fun key(t: WorkoutTemplate) = t.importKey ?: "local-${t.id}"
        val byId = templates.associateBy { it.id }
        return json.encodeToString(LibraryFile(
            title = "Forge library export",
            exercises = exercises.map { e -> ExerciseDto(e.id, e.name, e.primaryMuscle, library.secondaryMuscles(e.id), e.equipment, e.category, e.tracking, e.perSide, e.defaultRestSec, e.instructions, e.notes, library.substitutes(e.id).map { it.id }, e.stepWeight, e.stepUnit) },
            workouts = templates.mapNotNull { library.plan(it.id) }.filter { it.blocks.isNotEmpty() }.map { p -> WorkoutDto(key(p.template), p.template.name, p.template.category, p.template.notes, blocks = p.blocks.map { b -> with(b.block) {
                BlockDto(type, label, rounds, workSec, restSec, intervalSec, timeCapSec, notes, b.exercises.map { e -> WorkoutExerciseDto(e.exercise.id, e.sets.map { SetDto(1, it.type, it.repMin, it.repMax, it.toFailure, it.durationSec, it.distanceM, it.weight, it.unit, it.rpe) }, e.row.restSec, e.row.notes, e.row.progression) }) } }) },
            programs = db.programs().observePrograms().first().mapNotNull { p ->
                val days = db.programs().days(p.id).associateBy { it.dayIndex }
                val size = if (p.mode == ProgramMode.WEEKLY) 7 else (days.keys.maxOrNull() ?: return@mapNotNull null) + 1
                ProgramDto(p.importKey ?: "local-${p.id}", p.name, p.description, p.mode, p.lengthDays, days = List(size) { i -> ProgramDayDto(days[i]?.templateId?.let { byId[it] }?.takeIf { library.plan(it.id)?.blocks?.isNotEmpty() == true }?.let(::key), days[i]?.label.orEmpty()) })
            },
            recovery = CareRepository(db).recovery.first().mapNotNull { r ->
                val steps = r.steps.filter { library.plan(it.template.id)?.blocks?.isNotEmpty() == true }
                if (steps.isEmpty()) null else RecoveryDto(r.plan.importKey ?: "local-${r.plan.id}", r.plan.name, r.plan.area, r.plan.notes, steps.map { RecoveryStageDto(key(it.template), it.stage.sessions, it.stage.notes) })
            },
        ))
    }

    companion object {
        const val FORMAT = "forge-library"
        /** 2 added presets and weight steps, and 3 added recovery plans. Older files still work. */
        const val VERSION = 3
        val json = Json { prettyPrint = true; encodeDefaults = true }
        private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        fun describe(s: PlanLike): String {
            val amount = listOfNotNull(
                when { s.repMin == null && s.toFailure -> "to failure"; s.repMin == null -> null; s.toFailure -> "${s.repMin}+"; s.repMax != null && s.repMax != s.repMin -> "${s.repMin}–${s.repMax}"; else -> "${s.repMin}" }?.let { if (s.durationSec == null && s.repMin != null) "$it reps" else it },
                s.durationSec?.let { if (it % 60 == 0) "${it / 60} min" else "$it sec" }, s.distanceM?.let { "${if (it % 1 == 0.0) it.toLong() else it} m" },
            ).joinToString(" + ")
            return listOfNotNull(amount.ifBlank { null }, s.rpe?.let { "RPE ${if (it % 1 == 0.0) it.toInt() else it}" }, if (s.type == SetType.WORKING) null else if (s.type == SetType.WARMUP) "warm-up" else "drop").joinToString(", ")
        }
        private fun describe(sets: List<SetDto>) = sets.joinToString("; ") { s -> val d = describe(PlanLike(s.type, s.repMin, s.repMax, s.toFailure, s.durationSec, s.distanceM, s.rpe)); if (d.isBlank()) "${s.count} sets" else "${s.count} × $d" }.ifBlank { "sets not stated" }

        fun validate(f: LibraryFile): List<String> = buildList {
            fun unique(what: String, keys: List<String>) { if (keys.any { it.isBlank() }) add("A $what has no key."); keys.groupingBy { it }.eachCount().filter { it.value > 1 }.keys.forEach { add("Two ${what}s use the key \"$it\".") } }
            unique("exercise", f.exercises.map { it.key }); unique("workout", f.workouts.map { it.key }); unique("program", f.programs.map { it.key }); unique("activity", f.activities.map { it.key }); unique("preset", f.presets.map { it.key }); unique("recovery plan", f.recovery.map { it.key })
            f.exercises.groupBy { LibraryRepository.nameKey(it.name) }.forEach { (k, v) -> if (k.isBlank()) add("An exercise has no name.") else if (v.size > 1) add("\"${v[0].name}\" is listed ${v.size} times.") }
            val ex = f.exercises.map { it.key }.toSet(); val wk = f.workouts.map { it.key }.toSet(); val src = f.sources.map { it.id }.toSet()
            f.exercises.forEach { e -> e.substitutes.filter { it !in ex }.forEach { add("${e.name}: unknown substitute \"$it\".") } }
            f.workouts.forEach { w ->
                if (w.name.isBlank()) add("Workout \"${w.key}\" has no name.")
                if (w.blocks.none { it.exercises.isNotEmpty() }) add("${w.name}: has no exercises.")
                if (w.source != null && w.source.id !in src) add("${w.name}: unknown source \"${w.source.id}\".")
                w.blocks.forEach { b ->
                    if (listOf(b.rounds, b.workSec, b.intervalSec, b.timeCapSec).any { it != null && it <= 0 } || (b.restSec ?: 0) < 0) add("${w.name}: a block has a zero or negative time or round count.")
                    b.exercises.forEach { e ->
                        if (e.exercise !in ex) add("${w.name}: unknown exercise \"${e.exercise}\".")
                        e.sets.forEach { s ->
                            if (s.count !in 1..50) add("${w.name}: set count ${s.count} is out of range.")
                            if (s.repMin != null && s.repMax != null && s.repMin > s.repMax) add("${w.name}: rep range ${s.repMin}–${s.repMax} is backwards.")
                            if (listOf(s.repMin, s.repMax, s.durationSec).any { it != null && it <= 0 } || listOf(s.distanceM, s.weight).any { it != null && it < 0 }) add("${w.name}: a set has a zero or negative value.")
                            if (s.rpe != null && s.rpe !in 1.0..10.0) add("${w.name}: RPE ${s.rpe} is not between 1 and 10.")
                        }
                    }
                }
            }
            f.programs.forEach { p ->
                if (p.days.isEmpty() || p.mode == ProgramMode.WEEKLY && p.days.size != 7) add("${p.name}: a weekly program needs exactly 7 days, and a rotation needs at least 1.")
                p.days.mapNotNull { it.workout }.filter { it !in wk }.forEach { add("${p.name}: unknown workout \"$it\".") }
            }
            val pr = f.programs.map { it.key }.toSet(); val ac = f.activities.map { it.key }.toSet()
            f.exercises.filter { (it.step ?: 1.0) <= 0 }.forEach { add("${it.name}: the weight step must be above zero.") }
            f.presets.forEach { p ->
                if (p.name.isBlank()) add("A preset has no name.")
                if (p.program == null && p.activities.isEmpty()) add("${p.name}: a preset needs a program or an activity.")
                if (p.activities.size > PresetRepository.MAX_DAILIES) add("${p.name}: a preset can have up to ${PresetRepository.MAX_DAILIES} activities.")
                if (p.program != null && p.program !in pr) add("${p.name}: unknown program \"${p.program}\".")
                p.activities.filter { it !in ac }.forEach { add("${p.name}: unknown activity \"$it\".") }
            }
            f.recovery.forEach { r ->
                if (r.name.isBlank()) add("A recovery plan has no name.")
                if (Area.of(r.area) == null) add("${r.name}: unknown body part \"${r.area}\".")
                if (r.stages.isEmpty()) add("${r.name}: a recovery plan needs at least one step.")
                r.stages.forEach { if (it.workout !in wk) add("${r.name}: unknown workout \"${it.workout}\"."); if (it.sessions !in 1..100) add("${r.name}: a step needs 1 to 100 workouts.") }
            }
            f.activities.forEach { a -> a.workouts.filter { it !in wk }.forEach { add("${a.name}: unknown workout \"$it\".") }; if (a.name.isBlank()) add("An activity has no name."); if (a.days.isEmpty() || a.days.any { it !in 1..7 }) add("${a.name}: days must be 1 (Monday) to 7 (Sunday)."); if (a.increment <= 0 || (a.target ?: 1.0) <= 0 || (a.seasonDays ?: 1) <= 0) add("${a.name}: target, increment and season length must be above zero.") }
        }
    }
}

/** The parts of a planned set that get shown as text. */
data class PlanLike(val type: SetType, val repMin: Int?, val repMax: Int?, val toFailure: Boolean, val durationSec: Int?, val distanceM: Double?, val rpe: Double?)

internal fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"
