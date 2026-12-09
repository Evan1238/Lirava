package com.lirava.music.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.lirava.music.model.AudioQualityPreset
import com.lirava.music.model.AudioSettings

enum class NetworkTransportType(val label: String) {
    WIFI("Wi-Fi"),
    CELLULAR("Mobile Data"),
    OFFLINE("Offline"),
}

/**
 * Inspects Android's active network transport and enforces the user's configured
 * Wi-Fi vs Mobile Data streaming quality preset.
 */
class NetworkQualityMonitor(context: Context) {

    private val cm = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    fun currentTransport(): NetworkTransportType {
        val manager = cm ?: return NetworkTransportType.OFFLINE
        val network = manager.activeNetwork ?: return NetworkTransportType.OFFLINE
        val caps = manager.getNetworkCapabilities(network)
            ?: return if (manager.isActiveNetworkMetered) NetworkTransportType.CELLULAR else NetworkTransportType.WIFI

        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransportType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransportType.CELLULAR
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !manager.isActiveNetworkMetered ->
                NetworkTransportType.WIFI
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetworkTransportType.CELLULAR
            else -> NetworkTransportType.OFFLINE
        }
    }

    fun activePreset(settings: AudioSettings): Pair<NetworkTransportType, AudioQualityPreset> {
        val transport = currentTransport()
        val preset = selectPresetForTransport(
            transport = transport,
            wifiQuality = settings.wifiQuality,
            cellularQuality = settings.cellularQuality,
        )
        return transport to preset
    }

    companion object {
        fun selectPresetForTransport(
            transport: NetworkTransportType,
            wifiQuality: AudioQualityPreset,
            cellularQuality: AudioQualityPreset,
        ): AudioQualityPreset = when (transport) {
            NetworkTransportType.WIFI -> wifiQuality
            NetworkTransportType.CELLULAR,
            NetworkTransportType.OFFLINE -> cellularQuality
        }
    }
}
