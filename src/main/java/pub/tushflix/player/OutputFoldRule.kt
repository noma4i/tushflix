package pub.tushflix.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import androidx.annotation.RequiresApi

private const val SURROUND_CHANNELS = 6

/** Order of the platform media routing, used where the routed device cannot be asked (API 31, 32). */
private val MEDIA_ROUTE_PRIORITY = listOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_HDMI_EARC,
    AudioDeviceInfo.TYPE_HDMI_ARC,
    AudioDeviceInfo.TYPE_HDMI,
    AudioDeviceInfo.TYPE_LINE_DIGITAL,
    AudioDeviceInfo.TYPE_LINE_ANALOG,
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
)

/** Fold unless the output reports PCM with 6 or more channels; an empty list means unknown. */
internal fun foldForPcmMasks(pcmChannelMasks: List<Int>): Boolean =
    pcmChannelMasks.none { Integer.bitCount(it) >= SURROUND_CHANNELS }

/** Index of the output that media goes to among [types], or -1. */
internal fun mediaOutputIndex(types: List<Int>): Int =
    MEDIA_ROUTE_PRIORITY.firstOrNull { it in types }?.let(types::indexOf) ?: -1

internal fun foldForCurrentOutput(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val audio = context.getSystemService(AudioManager::class.java) ?: return true
    return foldForPcmMasks(mediaPcmMasks(audio))
}

@RequiresApi(Build.VERSION_CODES.S)
private fun mediaPcmMasks(audio: AudioManager): List<Int> {
    val devices = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        audio.getAudioDevicesForAttributes(media)
    } else {
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        listOfNotNull(outputs.getOrNull(mediaOutputIndex(outputs.map { it.type })))
    }
    return devices.flatMap { device ->
        device.audioProfiles.filter { isPcm(it.format) }.flatMap { it.channelMasks.asList() }
    }
}

private fun isPcm(encoding: Int): Boolean = when (encoding) {
    AudioFormat.ENCODING_PCM_8BIT,
    AudioFormat.ENCODING_PCM_16BIT,
    AudioFormat.ENCODING_PCM_24BIT_PACKED,
    AudioFormat.ENCODING_PCM_32BIT,
    AudioFormat.ENCODING_PCM_FLOAT,
    -> true
    else -> false
}
