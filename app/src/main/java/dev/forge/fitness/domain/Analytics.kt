package dev.forge.fitness.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.*

enum class Bucket { DAY, WEEK, MONTH }

/** One column of a chart. Clipped to the chosen range, so edge weeks can be shorter than seven days. */
data class Slot(val start: LocalDate, val end: LocalDate) { operator fun contains(d: LocalDate) = d in start..end }

data class Rate(val done: Int, val total: Int) { val fraction: Float? = if (total == 0) null else done.toFloat() / total }

object Analytics {
    fun bucket(from: LocalDate, to: LocalDate): Bucket = when (ChronoUnit.DAYS.between(from, to) + 1) {
        in Long.MIN_VALUE..14 -> Bucket.DAY
        in 15..182 -> Bucket.WEEK
        else -> Bucket.MONTH
    }

    fun slots(from: LocalDate, to: LocalDate, bucket: Bucket = bucket(from, to)): List<Slot> = buildList {
        var start = from
        while (start <= to) {
            val end = when (bucket) {
                Bucket.DAY -> start
                Bucket.WEEK -> start.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
                Bucket.MONTH -> start.with(TemporalAdjusters.lastDayOfMonth())
            }
            add(Slot(start, minOf(end, to)))
            start = end.plusDays(1)
        }
    }

    /** Scheduled items done. Today counts only once it is complete, because the day is not over. */
    fun completion(days: List<DaySummary>, today: LocalDate): Rate {
        val counted = days.filter { it.date < today || it.date == today && it.complete }
        return Rate(counted.sumOf { it.done }, counted.sumOf { it.total })
    }

    /** Completion per activity, in checklist order. Today counts for an activity once that activity is done. */
    fun byActivity(days: List<DaySummary>, today: LocalDate): List<Pair<dev.forge.fitness.data.db.Activity, Rate>> =
        days.flatMap { d -> d.scheduled.filter { d.date < today || d.date == today && it.state == ItemState.DONE } }
            .groupBy { it.activity.id }.values
            .map { items -> items.last().activity to Rate(items.count { it.state == ItemState.DONE }, items.size) }
            .sortedBy { it.first.position }

    /** Round axis values that cover [min]..[max]. */
    fun ticks(min: Double, max: Double, whole: Boolean = false, count: Int = 3): List<Double> {
        val lo = if (min == max) min - 1.0.coerceAtMost(abs(min)) else min
        val hi = if (lo == max) max + 1 else max
        val raw = (hi - lo) / count
        val base = 10.0.pow(floor(log10(raw)))
        var step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * base }.first { it >= raw - 1e-9 }
        if (whole) step = ceil(step).coerceAtLeast(1.0)
        val first = floor(lo / step + 1e-9) * step
        return generateSequence(0) { it + 1 }.map { first + it * step }.let { s -> buildList { for (v in s) { add(v); if (v >= hi - 1e-9) break } } }
    }
}
