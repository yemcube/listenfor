package com.littyl.listenfor

import android.content.Context
import android.media.*
import android.os.Build

internal data class CaptureRoute(
    val input: String,
    val source: String,
    val rate: Int,
    val silenced: Boolean?,
    val channels: Int = 1,
    val inputId: Int = 0,
    val unprocessed: Boolean = false,
    val audioMode: Int = AudioManager.MODE_NORMAL,
    val type: Int = AudioDeviceInfo.TYPE_BUILTIN_MIC,
)

internal fun AudioDeviceInfo.description(): String {
    val kind =
        when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in mic"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
            AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE headset"
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE speaker"
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headphones"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
            else -> "Type $type"
        }
    return "$kind · $productName"
}

internal data class MediaOutput(val description: String, val bluetooth: Boolean?)

internal fun mediaOutput(context: Context) = selectedMediaOutput(context).description

internal fun selectedMediaOutput(context: Context): MediaOutput {
    if (Build.VERSION.SDK_INT >= 33) {
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        val devices =
            context.getSystemService(AudioManager::class.java).getAudioDevicesForAttributes(media)
        if (devices.isNotEmpty())
            return MediaOutput(
                devices.joinToString { it.description() },
                devices.any {
                    it.type in
                        setOf(
                            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                            AudioDeviceInfo.TYPE_BLE_HEADSET,
                            AudioDeviceInfo.TYPE_BLE_SPEAKER,
                            AudioDeviceInfo.TYPE_BLE_BROADCAST,
                            AudioDeviceInfo.TYPE_HEARING_AID,
                        )
                },
            )
    }
    val route =
        context
            .getSystemService(MediaRouter::class.java)
            .getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
    return MediaOutput(
        route?.name?.toString() ?: "Unavailable",
        route?.let { it.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH },
    )
}

internal fun modeName(mode: Int) =
    when (mode) {
        AudioManager.MODE_NORMAL -> "Normal"
        AudioManager.MODE_IN_CALL -> "In call"
        AudioManager.MODE_IN_COMMUNICATION -> "In communication"
        AudioManager.MODE_RINGTONE -> "Ringtone"
        else -> "Mode $mode"
    }
