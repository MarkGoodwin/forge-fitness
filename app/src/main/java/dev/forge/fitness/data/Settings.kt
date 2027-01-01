package dev.forge.fitness.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dev.forge.fitness.data.db.Level
import dev.forge.fitness.data.db.WeightUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

enum class ThemeMode { SYSTEM, DARK, LIGHT }
/** The five colors to choose from. Purple matches the logo. */
enum class Accent(val label: String) { PURPLE("Purple"), LIME("Lime"), BLUE("Blue"), TEAL("Teal"), PINK("Pink") }

@Serializable
data class Settings(
    val unit: WeightUnit = WeightUnit.LB,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val haptics: Boolean = true,
    val restSec: Int = 90,
    val restTimer: Boolean = true,
    val restNotify: Boolean = true,
    val bodyMetrics: Boolean = false,
    val level: Level = Level.INTERMEDIATE,
    /** The year, not the age, so it stays right. */
    val birthYear: Int? = null,
    /** The walkthrough was finished or skipped. */
    val welcomed: Boolean = false,
    val accent: Accent = Accent.PURPLE,
    /** Keeps the screen on while a workout is running. */
    val keepOn: Boolean = true,
    /** Says "Go" and "Rest" during a countdown. */
    val voice: Boolean = true,
    /** Bigger buttons, and one at the bottom that does the next set. */
    val oneHanded: Boolean = false,
    /** Minutes after midnight, or null for no evening reminder. */
    val eveningAt: Int? = null,
    val backupReminder: Boolean = true,
)

/** What this phone remembers between screens. Left out of backups, because none of it means anything after a restore. */
data class PhoneState(
    /** Dailies still to run back to back, and the day they were started. */
    val queue: List<String> = emptyList(), val queueDay: String = "", val queueSize: Int = 0,
    /** The days a backup was last saved, and last put off. */
    val backedUp: String? = null, val backupLater: String? = null,
    /** The day the next level was last turned down. */
    val levelAsked: String? = null,
    /** Season tests that were put off for good, as activity id and first day. */
    val testsSkipped: Set<String> = emptySet(),
)

private val Context.phone by preferencesDataStore("phone")
private val Context.store by preferencesDataStore("settings")

class SettingsStore(private val context: Context) {
    private object K {
        val unit = stringPreferencesKey("unit"); val theme = stringPreferencesKey("theme")
        val haptics = booleanPreferencesKey("haptics"); val restSec = intPreferencesKey("restSec")
        val restTimer = booleanPreferencesKey("restTimer"); val restNotify = booleanPreferencesKey("restNotify")
        val bodyMetrics = booleanPreferencesKey("bodyMetrics"); val level = stringPreferencesKey("level"); val birthYear = intPreferencesKey("birthYear"); val welcomed = booleanPreferencesKey("welcomed")
        val accent = stringPreferencesKey("accent"); val keepOn = booleanPreferencesKey("keepOn"); val voice = booleanPreferencesKey("voice"); val oneHanded = booleanPreferencesKey("oneHanded")
        val eveningAt = intPreferencesKey("eveningAt"); val backupReminder = booleanPreferencesKey("backupReminder")
    }
    private object P {
        val queue = stringPreferencesKey("queue"); val queueDay = stringPreferencesKey("queueDay"); val queueSize = intPreferencesKey("queueSize")
        val backedUp = stringPreferencesKey("backedUp"); val backupLater = stringPreferencesKey("backupLater"); val levelAsked = stringPreferencesKey("levelAsked"); val testsSkipped = stringSetPreferencesKey("testsSkipped")
    }
    val phone: Flow<PhoneState> = context.phone.data.map { p -> PhoneState(p[P.queue].orEmpty().split(' ').filter { it.isNotEmpty() }, p[P.queueDay].orEmpty(), p[P.queueSize] ?: 0, p[P.backedUp], p[P.backupLater], p[P.levelAsked], p[P.testsSkipped].orEmpty()) }
    suspend fun updatePhone(f: (PhoneState) -> PhoneState) {
        val s = f(phone.first())
        context.phone.edit { p ->
            fun put(k: Preferences.Key<String>, v: String?) { if (v == null) p.remove(k) else p[k] = v }
            p[P.queue] = s.queue.joinToString(" "); p[P.queueDay] = s.queueDay; p[P.queueSize] = s.queueSize; put(P.backedUp, s.backedUp); put(P.backupLater, s.backupLater); put(P.levelAsked, s.levelAsked); p[P.testsSkipped] = s.testsSkipped
        }
    }
    val flow: Flow<Settings> = context.store.data.map { p ->
        val d = Settings()
        Settings(
            WeightUnit.entries.find { it.name == p[K.unit] } ?: d.unit, ThemeMode.entries.find { it.name == p[K.theme] } ?: d.theme,
            p[K.haptics] ?: d.haptics, p[K.restSec] ?: d.restSec, p[K.restTimer] ?: d.restTimer,
            p[K.restNotify] ?: d.restNotify, p[K.bodyMetrics] ?: d.bodyMetrics,
            Level.entries.find { it.name == p[K.level] } ?: d.level, p[K.birthYear], p[K.welcomed] ?: d.welcomed,
            Accent.entries.find { it.name == p[K.accent] } ?: d.accent, p[K.keepOn] ?: d.keepOn, p[K.voice] ?: d.voice, p[K.oneHanded] ?: d.oneHanded, p[K.eveningAt], p[K.backupReminder] ?: d.backupReminder,
        )
    }
    suspend fun get() = flow.first()
    suspend fun update(f: (Settings) -> Settings) {
        val s = f(get())
        context.store.edit {
            it[K.unit] = s.unit.name; it[K.theme] = s.theme.name; it[K.haptics] = s.haptics; it[K.restSec] = s.restSec
            it[K.restTimer] = s.restTimer; it[K.restNotify] = s.restNotify; it[K.bodyMetrics] = s.bodyMetrics
            it[K.level] = s.level.name; it[K.welcomed] = s.welcomed; if (s.birthYear == null) it.remove(K.birthYear) else it[K.birthYear] = s.birthYear
            it[K.accent] = s.accent.name; it[K.keepOn] = s.keepOn; it[K.voice] = s.voice; it[K.oneHanded] = s.oneHanded; it[K.backupReminder] = s.backupReminder
            if (s.eveningAt == null) it.remove(K.eveningAt) else it[K.eveningAt] = s.eveningAt
        }
    }
}
