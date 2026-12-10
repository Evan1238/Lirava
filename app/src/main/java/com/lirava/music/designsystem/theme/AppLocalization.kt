package com.lirava.music.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.lirava.music.model.AppLanguage
import java.util.Locale

val LocalIsIndonesian = staticCompositionLocalOf { false }

fun resolveIsIndonesian(
    language: AppLanguage,
    locale: Locale = Locale.getDefault(),
): Boolean = when (language) {
    AppLanguage.ENGLISH -> false
    AppLanguage.INDONESIAN -> true
    AppLanguage.SYSTEM -> {
        val code = locale.language.lowercase(Locale.ROOT)
        code == "in" || code == "id"
    }
}

@Composable
fun tr(en: String, id: String): String = if (LocalIsIndonesian.current) id else en

fun trText(isIndonesian: Boolean, en: String, id: String): String = if (isIndonesian) id else en
