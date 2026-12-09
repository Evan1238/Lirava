package com.lirava.music.data.lyrics

import androidx.compose.runtime.Immutable

@Immutable
data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

@Immutable
data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val isRightAligned: Boolean = false,
    val isInstrumental: Boolean = false,
)

enum class LyricsSyncKind(val label: String) {
    WORD_SYNCED("Word-Synced"),
    LINE_SYNCED("Line-Synced"),
    PLAIN("Plain Text"),
}

@Immutable
data class LyricsDocument(
    val providerName: String,
    val syncKind: LyricsSyncKind,
    val lines: List<LyricLine>,
)
