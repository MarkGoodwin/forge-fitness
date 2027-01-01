package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.SessionExerciseDetail

/** Turns timed sets into a list of phases to run through: get ready, then go and rest for each set. */
object Countdown {
    enum class Kind { READY, GO, REST }
    /** One set. [timed] sets record [work] as their seconds. The others are reps done within a fixed interval. */
    data class Step(val setId: String, val exercise: String, val set: Int, val of: Int, val work: Int, val rest: Int, val timed: Boolean)
    data class Phase(val kind: Kind, val seconds: Int, val step: Int)

    const val READY = 10

    /**
     * The sets still to do for [chosen], or for its whole group in the order of a circuit.
     * Empty when any of them has no set length, because then there is nothing to count down.
     */
    fun steps(all: List<SessionExerciseDetail>, chosen: SessionExerciseDetail, defaultRest: Int): List<Step> {
        val rows = if (chosen.row.groupId == null) listOf(chosen) else all.filter { it.row.groupId == chosen.row.groupId && !it.row.skipped }
        val out = mutableListOf<Step>()
        for (i in 0 until (rows.maxOfOrNull { it.sets.size } ?: 0)) {
            val round = rows.filter { e -> e.sets.getOrNull(i)?.let { it.completedAt == null } == true }
            round.forEach { e ->
                val s = e.sets[i]; val seconds = (s.durationSec ?: s.planDurationSec)?.takeIf { it > 0 && e.row.tracking in setOf(Tracking.DURATION, Tracking.WEIGHT_DURATION) }
                val each = e.row.workSec != null || e.row.groupId == null || e.row.groupType == BlockType.INTERVAL || e === round.last()
                val work = seconds ?: e.row.intervalSec ?: return emptyList()
                // A fixed interval decides the rest. The exercise's own rest time is for sets without one.
                val rest = if (seconds == null) 0 else e.row.intervalSec?.let { (it - seconds).coerceAtLeast(0) } ?: e.row.restSec ?: defaultRest
                out += Step(s.id, e.row.name, i + 1, e.sets.size, work, if (each) rest else 0, seconds != null)
            }
        }
        return out
    }

    /** There is no rest after the last set. */
    fun phases(steps: List<Step>, ready: Int = READY): List<Phase> = if (steps.isEmpty()) emptyList() else buildList {
        add(Phase(Kind.READY, ready, 0))
        steps.forEachIndexed { i, s -> add(Phase(Kind.GO, s.work, i)); if (s.rest > 0 && i < steps.lastIndex) add(Phase(Kind.REST, s.rest, i + 1)) }
    }

    /** What to say as a phase starts. */
    fun words(steps: List<Step>, p: Phase): String {
        val s = steps[p.step]; val before = steps.getOrNull(p.step - 1); val last = p.step == steps.lastIndex && steps.size > 1
        val next = if (before == null || before.exercise != s.exercise) s.exercise else null
        return when (p.kind) {
            Kind.READY -> "Get ready. ${s.exercise}."
            Kind.REST -> listOfNotNull("Rest.", next?.let { "Next, $it." }, if (last) "Last set is next." else null).joinToString(" ")
            // After a rest the name has been said already.
            Kind.GO -> if (last) "Last set. Go." else if (next != null && before != null && before.rest == 0) "$next. Go." else "Go."
        }
    }

    /** How the plan reads on the button, such as "10 sets, 30 sec on and 30 off". */
    fun describe(steps: List<Step>): String {
        val sets = if (steps.size == 1) "1 set" else "${steps.size} sets"; val s = steps.first()
        if (steps.any { it.work != s.work || it.timed != s.timed }) return sets
        val rest = steps.map { it.rest }.filter { it > 0 }.distinct()
        return if (!s.timed) "$sets, one every ${s.work} sec" else "$sets, ${s.work} sec on" + if (rest.size == 1 && steps.size > 1) " and ${rest[0]} off" else ""
    }
}
