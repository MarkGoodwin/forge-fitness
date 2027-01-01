package dev.forge.fitness.data.repo

import dev.forge.fitness.data.db.*
import kotlinx.coroutines.flow.Flow

enum class MetricType(val label: String) {
    WEIGHT("Body weight"), WAIST("Waist"), CHEST("Chest"), HIPS("Hips"), ARM("Arm"), THIGH("Thigh"),
    RESTING_HR("Resting heart rate"), SLEEP("Sleep");

    fun unit(u: WeightUnit) = when (this) {
        WEIGHT -> if (u == WeightUnit.LB) "lb" else "kg"
        RESTING_HR -> "bpm"
        SLEEP -> "hours"
        else -> if (u == WeightUnit.LB) "in" else "cm"
    }

    companion object {
        private val factors = mapOf(("lb" to "kg") to 1 / 2.2046226218487757, ("kg" to "lb") to 2.2046226218487757, ("in" to "cm") to 2.54, ("cm" to "in") to 1 / 2.54)
        fun convert(value: Double, from: String, to: String) = value * (factors[from to to] ?: 1.0)
    }
}

class MetricRepository(db: ForgeDatabase) {
    private val dao = db.misc()
    val all: Flow<List<BodyMetric>> = dao.observeMetrics()
    suspend fun save(metric: BodyMetric) = dao.upsertMetric(metric)
    suspend fun delete(id: String) = dao.deleteMetric(id)

    /** Saves body weight for [date], replacing that day's entry if there is one. */
    suspend fun setWeight(value: Double, unit: WeightUnit, date: java.time.LocalDate) {
        val same = dao.latestMetric(MetricType.WEIGHT.name)?.takeIf { it.date == date.toString() }
        val u = MetricType.WEIGHT.unit(unit)
        dao.upsertMetric(same?.copy(value = value, unit = u) ?: BodyMetric(type = MetricType.WEIGHT.name, date = date.toString(), value = value, unit = u))
    }

    val injuries: Flow<List<Injury>> = dao.observeInjuries()
    suspend fun saveInjury(injury: Injury) = dao.upsertInjury(injury)
    suspend fun deleteInjury(id: String) = dao.deleteInjury(id)
}
