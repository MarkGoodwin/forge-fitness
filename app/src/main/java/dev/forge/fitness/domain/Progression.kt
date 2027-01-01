package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import kotlin.math.abs
import kotlin.math.floor

/** One past workout's sets of one exercise. [planned] is [Progression.plan] as it was when the workout ended. */
data class PastLift(val sessionId: String, val sets: List<LoggedSet>, val planned: String = "", val date: String = "")

/** What is needed to suggest weights for an exercise. History is newest first. [sore] means a set hurt in an easier workout since then. */
data class Lift(val exercise: Exercise?, val history: List<PastLift>, val care: Care = Care(), val profile: Profile = Profile(), val sore: Boolean = false)

/**
 * Suggests the next weight from earlier workouts.
 * - Every rep done: one step up. In a range such as 8 to 12, reps go up first, and the weight once every set reaches 12.
 * - Reps missed: same weight. Missed [MISSES] workouts in a row at that weight: about 10% down.
 * - A set marked as hurting: same weight, even when every rep was done.
 * - Active injury: the exercise starts skipped. If you do it anyway, about 20% lighter than before, then no higher until it has healed.
 * - Healed injury: the first workout back is about 20% lighter.
 * - Healed injury, or age [Profile.OLDER] and up: half the step, and down after [CAREFUL_MISSES] misses.
 * Each rep target is judged on its own, so a 5-rep weight is never suggested for 12 reps.
 */
object Progression {
    const val MISSES = 3
    const val CAREFUL_MISSES = 2
    private const val DROP = 0.9
    private const val EASE = 0.8
    private const val EPS = 1e-6
    /** More sets than this is volume work, such as 10 sets of 10, which needs a lighter weight than 3 sets of 10. */
    const val MANY = 7

    data class Target(val min: Int, val max: Int, val many: Boolean)
    enum class Reason { UP, REPS, HOLD, LOWERED, DELOAD, ESTIMATE, EASED, STEADY, RETURN, FIRST, HURT }
    /** Guesses, rather than the next step from a record. */
    val guesses = setOf(Reason.ESTIMATE, Reason.FIRST)
    /** [weights] and [reps] have one value per set. [from] is the weight the advice is based on, in the same unit. */
    data class Advice(val target: Target, val reason: Reason, val weights: List<Double>, val reps: List<Int>, val unit: WeightUnit, val from: Double, val fromReps: Int? = null, val step: Double = 0.0, val misses: Int = 0)

    /** A range entered backwards, such as 12 to 8, counts as its first number. */
    private fun key(s: LoggedSet): Pair<Int, Int>? = s.planRepMin?.takeIf { s.type == SetType.WORKING }?.let { it to maxOf(it, s.planRepMax ?: it) }

    /** Working sets by rep target, in the order they are done. */
    fun targets(sets: List<LoggedSet>): Map<Target, List<LoggedSet>> =
        sets.filter { key(it) != null }.groupBy { key(it)!! }.entries.associate { (k, v) -> Target(k.first, k.second, v.size > MANY) to v }

    /** How many sets each rep target had, such as "5-5:5 8-12:3". Kept when a workout ends, because unfinished sets are dropped. */
    fun plan(sets: List<LoggedSet>): String = targets(sets).entries.joinToString(" ") { (t, v) -> "${t.min}-${t.max}:${v.size}" }

    private fun planned(text: String, t: Target): Int? = text.split(' ').firstOrNull { it.startsWith("${t.min}-${t.max}:") }?.substringAfter(':')?.toIntOrNull()

    fun grid(unit: WeightUnit) = if (unit == WeightUnit.LB) 5.0 else 2.5

    fun bar(unit: WeightUnit) = if (unit == WeightUnit.LB) 45.0 else 20.0

    /** About 20% less, in weights you can load. A barbell never goes below the empty bar. */
    fun lighter(w: Double, unit: WeightUnit, e: Exercise?): Double {
        val g = grid(unit); val floor = if (e?.equipment.equals("barbell", true)) bar(unit) else g
        return round(w * EASE, g).let { if (it < w - EPS) it else w - g }.coerceAtLeast(minOf(w, floor))
    }

    /** Barbell squats and deadlifts move up faster than everything else. */
    fun defaultStep(e: Exercise?, unit: WeightUnit): Double {
        val big = e != null && e.equipment.lowercase() in setOf("", "barbell") && listOf("squat", "deadlift").any { it in e.nameKey }
        return grid(unit) * if (big) 2 else 1
    }

    fun step(e: Exercise?, unit: WeightUnit): Double = e?.stepWeight?.let { s -> round(Lifting.convert(s, e.stepUnit ?: unit, unit), if ((e.stepUnit ?: unit) == unit) 0.0 else 0.5) } ?: defaultStep(e, unit)

    /** The step after a healed injury or from age 50: half, unless you chose the step yourself. */
    private fun step(lift: Lift, unit: WeightUnit): Double = step(lift.exercise, unit).let { s ->
        if (lift.care.careful && lift.exercise?.stepWeight == null) maxOf(s / 2, grid(unit) / 2) else s }

    private fun round(v: Double, to: Double) = if (to <= 0) v else Math.round(v / to) * to

    /** One past attempt at a target. */
    private class Attempt(val t: Target, done: List<LoggedSet>, planned: Int, unit: WeightUnit, val date: String, val sore: Boolean) {
        val weights = done.map { Lifting.convert(it.weight!!, it.unit, unit).let { w -> if (it.unit == unit) w else round(w, 0.5) } }
        val reps = done.map { it.reps ?: 0 }
        private val first = weights.first()
        /** The weight climbs from set to set. Otherwise heavier sets in the middle are extras and are not judged. */
        val climbs = weights.last() > first + EPS
        val base = if (climbs) weights.max() else first
        private val judged = reps.filterIndexed { i, _ -> climbs || weights[i] <= first + EPS }
        val lowered = weights.any { it < first - EPS }
        val missed = done.size < planned || judged.any { it < t.min }
        val topped = judged.all { it >= t.max }
        fun weight(i: Int) = if (climbs) weights.getOrElse(i) { weights.last() } else first
    }

    private fun attempts(t: Target, history: List<PastLift>, unit: WeightUnit): List<Attempt> = history.mapNotNull { p ->
        val done = p.sets.filter { it.completedAt != null && it.weight != null && key(it) == t.min to t.max }
        val planned = planned(p.planned, t) ?: done.size
        if (done.isEmpty() || (maxOf(planned, done.size) > MANY) != t.many) null else Attempt(t, done, planned, unit, p.date, p.sets.any { it.hurt })
    }

    /**
     * True once a workout has used the lighter weight, so it goes down only once after [since].
     * A workout on that very day may be from before or after it. The weight tells which.
     */
    private fun eased(tries: List<Attempt>, since: String, lift: Lift, unit: WeightUnit): Boolean {
        val last = tries.first()
        if (last.date != since) return last.date > since
        val before = tries.firstOrNull { it.date < since } ?: return false
        return last.base <= lighter(before.base, unit, lift.exercise) + EPS
    }

    fun advise(t: Target, count: Int, lift: Lift, unit: WeightUnit): Advice? {
        val tries = attempts(t, lift.history, unit)
        val last = tries.firstOrNull() ?: return estimate(t, count, lift, unit) ?: first(t, count, lift, unit)
        val step = step(lift, unit); val hurt = lift.care.injury != null; val limit = if (lift.care.careful) CAREFUL_MISSES else MISSES
        fun advice(reason: Reason, reps: (Int) -> Int = { t.min }, weight: (Double) -> Double = { it }) =
            Advice(t, reason, List(count) { weight(last.weight(it)) }, List(count, reps), unit, last.base, step = step, misses = limit)
        val again = { i: Int -> (last.reps.getOrNull(i) ?: last.reps.last()).coerceIn(t.min, t.max) }
        val misses = tries.takeWhile { (it.missed || it.lowered) && abs(it.base - last.base) < EPS }.size
        return when {
            hurt && !eased(tries, lift.care.since, lift, unit) -> advice(Reason.EASED) { lighter(it, unit, lift.exercise) }
            !hurt && lift.care.back.isNotEmpty() && !eased(tries, lift.care.back, lift, unit) -> advice(Reason.RETURN) { lighter(it, unit, lift.exercise) }
            misses >= limit && last.base > 0 -> advice(Reason.DELOAD) { w ->
                val g = minOf(grid(unit), step); round(w * DROP, g).let { if (it < w - EPS) it else w - g }.coerceAtLeast(0.0)
            }
            (last.sore || lift.sore) && !last.missed && !last.lowered -> advice(Reason.HURT, again)
            last.lowered -> advice(Reason.LOWERED, again)
            last.missed -> advice(Reason.HOLD, again)
            hurt -> advice(Reason.STEADY, again)
            last.topped -> advice(Reason.UP) { it + step }
            else -> advice(Reason.REPS, { i -> (again(i) + 1).coerceAtMost(t.max) })
        }
    }

    /**
     * A first guess for a new rep target, from the best set of the newest workout of 1 to 10 reps.
     * Not for volume work or high reps, where the formula is unreliable, or where only the added weight is logged.
     */
    private fun estimate(t: Target, count: Int, lift: Lift, unit: WeightUnit): Advice? {
        if (t.many || t.max > 12 || lift.exercise?.equipment?.lowercase() in setOf("pull-up bar", "dip bars")) return null
        val best = lift.history.firstNotNullOfOrNull { p ->
            p.sets.filter { it.completedAt != null && it.type == SetType.WORKING }.mapNotNull { s -> Lifting.estimatedOneRepMax(s.weight, s.reps)?.let { s to Lifting.convert(it, s.unit, unit) } }.maxByOrNull { it.second }
        } ?: return null
        val g = grid(unit); val w = (floor(best.second / (1 + t.max / 30.0) * 0.95 / g) * g).let { if (lift.care.injury != null) lighter(it, unit, lift.exercise) else it }
        return if (w <= 0) null else Advice(t, Reason.ESTIMATE, List(count) { w }, List(count) { t.min }, unit, Lifting.convert(best.first.weight!!, best.first.unit, unit), best.first.reps)
    }

    /** With no record at all: a guess from body weight and level. Never with a current injury. */
    private fun first(t: Target, count: Int, lift: Lift, unit: WeightUnit): Advice? {
        if (t.many || lift.care.injury != null) return null
        val w = Body.firstWeight(lift.exercise, t.max, lift.profile, unit) ?: return null
        return Advice(t, Reason.FIRST, List(count) { w }, List(count) { t.min }, unit, w)
    }

    /** Advice for every rep target in [sets]. */
    fun advise(sets: List<LoggedSet>, lift: Lift): Map<Target, Advice> =
        targets(sets).mapNotNull { (t, v) -> advise(t, v.size, lift, v.first().unit)?.let { t to it } }.toMap()

    /** Warm-up sets for a barbell lift, as weight to reps. Empty when the working weight is too light to need them. */
    fun warmUps(weight: Double, unit: WeightUnit): List<Pair<Double, Int>> {
        val g = grid(unit); val bar = bar(unit); val gap = g * 2
        val out = mutableListOf<Pair<Double, Int>>()
        for ((w, reps) in listOf(bar to 5, round(weight * .5, g) to 5, round(weight * .7, g) to 3, round(weight * .865, g) to 2))
            if (w <= weight - gap && w >= (out.lastOrNull()?.first ?: (bar - gap)) + gap) out += w to reps
        return out
    }
}
