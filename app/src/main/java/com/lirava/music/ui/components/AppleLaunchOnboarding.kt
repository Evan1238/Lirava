package com.lirava.music.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirava.music.designsystem.components.appleOverlayChrome
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.icons.AppleSfIcons
import com.lirava.music.designsystem.theme.LiravaPalette
import com.lirava.music.designsystem.theme.LocalLiravaDisplayFontFamily
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.designsystem.theme.LocalReduceAnimations
import com.lirava.music.designsystem.theme.tr
import com.lirava.music.model.AudioSettings
import com.lirava.music.model.LiquidGlassMode
import com.lirava.music.model.ThemeMode
import kotlinx.coroutines.delay

/**
 * Branded Apple Music iOS launch splash reveal shown briefly on cold startup.
 */
@Composable
fun AppleLaunchSplashOverlay(
    visible: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val reduceAnimations = LocalReduceAnimations.current
    val logoScale = remember { Animatable(if (reduceAnimations) 1f else 0.86f) }

    LaunchedEffect(visible) {
        if (visible && !reduceAnimations) {
            logoScale.animateTo(
                targetValue = 1.0f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
            )
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(260, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f))) +
            scaleOut(targetScale = 1.10f, animationSpec = tween(260)),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isDark) LiravaPalette.OledBlack else LiravaPalette.LightBackground),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .graphicsLayer {
                        val s = logoScale.value
                        scaleX = s
                        scaleY = s
                    }
                    .shadow(18.dp, RoundedCornerShape(22.dp))
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFFFA233B), Color(0xFFFB5C74)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AppleSfIcons.AppMusicNote,
                    contentDescription = "Lirava",
                    tint = Color.White,
                    modifier = Modifier.size(46.dp),
                )
            }
        }
    }
}

/**
 * First-launch iOS 26 "Welcome to Lirava" onboarding sheet allowing immediate
 * Liquid Glass / Solid theme selection before entering the player.
 */
@Composable
fun AppleWelcomeOnboardingScreen(
    settings: AudioSettings,
    onSelectThemePreset: (ThemeMode, LiquidGlassMode) -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalLiravaTokens.current
    val displayFont = LocalLiravaDisplayFontFamily.current
    val reduceAnimations = LocalReduceAnimations.current
    val onBg = if (tokens.isDark) Color.White else Color(0xFF111319)
    val subText = if (tokens.isDark) Color.White.copy(alpha = 0.68f) else Color(0xFF5A5E6B)

    var revealedCount by remember { mutableStateOf(if (reduceAnimations) 4 else 0) }
    LaunchedEffect(Unit) {
        if (!reduceAnimations) {
            delay(80)
            revealedCount = 1
            delay(110)
            revealedCount = 2
            delay(110)
            revealedCount = 3
            delay(100)
            revealedCount = 4
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (tokens.isDark) LiravaPalette.OledBlack else LiravaPalette.LightBackground)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 460.dp)
                .padding(horizontal = 28.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.height(22.dp))

                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .shadow(16.dp, RoundedCornerShape(18.dp))
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(Color(0xFFFA233B), Color(0xFFFB5C74)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = AppleSfIcons.AppMusicNote,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = tr("Welcome to", "Selamat datang di"),
                    fontFamily = displayFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 28.sp,
                    lineHeight = 33.sp,
                    letterSpacing = (-0.6).sp,
                    color = onBg,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "Lirava",
                    fontFamily = displayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 38.sp,
                    lineHeight = 43.sp,
                    letterSpacing = (-1.0).sp,
                    color = LiravaPalette.AppleCrimson,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(28.dp))

                AnimatedVisibility(
                    visible = revealedCount >= 1,
                    enter = fadeIn(tween(260)),
                ) {
                    OnboardingFeatureRow(
                        icon = AppleSfIcons.LosslessWave,
                        title = tr("Lossless & Synced Lyrics", "Lirik Sinkron & Lossless"),
                        subtitle = tr(
                            "Word-by-word animated lyrics with smooth glide and Sing vocal fader.",
                            "Lirik kata demi kata yang halus dengan peredam vokal Sing.",
                        ),
                        primaryColor = onBg,
                        secondaryColor = subText,
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))

                AnimatedVisibility(
                    visible = revealedCount >= 2,
                    enter = fadeIn(tween(260)),
                ) {
                    OnboardingFeatureRow(
                        icon = AppleSfIcons.DownloadArrow,
                        title = tr("One-Tap Offline Playlists", "Unduh Daftar Putar Sekali Ketuk"),
                        subtitle = tr(
                            "Download entire playlists with a single tap and keep tracks offline ready.",
                            "Unduh seluruh daftar putar sekaligus agar siap diputar offline.",
                        ),
                        primaryColor = onBg,
                        secondaryColor = subText,
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))

                AnimatedVisibility(
                    visible = revealedCount >= 3,
                    enter = fadeIn(tween(260)),
                ) {
                    OnboardingFeatureRow(
                        icon = AppleSfIcons.LibraryStack,
                        title = tr("Liquid Glass Navigation", "Navigasi Liquid Glass"),
                        subtitle = tr(
                            "Fluid morphing mini player dock, frosted glass sheets, and clean Apple themes.",
                            "Dok mini player adaptif dengan efek kaca buram dan tema bersih.",
                        ),
                        primaryColor = onBg,
                        secondaryColor = subText,
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))

                AnimatedVisibility(
                    visible = revealedCount >= 4,
                    enter = fadeIn(tween(260)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start,
                    ) {
                        Text(
                            text = tr("APPEARANCE", "TAMPILAN"),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                letterSpacing = 0.8.sp,
                            ),
                            color = subText,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ThemePresetChip(
                                label = "Liquid Dark",
                                selected = settings.themeMode == ThemeMode.DARK &&
                                    settings.liquidGlassMode == LiquidGlassMode.FULL,
                                textColor = onBg,
                                onClick = { onSelectThemePreset(ThemeMode.DARK, LiquidGlassMode.FULL) },
                                modifier = Modifier.weight(1f),
                            )
                            ThemePresetChip(
                                label = "Liquid Light",
                                selected = settings.themeMode == ThemeMode.LIGHT &&
                                    settings.liquidGlassMode == LiquidGlassMode.FULL,
                                textColor = onBg,
                                onClick = { onSelectThemePreset(ThemeMode.LIGHT, LiquidGlassMode.FULL) },
                                modifier = Modifier.weight(1f),
                            )
                            ThemePresetChip(
                                label = "Solid Dark",
                                selected = settings.themeMode == ThemeMode.DARK &&
                                    settings.liquidGlassMode == LiquidGlassMode.OFF,
                                textColor = onBg,
                                onClick = { onSelectThemePreset(ThemeMode.DARK, LiquidGlassMode.OFF) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(LiravaPalette.AppleCrimson)
                    .bouncableClick(pressedScale = 0.97f, onClick = onContinue),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tr("Continue", "Lanjutkan"),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun OnboardingFeatureRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    primaryColor: Color,
    secondaryColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(LiravaPalette.AppleCrimson.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = LiravaPalette.AppleCrimson,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    lineHeight = 20.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = primaryColor,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.5.sp,
                    lineHeight = 18.sp,
                ),
                color = secondaryColor,
            )
        }
    }
}

@Composable
private fun ThemePresetChip(
    label: String,
    selected: Boolean,
    textColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(42.dp)
            .appleOverlayChrome(shape = RoundedCornerShape(12.dp))
            .then(
                if (selected) {
                    Modifier.border(1.4.dp, LiravaPalette.AppleCrimson, RoundedCornerShape(12.dp))
                } else {
                    Modifier
                },
            )
            .bouncableClick(pressedScale = 0.95f, onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) LiravaPalette.AppleCrimson else textColor,
            maxLines = 1,
        )
    }
}
