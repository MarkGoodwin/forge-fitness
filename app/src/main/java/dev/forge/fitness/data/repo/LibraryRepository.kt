package dev.forge.fitness.data.repo

import androidx.room.withTransaction
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.Levels
import dev.forge.fitness.domain.WorkoutOutline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*

data class ExercisePlan(val row: TemplateExercise, val exercise: Exercise, val sets: List<PlannedSet>)
data class BlockPlan(val block: TemplateBlock, val exercises: List<ExercisePlan>)
data class TemplatePlan(val template: WorkoutTemplate, val blocks: List<BlockPlan>) {
    /** A daily at [level], with a note on each exercise that changed. Other workouts, and the saved template, stay as they are. */
    fun at(level: Level): TemplatePlan = if (!Levels.applies(template)) this else copy(blocks = blocks.map { b ->
        BlockPlan(Levels.block(b.block, level), b.exercises.map { e ->
            e.copy(row = e.row.copy(notes = listOfNotNull(Levels.note(e.sets, b.block, level), e.row.notes.ifBlank { null }).joinToString("\n")), sets = e.sets.map { Levels.set(it, b.block, level) })
        })
    })
    /** What the level changed, one line each. */
    fun levelNotes(level: Level): List<String> = if (!Levels.applies(template)) emptyList() else blocks.flatMap { b -> b.exercises.mapNotNull { Levels.note(it.sets, b.block, level) } }.distinct()
}

/** The top of the rep range, never below its start. */
val PlannedSet.topReps: Int? get() = repMax?.let { maxOf(it, repMin ?: it) }

/** How a group is timed, such as "A set every 60 sec, within 10 min". Empty when it is not. */
fun TemplateBlock.timing(): String = listOfNotNull(intervalSec?.let { "a set every $it sec" }, timeCapSec?.let { "within ${it / 60} min" }).joinToString(", ").replaceFirstChar(Char::uppercase)

class LibraryRepository(private val db: ForgeDatabase, private val now: () -> Long = System::currentTimeMillis) {
    private val dao = db.library()
    val exercises: Flow<List<Exercise>> = dao.observeExercises()
    val muscles: Flow<List<ExerciseMuscle>> = dao.observeMuscles()
    val templates: Flow<List<WorkoutTemplate>> = dao.observeTemplates()

    /** Every workout with its exercises, for searching by muscle, equipment and time. */
    val outlines: Flow<List<WorkoutOutline>> =
        combine(combine(dao.observeTemplates(), dao.observeBlocks(), dao.observeTemplateExercises(), ::Triple), dao.observePlannedSets(), dao.observeExercises(), dao.observeMuscles()) { (templates, blocks, rows), sets, exercises, muscles ->
            val byId = exercises.associateBy { it.id }; val also = muscles.groupBy({ it.exerciseId }, { it.muscle })
            val byRow = sets.groupBy { it.templateExerciseId }; val byBlock = rows.groupBy { it.blockId }; val byTemplate = blocks.groupBy { it.templateId }
            templates.map { t -> WorkoutOutline(t, byTemplate[t.id].orEmpty().map { b -> BlockPlan(b, byBlock[b.id].orEmpty().mapNotNull { r -> byId[r.exerciseId]?.let { ExercisePlan(r, it, byRow[r.id].orEmpty()) } }) }, also) }
        }.flowOn(Dispatchers.Default)

    suspend fun setStep(id: String, amount: Double?, unit: WeightUnit) = db.withTransaction { dao.exercise(id)?.let { dao.upsertExercise(it.copy(stepWeight = amount, stepUnit = unit.takeIf { amount != null })) } }

    /** Adds how-to text where there is none. Text that is already there is never replaced. */
    suspend fun fillInstructions(byNameKey: Map<String, String>): Int = db.withTransaction {
        byNameKey.count { (key, text) -> dao.exerciseByKey(key)?.takeIf { it.instructions.isBlank() && text.isNotBlank() }?.let { dao.upsertExercise(it.copy(instructions = text)) } != null }
    }

    suspend fun setFavorite(id: String, on: Boolean) = db.withTransaction { dao.exercise(id)?.let { dao.upsertExercise(it.copy(favorite = on)) } }
    /** A hidden exercise is left out of pickers and swaps. Workouts that use it keep it. */
    suspend fun setHidden(id: String, on: Boolean) = db.withTransaction { dao.exercise(id)?.let { dao.upsertExercise(it.copy(archived = on)) } }

    suspend fun exercise(id: String) = dao.exercise(id)
    suspend fun secondaryMuscles(id: String) = dao.muscles(id)
    suspend fun substitutes(id: String): List<Exercise> = dao.substitutes(id).mapNotNull { dao.exercise(it) }

    /** Returns null, and saves nothing, if another exercise already has this name. */
    suspend fun saveExercise(exercise: Exercise, secondary: List<String>, substitutes: List<String> = emptyList()): Exercise? = db.withTransaction {
        val row = exercise.copy(name = exercise.name.trim(), nameKey = nameKey(exercise.name))
        if (row.nameKey.isEmpty() || dao.exerciseByKey(row.nameKey)?.let { it.id != row.id } == true) return@withTransaction null
        dao.upsertExercise(row)
        dao.clearMuscles(row.id)
        dao.upsertMuscles(secondary.distinct().filter { it != row.primaryMuscle }.map { ExerciseMuscle(row.id, it) })
        dao.clearSubstitutes(row.id)
        dao.upsertSubstitutes(substitutes.distinct().filter { it != row.id }.map { ExerciseSubstitution(row.id, it) })
        row
    }

    suspend fun plan(templateId: String): TemplatePlan? = db.withTransaction {
        val template = dao.template(templateId) ?: return@withTransaction null
        val rows = dao.templateExercises(templateId).groupBy { it.blockId }
        val sets = dao.plannedSets(templateId).groupBy { it.templateExerciseId }
        TemplatePlan(template, dao.blocks(templateId).map { b ->
            BlockPlan(b, rows[b.id].orEmpty().map { ExercisePlan(it, dao.exercise(it.exerciseId)!!, sets[it.id].orEmpty()) })
        })
    }

    /** Replaces the template's contents. Logged workouts hold copies, so history does not change. */
    suspend fun savePlan(plan: TemplatePlan) = db.withTransaction {
        val id = plan.template.id
        dao.upsertTemplate(plan.template.copy(updatedAt = now()))
        dao.clearBlocks(id)
        val blocks = plan.blocks.filter { it.exercises.isNotEmpty() }
        dao.insertBlocks(blocks.mapIndexed { i, b -> b.block.copy(templateId = id, position = i) })
        dao.insertTemplateExercises(blocks.flatMap { b -> b.exercises.mapIndexed { i, e -> e.row.copy(blockId = b.block.id, exerciseId = e.exercise.id, position = i) } })
        dao.insertPlannedSets(blocks.flatMap { it.exercises }.flatMap { e -> e.sets.mapIndexed { i, s -> s.copy(templateExerciseId = e.row.id, position = i, repMax = s.topReps) } })
    }

    suspend fun duplicate(templateId: String): String? {
        val plan = plan(templateId) ?: return null
        val copy = plan.template.copy(id = newId(), name = plan.template.name + " (copy)", importKey = null)
        savePlan(TemplatePlan(copy, plan.blocks.map { b ->
            BlockPlan(b.block.copy(id = newId()), b.exercises.map { e -> e.copy(row = e.row.copy(id = newId()), sets = e.sets.map { it.copy(id = newId()) }) })
        }))
        return copy.id
    }

    suspend fun deleteTemplate(id: String) = dao.deleteTemplate(id)

    companion object {
        fun nameKey(name: String) = name.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}
