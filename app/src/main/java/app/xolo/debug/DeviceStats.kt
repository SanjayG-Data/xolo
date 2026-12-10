package app.xolo.debug

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Debug
import android.os.PowerManager
import androidx.core.content.ContextCompat

/** Phone health numbers shown in the debug overlay. */
data class DeviceStats(
    val appMemoryMb: Int,
    val freeRamMb: Long,
    val totalRamMb: Long,
    val lowMemory: Boolean,
    val batteryTempC: Float?,
    val batteryPercent: Int?,
    val charging: Boolean,
    val thermalStatus: String,
    /** 0 = cool, 1.0 = about to throttle. Null if the phone doesn't report it. */
    val thermalHeadroom: Float?,
) {
    companion object {
        fun read(context: Context): DeviceStats {
            val am = context.getSystemService(ActivityManager::class.java)
            val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }

            val battery = ContextCompat.registerReceiver(
                context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            val tempTenths = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0

            val pm = context.getSystemService(PowerManager::class.java)
            val headroom = runCatching { pm.getThermalHeadroom(10) }.getOrNull()

            return DeviceStats(
                appMemoryMb = (Debug.getPss() / 1024).toInt(),
                freeRamMb = mem.availMem / (1024 * 1024),
                totalRamMb = mem.totalMem / (1024 * 1024),
                lowMemory = mem.lowMemory,
                batteryTempC = tempTenths?.takeIf { it != Int.MIN_VALUE }?.let { it / 10f },
                batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else null,
                charging = plugged != 0,
                thermalStatus = thermalName(pm.currentThermalStatus),
                thermalHeadroom = headroom?.takeIf { !it.isNaN() },
            )
        }

        private fun thermalName(status: Int) = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "none (cool)"
            PowerManager.THERMAL_STATUS_LIGHT -> "light"
            PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
            PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
            else -> "unknown ($status)"
        }
    }
}
