package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Where a date falls in a season. Day 1 is the first day. */
data class Season(val start: LocalDate, val day: Int, val length: Int) {
    val finished get() = day > length
    val end: LocalDate get() = start.plusDays(length - 1L)
}

/** Calendar rules. Everything takes LocalDate, so DST and zone changes cannot shift a day. */
object Schedules {
    const val EVERY_DAY = 127
    const val WEEKDAYS = 31
    const val WEEKENDS = 96

    fun bit(date: LocalDate): Int = 1 shl (date.dayOfWeek.value - 1)

    /** The schedule in force on [date], or null if the activity did not exist yet. */
    fun effective(rows: List<ActivitySchedule>, date: LocalDate): ActivitySchedule? {
        val key = date.toString()
        return rows.filter { it.effectiveFrom <= key }.maxByOrNull { it.effectiveFrom }
    }

    fun season(row: ActivitySchedule?, date: LocalDate): Season? {
        val start = row?.seasonStart?.let(LocalDate::parse) ?: return null
        return Season(start, ChronoUnit.DAYS.between(start, date).toInt() + 1, row.seasonDays ?: return null)
    }

    fun isScheduled(row: ActivitySchedule?, date: LocalDate): Boolean = when {
        row == null || season(row, date)?.finished == true -> false
        row.type == ScheduleType.DAYS -> row.daysMask and bit(date) != 0
        else -> date.toString() in row.dates.split(',').map(String::trim)
    }
}

/** What the plan says for one date. */
sealed interface PlannedWorkout {
    data class Workout(val templateId: String, val programId: String?, val movedFrom: String? = null) : PlannedWorkout
    data object Rest : PlannedWorkout
    data object None : PlannedWorkout
}

object ProgramSchedule {
    /** True once every day of a program with a fixed length has passed. */
    fun finished(p: Program, date: LocalDate): Boolean = p.status == ProgramStatus.ACTIVE && p.startDate != null && p.lengthDays != null && ChronoUnit.DAYS.between(LocalDate.parse(p.startDate), date) >= p.lengthDays

    fun dayIndex(program: Program, days: List<ProgramDay>, date: LocalDate): Int? {
        val start = program.startDate?.let(LocalDate::parse)
        if (start != null && date < start) return null
        val length = program.lengthDays
        if (start != null && length != null && ChronoUnit.DAYS.between(start, date) >= length) return null
        if (program.mode == ProgramMode.WEEKLY) return date.dayOfWeek.value - 1
        if (start == null || days.isEmpty()) return null
        val cycle = days.maxOf { it.dayIndex } + 1
        return (ChronoUnit.DAYS.between(start, date) % cycle).toInt()
    }

    /** A one-date override always wins over the active program. */
    fun resolve(date: LocalDate, program: Program?, days: List<ProgramDay>, override: ScheduleOverride?): PlannedWorkout {
        if (override != null) {
            return override.templateId?.let { PlannedWorkout.Workout(it, program?.id, override.movedFrom) } ?: PlannedWorkout.Rest
        }
        if (program == null || program.status != ProgramStatus.ACTIVE) return PlannedWorkout.None
        val index = dayIndex(program, days, date) ?: return PlannedWorkout.None
        val template = days.firstOrNull { it.dayIndex == index }?.templateId ?: return PlannedWorkout.Rest
        return PlannedWorkout.Workout(template, program.id)
    }

    /** Start date that makes [today] the same cycle day the program was paused on. */
    fun resumedStart(program: Program, today: LocalDate): String? {
        val start = program.startDate?.let(LocalDate::parse) ?: return null
        val paused = program.pausedOn?.let(LocalDate::parse) ?: return program.startDate
        return start.plusDays(ChronoUnit.DAYS.between(paused, today).coerceAtLeast(0)).toString()
    }
}
