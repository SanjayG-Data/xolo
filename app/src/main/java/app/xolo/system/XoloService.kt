package app.xolo.system

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.xolo.MainActivity
import app.xolo.R
import app.xolo.XoloApp
import app.xolo.debug.XoloLog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Phase 6: keeps Xolo's ears and eyes working when the screen is off or another app is open.
 * Android only allows this with a "foreground service" and a notification that says so.
 *
 * Two ways to start:
 * - From the Xolo screen ([start]): holds the microphone and camera (Android does not let it
 *   start those from the background). If Android stops it, it works again when Xolo is opened.
 * - From an alarm ([startForRing]) while the app was not running: a short service that only keeps
 *   Xolo awake while the alarm rings, then stops.
 *
 * Android rule: a service started with startForegroundService must call startForeground before
 * it stops, or the app crashes. So every path below calls startForeground first.
 */
class XoloService : LifecycleService() {
    private var attached = false
    private var ringJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_RING) {
            onRing()
            return START_NOT_STICKY
        }
        val app = application as XoloApp
        var types = 0
        if (granted(Manifest.permission.RECORD_AUDIO)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (granted(Manifest.permission.CAMERA)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        val ok = types != 0 && runCatching { ServiceCompat.startForeground(this, ID_RUNNING, notification(AWAKE_TEXT), types) }
            .onFailure { XoloLog.w(TAG, "could not run in the background: ${it.javaClass.simpleName}") }
            .isSuccess
        if (!ok) {
            // Nothing to keep running (or Android said no). The screen keeps working as before.
            if (!attached) stopQuietly()
            return START_NOT_STICKY
        }
        ringJob?.cancel()
        if (!attached) {
            attached = true
            app.wakeUp()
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

    /** An alarm went off while Xolo was not running in the background: stay awake while it rings. */
    private fun onRing() {
        if (attached) return // already running with the microphone: nothing extra needed
        if (!startPlain()) { stopSelf(); return }
        val app = application as XoloApp
        ringJob?.cancel()
        ringJob = lifecycleScope.launch {
            delay(3_000) // let the skills notice the alarm
            var waited = 0L
            while (app.skills.isRinging.value && waited < RING_MAX_MS) { delay(1_000); waited += 1_000 }
            if (!attached) stopSelf()
        }
    }

    /** Called when a "short service" runs too long (Android 14+). */
    override fun onTimeout(startId: Int) {
        if (!attached) stopSelf()
    }

    /** startForeground with a type that needs no permission ("short service" on Android 14+). */
    private fun startPlain(): Boolean {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
        return runCatching { ServiceCompat.startForeground(this, ID_RUNNING, notification(SHORT_TEXT), type) }
            .onFailure { XoloLog.w(TAG, "could not start the short service: ${it.javaClass.simpleName}") }
            .isSuccess
    }

    /** Stops without breaking Android's rule (startForeground must come first). */
    private fun stopQuietly() {
        startPlain()
        stopSelf()
    }

    override fun onDestroy() {
        if (attached) {
            val app = application as XoloApp
            val back = handBack
            if (back != null) {
                back() // Xolo is on screen: the screen takes the senses back
            } else {
                app.ears.setForeground(false)
                app.eyes.detach()
                app.body.stop()
            }
            attached = false
            XoloLog.i(TAG, "stopped running in the background")
        }
        _running.value = false
        super.onDestroy()
    }

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun rotation(): Int =
        getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: 0

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, SystemAlarms.CHANNEL_RUNNING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Xolo is awake")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val TAG = "Service"
        private const val ID_RUNNING = 1
        private const val ACTION_RING = "app.xolo.SERVICE_RING"
        private const val AWAKE_TEXT = "Listening for its name and looking for you. Nothing is recorded."
        private const val SHORT_TEXT = "Ringing a timer or alarm."
        /** Android allows a short service about 3 minutes; stop before that. */
        private const val RING_MAX_MS = 150_000L

        private val _running = MutableStateFlow(false)
        /** True while the service holds the microphone and camera. */
        val running: StateFlow<Boolean> = _running.asStateFlow()

        /** Set by the Xolo screen while it is visible: takes the senses back if the service stops. */
        @Volatile var handBack: (() -> Unit)? = null

        private const val PREFS = "xolo_service"

        /** The "Keep running in the background" setting (on by default). */
        fun enabled(context: Context) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled", true)

        fun setEnabled(context: Context, on: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled", on).apply()
            if (!on) stop(context)
        }

        private fun hasSenses(context: Context) =
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        /** Call only while Xolo is on screen. Does nothing without the microphone or camera permission. */
        fun start(context: Context) {
            if (!enabled(context) || !hasSenses(context)) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, XoloService::class.java))
            } catch (e: Exception) {
                XoloLog.w(TAG, "could not start: ${e.javaClass.simpleName}")
            }
        }

        /** From the alarm receiver (Android allows this right after an exact alarm). */
        fun startForRing(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, XoloService::class.java).setAction(ACTION_RING))
            } catch (e: Exception) {
                XoloLog.w(TAG, "could not start for the alarm: ${e.javaClass.simpleName}")
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, XoloService::class.java))
        }
    }
}
