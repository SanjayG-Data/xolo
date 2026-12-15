package app.xolo.system

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import app.xolo.debug.XoloLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Watches the phone's temperature (Android's thermal status and the battery temperature).
 * Warm: fewer camera frames and shorter replies. Hot: a sweaty face, no camera and no thinking
 * until it cools down. The rules are in [HeatRules] (plain code, unit-tested).
 */
class PhoneHealth(context: Context, scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val power = appContext.getSystemService(PowerManager::class.java)

    private val _heat = MutableStateFlow(Heat.COOL)
    val heat: StateFlow<Heat> = _heat.asStateFlow()

    @Volatile private var thermal = PowerManager.THERMAL_STATUS_NONE
    @Volatile var batteryTempC: Float? = null
        private set

    init {
        thermal = runCatching { power.currentThermalStatus }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        runCatching {
            power.addThermalStatusListener(ContextCompat.getMainExecutor(appContext)) { status ->
                thermal = status
                update()
            }
        }
        scope.launch {
            while (true) {
                batteryTempC = readBatteryTemp()
                update()
                delay(60_000)
            }
        }
    }

    private fun readBatteryTemp(): Float? = runCatching {
        val battery = ContextCompat.registerReceiver(
            appContext, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.let { it / 10f }
    }.getOrNull()

    private fun update() {
        val next = HeatRules.next(_heat.value, thermal, batteryTempC)
        if (next != _heat.value) {
            XoloLog.i(TAG, "phone is ${next.name.lowercase()} (thermal status $thermal, battery ${batteryTempC ?: "?"} °C)")
            _heat.value = next
        }
    }

    fun describe(): String = "Heat: ${_heat.value.name.lowercase()} (thermal status $thermal, battery ${batteryTempC?.let { "%.1f °C".format(it) } ?: "?"})"

    private companion object { const val TAG = "Health" }
}
