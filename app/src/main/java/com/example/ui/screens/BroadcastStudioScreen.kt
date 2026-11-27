package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.AppLanguage
import com.example.model.BroadcastMode
import com.example.model.BroadcastStatus
import com.example.model.CameraFacing
import com.example.model.CameraLensInfo
import com.example.model.StudioUiState
import com.example.ui.AppStrings
import com.example.ui.theme.AmberSignal
import com.example.ui.theme.EmeraldLink
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnStudioMuted
import com.example.ui.theme.OnStudioSurface
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SlateOutline
import com.example.ui.theme.StudioGlassOverlay
import com.example.ui.theme.StudioSurface
import java.util.Locale

@Composable
fun BroadcastStudioScreen(
    state: StudioUiState,
    strings: AppStrings,
    onAttachPreview: (TextureView) -> Unit,
    onDetachPreview: (TextureView?) -> Unit,
    onSelectMode: (BroadcastMode) -> Unit,
    onSelectLens: (CameraLensInfo) -> Unit,
    onToggleBroadcast: () -> Unit,
    onSnapNow: () -> Unit,
    onToggleTorch: () -> Unit,
    onBuildViewerUrl: () -> String?,
    onOpenVercelSetup: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val lang = state.settings.language
    val mode = state.settings.broadcastMode
    val intervalLabel = AppStrings.formatInterval(state.settings.intervalSeconds, lang)

    val pulseTransition = rememberInfiniteTransition(label = "live_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
    ) {
        if (state.hasCameraPermission) {
            key("camera2_texture") {
                val textureHolder = androidx.compose.runtime.remember { arrayOfNulls<TextureView>(1) }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            textureHolder[0] = tv
                            onAttachPreview(tv)
                        }
                    },
                    update = { view ->
                        textureHolder[0] = view
                        onAttachPreview(view)
                    }
                )
                DisposableEffect(Unit) {
                    onDispose {
                        onDetachPreview(textureHolder[0])
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Videocam,
                        contentDescription = null,
                        tint = SignalRed,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = strings.waitingCameraAccess,
                        style = MaterialTheme.typography.titleLarge,
                        color = OnStudioSurface
                    )
                }
            }
        }

        // Studio vignette overlays for readable HUD in both Light and Dark modes
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xD9090B0E), Color.Transparent)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xEB090B0E))
                    )
                )
        )

        // Top Studio HUD
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val badgeModeLabel = when (mode) {
                    BroadcastMode.FAST_PHOTO -> "${state.settings.fastPhotoFps}fps"
                    BroadcastMode.SLIDESHOW -> intervalLabel
                }
                StatusHudPill(
                    status = state.status,
                    modeBadge = badgeModeLabel,
                    elapsedSeconds = state.telemetry.elapsedSeconds,
                    pulseAlpha = if (state.status == BroadcastStatus.LIVE || state.status == BroadcastStatus.CAPTURING) pulseAlpha else 1f
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StudioHudIconButton(
                        icon = Icons.Filled.Camera,
                        contentDescription = strings.snapNowDesc,
                        tint = EmeraldLink,
                        testTag = "snap_now_button",
                        onClick = onSnapNow
                    )

                    val canFlash = state.activeLens?.hasFlash == true &&
                        state.activeLens.facing != CameraFacing.FRONT
                    StudioHudIconButton(
                        icon = if (state.isTorchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = strings.torchDesc,
                        tint = if (state.isTorchEnabled) AmberSignal else OnStudioSurface,
                        enabled = canFlash,
                        testTag = "torch_toggle_button",
                        onClick = onToggleTorch
                    )

                    StudioHudIconButton(
                        icon = Icons.Filled.Share,
                        contentDescription = strings.shareLinkDesc,
                        tint = OnStudioSurface,
                        testTag = "share_viewer_link_button",
                        onClick = {
                            val url = onBuildViewerUrl()
                            if (url == null) {
                                onShowMessage(strings.setupUrlFirstToast)
                                onOpenVercelSetup()
                            } else {
                                copyToClipboard(context, "vercel-cam URL", url)
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    putExtra(Intent.EXTRA_TEXT, url)
                                    type = "text/plain"
                                }
                                context.startActivity(Intent.createChooser(sendIntent, strings.appTitle))
                            }
                        }
                    )
                }
            }

            // 1-Tap Broadcast Mode Selector (Slideshow | Fast Photo)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BroadcastMode.entries.forEach { m ->
                    val selected = mode == m
                    Surface(
                        color = if (selected) SignalRed.copy(alpha = 0.22f) else StudioGlassOverlay,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (selected) SignalRed else SlateOutline),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectMode(m) }
                            .testTag("studio_mode_${m.name}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp)
                        ) {
                            Text(
                                text = m.localizedLabel(lang),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) SignalRed else OnStudioSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Telemetry bar
            Surface(
                color = StudioGlassOverlay,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SlateOutline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val active = state.activeLens
                    Text(
                        text = "${active?.shortBadge ?: "--"} • ${state.telemetry.resolutionLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = OnStudioSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val rightLabel = when {
                        mode == BroadcastMode.FAST_PHOTO && (state.status == BroadcastStatus.LIVE || state.status == BroadcastStatus.CAPTURING) -> {
                            "#${state.telemetry.framesSent} (${state.telemetry.lastFrameKb}KB) • ${state.telemetry.currentFps}fps"
                        }
                        mode == BroadcastMode.SLIDESHOW && (state.status == BroadcastStatus.LIVE || state.status == BroadcastStatus.CAPTURING) -> {
                            val nextFmt = formatCountdown(state.telemetry.nextFrameInSec, lang)
                            "#${state.telemetry.framesSent} (${state.telemetry.lastFrameKb}KB) • ${strings.nextLabel}: $nextFmt"
                        }
                        else -> {
                            val sub = when (mode) {
                                BroadcastMode.FAST_PHOTO -> "${state.settings.fastPhotoFps}fps"
                                BroadcastMode.SLIDESHOW -> intervalLabel
                            }
                            "${strings.roomLabel} ${state.settings.roomId} • $sub"
                        }
                    }
                    Text(
                        text = rightLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.status == BroadcastStatus.LIVE || state.status == BroadcastStatus.CAPTURING) {
                            EmeraldLink
                        } else {
                            OnStudioMuted
                        }
                    )
                }
            }

            AnimatedVisibility(visible = state.settings.baseUrl.isBlank()) {
                Surface(
                    color = AmberSignal.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AmberSignal.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenVercelSetup() }
                        .testTag("configure_vercel_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.configureVercelBanner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AmberSignal,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = strings.tabVercel,
                            tint = AmberSignal,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = state.statusMessage != null) {
                Surface(
                    color = StudioGlassOverlay,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SlateOutline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.statusMessage ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OnStudioMuted,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.telemetry.activeViewers > 0) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${strings.viewersLabel}: ${state.telemetry.activeViewers}",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldLink
                            )
                        }
                    }
                }
            }
        }

        // Bottom Camera Switcher Dock & Broadcast Shutter
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (state.availableLenses.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(state.availableLenses, key = { it.cameraId }) { lens ->
                        val isSelected = state.activeLens?.cameraId == lens.cameraId
                        LensChip(
                            lens = lens,
                            isSelected = isSelected,
                            onClick = { onSelectLens(lens) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = StudioGlassOverlay,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, SlateOutline),
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .clickable {
                            val list = state.availableLenses
                            if (list.size > 1) {
                                val currentIdx = list.indexOfFirst {
                                    it.cameraId == state.activeLens?.cameraId
                                }
                                val next = list[(currentIdx + 1) % list.size]
                                onSelectLens(next)
                            }
                        }
                        .testTag("cycle_camera_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Cameraswitch,
                            contentDescription = strings.cycleCameraDesc,
                            tint = OnStudioSurface
                        )
                    }
                }

                val isActiveStream = state.status == BroadcastStatus.LIVE ||
                    state.status == BroadcastStatus.CAPTURING
                val startSuffix = when (mode) {
                    BroadcastMode.FAST_PHOTO -> "${state.settings.fastPhotoFps}fps"
                    BroadcastMode.SLIDESHOW -> intervalLabel
                }
                Button(
                    onClick = onToggleBroadcast,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isActiveStream) StudioSurface else SignalRed,
                        contentColor = Color.White
                    ),
                    border = if (isActiveStream) BorderStroke(1.5.dp, SignalRed) else null,
                    shape = RoundedCornerShape(28.dp),
                    contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
                    modifier = Modifier
                        .height(56.dp)
                        .testTag("broadcast_toggle_button")
                ) {
                    Icon(
                        imageVector = if (isActiveStream) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = if (isActiveStream) SignalRed else Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isActiveStream) strings.stopBroadcast else "${strings.startBroadcastPrefix} $startSuffix",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                Surface(
                    color = StudioGlassOverlay,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, SlateOutline),
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .clickable {
                            val url = onBuildViewerUrl()
                            if (url != null) {
                                copyToClipboard(context, "vercel-cam URL", url)
                                onShowMessage("${strings.copiedUrlToast}: $url")
                            } else {
                                onOpenVercelSetup()
                            }
                        }
                        .testTag("copy_viewer_url_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = strings.copyUrlDesc,
                            tint = EmeraldLink
                        )
                    }
                }
            }
        }
    }
}

private fun formatCountdown(seconds: Int, lang: AppLanguage): String {
    if (seconds < 60) {
        return if (lang == AppLanguage.RU) "${seconds}с" else "${seconds}s"
    }
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

@Composable
private fun StatusHudPill(
    status: BroadcastStatus,
    modeBadge: String,
    elapsedSeconds: Long,
    pulseAlpha: Float
) {
    val dotColor = when (status) {
        BroadcastStatus.LIVE, BroadcastStatus.CAPTURING -> SignalRed
        BroadcastStatus.ERROR -> SignalRed
        BroadcastStatus.STANDBY -> EmeraldLink
    }
    val hours = elapsedSeconds / 3600
    val mins = (elapsedSeconds % 3600) / 60
    val secs = elapsedSeconds % 60
    val timeText = if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
    val label = if (status == BroadcastStatus.LIVE) "LIVE $modeBadge" else status.badgeText

    Surface(
        color = StudioGlassOverlay,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, SlateOutline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .alpha(pulseAlpha)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = OnStudioSurface
            )
            if (status == BroadcastStatus.LIVE || status == BroadcastStatus.CAPTURING || elapsedSeconds > 0L) {
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = SignalRed
                )
            }
        }
    }
}

@Composable
private fun StudioHudIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        color = StudioGlassOverlay,
        shape = CircleShape,
        border = BorderStroke(1.dp, SlateOutline),
        modifier = Modifier.minimumInteractiveComponentSize()
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .size(44.dp)
                .testTag(testTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) tint else tint.copy(alpha = 0.35f)
            )
        }
    }
}

@Composable
private fun LensChip(
    lens: CameraLensInfo,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val bgColor = if (isSelected) SignalRed.copy(alpha = 0.22f) else StudioGlassOverlay
    val borderColor = if (isSelected) SignalRed else SlateOutline

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("lens_chip_${lens.cameraId}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = lens.shortBadge,
                style = MaterialTheme.typography.labelLarge,
                color = if (isSelected) SignalRed else OnStudioSurface
            )
            Text(
                text = "ID ${lens.cameraId} • ${lens.megapixelsEstimate}",
                style = MaterialTheme.typography.labelSmall,
                color = OnStudioMuted
            )
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}
