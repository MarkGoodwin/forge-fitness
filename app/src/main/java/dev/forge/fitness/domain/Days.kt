package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import java.time.LocalDate

enum class ItemState { DONE, PARTIAL, SKIPPED, OPEN, UNSCHEDULED }

data class DayItem(
    val activity: Activity,
    val state: ItemState,
    val scheduled: Boolean,
    val value: Double,
    val target: Double?,
    val season: Season? = null,
)

data class DaySummary(val date: LocalDate, val items: List<DayItem>) {
    val scheduled = items.filter { it.scheduled }
    val total = scheduled.size
    val done = scheduled.count { it.state == ItemState.DONE }
    /** Null when nothing is scheduled: a rest day is not zero percent. */
    val fraction: Float? = if (total == 0) null else done.toFloat() / total
    val complete = total > 0 && done == total
}

/** What can keep a streak going on a missed day, apart from freezes. */
data class Holds(val injuries: List<Injury> = emptyList(), val pauses: List<Pause> = emptyList(), val minimums: List<MinimumDay> = emptyList()) {
    fun holds(day: LocalDate) = Body.hurt(injuries, day) || Body.off(pauses, day)
    val off get() = pauses.firstOrNull { it.ended == null }
}

object Days {
    /** The open activities a finished workout completes: its own dailies, or else the ones linked to any workout. */
    fun completedBy(session: WorkoutSession, items: List<DayItem>): List<DayItem> {
        val active = items.filter { !it.activity.archived }
        return active.filter { session.templateId in it.activity.workouts }.ifEmpty { active.filter { it.activity.linkedToWorkout } }.filter { it.state != ItemState.DONE }
    }

    /** A day's finished workouts without the dailies, so a short daily never stands in for the planned workout. */
    fun mainWorkouts(done: List<WorkoutSession>, items: List<DayItem>, planned: String?, past: Boolean = false): List<WorkoutSession> {
        val match = done.filter { planned != null && it.templateId == planned }
        // Something else done today does not stand in for the planned workout either. It can still be started.
        if (match.isNotEmpty() || planned != null && !past) return match
        val dailies = items.flatMap { it.activity.workouts }.toSet()
        return done.filter { it.templateId !in dailies }
    }

    fun summarize(
        date: LocalDate,
        activities: List<Activity>,
        schedules: Map<String, List<ActivitySchedule>>,
        records: Map<String, ActivityRecord>,
    ): DaySummary {
        val items = activities.sortedBy { it.position }.mapNotNull { a ->
            val row = Schedules.effective(schedules[a.id].orEmpty(), date)
            val scheduled = Schedules.isScheduled(row, date)
            val record = records[a.id]
            if (!scheduled && record == null && a.archived) return@mapNotNull null
            val state = when {
                record?.status == RecordStatus.DONE -> ItemState.DONE
                record?.status == RecordStatus.SKIPPED -> ItemState.SKIPPED
                record?.status == RecordStatus.PARTIAL -> ItemState.PARTIAL
                scheduled -> ItemState.OPEN
                else -> ItemState.UNSCHEDULED
            }
            // A saved record keeps the target it was judged against.
            DayItem(a, state, scheduled, record?.value ?: 0.0, if (record != null) record.target else row?.target, Schedules.season(row, date))
        }
        return DaySummary(date, items)
    }

    /** The streak with everything that can hold or keep it taken into account. [days] are the days up to [today]. */
    fun streak(days: List<DaySummary>, today: LocalDate, holds: Holds): Streak {
        val byDate = days.associateBy { it.date }; val small = holds.minimums.associateBy { it.date }
        return streak(days.minOfOrNull { it.date } ?: today, today, holds::holds, { kept(byDate[it], small[it.toString()]) }) { byDate[it]?.takeIf { d -> d.total > 0 }?.complete }
    }

    /** True when the one activity chosen for a bad day is done. */
    fun kept(day: DaySummary?, minimum: MinimumDay?): Boolean = minimum != null && day?.items.orEmpty().any { it.activity.id == minimum.activityId && it.state == ItemState.DONE }

    const val FREEZE_DAYS = 7
    const val MAX_FREEZES = 2
    val MILESTONES = listOf(7, 30, 90, 180, 365)

    /**
     * Walks every day in order. Days with nothing scheduled are neutral, and an unfinished today is still open.
     * Each [FREEZE_DAYS] complete days in a row earn a freeze, up to [MAX_FREEZES]. A missed day uses one
     * and keeps the streak without adding to it. With none left, the streak starts again.
     * A missed day that is [held], because of an active injury or time off, changes nothing and uses no freeze.
     * The same goes for a missed day that is [kept] by its one minimum activity.
     */
    fun streak(from: LocalDate, today: LocalDate, held: (LocalDate) -> Boolean = { false }, kept: (LocalDate) -> Boolean = { false }, isComplete: (LocalDate) -> Boolean?): Streak {
        var count = 0; var best = 0; var run = 0; var freezes = 0
        val frozen = mutableSetOf<LocalDate>(); val holds = mutableSetOf<LocalDate>(); val small = mutableSetOf<LocalDate>(); val reached = mutableMapOf<Int, LocalDate>()
        var day = from
        while (day <= today) {
            when (isComplete(day)) {
                true -> { best = maxOf(best, ++count); if (count in MILESTONES) reached.putIfAbsent(count, day); if (freezes < MAX_FREEZES && ++run == FREEZE_DAYS) { freezes++; run = 0 } }
                false -> if (kept(day)) small += day else if (day != today) if (held(day)) holds += day else { run = 0; if (freezes > 0) { freezes--; frozen += day } else count = 0 }
                null -> Unit
            }
            day = day.plusDays(1)
        }
        return Streak(count, best, freezes, if (freezes == MAX_FREEZES) null else FREEZE_DAYS - run, frozen, holds, small, reached)
    }
}

/** [toNext] is how many more complete days earn a freeze, or null when no more can be held. [frozen] are the missed days a freeze covered, [held] the ones an injury or time off did, and [kept] the ones a minimum day did. [reached] has the first day each milestone was hit. */
data class Streak(val days: Int = 0, val best: Int = 0, val freezes: Int = 0, val toNext: Int? = Days.FREEZE_DAYS, val frozen: Set<LocalDate> = emptySet(), val held: Set<LocalDate> = emptySet(), val kept: Set<LocalDate> = emptySet(), val reached: Map<Int, LocalDate> = emptyMap())
