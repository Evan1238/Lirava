package com.lirava.music.ui.poster

import android.graphics.ColorMatrix
import androidx.compose.runtime.Immutable
import com.lirava.music.model.Track
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class PosterMediaMode(val label: String) {
    PHOTO("Photo"),
    LIVE_PHOTO("Live Photo"),
    VIDEO("Video"),
}

enum class PosterArrangePreset(val label: String) {
    DEPTH_WINGS("Collage"),
    FLOATING_FAN("Fan"),
    ORBIT("Orbit"),
    ONE_LARGE("Single Large"),
    DIAGONAL_FLOW("Row"),
    SIDE_COLUMN("Column"),
}

enum class PosterAspectRatio(
    val label: String,
    val widthPx: Int,
    val heightPx: Int,
) {
    STORY_9_16("9:16", 1080, 1920),
    FEED_4_5("4:5", 1080, 1350),
    SQUARE_1_1("1:1", 1080, 1080),
    PORTRAIT_3_4("3:4", 1080, 1440),
    PHOTO_2_3("2:3", 1080, 1620),
    YOUTUBE_16_9("16:9", 1920, 1080),
}

enum class PosterCardTheme(val label: String) {
    LIQUID_FROST("Liquid Frost"),
    DARK_GLASS("Dark Glass"),
    FROST_LIGHT("Frost Glass"),
    SOLID_GRAPHITE("Graphite"),
}

enum class PosterCardStyle(val label: String) {
    AUVALYS_GLASS("Glass Player"),
    VINYL_GLASS("Vinyl Peek"),
    MINIMAL_TAG("Clean Pill"),
}

enum class PosterPhotoLook(val label: String) {
    AUTO_STUDIO("Auto Studio"),
    ORIGINAL("Original"),
    CINEMA_COOL("Cool"),
    WARM_FILM("Warm"),
    MONO_NOIR("Monochrome"),
    DREAMY_SOFT("Soft"),
}

enum class PosterBackgroundStyle(val label: String) {
    ORIGINAL("Original"),
    BLURRED_COVER("Blurred Cover"),
    GRADIENT("Gradient"),
    PLAIN("Plain"),
}

enum class PosterShadowTone(val label: String) {
    NEUTRAL("Neutral"),
    COVER("Cover Tint"),
    WARM("Warm"),
}

enum class PosterEnhanceLevel(val label: String) {
    OFF("Off"),
    ENHANCE("Enhance"),
    HD("HD 4x"),
}

enum class PosterCutQuality(val label: String, val shortEdgePx: Int) {
    FAST("Fast", 384),
    PRECISE("Precise", 512),
}

enum class PosterGlassPreset(val label: String) {
    CLEAR("Clear Glass"),
    MILK("Frosted Milk"),
    SMOKED("Smoked Glass"),
    DARK("Dark");

    fun toGlassStyle(): PosterGlassStyle = when (this) {
        CLEAR -> PosterGlassStyle(
            preset = CLEAR,
            perspective = 0.50f,
            thickness = 0.58f,
            frost = 0.62f,
            opacity = 0.52f,
            corners = 0.45f,
            reflection = 0.60f,
            depthOfField = 0.14f,
            shadowStrength = 0.58f,
            shadowBlur = 0.56f,
            shadowDistance = 0.45f,
            shadowDirectionDeg = 135f,
            shadowTone = PosterShadowTone.COVER,
        )
        MILK -> PosterGlassStyle(
            preset = MILK,
            perspective = 0.48f,
            thickness = 0.52f,
            frost = 0.85f,
            opacity = 0.84f,
            corners = 0.50f,
            reflection = 0.44f,
            depthOfField = 0.10f,
            shadowStrength = 0.48f,
            shadowBlur = 0.60f,
            shadowDistance = 0.42f,
            shadowDirectionDeg = 135f,
            shadowTone = PosterShadowTone.NEUTRAL,
        )
        SMOKED -> PosterGlassStyle(
            preset = SMOKED,
            perspective = 0.54f,
            thickness = 0.64f,
            frost = 0.58f,
            opacity = 0.68f,
            corners = 0.44f,
            reflection = 0.68f,
            depthOfField = 0.16f,
            shadowStrength = 0.66f,
            shadowBlur = 0.54f,
            shadowDistance = 0.48f,
            shadowDirectionDeg = 135f,
            shadowTone = PosterShadowTone.COVER,
        )
        DARK -> PosterGlassStyle(
            preset = DARK,
            perspective = 0.52f,
            thickness = 0.48f,
            frost = 0.35f,
            opacity = 0.88f,
            corners = 0.42f,
            reflection = 0.48f,
            depthOfField = 0.12f,
            shadowStrength = 0.72f,
            shadowBlur = 0.58f,
            shadowDistance = 0.50f,
            shadowDirectionDeg = 135f,
            shadowTone = PosterShadowTone.NEUTRAL,
        )
    }
}

@Immutable
data class PosterGlassStyle(
    val preset: PosterGlassPreset = PosterGlassPreset.CLEAR,
    val perspective: Float = 0.50f,
    val thickness: Float = 0.58f,
    val frost: Float = 0.62f,
    val opacity: Float = 0.52f,
    val corners: Float = 0.45f,
    val reflection: Float = 0.60f,
    val depthOfField: Float = 0.14f,
    val shadowStrength: Float = 0.58f,
    val shadowBlur: Float = 0.56f,
    val shadowDistance: Float = 0.45f,
    val shadowDirectionDeg: Float = 135f,
    val shadowTone: PosterShadowTone = PosterShadowTone.COVER,
) {
    fun clamped(): PosterGlassStyle = copy(
        perspective = perspective.coerceIn(0f, 1f),
        thickness = thickness.coerceIn(0f, 1f),
        frost = frost.coerceIn(0f, 1f),
        opacity = opacity.coerceIn(0.15f, 1f),
        corners = corners.coerceIn(0f, 1f),
        reflection = reflection.coerceIn(0f, 1f),
        depthOfField = depthOfField.coerceIn(0f, 1f),
        shadowStrength = shadowStrength.coerceIn(0f, 1f),
        shadowBlur = shadowBlur.coerceIn(0f, 1f),
        shadowDistance = shadowDistance.coerceIn(0f, 1f),
        shadowDirectionDeg = ((shadowDirectionDeg % 360f) + 360f) % 360f,
    )
}

enum class PosterColorGrade(val label: String) {
    ORIGINAL("Original"),
    WARM("Warm"),
    COOL("Cool"),
    FILM("Film"),
    VIVID("Vivid");

    fun toColorMatrix(): ColorMatrix = when (this) {
        ORIGINAL -> ColorMatrix()
        WARM -> ColorMatrix(
            floatArrayOf(
                1.07f, 0f, 0f, 0f, 6f,
                0f, 1.02f, 0f, 0f, 2f,
                0f, 0f, 0.91f, 0f, -4f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        COOL -> ColorMatrix(
            floatArrayOf(
                0.93f, 0f, 0f, 0f, -4f,
                0f, 1.01f, 0f, 0f, 2f,
                0f, 0f, 1.10f, 0f, 7f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        FILM -> ColorMatrix().apply {
            setSaturation(0.88f)
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1.08f, 0f, 0f, 0f, -6f,
                        0f, 1.05f, 0f, 0f, -4f,
                        0f, 0f, 0.98f, 0f, 4f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }
        VIVID -> ColorMatrix().apply {
            setSaturation(1.24f)
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1.08f, 0f, 0f, 0f, -8f,
                        0f, 1.08f, 0f, 0f, -8f,
                        0f, 0f, 1.08f, 0f, -8f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }
    }
}

enum class PosterLookPreset(val label: String) {
    CLEAN("Clean"),
    CINEMA("Cinema"),
    OLD_FILM("Vintage Film");

    fun toLook(): PosterLookEffects = when (this) {
        CLEAN -> PosterLookEffects(
            grade = PosterColorGrade.ORIGINAL,
            keyLight = 0.50f,
            rim = 0.45f,
            sparkle = 0.30f,
            streak = 0.15f,
            glow = 0.0f,
            grain = 0.0f,
        )
        CINEMA -> PosterLookEffects(
            grade = PosterColorGrade.COOL,
            keyLight = 0.64f,
            rim = 0.62f,
            sparkle = 0.42f,
            streak = 0.40f,
            glow = 0.34f,
            grain = 0.12f,
        )
        OLD_FILM -> PosterLookEffects(
            grade = PosterColorGrade.FILM,
            keyLight = 0.38f,
            rim = 0.32f,
            sparkle = 0.15f,
            streak = 0.22f,
            glow = 0.24f,
            grain = 0.52f,
        )
    }
}

@Immutable
data class PosterLookEffects(
    val grade: PosterColorGrade = PosterColorGrade.ORIGINAL,
    val keyLight: Float = 0.50f,
    val rim: Float = 0.45f,
    val sparkle: Float = 0.30f,
    val streak: Float = 0.15f,
    val glow: Float = 0.0f,
    val grain: Float = 0.0f,
) {
    fun clamped(): PosterLookEffects = copy(
        keyLight = keyLight.coerceIn(0f, 1f),
        rim = rim.coerceIn(0f, 1f),
        sparkle = sparkle.coerceIn(0f, 1f),
        streak = streak.coerceIn(0f, 1f),
        glow = glow.coerceIn(0f, 1f),
        grain = grain.coerceIn(0f, 1f),
    )
}

@Immutable
data class PosterPhotoTransform(
    val zoom: Float = 1.0f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val rotationDeg: Float = 0f,
    val mirror: Boolean = false,
    val fitToScreen: Boolean = false,
    val cardLight: Float = 0.35f,
) {
    fun clamped(): PosterPhotoTransform = copy(
        zoom = zoom.coerceIn(0.65f, 2.8f),
        panX = panX.coerceIn(-0.6f, 0.6f),
        panY = panY.coerceIn(-0.6f, 0.6f),
        rotationDeg = rotationDeg.coerceIn(-45f, 45f),
        cardLight = cardLight.coerceIn(0f, 1f),
    )
}

enum class PosterTextStyle(val label: String) {
    CLEAN("Clean"),
    BOLD("Bold"),
    SERIF("Serif"),
    HIGHLIGHT("Highlight"),
    OUTLINE("Outline"),
}

@Immutable
data class PosterTextItem(
    val uid: String,
    val text: String,
    val style: PosterTextStyle = PosterTextStyle.BOLD,
    val colorArgb: Int = 0xFFF5F7FA.toInt(),
    val xFrac: Float = 0.5f,
    val yFrac: Float = 0.80f,
    val size: Float = 1.0f,
    val rotationDeg: Float = 0f,
) {
    fun clamped(): PosterTextItem = copy(
        xFrac = xFrac.coerceIn(0.08f, 0.92f),
        yFrac = yFrac.coerceIn(0.08f, 0.92f),
        size = size.coerceIn(0.45f, 2.2f),
        rotationDeg = rotationDeg.coerceIn(-45f, 45f),
    )

    companion object {
        const val MAX_TEXTS = 6
    }
}

enum class PosterStickerKind(val label: String) {
    SPARKLE("Sparkle"),
    BIRD("Bird"),
    USER_PHOTO("Photo"),
}

@Immutable
data class PosterStickerItem(
    val uid: String,
    val kind: PosterStickerKind,
    val uri: String? = null,
    val xFrac: Float = 0.5f,
    val yFrac: Float = 0.30f,
    val size: Float = 1.0f,
    val rotationDeg: Float = 0f,
    val mirror: Boolean = false,
) {
    fun clamped(): PosterStickerItem = copy(
        xFrac = xFrac.coerceIn(0.06f, 0.94f),
        yFrac = yFrac.coerceIn(0.06f, 0.94f),
        size = size.coerceIn(0.35f, 2.4f),
        rotationDeg = rotationDeg.coerceIn(-180f, 180f),
    )

    companion object {
        const val MAX_STICKERS = 30
    }
}

@Immutable
data class PosterPhotoAdjustments(
    val exposure: Float = 0.03f,
    val contrast: Float = 1.08f,
    val saturation: Float = 1.06f,
    val warmth: Float = -0.02f,
    val vignette: Float = 0.28f,
    val blur: Float = 0.0f,
    val dim: Float = 0.12f,
) {
    fun toAndroidColorMatrix(): ColorMatrix {
        val m = ColorMatrix()
        val satM = ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 1.8f)) }
        m.postConcat(satM)

        val c = contrast.coerceIn(0.6f, 1.6f)
        val e = exposure.coerceIn(-0.4f, 0.4f) * 255f
        val translate = 128f * (1f - c) + e
        val w = warmth.coerceIn(-0.4f, 0.4f)
        val rGain = (1f + w * 0.24f).coerceIn(0.75f, 1.25f)
        val bGain = (1f - w * 0.24f).coerceIn(0.75f, 1.25f)

        val contrastWarmMatrix = ColorMatrix(
            floatArrayOf(
                c * rGain, 0f, 0f, 0f, translate,
                0f, c, 0f, 0f, translate,
                0f, 0f, c * bGain, 0f, translate,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        m.postConcat(contrastWarmMatrix)
        return m
    }
}

fun PosterPhotoLook.defaultAdjustments(): PosterPhotoAdjustments = when (this) {
    PosterPhotoLook.AUTO_STUDIO -> PosterPhotoAdjustments(
        exposure = 0.03f,
        contrast = 1.08f,
        saturation = 1.06f,
        warmth = -0.02f,
        vignette = 0.28f,
        blur = 0.0f,
        dim = 0.12f,
    )
    PosterPhotoLook.ORIGINAL -> PosterPhotoAdjustments(
        exposure = 0f,
        contrast = 1.0f,
        saturation = 1.0f,
        warmth = 0f,
        vignette = 0.20f,
        blur = 0f,
        dim = 0.10f,
    )
    PosterPhotoLook.CINEMA_COOL -> PosterPhotoAdjustments(
        exposure = 0.02f,
        contrast = 1.20f,
        saturation = 0.94f,
        warmth = -0.20f,
        vignette = 0.42f,
        blur = 0f,
        dim = 0.18f,
    )
    PosterPhotoLook.WARM_FILM -> PosterPhotoAdjustments(
        exposure = 0.06f,
        contrast = 1.10f,
        saturation = 1.14f,
        warmth = 0.22f,
        vignette = 0.32f,
        blur = 0f,
        dim = 0.14f,
    )
    PosterPhotoLook.MONO_NOIR -> PosterPhotoAdjustments(
        exposure = 0.03f,
        contrast = 1.26f,
        saturation = 0f,
        warmth = 0f,
        vignette = 0.46f,
        blur = 0f,
        dim = 0.16f,
    )
    PosterPhotoLook.DREAMY_SOFT -> PosterPhotoAdjustments(
        exposure = 0.08f,
        contrast = 0.98f,
        saturation = 1.06f,
        warmth = 0.08f,
        vignette = 0.24f,
        blur = 0.42f,
        dim = 0.16f,
    )
}

@Immutable
data class PosterCardSlot(
    val track: Track,
    val xFrac: Float,
    val yFrac: Float,
    val scale: Float = 1.0f,
    val rotationDeg: Float = 0f,
    val behindSubject: Boolean = true,
    val tiltSideDeg: Float = if (xFrac < 0.5f) 10f else -10f,
    val tiltForwardDeg: Float = 3f,
    val lift: Float = 0.50f,
) {
    fun clamped(): PosterCardSlot = copy(
        xFrac = xFrac.coerceIn(0.10f, 0.90f),
        yFrac = yFrac.coerceIn(0.14f, 0.86f),
        scale = scale.coerceIn(0.55f, 1.45f),
        rotationDeg = rotationDeg.coerceIn(-35f, 35f),
        tiltSideDeg = tiltSideDeg.coerceIn(-32f, 32f),
        tiltForwardDeg = tiltForwardDeg.coerceIn(-26f, 26f),
        lift = lift.coerceIn(0f, 1f),
    )

    companion object {
        /**
         * Converts a pointer pan delta received inside a rotated & scaled `graphicsLayer`
         * back into unrotated parent canvas pixel coordinates so dragging follows the finger 1:1.
         */
        fun localPanToCanvasDelta(
            panX: Float,
            panY: Float,
            rotationDeg: Float,
            scale: Float,
            mirrored: Boolean = false,
        ): Pair<Float, Float> {
            val rad = Math.toRadians(rotationDeg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val s = scale.coerceAtLeast(0.25f)
            val mx = if (mirrored) -panX else panX
            val dx = (mx * cosA - panY * sinA) * s
            val dy = (mx * sinA + panY * cosA) * s
            return dx to dy
        }
    }
}

@Immutable
data class PosterConfig(
    val slots: List<PosterCardSlot> = emptyList(),
    val mediaMode: PosterMediaMode = PosterMediaMode.PHOTO,
    val arrangePreset: PosterArrangePreset = PosterArrangePreset.DEPTH_WINGS,
    val aspectRatio: PosterAspectRatio = PosterAspectRatio.STORY_9_16,
    val cardTheme: PosterCardTheme = PosterCardTheme.LIQUID_FROST,
    val cardStyle: PosterCardStyle = PosterCardStyle.AUVALYS_GLASS,
    val backgroundUri: String? = null,
    val backgroundIsVideo: Boolean = false,
    val enableSubjectCutout: Boolean = true,
    val enableCornerGlint: Boolean = true,
    val adaptiveCardTint: Boolean = true,
    val cardOpacity: Float = 0.62f,
    val photoLook: PosterPhotoLook = PosterPhotoLook.AUTO_STUDIO,
    val adjustments: PosterPhotoAdjustments = PosterPhotoLook.AUTO_STUDIO.defaultAdjustments(),
    val motionSpeed: Float = 1.0f,
    val includeSongAudio: Boolean = true,
    val audioTrackId: String? = null,
    val clipDurationSec: Int = 15,
    val audioStartMs: Long = 30_000L,
    val caption: String = "",
    val showWatermark: Boolean = true,
    val backgroundStyle: PosterBackgroundStyle = PosterBackgroundStyle.ORIGINAL,
    val glass: PosterGlassStyle = PosterGlassStyle(),
    val look: PosterLookEffects = PosterLookEffects(),
    val photoTransform: PosterPhotoTransform = PosterPhotoTransform(),
    val texts: List<PosterTextItem> = emptyList(),
    val stickers: List<PosterStickerItem> = emptyList(),
    val enhanceLevel: PosterEnhanceLevel = PosterEnhanceLevel.OFF,
    val cutQuality: PosterCutQuality = PosterCutQuality.PRECISE,
) {
    val tracks: List<Track>
        get() = slots.map { it.track }

    fun resolveAudioTrack(): Track? =
        slots.firstOrNull { it.track.id == audioTrackId }?.track ?: slots.firstOrNull()?.track

    fun combinedColorMatrix(): ColorMatrix {
        val m = adjustments.toAndroidColorMatrix()
        m.postConcat(look.grade.toColorMatrix())
        return m
    }

    fun withGlassPreset(preset: PosterGlassPreset): PosterConfig {
        val gs = preset.toGlassStyle()
        val mappedTheme = when (preset) {
            PosterGlassPreset.CLEAR -> PosterCardTheme.LIQUID_FROST
            PosterGlassPreset.MILK -> PosterCardTheme.FROST_LIGHT
            PosterGlassPreset.SMOKED -> PosterCardTheme.DARK_GLASS
            PosterGlassPreset.DARK -> PosterCardTheme.SOLID_GRAPHITE
        }
        return copy(
            glass = gs,
            cardTheme = mappedTheme,
            cardOpacity = gs.opacity,
        )
    }

    fun withLookPreset(preset: PosterLookPreset): PosterConfig {
        val lk = preset.toLook()
        val adj = when (preset) {
            PosterLookPreset.CLEAN -> adjustments.copy(vignette = 0.24f, dim = 0.10f)
            PosterLookPreset.CINEMA -> adjustments.copy(vignette = 0.38f, dim = 0.16f)
            PosterLookPreset.OLD_FILM -> adjustments.copy(vignette = 0.44f, dim = 0.14f)
        }
        return copy(
            look = lk,
            adjustments = adj,
            enableCornerGlint = lk.sparkle > 0.04f,
        )
    }

    fun withShuffledDesign(seed: Long): PosterConfig {
        val rng = Random(seed)
        val presets = PosterArrangePreset.entries
        val nextArr = presets[(presets.indexOf(arrangePreset) + 1 + rng.nextInt(presets.size - 1)) % presets.size]
        val glassChoices = PosterGlassPreset.entries
        val nextGlass = glassChoices[rng.nextInt(glassChoices.size)]
        val lookChoices = PosterLookPreset.entries
        val nextLook = lookChoices[rng.nextInt(lookChoices.size)]
        return withArrangePreset(nextArr)
            .withGlassPreset(nextGlass)
            .withLookPreset(nextLook)
    }

    fun withAddedTrack(track: Track): PosterConfig {
        if (slots.any { it.track.id == track.id } || slots.size >= MAX_SONGS) return this
        val mergedTracks = (tracks + track).take(MAX_SONGS)
        return copy(slots = buildSlotsForPreset(mergedTracks, arrangePreset))
    }

    fun withRemovedTrack(trackId: String): PosterConfig {
        val remaining = slots.filterNot { it.track.id == trackId }
        val nextAudioId = if (audioTrackId == trackId) remaining.firstOrNull()?.track?.id else audioTrackId
        val nextStart = if (audioTrackId == trackId) 0L else audioStartMs
        return copy(
            slots = remaining,
            audioTrackId = nextAudioId,
            audioStartMs = nextStart,
        )
    }

    fun withUpdatedSlot(trackId: String, transform: (PosterCardSlot) -> PosterCardSlot): PosterConfig =
        copy(
            slots = slots.map { slot ->
                if (slot.track.id == trackId) transform(slot).clamped() else slot
            },
        )

    fun withArrangePreset(preset: PosterArrangePreset): PosterConfig =
        copy(
            arrangePreset = preset,
            slots = buildSlotsForPreset(tracks, preset),
        )

    fun withPhotoLook(look: PosterPhotoLook): PosterConfig =
        copy(photoLook = look, adjustments = look.defaultAdjustments())

    fun withAddedText(item: PosterTextItem): PosterConfig {
        if (texts.size >= PosterTextItem.MAX_TEXTS) return this
        return copy(texts = texts + item.clamped())
    }

    fun withUpdatedText(uid: String, transform: (PosterTextItem) -> PosterTextItem): PosterConfig =
        copy(texts = texts.map { if (it.uid == uid) transform(it).clamped() else it })

    fun withRemovedText(uid: String): PosterConfig =
        copy(texts = texts.filterNot { it.uid == uid })

    fun withAddedSticker(item: PosterStickerItem): PosterConfig {
        if (stickers.size >= PosterStickerItem.MAX_STICKERS) return this
        return copy(stickers = stickers + item.clamped())
    }

    fun withUpdatedSticker(uid: String, transform: (PosterStickerItem) -> PosterStickerItem): PosterConfig =
        copy(stickers = stickers.map { if (it.uid == uid) transform(it).clamped() else it })

    fun withRemovedSticker(uid: String): PosterConfig =
        copy(stickers = stickers.filterNot { it.uid == uid })

    companion object {
        const val MAX_SONGS = 5

        fun createInitial(
            initialTracks: List<Track>,
            preset: PosterArrangePreset = PosterArrangePreset.DEPTH_WINGS,
        ): PosterConfig {
            val capped = initialTracks.take(MAX_SONGS)
            return PosterConfig(
                slots = buildSlotsForPreset(capped, preset),
                arrangePreset = preset,
                audioTrackId = capped.firstOrNull()?.id,
            )
        }

        fun buildSlotsForPreset(tracks: List<Track>, preset: PosterArrangePreset): List<PosterCardSlot> {
            val capped = tracks.take(MAX_SONGS)
            return capped.mapIndexed { idx, track ->
                when (preset) {
                    PosterArrangePreset.DEPTH_WINGS -> when (capped.size) {
                        1 -> PosterCardSlot(
                            track = track,
                            xFrac = 0.25f,
                            yFrac = 0.34f,
                            scale = 1.04f,
                            rotationDeg = -6f,
                            behindSubject = true,
                            tiltSideDeg = 12f,
                            tiltForwardDeg = 3.5f,
                            lift = 0.56f,
                        )
                        2 -> when (idx) {
                            0 -> PosterCardSlot(track, 0.23f, 0.34f, 0.96f, -6f, true, 11f, 3f, 0.52f)
                            else -> PosterCardSlot(track, 0.77f, 0.31f, 0.96f, 6f, true, -11f, 3f, 0.58f)
                        }
                        3 -> when (idx) {
                            0 -> PosterCardSlot(track, 0.21f, 0.31f, 1.00f, -4.5f, true, 12f, 3.5f, 0.55f)
                            1 -> PosterCardSlot(track, 0.78f, 0.28f, 0.98f, 4.5f, true, -12f, 3.5f, 0.50f)
                            else -> PosterCardSlot(track, 0.20f, 0.71f, 0.92f, -5.5f, true, 9f, -2.5f, 0.62f)
                        }
                        else -> {
                            val left = idx % 2 == 0
                            val row = idx / 2
                            PosterCardSlot(
                                track = track,
                                xFrac = if (left) 0.22f else 0.78f,
                                yFrac = (0.27f + row * 0.25f).coerceAtMost(0.79f),
                                scale = 0.84f,
                                rotationDeg = if (left) -6.5f else 6.5f,
                                behindSubject = true,
                                tiltSideDeg = if (left) 10f else -10f,
                                tiltForwardDeg = 2.5f,
                                lift = 0.45f + (idx % 3) * 0.1f,
                            )
                        }
                    }
                    PosterArrangePreset.FLOATING_FAN -> {
                        val center = (capped.size - 1) / 2f
                        val rel = idx - center
                        PosterCardSlot(
                            track = track,
                            xFrac = (0.50f + rel * 0.17f).coerceIn(0.18f, 0.82f),
                            yFrac = 0.36f + abs(rel) * 0.08f,
                            scale = 0.90f,
                            rotationDeg = rel * 7.5f,
                            behindSubject = true,
                            tiltSideDeg = -rel * 6.5f,
                            tiltForwardDeg = 3f,
                            lift = (0.72f - abs(rel) * 0.12f).coerceIn(0.25f, 0.9f),
                        )
                    }
                    PosterArrangePreset.ORBIT -> {
                        val angle = (2.0 * PI * idx / capped.size.coerceAtLeast(1)) - PI / 2.0
                        val rx = if (capped.size == 1) 0f else 0.26f
                        val ry = if (capped.size == 1) 0f else 0.22f
                        val x = (0.50f + cos(angle).toFloat() * rx).coerceIn(0.18f, 0.82f)
                        val y = (0.44f + sin(angle).toFloat() * ry).coerceIn(0.20f, 0.76f)
                        PosterCardSlot(
                            track = track,
                            xFrac = x,
                            yFrac = y,
                            scale = if (capped.size <= 2) 0.96f else 0.84f,
                            rotationDeg = cos(angle).toFloat() * 7.5f,
                            behindSubject = idx % 2 == 0,
                            tiltSideDeg = -cos(angle).toFloat() * 12f,
                            tiltForwardDeg = sin(angle).toFloat() * 4f,
                            lift = 0.48f + (idx % 2) * 0.16f,
                        )
                    }
                    PosterArrangePreset.ONE_LARGE -> when (idx) {
                        0 -> PosterCardSlot(
                            track = track,
                            xFrac = 0.46f,
                            yFrac = 0.42f,
                            scale = 1.18f,
                            rotationDeg = -3.5f,
                            behindSubject = true,
                            tiltSideDeg = 8f,
                            tiltForwardDeg = 4f,
                            lift = 0.72f,
                        )
                        else -> PosterCardSlot(
                            track = track,
                            xFrac = if (idx % 2 == 1) 0.78f else 0.22f,
                            yFrac = (0.24f + ((idx - 1) * 0.22f)).coerceAtMost(0.76f),
                            scale = 0.72f,
                            rotationDeg = if (idx % 2 == 1) 6.5f else -6.5f,
                            behindSubject = true,
                            tiltSideDeg = if (idx % 2 == 1) -12f else 12f,
                            tiltForwardDeg = 2f,
                            lift = 0.42f,
                        )
                    }
                    PosterArrangePreset.DIAGONAL_FLOW -> {
                        val t = if (capped.size <= 1) 0.5f else idx.toFloat() / (capped.size - 1).toFloat()
                        PosterCardSlot(
                            track = track,
                            xFrac = 0.20f + t * 0.60f,
                            yFrac = 0.34f + (idx % 2) * 0.08f,
                            scale = if (capped.size >= 4) 0.78f else 0.88f,
                            rotationDeg = -6f + t * 12f,
                            behindSubject = true,
                            tiltSideDeg = 10f - t * 20f,
                            tiltForwardDeg = 3f,
                            lift = 0.50f,
                        )
                    }
                    PosterArrangePreset.SIDE_COLUMN -> {
                        val spacing = if (capped.size <= 1) 0f else 0.54f / (capped.size - 1).toFloat()
                        PosterCardSlot(
                            track = track,
                            xFrac = 0.23f,
                            yFrac = 0.23f + idx * spacing,
                            scale = if (capped.size >= 4) 0.76f else 0.88f,
                            rotationDeg = -4f + (idx % 2) * 2.5f,
                            behindSubject = true,
                            tiltSideDeg = 12f,
                            tiltForwardDeg = 2.5f,
                            lift = 0.50f,
                        )
                    }
                }.clamped()
            }
        }
    }
}
