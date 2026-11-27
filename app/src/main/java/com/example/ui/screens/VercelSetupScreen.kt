package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.model.AppLanguage
import com.example.model.BroadcastMode
import com.example.model.SlideshowQualityPreset
import com.example.model.StudioUiState
import com.example.model.ThemeMode
import com.example.model.VercelDeployStatus
import com.example.model.VercelHealthStatus
import com.example.ui.AppStrings
import com.example.vercel.VercelTemplateGenerator
import kotlin.math.roundToInt

private val INTERVAL_PRESETS = listOf(1, 2, 3, 4, 5, 10, 60, 300, 900, 1800, 3600)
private val FAST_PHOTO_FPS_PRESETS = listOf(1, 2, 3, 5, 8, 10)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VercelSetupScreen(
    state: StudioUiState,
    strings: AppStrings,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectMode: (BroadcastMode) -> Unit,
    onSelectFastPhotoFps: (Int) -> Unit,
    onUpdateBaseUrl: (String) -> Unit,
    onUpdateProjectName: (String) -> Unit,
    onUpdateVercelToken: (String) -> Unit,
    onUpdateRoomId: (String) -> Unit,
    onRandomizeRoomId: () -> Unit,
    onUpdateRoomPin: (String) -> Unit,
    onSelectQuality: (SlideshowQualityPreset) -> Unit,
    onSelectInterval: (Int) -> Unit,
    onToggleMirrorFront: (Boolean) -> Unit,
    onCheckVercelApi: () -> Unit,
    onDeployToFreeVercel: () -> Unit,
    onExportZip: (Uri) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val lang = state.settings.language
    val mode = state.settings.broadcastMode
    val templateFiles = remember { VercelTemplateGenerator.getAllFiles() }
    var selectedFileIndex by remember { mutableIntStateOf(0) }
    var showToken by remember { mutableStateOf(false) }
    var customIntervalText by remember { mutableStateOf(state.settings.intervalSeconds.toString()) }

    LaunchedEffect(state.settings.intervalSeconds) {
        customIntervalText = state.settings.intervalSeconds.toString()
    }

    val zipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            onExportZip(uri)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = strings.vercelHeaderTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = strings.vercelHeaderSubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Language & Theme Appearance Card
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = strings.languageLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppLanguage.entries.forEach { entry ->
                                FilterChip(
                                    selected = lang == entry,
                                    onClick = { onSelectLanguage(entry) },
                                    label = { Text(entry.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier.testTag("lang_chip_${entry.code}")
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Contrast,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = strings.themeLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ThemeMode.entries.forEach { entry ->
                                FilterChip(
                                    selected = state.settings.themeMode == entry,
                                    onClick = { onSelectTheme(entry) },
                                    label = { Text(entry.localizedLabel(lang)) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier.testTag("theme_chip_${entry.name}")
                                )
                            }
                        }
                    }
                }
            }

            // Card 1: Mode, Connection & Stream Parameters
            StudioSectionCard(title = strings.sectionConnectionTitle) {
                Text(
                    text = strings.broadcastModeTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BroadcastMode.entries.forEach { m ->
                        val selected = mode == m
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectMode(m) },
                            label = { Text(m.localizedLabel(lang)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("setup_mode_${m.name}")
                        )
                    }
                }
                Text(
                    text = when (mode) {
                        BroadcastMode.FAST_PHOTO -> strings.modeFastPhotoDesc
                        BroadcastMode.SLIDESHOW -> strings.modeSlideshowDesc
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )

                OutlinedTextField(
                    value = state.settings.baseUrl,
                    onValueChange = onUpdateBaseUrl,
                    label = { Text(strings.vercelUrlLabel) },
                    placeholder = { Text("https://vercel-cam.vercel.app") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vercel_url_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = state.settings.roomId,
                        onValueChange = onUpdateRoomId,
                        label = { Text(strings.roomCodeLabel) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("room_id_input")
                    )
                    IconButton(
                        onClick = onRandomizeRoomId,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("randomize_room_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Casino,
                            contentDescription = strings.randomRoomDesc,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                    OutlinedTextField(
                        value = state.settings.roomPin,
                        onValueChange = onUpdateRoomPin,
                        label = { Text(strings.pinOptionalLabel) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(0.8f)
                            .testTag("room_pin_input")
                    )
                }

                when (mode) {
                    BroadcastMode.FAST_PHOTO -> {
                        Text(
                            text = "${strings.fastPhotoFpsTitle}: ${state.settings.fastPhotoFps} fps",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FAST_PHOTO_FPS_PRESETS.forEach { fps ->
                                FilterChip(
                                    selected = state.settings.fastPhotoFps == fps,
                                    onClick = { onSelectFastPhotoFps(fps) },
                                    label = { Text("$fps fps") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                                    ),
                                    modifier = Modifier.testTag("fast_fps_$fps")
                                )
                            }
                        }
                        Text(
                            text = strings.fastPhotoQuotaHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    BroadcastMode.SLIDESHOW -> {
                        Text(
                            text = "${strings.intervalTitle}: ${AppStrings.formatInterval(state.settings.intervalSeconds, lang)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            INTERVAL_PRESETS.forEach { sec ->
                                val selected = state.settings.intervalSeconds == sec
                                val labelText = when (sec) {
                                    60 -> if (lang == AppLanguage.RU) "60с (1м)" else "60s (1m)"
                                    else -> AppStrings.formatInterval(sec, lang)
                                }
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectInterval(sec) },
                                    label = {
                                        Text(
                                            text = labelText,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                                    ),
                                    modifier = Modifier.testTag("interval_chip_$sec")
                                )
                            }
                        }

                        Slider(
                            value = state.settings.intervalSeconds.toFloat().coerceIn(1f, 3600f),
                            onValueChange = { onSelectInterval(it.roundToInt().coerceIn(1, 3600)) },
                            valueRange = 1f..3600f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.secondary,
                                activeTrackColor = MaterialTheme.colorScheme.secondary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("interval_slider")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = customIntervalText,
                                onValueChange = { raw ->
                                    customIntervalText = raw.filter { it.isDigit() }.take(4)
                                },
                                label = { Text(strings.customIntervalLabel) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("custom_interval_input")
                            )
                            Button(
                                onClick = {
                                    val parsed = customIntervalText.toIntOrNull()
                                    if (parsed != null) {
                                        val clamped = parsed.coerceIn(1, 3600)
                                        customIntervalText = clamped.toString()
                                        onSelectInterval(clamped)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                modifier = Modifier
                                    .height(52.dp)
                                    .testTag("apply_interval_button")
                            ) {
                                Text(strings.applyButton)
                            }
                        }
                        Text(
                            text = strings.intervalRangeHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = strings.qualityTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SlideshowQualityPreset.entries.forEach { preset ->
                        val selected = state.settings.qualityPreset == preset
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectQuality(preset) },
                            label = {
                                Text(
                                    "${preset.localizedLabel(lang)} (${preset.approxSizeLabel})",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("quality_chip_${preset.name}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.mirrorFrontLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = state.settings.mirrorFrontCamera,
                        onCheckedChange = onToggleMirrorFront,
                        modifier = Modifier.testTag("mirror_front_switch")
                    )
                }

                OutlinedButton(
                    onClick = onCheckVercelApi,
                    enabled = state.healthStatus !is VercelHealthStatus.Checking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("check_vercel_api_button")
                ) {
                    Icon(Icons.Filled.NetworkCheck, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.checkApiButton)
                }

                HealthStatusBanner(
                    status = state.healthStatus,
                    strings = strings,
                    requestsUsed = state.telemetry.requestsThisSession,
                    framesSent = state.telemetry.framesSent
                )
            }

            // Card 2: 1-Click Deploy to Free Vercel Hobby
            StudioSectionCard(title = strings.sectionDeployTitle) {
                Text(
                    text = strings.deploySubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = state.settings.projectName,
                    onValueChange = onUpdateProjectName,
                    label = { Text(strings.projectNameLabel) },
                    placeholder = { Text("vercel-cam") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vercel_project_name_input")
                )

                OutlinedTextField(
                    value = state.settings.vercelToken,
                    onValueChange = onUpdateVercelToken,
                    label = { Text(strings.tokenLabel) },
                    placeholder = { Text(strings.tokenPlaceholder) },
                    singleLine = true,
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                imageVector = if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = strings.tokenLabel
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vercel_token_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onDeployToFreeVercel,
                        enabled = state.deployStatus !is VercelDeployStatus.Deploying,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("deploy_vercel_button")
                    ) {
                        if (state.deployStatus is VercelDeployStatus.Deploying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondary
                            )
                        } else {
                            Icon(Icons.Filled.CloudUpload, contentDescription = null)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.deployButton)
                    }

                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://vercel.com/account/tokens"))
                            context.startActivity(intent)
                        },
                        modifier = Modifier.testTag("open_vercel_tokens_button")
                    ) {
                        Icon(Icons.Filled.OpenInNew, contentDescription = "vercel.com/account/tokens")
                    }
                }

                DeployStatusBanner(status = state.deployStatus, strings = strings)
            }

            // Card 3: Built-in Vercel Website Code & ZIP Export
            StudioSectionCard(title = strings.sectionTemplateTitle) {
                Text(
                    text = strings.templateSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    templateFiles.forEachIndexed { idx, file ->
                        FilterChip(
                            selected = selectedFileIndex == idx,
                            onClick = { selectedFileIndex = idx },
                            label = { Text(file.path, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("template_tab_$idx")
                        )
                    }
                }

                val activeFile = templateFiles[selectedFileIndex]
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = activeFile.content.take(1800) + if (activeFile.content.length > 1800) "\n..." else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText(activeFile.path, activeFile.content))
                            onShowMessage("${strings.copiedFileToast}: ${activeFile.path}")
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("copy_template_file_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.copyButton)
                    }

                    Button(
                        onClick = { zipLauncher.launch("vercel-cam-site.zip") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_vercel_zip_button")
                    ) {
                        Icon(Icons.Filled.Archive, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.downloadZipButton)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StudioSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

@Composable
private fun HealthStatusBanner(
    status: VercelHealthStatus,
    strings: AppStrings,
    requestsUsed: Int,
    framesSent: Int
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when (status) {
                is VercelHealthStatus.Idle -> {
                    Text(
                        text = strings.apiNotChecked,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                is VercelHealthStatus.Checking -> {
                    Text(
                        text = strings.apiChecking,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                is VercelHealthStatus.Reachable -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${strings.apiOnlinePrefix} • ${status.latencyMs} ms • ${status.mode}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (status.mode.contains("vercel-memory")) {
                        Text(
                            text = strings.redisTip,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                is VercelHealthStatus.Error -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = status.message,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            Text(
                text = "${strings.quotaSummaryPrefix}: $framesSent • $requestsUsed / 1M req/mo (Free Hobby)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DeployStatusBanner(status: VercelDeployStatus, strings: AppStrings) {
    when (status) {
        is VercelDeployStatus.Idle -> Unit
        is VercelDeployStatus.Deploying -> {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = status.stage,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        is VercelDeployStatus.Ready -> {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = strings.deployReadyTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = status.deploymentUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        is VercelDeployStatus.Error -> {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}
