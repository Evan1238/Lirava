package com.lirava.music.designsystem.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily as NativeFontFamily
import android.graphics.fonts.FontStyle
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.text.font.FontFamily as ComposeFontFamily

/**
 * Loads the bundled iOS CBDT/CBLC bitmap color emoji font (`assets/fonts/ios_emoji.ttf`)
 * behind Inter (`assets/fonts/inter_variable.ttf`) so digits/Latin glyphs remain sharp while
 * all Unicode emojis render in iOS style across Compose UI and Canvas bitmap exports.
 */
object LiravaEmojiFonts {

    private val lock = Any()

    @Volatile
    private var cachedTextWithEmojiTypeface: Typeface? = null

    @Volatile
    private var cachedTextPlainTypeface: Typeface? = null

    @Volatile
    private var cachedDisplayWithEmojiTypeface: Typeface? = null

    @Volatile
    private var cachedDisplayPlainTypeface: Typeface? = null

    @Volatile
    private var cachedTextWithEmojiFamily: ComposeFontFamily? = null

    @Volatile
    private var cachedTextPlainFamily: ComposeFontFamily? = null

    @Volatile
    private var cachedDisplayWithEmojiFamily: ComposeFontFamily? = null

    @Volatile
    private var cachedDisplayPlainFamily: ComposeFontFamily? = null

    fun composeFontFamily(context: Context, useIosEmoji: Boolean): ComposeFontFamily {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return ComposeFontFamily.SansSerif
        }
        if (useIosEmoji) {
            cachedTextWithEmojiFamily?.let { return it }
        } else {
            cachedTextPlainFamily?.let { return it }
        }
        synchronized(lock) {
            val existing = if (useIosEmoji) cachedTextWithEmojiFamily else cachedTextPlainFamily
            if (existing != null) return existing
            val tf = getOrBuildTypefaceLocked(context, useIosEmoji = useIosEmoji, opsz = 16)
                ?: return ComposeFontFamily.SansSerif
            val family = ComposeFontFamily(tf)
            if (useIosEmoji) {
                cachedTextWithEmojiFamily = family
            } else {
                cachedTextPlainFamily = family
            }
            return family
        }
    }

    fun composeDisplayFontFamily(context: Context, useIosEmoji: Boolean): ComposeFontFamily {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return ComposeFontFamily.SansSerif
        }
        if (useIosEmoji) {
            cachedDisplayWithEmojiFamily?.let { return it }
        } else {
            cachedDisplayPlainFamily?.let { return it }
        }
        synchronized(lock) {
            val existing = if (useIosEmoji) cachedDisplayWithEmojiFamily else cachedDisplayPlainFamily
            if (existing != null) return existing
            val tf = getOrBuildTypefaceLocked(context, useIosEmoji = useIosEmoji, opsz = 32)
                ?: return composeFontFamily(context, useIosEmoji)
            val family = ComposeFontFamily(tf)
            if (useIosEmoji) {
                cachedDisplayWithEmojiFamily = family
            } else {
                cachedDisplayPlainFamily = family
            }
            return family
        }
    }

    fun canvasTypeface(
        context: Context,
        weight: Int = 700,
        italic: Boolean = false,
        useIosEmoji: Boolean = true,
    ): Typeface {
        val fallbackStyle = when {
            weight >= 600 && italic -> Typeface.BOLD_ITALIC
            weight >= 600 -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Typeface.create(Typeface.SANS_SERIF, fallbackStyle)
        }
        val base = getOrBuildBaseTypeface(context, useIosEmoji = useIosEmoji, opsz = if (weight >= 700) 32 else 16)
            ?: return Typeface.create(Typeface.SANS_SERIF, fallbackStyle)
        return runCatching {
            Typeface.create(base, weight.coerceIn(100, 900), italic)
        }.getOrElse {
            Typeface.create(Typeface.SANS_SERIF, fallbackStyle)
        }
    }

    private fun getOrBuildBaseTypeface(context: Context, useIosEmoji: Boolean, opsz: Int): Typeface? {
        val fast = when {
            opsz >= 28 && useIosEmoji -> cachedDisplayWithEmojiTypeface
            opsz >= 28 -> cachedDisplayPlainTypeface
            useIosEmoji -> cachedTextWithEmojiTypeface
            else -> cachedTextPlainTypeface
        }
        if (fast != null) return fast
        synchronized(lock) {
            return getOrBuildTypefaceLocked(context, useIosEmoji = useIosEmoji, opsz = opsz)
        }
    }

    private fun getOrBuildTypefaceLocked(context: Context, useIosEmoji: Boolean, opsz: Int): Typeface? {
        val cached = when {
            opsz >= 28 && useIosEmoji -> cachedDisplayWithEmojiTypeface
            opsz >= 28 -> cachedDisplayPlainTypeface
            useIosEmoji -> cachedTextWithEmojiTypeface
            else -> cachedTextPlainTypeface
        }
        if (cached != null) return cached
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val built = buildApi29Typeface(context.applicationContext, useIosEmoji = useIosEmoji, opsz = opsz) ?: return null
        when {
            opsz >= 28 && useIosEmoji -> cachedDisplayWithEmojiTypeface = built
            opsz >= 28 -> cachedDisplayPlainTypeface = built
            useIosEmoji -> cachedTextWithEmojiTypeface = built
            else -> cachedTextPlainTypeface = built
        }
        return built
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun buildApi29Typeface(context: Context, useIosEmoji: Boolean, opsz: Int): Typeface? = runCatching {
        val assets = context.assets
        val weights = intArrayOf(
            FontStyle.FONT_WEIGHT_NORMAL,
            FontStyle.FONT_WEIGHT_MEDIUM,
            FontStyle.FONT_WEIGHT_SEMI_BOLD,
            FontStyle.FONT_WEIGHT_BOLD,
            FontStyle.FONT_WEIGHT_EXTRA_BOLD,
            FontStyle.FONT_WEIGHT_BLACK,
        )
        var textBuilder: NativeFontFamily.Builder? = null
        for (w in weights) {
            val f = Font.Builder(assets, "fonts/inter_variable.ttf")
                .setWeight(w)
                .setSlant(FontStyle.FONT_SLANT_UPRIGHT)
                .setFontVariationSettings("'wght' $w, 'opsz' $opsz")
                .build()
            if (textBuilder == null) {
                textBuilder = NativeFontFamily.Builder(f)
            } else {
                textBuilder.addFont(f)
            }
        }
        val textFamily = requireNotNull(textBuilder).build()
        val builder = Typeface.CustomFallbackBuilder(textFamily)
        if (useIosEmoji) {
            val emojiFont = Font.Builder(assets, "fonts/ios_emoji.ttf").build()
            val emojiFamily = NativeFontFamily.Builder(emojiFont).build()
            builder.addCustomFallback(emojiFamily)
        }
        builder.setSystemFallback("sans-serif").build()
    }.getOrNull()
}
