package com.lirava.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lirava.music.BuildConfig
import com.lirava.music.data.update.AppReleaseInfo
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.tr
import java.util.Locale

@Composable
fun LiravaUpdateDialog(
    release: AppReleaseInfo,
    downloadProgress: Float?,
    errorMessage: String?,
    onDownloadAndInstall: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalLiravaTokens.current
    val isDownloading = downloadProgress != null
    val sizeMbText = release.apkSizeBytes?.takeIf { it > 0L }?.let { bytes ->
        String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    }
    val accentColor = LiravaPalette.AppleCrimson

    Dialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !isDownloading, dismissOnClickOutside = !isDownloading),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(if (tokens.isDark) LiravaPalette.DarkCard else MaterialTheme.colorScheme.surface)
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("Update Available", "Pembaruan Tersedia"),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = buildString {
                            append("v${BuildConfig.VERSION_NAME} → ${release.tagName}")
                            if (!sizeMbText.isNullOrBlank()) append(" · $sizeMbText")
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = accentColor,
                    )
                }
            }

            if (release.title.isNotBlank() && release.title != release.tagName) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = release.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (release.releaseNotes.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp, max = 200.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (tokens.isDark) Color.White.copy(alpha = 0.05f) else LiravaPalette.LightCard)
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = release.releaseNotes,
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                        color = tokens.secondaryText,
                    )
                }
            }

            if (isDownloading) {
                val pct = ((downloadProgress ?: 0f) * 100f).toInt().coerceIn(0, 100)
                Spacer(modifier = Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { (downloadProgress ?: 0f).coerceIn(0f, 1f) },
                    color = accentColor,
                    trackColor = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = tr("Downloading update… $pct%", "Mengunduh pembaruan… $pct%"),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.secondaryText,
                )
            }

            if (!errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = LiravaPalette.DestructiveMuted,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onDownloadAndInstall,
                enabled = !isDownloading,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
            ) {
                Text(
                    text = if (release.apkDownloadUrl != null) tr("Update Now", "Perbarui Sekarang") else tr("View Latest Release", "Lihat Rilis Terbaru"),
                    fontWeight = FontWeight.Bold,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenInBrowser,
                    enabled = !isDownloading,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(tr("Open on GitHub", "Buka di GitHub"), maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
                }
                TextButton(
                    onClick = onDismiss,
                    enabled = !isDownloading,
                    modifier = Modifier.weight(0.75f),
                ) {
                    Text(tr("Later", "Nanti"), maxLines = 1, color = tokens.secondaryText)
                }
            }
        }
    }
}
