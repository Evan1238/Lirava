package com.lirava.music.designsystem.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalReduceAnimations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

@Immutable
data class ArtworkMeshPalette(
    val primary: Color = Color(0xFF282834),
    val secondary: Color = Color(0xFF171C26),
    val tertiary: Color = Color(0xFF2B202D),
    val accent: Color = LiravaPalette.SilverMist,
)

private const val MESH_AGSL_SHADER = """
uniform float2 uResolution;
uniform float uTime;
uniform float4 uColor0;
uniform float4 uColor1;
uniform float4 uColor2;
uniform float4 uColor3;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float2 p0 = float2(0.22 + 0.16 * sin(uTime * 0.42), 0.24 + 0.15 * cos(uTime * 0.35));
    float2 p1 = float2(0.78 + 0.14 * cos(uTime * 0.38), 0.30 + 0.17 * sin(uTime * 0.44));
    float2 p2 = float2(0.30 + 0.16 * cos(uTime * 0.31), 0.76 + 0.13 * sin(uTime * 0.49));
    float2 p3 = float2(0.75 + 0.13 * sin(uTime * 0.45), 0.75 + 0.14 * cos(uTime * 0.33));

    float w0 = exp(-3.2 * dot(uv - p0, uv - p0));
    float w1 = exp(-3.0 * dot(uv - p1, uv - p1));
    float w2 = exp(-3.0 * dot(uv - p2, uv - p2));
    float w3 = exp(-3.3 * dot(uv - p3, uv - p3));
    float sum = max(w0 + w1 + w2 + w3, 0.0001);

    float4 mixed = (uColor0 * w0 + uColor1 * w1 + uColor2 * w2 + uColor3 * w3) / sum;
    float vignette = mix(0.94, 0.46, smoothstep(0.18, 1.12, uv.y));
    // Subtle hash dither prevents 8-bit gradient banding on OLED panels
    float grain = (fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453) - 0.5) * 0.012;
    return half4(clamp(mixed.rgb * vignette + grain, 0.0, 1.0), 1.0);
}
"""

fun previewPaletteForUri(artworkUri: String): ArtworkMeshPalette = when {
    artworkUri.contains("obsidian_violet") -> ArtworkMeshPalette(
        primary = Color(0xFF3A2C4E),
        secondary = Color(0xFF1E1E32),
        tertiary = Color(0xFF47283F),
        accent = Color(0xFF8B84A8),
    )
    artworkUri.contains("crimson_amber") -> ArtworkMeshPalette(
        primary = Color(0xFF5A2430),
        secondary = Color(0xFF361D24),
        tertiary = Color(0xFF5A3920),
        accent = Color(0xFFC46D7A),
    )
    artworkUri.contains("oceanic_cyan") -> ArtworkMeshPalette(
        primary = Color(0xFF1D4054),
        secondary = Color(0xFF122638),
        tertiary = Color(0xFF1E3C3E),
        accent = Color(0xFF7395AD),
    )
    artworkUri.contains("emerald_midnight") -> ArtworkMeshPalette(
        primary = Color(0xFF1C4539),
        secondary = Color(0xFF132628),
        tertiary = Color(0xFF203445),
        accent = Color(0xFF6B9989),
    )
    artworkUri.contains("solar_gold") -> ArtworkMeshPalette(
        primary = Color(0xFF543B1C),
        secondary = Color(0xFF322215),
        tertiary = Color(0xFF45212B),
        accent = Color(0xFFC6A97B),
    )
    else -> ArtworkMeshPalette(
        primary = Color(0xFF2A3248),
        secondary = Color(0xFF161A26),
        tertiary = Color(0xFF342A3F),
        accent = Color(0xFF8FA1B8),
    )
}

/**
 * Extracts a harmonious 4-color mesh palette from [artworkUri] using Coil + AndroidX Palette.
 */
@Composable
fun rememberArtworkPalette(artworkUri: String?): ArtworkMeshPalette {
    val context = LocalContext.current
    var extracted by remember { mutableStateOf(ArtworkMeshPalette()) }

    LaunchedEffect(artworkUri) {
        if (artworkUri.isNullOrBlank()) {
            extracted = ArtworkMeshPalette()
            return@LaunchedEffect
        }
        if (artworkUri.startsWith("preview://")) {
            extracted = previewPaletteForUri(artworkUri)
            return@LaunchedEffect
        }
        extracted = extractPaletteFromUri(context, artworkUri) ?: ArtworkMeshPalette()
    }

    return extracted
}

private suspend fun extractPaletteFromUri(context: Context, artworkUri: String): ArtworkMeshPalette? =
    withContext(Dispatchers.IO) {
        runCatching {
            val loader = ImageLoader(context)
            val request = ImageRequest.Builder(context)
                .data(Uri.parse(artworkUri))
                .size(128)
                .allowHardware(false)
                .build()
            val result = loader.execute(request) as? SuccessResult ?: return@withContext null
            val bitmap: Bitmap = result.image.toBitmap()
            val palette = Palette.from(bitmap).maximumColorCount(16).generate()

            val base0 = palette.getVibrantColor(palette.getDominantColor(0xFF282838.toInt()))
            val base1 = palette.getDarkVibrantColor(palette.getMutedColor(0xFF192434.toInt()))
            val base2 = palette.getDarkMutedColor(palette.getLightMutedColor(0xFF2E1E36.toInt()))
            val rawAccent = palette.getLightVibrantColor(base0)
            val accentHsl = FloatArray(3)
            ColorUtils.colorToHSL(rawAccent, accentHsl)
            accentHsl[1] = accentHsl[1].coerceAtMost(0.55f)
            accentHsl[2] = accentHsl[2].coerceIn(0.45f, 0.78f)

            ArtworkMeshPalette(
                primary = darkenForBackdrop(base0, 0.66f),
                secondary = darkenForBackdrop(base1, 0.58f),
                tertiary = darkenForBackdrop(base2, 0.54f),
                accent = Color(ColorUtils.HSLToColor(accentHsl)),
            )
        }.getOrNull()
    }

private fun darkenForBackdrop(argb: Int, factor: Float): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(argb, hsl)
    hsl[1] = hsl[1].coerceIn(0.14f, 0.56f)
    hsl[2] = (hsl[2] * factor).coerceIn(0.12f, 0.44f)
    return Color(ColorUtils.HSLToColor(hsl))
}

/**
 * Zero-recomposition 120fps animated mesh gradient backdrop: animation values are
 * read strictly inside [Canvas] draw phase.
 */
@Composable
fun MeshGradientBackdrop(
    palette: ArtworkMeshPalette,
    modifier: Modifier = Modifier,
) {
    val reduceAnimations = LocalReduceAnimations.current
    val animMs = if (reduceAnimations) 0 else 750

    val c0State = animateColorAsState(palette.primary, tween(animMs), label = "mesh0")
    val c1State = animateColorAsState(palette.secondary, tween(animMs), label = "mesh1")
    val c2State = animateColorAsState(palette.tertiary, tween(animMs), label = "mesh2")
    val c3State = animateColorAsState(palette.accent.copy(alpha = 0.52f), tween(animMs), label = "mesh3")

    val phaseState: State<Float> = if (reduceAnimations) {
        remember { mutableStateOf(0f) }
    } else {
        val transition = rememberInfiniteTransition(label = "meshDrift")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (Math.PI * 2.0).toFloat() * 4f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 36_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "meshPhase",
        )
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(MESH_AGSL_SHADER) }
        Canvas(modifier = modifier.fillMaxSize()) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            shader.setFloatUniform("uResolution", size.width, size.height)
            shader.setFloatUniform("uTime", phaseState.value)
            fun setCol(name: String, color: Color) {
                val argb = color.toArgb()
                shader.setFloatUniform(
                    name,
                    ((argb shr 16) and 0xFF) / 255f,
                    ((argb shr 8) and 0xFF) / 255f,
                    (argb and 0xFF) / 255f,
                    ((argb shr 24) and 0xFF) / 255f,
                )
            }
            setCol("uColor0", c0State.value)
            setCol("uColor1", c1State.value)
            setCol("uColor2", c2State.value)
            setCol("uColor3", c3State.value)
            drawRect(brush = ShaderBrush(shader))
        }
    } else {
        Box(modifier = modifier.fillMaxSize().background(Color(0xFF07070A))) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas
                val phase = phaseState.value
                val p0 = Offset(w * (0.25f + 0.14f * sin(phase * 0.4f)), h * (0.25f + 0.12f * cos(phase * 0.3f)))
                val p1 = Offset(w * (0.76f + 0.12f * cos(phase * 0.35f)), h * (0.34f + 0.14f * sin(phase * 0.42f)))
                val p2 = Offset(w * (0.35f + 0.14f * cos(phase * 0.28f)), h * (0.78f + 0.10f * sin(phase * 0.45f)))

                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(c0State.value.copy(alpha = 0.92f), Color.Transparent),
                        center = p0,
                        radius = w * 0.95f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(c1State.value.copy(alpha = 0.85f), Color.Transparent),
                        center = p1,
                        radius = w * 0.95f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(c2State.value.copy(alpha = 0.88f), Color.Transparent),
                        center = p2,
                        radius = w * 0.95f,
                    ),
                )
            }
        }
    }
}
