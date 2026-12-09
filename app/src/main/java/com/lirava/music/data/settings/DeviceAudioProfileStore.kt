package com.lirava.music.data.settings

import android.content.Context
import androidx.compose.runtime.Immutable
import com.lirava.music.playback.dsp.EqPreset
import com.lirava.music.playback.dsp.EqualizerPresets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Immutable
data class DeviceAudioProfile(
    val deviceKey: String,
    val deviceName: String,
    val pureDirect: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandGainsDb: List<Float> = EqPreset.FLAT.gainsDb,
    val bassBoostDb: Float = 0f,
    val spatialWidth: Float = 0f,
    val vocalFocus: Float = 0f,
    val soundCheck: Boolean = false,
)

/**
 * Persists custom EQ / DSP / Pure Direct sound profiles keyed by physical audio output device
 * (USB DAC model, Bluetooth device name, wired headphones, or phone speaker).
 */
class DeviceAudioProfileStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<Map<String, DeviceAudioProfile>> = _profiles.asStateFlow()

    private fun loadProfiles(): Map<String, DeviceAudioProfile> {
        val raw = prefs.getString(KEY_PROFILES, null) ?: return emptyMap()
        return decodeProfiles(raw)
    }

    fun getProfile(deviceKey: String): DeviceAudioProfile? = _profiles.value[deviceKey]

    fun saveProfile(profile: DeviceAudioProfile) {
        val updated = _profiles.value.toMutableMap()
        updated[profile.deviceKey] = profile
        _profiles.value = updated
        prefs.edit().putString(KEY_PROFILES, encodeProfiles(updated)).apply()
    }

    fun deleteProfile(deviceKey: String) {
        val updated = _profiles.value.toMutableMap()
        if (updated.remove(deviceKey) != null) {
            _profiles.value = updated
            prefs.edit().putString(KEY_PROFILES, encodeProfiles(updated)).apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "lirava_device_profiles"
        private const val KEY_PROFILES = "profiles_v1"
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

        fun encodeProfiles(profiles: Map<String, DeviceAudioProfile>): String {
            val root = buildJsonObject {
                profiles.forEach { (key, p) ->
                    put(
                        key,
                        buildJsonObject {
                            put("deviceKey", p.deviceKey)
                            put("deviceName", p.deviceName)
                            put("pureDirect", p.pureDirect)
                            put("eqEnabled", p.eqEnabled)
                            put("eqPreset", p.eqPreset.name)
                            put("eqBands", EqualizerPresets.encodeBandGains(p.eqBandGainsDb))
                            put("bassBoostDb", p.bassBoostDb)
                            put("spatialWidth", p.spatialWidth)
                            put("vocalFocus", p.vocalFocus)
                            put("soundCheck", p.soundCheck)
                        },
                    )
                }
            }
            return root.toString()
        }

        fun decodeProfiles(raw: String): Map<String, DeviceAudioProfile> = runCatching {
            val el = json.parseToJsonElement(raw.trim()) as? JsonObject ?: return@runCatching emptyMap()
            val out = LinkedHashMap<String, DeviceAudioProfile>()
            el.forEach { (key, value) ->
                val obj = value as? JsonObject ?: return@forEach
                val dk = obj["deviceKey"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: key
                val name = obj["deviceName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: dk
                val presetName = obj["eqPreset"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val preset = runCatching { EqPreset.valueOf(presetName) }.getOrDefault(EqPreset.FLAT)
                val bands = EqualizerPresets.decodeBandGains(obj["eqBands"]?.jsonPrimitive?.contentOrNull)
                out[dk] = DeviceAudioProfile(
                    deviceKey = dk,
                    deviceName = name,
                    pureDirect = obj["pureDirect"]?.jsonPrimitive?.booleanOrNull ?: false,
                    eqEnabled = obj["eqEnabled"]?.jsonPrimitive?.booleanOrNull ?: false,
                    eqPreset = preset,
                    eqBandGainsDb = bands,
                    bassBoostDb = obj["bassBoostDb"]?.jsonPrimitive?.floatOrNull?.coerceIn(0f, 10f) ?: 0f,
                    spatialWidth = obj["spatialWidth"]?.jsonPrimitive?.floatOrNull?.coerceIn(0f, 1f) ?: 0f,
                    vocalFocus = obj["vocalFocus"]?.jsonPrimitive?.floatOrNull?.coerceIn(-1f, 1f) ?: 0f,
                    soundCheck = obj["soundCheck"]?.jsonPrimitive?.booleanOrNull ?: false,
                )
            }
            out
        }.getOrDefault(emptyMap())
    }
}
