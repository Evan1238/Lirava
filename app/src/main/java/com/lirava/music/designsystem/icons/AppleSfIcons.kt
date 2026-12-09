package com.lirava.music.designsystem.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Custom vector recreations of Apple Music / iOS SF Symbols so every icon across
 * navigation, player transport, lyrics, share, and detail views matches Apple iPhone 1:1.
 */
object AppleSfIcons {

    val ChevronLeft: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleChevronLeft",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.3f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(14.8f, 4.8f)
                lineTo(7.6f, 12.0f)
                lineTo(14.8f, 19.2f)
            }
        }.build()
    }

    val IosShare: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleIosShare",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // Upward stem & arrowhead
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3.2f)
                lineTo(12f, 14.5f)
                moveTo(8.3f, 6.8f)
                lineTo(12f, 3.1f)
                lineTo(15.7f, 6.8f)
            }
            // Open rounded tray
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(8.5f, 9.8f)
                horizontalLineTo(6.4f)
                curveTo(5.2f, 9.8f, 4.4f, 10.6f, 4.4f, 11.8f)
                verticalLineTo(18.6f)
                curveTo(4.4f, 19.8f, 5.2f, 20.6f, 6.4f, 20.6f)
                horizontalLineTo(17.6f)
                curveTo(18.8f, 20.6f, 19.6f, 19.8f, 19.6f, 18.6f)
                verticalLineTo(11.8f)
                curveTo(19.6f, 10.6f, 18.8f, 9.8f, 17.6f, 9.8f)
                horizontalLineTo(15.5f)
            }
        }.build()
    }

    val LyricsBubble: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleLyricsBubble",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.Black),
                pathFillType = PathFillType.EvenOdd,
            ) {
                // Rounded quote bubble
                moveTo(5.5f, 3.6f)
                horizontalLineTo(18.5f)
                curveTo(20.1f, 3.6f, 21.2f, 4.7f, 21.2f, 6.3f)
                verticalLineTo(15.1f)
                curveTo(21.2f, 16.7f, 20.1f, 17.8f, 18.5f, 17.8f)
                horizontalLineTo(10.8f)
                lineTo(6.8f, 21.2f)
                curveTo(6.3f, 21.6f, 5.7f, 21.2f, 5.8f, 20.6f)
                verticalLineTo(17.8f)
                horizontalLineTo(5.5f)
                curveTo(3.9f, 17.8f, 2.8f, 16.7f, 2.8f, 15.1f)
                verticalLineTo(6.3f)
                curveTo(2.8f, 4.7f, 3.9f, 3.6f, 5.5f, 3.6f)
                close()
                // Cut-out twin quote marks inside bubble
                moveTo(8.1f, 8.6f)
                horizontalLineTo(10.7f)
                verticalLineTo(11.3f)
                curveTo(10.7f, 12.6f, 9.9f, 13.5f, 8.5f, 13.8f)
                verticalLineTo(12.4f)
                curveTo(9.1f, 12.2f, 9.4f, 11.8f, 9.4f, 11.3f)
                horizontalLineTo(8.1f)
                close()
                moveTo(13.3f, 8.6f)
                horizontalLineTo(15.9f)
                verticalLineTo(11.3f)
                curveTo(15.9f, 12.6f, 15.1f, 13.5f, 13.7f, 13.8f)
                verticalLineTo(12.4f)
                curveTo(14.3f, 12.2f, 14.6f, 11.8f, 14.6f, 11.3f)
                horizontalLineTo(13.3f)
                close()
            }
        }.build()
    }

    val AirPlayAudio: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleAirPlayAudio",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // Outer broadcast ring
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(5.6f, 16.4f)
                curveTo(3.6f, 14.4f, 3.2f, 10.7f, 4.9f, 7.8f)
                curveTo(6.6f, 4.9f, 9.8f, 3.6f, 13.1f, 4.0f)
                curveTo(16.7f, 4.5f, 19.6f, 7.6f, 19.8f, 11.3f)
                curveTo(20.0f, 13.4f, 19.3f, 15.2f, 18.4f, 16.4f)
            }
            // Middle ring
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(8.1f, 14.3f)
                curveTo(6.9f, 12.8f, 7.0f, 10.2f, 8.4f, 8.7f)
                curveTo(9.9f, 7.1f, 12.4f, 6.8f, 14.4f, 7.8f)
                curveTo(16.4f, 8.9f, 17.2f, 11.4f, 15.9f, 14.3f)
            }
            // Inner center dot
            path(fill = SolidColor(Color.Black)) {
                moveTo(12.0f, 10.3f)
                curveTo(12.9f, 10.3f, 13.6f, 11.0f, 13.6f, 11.9f)
                curveTo(13.6f, 12.8f, 12.9f, 13.5f, 12.0f, 13.5f)
                curveTo(11.1f, 13.5f, 10.4f, 12.8f, 10.4f, 11.9f)
                curveTo(10.4f, 11.0f, 11.1f, 10.3f, 12.0f, 10.3f)
                close()
            }
            // Upward AirPlay triangle
            path(fill = SolidColor(Color.Black)) {
                moveTo(12.0f, 15.2f)
                lineTo(16.8f, 20.4f)
                horizontalLineTo(7.2f)
                close()
            }
        }.build()
    }

    val QueueList: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleQueueList",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // 3 crisp rounded bullet dots
            path(fill = SolidColor(Color.Black)) {
                moveTo(4.6f, 5.8f); curveTo(5.3f, 5.8f, 5.9f, 6.4f, 5.9f, 7.1f); curveTo(5.9f, 7.8f, 5.3f, 8.4f, 4.6f, 8.4f); curveTo(3.9f, 8.4f, 3.3f, 7.8f, 3.3f, 7.1f); curveTo(3.3f, 6.4f, 3.9f, 5.8f, 4.6f, 5.8f); close()
                moveTo(4.6f, 10.7f); curveTo(5.3f, 10.7f, 5.9f, 11.3f, 5.9f, 12.0f); curveTo(5.9f, 12.7f, 5.3f, 13.3f, 4.6f, 13.3f); curveTo(3.9f, 13.3f, 3.3f, 12.7f, 3.3f, 12.0f); curveTo(3.3f, 11.3f, 3.9f, 10.7f, 4.6f, 10.7f); close()
                moveTo(4.6f, 15.6f); curveTo(5.3f, 15.6f, 5.9f, 16.2f, 5.9f, 16.9f); curveTo(5.9f, 17.6f, 5.3f, 18.2f, 4.6f, 18.2f); curveTo(3.9f, 18.2f, 3.3f, 17.6f, 3.3f, 16.9f); curveTo(3.3f, 16.2f, 3.9f, 15.6f, 4.6f, 15.6f); close()
            }
            // 3 horizontal bars
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.15f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(8.5f, 7.1f); horizontalLineTo(20.2f)
                moveTo(8.5f, 12.0f); horizontalLineTo(20.2f)
                moveTo(8.5f, 16.9f); horizontalLineTo(20.2f)
            }
        }.build()
    }

    val HomeFill: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleHomeFill",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(11.1f, 3.6f)
                curveTo(11.6f, 3.2f, 12.4f, 3.2f, 12.9f, 3.6f)
                lineTo(20.4f, 9.9f)
                curveTo(20.8f, 10.2f, 21.0f, 10.7f, 21.0f, 11.2f)
                verticalLineTo(18.6f)
                curveTo(21.0f, 19.8f, 20.1f, 20.6f, 18.9f, 20.6f)
                horizontalLineTo(5.1f)
                curveTo(3.9f, 20.6f, 3.0f, 19.8f, 3.0f, 18.6f)
                verticalLineTo(11.2f)
                curveTo(3.0f, 10.7f, 3.2f, 10.2f, 3.6f, 9.9f)
                close()
            }
        }.build()
    }

    val NewGridFill: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleNewGridFill",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                // Top-left square
                moveTo(4.0f, 4.0f); horizontalLineTo(10.6f); verticalLineTo(10.6f); horizontalLineTo(4.0f); close()
                // Top-right square
                moveTo(13.4f, 4.0f); horizontalLineTo(20.0f); verticalLineTo(10.6f); horizontalLineTo(13.4f); close()
                // Bottom-left square
                moveTo(4.0f, 13.4f); horizontalLineTo(10.6f); verticalLineTo(20.0f); horizontalLineTo(4.0f); close()
                // Bottom-right square
                moveTo(13.4f, 13.4f); horizontalLineTo(20.0f); verticalLineTo(20.0f); horizontalLineTo(13.4f); close()
            }
        }.build()
    }

    val LibraryStack: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleLibraryStack",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // Top sleeve indicator bar
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(6.8f, 3.8f); horizontalLineTo(17.2f)
            }
            // Middle sleeve indicator bar
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(5.3f, 6.2f); horizontalLineTo(18.7f)
            }
            // Main stacked album box with cutout music note
            path(
                fill = SolidColor(Color.Black),
                pathFillType = PathFillType.EvenOdd,
            ) {
                moveTo(5.2f, 8.2f)
                horizontalLineTo(18.8f)
                curveTo(19.8f, 8.2f, 20.5f, 8.9f, 20.5f, 9.9f)
                verticalLineTo(19.0f)
                curveTo(20.5f, 20.0f, 19.8f, 20.7f, 18.8f, 20.7f)
                horizontalLineTo(5.2f)
                curveTo(4.2f, 20.7f, 3.5f, 20.0f, 3.5f, 19.0f)
                verticalLineTo(9.9f)
                curveTo(3.5f, 8.9f, 4.2f, 8.2f, 5.2f, 8.2f)
                close()
                // Note cutout inside
                moveTo(12.2f, 10.6f)
                lineTo(15.6f, 11.4f)
                verticalLineTo(12.9f)
                lineTo(13.3f, 12.4f)
                verticalLineTo(16.6f)
                curveTo(13.3f, 17.7f, 12.3f, 18.5f, 11.0f, 18.5f)
                curveTo(9.8f, 18.5f, 9.0f, 17.7f, 9.0f, 16.7f)
                curveTo(9.0f, 15.7f, 9.8f, 14.9f, 11.0f, 14.9f)
                curveTo(11.4f, 14.9f, 11.8f, 15.0f, 12.2f, 15.2f)
                close()
            }
        }.build()
    }

    val AutoMixCircles: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleAutoMixCircles",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                // Left circle
                moveTo(9.2f, 6.8f)
                curveTo(12.1f, 6.8f, 14.4f, 9.1f, 14.4f, 12.0f)
                curveTo(14.4f, 14.9f, 12.1f, 17.2f, 9.2f, 17.2f)
                curveTo(6.3f, 17.2f, 4.0f, 14.9f, 4.0f, 12.0f)
                curveTo(4.0f, 9.1f, 6.3f, 6.8f, 9.2f, 6.8f)
                close()
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
            ) {
                // Right overlapping ring/circle
                moveTo(15.0f, 7.4f)
                curveTo(17.5f, 7.4f, 19.6f, 9.5f, 19.6f, 12.0f)
                curveTo(19.6f, 14.5f, 17.5f, 16.6f, 15.0f, 16.6f)
                curveTo(12.5f, 16.6f, 10.4f, 14.5f, 10.4f, 12.0f)
                curveTo(10.4f, 9.5f, 12.5f, 7.4f, 15.0f, 7.4f)
                close()
            }
        }.build()
    }

    val LosslessWave: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleLosslessWave",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3.2f, 12.0f)
                curveTo(5.0f, 6.8f, 7.6f, 6.8f, 9.4f, 12.0f)
                curveTo(11.2f, 17.2f, 13.4f, 17.2f, 15.2f, 12.0f)
                curveTo(17.0f, 6.8f, 19.0f, 6.8f, 20.8f, 12.0f)
                moveTo(3.2f, 14.5f)
                curveTo(5.0f, 9.8f, 7.4f, 9.8f, 9.2f, 14.5f)
                curveTo(11.0f, 18.8f, 13.6f, 18.8f, 15.4f, 14.5f)
                curveTo(17.2f, 9.8f, 19.2f, 9.8f, 20.8f, 14.5f)
            }
        }.build()
    }

    val SingMic: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleSingMic",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // Mic capsule & stem tilted slightly like Apple Music Sing glyph
            path(fill = SolidColor(Color.Black)) {
                moveTo(14.5f, 4.2f)
                curveTo(16.3f, 2.8f, 18.9f, 3.1f, 20.3f, 4.9f)
                curveTo(21.7f, 6.7f, 21.3f, 9.3f, 19.5f, 10.6f)
                lineTo(15.6f, 13.6f)
                lineTo(10.6f, 7.2f)
                close()
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(11.4f, 9.4f)
                lineTo(4.8f, 19.4f)
                moveTo(7.4f, 5.2f)
                verticalLineTo(7.4f)
                moveTo(6.3f, 6.3f)
                horizontalLineTo(8.5f)
                moveTo(17.8f, 14.4f)
                verticalLineTo(16.6f)
                moveTo(16.7f, 15.5f)
                horizontalLineTo(18.9f)
            }
        }.build()
    }

    val PlayFill: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApplePlayFill",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(7.0f, 5.2f)
                curveTo(7.0f, 4.3f, 8.0f, 3.7f, 8.8f, 4.2f)
                lineTo(19.2f, 10.9f)
                curveTo(20.0f, 11.4f, 20.0f, 12.6f, 19.2f, 13.1f)
                lineTo(8.8f, 19.8f)
                curveTo(8.0f, 20.3f, 7.0f, 19.7f, 7.0f, 18.8f)
                close()
            }
        }.build()
    }

    val PauseFill: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApplePauseFill",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                // Left bar
                moveTo(6.8f, 4.5f)
                horizontalLineTo(9.4f)
                curveTo(10.1f, 4.5f, 10.6f, 5.0f, 10.6f, 5.7f)
                verticalLineTo(18.3f)
                curveTo(10.6f, 19.0f, 10.1f, 19.5f, 9.4f, 19.5f)
                horizontalLineTo(6.8f)
                curveTo(6.1f, 19.5f, 5.6f, 19.0f, 5.6f, 18.3f)
                verticalLineTo(5.7f)
                curveTo(5.6f, 5.0f, 6.1f, 4.5f, 6.8f, 4.5f)
                close()
                // Right bar
                moveTo(14.6f, 4.5f)
                horizontalLineTo(17.2f)
                curveTo(17.9f, 4.5f, 18.4f, 5.0f, 18.4f, 5.7f)
                verticalLineTo(18.3f)
                curveTo(18.4f, 19.0f, 17.9f, 19.5f, 17.2f, 19.5f)
                horizontalLineTo(14.6f)
                curveTo(13.9f, 19.5f, 13.4f, 19.0f, 13.4f, 18.3f)
                verticalLineTo(5.7f)
                curveTo(13.4f, 5.0f, 13.9f, 4.5f, 14.6f, 4.5f)
                close()
            }
        }.build()
    }

    val BackwardFill: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleBackwardFill",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                // Left triangle
                moveTo(11.3f, 6.7f)
                curveTo(11.3f, 5.9f, 10.4f, 5.4f, 9.7f, 5.8f)
                lineTo(2.9f, 11.1f)
                curveTo(2.3f, 11.6f, 2.3f, 12.4f, 2.9f, 12.9f)
                lineTo(9.7f, 18.2f)
                curveTo(10.4f, 18.6f, 11.3f, 18.1f, 11.3f, 17.3f)
                close()
                // Right triangle
                moveTo(20.5f, 6.7f)
                curveTo(20.5f, 5.9f, 19.6f, 5.4f, 18.9f, 5.8f)
                lineTo(12.1f, 11.1f)
                curveTo(11.5f, 11.6f, 11.5f, 12.4f, 12.1f, 12.9f)
                lineTo(18.9f, 18.2f)
                curveTo(19.6f, 18.6f, 20.5f, 18.1f, 20.5f, 17.3f)
                close()
            }
        }.build()
    }

    val ForwardFill: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleForwardFill",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                // Left triangle
                moveTo(3.5f, 6.7f)
                curveTo(3.5f, 5.9f, 4.4f, 5.4f, 5.1f, 5.8f)
                lineTo(11.9f, 11.1f)
                curveTo(12.5f, 11.6f, 12.5f, 12.4f, 11.9f, 12.9f)
                lineTo(5.1f, 18.2f)
                curveTo(4.4f, 18.6f, 3.5f, 18.1f, 3.5f, 17.3f)
                close()
                // Right triangle
                moveTo(12.7f, 6.7f)
                curveTo(12.7f, 5.9f, 13.6f, 5.4f, 14.3f, 5.8f)
                lineTo(21.1f, 11.1f)
                curveTo(21.7f, 11.6f, 21.7f, 12.4f, 21.1f, 12.9f)
                lineTo(14.3f, 18.2f)
                curveTo(13.6f, 18.6f, 12.7f, 18.1f, 12.7f, 17.3f)
                close()
            }
        }.build()
    }

    val DownloadArrow: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleDownloadArrow",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12.0f, 4.4f)
                lineTo(12.0f, 18.6f)
                moveTo(6.8f, 13.4f)
                lineTo(12.0f, 18.8f)
                lineTo(17.2f, 13.4f)
            }
        }.build()
    }

    val AppMusicNote: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppleMusicAppNote",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                // Slanted top beam
                moveTo(9.2f, 5.3f)
                lineTo(18.6f, 3.3f)
                curveTo(19.2f, 3.2f, 19.7f, 3.6f, 19.7f, 4.2f)
                verticalLineTo(15.6f)
                curveTo(19.7f, 17.5f, 18.1f, 19.0f, 16.0f, 19.0f)
                curveTo(14.3f, 19.0f, 13.0f, 17.9f, 13.0f, 16.4f)
                curveTo(13.0f, 14.9f, 14.3f, 13.8f, 16.1f, 13.8f)
                curveTo(16.7f, 13.8f, 17.3f, 13.9f, 17.7f, 14.1f)
                verticalLineTo(7.4f)
                lineTo(10.5f, 9.0f)
                verticalLineTo(17.2f)
                curveTo(10.5f, 19.1f, 8.9f, 20.6f, 6.8f, 20.6f)
                curveTo(5.1f, 20.6f, 3.8f, 19.5f, 3.8f, 18.0f)
                curveTo(3.8f, 16.5f, 5.1f, 15.4f, 6.9f, 15.4f)
                curveTo(7.5f, 15.4f, 8.1f, 15.5f, 8.5f, 15.7f)
                verticalLineTo(6.3f)
                curveTo(8.5f, 5.8f, 8.8f, 5.4f, 9.2f, 5.3f)
                close()
            }
        }.build()
    }

    internal val allVectors: List<ImageVector> by lazy {
        listOf(
            ChevronLeft,
            IosShare,
            LyricsBubble,
            AirPlayAudio,
            QueueList,
            HomeFill,
            NewGridFill,
            LibraryStack,
            AutoMixCircles,
            LosslessWave,
            SingMic,
            PlayFill,
            PauseFill,
            BackwardFill,
            ForwardFill,
            DownloadArrow,
            AppMusicNote,
        )
    }
}
