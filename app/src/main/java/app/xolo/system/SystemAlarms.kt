package app.xolo.system

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.xolo.MainActivity
import app.xolo.R
import app.xolo.XoloApp
import app.xolo.debug.XoloLog

/**
 * Phase 6: timers, alarms and reminders also ring when Android has stopped Xolo or the screen is off.
 * The next one is handed to Android's alarm clock; at that moment Android starts Xolo (if needed) and
 * the skills ring it as usual. A notification with "Stop" shows while it rings.
 */
object SystemAlarms {
    private const val TAG = "SystemAlarms"
    const val CHANNEL_ALARMS = "xolo_alarms"
    const val CHANNEL_RUNNING = "xolo_running"
    const val ID_RINGING = 2
    const val ACTION_RING = "app.xolo.RING"
    const val ACTION_STOP = "app.xolo.STOP_RINGING"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALARMS, "Timers and alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Shown while a timer, alarm or reminder rings (Xolo plays its own sound)."
                setSound(null, null)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RUNNING, "Xolo is awake", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Android needs this while Xolo listens and watches in the background."
                setShowBadge(false)
            },
        )
    }

    /** Hands the next ring time to Android (or cancels it when there is none). */
    fun schedule(context: Context, atMs: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        val operation = PendingIntent.getBroadcast(
            context, 0, Intent(context, AlarmReceiver::class.java).setAction(ACTION_RING),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (atMs == null) { am.cancel(operation); return }
        try {
            if (am.canScheduleExactAlarms()) {
                val show = PendingIntent.getActivity(
                    context, 1, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(atMs, show), operation)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, operation) // may be a few minutes late
                XoloLog.w(TAG, "exact alarms not allowed: the alarm may ring a little late")
            }
        } catch (e: SecurityException) {
            XoloLog.w(TAG, "could not schedule: ${e.message}")
        }
    }

    /** The notification while something rings ("Stop" stops it). */
    fun showRinging(context: Context, text: String) {
        if (!canNotify(context)) return
        val open = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getBroadcast(
            context, 2, Intent(context, AlarmReceiver::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ALARMS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Xolo")
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            // With the screen off this brings Xolo's face up, like an alarm clock app.
            .setFullScreenIntent(open, true)
            .setDeleteIntent(stop)
            .addAction(0, "Stop", stop)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_RINGING, n) }
    }

    fun hideRinging(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(ID_RINGING) }
    }

    fun canNotify(context: Context) =
        (android.os.Build.VERSION.SDK_INT < 33 || // no notification permission before Android 13
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()
}

/** Android's alarm clock went off (ring now), or "Stop" was tapped on the notification. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as XoloApp // starting the app also starts the skills
        when (intent.action) {
            SystemAlarms.ACTION_STOP -> {
                app.skills.dismissAlarm()
                SystemAlarms.hideRinging(context) // also a leftover one from before Xolo was restarted
            }
            else -> {
                app.skills.checkNow()
                // If Xolo isn't running in the background, a short service keeps it awake while it rings
                // (otherwise Android may pause the app before the sound plays).
                if (!XoloService.running.value) XoloService.startForRing(context)
            }
        }
    }
}

/** After the phone restarts or Xolo is updated: starting the app re-schedules the next alarm. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Only the system's own messages (other apps can't send these two).
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        XoloLog.i("Boot", "started after ${intent.action?.substringAfterLast('.')?.lowercase()}")
        (context.applicationContext as XoloApp).skills.checkNow()
    }
}
