package dev.forge.fitness.system

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.MainActivity
import dev.forge.fitness.R
import dev.forge.fitness.data.db.SessionStatus
import dev.forge.fitness.data.repo.RestAlarm
import dev.forge.fitness.domain.Days
import dev.forge.fitness.domain.Evening
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/** Runs suspend work from a receiver. The system allows about ten seconds. */
fun BroadcastReceiver.runAsync(context: Context, block: suspend (ForgeApp) -> Unit) {
    val app = context.applicationContext as ForgeApp
    val pending = goAsync()
    app.scope.launch { try { block(app) } finally { pending.finish() } }
}

/**
 * Refreshes widgets when the date may have changed. The midnight alarm does not wake the phone:
 * if it is asleep, the alarm arrives when it next wakes, before anyone can look at the widget for long.
 */
class DateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in accepted) return
        scheduleMidnight(context)
        runAsync(context) { app ->
            app.refreshWidgets(); EveningReceiver.schedule(context, app.settings.get().eveningAt)
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) app.db.sessions().open()?.restEndsAt?.takeIf { it > System.currentTimeMillis() }?.let(app.restAlarm::schedule)
        }
    }

    companion object {
        private const val MIDNIGHT = "dev.forge.fitness.MIDNIGHT"
        private val accepted = setOf(MIDNIGHT, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED)

        fun nextMidnight(now: ZonedDateTime): Long = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli() + 500

        fun scheduleMidnight(context: Context) {
            val intent = PendingIntent.getBroadcast(context, 1, Intent(context, DateReceiver::class.java).setAction(MIDNIGHT), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            context.getSystemService(AlarmManager::class.java).setExact(AlarmManager.RTC, nextMidnight(ZonedDateTime.now()), intent)
        }
    }
}

/** Once an evening, and only when something is still open and a missed day would count. */
class EveningReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = runAsync(context) { app ->
        val at = app.settings.get().eveningAt ?: return@runAsync
        schedule(context, at)
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return@runAsync
        val today = app.activities.today(); val day = app.activities.observeDay(today).first(); val holds = app.care.holds.first()
        val (title, text) = Evening.text(day, holds.holds(today), Days.kept(day, holds.minimums.find { it.date == today.toString() })) ?: return@runAsync
        val open = PendingIntent.getActivity(context, 5, MainActivity.intent(context, MainActivity.GO_TODAY), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Evening reminder", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Tells you what is still open today" })
        manager.notify(ID, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_w_strength).setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_REMINDER).setTimeoutAfter(untilMidnight()).build())
    }

    companion object {
        const val ID = 11; private const val CHANNEL = "evening"
        private fun untilMidnight() = (DateReceiver.nextMidnight(ZonedDateTime.now()) - System.currentTimeMillis()).coerceAtLeast(60_000)
        /** The next time the clock shows [minutes] after midnight. */
        fun next(now: ZonedDateTime, minutes: Int): Long {
            val time = java.time.LocalTime.of(minutes / 60 % 24, minutes % 60); val today = now.toLocalDate().atTime(time).atZone(now.zone)
            return (if (today > now) today else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)).toInstant().toEpochMilli()
        }
        fun schedule(context: Context, minutes: Int?) {
            val intent = PendingIntent.getBroadcast(context, 4, Intent(context, EveningReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT); val manager = context.getSystemService(AlarmManager::class.java)
            if (minutes == null) manager.cancel(intent) else manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next(ZonedDateTime.now(), minutes), intent)
        }
    }
}

class RestAlarmScheduler(private val context: Context) : RestAlarm {
    private val manager = context.getSystemService(AlarmManager::class.java)
    private fun intent() = PendingIntent.getBroadcast(context, 2, Intent(context, RestReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    override fun schedule(at: Long) = manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent())
    override fun cancel() { manager.cancel(intent()); context.getSystemService(NotificationManager::class.java).cancel(RestReceiver.ID) }
}

class RestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = runAsync(context) { app ->
        val session = app.db.sessions().open()?.takeIf { it.status == SessionStatus.ACTIVE && it.restEndsAt != null } ?: return@runAsync
        // The open workout screen already shows and signals the end of rest.
        if (app.workoutVisible || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return@runAsync
        val next = app.db.sessions().exercises(session.id).firstOrNull { e -> !e.skipped && app.db.sessions().sets(e.id).any { it.completedAt == null } }
        val open = PendingIntent.getActivity(context, 3, MainActivity.intent(context, MainActivity.GO_WORKOUT), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Rest timer", NotificationManager.IMPORTANCE_HIGH).apply { description = "Tells you when rest is over"; enableVibration(true) })
        manager.notify(ID, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_w_strength).setContentTitle("Rest is over")
            .setContentText(next?.let { "Next: ${it.name}" } ?: session.name).setContentIntent(open).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_ALARM).setTimeoutAfter(120_000).build())
    }
    companion object { const val ID = 10; private const val CHANNEL = "rest" }
}
