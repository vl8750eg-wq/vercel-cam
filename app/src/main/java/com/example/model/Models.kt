package com.example.model

enum class AppLanguage(val code: String, val label: String) {
    EN("en", "English"),
    RU("ru", "Русский")
}

enum class ThemeMode(val labelEn: String, val labelRu: String) {
    SYSTEM("System", "Системная"),
    LIGHT("Light", "Светлая"),
    DARK("Dark", "Тёмная");

    fun localizedLabel(lang: AppLanguage): String =
        if (lang == AppLanguage.RU) labelRu else labelEn
}

enum class BroadcastMode(val shortLabelEn: String, val shortLabelRu: String) {
    SLIDESHOW("Slideshow", "Слайд-шоу"),
    FAST_PHOTO("Fast Photo", "Быстрые фото");

    fun localizedLabel(lang: AppLanguage): String =
        if (lang == AppLanguage.RU) shortLabelRu else shortLabelEn
}

enum class CameraFacing {
    BACK,
    FRONT,
    EXTERNAL
}

data class CameraLensInfo(
    val cameraId: String,
    val backingCameraId: String,
    val displayNameEn: String,
    val displayNameRu: String,
    val shortBadge: String,
    val facing: CameraFacing,
    val focalLengthMm: Float?,
    val sensorPixelSize: String,
    val megapixelsEstimate: String,
    val isPhysicalSubCamera: Boolean,
    val parentLogicalId: String?,
    val zoomRatio: Float = 1.0f,
    val hardwareLevelLabel: String,
    val hasFlash: Boolean,
    val isStreamable: Boolean
) {
    fun localizedName(lang: AppLanguage): String =
        if (lang == AppLanguage.RU) displayNameRu else displayNameEn
}

enum class SlideshowQualityPreset(
    val labelEn: String,
    val labelRu: String,
    val maxWidth: Int,
    val jpegQuality: Int,
    val approxSizeLabel: String
) {
    HD_1080("1080p • HQ", "1080p • HQ", 1920, 82, "~140 KB"),
    HD_720("720p • Balanced", "720p • Баланс", 1280, 76, "~70 KB"),
    SD_540("540p • Saver", "540p • Эконом", 960, 68, "~35 KB"),
    FAST_480("480p • Fast", "480p • Быстрый", 854, 60, "~20 KB");

    fun localizedLabel(lang: AppLanguage): String =
        if (lang == AppLanguage.RU) labelRu else labelEn
}

data class VercelSettings(
    val language: AppLanguage = AppLanguage.EN,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val broadcastMode: BroadcastMode = BroadcastMode.SLIDESHOW,
    val fastPhotoFps: Int = 5,
    val baseUrl: String = "",
    val projectName: String = "vercel-cam",
    val vercelToken: String = "",
    val roomId: String = "CAM01",
    val roomPin: String = "",
    val qualityPreset: SlideshowQualityPreset = SlideshowQualityPreset.HD_720,
    val intervalSeconds: Int = 5,
    val mirrorFrontCamera: Boolean = true
)

enum class BroadcastStatus(val badgeText: String) {
    STANDBY("STANDBY"),
    CAPTURING("SNAP"),
    LIVE("LIVE"),
    ERROR("ERROR")
}

data class SlideshowTelemetry(
    val framesSent: Int = 0,
    val lastFrameKb: Int = 0,
    val lastUploadMs: Long = 0L,
    val resolutionLabel: String = "--",
    val nextFrameInSec: Int = 5,
    val elapsedSeconds: Long = 0L,
    val activeViewers: Int = 0,
    val lastUploadResult: String = "",
    val requestsThisSession: Int = 0,
    val currentFps: Int = 0
)

sealed interface VercelHealthStatus {
    data object Idle : VercelHealthStatus
    data object Checking : VercelHealthStatus
    data class Reachable(val latencyMs: Long, val mode: String) : VercelHealthStatus
    data class Error(val message: String) : VercelHealthStatus
}

sealed interface VercelDeployStatus {
    data object Idle : VercelDeployStatus
    data class Deploying(val stage: String) : VercelDeployStatus
    data class Ready(val deploymentUrl: String, val inspectorUrl: String) : VercelDeployStatus
    data class Error(val message: String) : VercelDeployStatus
}

data class StudioUiState(
    val hasCameraPermission: Boolean = false,
    val status: BroadcastStatus = BroadcastStatus.STANDBY,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val availableLenses: List<CameraLensInfo> = emptyList(),
    val activeLens: CameraLensInfo? = null,
    val isTorchEnabled: Boolean = false,
    val settings: VercelSettings = VercelSettings(),
    val telemetry: SlideshowTelemetry = SlideshowTelemetry(),
    val healthStatus: VercelHealthStatus = VercelHealthStatus.Idle,
    val deployStatus: VercelDeployStatus = VercelDeployStatus.Idle,
    val snackbarMessage: String? = null
)
