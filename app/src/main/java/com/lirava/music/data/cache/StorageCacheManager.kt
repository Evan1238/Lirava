package com.lirava.music.data.cache

import android.content.Context
import androidx.compose.runtime.Immutable
import com.lirava.music.data.artwork.CustomArtworkStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

@Immutable
data class StorageBreakdown(
    val lyricsCacheBytes: Long = 0L,
    val imageCacheBytes: Long = 0L,
    val customArtBytes: Long = 0L,
) {
    val totalTempCacheBytes: Long
        get() = lyricsCacheBytes + imageCacheBytes
}

/**
 * Inspects and clears temporary caches (lyrics, translations, Coil image cache, shared cards)
 * without touching offline downloaded tracks or user custom artwork posters.
 */
class StorageCacheManager(
    context: Context,
    private val customArtworkStore: CustomArtworkStore,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _breakdown = MutableStateFlow(StorageBreakdown())
    val breakdown: StateFlow<StorageBreakdown> = _breakdown.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        scope.launch {
            val lyricsBytes = dirSize(File(appContext.filesDir, "lyrics_cache")) +
                dirSize(File(appContext.filesDir, "lyrics_translations"))
            val imgBytes = dirSize(File(appContext.cacheDir, "image_cache")) +
                dirSize(File(appContext.cacheDir, "shared_cards"))
            val artBytes = customArtworkStore.totalBytes.value
            _breakdown.value = StorageBreakdown(
                lyricsCacheBytes = lyricsBytes,
                imageCacheBytes = imgBytes,
                customArtBytes = artBytes,
            )
        }
    }

    fun clearTemporaryCaches() {
        scope.launch {
            deleteChildren(File(appContext.filesDir, "lyrics_cache"))
            deleteChildren(File(appContext.filesDir, "lyrics_translations"))
            deleteChildren(File(appContext.cacheDir, "image_cache"))
            deleteChildren(File(appContext.cacheDir, "shared_cards"))
            refresh()
        }
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun deleteChildren(dir: File) {
        if (!dir.exists()) return
        dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
    }
}
