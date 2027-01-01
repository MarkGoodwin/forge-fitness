package dev.forge.fitness.data.repo

import dev.forge.fitness.data.SettingsStore
import dev.forge.fitness.domain.*
import kotlinx.coroutines.flow.*

/** Where a run through the dailies stands: this is number [at] of [of], and [next] comes after it. */
data class RunStep(val at: Int, val of: Int, val next: String?)

/** Runs several dailies one after another. The list is kept on the phone, so it survives a restart, and is dropped the next day. */
class DailyRun(private val store: SettingsStore, private val workouts: WorkoutRepository, private val library: LibraryRepository, private val activities: ActivityRepository) {
    private val today get() = activities.today().toString()

    /** Starts the first of these workouts and keeps the rest for later. False when none could be started. */
    suspend fun start(templateIds: List<String>): Boolean {
        val ids = templateIds.filter { library.plan(it) != null }; val first = ids.firstOrNull() ?: return false
        store.updatePhone { it.copy(queue = ids, queueDay = today, queueSize = ids.size) }
        workouts.start(first); return true
    }

    /** Null unless the open workout is part of a run. */
    val step: Flow<RunStep?> = combine(store.phone, workouts.open, library.templates) { p, open, templates ->
        if (open == null || p.queueDay != today || p.queue.firstOrNull() != open.templateId) null
        else RunStep(p.queueSize - p.queue.size + 1, p.queueSize, p.queue.getOrNull(1)?.let { id -> templates.find { it.id == id }?.name })
    }

    /** Call when a workout of the run is finished. Starts the next one that is still open, or returns null at the end. */
    suspend fun next(): String? {
        val p = store.phone.first(); if (p.queueDay != today) { stop(); return null }
        val done = activities.observeDay(activities.today()).first().items.filter { it.state == ItemState.DONE || it.state == ItemState.SKIPPED }.flatMap { it.activity.workouts }.toSet()
        val left = p.queue.drop(1).dropWhile { it in done }
        store.updatePhone { it.copy(queue = left) }
        for (id in left) { if (library.plan(id) != null) return workouts.start(id); store.updatePhone { it.copy(queue = it.queue.drop(1)) } }
        return null
    }

    suspend fun stop() = store.updatePhone { it.copy(queue = emptyList(), queueSize = 0) }
}
