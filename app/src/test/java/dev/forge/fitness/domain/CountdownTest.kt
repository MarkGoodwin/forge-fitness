package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.SessionExerciseDetail
import dev.forge.fitness.system.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CountdownTest {
    private fun row(name: String, sets: Int, sec: Int? = 30, rest: Int? = 30, type: BlockType = BlockType.STRAIGHT, work: Int? = null, interval: Int? = null, done: Int = 0) = SessionExerciseDetail(
        SessionExercise(id = name, sessionId = "", position = 0, name = name, tracking = if (sec == null) Tracking.REPS else Tracking.DURATION, groupId = if (type == BlockType.STRAIGHT) null else "g", groupType = type, restSec = rest, workSec = work, intervalSec = interval),
        List(sets) { LoggedSet(id = "$name$it", sessionExerciseId = name, position = it, planDurationSec = sec, planRepMin = if (sec == null) 20 else null, completedAt = if (it < done) 1 else null) })

    @Test fun intervalsGoOnAndOffWithoutARestAtTheEnd() {
        val e = row("Ab bike", 3, type = BlockType.INTERVAL, work = 30, interval = 60); val s = Countdown.steps(listOf(e), e, 90)
        assertEquals(listOf("READY 10", "GO 30", "REST 30", "GO 30", "REST 30", "GO 30"), Countdown.phases(s).map { "${it.kind} ${it.seconds}" })
        assertEquals("3 sets, 30 sec on and 30 off", Countdown.describe(s))
        assertEquals("the interval wins over the exercise's own rest", listOf(30, 30, 30), row("Ab bike", 3, rest = 90, type = BlockType.INTERVAL, work = 30, interval = 60).let { Countdown.steps(listOf(it), it, 90) }.map { it.rest })
        assertEquals(listOf("Get ready. Ab bike.", "Go.", "Rest.", "Go.", "Rest. Last set is next.", "Last set. Go."), Countdown.phases(s).map { Countdown.words(s, it) })
    }

    @Test fun circuitsRunRoundByRound() {
        fun order(work: Int?) = listOf(row("Plank", 2, 20, 30, BlockType.CIRCUIT, work), row("Hang", 2, 40, 30, BlockType.CIRCUIT, work)).let { l -> Countdown.steps(l, l[0], 90) }
        assertEquals(listOf("Plank0" to 0, "Hang0" to 30, "Plank1" to 0, "Hang1" to 30), order(null).map { it.setId to it.rest }); assertEquals(listOf(30, 30, 30, 30), order(20).map { it.rest })
        assertEquals("Hang. Go.", Countdown.phases(order(null)).first { it.kind == Countdown.Kind.GO && it.step == 1 }.let { Countdown.words(order(null), it) })
    }

    @Test fun repsNeedAnIntervalAndDoneSetsAreLeftOut() {
        val reps = row("Push-up", 5, null, 0, BlockType.INTERVAL, interval = 60, done = 2); val s = Countdown.steps(listOf(reps), reps, 90)
        assertEquals(listOf(60, 60, 60), s.map { it.work }); assertFalse(s[0].timed); assertEquals(3, s[0].set); assertEquals("3 sets, one every 60 sec", Countdown.describe(s)); assertEquals(4, Countdown.phases(s).size)
        val plain = row("Push-up", 5, null); assertTrue(Countdown.steps(listOf(plain), plain, 90).isEmpty()); assertEquals("no rest planned uses the default", 90, row("Plank", 2, rest = null).let { Countdown.steps(listOf(it), it, 90)[0].rest })
    }

    private class Heard : Cues { val log = mutableListOf<String>(); override fun phase(kind: Countdown.Kind, words: String) { log += words }; override fun tick() { log += "tick" }; override fun done() { log += "done" }; override fun release() { log += "release" } }
    private val two = row("Plank", 2, 20, 10).let { Countdown.steps(listOf(it), it, 90) }

    @Test fun theRunnerChecksOffSetsOnTime() = runTest {
        val heard = Heard(); val saved = mutableListOf<Triple<String, Int?, Long>>(); val r = CountdownRunner(backgroundScope, heard, { testScheduler.currentTime }) { id, sec -> saved += Triple(id, sec, testScheduler.currentTime) }
        r.start("s", two); advanceTimeBy(10_001); assertEquals(Countdown.Kind.GO, r.state.value!!.phase.kind); assertEquals(listOf("Get ready. Plank.", "tick", "tick", "tick", "Go."), heard.log)
        advanceTimeBy(60_000); assertEquals(listOf(Triple("Plank0", 20, 30_000L), Triple("Plank1", 20, 60_000L)), saved); assertNull(r.state.value); assertEquals("done", heard.log.last())
    }

    @Test fun pausingSkippingAndStopping() = runTest {
        val saved = mutableListOf<Pair<String, Int?>>(); val r = CountdownRunner(backgroundScope, Heard(), { testScheduler.currentTime }) { id, sec -> saved += id to sec }
        r.start("s", two); advanceTimeBy(15_000); r.pause(); advanceTimeBy(100_000); assertTrue(saved.isEmpty()); assertEquals(15_000L, r.state.value!!.left(testScheduler.currentTime))
        r.resume(); advanceTimeBy(2_000); r.skip(); runCurrent(); assertEquals(listOf<Pair<String, Int?>>("Plank0" to 7), saved); assertEquals(Countdown.Kind.REST, r.state.value!!.phase.kind)
        r.skip(); runCurrent(); assertEquals("skipping a rest saves nothing", 1, saved.size); assertEquals(Countdown.Kind.GO, r.state.value!!.phase.kind)
        r.stop(); advanceTimeBy(60_000); assertEquals(1, saved.size); assertNull(r.state.value)
    }

    @Test fun aFrozenAppPausesInsteadOfInventingSets() = runTest {
        var frozen = 0L; val saved = mutableListOf<String>(); val r = CountdownRunner(backgroundScope, Heard(), { testScheduler.currentTime + frozen }) { id, _ -> saved += id }
        r.start("s", two); advanceTimeBy(11_000); frozen = 600_000; advanceTimeBy(60_000)
        assertTrue(saved.isEmpty()); assertEquals(20_000L, r.state.value!!.pausedLeft)
    }
}
