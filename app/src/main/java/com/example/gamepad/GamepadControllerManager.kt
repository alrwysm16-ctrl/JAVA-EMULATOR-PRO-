package com.example.gamepad

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import kotlin.math.abs

data class ConnectedGamepad(
    val id: Int,
    val name: String,
    val vendorId: Int,
    val productId: Int,
    val typeLabel: String
)

data class GamepadLiveState(
    val connectedDevices: List<ConnectedGamepad> = emptyList(),
    val activeDeviceName: String? = null,
    val pressedAndroidKeyCodes: Set<Int> = emptySet(),
    val axisX: Float = 0f,
    val axisY: Float = 0f,
    val axisRx: Float = 0f,
    val axisRy: Float = 0f,
    val hatX: Float = 0f,
    val hatY: Float = 0f,
    val leftTrigger: Float = 0f,
    val rightTrigger: Float = 0f,
    val lastActionDescription: String = ""
)

class GamepadControllerManager(context: Context) {

    private val inputManager = context.getSystemService(Context.INPUT_SERVICE) as InputManager

    private val _liveState = MutableStateFlow(GamepadLiveState())
    val liveState: StateFlow<GamepadLiveState> = _liveState.asStateFlow()

    private val defaultMapping: Map<Int, Int> = mapOf(
        KeyEvent.KEYCODE_DPAD_UP to -1,
        KeyEvent.KEYCODE_DPAD_DOWN to -2,
        KeyEvent.KEYCODE_DPAD_LEFT to -3,
        KeyEvent.KEYCODE_DPAD_RIGHT to -4,
        KeyEvent.KEYCODE_DPAD_CENTER to -5,
        KeyEvent.KEYCODE_BUTTON_A to -5,      // OK / FIRE
        KeyEvent.KEYCODE_BUTTON_B to 55,      // 7 / GAME_A
        KeyEvent.KEYCODE_BUTTON_X to 57,      // 9 / GAME_B
        KeyEvent.KEYCODE_BUTTON_Y to 49,      // 1 / GAME_C
        KeyEvent.KEYCODE_BUTTON_L1 to 42,     // *
        KeyEvent.KEYCODE_BUTTON_R1 to 35,     // #
        KeyEvent.KEYCODE_BUTTON_L2 to 51,     // 3 / Alt L
        KeyEvent.KEYCODE_BUTTON_R2 to 53,     // 5 / Alt R
        KeyEvent.KEYCODE_BUTTON_SELECT to -6, // SELECT / MENU
        KeyEvent.KEYCODE_BUTTON_START to -7,  // START / BACK
        KeyEvent.KEYCODE_BUTTON_THUMBL to 48, // 0
        KeyEvent.KEYCODE_BUTTON_THUMBR to -10 // CALL
    )

    private val customMappingsByDevice = hashMapOf<String, MutableMap<Int, Int>>()
    private var activeAnalogCodes = mutableSetOf<Int>()

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshConnectedDevices()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshConnectedDevices()
        override fun onInputDeviceChanged(deviceId: Int) = refreshConnectedDevices()
    }

    init {
        inputManager.registerInputDeviceListener(deviceListener, null)
        refreshConnectedDevices()
    }

    fun release() {
        inputManager.unregisterInputDeviceListener(deviceListener)
    }

    fun refreshConnectedDevices() {
        val ids = InputDevice.getDeviceIds()
        val found = mutableListOf<ConnectedGamepad>()
        for (id in ids) {
            val dev = InputDevice.getDevice(id) ?: continue
            val sources = dev.sources
            val isGamepad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (isGamepad && !dev.isVirtual) {
                val lower = dev.name.lowercase()
                val label = when {
                    "xbox" in lower -> "Xbox Compatible"
                    "playstation" in lower || "dualsense" in lower || "dualshock" in lower || "wireless controller" in lower -> "PlayStation Compatible"
                    "usb" in lower -> "USB Gamepad"
                    else -> "Bluetooth / Generic Gamepad"
                }
                found.add(ConnectedGamepad(id, dev.name, dev.vendorId, dev.productId, label))
            }
        }
        _liveState.value = _liveState.value.copy(
            connectedDevices = found,
            activeDeviceName = found.firstOrNull()?.name
        )
    }

    fun getMappingForDevice(deviceName: String?): Map<Int, Int> {
        if (deviceName == null) return defaultMapping
        return customMappingsByDevice[deviceName] ?: defaultMapping
    }

    fun updateButtonMapping(deviceName: String, androidKeyCode: Int, j2meKeyCode: Int) {
        val map = customMappingsByDevice.getOrPut(deviceName) { defaultMapping.toMutableMap() }
        map[androidKeyCode] = j2meKeyCode
    }

    fun resetMapping(deviceName: String) {
        customMappingsByDevice[deviceName] = defaultMapping.toMutableMap()
    }

    fun exportMappingsJson(): String {
        val root = JSONObject()
        for ((dev, map) in customMappingsByDevice) {
            val obj = JSONObject()
            for ((k, v) in map) obj.put(k.toString(), v)
            root.put(dev, obj)
        }
        return root.toString()
    }

    fun importMappingsJson(raw: String) {
        runCatching {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val dev = keys.next()
                val obj = root.getJSONObject(dev)
                val map = defaultMapping.toMutableMap()
                val mKeys = obj.keys()
                while (mKeys.hasNext()) {
                    val kStr = mKeys.next()
                    kStr.toIntOrNull()?.let { k -> map[k] = obj.getInt(kStr) }
                }
                customMappingsByDevice[dev] = map
            }
        }
    }

    fun handleKeyEvent(
        event: KeyEvent,
        onJ2meKeyDown: (Int) -> Unit,
        onJ2meKeyUp: (Int) -> Unit,
        onJ2meKeyRepeat: (Int) -> Unit = {}
    ): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        ) {
            return false
        }
        val isFromGamepad = (event.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (event.source and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD ||
            (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!isFromGamepad && !defaultMapping.containsKey(event.keyCode)) return false

        val devName = event.device?.name
        val mapping = getMappingForDevice(devName)
        val j2meCode = mapping[event.keyCode]

        val currentPressed = _liveState.value.pressedAndroidKeyCodes.toMutableSet()
        if (event.action == KeyEvent.ACTION_DOWN) {
            currentPressed.add(event.keyCode)
            _liveState.value = _liveState.value.copy(
                activeDeviceName = devName ?: _liveState.value.activeDeviceName,
                pressedAndroidKeyCodes = currentPressed,
                lastActionDescription = "DOWN: ${KeyEvent.keyCodeToString(event.keyCode)}"
            )
            if (j2meCode != null) {
                if (event.repeatCount == 0) onJ2meKeyDown(j2meCode)
                else onJ2meKeyRepeat(j2meCode)
                return true
            }
            return false
        } else if (event.action == KeyEvent.ACTION_UP) {
            currentPressed.remove(event.keyCode)
            _liveState.value = _liveState.value.copy(
                pressedAndroidKeyCodes = currentPressed,
                lastActionDescription = "UP: ${KeyEvent.keyCodeToString(event.keyCode)}"
            )
            if (j2meCode != null) {
                onJ2meKeyUp(j2meCode)
                return true
            }
            return false
        }
        return false
    }

    fun handleMotionEvent(
        event: MotionEvent,
        deadzone: Float = 0.28f,
        onJ2meKeyDown: (Int) -> Unit,
        onJ2meKeyUp: (Int) -> Unit
    ): Boolean {
        if ((event.source and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK &&
            (event.source and InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD
        ) return false

        val ax = event.getAxisValue(MotionEvent.AXIS_X)
        val ay = event.getAxisValue(MotionEvent.AXIS_Y)
        val rx = event.getAxisValue(MotionEvent.AXIS_Z)
        val ry = event.getAxisValue(MotionEvent.AXIS_RZ)
        val hx = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hy = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val lt = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        val rt = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))

        _liveState.value = _liveState.value.copy(
            activeDeviceName = event.device?.name ?: _liveState.value.activeDeviceName,
            axisX = if (abs(ax) > 0.05f) ax else 0f,
            axisY = if (abs(ay) > 0.05f) ay else 0f,
            axisRx = if (abs(rx) > 0.05f) rx else 0f,
            axisRy = if (abs(ry) > 0.05f) ry else 0f,
            hatX = hx,
            hatY = hy,
            leftTrigger = lt,
            rightTrigger = rt
        )

        val devName = event.device?.name
        val mapping = getMappingForDevice(devName)
        val desiredCodes = mutableSetOf<Int>()
        if (ax < -deadzone || hx < -0.5f) desiredCodes.add(mapping[KeyEvent.KEYCODE_DPAD_LEFT] ?: -3)
        if (ax > deadzone || hx > 0.5f) desiredCodes.add(mapping[KeyEvent.KEYCODE_DPAD_RIGHT] ?: -4)
        if (ay < -deadzone || hy < -0.5f) desiredCodes.add(mapping[KeyEvent.KEYCODE_DPAD_UP] ?: -1)
        if (ay > deadzone || hy > 0.5f) desiredCodes.add(mapping[KeyEvent.KEYCODE_DPAD_DOWN] ?: -2)
        if (lt > 0.45f) desiredCodes.add(mapping[KeyEvent.KEYCODE_BUTTON_L2] ?: 51)
        if (rt > 0.45f) desiredCodes.add(mapping[KeyEvent.KEYCODE_BUTTON_R2] ?: 53)

        for (code in desiredCodes) {
            if (!activeAnalogCodes.contains(code)) onJ2meKeyDown(code)
        }
        for (old in activeAnalogCodes) {
            if (!desiredCodes.contains(old)) onJ2meKeyUp(old)
        }
        activeAnalogCodes = desiredCodes
        return true
    }

    companion object {
        val mappableButtons: List<Pair<Int, String>> = listOf(
            KeyEvent.KEYCODE_DPAD_UP to "D-Pad Up",
            KeyEvent.KEYCODE_DPAD_DOWN to "D-Pad Down",
            KeyEvent.KEYCODE_DPAD_LEFT to "D-Pad Left",
            KeyEvent.KEYCODE_DPAD_RIGHT to "D-Pad Right",
            KeyEvent.KEYCODE_BUTTON_A to "A / Cross",
            KeyEvent.KEYCODE_BUTTON_B to "B / Circle",
            KeyEvent.KEYCODE_BUTTON_X to "X / Square",
            KeyEvent.KEYCODE_BUTTON_Y to "Y / Triangle",
            KeyEvent.KEYCODE_BUTTON_L1 to "L1 / LB",
            KeyEvent.KEYCODE_BUTTON_R1 to "R1 / RB",
            KeyEvent.KEYCODE_BUTTON_L2 to "L2 / LT",
            KeyEvent.KEYCODE_BUTTON_R2 to "R2 / RT",
            KeyEvent.KEYCODE_BUTTON_SELECT to "Select / Menu",
            KeyEvent.KEYCODE_BUTTON_START to "Start / Back"
        )

        val j2meTargetOptions: List<Pair<Int, String>> = listOf(
            -1 to "UP",
            -2 to "DOWN",
            -3 to "LEFT",
            -4 to "RIGHT",
            -5 to "OK / FIRE",
            -6 to "SELECT / MENU",
            -7 to "BACK / SOFT2",
            -10 to "CALL",
            53 to "KEY 5 (Action)",
            55 to "KEY 7 (A)",
            57 to "KEY 9 (B)",
            49 to "KEY 1 (X)",
            51 to "KEY 3 (Y)",
            42 to "KEY * (L)",
            35 to "KEY # (R)",
            48 to "KEY 0"
        )
    }
}
