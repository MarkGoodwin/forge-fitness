package dev.forge.fitness.system

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.forge.fitness.data.Settings
import dev.forge.fitness.domain.Countdown
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** A countdown that is running or paused. [pausedLeft] is the time left in the phase while it is paused. */
data class CountdownState(val sessionId: String, val steps: List<Countdown.Step>, val phases: List<Countdown.Phase>, val index: Int, val endsAt: Long, val pausedLeft: Long? = null) {
    val phase get() = phases[index]
    val step get() = steps[phase.step]
    fun left(now: Long) = (pausedLeft ?: (endsAt - now)).coerceIn(0, phase.seconds * 1000L)
}

/** Buzzes and speaks. Separate from the runner so the timing can be tested without a phone. */
interface Cues { fun phase(kind: Countdown.Kind, words: String); fun tick(); fun done(); fun release() }

/**
 * Runs a countdown outside any screen, so turning the phone or leaving the workout does not stop it.
 * If Android freezes the app in the background, it pauses instead of checking off sets nobody was told to do.
 */
class CountdownRunner(
    private val scope: CoroutineScope, private val cues: Cues, private val now: () -> Long = System::currentTimeMillis,
    /** Checks a set off. Seconds are null for sets that are counted in reps. */
    private val complete: suspend (setId: String, seconds: Int?) -> Unit,
) {
    private val current = MutableStateFlow<CountdownState?>(null)
    val state: StateFlow<CountdownState?> = current
    private var job: Job? = null

    @Synchronized fun start(sessionId: String, steps: List<Countdown.Step>) {
        val phases = Countdown.phases(steps); if (phases.isEmpty()) return
        begin(CountdownState(sessionId, steps, phases, 0, now() + phases[0].seconds * 1000L))
    }

    @Synchronized fun pause() { val s = current.value?.takeIf { it.pausedLeft == null } ?: return; job?.cancel(); current.value = s.copy(pausedLeft = s.left(now())) }
    @Synchronized fun resume() { val s = current.value ?: return; val left = s.pausedLeft ?: return; current.value = s.copy(endsAt = now() + left, pausedLeft = null); run() }
    @Synchronized fun stop() { job?.cancel(); job = null; if (current.value != null) { current.value = null; cues.release() } }

    /** Ends this phase now. A set that is cut short records the seconds that were done. */
    @Synchronized fun skip() {
        val s = current.value ?: return; job?.cancel()
        val done = (s.phase.seconds * 1000L - s.left(now())) / 1000
        scope.launch { finish(s, done.toInt().coerceAtLeast(1)); next(s, now()) }
    }

    private fun begin(s: CountdownState) { current.value = s; cues.phase(s.phase.kind, Countdown.words(s.steps, s.phase)); run() }

    private suspend fun finish(s: CountdownState, seconds: Int) { if (s.phase.kind == Countdown.Kind.GO) complete(s.step.setId, if (s.step.timed) seconds else null) }

    @Synchronized private fun next(s: CountdownState, from: Long) {
        // Stopped or started again while the set was being saved.
        if (current.value?.let { it.phases === s.phases && it.index == s.index } != true) return
        val p = s.phases.getOrNull(s.index + 1)
        if (p == null) { current.value = null; cues.done(); return }
        begin(s.copy(index = s.index + 1, endsAt = from + p.seconds * 1000L, pausedLeft = null))
    }

    private fun run() {
        job?.cancel()
        job = scope.launch {
            val s = current.value ?: return@launch
            if (s.phase.kind != Countdown.Kind.GO) for (sec in 3 downTo 1) { val wait = s.endsAt - sec * 1000L - now(); if (wait < 0) continue; delay(wait); cues.tick() }
            delay((s.endsAt - now()).coerceAtLeast(0))
            if (now() - s.endsAt > LATE_MS) { synchronized(this@CountdownRunner) { if (current.value == s) current.value = s.copy(pausedLeft = s.phase.seconds * 1000L) }; return@launch }
            // Saving must not be cut off halfway when the next phase replaces this job.
            withContext(NonCancellable) { finish(s, s.phase.seconds); next(s, s.endsAt) }
        }
    }

    companion object { private const val LATE_MS = 5_000L }
}

/** The phone's own voice and vibration. The voice is set up the first time it is needed, and let go when a countdown ends. */
class PhoneCues(private val context: Context, private val settings: () -> Settings) : Cues {
    private val vibrator = context.getSystemService(Vibrator::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    /** Music gets quieter while the voice speaks. */
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(sound).build()
    private var voice: TextToSpeech? = null; private var ready = false; private var waiting: String? = null; private var closing = false; private var talking = false

    private fun buzz(vararg pattern: Long) { if (settings().haptics) vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1)) }
    override fun phase(kind: Countdown.Kind, words: String) { when (kind) { Countdown.Kind.GO -> buzz(0, 450); Countdown.Kind.REST -> buzz(0, 180, 120, 180); Countdown.Kind.READY -> Unit }; say(words) }
    override fun tick() = buzz(0, 60)
    override fun done() { buzz(0, 180, 120, 180, 120, 450); say("Done."); release() }

    @Synchronized fun say(words: String) {
        if (!settings().voice) return
        closing = false
        val v = voice
        if (v == null) { waiting = words; voice = TextToSpeech(context) { status -> opened(status == TextToSpeech.SUCCESS) } }
        else if (!ready) waiting = words
        else { audio.requestAudioFocus(focus); talking = v.speak(words, TextToSpeech.QUEUE_FLUSH, null, "forge") == TextToSpeech.SUCCESS; if (!talking) audio.abandonAudioFocusRequest(focus) }
    }

    @Synchronized private fun opened(ok: Boolean) {
        val v = voice ?: return
        if (!ok) { voice = null; waiting = null; return }
        v.setAudioAttributes(sound)
        // A voice that needs the internet would stay silent in a basement gym.
        runCatching { if (v.voice?.isNetworkConnectionRequired == true) v.voices?.firstOrNull { !it.isNetworkConnectionRequired && it.locale.language == v.voice.locale.language }?.let { v.voice = it } }
        v.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) = spoken()
            @Deprecated("Required by the base class") override fun onError(id: String?) = spoken()
        })
        ready = true; val shut = closing; waiting?.let(::say); waiting = null; closing = shut; if (shut && !talking) close()
    }
    @Synchronized private fun spoken() { talking = false; audio.abandonAudioFocusRequest(focus); if (closing) close() }
    private fun close() { audio.abandonAudioFocusRequest(focus); voice?.shutdown(); voice = null; ready = false; closing = false; talking = false }
    /** Lets the last words finish first. */
    @Synchronized override fun release() { if (voice == null) return; if (ready && !talking && waiting == null) close() else closing = true }
}
