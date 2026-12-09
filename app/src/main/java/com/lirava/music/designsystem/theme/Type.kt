package com.lirava.music.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.EmojiSupportMatch
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformSpanStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp

@Suppress("DEPRECATION")
fun buildLiravaTypography(
    fontFamily: FontFamily = FontFamily.SansSerif,
    disableEmojiCompat: Boolean = false,
    displayFontFamily: FontFamily = fontFamily,
): Typography {
    val platform = if (disableEmojiCompat) {
        PlatformTextStyle(
            spanStyle = PlatformSpanStyle(),
            paragraphStyle = PlatformParagraphStyle(
                includeFontPadding = false,
                emojiSupportMatch = EmojiSupportMatch.None,
            ),
        )
    } else {
        PlatformTextStyle(includeFontPadding = false)
    }
    val tightLineStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.None,
    )
    return Typography(
        displayLarge = TextStyle(
            fontFamily = displayFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 34.sp,
            lineHeight = 39.sp,
            letterSpacing = (-0.85).sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        headlineLarge = TextStyle(
            fontFamily = displayFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 30.sp,
            lineHeight = 35.sp,
            letterSpacing = (-0.7).sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        headlineMedium = TextStyle(
            fontFamily = displayFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            lineHeight = 27.sp,
            letterSpacing = (-0.45).sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        titleLarge = TextStyle(
            fontFamily = displayFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 24.sp,
            letterSpacing = (-0.35).sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        titleMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 20.5.sp,
            letterSpacing = (-0.2).sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        titleSmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.1.sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        bodyLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 21.sp,
            letterSpacing = (-0.1).sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        bodyMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            letterSpacing = 0.15.sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        bodySmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            lineHeight = 15.5.sp,
            letterSpacing = 0.2.sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        labelLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            letterSpacing = 0.1.sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        labelMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            lineHeight = 15.5.sp,
            letterSpacing = 0.25.sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
        labelSmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            letterSpacing = 0.3.sp,
            platformStyle = platform,
            lineHeightStyle = tightLineStyle,
        ),
    )
}

val LiravaTypography = buildLiravaTypography()
