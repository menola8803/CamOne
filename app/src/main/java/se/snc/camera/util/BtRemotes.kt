package se.snc.camera.util

import android.content.Context
import android.hardware.input.InputManager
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
 * Bluetooth-fjärrkontroller (och andra externa knappenheter, som tangentbord): Android visar dem som
 * indataenheter, så appen ser dem utan någon Bluetooth-behörighet. Namnet är det som syns i telefonens
 * Bluetooth-inställningar. Hörlurars mediaknappar (AVRCP) räknas inte.
 */

private const val TAG = "SncCamera"

/** Ett tryck på en Bluetooth-fjärrkontroll: dess namn och när (elapsedRealtime, ms). */
data class BtPress(val name: String, val atMs: Long)

object BtRemotes {
    private val _names = MutableStateFlow<List<String>>(emptyList())
    /** Namnen på de anslutna fjärrkontrollerna. */
    val names: StateFlow<List<String>> = _names.asStateFlow()

    private val _pressed = MutableStateFlow<BtPress?>(null)
    /** Senaste trycket på en fjärrkontroll (som tog en bild). */
    val pressed: StateFlow<BtPress?> = _pressed.asStateFlow()

    private var manager: InputManager? = null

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
        m.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        refresh()
    }

    /** En extern knappenhet (Bluetooth eller USB), inte telefonens egna knappar och inte hörlurar. */
    fun isRemote(device: InputDevice?): Boolean {
        if (device == null || device.isVirtual || !device.isExternal) return false
        if (device.sources and InputDevice.SOURCE_KEYBOARD != InputDevice.SOURCE_KEYBOARD) return false
        return !device.name.contains("AVRCP", ignoreCase = true)
    }

    fun refresh() {
        val m = manager ?: return
        val list = ArrayList<String>()
        for (id in m.inputDeviceIds) {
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
    }

    /** Fjärrkontrollen [device] tryckte (en bild tas). */
    fun pressed(device: InputDevice) {
        val name = device.name.trim()
        Log.i(TAG, "Bluetooth: $name tryckte")
        _pressed.value = BtPress(name, SystemClock.elapsedRealtime())
        if (name !in _names.value) refresh()
    }
}
