package com.lirava.music.designsystem.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.core.view.WindowCompat
import com.lirava.music.model.AccentStyle
import com.lirava.music.model.AudioSettings
import com.lirava.music.model.LiquidGlassMode
import com.lirava.music.model.ThemeMode
import java.util.Locale

@Immutable
data class LiravaThemeTokens(
    val isDark: Boolean,
    val accentColor: Color,
    val onAccentColor: Color,
    val glassMode: LiquidGlassMode,
    val accentStyle: AccentStyle,
    val cardColor: Color,
    val secondaryText: Color,
    val dividerColor: Color,
)

val LocalLiravaTokens = staticCompositionLocalOf {
    LiravaThemeTokens(
        isDark = true,
        accentColor = Color.White,
        onAccentColor = Color.Black,
        glassMode = LiquidGlassMode.FULL,
        accentStyle = AccentStyle.MONOCHROME_GLASS,
        cardColor = LiravaPalette.DarkCard,
        secondaryText = LiravaPalette.DarkSecondaryText,
        dividerColor = LiravaPalette.DarkOutline,
    )
}

val LocalReduceAnimations = staticCompositionLocalOf { false }

val LocalLiravaDisplayFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.SansSerif }

private fun buildDarkColors(accent: Color, onAccent: Color) = darkColorScheme(
    primary = accent,
    onPrimary = onAccent,
    secondary = LiravaPalette.SilverMist,
    background = LiravaPalette.OledBlack,
    onBackground = Color.White,
    surface = LiravaPalette.DarkSurface,
    onSurface = Color.White,
    surfaceVariant = LiravaPalette.DarkCard,
    onSurfaceVariant = LiravaPalette.DarkSecondaryText,
    outline = LiravaPalette.DarkOutline,
)

private fun buildLightColors(accent: Color, onAccent: Color) = lightColorScheme(
    primary = accent,
    onPrimary = onAccent,
    secondary = LiravaPalette.SlateSteel,
    background = LiravaPalette.LightBackground,
    onBackground = Color.Black,
    surface = LiravaPalette.LightSurface,
    onSurface = Color.Black,
    surfaceVariant = LiravaPalette.LightCard,
    onSurfaceVariant = LiravaPalette.LightSecondaryText,
    outline = LiravaPalette.LightOutline,
)

@Composable
fun LiravaTheme(
    settings: AudioSettings,
    artworkAccent: Color? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (settings.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val rawAccent = when (settings.accentStyle) {
        AccentStyle.MONOCHROME_GLASS -> if (isDark) Color.White else Color.Black
        AccentStyle.APPLE_CRIMSON -> LiravaPalette.AppleCrimson
        AccentStyle.ADAPTIVE_ARTWORK -> artworkAccent ?: if (isDark) Color.White else LiravaPalette.AppleCrimson
    }

    val animatedAccent by animateColorAsState(
        targetValue = rawAccent,
        animationSpec = tween(durationMillis = if (settings.reduceAnimations) 0 else 420),
        label = "liravaAccent",
    )
    val onAccent = if (animatedAccent.luminance() > 0.52f) Color.Black else Color.White

    val tokens = LiravaThemeTokens(
        isDark = isDark,
        accentColor = animatedAccent,
        onAccentColor = onAccent,
        glassMode = settings.liquidGlassMode,
        accentStyle = settings.accentStyle,
        cardColor = if (isDark) LiravaPalette.DarkCard else LiravaPalette.LightCard,
        secondaryText = if (isDark) LiravaPalette.DarkSecondaryText else LiravaPalette.LightSecondaryText,
        dividerColor = if (isDark) LiravaPalette.DarkOutline else LiravaPalette.LightOutline,
    )

    val context = LocalContext.current
    val activeFontFamily = remember(settings.useIosEmoji) {
        LiravaEmojiFonts.composeFontFamily(context, settings.useIosEmoji)
    }
    val displayFontFamily = remember(settings.useIosEmoji) {
        LiravaEmojiFonts.composeDisplayFontFamily(context, settings.useIosEmoji)
    }
    val typography = remember(activeFontFamily, displayFontFamily, settings.useIosEmoji) {
        buildLiravaTypography(
            fontFamily = activeFontFamily,
            disableEmojiCompat = settings.useIosEmoji,
            displayFontFamily = displayFontFamily,
        )
    }

    val isIndonesian = remember(settings.appLanguage, Locale.getDefault()) {
        resolveIsIndonesian(settings.appLanguage)
    }

    SystemBarAppearance(lightIcons = !isDark)

    CompositionLocalProvider(
        LocalLiravaTokens provides tokens,
        LocalReduceAnimations provides settings.reduceAnimations,
        LocalLiravaDisplayFontFamily provides displayFontFamily,
        LocalIsIndonesian provides isIndonesian,
    ) {
        MaterialTheme(
            colorScheme = if (isDark) buildDarkColors(animatedAccent, onAccent)
            else buildLightColors(animatedAccent, onAccent),
            typography = typography,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides if (isDark) Color.White else Color.Black,
            ) {
                content()
            }
        }
    }
}

@Composable
fun SystemBarAppearance(lightIcons: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val window = view.context.findActivity()?.window ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightIcons
            isAppearanceLightNavigationBars = lightIcons
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
