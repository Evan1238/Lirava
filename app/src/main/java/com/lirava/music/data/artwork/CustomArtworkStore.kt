package com.lirava.music.data.artwork

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

/**
 * Manages user-selected custom poster images for individual songs (`track.id`)
 * and custom playlists (`"playlist:<id>"`), stored safely at max 900×900 JPEG.
 */
class CustomArtworkStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("lirava_custom_art", Context.MODE_PRIVATE)
    val artDir: File = File(appContext.filesDir, "custom_art").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    private val _customArtworks = MutableStateFlow<Map<String, String>>(loadMap())
    val customArtworks: StateFlow<Map<String, String>> = _customArtworks.asStateFlow()

    private val _totalBytes = MutableStateFlow(computeTotalBytes())
    val totalBytes: StateFlow<Long> = _totalBytes.asStateFlow()

    suspend fun saveCustomArtwork(key: String, sourceUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val bitmap = decodeCenterSquareBitmap(sourceUri, targetPx = 900) ?: return@withContext false
        val safeName = key.replace(Regex("[^A-Za-z0-9_-]"), "_").take(48)
        val outFile = File(artDir, "${safeName}_${System.currentTimeMillis()}.jpg")

        val saved = runCatching {
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                fos.flush()
            }
            true
        }.getOrDefault(false)
        bitmap.recycle()
        if (!saved) {
            runCatching { outFile.delete() }
            return@withContext false
        }

        val current = _customArtworks.value.toMutableMap()
        current[key]?.let { oldUri ->
            runCatching { Uri.parse(oldUri).path?.let { File(it).delete() } }
        }
        current[key] = Uri.fromFile(outFile).toString()
        persistAndEmit(current)
        true
    }

    fun clearCustomArtwork(key: String) {
        val current = _customArtworks.value.toMutableMap()
        val removed = current.remove(key) ?: return
        runCatching { Uri.parse(removed).path?.let { File(it).delete() } }
        persistAndEmit(current)
    }

    fun clearAll() {
        artDir.listFiles()?.forEach { runCatching { it.delete() } }
        persistAndEmit(emptyMap())
    }

    private fun persistAndEmit(map: Map<String, String>) {
        val obj = buildJsonObject {
            map.forEach { (k, v) -> put(k, v) }
        }
        prefs.edit().putString(PREF_KEY, json.encodeToString(JsonObject.serializer(), obj)).apply()
        _customArtworks.value = map
        _totalBytes.value = computeTotalBytes()
    }

    private fun loadMap(): Map<String, String> = runCatching {
        val raw = prefs.getString(PREF_KEY, null) ?: return@runCatching emptyMap()
        val obj = json.parseToJsonElement(raw).jsonObject
        val result = LinkedHashMap<String, String>()
        obj.forEach { (k, v) ->
            val uriStr = v.jsonPrimitive.contentOrNull ?: return@forEach
            val path = Uri.parse(uriStr).path
            if (path != null && File(path).isFile) {
                result[k] = uriStr
            }
        }
        result
    }.getOrDefault(emptyMap())

    private fun computeTotalBytes(): Long =
        artDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L

    private fun decodeCenterSquareBitmap(uri: Uri, targetPx: Int): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        appContext.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        }
        val rawW = opts.outWidth
        val rawH = opts.outHeight
        if (rawW <= 0 || rawH <= 0) return@runCatching null

        var inSample = 1
        while ((rawW / inSample) > targetPx * 2 && (rawH / inSample) > targetPx * 2) {
            inSample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = inSample }
        val decoded = appContext.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return@runCatching null

        val side = min(decoded.width, decoded.height)
        val x = ((decoded.width - side) / 2).coerceAtLeast(0)
        val y = ((decoded.height - side) / 2).coerceAtLeast(0)
        val squared = if (decoded.width == decoded.height) {
            decoded
        } else {
            Bitmap.createBitmap(decoded, x, y, side, side).also {
                if (it !== decoded) decoded.recycle()
            }
        }

        val finalSide = side.coerceAtMost(targetPx)
        if (finalSide == side) {
            squared
        } else {
            Bitmap.createScaledBitmap(squared, finalSide, finalSide, true).also {
                if (it !== squared) squared.recycle()
            }
        }
    }.getOrNull()

    companion object {
        private const val PREF_KEY = "custom_art_map"
    }
}
