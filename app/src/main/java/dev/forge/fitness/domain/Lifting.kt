package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*

object Lifting {
    private const val LB_PER_KG = 2.2046226218487757

    fun convert(weight: Double, from: WeightUnit, to: WeightUnit): Double = when {
        from == to -> weight
        to == WeightUnit.KG -> weight / LB_PER_KG
        else -> weight * LB_PER_KG
    }

    /**
     * Weight x reps over completed working and drop sets of weight-and-reps exercises only.
     * Warm-ups, bodyweight, timed and distance sets have no meaningful tonnage, so they add nothing.
     * Reps and weight count exactly as entered; per-side work is not doubled.
     */
    fun volume(tracking: Tracking, sets: List<LoggedSet>, unit: WeightUnit): Double =
        if (tracking != Tracking.WEIGHT_REPS) 0.0
        else sets.filter { it.completedAt != null && it.type != SetType.WARMUP }
            .sumOf { convert(it.weight ?: 0.0, it.unit, unit).coerceAtLeast(0.0) * (it.reps ?: 0) }

    /** Epley estimate. Only for loaded sets of 1 to 10 reps, where it is reasonable. */
    fun estimatedOneRepMax(weight: Double?, reps: Int?): Double? = when {
        weight == null || reps == null || weight <= 0 || reps !in 1..10 -> null
        reps == 1 -> weight
        else -> weight * (1 + reps / 30.0)
    }

    enum class RecordKind { WEIGHT, ESTIMATED_1RM, REPS, DURATION, DISTANCE }
    data class Performance(val sessionId: String, val at: Long, val tracking: Tracking, val sets: List<LoggedSet>)
    data class PersonalRecord(val kind: RecordKind, val value: Double, val sessionId: String, val at: Long)

    fun bests(p: Performance, unit: WeightUnit): Map<RecordKind, Double> {
        val sets = p.sets.filter { it.completedAt != null && it.type != SetType.WARMUP }
        fun max(f: (LoggedSet) -> Double?) = sets.mapNotNull(f).filter { it > 0 }.maxOrNull()
        val lifted = { s: LoggedSet -> s.weight?.takeIf { (s.reps ?: 0) > 0 }?.let { convert(it, s.unit, unit) } }
        return buildMap {
            when (p.tracking) {
                Tracking.WEIGHT_REPS -> {
                    max(lifted)?.let { put(RecordKind.WEIGHT, it) }
                    max { s -> estimatedOneRepMax(lifted(s), s.reps) }?.let { put(RecordKind.ESTIMATED_1RM, it) }
                }
                Tracking.REPS -> max { it.reps?.toDouble() }?.let { put(RecordKind.REPS, it) }
                Tracking.DURATION, Tracking.WEIGHT_DURATION ->
                    max { it.durationSec?.toDouble() }?.let { put(RecordKind.DURATION, it) }
                Tracking.DISTANCE -> max { it.distanceM }?.let { put(RecordKind.DISTANCE, it) }
            }
        }
    }

    /** Current bests. Ties keep the earliest date. */
    fun records(history: List<Performance>, unit: WeightUnit): Map<RecordKind, PersonalRecord> =
        timeline(history, unit).associateBy { it.kind }

    /** Every time a best was beaten, oldest first. A first-ever result counts as the opening mark. */
    fun timeline(history: List<Performance>, unit: WeightUnit): List<PersonalRecord> {
        val best = mutableMapOf<RecordKind, Double>()
        return history.sortedBy { it.at }.flatMap { p ->
            bests(p, unit).mapNotNull { (kind, value) ->
                if (value <= (best[kind] ?: 0.0) + 1e-9) null
                else { best[kind] = value; PersonalRecord(kind, value, p.sessionId, p.at) }
            }
        }
    }
}
