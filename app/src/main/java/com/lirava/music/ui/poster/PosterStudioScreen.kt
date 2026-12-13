package com.lirava.music.ui.poster

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.palette.graphics.Palette
import com.lirava.music.data.lyrics.LyricsRepository
import com.lirava.music.designsystem.components.ArtworkMeshPalette
import com.lirava.music.designsystem.components.IosSwitch
import com.lirava.music.designsystem.components.LocalCustomArtworks
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.LocalIsIndonesian
import com.lirava.music.designsystem.theme.tr
import com.lirava.music.model.Track
import com.lirava.music.model.formatDurationMs
import com.lirava.music.playback.StreamQualityRouter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class StudioDockTab(val labelEn: String, val labelId: String, val icon: ImageVector) {
    PHOTO("Photo", "Foto", Icons.Rounded.Image),
    CARDS("Cards", "Kartu", Icons.Rounded.Layers),
    CARD_STYLE("Glass", "Kaca", Icons.Rounded.Style),
    BG_STYLE("Backdrop", "Latar", Icons.Rounded.Wallpaper),
    EFFECTS("Effects", "Efek", Icons.Rounded.AutoFixHigh),
    TEXT("Text", "Teks", Icons.Rounded.TextFields),
    STICKER("Stickers", "Stiker", Icons.Rounded.Star),
    SONG("Audio", "Audio", Icons.Rounded.MusicNote),
    EXPORT("Export", "Ekspor", Icons.Rounded.AspectRatio),
}

private val StudioStageBg = Color(0xFF090A0D)
private val StudioDockBg = Color(0xFF131419)
private val StudioSurface = Color(0xFF1C1E26)
private val StudioBorder = Color(0x2EFFFFFF)
private val StudioTextPrimary = Color(0xFFF5F7FA)
private val StudioTextSecondary = Color(0xFF9BA3B4)

private val EditorialTextSwatches = listOf(
    0xFFF5F7FA.toInt(),
    0xFF16181F.toInt(),
    0xFFF2C97D.toInt(),
    0xFFE07A5F.toInt(),
    0xFFA8C5DA.toInt(),
    0xFFC5B4E3.toInt(),
    0xFF9BC1A6.toInt(),
    0xFFE295A8.toInt(),
)

/**
 * Interactive Lirava 9-tab Dark Story Poster Studio:
 * - On-device ONNX Runtime neural backend: MODNet Portrait Matting + Real-ESRGAN 4x HD Enhance
 * - Pinch, rotate, and drag 1-5 adaptive 3D chromatic liquid glass cards, custom texts, stickers, and backdrop
 * - 30fps GPU OES / MODNet Video Cutout MP4 & QHD PNG export with Gallery auto-save and BitChord Best Part
 */
@Composable
fun PosterStudioScreen(
    initialTrack: Track?,
    candidateTracks: List<Track>,
    palette: ArtworkMeshPalette,
    okHttpClient: OkHttpClient,
    initialCaption: String = "",
    streamQualityRouter: StreamQualityRouter? = null,
    lyricsRepository: LyricsRepository? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val customArtworks = LocalCustomArtworks.current

    var config by remember {
        val seed = listOfNotNull(initialTrack).ifEmpty { candidateTracks.take(1) }
        mutableStateOf(PosterConfig.createInitial(seed).copy(caption = initialCaption))
    }
    val undoStack = remember { mutableStateListOf<PosterConfig>() }
    val redoStack = remember { mutableStateListOf<PosterConfig>() }
    var shuffleSeed by remember { mutableIntStateOf(1) }

    fun pushConfig(next: PosterConfig, recordHistory: Boolean = true) {
        if (next == config) return
        if (recordHistory) {
            undoStack.add(config)
            if (undoStack.size > 25) undoStack.removeAt(0)
            redoStack.clear()
        }
        config = next
    }

    fun undoConfig() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.add(config)
        config = prev
    }

    fun redoConfig() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.add(config)
        config = next
    }

    var selectedTrackId by remember {
        mutableStateOf(initialTrack?.id ?: candidateTracks.firstOrNull()?.id)
    }
    var selectedTextUid by remember { mutableStateOf<String?>(null) }
    var selectedStickerUid by remember { mutableStateOf<String?>(null) }
    var activeTab by remember { mutableStateOf(StudioDockTab.CARDS) }

    var isMotionPlaying by remember { mutableStateOf(true) }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var isPreviewingHook by remember { mutableStateOf(false) }
    var hookPreviewJob by remember { mutableStateOf<Job?>(null) }
    var hookMediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var hookFocusRequest by remember { mutableStateOf<AudioFocusRequest?>(null) }
    val activeAudioTrack = config.resolveAudioTrack()
    var isDetectingBestPart by remember { mutableStateOf(false) }
    var bestPartJob by remember { mutableStateOf<Job?>(null) }
    var bestPartResult by remember(activeAudioTrack?.id) { mutableStateOf<BestPartResult?>(null) }
    var userEditedHook by remember(activeAudioTrack?.id) { mutableStateOf(false) }
    var autoDetectedTrackId by remember { mutableStateOf<String?>(null) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var showSongPicker by remember { mutableStateOf(false) }

    val isIndonesian = LocalIsIndonesian.current
    var rawPreviewBgFrame by remember { mutableStateOf<Bitmap?>(null) }
    var previewBgFrame by remember { mutableStateOf<Bitmap?>(null) }
    var blurredPreviewBg by remember { mutableStateOf<Bitmap?>(null) }
    var cutoutBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cachedCutoutKey by remember { mutableStateOf<Pair<Bitmap, PosterCutQuality>?>(null) }
    var cachedCutoutBmp by remember { mutableStateOf<Bitmap?>(null) }
    var stickerBitmaps by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    var isLoadingMedia by remember { mutableStateOf(false) }
    var isEnhancing by remember { mutableStateOf(false) }
    var enhanceProgress by remember { mutableFloatStateOf(0f) }
    var isSegmenting by remember { mutableStateOf(false) }
    var cardTints by remember { mutableStateOf<Map<String, Color>>(emptyMap()) }
    val tintCache = remember { LinkedHashMap<String, Color>() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    LaunchedEffect(previewBgFrame) {
        val src = previewBgFrame
        blurredPreviewBg = if (src != null && !src.isRecycled) {
            withContext(Dispatchers.Default) {
                runCatching { PosterRenderer.fastBoxBlur(src, radius = 14, maxDim = 360) }.getOrNull()
            }
        } else {
            null
        }
    }

    fun abandonHookAudioFocus() {
        val req = hookFocusRequest
        hookFocusRequest = null
        if (req != null) {
            runCatching { audioManager?.abandonAudioFocusRequest(req) }
        }
    }

    fun stopHookPreview() {
        hookPreviewJob?.cancel()
        hookPreviewJob = null
        val mp = hookMediaPlayer
        hookMediaPlayer = null
        if (mp != null) {
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        abandonHookAudioFocus()
        isPreviewingHook = false
    }

    fun startHookPreview(track: Track, startMs: Long, clipMs: Long) {
        if (track.contentUri.startsWith("preview://")) {
            statusNotice = "Audio preview is available for local and streaming tracks"
            return
        }
        stopHookPreview()
        isPreviewingHook = true
        statusNotice = "Loading audio preview..."
        hookPreviewJob = scope.launch {
            var createdPlayer: MediaPlayer? = null
            try {
                val resolved = withContext(Dispatchers.IO) {
                    val rawUri = Uri.parse(track.contentUri)
                    streamQualityRouter?.resolveForExportBlocking(rawUri, track)
                }
                val playUri = resolved?.uri ?: Uri.parse(track.contentUri)
                val headers = resolved?.headers.orEmpty()
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val mp = withContext(Dispatchers.IO) {
                    val player = MediaPlayer()
                    createdPlayer = player
                    try {
                        player.setAudioAttributes(attrs)
                        when (playUri.scheme?.lowercase()) {
                            "http", "https" -> player.setDataSource(context, playUri, headers)
                            "file" -> player.setDataSource(playUri.path ?: playUri.toString())
                            else -> player.setDataSource(context, playUri)
                        }
                        player.prepare()
                        val seekPos = startMs.coerceIn(0L, (player.duration - 500).coerceAtLeast(0).toLong()).toInt()
                        if (seekPos > 0) player.seekTo(seekPos)
                        player
                    } catch (t: Throwable) {
                        runCatching { player.release() }
                        throw t
                    }
                }
                val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener { change ->
                        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                            stopHookPreview()
                        }
                    }
                    .build()
                hookFocusRequest = focusReq
                runCatching { audioManager?.requestAudioFocus(focusReq) }

                hookMediaPlayer = mp
                createdPlayer = null
                mp.setOnCompletionListener { stopHookPreview() }
                mp.start()
                statusNotice = "Playing ${formatDurationMs(startMs)} - ${formatDurationMs(startMs + clipMs)}"
                delay(clipMs.coerceIn(3_000L, PosterVideoExporter.MAX_CLIP_DURATION_SEC * 1000L))
                stopHookPreview()
            } catch (_: CancellationException) {
                createdPlayer?.let { runCatching { it.release() } }
                abandonHookAudioFocus()
            } catch (t: Throwable) {
                createdPlayer?.let { runCatching { it.release() } }
                stopHookPreview()
                statusNotice = "Preview failed: ${t.message ?: "stream error"}"
            }
        }
    }

    fun runBestPartDetection(autoPreview: Boolean) {
        val lead = config.resolveAudioTrack() ?: return
        bestPartJob?.cancel()
        isDetectingBestPart = true
        if (autoPreview) {
            statusNotice = "Detecting Best Part for ${lead.title}..."
        }
        bestPartJob = scope.launch {
            try {
                val res = BestPartDetector.detectBestPart(
                    context = context,
                    track = lead,
                    clipDurationSec = config.clipDurationSec,
                    streamQualityRouter = streamQualityRouter,
                    okHttpClient = okHttpClient,
                    lyricsRepository = lyricsRepository,
                )
                autoDetectedTrackId = lead.id
                userEditedHook = false
                bestPartResult = res
                config = config.copy(audioTrackId = lead.id, audioStartMs = res.startMs)
                statusNotice = "Best Part · ${formatDurationMs(res.startMs)} (${res.source.badge})"
                if (autoPreview && config.includeSongAudio && !lead.contentUri.startsWith("preview://")) {
                    startHookPreview(lead, res.startMs, res.durationMs)
                }
            } catch (_: CancellationException) {
                // ignore
            } finally {
                isDetectingBestPart = false
                bestPartJob = null
            }
        }
    }

    LaunchedEffect(config.mediaMode, config.includeSongAudio, activeAudioTrack?.id, userEditedHook) {
        if (config.mediaMode == PosterMediaMode.PHOTO || !config.includeSongAudio) {
            stopHookPreview()
        } else {
            val lead = activeAudioTrack
            if (lead != null && !userEditedHook && autoDetectedTrackId != lead.id) {
                runBestPartDetection(autoPreview = false)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopHookPreview()
            bestPartJob?.cancel()
            exportJob?.cancel()
        }
    }

    // 1) Decode background photo, video first-frame, or blurred album cover
    val leadArtUri = activeAudioTrack?.let { customArtworks[it.id] ?: it.artworkUri }
    LaunchedEffect(config.backgroundUri, config.backgroundIsVideo, config.backgroundStyle, leadArtUri) {
        val uriStr = if (config.backgroundStyle == PosterBackgroundStyle.BLURRED_COVER && !leadArtUri.isNullOrBlank()) {
            leadArtUri
        } else {
            config.backgroundUri
        }
        if (uriStr.isNullOrBlank()) {
            rawPreviewBgFrame = null
            previewBgFrame = null
            cutoutBitmap = null
            cachedCutoutKey = null
            cachedCutoutBmp = null
            isSegmenting = false
            isEnhancing = false
            return@LaunchedEffect
        }
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return@LaunchedEffect
        isLoadingMedia = true
        try {
            val isVid = config.backgroundIsVideo && config.backgroundStyle == PosterBackgroundStyle.ORIGINAL
            if (isVid) {
                val firstFrame = SubjectCutoutEngine.extractVideoFrame(context, uri, timeUs = 0L, maxDim = 1080)
                if (firstFrame == null) {
                    rawPreviewBgFrame = null
                    previewBgFrame = null
                    cutoutBitmap = null
                    cachedCutoutKey = null
                    cachedCutoutBmp = null
                    statusNotice = if (isIndonesian) "Gagal memuat video latar" else "Failed to load background video"
                } else {
                    cachedCutoutKey = null
                    cachedCutoutBmp = null
                    cutoutBitmap = null
                    rawPreviewBgFrame = firstFrame
                    previewBgFrame = firstFrame
                    statusNotice = if (isIndonesian) "Video latar dimuat" else "Background video loaded"
                }
            } else {
                val rawBmp = if (uri.scheme?.lowercase() == "http" || uri.scheme?.lowercase() == "https") {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            okHttpClient.newCall(Request.Builder().url(uriStr).get().build()).execute().use { res ->
                                if (!res.isSuccessful) return@use null
                                val bytes = res.body.bytes()
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }
                        }.getOrNull()
                    }
                } else {
                    SubjectCutoutEngine.decodeSafeOrientedBitmap(context, uri, maxDim = 1440)
                }
                val finalBmp = if (config.backgroundStyle == PosterBackgroundStyle.BLURRED_COVER && rawBmp != null) {
                    withContext(Dispatchers.Default) {
                        PosterRenderer.fastBoxBlur(rawBmp, radius = 16, maxDim = 480)
                    }
                } else {
                    rawBmp
                }
                cachedCutoutKey = null
                cachedCutoutBmp = null
                cutoutBitmap = null
                rawPreviewBgFrame = finalBmp
                previewBgFrame = finalBmp
            }
        } finally {
            isLoadingMedia = false
        }
    }

    // 1.5) Optional on-device Real-ESRGAN neural photo super-resolution (Enhance / HD 4x)
    LaunchedEffect(rawPreviewBgFrame, config.enhanceLevel, config.backgroundIsVideo, config.backgroundStyle, config.backgroundUri) {
        val raw = rawPreviewBgFrame
        if (raw == null ||
            raw.isRecycled ||
            config.backgroundIsVideo ||
            config.backgroundStyle != PosterBackgroundStyle.ORIGINAL ||
            config.enhanceLevel == PosterEnhanceLevel.OFF
        ) {
            previewBgFrame = raw
            isEnhancing = false
            enhanceProgress = 0f
            return@LaunchedEffect
        }
        isEnhancing = true
        enhanceProgress = 0.08f
        try {
            val sr = OnnxPosterAiEngine.enhancePhotoWithRealEsrgan(
                context = context,
                source = raw,
                level = config.enhanceLevel,
                cacheKey = config.backgroundUri,
                onProgress = { p -> enhanceProgress = p },
            )
            previewBgFrame = sr ?: raw
            statusNotice = if (sr != null) {
                if (isIndonesian) "Foto ditingkatkan (${config.enhanceLevel.label})" else "Photo enhanced (${config.enhanceLevel.label})"
            } else {
                if (isIndonesian) "Menggunakan resolusi asli" else "Using original resolution"
            }
        } finally {
            isEnhancing = false
        }
    }

    // 2) Run ONNX MODNet portrait matting (with ML Kit fallback) & cache per background + quality
    LaunchedEffect(previewBgFrame, config.enableSubjectCutout, config.backgroundStyle, config.cutQuality) {
        val src = previewBgFrame
        if (src == null ||
            src.isRecycled ||
            !config.enableSubjectCutout ||
            config.backgroundStyle != PosterBackgroundStyle.ORIGINAL
        ) {
            cutoutBitmap = null
            isSegmenting = false
            return@LaunchedEffect
        }
        val key = src to config.cutQuality
        if (cachedCutoutKey == key) {
            cutoutBitmap = cachedCutoutBmp
            isSegmenting = false
            return@LaunchedEffect
        }
        isSegmenting = true
        val seg = SubjectCutoutEngine.extractForegroundSubject(context, src, config.cutQuality)
        cachedCutoutKey = key
        cachedCutoutBmp = seg
        cutoutBitmap = seg
        isSegmenting = false
        statusNotice = if (seg != null) {
            if (isIndonesian) "Subjek AI 3D terdeteksi" else "3D AI subject detected"
        } else {
            if (isIndonesian) "Subjek depan tidak terdeteksi" else "No foreground subject detected"
        }
    }

    // 3) Decode photo stickers cleanly in background with ONNX MODNet cutout
    val stickerKeys = remember(config.stickers) { config.stickers.map { it.uid to it.uri } }
    LaunchedEffect(stickerKeys) {
        val loaded = withContext(Dispatchers.IO) {
            val map = LinkedHashMap<String, Bitmap>()
            stickerKeys.forEach { (uid, uriStr) ->
                if (!uriStr.isNullOrBlank()) {
                    stickerBitmaps[uid]?.takeIf { !it.isRecycled }?.let {
                        map[uid] = it
                        return@forEach
                    }
                    val bmp = runCatching {
                        SubjectCutoutEngine.decodeSafeOrientedBitmap(context, Uri.parse(uriStr), maxDim = 960)
                    }.getOrNull()
                    if (bmp != null) {
                        val cut = runCatching {
                            SubjectCutoutEngine.extractForegroundSubject(context, bmp, config.cutQuality)
                        }.getOrNull()
                        map[uid] = cut ?: bmp
                    }
                }
            }
            map
        }
        stickerBitmaps = loaded
    }

    // 4) Async Palette tint extraction keyed by track IDs + artwork URIs
    val slotArtKeys = remember(config.slots, customArtworks) {
        config.slots.map { slot ->
            slot.track.id to (customArtworks[slot.track.id] ?: slot.track.artworkUri)
        }
    }
    LaunchedEffect(slotArtKeys) {
        val missing = slotArtKeys.filter { (id, raw) ->
            !raw.isNullOrBlank() && !raw.startsWith("preview://") && !tintCache.containsKey("$id|$raw")
        }
        if (missing.isNotEmpty()) {
            val fetched = withContext(Dispatchers.IO) {
                val out = LinkedHashMap<String, Color>()
                missing.forEach { (id, raw) ->
                    val uriStr = raw ?: return@forEach
                    val bmp = runCatching {
                        val uri = Uri.parse(uriStr)
                        val s = uri.scheme?.lowercase().orEmpty()
                        if (s == "http" || s == "https") {
                            okHttpClient.newCall(Request.Builder().url(uriStr).get().build()).execute().use { res ->
                                if (!res.isSuccessful) return@use null
                                val bytes = res.body.bytes()
                                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                                val opts = BitmapFactory.Options().apply {
                                    inSampleSize = SubjectCutoutEngine.computeSampleSize(bounds.outWidth, bounds.outHeight, 160)
                                }
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                            }
                        } else {
                            context.contentResolver.openInputStream(uri)?.use { stream ->
                                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                BitmapFactory.decodeStream(stream, null, opts)
                            }
                        }
                    }.getOrNull() ?: return@forEach
                    runCatching {
                        val pal = Palette.from(bmp).maximumColorCount(8).generate()
                        val rgb = pal.getMutedColor(pal.getVibrantColor(android.graphics.Color.rgb(64, 68, 82)))
                        out["$id|$uriStr"] = Color(rgb)
                    }
                    bmp.recycle()
                }
                out
            }
            tintCache.putAll(fetched)
        }
        val activeMap = LinkedHashMap<String, Color>()
        slotArtKeys.forEach { (id, raw) ->
            if (!raw.isNullOrBlank()) {
                tintCache["$id|$raw"]?.let { activeMap[id] = it }
            }
        }
        cardTints = activeMap
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            statusNotice = "Loading photo..."
            pushConfig(
                config.copy(
                    backgroundUri = uri.toString(),
                    backgroundIsVideo = false,
                    backgroundStyle = PosterBackgroundStyle.ORIGINAL,
                    mediaMode = if (config.mediaMode == PosterMediaMode.VIDEO) PosterMediaMode.PHOTO else config.mediaMode,
                ),
            )
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            statusNotice = if (isIndonesian) "Memuat video..." else "Loading video..."
            pushConfig(
                config.copy(
                    backgroundUri = uri.toString(),
                    backgroundIsVideo = true,
                    backgroundStyle = PosterBackgroundStyle.ORIGINAL,
                    mediaMode = PosterMediaMode.VIDEO,
                    enhanceLevel = PosterEnhanceLevel.OFF,
                ),
            )
        }
    }

    val stickerPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            val uid = UUID.randomUUID().toString()
            val item = PosterStickerItem(uid = uid, kind = PosterStickerKind.USER_PHOTO, uri = uri.toString())
            pushConfig(config.withAddedSticker(item))
            selectedStickerUid = uid
            statusNotice = "Photo sticker added"
        }
    }

    val motionTransition = rememberInfiniteTransition(label = "posterMotion")
    val animPhaseState = motionTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (4400f / config.motionSpeed.coerceIn(0.5f, 1.5f)).roundToInt(),
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "phase",
    )
    val animateMotion = config.mediaMode != PosterMediaMode.PHOTO && isMotionPlaying
    val selectedSlot = config.slots.firstOrNull { it.track.id == selectedTrackId } ?: config.slots.firstOrNull()
    val selectedTextItem = config.texts.firstOrNull { it.uid == selectedTextUid } ?: config.texts.firstOrNull()
    val selectedStickerItem = config.stickers.firstOrNull { it.uid == selectedStickerUid } ?: config.stickers.firstOrNull()

    var pendingLegacySaveShare by remember { mutableStateOf<Boolean?>(null) }
    var runExportRef by remember { mutableStateOf<(Boolean) -> Unit>({}) }
    val writeStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val queuedShare = pendingLegacySaveShare
        pendingLegacySaveShare = null
        if (granted && queuedShare != null) {
            runExportRef(queuedShare)
        } else if (!granted) {
            statusNotice = "Storage permission is required to save to Gallery"
        }
    }

    fun exportPoster(share: Boolean) {
        if (isExporting) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingLegacySaveShare = share
            writeStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        stopHookPreview()
        if (config.slots.isEmpty()) {
            statusNotice = "Add at least 1 song card"
            showSongPicker = true
            return
        }
        isExporting = true
        exportProgress = 0.04f
        statusNotice = if (config.mediaMode == PosterMediaMode.PHOTO) "Rendering QHD PNG..." else "Preparing 1080p MP4..."
        exportJob = scope.launch {
            try {
                if (config.mediaMode == PosterMediaMode.PHOTO) {
                    exportProgress = 0.25f
                    val bmp = PosterRenderer.renderBitmap(context, config, customArtworks, palette, okHttpClient, cutoutBitmap)
                    exportProgress = 0.78f
                    val galleryRes = PosterRenderer.savePosterToGallery(context, bmp)
                    exportProgress = 0.92f
                    val finalMessage = if (share) {
                        val shareRes = PosterRenderer.sharePosterPng(context, bmp, config.tracks)
                        when {
                            shareRes.isSuccess && galleryRes.isSuccess -> "Saved to Gallery & ready to share"
                            shareRes.isSuccess -> "Ready to share (${galleryRes.exceptionOrNull()?.message ?: "failed to save to Gallery"})"
                            else -> shareRes.exceptionOrNull()?.message ?: "Failed to share"
                        }
                    } else {
                        galleryRes.fold(onSuccess = { it }, onFailure = { it.message ?: "Failed to save to Gallery" })
                    }
                    bmp.recycle()
                    exportProgress = 1f
                    statusNotice = finalMessage
                    if (galleryRes.isSuccess) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Poster saved to Gallery", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    val mp4Res = PosterVideoExporter.exportMp4Detailed(
                        context = context,
                        config = config,
                        customArtworks = customArtworks,
                        palette = palette,
                        okHttpClient = okHttpClient,
                        precomputedCutout = cutoutBitmap,
                        streamQualityRouter = streamQualityRouter,
                        onProgress = { p, stage ->
                            scope.launch(Dispatchers.Main.immediate) {
                                exportProgress = p.coerceIn(0f, 1f)
                                statusNotice = stage
                            }
                        },
                    )
                    val finalRes = mp4Res.fold(
                        onSuccess = { detail ->
                            val resLabel = "${detail.widthPx}p"
                            val audioNote = if (detail.audioRequested && !detail.audioIncluded) " (without audio)" else ""
                            val audioTrack = config.resolveAudioTrack()
                            val clipMs = if (config.includeSongAudio && audioTrack != null) {
                                PosterVideoExporter.computeAudioClipWindow(
                                    trackDurationMs = audioTrack.durationMs,
                                    requestedStartMs = config.audioStartMs,
                                    requestedClipSec = config.clipDurationSec,
                                ).second
                            } else {
                                5_000L
                            }
                            val galleryRes = PosterVideoExporter.saveVideoToGallery(
                                context = context,
                                mp4File = detail.file,
                                resolutionLabel = resLabel,
                                durationMs = clipMs,
                                widthPx = detail.widthPx,
                                heightPx = detail.heightPx,
                            )
                            if (share) {
                                val shareRes = PosterVideoExporter.shareVideoMp4(context, detail.file, config.tracks)
                                shareRes.map {
                                    if (galleryRes.isSuccess) {
                                        "Saved to Gallery ($resLabel MP4) & ready to share$audioNote"
                                    } else {
                                        "Ready to share $resLabel MP4$audioNote"
                                    }
                                }
                            } else {
                                galleryRes.map { "$it$audioNote" }
                            }.also { combined ->
                                if (combined.isSuccess && galleryRes.isSuccess) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Video poster saved to Gallery", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        },
                        onFailure = { Result.failure(it) },
                    )
                    exportProgress = 1f
                    statusNotice = finalRes.fold(onSuccess = { it }, onFailure = { it.message ?: "MP4 export failed" })
                }
            } catch (_: CancellationException) {
                statusNotice = "Export canceled"
            } finally {
                isExporting = false
                exportJob = null
            }
        }
    }
    runExportRef = { share -> exportPoster(share) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioStageBg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Lirava Top Action Bar: Back | Song Poster | Undo | Redo | Randomize | Save
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(StudioSurface)
                    .border(0.6.dp, StudioBorder, CircleShape)
                    .bouncableClick { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = tr("Back", "Kembali"), tint = StudioTextPrimary, modifier = Modifier.size(18.dp))
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 6.dp),
            ) {
                Text(tr("Poster Studio", "Studio Poster"), color = StudioTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    text = statusNotice ?: "${config.mediaMode.label} · ${config.aspectRatio.label}",
                    color = StudioTextSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            StudioIconBtn(
                icon = Icons.AutoMirrored.Rounded.Undo,
                desc = tr("Undo", "Urungkan"),
                enabled = undoStack.isNotEmpty(),
                onClick = { undoConfig() },
            )
            StudioIconBtn(
                icon = Icons.AutoMirrored.Rounded.Redo,
                desc = tr("Redo", "Ulangi"),
                enabled = redoStack.isNotEmpty(),
                onClick = { redoConfig() },
            )
            StudioIconBtn(
                icon = Icons.Rounded.Shuffle,
                desc = tr("Randomize", "Acak Desain"),
                enabled = true,
                onClick = {
                    val seed = System.currentTimeMillis() + shuffleSeed++
                    pushConfig(config.withShuffledDesign(seed))
                    statusNotice = if (isIndonesian) "Desain diacak" else "Design randomized"
                },
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioTextPrimary)
                    .bouncableClick(enabled = !isExporting) { exportPoster(share = false) }
                    .padding(horizontal = 11.dp, vertical = 7.dp),
            ) {
                Text(tr("Save", "Simpan"), color = StudioStageBg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Interactive Poster Stage Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            val aspectF = config.aspectRatio.widthPx.toFloat() / config.aspectRatio.heightPx.toFloat().coerceAtLeast(1f)
            val videoUriForStage = if (config.mediaMode == PosterMediaMode.VIDEO &&
                config.backgroundIsVideo &&
                config.backgroundStyle == PosterBackgroundStyle.ORIGINAL
            ) {
                config.backgroundUri
            } else {
                null
            }

            AuvalysPosterStagePreview(
                config = config,
                selectedTrackId = selectedTrackId,
                selectedTextUid = selectedTextUid,
                selectedStickerUid = selectedStickerUid,
                previewBgFrame = previewBgFrame,
                blurredBgFrame = blurredPreviewBg,
                cutoutBitmap = cutoutBitmap,
                stickerBitmaps = stickerBitmaps,
                cardTints = cardTints,
                palette = palette,
                animateMotion = animateMotion,
                livePhaseProvider = { animPhaseState.value },
                videoBgUri = videoUriForStage,
                isVideoPlaying = isMotionPlaying,
                onSelectCard = { id ->
                    selectedTrackId = id
                    selectedTextUid = null
                    selectedStickerUid = null
                },
                onTransformCard = { id, dxNorm, dyNorm, zoom, rotDelta ->
                    selectedTrackId = id
                    config = config.withUpdatedSlot(id) { cur ->
                        cur.copy(
                            xFrac = cur.xFrac + dxNorm,
                            yFrac = cur.yFrac + dyNorm,
                            scale = cur.scale * zoom,
                            rotationDeg = cur.rotationDeg + rotDelta,
                        ).clamped()
                    }
                },
                onSelectText = { uid ->
                    selectedTextUid = uid
                    selectedStickerUid = null
                    activeTab = StudioDockTab.TEXT
                },
                onTransformText = { uid, dxNorm, dyNorm, zoom, rotDelta ->
                    selectedTextUid = uid
                    config = config.withUpdatedText(uid) { cur ->
                        cur.copy(
                            xFrac = cur.xFrac + dxNorm,
                            yFrac = cur.yFrac + dyNorm,
                            size = cur.size * zoom,
                            rotationDeg = cur.rotationDeg + rotDelta,
                        ).clamped()
                    }
                },
                onSelectSticker = { uid ->
                    selectedStickerUid = uid
                    selectedTextUid = null
                    activeTab = StudioDockTab.STICKER
                },
                onTransformSticker = { uid, dxNorm, dyNorm, zoom, rotDelta ->
                    selectedStickerUid = uid
                    config = config.withUpdatedSticker(uid) { cur ->
                        cur.copy(
                            xFrac = cur.xFrac + dxNorm,
                            yFrac = cur.yFrac + dyNorm,
                            size = cur.size * zoom,
                            rotationDeg = cur.rotationDeg + rotDelta,
                        ).clamped()
                    }
                },
                onClearSelection = {
                    selectedTrackId = null
                    selectedTextUid = null
                    selectedStickerUid = null
                },
                onTransformPhoto = { dxNorm, dyNorm, zoom, rotDelta ->
                    val pt = config.photoTransform
                    config = config.copy(
                        photoTransform = pt.copy(
                            panX = pt.panX + dxNorm,
                            panY = pt.panY + dyNorm,
                            zoom = pt.zoom * zoom,
                            rotationDeg = pt.rotationDeg + rotDelta,
                        ).clamped(),
                    )
                },
                modifier = Modifier
                    .aspectRatio(aspectF)
                    .fillMaxSize(),
            )

            if (isLoadingMedia || isEnhancing || isSegmenting || isExporting) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xD90D0E14))
                        .border(0.6.dp, StudioBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = StudioTextPrimary)
                            Text(
                                text = when {
                                    isExporting -> statusNotice ?: tr("Exporting...", "Mengekspor...")
                                    isEnhancing -> tr("Enhancing HD photo (Real-ESRGAN)...", "Meningkatkan foto HD (Real-ESRGAN)...")
                                    isSegmenting -> tr("Refining AI cutout (MODNet)...", "Memotong subjek AI (MODNet)...")
                                    else -> tr("Loading media...", "Memuat media...")
                                },
                                color = StudioTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        if (isExporting || isEnhancing) {
                            LinearProgressIndicator(
                                progress = { if (isExporting) exportProgress else enhanceProgress },
                                modifier = Modifier
                                    .width(190.dp)
                                    .height(4.dp)
                                    .clip(CircleShape),
                                color = StudioTextPrimary,
                                trackColor = Color.White.copy(alpha = 0.2f),
                            )
                        }
                    }
                }
            }
        }

        // Lirava Bottom Studio Editor Dock
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(StudioDockBg)
                .border(0.6.dp, StudioBorder, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .padding(top = 8.dp, bottom = 6.dp),
        ) {
            // 9-Tab Horizontal Scrollable Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StudioDockTab.entries.forEach { tab ->
                    val active = tab == activeTab
                    val tabLabel = tr(tab.labelEn, tab.labelId)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) StudioTextPrimary else StudioSurface)
                            .border(0.6.dp, if (active) StudioTextPrimary else StudioBorder, RoundedCornerShape(10.dp))
                            .clickable { activeTab = tab }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tabLabel,
                            tint = if (active) StudioStageBg else StudioTextSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = tabLabel,
                            color = if (active) StudioStageBg else StudioTextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Active Tab Control Content
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 128.dp, max = 186.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (activeTab) {
                    StudioDockTab.PHOTO -> PhotoTabContent(
                        config = config,
                        onPickPhoto = { photoPicker.launch("image/*") },
                        onPickVideo = { videoPicker.launch("video/*") },
                        onClearMedia = {
                            pushConfig(
                                config.copy(
                                    backgroundUri = null,
                                    backgroundIsVideo = false,
                                    photoTransform = PosterPhotoTransform(),
                                ),
                            )
                        },
                        onUpdateConfig = { pushConfig(it, recordHistory = false) },
                    )

                    StudioDockTab.CARDS -> CardsTabContent(
                        config = config,
                        selectedSlot = selectedSlot,
                        onSelectCard = { selectedTrackId = it },
                        onUpdateConfig = { pushConfig(it, recordHistory = true) },
                        onLiveUpdateConfig = { pushConfig(it, recordHistory = false) },
                    )

                    StudioDockTab.CARD_STYLE -> CardStyleTabContent(
                        config = config,
                        onUpdatePreset = { pushConfig(it, recordHistory = true) },
                        onLiveUpdate = { pushConfig(it, recordHistory = false) },
                    )

                    StudioDockTab.BG_STYLE -> BackgroundStyleTabContent(
                        config = config,
                        onUpdateConfig = { pushConfig(it, recordHistory = true) },
                        onLiveUpdate = { pushConfig(it, recordHistory = false) },
                    )

                    StudioDockTab.EFFECTS -> EffectsTabContent(
                        config = config,
                        onUpdatePreset = { pushConfig(it, recordHistory = true) },
                        onLiveUpdate = { pushConfig(it, recordHistory = false) },
                    )

                    StudioDockTab.TEXT -> TextTabContent(
                        config = config,
                        selectedTextItem = selectedTextItem,
                        onSelectText = { selectedTextUid = it },
                        onAddText = { txt, style, colorArgb ->
                            val uid = UUID.randomUUID().toString()
                            pushConfig(config.withAddedText(PosterTextItem(uid = uid, text = txt, style = style, colorArgb = colorArgb)))
                            selectedTextUid = uid
                        },
                        onLiveUpdate = { pushConfig(it, recordHistory = false) },
                        onUpdateCommit = { pushConfig(it, recordHistory = true) },
                    )

                    StudioDockTab.STICKER -> StickerTabContent(
                        config = config,
                        selectedSticker = selectedStickerItem,
                        onSelectSticker = { selectedStickerUid = it },
                        onAddBuiltin = { kind ->
                            val uid = UUID.randomUUID().toString()
                            pushConfig(config.withAddedSticker(PosterStickerItem(uid = uid, kind = kind)))
                            selectedStickerUid = uid
                        },
                        onPickCutoutSticker = { stickerPhotoPicker.launch("image/*") },
                        onLiveUpdate = { pushConfig(it, recordHistory = false) },
                        onRemoveSticker = { uid ->
                            pushConfig(config.withRemovedSticker(uid))
                            if (selectedStickerUid == uid) selectedStickerUid = null
                        },
                    )

                    StudioDockTab.SONG -> SongTabContent(
                        config = config,
                        selectedTrackId = selectedTrackId,
                        isDetectingBestPart = isDetectingBestPart,
                        bestPartResult = bestPartResult,
                        isPreviewingHook = isPreviewingHook,
                        isMotionPlaying = isMotionPlaying,
                        onToggleMotion = { isMotionPlaying = !isMotionPlaying },
                        onOpenSongPicker = { showSongPicker = true },
                        onSelectCard = { selectedTrackId = it },
                        onRemoveTrack = { id ->
                            pushConfig(config.withRemovedTrack(id))
                            if (selectedTrackId == id) selectedTrackId = config.slots.firstOrNull { it.track.id != id }?.track?.id
                        },
                        onRunBestPart = { runBestPartDetection(autoPreview = true) },
                        onTogglePreviewAudio = { track, startMs, clipMs ->
                            if (isPreviewingHook) stopHookPreview() else startHookPreview(track, startMs, clipMs)
                        },
                        onUserEditedHook = { userEditedHook = true },
                        onUpdateConfig = { pushConfig(it, recordHistory = true) },
                        onLiveUpdate = { pushConfig(it, recordHistory = false) },
                    )

                    StudioDockTab.EXPORT -> ExportTabContent(
                        config = config,
                        isExporting = isExporting,
                        onUpdateConfig = { pushConfig(it, recordHistory = true) },
                        onSaveGallery = { exportPoster(share = false) },
                        onSharePoster = { exportPoster(share = true) },
                    )
                }
            }
        }
    }

    if (showSongPicker) {
        val currentIds = config.tracks.map { it.id }.toSet()
        AlertDialog(
            onDismissRequest = { showSongPicker = false },
            containerColor = StudioDockBg,
            titleContentColor = StudioTextPrimary,
            textContentColor = StudioTextPrimary,
            title = { Text("Select Songs for Poster (${config.tracks.size}/${PosterConfig.MAX_SONGS})", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(candidateTracks, key = { it.id }) { tr ->
                        val added = tr.id in currentIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val next = if (added) config.withRemovedTrack(tr.id) else config.withAddedTrack(tr)
                                    pushConfig(next)
                                    if (!added) selectedTrackId = tr.id
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TrackArtwork(
                                artworkUri = tr.artworkUri,
                                artworkKey = tr.id,
                                contentDescription = tr.title,
                                modifier = Modifier.size(38.dp),
                                cornerRadius = 8.dp,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tr.title, color = StudioTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(tr.artist, color = StudioTextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                text = if (added) "Added" else "+ Add",
                                color = if (added) Color(0xFF9BC1A6) else StudioTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        HorizontalDivider(color = StudioBorder)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSongPicker = false }) {
                    Text("Done", color = StudioTextPrimary)
                }
            },
        )
    }
}

@Composable
private fun PhotoTabContent(
    config: PosterConfig,
    onPickPhoto: () -> Unit,
    onPickVideo: () -> Unit,
    onClearMedia: () -> Unit,
    onUpdateConfig: (PosterConfig) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        StudioPill(tr("Choose Photo", "Pilih Foto"), selected = false, icon = Icons.Rounded.PhotoLibrary, onClick = onPickPhoto)
        StudioPill(tr("Choose Video", "Pilih Video"), selected = config.backgroundIsVideo, icon = Icons.Rounded.Videocam, onClick = onPickVideo)
        if (config.backgroundUri != null) {
            StudioPill(tr("Clear", "Hapus"), selected = false, icon = Icons.Rounded.Close, onClick = onClearMedia)
        }
    }
    val pt = config.photoTransform
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        StudioPill(tr("Fill Screen", "Penuhi Layar"), selected = !pt.fitToScreen) {
            onUpdateConfig(config.copy(photoTransform = pt.copy(fitToScreen = !pt.fitToScreen).clamped()))
        }
        StudioPill(tr("Mirror", "Cermin"), selected = pt.mirror) {
            onUpdateConfig(config.copy(photoTransform = pt.copy(mirror = !pt.mirror).clamped()))
        }
        if (pt.zoom != 1f || pt.panX != 0f || pt.panY != 0f || pt.rotationDeg != 0f) {
            StudioPill(tr("Reset Frame", "Reset Posisi"), selected = false) {
                onUpdateConfig(config.copy(photoTransform = pt.copy(zoom = 1f, panX = 0f, panY = 0f, rotationDeg = 0f)))
            }
        }
    }
    if (!config.backgroundIsVideo && config.backgroundUri != null && config.backgroundStyle == PosterBackgroundStyle.ORIGINAL) {
        Text(
            tr("AI HD Photo Enhance (Real-ESRGAN)", "Peningkat Foto AI HD (Real-ESRGAN)"),
            color = StudioTextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            PosterEnhanceLevel.entries.forEach { lvl ->
                StudioPill(lvl.label, selected = config.enhanceLevel == lvl) {
                    onUpdateConfig(config.copy(enhanceLevel = lvl))
                }
            }
        }
    }
    if (config.backgroundStyle == PosterBackgroundStyle.ORIGINAL) {
        StudioSwitchRow(
            label = tr("AI Subject in Front of Cards (MODNet 3D)", "Subjek AI di Depan Kartu (MODNet 3D)"),
            checked = config.enableSubjectCutout,
            onCheckedChange = { onUpdateConfig(config.copy(enableSubjectCutout = it)) },
        )
        if (config.enableSubjectCutout) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                PosterCutQuality.entries.forEach { q ->
                    val label = when (q) {
                        PosterCutQuality.FAST -> tr("Cutout: Fast", "Potong: Cepat")
                        PosterCutQuality.PRECISE -> tr("Cutout: Precise", "Potong: Presisi")
                    }
                    StudioPill(label, selected = config.cutQuality == q) {
                        onUpdateConfig(config.copy(cutQuality = q))
                    }
                }
            }
            StudioSlider(
                tr("Portrait Depth Bokeh", "Bokeh Kedalaman Potret"),
                config.glass.depthOfField,
                0f..1f,
                "${(config.glass.depthOfField * 100).roundToInt()}%",
            ) { v ->
                onUpdateConfig(config.copy(glass = config.glass.copy(depthOfField = v).clamped()))
            }
        }
    }
    StudioSlider(tr("Photo Zoom", "Zoom Foto"), pt.zoom, 0.65f..2.6f, "${(pt.zoom * 100).roundToInt()}%") {
        onUpdateConfig(config.copy(photoTransform = pt.copy(zoom = it).clamped()))
    }
    StudioSlider(tr("Photo Rotation", "Rotasi Foto"), pt.rotationDeg, -35f..35f, "${pt.rotationDeg.roundToInt()}°") {
        onUpdateConfig(config.copy(photoTransform = pt.copy(rotationDeg = it).clamped()))
    }
    StudioSlider(tr("Cover Backlight", "Cahaya Latar Cover"), pt.cardLight, 0f..1f, "${(pt.cardLight * 100).roundToInt()}%") {
        onUpdateConfig(config.copy(photoTransform = pt.copy(cardLight = it).clamped()))
    }
}

@Composable
private fun CardsTabContent(
    config: PosterConfig,
    selectedSlot: PosterCardSlot?,
    onSelectCard: (String) -> Unit,
    onUpdateConfig: (PosterConfig) -> Unit,
    onLiveUpdateConfig: (PosterConfig) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        PosterArrangePreset.entries.forEach { preset ->
            StudioPill(preset.label, selected = config.arrangePreset == preset) {
                onUpdateConfig(config.withArrangePreset(preset))
            }
        }
    }
    if (config.slots.size > 1) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            config.slots.forEach { sl ->
                StudioPill(sl.track.title, selected = sl.track.id == selectedSlot?.track?.id) {
                    onSelectCard(sl.track.id)
                }
            }
        }
    }
    if (selectedSlot != null) {
        StudioSwitchRow(
            label = "Card Behind Subject (${selectedSlot.track.title})",
            checked = selectedSlot.behindSubject,
            onCheckedChange = { behind ->
                onUpdateConfig(config.withUpdatedSlot(selectedSlot.track.id) { it.copy(behindSubject = behind) })
            },
        )
        StudioSlider("Side Tilt", selectedSlot.tiltSideDeg, -30f..30f, "${selectedSlot.tiltSideDeg.roundToInt()}°") { v ->
            onLiveUpdateConfig(config.withUpdatedSlot(selectedSlot.track.id) { it.copy(tiltSideDeg = v).clamped() })
        }
        StudioSlider("Forward Tilt", selectedSlot.tiltForwardDeg, -24f..24f, "${selectedSlot.tiltForwardDeg.roundToInt()}°") { v ->
            onLiveUpdateConfig(config.withUpdatedSlot(selectedSlot.track.id) { it.copy(tiltForwardDeg = v).clamped() })
        }
        StudioSlider("Card Lift", selectedSlot.lift, 0f..1f, "${(selectedSlot.lift * 100).roundToInt()}%") { v ->
            onLiveUpdateConfig(config.withUpdatedSlot(selectedSlot.track.id) { it.copy(lift = v).clamped() })
        }
        StudioSlider("Card Size", selectedSlot.scale, 0.55f..1.55f, "${(selectedSlot.scale * 100).roundToInt()}%") { v ->
            onLiveUpdateConfig(config.withUpdatedSlot(selectedSlot.track.id) { it.copy(scale = v).clamped() })
        }
        StudioSlider("Rotation Angle", selectedSlot.rotationDeg, -45f..45f, "${selectedSlot.rotationDeg.roundToInt()}°") { v ->
            onLiveUpdateConfig(config.withUpdatedSlot(selectedSlot.track.id) { it.copy(rotationDeg = v).clamped() })
        }
    }
}

@Composable
private fun CardStyleTabContent(
    config: PosterConfig,
    onUpdatePreset: (PosterConfig) -> Unit,
    onLiveUpdate: (PosterConfig) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        PosterGlassPreset.entries.forEach { preset ->
            StudioPill(preset.label, selected = config.glass.preset == preset) {
                onUpdatePreset(config.withGlassPreset(preset))
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        PosterCardStyle.entries.forEach { shape ->
            StudioPill(shape.label, selected = config.cardStyle == shape) {
                onUpdatePreset(config.copy(cardStyle = shape))
            }
        }
    }
    val g = config.glass
    StudioSlider("3D Perspective", g.perspective, 0f..1f, "${(g.perspective * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(glass = g.copy(perspective = it).clamped()))
    }
    StudioSlider("Glass Thickness", g.thickness, 0f..1f, "${(g.thickness * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(glass = g.copy(thickness = it).clamped()))
    }
    StudioSlider("Frost Blur", g.frost, 0f..1f, "${(g.frost * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(glass = g.copy(frost = it).clamped()))
    }
    StudioSlider("Glass Opacity", g.opacity, 0.15f..1f, "${(g.opacity * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(glass = g.copy(opacity = it).clamped(), cardOpacity = it))
    }
    StudioSlider("Corner Radius", g.corners, 0f..1f, "${(18 + g.corners * 42).roundToInt()}dp") {
        onLiveUpdate(config.copy(glass = g.copy(corners = it).clamped()))
    }
    StudioSlider("Specular Reflection", g.reflection, 0f..1f, "${(g.reflection * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(glass = g.copy(reflection = it).clamped()))
    }
    StudioSlider("Shadow Strength", g.shadowStrength, 0f..1f, "${(g.shadowStrength * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(glass = g.copy(shadowStrength = it).clamped()))
    }
    StudioSlider("Shadow Distance", g.shadowDistance, 0f..1f, "${(g.shadowDistance * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(glass = g.copy(shadowDistance = it).clamped()))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        PosterShadowTone.entries.forEach { tone ->
            StudioPill("Shadow: ${tone.label}", selected = g.shadowTone == tone) {
                onUpdatePreset(config.copy(glass = g.copy(shadowTone = tone)))
            }
        }
    }
}

@Composable
private fun BackgroundStyleTabContent(
    config: PosterConfig,
    onUpdateConfig: (PosterConfig) -> Unit,
    onLiveUpdate: (PosterConfig) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        PosterBackgroundStyle.entries.forEach { st ->
            StudioPill(st.label, selected = config.backgroundStyle == st) {
                onUpdateConfig(config.copy(backgroundStyle = st))
            }
        }
    }
    StudioSwitchRow(
        label = "Adaptive Card Tint from Cover",
        checked = config.adaptiveCardTint,
        onCheckedChange = { onUpdateConfig(config.copy(adaptiveCardTint = it)) },
    )
    val adj = config.adjustments
    StudioSlider("Dim Background", adj.dim, 0f..0.75f, "${(adj.dim * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(adjustments = adj.copy(dim = it)))
    }
    StudioSlider("Blur Background", adj.blur, 0f..1f, "${(adj.blur * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(adjustments = adj.copy(blur = it)))
    }
    StudioSlider("Edge Vignette", adj.vignette, 0f..0.8f, "${(adj.vignette * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(adjustments = adj.copy(vignette = it)))
    }
    StudioSlider("Exposure", adj.exposure, -0.35f..0.35f, String.format(Locale.US, "%+.0f%%", adj.exposure * 100f)) {
        onLiveUpdate(config.copy(adjustments = adj.copy(exposure = it)))
    }
    StudioSlider("Contrast", adj.contrast, 0.7f..1.45f, "${(adj.contrast * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(adjustments = adj.copy(contrast = it)))
    }
    StudioSlider("Saturation", adj.saturation, 0.3f..1.6f, "${(adj.saturation * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(adjustments = adj.copy(saturation = it)))
    }
}

@Composable
private fun EffectsTabContent(
    config: PosterConfig,
    onUpdatePreset: (PosterConfig) -> Unit,
    onLiveUpdate: (PosterConfig) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        PosterLookPreset.entries.forEach { preset ->
            StudioPill(preset.label, selected = false) {
                onUpdatePreset(config.withLookPreset(preset))
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        PosterColorGrade.entries.forEach { g ->
            StudioPill(g.label, selected = config.look.grade == g) {
                onUpdatePreset(config.copy(look = config.look.copy(grade = g)))
            }
        }
    }
    StudioSwitchRow(
        label = "Corner Star Glint",
        checked = config.enableCornerGlint,
        onCheckedChange = { onUpdatePreset(config.copy(enableCornerGlint = it)) },
    )
    val lk = config.look
    StudioSlider("Key Light", lk.keyLight, 0f..1f, "${(lk.keyLight * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(look = lk.copy(keyLight = it).clamped()))
    }
    StudioSlider("Rim Edge", lk.rim, 0f..1f, "${(lk.rim * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(look = lk.copy(rim = it).clamped()))
    }
    StudioSlider("Sparkle Glint", lk.sparkle, 0f..1f, "${(lk.sparkle * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(look = lk.copy(sparkle = it).clamped()))
    }
    StudioSlider("Lens Streak", lk.streak, 0f..1f, "${(lk.streak * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(look = lk.copy(streak = it).clamped()))
    }
    StudioSlider("Card Aura Glow", lk.glow, 0f..1f, "${(lk.glow * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(look = lk.copy(glow = it).clamped()))
    }
    StudioSlider("Film Grain", lk.grain, 0f..1f, "${(lk.grain * 100).roundToInt()}%") {
        onLiveUpdate(config.copy(look = lk.copy(grain = it).clamped()))
    }
}

@Composable
private fun TextTabContent(
    config: PosterConfig,
    selectedTextItem: PosterTextItem?,
    onSelectText: (String) -> Unit,
    onAddText: (String, PosterTextStyle, Int) -> Unit,
    onLiveUpdate: (PosterConfig) -> Unit,
    onUpdateCommit: (PosterConfig) -> Unit,
) {
    var draft by remember(selectedTextItem?.uid) { mutableStateOf(selectedTextItem?.text ?: "") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        StudioPill("+ Add Text (${config.texts.size}/${PosterTextItem.MAX_TEXTS})", selected = true, icon = Icons.Rounded.Add) {
            onAddText("Listening now", PosterTextStyle.BOLD, EditorialTextSwatches.first())
        }
        if (selectedTextItem != null) {
            StudioPill("Remove", selected = false, icon = Icons.Rounded.Close) {
                onUpdateCommit(config.withRemovedText(selectedTextItem.uid))
            }
        }
    }
    if (config.texts.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            config.texts.forEach { t ->
                StudioPill(t.text.take(18).ifBlank { "Text" }, selected = t.uid == selectedTextItem?.uid) {
                    onSelectText(t.uid)
                }
            }
        }
    }
    if (selectedTextItem != null) {
        OutlinedTextField(
            value = draft,
            onValueChange = { next ->
                draft = next.take(120)
                onLiveUpdate(config.withUpdatedText(selectedTextItem.uid) { it.copy(text = draft) })
            },
            label = { Text("Custom Text", fontSize = 11.sp) },
            singleLine = true,
            colors = darkSafeFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            PosterTextStyle.entries.forEach { st ->
                StudioPill(st.label, selected = selectedTextItem.style == st) {
                    onUpdateCommit(config.withUpdatedText(selectedTextItem.uid) { it.copy(style = st) })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            EditorialTextSwatches.forEach { argb ->
                val isCur = selectedTextItem.colorArgb == argb
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(if (isCur) 2.dp else 0.8.dp, Color.White, CircleShape)
                        .clickable { onUpdateCommit(config.withUpdatedText(selectedTextItem.uid) { it.copy(colorArgb = argb) }) },
                )
            }
        }
        StudioSlider("Text Size", selectedTextItem.size, 0.55f..2.1f, "${(selectedTextItem.size * 100).roundToInt()}%") { s ->
            onLiveUpdate(config.withUpdatedText(selectedTextItem.uid) { it.copy(size = s).clamped() })
        }
    } else {
        OutlinedTextField(
            value = config.caption,
            onValueChange = { onLiveUpdate(config.copy(caption = it.take(180))) },
            label = { Text("Bottom Caption / Lyric", fontSize = 11.sp) },
            singleLine = true,
            colors = darkSafeFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun StickerTabContent(
    config: PosterConfig,
    selectedSticker: PosterStickerItem?,
    onSelectSticker: (String) -> Unit,
    onAddBuiltin: (PosterStickerKind) -> Unit,
    onPickCutoutSticker: () -> Unit,
    onLiveUpdate: (PosterConfig) -> Unit,
    onRemoveSticker: (String) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        StudioPill("+ Star Sparkle", selected = false, icon = Icons.Rounded.Star) { onAddBuiltin(PosterStickerKind.SPARKLE) }
        StudioPill("+ Bird Silhouette", selected = false, icon = Icons.Rounded.AutoFixHigh) { onAddBuiltin(PosterStickerKind.BIRD) }
        StudioPill("+ Photo Cutout (${config.stickers.size}/${PosterStickerItem.MAX_STICKERS})", selected = true, icon = Icons.Rounded.Add, onClick = onPickCutoutSticker)
    }
    if (config.stickers.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            config.stickers.forEachIndexed { idx, st ->
                StudioPill("${st.kind.label} #${idx + 1}", selected = st.uid == selectedSticker?.uid) {
                    onSelectSticker(st.uid)
                }
            }
        }
    }
    if (selectedSticker != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioPill("Mirror Sticker", selected = selectedSticker.mirror) {
                onLiveUpdate(config.withUpdatedSticker(selectedSticker.uid) { it.copy(mirror = !it.mirror) })
            }
            StudioPill("Remove Sticker", selected = false, icon = Icons.Rounded.Close) {
                onRemoveSticker(selectedSticker.uid)
            }
        }
        StudioSlider("Sticker Size", selectedSticker.size, 0.45f..2.2f, "${(selectedSticker.size * 100).roundToInt()}%") { v ->
            onLiveUpdate(config.withUpdatedSticker(selectedSticker.uid) { it.copy(size = v).clamped() })
        }
        StudioSlider("Rotate Sticker", selectedSticker.rotationDeg, -180f..180f, "${selectedSticker.rotationDeg.roundToInt()}°") { v ->
            onLiveUpdate(config.withUpdatedSticker(selectedSticker.uid) { it.copy(rotationDeg = v).clamped() })
        }
    }
}

@Composable
private fun SongTabContent(
    config: PosterConfig,
    selectedTrackId: String?,
    isDetectingBestPart: Boolean,
    bestPartResult: BestPartResult?,
    isPreviewingHook: Boolean,
    isMotionPlaying: Boolean,
    onToggleMotion: () -> Unit,
    onOpenSongPicker: () -> Unit,
    onSelectCard: (String) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onRunBestPart: () -> Unit,
    onTogglePreviewAudio: (Track, Long, Long) -> Unit,
    onUserEditedHook: () -> Unit,
    onUpdateConfig: (PosterConfig) -> Unit,
    onLiveUpdate: (PosterConfig) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        PosterMediaMode.entries.forEach { m ->
            StudioPill(m.label, selected = config.mediaMode == m) { onUpdateConfig(config.copy(mediaMode = m)) }
        }
        StudioPill("+ Song (${config.tracks.size}/${PosterConfig.MAX_SONGS})", selected = false, icon = Icons.Rounded.Add, onClick = onOpenSongPicker)
        if (config.mediaMode != PosterMediaMode.PHOTO) {
            StudioPill(
                if (isMotionPlaying) "Pause Motion" else "Play Motion",
                selected = isMotionPlaying,
                icon = if (isMotionPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                onClick = onToggleMotion,
            )
        }
    }

    if (config.tracks.size > 1) {
        Text("Poster Audio Track (when cards > 1):", color = StudioTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            val activeAudioId = config.resolveAudioTrack()?.id
            config.tracks.forEach { tr ->
                val isAudio = tr.id == activeAudioId
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isAudio) StudioTextPrimary else StudioSurface)
                        .border(0.6.dp, StudioBorder, RoundedCornerShape(10.dp))
                        .clickable {
                            onUpdateConfig(config.copy(audioTrackId = tr.id, audioStartMs = 0L))
                            onSelectCard(tr.id)
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(tr.title, color = if (isAudio) StudioStageBg else StudioTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (config.tracks.size > 1) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Remove",
                            tint = if (isAudio) StudioStageBg else StudioTextSecondary,
                            modifier = Modifier
                                .size(13.dp)
                                .clickable { onRemoveTrack(tr.id) },
                        )
                    }
                }
            }
        }
    }

    val audioTrack = config.resolveAudioTrack()
    if (config.mediaMode != PosterMediaMode.PHOTO && audioTrack != null) {
        StudioSwitchRow(
            label = "Include Audio (${audioTrack.title})",
            checked = config.includeSongAudio,
            onCheckedChange = { onUpdateConfig(config.copy(includeSongAudio = it)) },
        )
        if (config.includeSongAudio) {
            val durOptions = listOf(10, 15, 30, 60, 90, 120)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                durOptions.forEach { sec ->
                    val label = if (sec >= 60) "${sec / 60}m${if (sec % 60 == 30) ".5" else ""}" else "${sec}s"
                    StudioPill(label, selected = config.clipDurationSec == sec) {
                        onUpdateConfig(config.copy(clipDurationSec = sec))
                    }
                }
            }
            val (winStartMs, winClipMs) = PosterVideoExporter.computeAudioClipWindow(
                trackDurationMs = audioTrack.durationMs,
                requestedStartMs = config.audioStartMs,
                requestedClipSec = config.clipDurationSec,
            )
            val maxStartMs = if (audioTrack.durationMs > winClipMs) (audioTrack.durationMs - winClipMs).toFloat() else 0f
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StudioPill(
                    label = if (isDetectingBestPart) "Detecting..." else "Auto Best Part",
                    selected = !isDetectingBestPart && bestPartResult != null,
                    icon = Icons.Rounded.AutoFixHigh,
                    onClick = onRunBestPart,
                )
                StudioPill(
                    label = if (isPreviewingHook) "Stop" else "Preview Clip",
                    selected = isPreviewingHook,
                    icon = if (isPreviewingHook) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    onClick = { onTogglePreviewAudio(audioTrack, winStartMs, winClipMs) },
                )
            }
            bestPartResult?.let { bp ->
                Text(
                    "Selected: ${formatDurationMs(bp.startMs)} - ${formatDurationMs(bp.startMs + bp.durationMs)} · ${bp.source.badge} (${(bp.confidence * 100).roundToInt()}%)",
                    color = Color(0xFF9BC1A6),
                    fontSize = 10.sp,
                )
            }
            if (maxStartMs > 1_000f) {
                StudioSlider(
                    label = "Clip Start",
                    value = winStartMs.toFloat(),
                    range = 0f..maxStartMs,
                    valueText = "${formatDurationMs(winStartMs)} - ${formatDurationMs(winStartMs + winClipMs)}",
                ) { v ->
                    onUserEditedHook()
                    onLiveUpdate(config.copy(audioStartMs = v.toLong()))
                }
            }
        }
    }
}

@Composable
private fun ExportTabContent(
    config: PosterConfig,
    isExporting: Boolean,
    onUpdateConfig: (PosterConfig) -> Unit,
    onSaveGallery: () -> Unit,
    onSharePoster: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        PosterAspectRatio.entries.forEach { ratio ->
            StudioPill(ratio.label, selected = config.aspectRatio == ratio) {
                onUpdateConfig(config.copy(aspectRatio = ratio))
            }
        }
    }
    StudioSwitchRow(
        label = tr("Show Lirava Watermark", "Tampilkan Watermark Lirava"),
        checked = config.showWatermark,
        onCheckedChange = { onUpdateConfig(config.copy(showWatermark = it)) },
    )
    val expInfo = if (config.mediaMode == PosterMediaMode.PHOTO) {
        val (w, h) = PosterRenderer.photoExportDimensions(config.aspectRatio)
        tr(
            "QHD PNG ($w×$h) · Automatically saves to Pictures/Lirava Posters",
            "QHD PNG ($w×$h) · Otomatis tersimpan ke Pictures/Lirava Posters",
        )
    } else {
        tr(
            "MP4 1080p 30fps GPU · Automatically saves to Movies/Lirava Posters",
            "MP4 1080p 30fps GPU · Otomatis tersimpan ke Movies/Lirava Posters",
        )
    }
    Text(expInfo, color = StudioTextSecondary, fontSize = 11.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(StudioTextPrimary)
                .bouncableClick(enabled = !isExporting) { onSaveGallery() }
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Download, contentDescription = null, tint = StudioStageBg, modifier = Modifier.size(16.dp))
                Text(
                    text = if (config.mediaMode == PosterMediaMode.PHOTO) {
                        tr("Save to Gallery", "Simpan ke Galeri")
                    } else {
                        tr("Export Video to Gallery", "Ekspor Video ke Galeri")
                    },
                    color = StudioStageBg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(StudioSurface)
                .border(0.8.dp, StudioBorder, RoundedCornerShape(12.dp))
                .bouncableClick(enabled = !isExporting) { onSharePoster() }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Rounded.Share, contentDescription = tr("Share", "Bagikan"), tint = StudioTextPrimary, modifier = Modifier.size(15.dp))
                Text(tr("Share", "Bagikan"), color = StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun StudioIconBtn(
    icon: ImageVector,
    desc: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(StudioSurface)
            .border(0.6.dp, StudioBorder, CircleShape)
            .bouncableClick(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = if (enabled) StudioTextPrimary else StudioTextSecondary.copy(alpha = 0.35f),
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun StudioSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        IosSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StudioSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = StudioTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(valueText, color = StudioTextSecondary, fontSize = 11.sp)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = { next ->
                if (abs(next - value) > 0.001f) onValueChange(next)
            },
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = StudioTextPrimary,
                activeTrackColor = StudioTextPrimary,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f),
            ),
            modifier = Modifier.height(26.dp),
        )
    }
}

@Composable
private fun StudioPill(
    label: String,
    selected: Boolean,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) StudioTextPrimary else StudioSurface)
            .border(0.6.dp, if (selected) StudioTextPrimary else StudioBorder, RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) StudioStageBg else StudioTextPrimary,
                modifier = Modifier.size(13.dp),
            )
        }
        Text(
            text = label,
            color = if (selected) StudioStageBg else StudioTextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun darkSafeFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = StudioTextPrimary,
    unfocusedTextColor = StudioTextPrimary,
    focusedLabelColor = StudioTextSecondary,
    unfocusedLabelColor = StudioTextSecondary,
    focusedBorderColor = Color.White.copy(alpha = 0.5f),
    unfocusedBorderColor = StudioBorder,
    cursorColor = StudioTextPrimary,
)
