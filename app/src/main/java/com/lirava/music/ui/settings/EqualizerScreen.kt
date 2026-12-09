package com.lirava.music.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirava.music.data.settings.DeviceAudioProfile
import com.lirava.music.data.settings.SettingsRepository
import com.lirava.music.designsystem.components.SettingsGroupCard
import com.lirava.music.designsystem.components.SettingsGroupDivider
import com.lirava.music.designsystem.components.SettingsSectionHeader
import com.lirava.music.designsystem.components.SettingsSliderRow
import com.lirava.music.designsystem.components.SettingsToggleRow
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.model.AudioSettings
import com.lirava.music.playback.dac.UsbDacStatus
import com.lirava.music.playback.dsp.EqPreset
import com.lirava.music.playback.dsp.EqualizerPresets
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Apple Music / BitChord-inspired 10-band graphic Equalizer screen with Pure Direct bypass,
 * Per-Device Auto-Profile memory, Bass-preserving Vocal Focus, and Harman/Studio targets.
 */
@Composable
fun EqualizerScreen(
    settings: AudioSettings,
    settingsRepository: SettingsRepository,
    dacStatus: UsbDacStatus = UsbDacStatus(),
    savedProfiles: Map<String, DeviceAudioProfile> = emptyMap(),
    onSaveDeviceProfile: () -> Unit = {},
    onDeleteDeviceProfile: (String) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val bands = remember(settings.eqBandGainsDb) {
        EqualizerPresets.normalizeBands(settings.eqBandGainsDb)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Top Navigation Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(tokens.cardColor),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "Equalizer & Profiles",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = { settingsRepository.resetEq() }) {
                Text(
                    text = "Reset",
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.accentColor,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            // Pure Direct (1000% Bit-Transparent Pass-Through) & EQ Switch
            SettingsGroupCard {
                SettingsToggleRow(
                    title = "Pure Direct Mode (Bit-Transparent)",
                    subtitle = if (settings.pureDirectEnabled) {
                        "Active · Bypasses EQ, Bass, Spatial & Sound Check for raw PCM"
                    } else {
                        "Bypass every DSP stage for 1:1 original master samples"
                    },
                    icon = Icons.Rounded.HighQuality,
                    checked = settings.pureDirectEnabled,
                    onCheckedChange = settingsRepository::setPureDirectEnabled,
                    hapticsEnabled = settings.hapticFeedback,
                )
                SettingsGroupDivider()
                SettingsToggleRow(
                    title = "10-Band Equalizer",
                    subtitle = when {
                        settings.pureDirectEnabled -> "Bypassed while Pure Direct is active"
                        settings.eqEnabled -> "Active preset: ${settings.eqPreset.label} · 64-bit Biquad DSP"
                        else -> "Bypassed (Bit-Transparent)"
                    },
                    icon = Icons.Rounded.Equalizer,
                    checked = settings.eqEnabled && !settings.pureDirectEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && settings.pureDirectEnabled) {
                            settingsRepository.setPureDirectEnabled(false)
                        }
                        settingsRepository.setEqEnabled(enabled)
                    },
                    hapticsEnabled = settings.hapticFeedback,
                )
            }

            // Per-Device Auto-Switch Profile Memory
            SettingsSectionHeader("Active Output & Per-Device Profiles")
            SettingsGroupCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = tokens.accentColor,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = dacStatus.activeOutputName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Native hardware clock: ${dacStatus.hardwareOutputRateHz / 1000} kHz",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(
                        modifier = Modifier
                            .bouncableClick(pressedScale = 0.95f, onClick = onSaveDeviceProfile)
                            .clip(CircleShape)
                            .background(tokens.accentColor)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, tint = tokens.onAccentColor, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Save",
                            style = MaterialTheme.typography.labelMedium,
                            color = tokens.onAccentColor,
                            softWrap = false,
                        )
                    }
                }
                SettingsGroupDivider()
                SettingsToggleRow(
                    title = "Auto-Load Profile on Connect",
                    subtitle = "Automatically applies saved EQ & Pure Direct per headphone/DAC",
                    icon = Icons.Rounded.Headphones,
                    checked = settings.autoDeviceProfileEnabled,
                    onCheckedChange = settingsRepository::setAutoDeviceProfileEnabled,
                    hapticsEnabled = settings.hapticFeedback,
                )
            }

            if (savedProfiles.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    savedProfiles.values.forEach { profile ->
                        val isCurrent = profile.deviceKey == dacStatus.deviceKey
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (isCurrent) tokens.accentColor else tokens.cardColor)
                                .border(0.6.dp, tokens.dividerColor, CircleShape)
                                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "${profile.deviceName} · ${if (profile.pureDirect) "Direct" else profile.eqPreset.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isCurrent) tokens.onAccentColor else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Delete profile",
                                tint = if (isCurrent) tokens.onAccentColor else tokens.secondaryText,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable { onDeleteDeviceProfile(profile.deviceKey) },
                            )
                        }
                    }
                }
            }

            SettingsSectionHeader("Presets")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EqPreset.entries.forEach { preset ->
                    val selected = settings.eqPreset == preset
                    Box(
                        modifier = Modifier
                            .bouncableClick(pressedScale = 0.95f) {
                                settingsRepository.setEqPreset(preset)
                                if (!settings.eqEnabled && preset != EqPreset.FLAT) {
                                    settingsRepository.setEqEnabled(true)
                                }
                            }
                            .clip(CircleShape)
                            .background(if (selected) tokens.accentColor else tokens.cardColor)
                            .border(0.6.dp, tokens.dividerColor, CircleShape)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) tokens.onAccentColor else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            SettingsSectionHeader("Frequency Response (-12 dB to +12 dB)")

            // Curve visualizer + 10 vertical sliders inside cohesive tonal card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(tokens.cardColor)
                    .border(
                        width = 0.6.dp,
                        color = tokens.dividerColor,
                        shape = RoundedCornerShape(22.dp),
                    )
                    .padding(horizontal = 14.dp, vertical = 18.dp),
            ) {
                EqResponseCurve(
                    bands = bands,
                    accent = if (settings.eqEnabled) tokens.accentColor else tokens.secondaryText,
                    gridColor = tokens.dividerColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp),
                )

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(228.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    bands.forEachIndexed { idx, gainDb ->
                        EqVerticalBandColumn(
                            label = EqualizerPresets.BAND_LABELS[idx],
                            gainDb = gainDb,
                            enabled = settings.eqEnabled,
                            accentColor = tokens.accentColor,
                            secondaryColor = tokens.secondaryText,
                            trackBgColor = if (tokens.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f),
                            onGainChange = { newGain ->
                                settingsRepository.setEqBandGain(idx, newGain)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            }

            SettingsSectionHeader("Vocal Focus, Sub-Bass & Soundstage")
            SettingsGroupCard {
                SettingsSliderRow(
                    title = "Vocal & Instrument Focus",
                    valueLabel = when {
                        settings.pureDirectEnabled -> "Bypassed"
                        settings.vocalFocus <= -0.05f -> "Karaoke ${(-settings.vocalFocus * 100f).roundToInt()}%"
                        settings.vocalFocus >= 0.05f -> "Vocal +${(settings.vocalFocus * 100f).roundToInt()}%"
                        else -> "Natural"
                    },
                    value = settings.vocalFocus,
                    valueRange = -1f..1f,
                    onValueChange = { raw ->
                        if (settings.pureDirectEnabled) settingsRepository.setPureDirectEnabled(false)
                        settingsRepository.setVocalFocus((raw * 20f).roundToInt() / 20f)
                    },
                )
                SettingsGroupDivider()
                SettingsSliderRow(
                    title = "Sub-Bass Shelf (80 Hz)",
                    valueLabel = if (settings.pureDirectEnabled) "Bypassed" else if (settings.bassBoostDb <= 0.1f) "Off" else String.format(Locale.US, "+%.1f dB", settings.bassBoostDb),
                    value = settings.bassBoostDb,
                    valueRange = 0f..AudioSettings.MAX_BASS_BOOST_DB,
                    onValueChange = { raw ->
                        if (settings.pureDirectEnabled) settingsRepository.setPureDirectEnabled(false)
                        settingsRepository.setBassBoostDb((raw * 2f).roundToInt() / 2f)
                    },
                )
                SettingsGroupDivider()
                SettingsSliderRow(
                    title = "Spatial Soundstage Width",
                    valueLabel = if (settings.pureDirectEnabled) "Bypassed" else if (settings.spatialWidth <= 0.02f) "Off" else "${(settings.spatialWidth * 100f).roundToInt()}%",
                    value = settings.spatialWidth,
                    valueRange = 0f..1f,
                    onValueChange = { v ->
                        if (settings.pureDirectEnabled) settingsRepository.setPureDirectEnabled(false)
                        settingsRepository.setSpatialWidth(v)
                    },
                )
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

@Composable
private fun EqResponseCurve(
    bands: List<Float>,
    accent: Color,
    gridColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val midY = h * 0.5f
        // Horizontal reference lines (+6 dB, 0 dB, -6 dB)
        listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
            val y = h * frac
            drawLine(
                color = if (frac == 0.5f) gridColor.copy(alpha = 0.85f) else gridColor.copy(alpha = 0.45f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = if (frac == 0.5f) 1.5f else 1f,
            )
        }

        val count = bands.size.coerceAtLeast(2)
        val stepX = w / (count - 1).toFloat()
        val points = bands.mapIndexed { idx, db ->
            val norm = ((db - EqualizerPresets.MIN_GAIN_DB) /
                (EqualizerPresets.MAX_GAIN_DB - EqualizerPresets.MIN_GAIN_DB)).coerceIn(0f, 1f)
            val y = h * (1f - norm)
            Offset(idx * stepX, y)
        }

        val strokePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 0 until points.lastIndex) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val cx = (p0.x + p1.x) * 0.5f
                cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
            }
        }

        val fillPath = Path().apply {
            addPath(strokePath)
            lineTo(points.last().x, midY)
            lineTo(points.first().x, midY)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(accent.copy(alpha = 0.24f), accent.copy(alpha = 0.02f)),
            ),
        )
        drawPath(
            path = strokePath,
            color = accent,
            style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun EqVerticalBandColumn(
    label: String,
    gainDb: Float,
    enabled: Boolean,
    accentColor: Color,
    secondaryColor: Color,
    trackBgColor: Color,
    onGainChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var heightPx by remember { mutableFloatStateOf(1f) }
    val normalized = ((gainDb - EqualizerPresets.MIN_GAIN_DB) /
        (EqualizerPresets.MAX_GAIN_DB - EqualizerPresets.MIN_GAIN_DB)).coerceIn(0f, 1f)
    val activeColor = if (enabled) accentColor else secondaryColor.copy(alpha = 0.6f)

    Column(
        modifier = modifier.padding(horizontal = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = String.format(Locale.US, "%+.0f", gainDb),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                fontFeatureSettings = "tnum",
            ),
            color = if (gainDb != 0f && enabled) activeColor else secondaryColor,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val frac = (1f - (offset.y / heightPx)).coerceIn(0f, 1f)
                        val db = EqualizerPresets.MIN_GAIN_DB +
                            frac * (EqualizerPresets.MAX_GAIN_DB - EqualizerPresets.MIN_GAIN_DB)
                        onGainChange((db * 2f).roundToInt() / 2f)
                    }
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val frac = (1f - (change.position.y / heightPx)).coerceIn(0f, 1f)
                        val db = EqualizerPresets.MIN_GAIN_DB +
                            frac * (EqualizerPresets.MAX_GAIN_DB - EqualizerPresets.MIN_GAIN_DB)
                        onGainChange((db * 2f).roundToInt() / 2f)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .width(20.dp)
                    .fillMaxHeight(),
            ) {
                val trackW = 4.dp.toPx()
                val centerX = size.width * 0.5f
                val midY = size.height * 0.5f
                val thumbY = (size.height * (1f - normalized)).coerceIn(6.dp.toPx(), size.height - 6.dp.toPx())

                // Full background track
                drawRoundRect(
                    color = trackBgColor,
                    topLeft = Offset(centerX - trackW * 0.5f, 0f),
                    size = Size(trackW, size.height),
                    cornerRadius = CornerRadius(trackW * 0.5f, trackW * 0.5f),
                )

                // Active fill between 0 dB center and thumb
                val topY = minOf(midY, thumbY)
                val barH = kotlin.math.abs(thumbY - midY).coerceAtLeast(2f)
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(centerX - trackW * 0.5f, topY),
                    size = Size(trackW, barH),
                    cornerRadius = CornerRadius(trackW * 0.5f, trackW * 0.5f),
                )

                // Solid thumb
                drawCircle(
                    color = if (enabled) Color.White else secondaryColor,
                    radius = 6.5.dp.toPx(),
                    center = Offset(centerX, thumbY),
                )
                drawCircle(
                    color = activeColor,
                    radius = 3.2.dp.toPx(),
                    center = Offset(centerX, thumbY),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = secondaryColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}
