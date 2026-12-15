package app.xolo.system

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import app.xolo.MainActivity
import app.xolo.R
import app.xolo.XoloApp
import app.xolo.debug.XoloLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Phase 6: keeps Xolo's ears and eyes working when the screen is off or another app is open.
 * Android only allows this with a "foreground service" and a notification that says so.
 *
 * The service is started from the Xolo screen (Android does not let it start the microphone or
 * camera from the background). If Android stops it, Xolo works again the next time it is opened.
 */
class XoloService : LifecycleService() {
    private var attached = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val app = application as XoloApp
        var types = 0
        if (granted(Manifest.permission.RECORD_AUDIO)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (granted(Manifest.permission.CAMERA)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (types == 0) {
            XoloLog.i(TAG, "no microphone or camera permission: nothing to keep running")
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(this, ID_RUNNING, notification(), types)
        } catch (e: Exception) {
            // E.g. Android refused because Xolo was not on screen. The screen keeps working as before.
            XoloLog.w(TAG, "could not run in the background: ${e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!attached) {
            attached = true
            app.ears.setForeground(true)
            app.eyes.detach()
            app.eyes.attach(this, rotation())
            app.body.start()
            _running.value = true
            XoloLog.i(TAG, "running in the background (microphone ${types and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0}, " +
                "camera ${types and ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA != 0})")
        }
        // Not restarted by Android on its own: the microphone and camera can't be started from the background.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (attached) {
            val app = application as XoloApp
            app.ears.setForeground(false)
            app.eyes.detach()
            app.body.stop()
            attached = false
            XoloLog.i(TAG, "stopped running in the background")
        }
        _running.value = false
        super.onDestroy()
    }

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun rotation(): Int =
        getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: 0

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, SystemAlarms.CHANNEL_RUNNING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Xolo is awake")
            .setContentText("Listening for its name and looking for you. Nothing is recorded.")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val TAG = "Service"
        private const val ID_RUNNING = 1

        private val _running = MutableStateFlow(false)
        /** True while the service holds the microphone and camera. */
        val running: StateFlow<Boolean> = _running.asStateFlow()

        private const val PREFS = "xolo_service"

        /** The "Keep running in the background" setting (on by default). */
        fun enabled(context: Context) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled", true)

        fun setEnabled(context: Context, on: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled", on).apply()
            if (!on) stop(context)
        }

        /** Call only while Xolo is on screen. */
        fun start(context: Context) {
            if (!enabled(context)) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, XoloService::class.java))
            } catch (e: Exception) {
                XoloLog.w(TAG, "could not start: ${e.javaClass.simpleName}")
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, XoloService::class.java))
        }
    }
}
