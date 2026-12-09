package com.lirava.music.playback.dac

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class UsbDacStatus(
    val deviceKey: String = "speaker:Device Speaker",
    val connectedDacName: String? = null,
    val activeOutputName: String = "Device Speaker",
    val isUsbConnected: Boolean = false,
    val isBitPerfectSupported: Boolean = false,
    val isBitPerfectActive: Boolean = false,
    val nativeSampleRateHz: Int? = null,
    val hardwareOutputRateHz: Int = 48_000,
    val lockedSampleRateHz: Int? = null,
    val isClockMatched: Boolean = false,
    val statusDetail: String = "System Audio Mixer",
)

/**
 * Monitors connected audio output hardware via [AudioManager] and dynamically locks
 * Android 14+ (`UPSIDE_DOWN_CAKE`) `MIXER_BEHAVIOR_BIT_PERFECT` sample rates/bit-depths
 * to match the playing Hi-Res track without OS resampling.
 */
class UsbDacController(context: Context) {

    private val audioManager = context.applicationContext
        .getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val mediaAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    @Volatile
    private var desiredBitPerfect = false

    @Volatile
    private var autoPlayOnConnect = false

    @Volatile
    private var desiredStreamRateHz: Int? = null

    @Volatile
    private var desiredStreamBitDepth: Int? = null

    var onExternalAudioConnected: (() -> Unit)? = null

    private val _status = MutableStateFlow(UsbDacStatus())
    val status: StateFlow<UsbDacStatus> = _status.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshAndApply()
            if (autoPlayOnConnect && addedDevices?.any { isExternalPlayableDevice(it.type) } == true) {
                onExternalAudioConnected?.invoke()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshAndApply()
        }
    }

    init {
        audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        refreshAndApply()
    }

    fun applyBitPerfectPreference(enabled: Boolean) {
        desiredBitPerfect = enabled
        refreshAndApply()
    }

    fun syncStreamFormat(sampleRateHz: Int?, bitDepth: Int?) {
        val normRate = sampleRateHz?.takeIf { it > 0 }
        val normBits = bitDepth?.takeIf { it > 0 }
        if (desiredStreamRateHz == normRate && desiredStreamBitDepth == normBits) return
        desiredStreamRateHz = normRate
        desiredStreamBitDepth = normBits
        refreshAndApply()
    }

    fun setAutoPlayOnConnect(enabled: Boolean) {
        autoPlayOnConnect = enabled
    }

    fun release() {
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
    }

    private fun refreshAndApply() {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val usbDevice = outputs.firstOrNull { isUsbDacDevice(it.type) }
        val activeDevice = usbDevice
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

        val hwRate = runCatching { AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) }
            .getOrDefault(48_000)
            .coerceAtLeast(8_000)
        val activeName = formatDeviceName(activeDevice)
        val devKey = buildDeviceKey(activeDevice, activeName)

        if (usbDevice == null) {
            val streamRate = desiredStreamRateHz
            val matched = streamRate != null && streamRate == hwRate
            _status.value = UsbDacStatus(
                deviceKey = devKey,
                connectedDacName = null,
                activeOutputName = activeName,
                isUsbConnected = false,
                isBitPerfectSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                isBitPerfectActive = false,
                nativeSampleRateHz = activeDevice?.sampleRates?.maxOrNull(),
                hardwareOutputRateHz = hwRate,
                lockedSampleRateHz = null,
                isClockMatched = matched,
                statusDetail = if (desiredBitPerfect) {
                    "Connect a USB DAC for Bit-Perfect clock lock ($activeName @ ${hwRate / 1000} kHz)"
                } else {
                    "Active output: $activeName (${hwRate / 1000} kHz hardware)"
                },
            )
            return
        }

        val dacName = formatDeviceName(usbDevice)
        val usbKey = buildDeviceKey(usbDevice, dacName)
        val maxRate = usbDevice.sampleRates.maxOrNull() ?: hwRate

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            _status.value = UsbDacStatus(
                deviceKey = usbKey,
                connectedDacName = dacName,
                activeOutputName = dacName,
                isUsbConnected = true,
                isBitPerfectSupported = false,
                isBitPerfectActive = false,
                nativeSampleRateHz = maxRate,
                hardwareOutputRateHz = hwRate,
                lockedSampleRateHz = null,
                isClockMatched = desiredStreamRateHz == hwRate,
                statusDetail = "$dacName connected · Android 14+ needed for Bit-Perfect clock lock",
            )
            return
        }

        val supportedAttrs = runCatching {
            audioManager.getSupportedMixerAttributes(usbDevice)
        }.getOrDefault(emptyList())

        val bitPerfectAttrs = supportedAttrs.filter {
            it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
        }

        if (bitPerfectAttrs.isEmpty()) {
            _status.value = UsbDacStatus(
                deviceKey = usbKey,
                connectedDacName = dacName,
                activeOutputName = dacName,
                isUsbConnected = true,
                isBitPerfectSupported = false,
                isBitPerfectActive = false,
                nativeSampleRateHz = maxRate,
                hardwareOutputRateHz = hwRate,
                lockedSampleRateHz = null,
                isClockMatched = desiredStreamRateHz == hwRate,
                statusDetail = "$dacName connected · Hardware mixer does not expose Bit-Perfect",
            )
            return
        }

        val chosenAttr = selectBestMixerAttr(bitPerfectAttrs, desiredStreamRateHz, desiredStreamBitDepth)
        var bitPerfectActive = false
        var lockedRate: Int? = null
        if (desiredBitPerfect && chosenAttr != null) {
            bitPerfectActive = runCatching {
                audioManager.setPreferredMixerAttributes(mediaAttributes, usbDevice, chosenAttr)
            }.getOrDefault(false)
            if (bitPerfectActive) {
                lockedRate = chosenAttr.format.sampleRate.takeIf { it > 0 }
            }
        } else {
            runCatching {
                audioManager.clearPreferredMixerAttributes(mediaAttributes, usbDevice)
            }
        }

        val effectiveRate = lockedRate ?: maxRate
        val rateLabel = if (effectiveRate % 1000 == 0) {
            "${effectiveRate / 1000} kHz"
        } else {
            String.format(java.util.Locale.US, "%.1f kHz", effectiveRate / 1000.0)
        }
        val clockMatched = desiredStreamRateHz != null && (lockedRate == desiredStreamRateHz || effectiveRate == desiredStreamRateHz)

        _status.value = UsbDacStatus(
            deviceKey = usbKey,
            connectedDacName = dacName,
            activeOutputName = dacName,
            isUsbConnected = true,
            isBitPerfectSupported = true,
            isBitPerfectActive = bitPerfectActive,
            nativeSampleRateHz = maxRate,
            hardwareOutputRateHz = effectiveRate,
            lockedSampleRateHz = lockedRate,
            isClockMatched = clockMatched,
            statusDetail = when {
                bitPerfectActive && clockMatched -> "Bit-Perfect Clock Locked · $dacName ($rateLabel)"
                bitPerfectActive -> "Bit-Perfect USB Active · $dacName ($rateLabel)"
                desiredBitPerfect -> "$dacName busy or stream incompatible"
                else -> "$dacName ready · Bit-Perfect supported (up to ${maxRate / 1000} kHz)"
            },
        )
    }

    private fun selectBestMixerAttr(
        attrs: List<AudioMixerAttributes>,
        targetRate: Int?,
        targetBits: Int?,
    ): AudioMixerAttributes? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return attrs.firstOrNull()
        if (attrs.isEmpty()) return null
        val wantRate = targetRate ?: return attrs.maxByOrNull { it.format.sampleRate }
        return attrs.sortedWith(
            compareByDescending<AudioMixerAttributes> { it.format.sampleRate == wantRate }
                .thenByDescending { it.format.sampleRate >= wantRate }
                .thenBy { if (it.format.sampleRate >= wantRate) it.format.sampleRate else Int.MAX_VALUE - it.format.sampleRate }
                .thenByDescending { encodingBitRank(it.format.encoding, targetBits) },
        ).firstOrNull()
    }

    private fun encodingBitRank(encoding: Int, targetBits: Int?): Int {
        val encBits = when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 32
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
            AudioFormat.ENCODING_PCM_16BIT -> 16
            else -> 16
        }
        return if (targetBits != null && encBits == targetBits) 100 else encBits
    }

    private fun buildDeviceKey(device: AudioDeviceInfo?, name: String): String {
        if (device == null) return "speaker:Device Speaker"
        val prefix = when {
            isUsbDacDevice(device.type) -> "usb"
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || device.type == AudioDeviceInfo.TYPE_BLE_HEADSET -> "bt"
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired"
            else -> "speaker"
        }
        return "$prefix:$name"
    }

    private fun isUsbDacDevice(type: Int): Boolean =
        type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_ACCESSORY

    private fun isExternalPlayableDevice(type: Int): Boolean =
        isUsbDacDevice(type) ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            type == AudioDeviceInfo.TYPE_BLE_HEADSET

    private fun formatDeviceName(device: AudioDeviceInfo?): String {
        if (device == null) return "Device Speaker"
        val product = device.productName?.toString()?.trim().orEmpty()
        if (product.isNotBlank() && !product.equals("Android", ignoreCase = true)) {
            return product
        }
        return when (device.type) {
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            -> "USB Audio DAC"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            -> "Bluetooth Audio"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            -> "Wired Headphones"
            else -> "Device Speaker"
        }
    }
}
