package app.xolo.senses

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import app.xolo.debug.XoloLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phone's own senses: accelerometer (shaken, picked up, face-down), proximity
 * (covered) and light (dark room). Runs while Xolo is on screen (Phase 6: always).
 * These sensors are cheap; nothing here is saved.
 */
class BodySenses(context: Context) {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val accel = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val proximity = sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val light = sensors?.getDefaultSensor(Sensor.TYPE_LIGHT)

    /** Called on the main thread. */
    var onMotion: (MotionEvent) -> Unit = {}

    private val _covered = MutableStateFlow(false)
    val covered: StateFlow<Boolean> = _covered.asStateFlow()

    private val _lux = MutableStateFlow(-1f)
    /** Room light in lux (-1 = no light sensor). */
    val lux: StateFlow<Float> = _lux.asStateFlow()

    private val _faceDown = MutableStateFlow(false)
    val faceDown: StateFlow<Boolean> = _faceDown.asStateFlow()

    private val motion = MotionDetector()
    private var running = false

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            when (e.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    val ev = motion.feed(e.values[0], e.values[1], e.values[2], SystemClock.elapsedRealtime())
                    if (ev != null) {
                        _faceDown.value = motion.faceDown
                        XoloLog.i(TAG, "motion: ${ev.name.lowercase()}")
                        onMotion(ev)
                    }
                }
                Sensor.TYPE_PROXIMITY -> {
                    val near = e.values[0] < (e.sensor.maximumRange.takeIf { it > 0f } ?: 5f)
                    if (near != _covered.value) {
                        _covered.value = near
                        XoloLog.v(TAG) { "proximity: ${if (near) "covered" else "free"}" }
                    }
                }
                Sensor.TYPE_LIGHT -> {
                    val v = e.values[0]
                    // Smooth it a little (the screen's own light flickers the reading).
                    _lux.value = if (_lux.value < 0f) v else _lux.value * 0.7f + v * 0.3f
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    fun start() {
        if (running || sensors == null) return
        running = true
        accel?.let { sensors.registerListener(listener, it, 20_000) } // ~50 per second
        proximity?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        light?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        XoloLog.i(TAG, "senses on (accelerometer ${accel != null}, proximity ${proximity != null}, light ${light != null})")
    }

    fun stop() {
        if (!running) return
        running = false
        sensors?.unregisterListener(listener)
        XoloLog.i(TAG, "senses off")
    }

    private companion object { const val TAG = "Senses" }
}
