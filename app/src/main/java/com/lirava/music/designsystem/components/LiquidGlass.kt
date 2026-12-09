package com.lirava.music.designsystem.components

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.model.LiquidGlassMode
import kotlin.math.min

/**
 * Holds the recorded screen backdrop layer so floating glass surfaces can sample,
 * blur, and refract live scrolling content behind them without triggering recomposition.
 */
@Stable
class LiravaBackdropState(val layer: GraphicsLayer) {
    var rootPosition: Offset = Offset.Zero
}

val LocalLiravaBackdrop = staticCompositionLocalOf<LiravaBackdropState?> { null }

@Composable
fun rememberLiravaBackdropState(): LiravaBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiravaBackdropState(layer) }
}

/**
 * Captures the subtree inside [LiravaBackdropState.layer] so sibling [LiquidGlassSurface]
 * elements rendered later in the hierarchy can refract it in real time.
 * Must NEVER wrap a [LiquidGlassSurface] that reads the same [state].
 */
fun Modifier.liravaBackdropSource(state: LiravaBackdropState): Modifier =
    this
        .onGloballyPositioned { coords ->
            state.rootPosition = coords.positionInRoot()
        }
        .drawWithContent {
            state.layer.record {
                this@drawWithContent.drawContent()
            }
            drawLayer(state.layer)
        }

private const val LIQUID_LENS_AGSL = """
uniform shader uContent;
uniform float2 uSize;
uniform float uCornerRadius;
uniform float uRefractionWidth;
uniform float uRefractionStrength;
uniform float uVibrancy;
uniform float uRimAlpha;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

half4 main(float2 fragCoord) {
    float2 halfSize = max(uSize * 0.5, float2(1.0));
    float r = clamp(uCornerRadius, 1.0, min(halfSize.x, halfSize.y));
    float2 p = fragCoord - halfSize;
    float dist = sdRoundedBox(p, halfSize, r);

    float inside = max(-dist, 0.0);
    float edgeBand = 1.0 - smoothstep(0.0, max(uRefractionWidth, 1.0), inside);

    float2 eps = float2(1.2, 0.0);
    float2 grad = float2(
        sdRoundedBox(p + eps.xy, halfSize, r) - sdRoundedBox(p - eps.xy, halfSize, r),
        sdRoundedBox(p + eps.yx, halfSize, r) - sdRoundedBox(p - eps.yx, halfSize, r)
    );
    float2 normal = grad / max(length(grad), 0.0001);

    float bend = edgeBand * edgeBand * uRefractionStrength;
    float2 sampleCoord = clamp(fragCoord - normal * bend, float2(0.0), uSize - float2(1.0));

    float disp = bend * 0.16;
    half4 cR = uContent.eval(clamp(sampleCoord + normal * disp, float2(0.0), uSize - float2(1.0)));
    half4 cG = uContent.eval(sampleCoord);
    half4 cB = uContent.eval(clamp(sampleCoord - normal * disp, float2(0.0), uSize - float2(1.0)));
    half3 rgb = half3(cR.r, cG.g, cB.b);

    float luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
    rgb = mix(half3(luma), rgb, uVibrancy);

    float2 uv = fragCoord / max(uSize, float2(1.0));
    float topWeight = mix(1.0, 0.35, uv.y);
    float fresnel = pow(edgeBand, 2.1) * uRimAlpha * topWeight;
    rgb += half3(fresnel);

    return half4(clamp(rgb, 0.0, 1.0), 1.0);
}
"""

private class PositionHolder {
    var pos: Offset = Offset.Zero
}

private class EffectCache {
    var width: Float = -1f
    var height: Float = -1f
    var mode: LiquidGlassMode? = null
    var isDark: Boolean = true
    var cornerRadiusPx: Float = -1f
    var effect: RenderEffect? = null
    val shader: RuntimeShader? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        RuntimeShader(LIQUID_LENS_AGSL)
    } else {
        null
    }
}

/**
 * Applies live refracting Liquid Glass on API 31+ (with AGSL curved lens refraction on API 33+)
 * when a [LocalLiravaBackdrop] is available, and falls back gracefully on older devices or Solid mode.
 */
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(24.dp),
    cornerRadius: Dp = 24.dp,
    tintOverride: Color? = null,
): Modifier = composed {
    val tokens = LocalLiravaTokens.current
    val backdrop = LocalLiravaBackdrop.current
    val density = LocalDensity.current

    val mode = tokens.glassMode
    val isDark = tokens.isDark
    val glassLayer = rememberGraphicsLayer()
    val posHolder = remember { PositionHolder() }
    val effectCache = remember { EffectCache() }

    val canBlurLive = backdrop != null &&
        mode != LiquidGlassMode.OFF &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val blurRadiusPx = with(density) {
        when (mode) {
            LiquidGlassMode.FULL -> 14.dp.toPx()
            LiquidGlassMode.FROST_LITE -> 18.dp.toPx()
            LiquidGlassMode.OFF -> 0f
        }
    }
    val refractionWidthPx = with(density) { 18.dp.toPx() }
    val refractionStrengthPx = with(density) { 11.dp.toPx() }
    val cornerPx = with(density) {
        if (shape == CircleShape) 9999f else cornerRadius.toPx()
    }

    val tintOverlay = when (mode) {
        LiquidGlassMode.FULL -> {
            if (canBlurLive) {
                tintOverride?.copy(alpha = 0.28f)
                    ?: if (isDark) Color(0xFF14141A).copy(alpha = 0.38f)
                    else Color.White.copy(alpha = 0.44f)
            } else {
                tintOverride ?: if (isDark) Color(0xFF1A1A22).copy(alpha = 0.88f)
                else Color(0xFFF6F6FA).copy(alpha = 0.92f)
            }
        }

        LiquidGlassMode.FROST_LITE -> {
            if (canBlurLive) {
                tintOverride?.copy(alpha = 0.42f)
                    ?: if (isDark) Color(0xFF141418).copy(alpha = 0.56f)
                    else Color(0xFFF5F5F8).copy(alpha = 0.64f)
            } else {
                tintOverride ?: if (isDark) Color(0xFF17171C).copy(alpha = 0.93f)
                else Color(0xFFF5F5FA).copy(alpha = 0.95f)
            }
        }

        LiquidGlassMode.OFF -> {
            tintOverride ?: if (isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
        }
    }

    val rimBrush = when (mode) {
        LiquidGlassMode.FULL -> {
            if (isDark) {
                Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.44f),
                        Color.White.copy(alpha = 0.14f),
                        Color.White.copy(alpha = 0.08f),
                    ),
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.95f),
                        Color.Black.copy(alpha = 0.10f),
                    ),
                )
            }
        }

        LiquidGlassMode.FROST_LITE -> {
            val rim = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f)
            Brush.verticalGradient(listOf(rim, rim))
        }

        LiquidGlassMode.OFF -> {
            val rim = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
            Brush.verticalGradient(listOf(rim, rim))
        }
    }

    val borderWidth = if (mode == LiquidGlassMode.FULL) 0.85.dp else 0.5.dp

    this
        .onGloballyPositioned { coords ->
            posHolder.pos = coords.positionInRoot()
        }
        .drawWithContent {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) {
                drawContent()
                return@drawWithContent
            }

            val outline = shape.createOutline(size, layoutDirection, this)
            val clipPathObj = Path().apply { addOutline(outline) }

            if (canBlurLive && backdrop != null) {
                val effectiveCorner = min(cornerPx, min(w, h) * 0.5f)
                if (effectCache.width != w ||
                    effectCache.height != h ||
                    effectCache.mode != mode ||
                    effectCache.isDark != isDark ||
                    effectCache.cornerRadiusPx != effectiveCorner
                ) {
                    effectCache.width = w
                    effectCache.height = h
                    effectCache.mode = mode
                    effectCache.isDark = isDark
                    effectCache.cornerRadiusPx = effectiveCorner
                    effectCache.effect = buildLiquidRenderEffect(
                        width = w,
                        height = h,
                        cornerRadiusPx = effectiveCorner,
                        blurRadiusPx = blurRadiusPx,
                        refractionWidthPx = refractionWidthPx,
                        refractionStrengthPx = refractionStrengthPx,
                        mode = mode,
                        isDark = isDark,
                        shader = effectCache.shader,
                    )
                }

                glassLayer.record {
                    val dx = backdrop.rootPosition.x - posHolder.pos.x
                    val dy = backdrop.rootPosition.y - posHolder.pos.y
                    translate(left = dx, top = dy) {
                        drawLayer(backdrop.layer)
                    }
                }
                glassLayer.renderEffect = effectCache.effect

                clipPath(clipPathObj) {
                    drawLayer(glassLayer)
                    drawRect(color = tintOverlay)
                }
            } else {
                clipPath(clipPathObj) {
                    drawRect(color = tintOverlay)
                }
            }

            // Inner specular sheen near top edge in Full Glass mode
            if (mode == LiquidGlassMode.FULL) {
                clipPath(clipPathObj) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (isDark) 0.14f else 0.34f),
                                Color.Transparent,
                            ),
                            startY = 0f,
                            endY = min(h * 0.48f, 44f),
                        ),
                    )
                }
            }

            drawContent()
        }
        .border(width = borderWidth, brush = rimBrush, shape = shape)
}

@RequiresApi(Build.VERSION_CODES.S)
private fun buildLiquidRenderEffect(
    width: Float,
    height: Float,
    cornerRadiusPx: Float,
    blurRadiusPx: Float,
    refractionWidthPx: Float,
    refractionStrengthPx: Float,
    mode: LiquidGlassMode,
    isDark: Boolean,
    shader: RuntimeShader?,
): RenderEffect {
    val blur = AndroidRenderEffect.createBlurEffect(
        blurRadiusPx.coerceAtLeast(1f),
        blurRadiusPx.coerceAtLeast(1f),
        Shader.TileMode.CLAMP,
    )

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        mode == LiquidGlassMode.FULL &&
        shader != null
    ) {
        shader.setFloatUniform("uSize", width, height)
        shader.setFloatUniform("uCornerRadius", cornerRadiusPx)
        shader.setFloatUniform("uRefractionWidth", refractionWidthPx)
        shader.setFloatUniform("uRefractionStrength", refractionStrengthPx)
        shader.setFloatUniform("uVibrancy", if (isDark) 1.24f else 1.15f)
        shader.setFloatUniform("uRimAlpha", if (isDark) 0.24f else 0.36f)
        val lens = AndroidRenderEffect.createRuntimeShaderEffect(shader, "uContent")
        return AndroidRenderEffect.createChainEffect(lens, blur).asComposeRenderEffect()
    }

    return blur.asComposeRenderEffect()
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    cornerRadius: Dp = 24.dp,
    tintOverride: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.liquidGlass(
            shape = shape,
            cornerRadius = cornerRadius,
            tintOverride = tintOverride,
        ),
        content = content,
    )
}

/**
 * Progressive top edge fade behind status bar / floating top header orbs.
 */
@Composable
fun TopEdgeFadeScrim(
    backgroundColor: Color,
    height: Dp = 64.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        backgroundColor.copy(alpha = 0.88f),
                        backgroundColor.copy(alpha = 0.42f),
                        Color.Transparent,
                    ),
                ),
            ),
    )
}

/**
 * Progressive bottom edge fade beneath floating Mini Player & Tab Bar.
 */
@Composable
fun BottomEdgeFadeScrim(
    backgroundColor: Color,
    height: Dp = 156.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        backgroundColor.copy(alpha = 0.45f),
                        backgroundColor.copy(alpha = 0.90f),
                    ),
                ),
            ),
    )
}

/**
 * Pure visual chrome specification for overlays, menus, pills, and action orbs
 * so every surface in Lirava strictly follows [LiquidGlassMode] (`FULL` / `FROST_LITE` / `OFF`)
 * and dark/light theme uniformly.
 */
internal data class AppleGlassSpec(
    val fillColor: Color,
    val fillAlpha: Float,
    val borderTopColor: Color,
    val borderBottomColor: Color,
    val borderWidthDp: Float,
    val showSpecularSheen: Boolean,
    val sheenAlpha: Float,
)

internal fun resolveAppleGlassSpec(
    mode: LiquidGlassMode,
    isDark: Boolean,
    onDarkBackdrop: Boolean,
): AppleGlassSpec = when (mode) {
    LiquidGlassMode.FULL -> {
        if (onDarkBackdrop) {
            AppleGlassSpec(
                fillColor = Color(0xFF14161D),
                fillAlpha = 0.36f,
                borderTopColor = Color.White.copy(alpha = 0.50f),
                borderBottomColor = Color.White.copy(alpha = 0.12f),
                borderWidthDp = 0.85f,
                showSpecularSheen = true,
                sheenAlpha = 0.18f,
            )
        } else {
            AppleGlassSpec(
                fillColor = if (isDark) Color(0xFF1B1C24) else Color.White,
                fillAlpha = if (isDark) 0.80f else 0.86f,
                borderTopColor = Color.White.copy(alpha = if (isDark) 0.44f else 0.94f),
                borderBottomColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.10f),
                borderWidthDp = 0.85f,
                showSpecularSheen = true,
                sheenAlpha = if (isDark) 0.16f else 0.34f,
            )
        }
    }

    LiquidGlassMode.FROST_LITE -> {
        if (onDarkBackdrop) {
            AppleGlassSpec(
                fillColor = Color(0xFF16171E),
                fillAlpha = 0.54f,
                borderTopColor = Color.White.copy(alpha = 0.20f),
                borderBottomColor = Color.White.copy(alpha = 0.14f),
                borderWidthDp = 0.6f,
                showSpecularSheen = false,
                sheenAlpha = 0f,
            )
        } else {
            val rim = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f)
            AppleGlassSpec(
                fillColor = if (isDark) Color(0xFF1C1C22) else Color(0xFFF6F6FA),
                fillAlpha = 0.90f,
                borderTopColor = rim,
                borderBottomColor = rim,
                borderWidthDp = 0.6f,
                showSpecularSheen = false,
                sheenAlpha = 0f,
            )
        }
    }

    LiquidGlassMode.OFF -> {
        if (onDarkBackdrop) {
            AppleGlassSpec(
                fillColor = Color(0xFF23242B),
                fillAlpha = 0.88f,
                borderTopColor = Color.White.copy(alpha = 0.12f),
                borderBottomColor = Color.White.copy(alpha = 0.12f),
                borderWidthDp = 0.5f,
                showSpecularSheen = false,
                sheenAlpha = 0f,
            )
        } else {
            val rim = if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.07f)
            AppleGlassSpec(
                fillColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7),
                fillAlpha = 1.0f,
                borderTopColor = rim,
                borderBottomColor = rim,
                borderWidthDp = 0.5f,
                showSpecularSheen = false,
                sheenAlpha = 0f,
            )
        }
    }
}

/**
 * Applies theme-synchronized Apple Liquid Glass / Frosted / Solid chrome consistently
 * to floating context cards, player glass orbs, pills, and collection action controls.
 */
fun Modifier.appleOverlayChrome(
    shape: Shape = RoundedCornerShape(22.dp),
    onDarkBackdrop: Boolean = false,
    tintOverride: Color? = null,
): Modifier = composed {
    val tokens = LocalLiravaTokens.current
    val spec = resolveAppleGlassSpec(
        mode = tokens.glassMode,
        isDark = tokens.isDark,
        onDarkBackdrop = onDarkBackdrop,
    )
    val baseFill = tintOverride?.copy(alpha = spec.fillAlpha) ?: spec.fillColor.copy(alpha = spec.fillAlpha)
    val rimBrush = Brush.verticalGradient(listOf(spec.borderTopColor, spec.borderBottomColor))

    this
        .clip(shape)
        .background(baseFill)
        .drawWithContent {
            if (spec.showSpecularSheen && spec.sheenAlpha > 0f && size.height > 0f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = spec.sheenAlpha),
                            Color.Transparent,
                        ),
                        startY = 0f,
                        endY = min(size.height * 0.45f, 40f),
                    ),
                )
            }
            drawContent()
        }
        .border(width = spec.borderWidthDp.dp, brush = rimBrush, shape = shape)
}
