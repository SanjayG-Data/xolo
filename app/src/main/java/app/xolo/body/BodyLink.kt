package app.xolo.body

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import app.xolo.brain.Emotion
import app.xolo.brain.PetBrain
import app.xolo.brain.PetState
import app.xolo.debug.XoloLog
import app.xolo.senses.Eyesight
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Phase 7: the optional robot body (an ESP32 with two servos, see docs/BODY.md).
 * Over Bluetooth Low Energy it sends where your face is (at most 10 times a second) and
 * Xolo's emotions; the body turns to look at you and nods or shakes along.
 * Commands are short text, the same as in firmware/xolo_body/xolo_body.ino.
 */
@SuppressLint("MissingPermission") // every Bluetooth call is behind hasPermission()
class BodyLink(context: Context, private val scope: CoroutineScope, private val brain: PetBrain, private val eyes: Eyesight) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("xolo_body", Context.MODE_PRIVATE)
    private val adapter: BluetoothAdapter? = appContext.getSystemService(BluetoothManager::class.java)?.adapter

    private val _status = MutableStateFlow("no body paired")
    val status: StateFlow<String> = _status.asStateFlow()
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var command: BluetoothGattCharacteristic? = null
    private var scanning: ScanCallback? = null
    private var reconnectJob: Job? = null
    @Volatile private var writeDone: CompletableDeferred<Boolean>? = null
    private val events = Channel<String>(capacity = 16)
    @Volatile private var look: String? = null
    private var lastLookSent: Pair<Int, Int>? = null

    val paired get() = prefs.getString(KEY_ADDRESS, null) != null

    fun supported() = adapter != null && appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    fun hasPermission() = PERMISSIONS.all { appContext.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    init {
        scope.launch { sendLoop() }
        scope.launch { followFace() }
        scope.launch { followFeelings() }
        reconnect(delayMs = 0)
        // Bluetooth switched back on: reconnect to the paired body.
        ContextCompat.registerReceiver(appContext, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                    BluetoothAdapter.STATE_ON -> if (command == null) reconnect(delayMs = 1_000)
                    BluetoothAdapter.STATE_OFF -> { reconnectJob?.cancel(); disconnect(); if (paired) _status.value = "Bluetooth is off" }
                }
            }
        }, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** The Nearby devices permission may have just been given: connect to a paired body. */
    fun permissionChanged() {
        if (paired && command == null && gatt == null && scanning == null && hasPermission()) reconnect(delayMs = 0)
    }

    /** Looks for a body nearby (15 s) and pairs with the first one found. */
    fun findAndConnect() {
        if (!supported()) { _status.value = "this phone has no Bluetooth Low Energy"; return }
        if (!hasPermission()) { _status.value = "allow Nearby devices first"; return }
        val a = adapter ?: return
        if (!a.isEnabled) { _status.value = "Bluetooth is off: switch it on and try again"; return }
        val scanner = a.bluetoothLeScanner ?: run { _status.value = "Bluetooth is not ready"; return }
        stopScan()
        disconnect()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (scanning !== this) return
                stopScan()
                XoloLog.i(TAG, "found a body")
                prefs.edit().putString(KEY_ADDRESS, result.device.address).apply()
                connect(result.device, auto = false)
            }

            override fun onScanFailed(errorCode: Int) {
                _status.value = "search failed (error $errorCode)"
                scanning = null
            }
        }
        scanning = callback
        _status.value = "looking for the body… (switch it on, keep it close)"
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        runCatching { scanner.startScan(listOf(filter), settings, callback) }.onFailure {
            _status.value = "search failed: ${it.javaClass.simpleName}"; scanning = null; return
        }
        scope.launch {
            delay(15_000)
            if (scanning === callback) { stopScan(); _status.value = "no body found (is it switched on?)" }
        }
    }

    /** Forgets the paired body. */
    fun forget() {
        prefs.edit().remove(KEY_ADDRESS).apply()
        reconnectJob?.cancel()
        disconnect()
        _status.value = "no body paired"
    }

    /** For the test buttons: N = nod, S = shake, C = look ahead, or an emotion tag. */
    fun test(what: String) {
        events.trySend(if (what.length == 1) what else "E$what")
    }

    private fun stopScan() {
        val cb = scanning ?: return
        scanning = null
        if (hasPermission()) runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
    }

    private fun reconnect(delayMs: Long) {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            val address = prefs.getString(KEY_ADDRESS, null) ?: return@launch
            val a = adapter
            if (a == null || !supported() || !hasPermission() || !a.isEnabled) {
                _status.value = "paired, but Bluetooth is off or not allowed"
                return@launch
            }
            // Auto-connect: Android connects whenever the body comes into range (no battery-hungry scanning).
            runCatching { a.getRemoteDevice(address) }.getOrNull()?.let { connect(it, auto = true) }
        }
    }

    @Suppress("DEPRECATION") // the newer API 37 form is not used yet; this one still works there
    private fun connect(device: BluetoothDevice, auto: Boolean) {
        disconnect()
        _status.value = if (auto) "waiting for the body to be in range…" else "connecting…"
        gatt = runCatching { device.connectGatt(appContext, auto, callback, BluetoothDevice.TRANSPORT_LE) }.getOrNull()
        if (gatt == null) _status.value = "could not connect"
    }

    private fun disconnect() {
        command = null
        _connected.value = false
        gatt?.let { g -> if (hasPermission()) runCatching { g.disconnect(); g.close() } }
        gatt = null
        writeDone?.complete(false)
    }

    private val callback = object : BluetoothGattCallback() {
        // These run on a Bluetooth thread: hop to the main thread, then check it is still the current link.
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            scope.launch {
                if (g !== gatt) return@launch
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    _status.value = "connected, setting up…"
                    if (hasPermission()) g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    XoloLog.i(TAG, "body disconnected (status $status)")
                    disconnect()
                    _status.value = "body out of range or off (will reconnect)"
                    reconnect(delayMs = 5_000)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            scope.launch {
                if (g !== gatt) return@launch
                val ch = if (status == BluetoothGatt.GATT_SUCCESS) g.getService(SERVICE)?.getCharacteristic(COMMAND) else null
                if (ch == null) {
                    XoloLog.w(TAG, "body setup failed (status $status)")
                    disconnect()
                    _status.value = if (status == BluetoothGatt.GATT_SUCCESS) "this device is not a Xolo body"
                        else "setup failed, trying again…"
                    if (status != BluetoothGatt.GATT_SUCCESS) reconnect(delayMs = 10_000)
                    return@launch
                }
                command = ch
                lastLookSent = null
                _connected.value = true
                _status.value = "connected"
                XoloLog.i(TAG, "body connected")
                events.trySend(if (brain.state.value.state == PetState.SLEEPING) "Z" else "W")
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeDone?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }
    }

    /** Sends events first, then the newest face position, at most 10 times a second. */
    private suspend fun sendLoop() {
        while (true) {
            delay(100)
            if (command == null) {
                while (events.tryReceive().isSuccess) Unit // nothing to send to: drop old ones
                look = null
                _connected.first { it } // sleep until a body is connected (no wakeups without one)
                continue
            }
            while (true) {
                val e = events.tryReceive().getOrNull() ?: break
                write(e)
            }
            look?.let { look = null; write(it) }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun write(text: String): Boolean {
        val g = gatt ?: return false
        val ch = command ?: return false
        if (!hasPermission()) return false
        val bytes = text.toByteArray(Charsets.US_ASCII)
        val done = CompletableDeferred<Boolean>()
        writeDone = done
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(ch, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS
            } else {
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                ch.value = bytes
                g.writeCharacteristic(ch)
            }
        }.getOrDefault(false)
        if (!started) return false
        return withTimeoutOrNull(500) { done.await() } ?: false
    }

    /** The face position, as -100..100 numbers; only sent when it moved a little. */
    private suspend fun followFace() {
        eyes.face.collect { face ->
            if (face == null || command == null) return@collect
            val x = (face.x * 100).roundToInt().coerceIn(-100, 100)
            val y = (face.y * 100).roundToInt().coerceIn(-100, 100)
            val last = lastLookSent
            if (last != null && abs(last.first - x) < 3 && abs(last.second - y) < 3) return@collect
            lastLookSent = x to y
            look = "L$x,$y"
        }
    }

    /** Emotions become gestures; sleeping lowers the head. */
    private suspend fun followFeelings() {
        var lastState: PetState? = null
        var lastEmotion: Emotion? = null
        brain.state.collect { s ->
            if (s.state == PetState.SLEEPING && lastState != PetState.SLEEPING) events.trySend("Z")
            else if (s.state != PetState.SLEEPING && lastState == PetState.SLEEPING) events.trySend("W")
            val showing = s.state == PetState.REACTING || s.state == PetState.SPEAKING || s.state == PetState.OVERHEATED
            if (showing && s.emotion != lastEmotion && s.emotion != Emotion.NEUTRAL) events.trySend("E${s.emotion.tag}")
            lastState = s.state
            lastEmotion = if (showing) s.emotion else null
        }
    }

    companion object {
        private const val TAG = "Body"
        private const val KEY_ADDRESS = "address"
        val SERVICE: UUID = UUID.fromString("556e86db-3158-4d75-baf5-40c73388caa8")
        val COMMAND: UUID = UUID.fromString("bf94f6d7-4285-4ebf-bef8-e53812fa04b3")
        val PERMISSIONS = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    }
}
