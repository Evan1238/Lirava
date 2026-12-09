package com.lirava.music.data.local

import android.content.ContentUris
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.lirava.music.model.AlbumSummary
import com.lirava.music.model.ArtistSummary
import com.lirava.music.model.FolderSummary
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Probed low-level audio stream characteristics for the currently playing track.
 */
data class ProbedAudioFormat(
    val mimeType: String? = null,
    val sampleRateHz: Int? = null,
    val bitrateKbps: Int? = null,
    val bitDepth: Int? = null,
    val channelCount: Int = 2,
)

/**
 * Queries on-device audio files via [MediaStore] and inspects container audio formats.
 */
class LocalMusicRepository(private val context: Context) {

    suspend fun loadTracks(): List<Track> = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<Track>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
                add(MediaStore.Audio.Media.GENRE)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= $MIN_MUSIC_DURATION_MS"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                sortOrder,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                } else {
                    -1
                }
                val genreCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Unknown Track"
                    val rawArtist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    val artist = rawArtist ?: "Unknown Artist"
                    val rawAlbum = cursor.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    val album = rawAlbum ?: "Singles"
                    val albumId = cursor.getLong(albumIdCol)
                    val durationMs = cursor.getLong(durationCol).coerceAtLeast(0L)
                    val mimeType = cursor.getString(mimeCol)
                    val dateAdded = cursor.getLong(dateCol)

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id,
                    ).toString()

                    val artworkUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(ALBUM_ART_BASE_URI, albumId).toString()
                    } else {
                        null
                    }

                    val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) else null
                    val filePath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val folderName = extractFolderName(relPath, filePath)

                    val rawBitrate = if (bitrateCol >= 0) cursor.getInt(bitrateCol) else 0
                    val bitrateKbps = if (rawBitrate > 0) rawBitrate / 1000 else null
                    val rawGenre = if (genreCol >= 0) {
                        cursor.getString(genreCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    } else null

                    if (
                        isMusicFileEligible(
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = durationMs,
                            mimeType = mimeType,
                            relativePath = relPath,
                            filePath = filePath,
                        )
                    ) {
                        tracks += Track(
                            id = "local:$id",
                            title = title,
                            artist = artist,
                            album = album,
                            albumId = albumId,
                            durationMs = durationMs,
                            contentUri = contentUri,
                            artworkUri = artworkUri,
                            mimeType = mimeType,
                            bitrateKbps = bitrateKbps,
                            folderName = folderName,
                            dateAddedSec = dateAdded,
                            source = TrackSource.LOCAL,
                            genre = rawGenre,
                        )
                    }
                }
            }
        }
        tracks
    }

    suspend fun probeAudioFormat(contentUri: String): ProbedAudioFormat? = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(contentUri) }.getOrNull() ?: return@withContext null
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    } else null
                    val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else 2
                    val bitrate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        (format.getInteger(MediaFormat.KEY_BIT_RATE) / 1000).takeIf { it > 0 }
                    } else null
                    val pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                        format.containsKey(MediaFormat.KEY_PCM_ENCODING)
                    ) {
                        pcmEncodingToBitDepth(format.getInteger(MediaFormat.KEY_PCM_ENCODING))
                    } else null
                    val inferredBitDepth = pcmEncoding ?: if (mime.contains("flac") || mime.contains("alac")) 16 else null

                    return@withContext ProbedAudioFormat(
                        mimeType = mime,
                        sampleRateHz = sampleRate,
                        bitrateKbps = bitrate,
                        bitDepth = inferredBitDepth,
                        channelCount = channels,
                    )
                }
            }
            null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    fun groupAlbums(tracks: List<Track>): List<AlbumSummary> =
        tracks.groupBy { it.albumId to it.album }
            .values
            .map { group ->
                val first = group.first()
                AlbumSummary(
                    id = first.albumId,
                    name = first.album,
                    artist = first.artist,
                    artworkUri = group.firstNotNullOfOrNull { it.artworkUri },
                    trackCount = group.size,
                    tracks = group.sortedBy { it.title.lowercase() },
                )
            }
            .sortedBy { it.name.lowercase() }

    fun groupArtists(tracks: List<Track>): List<ArtistSummary> =
        tracks.groupBy { it.artist }
            .values
            .map { group ->
                val first = group.first()
                ArtistSummary(
                    name = first.artist,
                    artworkUri = group.firstNotNullOfOrNull { it.artworkUri },
                    trackCount = group.size,
                    albumCount = group.map { it.album }.distinct().size,
                    tracks = group,
                )
            }
            .sortedBy { it.name.lowercase() }

    fun groupFolders(tracks: List<Track>): List<FolderSummary> =
        tracks.groupBy { it.folderName }
            .entries
            .map { (folder, group) ->
                FolderSummary(
                    name = folder,
                    trackCount = group.size,
                    tracks = group,
                )
            }
            .sortedBy { it.name.lowercase() }

    private fun extractFolderName(relativePath: String?, fullPath: String?): String {
        val cleanedRel = relativePath?.trim('/')?.substringAfterLast('/', relativePath.trim('/'))
        if (!cleanedRel.isNullOrBlank()) return cleanedRel
        val parent = fullPath?.substringBeforeLast('/')?.substringAfterLast('/')
        return parent?.takeIf { it.isNotBlank() } ?: "Music"
    }

    private fun pcmEncodingToBitDepth(encoding: Int): Int? = when (encoding) {
        android.media.AudioFormat.ENCODING_PCM_8BIT -> 8
        android.media.AudioFormat.ENCODING_PCM_16BIT -> 16
        android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
        android.media.AudioFormat.ENCODING_PCM_32BIT,
        android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
        else -> null
    }

    companion object {
        const val MIN_MUSIC_DURATION_MS = 30_000L
        private val ALBUM_ART_BASE_URI = Uri.parse("content://media/external/audio/albumart")

        private val EXCLUDED_PATH_FRAGMENTS = listOf(
            "/android/data/",
            "/android/obb/",
            "/ringtones/",
            "/notifications/",
            "/alarms/",
            "/whatsapp/",
            "/telegram/",
            "/voice/",
            "/recordings/",
            "/call/",
            "/sounds/",
            "/ui/",
            "/system/",
            "/product/",
            "/miui/",
            "/media/audio/",
            "/cache/",
            "/temp/",
        )

        private val EXPLICIT_MUSIC_FOLDERS = listOf(
            "/music/",
            "/download/",
            "/flac/",
            "/hires/",
            "/songs/",
            "/lagu/",
        )

        /**
         * Filters out short clips (< 30s), ringtones, notification sounds, messenger voice notes,
         * and unnamed short OGG ambient game/system SFX (e.g. `inside.ogg`, `water.ogg`).
         */
        fun isMusicFileEligible(
            title: String,
            artist: String,
            album: String,
            durationMs: Long,
            mimeType: String?,
            relativePath: String?,
            filePath: String?,
        ): Boolean {
            if (durationMs < MIN_MUSIC_DURATION_MS) return false
            val normPath = "/" + "${relativePath.orEmpty()}/${filePath.orEmpty()}"
                .replace('\\', '/')
                .lowercase()
            if (EXCLUDED_PATH_FRAGMENTS.any { normPath.contains(it) }) return false

            val isOgg = mimeType.orEmpty().contains("ogg", ignoreCase = true) ||
                normPath.endsWith(".ogg")
            if (isOgg && durationMs < 60_000L) {
                val hasGenericMeta = artist.equals("Unknown Artist", ignoreCase = true) ||
                    album.equals("Singles", ignoreCase = true)
                val inMusicFolder = EXPLICIT_MUSIC_FOLDERS.any { normPath.contains(it) }
                if (hasGenericMeta && !inMusicFolder) return false
            }
            if (title.isBlank()) return false
            return true
        }
    }
}
