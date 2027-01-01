package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import kotlin.math.floor
import kotlin.math.roundToInt

/** What suggestions know about the person. Everything is optional except the level. */
data class Profile(val level: Level = Level.INTERMEDIATE, val age: Int? = null, val weight: Double? = null, val unit: WeightUnit = WeightUnit.LB) {
    val older get() = age != null && age >= OLDER
    companion object { const val OLDER = 50; const val ADULT = 18 }
}

/**
 * Why an exercise needs care. An [injury] that is active since [since] means skip or swap it.
 * A [healed] one means smaller steps, and a lighter first workout after [back], the day it healed.
 */
data class Care(val injury: String? = null, val since: String = "", val healed: String? = null, val older: Boolean = false, val back: String = "") {
    val careful get() = injury != null || healed != null || older
}

/**
 * A part of the body that can be injured, and what loads it.
 * An exercise counts when its main muscle, another muscle it works, or a word in its name matches.
 */
enum class Area(val label: String, private val main: Set<String>, private val also: Set<String>, private val words: List<String>) {
    NECK("Neck", setOf("Neck"), emptySet(), listOf("shrug", "neck", "overhead press")),
    SHOULDER("Shoulder", setOf("Shoulders", "Chest"), setOf("Shoulders"), listOf("pull up", "chin up", "pullup", "chinup", "dip", "hang", "press", "push up", "pulldown", "snatch", "overhead")),
    ELBOW("Elbow", setOf("Biceps", "Triceps", "Forearms"), setOf("Biceps", "Triceps"), listOf("pull up", "chin up", "curl", "press")),
    WRIST("Wrist or hand", setOf("Forearms"), setOf("Forearms"), listOf("press", "push up", "curl", "plank", "hang", "carry", "deadlift", "climber")),
    CHEST("Chest", setOf("Chest"), setOf("Chest"), listOf("bench", "dip", "push up")),
    UPPER_BACK("Upper back", setOf("Back"), setOf("Back"), listOf("row", "pull up", "chin up", "pulldown", "shrug")),
    LOWER_BACK("Lower back", emptySet(), emptySet(), listOf("squat", "deadlift", "hinge", "good morning", "back extension", "hyperextension", "barbell row", "swing", "overhead press", "carry", "forward fold", "leg raise", "snatch")),
    CORE("Stomach or core", setOf("Core"), setOf("Core"), listOf("squat", "deadlift", "plank")),
    HIP("Hip or groin", setOf("Glutes", "Quads", "Hamstrings"), setOf("Glutes", "Hamstrings"), listOf("squat", "deadlift", "lunge", "sprint", "high knees", "climber", "leg raise", "jog", "run")),
    KNEE("Knee", setOf("Quads"), setOf("Quads"), listOf("squat", "lunge", "step up", "leg press", "leg curl", "sprint", "jump", "high knees", "climber", "jog", "run")),
    ANKLE("Ankle or foot", setOf("Calves"), setOf("Calves"), listOf("lunge", "step up", "sprint", "jump", "high knees", "calf", "jog", "run", "walk", "carry"));

    fun uses(e: Exercise, muscles: List<String>): Boolean {
        // Names are matched on whole words, so "run" does not match "crunch".
        val name = " " + e.name.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim() + " "
        return e.primaryMuscle in main || muscles.any { it in also } || words.any { " $it " in name || " ${it}s " in name }
    }

    companion object {
        fun of(name: String) = entries.find { it.name == name }
        /** Every part, with the ones this exercise loads first. */
        fun guess(e: Exercise?, muscles: List<String>): List<Area> = if (e == null) entries else entries.sortedByDescending { it.uses(e, muscles) }
    }
}

object Body {
    /** True on days an injury was active: from the day it started until the day before it healed. */
    fun hurt(injuries: List<Injury>, day: java.time.LocalDate): Boolean = day.toString().let { d -> injuries.any { it.started <= d && (it.healed == null || d < it.healed) } }

    /** True on days off for a vacation or sickness. [Pause.ended] is the first normal day again. */
    fun off(pauses: List<Pause>, day: java.time.LocalDate): Boolean = day.toString().let { d -> pauses.any { it.started <= d && (it.ended == null || d < it.ended) } }

    /** The active injuries by name, such as "shoulder and knee". Null when there are none. */
    fun active(injuries: List<Injury>): String? = injuries.filter { it.healed == null }.map { Area.of(it.area)?.label?.lowercase() ?: it.area.lowercase() }.distinct().joinToString(" and ").ifEmpty { null }

    fun age(birthYear: Int?, year: Int): Int? = birthYear?.let { year - it }?.takeIf { it in 5..120 }

    fun care(e: Exercise, muscles: List<String>, injuries: List<Injury>, profile: Profile): Care {
        val hit = injuries.filter { Area.of(it.area)?.uses(e, muscles) == true }
        fun names(rows: List<Injury>) = rows.mapNotNull { Area.of(it.area)?.label?.lowercase() }.distinct().joinToString(" and ").ifEmpty { null }
        val now = hit.filter { it.healed == null }
        val past = hit - now.toSet()
        // An entry that starts and heals on one day has no known dates, so nothing is known about a break.
        return Care(names(now), now.maxOfOrNull { it.started }.orEmpty(), names(past), profile.older, past.filter { it.started < it.healed!! }.maxOfOrNull { it.healed!! }.orEmpty())
    }

    /** Rough one-rep maxes as a share of body weight, set low on purpose: beginner, intermediate, advanced. */
    private val shares = mapOf("bench" to listOf(.4, .75, 1.1), "squat" to listOf(.5, 1.0, 1.4), "deadlift" to listOf(.6, 1.2, 1.7), "romanian" to listOf(.45, .9, 1.3), "press" to listOf(.25, .45, .65), "row" to listOf(.35, .6, .85))
    private val variants = listOf("incline", "decline", "close", "reverse", "front", "split", "jump", "goblet", "hack", "box", "upright", "single", "one leg", "stiff", "sumo", "dumbbell", "seated", "machine", "cable", "smith")

    /** A careful first weight for a main barbell lift, or null when there is no honest way to guess. */
    fun firstWeight(e: Exercise?, reps: Int, p: Profile, unit: WeightUnit): Double? {
        val body = p.weight ?: return null
        if (e == null || reps > 12 || (p.age != null && p.age < Profile.ADULT) || !e.equipment.equals("barbell", true)) return null
        val n = e.nameKey.ifBlank { e.name.lowercase() }
        if (variants.any { it in n }) return null
        val lift = when { "bench press" in n -> "bench"; "romanian" in n -> "romanian"; "deadlift" in n -> "deadlift"; "squat" in n -> "squat"; "overhead press" in n || "military press" in n || "shoulder press" in n -> "press"; "row" in n -> "row"; else -> return null }
        val young = if (p.age == null || p.age <= 40) 1.0 else (1 - (p.age - 40) * .01).coerceAtLeast(.6)
        val g = Progression.grid(unit)
        val max = Lifting.convert(body, p.unit, unit) * shares.getValue(lift)[p.level.ordinal] * young
        return (floor(max / (1 + reps / 30.0) * .9 / g) * g).coerceAtLeast(Progression.bar(unit))
    }
}

/** Fits the dailies to a level. The guide's own numbers are intermediate and are never changed. */
object Levels {
    fun applies(t: WorkoutTemplate) = t.category.trim().equals("daily", true)
    fun name(l: Level) = l.name.lowercase().replaceFirstChar(Char::uppercase)
    fun easier(l: Level) = Level.entries[(l.ordinal - 1).coerceAtLeast(0)]

    /** Seconds on and off. Only for blocks with equal work and rest: 30 and 30 becomes 20 and 40, or 40 and 20. */
    fun onOff(b: TemplateBlock, l: Level): Pair<Int, Int>? {
        val work = b.workSec?.takeIf { it > 0 && it == b.restSec && l != Level.INTERMEDIATE } ?: return null
        val short = (work * 2 / 15.0).roundToInt() * 5
        return if (l == Level.BEGINNER) short to 2 * work - short else 2 * work - short to short
    }

    /** About 60% for a beginner and 125% for advanced. Rounded to 5 from 20 up, so the numbers stay easy to count. */
    fun amount(n: Int, l: Level, by: Int = if (n >= 20) 5 else 1): Int = when (l) {
        Level.BEGINNER -> ((n * .6 / by).roundToInt() * by).coerceIn(1, n.coerceAtLeast(1))
        Level.INTERMEDIATE -> n
        Level.ADVANCED -> maxOf(n, floor(n * 1.25 / by + 1e-9).toInt() * by)
    }

    fun set(s: PlannedSet, b: TemplateBlock, l: Level): PlannedSet = if (s.type != SetType.WORKING) s else s.copy(
        repMin = s.repMin?.let { amount(it, l) }, repMax = s.repMax?.let { amount(it, l) },
        durationSec = s.durationSec?.let { d -> onOff(b, l)?.first?.takeIf { d == b.workSec } ?: amount(d, l, if (d >= 10) 5 else 1) },
        distanceM = s.distanceM?.let { amount(it.roundToInt(), l, if (it >= 10) 5 else 1).toDouble() },
    )

    fun block(b: TemplateBlock, l: Level): TemplateBlock {
        val (on, off) = onOff(b, l) ?: return b
        return b.copy(workSec = on, restSec = off, notes = b.notes.replace("${b.workSec} seconds on, ${b.restSec} seconds off", "$on seconds on, $off seconds off"))
    }

    /** Says what changed, next to the plan's own text. Null when nothing did. */
    fun note(old: List<PlannedSet>, b: TemplateBlock, l: Level): String? {
        val a = old.firstOrNull { it.type == SetType.WORKING } ?: return null; val z = set(a, b, l)
        if (a == z) return null
        onOff(b, l)?.let { (on, off) -> if (a.durationSec == b.workSec) return "${name(l)}: $on seconds on and $off off. The plan says ${b.workSec} and ${b.restSec}." }
        fun range(x: PlannedSet) = if (x.repMax == null || x.repMax == x.repMin) "${x.repMin}" else "${x.repMin} to ${x.repMax}"
        val (now, was) = when { z.repMin != null -> "${range(z)} reps" to range(a); z.durationSec != null -> "${z.durationSec} seconds" to "${a.durationSec}"; else -> "${z.distanceM?.toInt()} meters" to "${a.distanceM?.toInt()}" }
        return "${name(l)}: $now a set. The plan says $was."
    }

    /** About two thirds of the sets, for a day when you are not feeling it. */
    fun fewer(sets: Int) = if (sets <= 1) sets else (sets * 2 + 2) / 3
}

/** Offers the next level once the dailies have become easy. */
object LevelUp {
    const val DAYS = 7
    const val ASK_AGAIN = 14L

    /** The next level, when every daily on the last [DAYS] days with dailies was finished in full at [level]. [dailies] are finished ones, and [asked] is the last time the answer was "not yet". */
    fun next(level: Level, dailies: List<WorkoutSession>, asked: java.time.LocalDate?, today: java.time.LocalDate): Level? {
        val up = Level.entries.getOrNull(level.ordinal + 1) ?: return null
        if (asked != null && today < asked.plusDays(ASK_AGAIN)) return null
        val days = dailies.groupBy { it.date }.entries.sortedByDescending { it.key }.take(DAYS)
        // A long break says nothing about how easy it is now.
        if (days.size < DAYS || days.first().key < today.minusDays(3).toString()) return null
        return up.takeIf { days.all { (_, all) -> all.all { it.full && !it.easy && it.shortTo == null && it.level == level } } }
    }
}

object Mood {
    /** True when an easier workout today would be at least the third day of them within 7 days. Dailies on one day count once. */
    fun ask(easyDays: Collection<String>, today: java.time.LocalDate): Boolean {
        val days = easyDays.toSet()
        return today.toString() !in days && days.count { it < today.toString() && it > today.minusDays(7).toString() } >= 2
    }
}
