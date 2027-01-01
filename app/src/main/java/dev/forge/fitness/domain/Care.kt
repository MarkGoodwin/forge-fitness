package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.SessionDetail
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A step of a recovery plan with the workout it uses. */
data class RecoveryStep(val stage: RecoveryStage, val template: WorkoutTemplate)
data class RecoveryDetail(val plan: RecoveryPlan, val steps: List<RecoveryStep>)

/** Where someone is in a recovery plan. [done] counts pain-free workouts in the current step. */
data class RecoveryProgress(val index: Int, val done: Int, val finished: Boolean)

object Recovery {
    /**
     * Counts the finished workouts since the injury started, oldest first. A workout moves the current step along
     * only if it is that step's workout and no set in it hurt, and once a day at most. Pain never moves you back.
     */
    fun progress(steps: List<RecoveryStage>, since: String, history: List<SessionDetail>): RecoveryProgress {
        var i = 0; var n = 0; var day = ""
        for (d in history.filter { it.session.date >= since }.sortedBy { it.session.startedAt }) {
            val step = steps.getOrNull(i) ?: break
            if (d.session.date == day || d.session.templateId != step.templateId || d.doneSets == 0 || d.exercises.any { e -> e.sets.any { it.hurt } }) continue
            day = d.session.date
            if (++n >= step.sessions.coerceAtLeast(1)) { i++; n = 0 }
        }
        return RecoveryProgress(i, n, steps.isNotEmpty() && i >= steps.size)
    }

    fun active(injuries: List<Injury>, plans: List<RecoveryDetail>, history: List<SessionDetail>): List<RecoveryNow> = injuries.filter { it.healed == null }.mapNotNull { i ->
        plans.find { it.plan.id == i.planId && it.steps.isNotEmpty() }?.let { p -> RecoveryNow(i, p, progress(p.steps.map { it.stage }, i.started, history)) }
    }
}

/** An active injury, the plan it follows, and where that stands. [step] is null once every step is done. */
data class RecoveryNow(val injury: Injury, val detail: RecoveryDetail, val progress: RecoveryProgress) { val step get() = detail.steps.getOrNull(progress.index) }

/** How far along a goal is. [now] is the best so far, or the latest body weight, in the goal's unit. */
data class GoalProgress(val now: Double?, val fraction: Float, val reached: Boolean, val daysLeft: Long)

object Goals {
    /** The best value for a goal in these workouts. Warm-ups do not count. */
    fun best(g: Goal, history: List<SessionDetail>): Double? = history.flatMap { d -> d.exercises.filter { it.row.exerciseId == g.exerciseId } }
        .flatMap { e -> e.sets.filter { it.completedAt != null && it.type != SetType.WARMUP } }.mapNotNull { s ->
            when (g.kind) {
                GoalKind.WEIGHT -> s.weight?.takeIf { (s.reps ?: 0) > 0 }?.let { Lifting.convert(it, s.unit, g.unit ?: s.unit) }
                GoalKind.REPS -> s.reps?.toDouble()
                GoalKind.SECONDS -> s.durationSec?.toDouble()
                GoalKind.BODY_WEIGHT -> null
            }
        }.maxOrNull()

    /** Body weight can go either way, so it compares with where it started. Everything else is reached from below. */
    fun progress(g: Goal, now: Double?, today: LocalDate): GoalProgress {
        val down = g.kind == GoalKind.BODY_WEIGHT && g.start != null && g.target < g.start
        // A kilogram that became pounds and back can be a hair short.
        val reached = now != null && if (down) now <= g.target + .05 else now >= g.target - .05
        val from = g.start?.takeIf { it != g.target } ?: 0.0
        val fraction = if (reached) 1f else if (now == null) 0f else ((now - from) / (g.target - from)).toFloat().coerceIn(0f, .99f)
        return GoalProgress(now, fraction, reached, ChronoUnit.DAYS.between(today, LocalDate.parse(g.due)))
    }
}

/** Sets for one muscle in the last seven days. Half a set counts for an exercise that works it as well. */
data class MuscleWeek(val muscle: String, val sets: Double, val last: LocalDate?)

object Muscles {
    val MAJOR = listOf("Chest", "Back", "Shoulders", "Biceps", "Triceps", "Core", "Quads", "Hamstrings", "Glutes", "Calves")

    /** The big muscles, and any other that was trained, most sets first. Muscles without any come last, longest ago first. */
    fun week(history: List<SessionDetail>, today: LocalDate): List<MuscleWeek> {
        val from = today.minusDays(6); val sets = mutableMapOf<String, Double>(); val last = mutableMapOf<String, LocalDate>()
        for (d in history) { val date = LocalDate.parse(d.session.date); if (date > today) continue
            for (e in d.exercises) {
                val n = e.sets.count { it.completedAt != null && it.type != SetType.WARMUP }; if (n == 0) continue
                fun add(m: String, share: Double) { if (m.isBlank()) return; last.merge(m, date, ::maxOf); if (date >= from) sets.merge(m, n * share, Double::plus) }
                add(e.row.primaryMuscle, 1.0); e.row.secondaryMuscles.split(',').forEach { add(it.trim(), .5) }
            }
        }
        return (MAJOR + sets.keys).distinct().map { MuscleWeek(it, sets[it] ?: 0.0, last[it]) }
            .sortedWith(compareByDescending<MuscleWeek> { it.sets }.thenBy { it.last ?: LocalDate.MIN })
    }
}

/** One season of one activity, finished or still running. */
data class SeasonSummary(val activity: Activity, val season: Season, val done: Int, val scheduled: Int, val bestRun: Int, val start: SeasonTest?, val end: SeasonTest?,
    /** The season was turned off before it was over. */
    val stopped: Boolean = false) {
    val percent get() = if (scheduled == 0) 0 else done * 100 / scheduled
    /** How the second test compares with the first. Null until there are two in the same unit. */
    val change: String? get() {
        if (start == null || end == null || start.unit != end.unit) return null
        val by = Math.round(end.value - start.value)
        return if (by == 0L) "The same as at the start" else "${kotlin.math.abs(by)} ${end.unit} ${if (by > 0) "more" else "less"} than at the start" + if (start.value > 0 && by > 0) ", up ${Math.round(by * 100 / start.value)}%" else ""
    }
    /** The second test belongs to the last week of a season, or after it. */
    val canRetest get() = season.day > season.length - 7
}

object Seasons {
    /** Every season an activity has had, newest first. A season that was started again early, or turned off, ends the day before. */
    fun of(activity: Activity, rows: List<ActivitySchedule>, records: List<ActivityRecord>, tests: List<SeasonTest>, today: LocalDate): List<SeasonSummary> {
        val starts = rows.filter { it.seasonStart != null && it.seasonDays != null }.sortedBy { it.effectiveFrom }.associateBy { it.seasonStart!! }.values.sortedBy { it.seasonStart }
        val done = records.filter { it.activityId == activity.id && it.status == RecordStatus.DONE }.map { it.date }.toSet()
        return starts.mapIndexedNotNull { i, row ->
            val first = LocalDate.parse(row.seasonStart); if (first > today) return@mapIndexedNotNull null
            val next = starts.getOrNull(i + 1)?.seasonStart?.let(LocalDate::parse)
            val off = rows.filter { it.seasonDays == null && it.effectiveFrom > row.effectiveFrom }.minOfOrNull { it.effectiveFrom }?.let(LocalDate::parse)?.takeIf { next == null || it < next }
            val planned = first.plusDays(row.seasonDays!! - 1L); val last = minOf(planned, next?.minusDays(1) ?: LocalDate.MAX, off?.minusDays(1) ?: LocalDate.MAX)
            val days = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= minOf(last, today) }
                .filter { Schedules.isScheduled(Schedules.effective(rows, it), it) && (it < today || it.toString() in done) }.toList()
            var run = 0; var best = 0
            days.forEach { if (it.toString() in done) best = maxOf(best, ++run) else run = 0 }
            val mine = tests.filter { it.activityId == activity.id && it.seasonStart == row.seasonStart }
            SeasonSummary(activity, Season(first, ChronoUnit.DAYS.between(first, today).toInt() + 1, ChronoUnit.DAYS.between(first, last).toInt() + 1), days.count { it.toString() in done }, days.size, best,
                mine.find { it.point == TestPoint.START }, mine.find { it.point == TestPoint.END }, stopped = off != null && off <= planned)
        }.reversed()
    }
}

/** What the evening reminder says, or null when there is no reason to send it. */
object Evening {
    fun text(day: DaySummary, held: Boolean, kept: Boolean): Pair<String, String>? {
        val open = day.scheduled.filter { it.state == ItemState.OPEN || it.state == ItemState.PARTIAL }
        if (open.isEmpty() || held || kept) return null
        // The name chosen for widgets is the one that is fine for others to see.
        val names = open.map { it.activity.widgetLabel.ifBlank { it.activity.name } }
        return (if (open.size == 1) "1 thing left today" else "${open.size} things left today") to
            if (names.size > 3) names.take(3).joinToString(", ") + " and ${names.size - 3} more" else names.joinToString(", ")
    }
}
