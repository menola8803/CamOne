package se.snc.camera.util

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * Bluetooth-fjärrkontroller: Android visar dem som externa indataenheter, så appen ser dem utan någon
 * Bluetooth-behörighet. Namnet är det som syns i telefonens Bluetooth-inställningar. Hörlurars
 * mediaknappar (AVRCP) räknas inte, och inte heller telefonens egna knappenheter som Android också
 * kallar externa (t.ex. "uinput_nav" för fingeravtrycks- eller gestnavigering). När Bluetooth är av
 * räknas ingen enhet. Om Bluetooth är på går att läsa utan behörighet från Android 12.
 */

private const val TAG = "SncCamera"

/** Ett tryck på en Bluetooth-fjärrkontroll: dess namn och när (elapsedRealtime, ms). */
data class BtPress(val name: String, val atMs: Long)

/** Bluetooth av, på utan fjärrkontroll, eller en fjärrkontroll ansluten. */
enum class BtState { OFF, NONE, CONNECTED }

object BtRemotes {
    private val _names = MutableStateFlow<List<String>>(emptyList())
    /** Namnen på de anslutna fjärrkontrollerna. */
    val names: StateFlow<List<String>> = _names.asStateFlow()

    private val _state = MutableStateFlow(BtState.OFF)
    /** Bluetooth av, ingen fjärrkontroll eller ansluten. */
    val state: StateFlow<BtState> = _state.asStateFlow()

    private val _pressed = MutableStateFlow<BtPress?>(null)
    /** Senaste trycket på en fjärrkontroll (som tog en bild). */
    val pressed: StateFlow<BtPress?> = _pressed.asStateFlow()

    private var manager: InputManager? = null
    private var adapter: BluetoothAdapter? = null
    @Volatile private var bluetoothOn = false

    /** Telefonens egna knappenheter som Android kallar externa. */
    private val ownDevice = Regex("^uinput|fingerprint", RegexOption.IGNORE_CASE)

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    private val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refresh()
        override fun onInputDeviceRemoved(deviceId: Int) = refresh()
        override fun onInputDeviceChanged(deviceId: Int) = refresh()
    }

    /** Knappar på en fjärrkontroll som tar en bild (iOS-läge skickar Volym upp, Android-läge Enter). */
    val shutterKeys = setOf(
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_CAMERA
    )

    fun start(context: Context) {
        if (manager != null) return
        val m = context.applicationContext.getSystemService(InputManager::class.java) ?: return
        manager = m
        val app = context.applicationContext
        adapter = runCatching { app.getSystemService(BluetoothManager::class.java)?.adapter }.getOrNull()
        m.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        runCatching {
            val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.registerReceiver(btReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                app.registerReceiver(btReceiver, filter)
            }
        }.onFailure { Log.w(TAG, "Bluetooth: kan inte följa om Bluetooth slås på eller av: $it") }
        refresh()
    }

    /** Om Bluetooth är på. Utan Bluetooth i telefonen (eller om Android inte svarar): av. */
    private fun readBluetoothOn(): Boolean {
        val a = adapter ?: return false
        return runCatching { a.isEnabled }.getOrElse {
            // Svarar Android inte räknas enheterna ändå, som före 1.17.2
            Log.w(TAG, "Bluetooth: kan inte läsa om Bluetooth är på: $it")
            true
        }
    }

    /** En Bluetooth-fjärrkontroll: extern knappenhet medan Bluetooth är på, inte telefonens egna och inte hörlurar. */
    fun isRemote(device: InputDevice?): Boolean {
        if (!bluetoothOn) return false
        if (device == null || device.isVirtual || !device.isExternal) return false
        if (ownDevice.containsMatchIn(device.name)) return false
        if (device.sources and InputDevice.SOURCE_KEYBOARD != InputDevice.SOURCE_KEYBOARD) return false
        return !device.name.contains("AVRCP", ignoreCase = true)
    }

    fun refresh() {
        val m = manager ?: return
        val on = readBluetoothOn()
        if (on != bluetoothOn) Log.i(TAG, "Bluetooth: ${if (on) "på" else "av"}")
        bluetoothOn = on
        val list = ArrayList<String>()
        if (on) for (id in m.inputDeviceIds) {
            val d: InputDevice = InputDevice.getDevice(id) ?: continue
            if (isRemote(d)) {
                val n = d.name.trim()
                if (n !in list) list.add(n)
            }
        }
        if (list != _names.value) {
            Log.i(TAG, "Bluetooth: ${if (list.isEmpty()) "ingen fjärrkontroll ansluten" else "ansluten ${list.joinToString()}"}")
            _names.value = list
        }
        _state.value = when {
            !on -> BtState.OFF
            list.isEmpty() -> BtState.NONE
            else -> BtState.CONNECTED
        }
    }

    /** Fjärrkontrollen [device] tryckte (en bild tas). */
    fun pressed(device: InputDevice) {
        val name = device.name.trim()
        Log.i(TAG, "Bluetooth: $name tryckte")
        _pressed.value = BtPress(name, SystemClock.elapsedRealtime())
        if (name !in _names.value) refresh()
    }
}
