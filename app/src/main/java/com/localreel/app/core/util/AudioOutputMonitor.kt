package com.localreel.app.core.util

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.AudioRouteType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Monitors active audio output hardware in real time (Phone Speaker, Bluetooth, Wired, USB DAC)
 * so per-device EQ/DSP profiles switch automatically like Poweramp.
 */
class AudioOutputMonitor(context: Context) {

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val _routeState = MutableStateFlow(detectCurrentRoute())
    val routeState: StateFlow<AudioRouteState> = _routeState.asStateFlow()

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            _routeState.value = detectCurrentRoute()
        }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            _routeState.value = detectCurrentRoute()
        }
    }

    init {
        runCatching {
            audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        }
    }

    fun refresh(): AudioRouteState {
        val current = detectCurrentRoute()
        _routeState.value = current
        return current
    }

    private fun detectCurrentRoute(): AudioRouteState {
        val outputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()

        val usb = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
        if (usb != null) {
            val name = usb.productName?.toString()?.takeIf { it.isNotBlank() } ?: "USB Audio DAC"
            return AudioRouteState(AudioRouteType.USB_DAC, name)
        }

        val bt = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER }
            } else null
        if (bt != null) {
            val name = bt.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth Audio"
            return AudioRouteState(AudioRouteType.BLUETOOTH, name)
        }

        val wired = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
        }
        if (wired != null) {
            return AudioRouteState(AudioRouteType.WIRED, "Wired Headphones")
        }

        return AudioRouteState(AudioRouteType.SPEAKER, "Phone Speaker")
    }
}
