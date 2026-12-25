package com.shloka.reminder

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import java.time.ZonedDateTime

object Alarms {
    const val SHOW = "com.shloka.reminder.SHOW"
    const val STOP_RINGING = "com.shloka.reminder.STOP_RINGING"
    const val EXTRA_REMINDER = "reminder"
    const val EXTRA_SHLOKA = "shloka"
    const val EXTRA_RING = "ring"
    const val NOTIFICATION_ID = 1

    private const val RINGING_CHANNEL = "ringing"
    private const val QUIET_CHANNEL = "quiet"
    private const val RING_FOR_MS = 60_000L
    private const val SNOOZE_MS = 10 * 60_000L

    fun createChannels(context: Context) {
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val ringing = NotificationChannel(
            RINGING_CHANNEL, "Shloka with alarm sound", NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(sound, attributes)
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val quiet = NotificationChannel(
            QUIET_CHANNEL, "Silent shloka", NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notifications(context).createNotificationChannels(listOf(ringing, quiet))
    }

    fun scheduleAll(context: Context) =
        Store.get(context).data.value.reminders.forEach { schedule(context, it) }

    fun schedule(context: Context, reminder: Reminder) {
        val operation = reminderIntent(context, reminder.id)
        val at = reminder.nextAfter(ZonedDateTime.now())
        if (at == null) alarms(context).cancel(operation)
        else setAlarm(context, at.toInstant().toEpochMilli(), operation)
    }

    fun cancel(context: Context, reminder: Reminder) =
        alarms(context).cancel(reminderIntent(context, reminder.id))

    fun snooze(context: Context, shlokaId: String, ring: Boolean) =
        showIn(context, SNOOZE_MS, "snooze", shlokaId, ring)

    /** Shows the next shloka shortly, so the user can lock the phone and see how it looks. */
    fun tryOut(context: Context) = showIn(context, 10_000, "tryout", null, true)

    private fun showIn(context: Context, ms: Long, name: String, shlokaId: String?, ring: Boolean) {
        val intent = receiverIntent(context, SHOW, name)
            .putExtra(EXTRA_SHLOKA, shlokaId).putExtra(EXTRA_RING, ring)
        setAlarm(context, System.currentTimeMillis() + ms, broadcast(context, intent))
    }

    @SuppressLint("MissingPermission") // canScheduleExact() is checked
    private fun setAlarm(context: Context, at: Long, operation: PendingIntent) {
        if (canScheduleExact(context)) {
            val openApp = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            alarms(context).setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp), operation)
        } else {
            alarms(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
        }
    }

    fun canScheduleExact(context: Context) =
        Build.VERSION.SDK_INT < 31 || alarms(context).canScheduleExactAlarms()

    fun canShowFullScreen(context: Context) =
        Build.VERSION.SDK_INT < 34 || notifications(context).canUseFullScreenIntent()

    @SuppressLint("MissingPermission") // canScheduleExact() is checked
    fun show(context: Context, shloka: Shloka, ring: Boolean) {
        val popup = PopupActivity.intent(context, shloka.id, ring)
        val open = PendingIntent.getActivity(
            context, 1, popup, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = notification(context, shloka, if (ring) RINGING_CHANNEL else QUIET_CHANNEL, open)
            .setFullScreenIntent(open, true)
            .build()
        if (ring) {
            notification.flags = notification.flags or Notification.FLAG_INSISTENT
            val stop = stopRingingIntent(context, shloka.id)
            val at = System.currentTimeMillis() + RING_FOR_MS
            if (canScheduleExact(context)) {
                alarms(context).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, stop)
            } else {
                alarms(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, stop)
            }
        }
        notifications(context).notify(NOTIFICATION_ID, notification)

        // While the phone is in use Android turns a full-screen notification into a banner.
        // With "display over other apps" the shloka may open directly instead.
        if (Settings.canDrawOverlays(context)) context.startActivity(popup)
    }

    /** Replaces an unanswered ringing notification with a silent one that stays to be read. */
    fun stopRinging(context: Context, shloka: Shloka) {
        val manager = notifications(context)
        if (manager.activeNotifications.none { it.id == NOTIFICATION_ID }) return
        val open = PendingIntent.getActivity(
            context, 2, PopupActivity.intent(context, shloka.id, false),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            NOTIFICATION_ID,
            notification(context, shloka, QUIET_CHANNEL, open).setSilent(true).build(),
        )
    }

    /** The user has seen the shloka: stop the sound and clear the notification. */
    fun acknowledge(context: Context) {
        notifications(context).cancel(NOTIFICATION_ID)
        alarms(context).cancel(stopRingingIntent(context, null))
    }

    private fun notification(context: Context, shloka: Shloka, channel: String, open: PendingIntent) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(shloka.reference)
            .setContentText(shloka.translation.ifEmpty { shloka.sanskrit })
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    listOf(shloka.sanskrit, shloka.translation)
                        .filter { it.isNotEmpty() }.joinToString("\n\n")
                )
            )
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(channel == QUIET_CHANNEL)
            .setAutoCancel(true)
            .setContentIntent(open)

    private fun reminderIntent(context: Context, id: String) = broadcast(
        context, receiverIntent(context, SHOW, "reminder/$id").putExtra(EXTRA_REMINDER, id),
    )

    private fun stopRingingIntent(context: Context, shlokaId: String?) = broadcast(
        context, receiverIntent(context, STOP_RINGING, "stop").putExtra(EXTRA_SHLOKA, shlokaId),
    )

    // The data URI is what makes each alarm distinct to AlarmManager.
    private fun receiverIntent(context: Context, action: String, name: String) =
        Intent(context, AlarmReceiver::class.java).setAction(action).setData("shloka:$name".toUri())

    private fun broadcast(context: Context, intent: Intent) = PendingIntent.getBroadcast(
        context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)
    private fun notifications(context: Context) =
        context.getSystemService(NotificationManager::class.java)
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store.get(context)
        val data = store.data.value
        val requested = data.shlokas.find { it.id == intent.getStringExtra(Alarms.EXTRA_SHLOKA) }

        if (intent.action == Alarms.STOP_RINGING) {
            requested?.let { Alarms.stopRinging(context, it) }
            return
        }

        val reminderId = intent.getStringExtra(Alarms.EXTRA_REMINDER)
        val reminder = data.reminders.find { it.id == reminderId }
        if (reminderId != null) {
            if (reminder == null || !reminder.enabled) return
            Alarms.schedule(context, reminder)
        }
        val shloka = requested ?: data.choose(reminder) ?: return
        store.update { it.copy(lastShownId = shloka.id) }
        Alarms.show(context, shloka, reminder?.ring ?: intent.getBooleanExtra(Alarms.EXTRA_RING, true))
    }
}

/** Alarms are lost on reboot and shift with the clock, so set them again. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Alarms.scheduleAll(context)
}
