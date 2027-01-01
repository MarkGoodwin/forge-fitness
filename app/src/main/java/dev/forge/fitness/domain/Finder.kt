package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.BlockPlan
import kotlin.math.roundToInt

/** A workout with what is needed to search it. [also] holds the secondary muscles of each exercise id. */
class WorkoutOutline(val template: WorkoutTemplate, val blocks: List<BlockPlan>, private val also: Map<String, List<String>>) {
    val exercises = blocks.flatMap { it.exercises }.map { it.exercise }.distinctBy { it.id }
    val muscles = exercises.map { it.primaryMuscle }.toSet()
    fun mainly(muscle: String) = exercises.filter { it.primaryMuscle == muscle }
    fun partly(muscle: String) = exercises.filter { it.primaryMuscle != muscle && muscle in also[it.id].orEmpty() }
    fun minutes(defaultRest: Int) = Finder.minutes(blocks, defaultRest)
}

object Finder {
    const val NOTHING = "No equipment"
    /** A weighted exercise that does not say what it uses. Any kind of weight will do. */
    private const val SOME_WEIGHT = "*"

    fun needs(e: Exercise): String? = e.equipment.ifBlank { if (e.tracking == Tracking.WEIGHT_REPS || e.tracking == Tracking.WEIGHT_DURATION) SOME_WEIGHT else null }

    /** True if every exercise can be done with [have]. An empty [have] means the user did not choose. */
    fun possible(w: WorkoutOutline, have: Set<String>): Boolean {
        val real = have - NOTHING
        return have.isEmpty() || w.exercises.mapNotNull(::needs).all { if (it == SOME_WEIGHT) real.isNotEmpty() else it in real }
    }

    private fun work(e: Exercise, s: PlannedSet): Int {
        val once = s.durationSec ?: s.distanceM?.let { (it * 1.8).roundToInt() } ?: (s.repMax ?: s.repMin)?.let { it * if (it > 30) 2 else 3 } ?: 40
        return if (e.perSide) once * 2 else once
    }

    /** A rough length: about 3 seconds a rep, the rest times, and a minute to change stations. */
    fun minutes(blocks: List<BlockPlan>, defaultRest: Int): Int {
        val m = (seconds(blocks, defaultRest) / 60.0).roundToInt().coerceAtLeast(1)
        return if (m <= 10) m else (m / 5.0).roundToInt() * 5
    }

    /**
     * The same workout cut to about [minutes]. Sets go first, from whichever exercise has the most, down to two each.
     * Volume work with a weight, such as 10 sets of 10, keeps enough sets to still count as that, or its next weight would be worked out from the wrong history.
     * Then the last exercises go, down to two groups, and then second sets. Warm-ups stay. The first exercises matter most, so they stay longest.
     */
    fun shorten(blocks: List<BlockPlan>, minutes: Int, defaultRest: Int): List<BlockPlan> {
        val limit = minutes * 60 + 30
        var now = blocks.filter { it.exercises.isNotEmpty() }
        fun working(b: BlockPlan) = b.exercises.maxOf { e -> e.sets.count { it.type == SetType.WORKING }.let { n -> if (e.sets.size <= 1) maxOf(n, b.block.rounds ?: 1) else n } }
        fun volume(b: BlockPlan) = working(b) == Progression.MANY + 1 && b.exercises.any { it.exercise.tracking == Tracking.WEIGHT_REPS }
        fun trim(above: Int): Boolean {
            val i = now.indices.filter { now[it].block.timeCapSec == null && working(now[it]) > above && !volume(now[it]) }.maxWithOrNull(compareBy({ working(now[it]) }, { it })) ?: return false
            val b = now[i]; val n = working(b)
            now = now.toMutableList().also { list -> list[i] = BlockPlan(b.block.copy(rounds = b.block.rounds?.let { minOf(it, n - 1) }), b.exercises.map { e ->
                val last = e.sets.indexOfLast { it.type == SetType.WORKING }
                if (e.sets.size > 1 && e.sets.count { it.type == SetType.WORKING } == n) e.copy(sets = e.sets.filterIndexed { x, _ -> x != last }) else e
            }) }
            return true
        }
        while (seconds(now, defaultRest) > limit) {
            if (trim(2)) continue
            if (now.size > 2) { now = now.dropLast(1); continue }
            if (trim(1)) continue
            if (now.size > 1) now = now.dropLast(1) else break
        }
        return now
    }

    private fun seconds(blocks: List<BlockPlan>, defaultRest: Int): Int =
        blocks.filter { it.exercises.isNotEmpty() }.sumOf { b ->
            val rounds = b.block.rounds ?: 1
            val sets = b.exercises.map { e -> e to e.sets.ifEmpty { listOf(PlannedSet(templateExerciseId = e.row.id, position = 0)) }.let { if (it.size == 1 && rounds > 1) List(rounds) { _ -> it[0] } else it } }
            val most = sets.maxOf { it.second.size }
            b.block.timeCapSec ?: b.block.intervalSec?.let { it * most } ?: run {
                val rest = b.exercises.maxOf { e -> e.row.restSec ?: b.block.restSec ?: e.exercise.defaultRestSec ?: defaultRest }
                sets.sumOf { (e, all) -> all.sumOf { work(e.exercise, it) } } + rest * (most - 1)
            }
        } + 60 * (blocks.size - 1).coerceAtLeast(0)
}

/** Workouts that are listed together under one heading. */
data class WorkoutGroup(val title: String, val templates: List<WorkoutTemplate>)

object Groups {
    /**
     * The current program's workouts first, then the dailies, then the other categories by size.
     * Every workout is in exactly one group.
     */
    fun of(templates: List<WorkoutTemplate>, programName: String? = null, inProgram: Set<String> = emptySet()): List<WorkoutGroup> {
        val (mine, others) = templates.partition { programName != null && it.id in inProgram }; val (daily, rest) = others.partition(Levels::applies)
        val taken = mine.map { it.category.trim().lowercase() }.toSet()
        val more = rest.groupBy { it.category.trim().lowercase() }.entries.sortedWith(compareByDescending<Map.Entry<String, List<WorkoutTemplate>>> { it.value.size }.thenBy { it.key })
            .map { (key, all) -> WorkoutGroup(if (key.isEmpty()) "Other" else if (key in taken) "More $key" else all.first().category.trim(), all) }
        return (listOf(WorkoutGroup("In $programName", mine), WorkoutGroup("Dailies", daily)) + more).filter { it.templates.isNotEmpty() }
    }
}
