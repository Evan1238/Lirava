package com.lirava.music.ui.share

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import com.lirava.music.designsystem.components.ArtworkMeshPalette
import com.lirava.music.designsystem.theme.LiravaEmojiFonts
import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Generates and shares song links and Apple Music-style 1080x1350 Lyric Quote Cards.
 */
object LyricCardSharer {

    fun shareTrackText(context: Context, track: Track) {
        val ytUrl = if (track.source == TrackSource.YOUTUBE_MUSIC && track.contentUri.startsWith("ytmusic://")) {
            val vid = track.contentUri.removePrefix("ytmusic://").trim()
            if (vid.isNotBlank()) "\nhttps://music.youtube.com/watch?v=$vid" else ""
        } else {
            ""
        }
        val text = "Listening on Lirava:\n${track.title} - ${track.artist}$ytUrl"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${track.title} - ${track.artist}")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Share Song"))
        }
    }

    suspend fun shareLyricCardAsync(
        context: Context,
        track: Track,
        lines: List<String>,
        palette: ArtworkMeshPalette,
    ) {
        val quoteLines = lines.map { it.trim() }.filter { it.isNotEmpty() }.take(4)
        if (quoteLines.isEmpty()) return
        val shareIntent = withContext(Dispatchers.IO) {
            renderAndBuildShareIntent(context, track, quoteLines, palette)
        } ?: return
        withContext(Dispatchers.Main) {
            runCatching {
                context.startActivity(Intent.createChooser(shareIntent, "Share Lyric Card"))
            }
        }
    }

    fun shareLyricCard(
        context: Context,
        track: Track,
        lines: List<String>,
        palette: ArtworkMeshPalette,
    ) {
        val quoteLines = lines.map { it.trim() }.filter { it.isNotEmpty() }.take(4)
        if (quoteLines.isEmpty()) return
        val shareIntent = renderAndBuildShareIntent(context, track, quoteLines, palette) ?: return
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share Lyric Card"))
        }
    }

    private fun renderAndBuildShareIntent(
        context: Context,
        track: Track,
        quoteLines: List<String>,
        palette: ArtworkMeshPalette,
    ): Intent? = runCatching {
        val width = 1080
        val height = 1350
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Subtle solid/gradient dark backdrop matching artwork palette (zero neon)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                width * 0.4f,
                height.toFloat(),
                intArrayOf(
                    palette.primary.toArgb(),
                    palette.secondary.toArgb(),
                    Color.rgb(14, 14, 18),
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Outer glass quote card container
        val cardRect = RectF(64f, 84f, width - 64f, height - 84f)
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(46, 255, 255, 255)
        }
        val cardBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            color = Color.argb(58, 255, 255, 255)
        }
        canvas.drawRoundRect(cardRect, 48f, 48f, cardFill)
        canvas.drawRoundRect(cardRect, 48f, 48f, cardBorder)

        // Quote mark accent
        val quoteMarkPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 255, 255, 255)
            textSize = 112f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("“", 124f, 232f, quoteMarkPaint)

        val boldTf = LiravaEmojiFonts.canvasTypeface(context, weight = 700)
        val regularTf = LiravaEmojiFonts.canvasTypeface(context, weight = 400)

        // Lyric quote body
        val lyricText = quoteLines.joinToString("\n\n")
        val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.WHITE
            textSize = when {
                lyricText.length > 170 -> 44f
                lyricText.length > 105 -> 52f
                else -> 60f
            }
            typeface = boldTf
        }
        val textWidth = width - 256
        val staticLayout = StaticLayout.Builder
            .obtain(lyricText, 0, lyricText.length, lyricPaint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(10f, 1.08f)
            .build()

        val bodyTop = (height * 0.44f - staticLayout.height * 0.5f).coerceIn(250f, 520f)
        canvas.save()
        canvas.translate(128f, bodyTop)
        staticLayout.draw(canvas)
        canvas.restore()

        // Divider above track metadata
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(52, 255, 255, 255)
            strokeWidth = 2f
        }
        canvas.drawLine(128f, height - 275f, width - 128f, height - 275f, divPaint)

        // Track title & artist footer
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.WHITE
            textSize = 42f
            typeface = boldTf
        }
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(195, 255, 255, 255)
            textSize = 31f
            typeface = regularTf
        }
        val watermarkPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.argb(150, 210, 214, 224)
            textSize = 24f
            letterSpacing = 0.22f
            typeface = boldTf
        }

        val safeTitle = truncateWithEllipsis(track.title, titlePaint, width - 260f)
        val safeArtist = truncateWithEllipsis(track.artist, artistPaint, width - 260f)
        canvas.drawText(safeTitle, 128f, height - 210f, titlePaint)
        canvas.drawText(safeArtist, 128f, height - 160f, artistPaint)
        canvas.drawText("LIRAVA", 128f, height - 114f, watermarkPaint)

        val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
        val outFile = File(dir, "lirava_lyric_card.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            fos.flush()
        }
        saveBitmapToGallerySilently(context, bitmap)
        bitmap.recycle()

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "${track.title} - ${track.artist}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }.getOrNull()

    private fun truncateWithEllipsis(text: String, paint: TextPaint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    private fun saveBitmapToGallerySilently(context: Context, bitmap: Bitmap) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val nowSec = nowMs / 1000L
            val fileName = "Lirava_LyricCard_$nowMs.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.TITLE, "Lirava Lyric Card")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Lirava Posters")
                    put(MediaStore.Images.Media.WIDTH, bitmap.width)
                    put(MediaStore.Images.Media.HEIGHT, bitmap.height)
                    put(MediaStore.Images.Media.DATE_TAKEN, nowMs)
                    put(MediaStore.Images.Media.DATE_ADDED, nowSec)
                    put(MediaStore.Images.Media.DATE_MODIFIED, nowSec)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = resolver.insert(collection, values) ?: return
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        out.flush()
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    values.put(MediaStore.Images.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000L)
                    resolver.update(uri, values, null, null)
                } catch (e: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                }
            } else {
                @Suppress("DEPRECATION")
                val publicDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Lirava Posters",
                )
                if (publicDir.exists() || publicDir.mkdirs()) {
                    val dest = File(publicDir, fileName)
                    FileOutputStream(dest).use { fos ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                        fos.flush()
                    }
                    MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("image/png"), null)
                }
            }
        }
    }
}
