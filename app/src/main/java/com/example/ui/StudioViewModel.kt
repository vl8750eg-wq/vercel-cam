package com.example.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import android.view.TextureView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.NoteCastApplication
import com.example.data.SettingsRepository
import com.example.model.AppLanguage
import com.example.model.BroadcastMode
import com.example.model.BroadcastStatus
import com.example.model.CameraLensInfo
import com.example.model.SlideshowQualityPreset
import com.example.model.SlideshowTelemetry
import com.example.model.StudioUiState
import com.example.model.ThemeMode
import com.example.model.VercelDeployStatus
import com.example.model.VercelHealthStatus
import com.example.service.BroadcastForegroundService
import com.example.vercel.VercelTemplateGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import kotlin.math.max

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as NoteCastApplication
    private val settingsRepo = app.settingsRepository
    private val cameraInventory = app.cameraInventory
    private val vercelClient = app.vercelApiClient
    private val cameraEngine = app.cameraEngine

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var slideshowJob: Job? = null
    private var timerJob: Job? = null
    private var frameCounter: Int = 0

    init {
        viewModelScope.launch {
            combine(
                settingsRepo.settingsFlow,
                cameraEngine.activeLens,
                cameraEngine.cameraError
            ) { settings, activeLens, camErr ->
                Triple(settings, activeLens, camErr)
            }.collect { (settings, activeLens, camErr) ->
                _uiState.update { cur ->
                    cur.copy(
                        settings = settings,
                        activeLens = activeLens ?: cur.activeLens,
                        errorMessage = camErr
                    )
                }
                cameraEngine.setMirrorFront(settings.mirrorFrontCamera)
            }
        }

        viewModelScope.launch {
            app.stopEvents.collect {
                stopBroadcast()
            }
        }
    }

    private fun strings(): AppStrings = AppStrings.forLanguage(_uiState.value.settings.language)
    private fun isRu(): Boolean = _uiState.value.settings.language == AppLanguage.RU

    fun onPermissionsUpdated(cameraGranted: Boolean) {
        val prevCam = _uiState.value.hasCameraPermission
        _uiState.update { it.copy(hasCameraPermission = cameraGranted) }
        if (cameraGranted && (!prevCam || _uiState.value.availableLenses.isEmpty())) {
            scanCamerasAndOpenInitial()
        }
    }

    fun scanCamerasAndOpenInitial() {
        viewModelScope.launch {
            val lenses = withContext(Dispatchers.Default) {
                cameraInventory.discoverAllCameras()
            }
            val currentActive = _uiState.value.activeLens
            val chosen = currentActive?.takeIf { cur -> lenses.any { it.cameraId == cur.cameraId } }
                ?: lenses.firstOrNull { it.isStreamable }
                ?: lenses.firstOrNull()

            _uiState.update {
                it.copy(
                    availableLenses = lenses,
                    activeLens = chosen
                )
            }

            if (chosen != null) {
                val settings = _uiState.value.settings
                val res = cameraEngine.openCamera(
                    lens = chosen,
                    preset = settings.qualityPreset,
                    mirrorFrontCamera = settings.mirrorFrontCamera
                )
                if (res.isFailure) {
                    _uiState.update {
                        it.copy(
                            errorMessage = res.exceptionOrNull()?.message
                                ?: if (isRu()) "Не удалось открыть камеру" else "Failed to open camera"
                        )
                    }
                }
            }
        }
    }

    fun attachPreview(textureView: TextureView) {
        cameraEngine.attachTextureView(textureView)
    }

    fun detachPreview(textureView: TextureView? = null) {
        cameraEngine.detachTextureView(textureView)
    }

    fun selectBroadcastMode(mode: BroadcastMode) {
        if (_uiState.value.settings.broadcastMode == mode) return
        viewModelScope.launch {
            val wasLive = _uiState.value.status == BroadcastStatus.LIVE ||
                _uiState.value.status == BroadcastStatus.CAPTURING
            if (wasLive) {
                stopBroadcast()
            }
            settingsRepo.updateSettings { it.copy(broadcastMode = mode) }
        }
    }

    fun selectLens(lens: CameraLensInfo) {
        if (_uiState.value.activeLens?.cameraId == lens.cameraId) return
        viewModelScope.launch {
            val settings = _uiState.value.settings
            val s = strings()
            val res = cameraEngine.openCamera(
                lens = lens,
                preset = settings.qualityPreset,
                mirrorFrontCamera = settings.mirrorFrontCamera
            )
            if (res.isSuccess) {
                _uiState.update {
                    it.copy(
                        activeLens = lens,
                        isTorchEnabled = false,
                        errorMessage = null
                    )
                }
                showSnackbar("${s.cameraSwitchedPrefix}: ${lens.shortBadge} (${lens.localizedName(settings.language)})")
                if (_uiState.value.status == BroadcastStatus.LIVE ||
                    _uiState.value.status == BroadcastStatus.CAPTURING
                ) {
                    delay(350L)
                    captureAndUploadSingleFrame(preferFastTemplate = settings.broadcastMode == BroadcastMode.FAST_PHOTO)
                }
            } else {
                showSnackbar(
                    res.exceptionOrNull()?.message
                        ?: if (isRu()) {
                            "Сенсор #${lens.cameraId} заблокирован прошивкой устройства"
                        } else {
                            "Sensor #${lens.cameraId} is restricted by device firmware"
                        }
                )
            }
        }
    }

    fun toggleTorch() {
        viewModelScope.launch {
            val target = !_uiState.value.isTorchEnabled
            val res = cameraEngine.setTorchEnabled(target)
            if (res.isSuccess) {
                _uiState.update { it.copy(isTorchEnabled = target) }
            } else {
                showSnackbar(
                    res.exceptionOrNull()?.message
                        ?: if (isRu()) "Вспышка недоступна для этого объектива"
                        else "Flash is unavailable for this lens"
                )
            }
        }
    }

    fun toggleBroadcast() {
        when (_uiState.value.status) {
            BroadcastStatus.STANDBY, BroadcastStatus.ERROR -> startBroadcast()
            else -> stopBroadcast()
        }
    }

    fun startBroadcast() {
        val state = _uiState.value
        val s = strings()
        val normalizedUrl = vercelClient.normalizeUrl(state.settings.baseUrl)
        if (normalizedUrl == null) {
            showSnackbar(s.setupUrlFirstToast)
            return
        }
        val activeLens = state.activeLens
        if (activeLens == null) {
            showSnackbar(if (isRu()) "Камера ещё не инициализирована" else "Camera is not ready yet")
            return
        }

        frameCounter = 0
        when (state.settings.broadcastMode) {
            BroadcastMode.FAST_PHOTO -> startFastPhotoBroadcast(state)
            BroadcastMode.SLIDESHOW -> startSlideshowBroadcast(state)
        }
    }

    private fun startFastPhotoBroadcast(state: StudioUiState) {
        val fps = state.settings.fastPhotoFps.coerceIn(1, 10)
        val periodMs = (1000L / fps).coerceAtLeast(100L)

        _uiState.update {
            it.copy(
                status = BroadcastStatus.LIVE,
                statusMessage = if (isRu()) {
                    "Быстрая фото-серия ($fps fps)..."
                } else {
                    "Fast photo burst ($fps fps)..."
                },
                errorMessage = null,
                telemetry = SlideshowTelemetry(
                    currentFps = fps,
                    requestsThisSession = it.telemetry.requestsThisSession
                )
            )
        }

        BroadcastForegroundService.start(
            context = app,
            detail = "${Build.MODEL} • $fps fps → Vercel"
        )

        startElapsedTimer(isSlideshowCountdown = false)

        slideshowJob?.cancel()
        slideshowJob = viewModelScope.launch {
            while (isActive) {
                val startTick = System.currentTimeMillis()
                captureAndUploadSingleFrame(preferFastTemplate = true)
                val elapsed = System.currentTimeMillis() - startTick
                val currentFps = if (elapsed > 0) (1000L / max(elapsed, periodMs)).toInt().coerceAtLeast(1) else fps
                _uiState.update { cur ->
                    cur.copy(telemetry = cur.telemetry.copy(currentFps = currentFps))
                }
                val remaining = periodMs - elapsed
                if (remaining > 10L) {
                    delay(remaining)
                }
            }
        }
    }

    private fun startSlideshowBroadcast(state: StudioUiState) {
        val intervalFmt = AppStrings.formatInterval(state.settings.intervalSeconds, state.settings.language)
        _uiState.update {
            it.copy(
                status = BroadcastStatus.LIVE,
                statusMessage = if (isRu()) {
                    "Слайд-шоу активно (интервал $intervalFmt)..."
                } else {
                    "Slideshow active (every $intervalFmt)..."
                },
                errorMessage = null,
                telemetry = SlideshowTelemetry(
                    nextFrameInSec = state.settings.intervalSeconds,
                    requestsThisSession = it.telemetry.requestsThisSession
                )
            )
        }

        BroadcastForegroundService.start(
            context = app,
            detail = "${Build.MODEL} • $intervalFmt → Vercel"
        )

        startElapsedTimer(isSlideshowCountdown = true)

        slideshowJob?.cancel()
        slideshowJob = viewModelScope.launch {
            while (isActive) {
                captureAndUploadSingleFrame(preferFastTemplate = false)
                val sec = _uiState.value.settings.intervalSeconds.coerceIn(1, 3600)
                _uiState.update { cur ->
                    cur.copy(telemetry = cur.telemetry.copy(nextFrameInSec = sec))
                }
                delay(sec * 1000L)
            }
        }
    }

    private fun startElapsedTimer(isSlideshowCountdown: Boolean) {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                _uiState.update { cur ->
                    val nextCountdown = if (isSlideshowCountdown) {
                        if (cur.telemetry.nextFrameInSec <= 1) {
                            cur.settings.intervalSeconds
                        } else {
                            cur.telemetry.nextFrameInSec - 1
                        }
                    } else {
                        cur.telemetry.nextFrameInSec
                    }
                    cur.copy(
                        telemetry = cur.telemetry.copy(
                            elapsedSeconds = cur.telemetry.elapsedSeconds + 1,
                            nextFrameInSec = nextCountdown
                        )
                    )
                }
            }
        }
    }

    fun snapAndUploadNow() {
        val mode = _uiState.value.settings.broadcastMode
        if (_uiState.value.status == BroadcastStatus.STANDBY || _uiState.value.status == BroadcastStatus.ERROR) {
            val normalizedUrl = vercelClient.normalizeUrl(_uiState.value.settings.baseUrl)
            if (normalizedUrl == null) {
                showSnackbar(strings().setupUrlFirstToast)
                return
            }
        }
        viewModelScope.launch {
            captureAndUploadSingleFrame(preferFastTemplate = mode == BroadcastMode.FAST_PHOTO)
        }
    }

    private suspend fun captureAndUploadSingleFrame(preferFastTemplate: Boolean) {
        val state = _uiState.value
        val normalizedUrl = vercelClient.normalizeUrl(state.settings.baseUrl) ?: return
        val wasLive = state.status == BroadcastStatus.LIVE || state.status == BroadcastStatus.CAPTURING

        _uiState.update { it.copy(status = BroadcastStatus.CAPTURING) }

        val frameRes = cameraEngine.captureJpegFrame(preferPreviewTemplate = preferFastTemplate)
        if (frameRes.isFailure) {
            val msg = frameRes.exceptionOrNull()?.message
                ?: if (isRu()) "Ошибка захвата кадра" else "Frame capture failed"
            _uiState.update {
                it.copy(
                    status = if (wasLive) BroadcastStatus.LIVE else BroadcastStatus.STANDBY,
                    statusMessage = msg
                )
            }
            return
        }

        val frame = frameRes.getOrThrow()
        frameCounter += 1
        val seq = frameCounter
        val sizeKb = (frame.bytes.size / 1024).coerceAtLeast(1)
        val curSettings = _uiState.value.settings
        val isFast = curSettings.broadcastMode == BroadcastMode.FAST_PHOTO
        val reportedInterval = if (isFast) {
            1f / curSettings.fastPhotoFps.coerceIn(1, 10).toFloat()
        } else {
            curSettings.intervalSeconds.toFloat()
        }

        val uploadRes = vercelClient.uploadFrame(
            baseUrl = normalizedUrl,
            roomId = curSettings.roomId,
            pin = curSettings.roomPin,
            cameraName = "${frame.lens.shortBadge} • ${frame.lens.localizedName(curSettings.language)}",
            seq = seq,
            width = frame.width,
            height = frame.height,
            intervalSec = reportedInterval,
            modeTag = if (isFast) "fast-photo" else "slideshow",
            jpegBytes = frame.bytes
        )

        if (uploadRes.isSuccess) {
            val res = uploadRes.getOrThrow()
            _uiState.update { cur ->
                val curRu = cur.settings.language == AppLanguage.RU
                cur.copy(
                    status = if (wasLive) BroadcastStatus.LIVE else BroadcastStatus.STANDBY,
                    statusMessage = if (curRu) {
                        "Кадр #$seq отправлен ($sizeKb KB, ${res.latencyMs} мс)"
                    } else {
                        "Frame #$seq uploaded ($sizeKb KB, ${res.latencyMs} ms)"
                    },
                    telemetry = cur.telemetry.copy(
                        framesSent = seq,
                        lastFrameKb = sizeKb,
                        lastUploadMs = res.latencyMs,
                        resolutionLabel = "${frame.width}×${frame.height}",
                        activeViewers = res.activeViewers,
                        lastUploadResult = "OK • ${res.latencyMs} ms",
                        requestsThisSession = cur.telemetry.requestsThisSession + 1
                    )
                )
            }
        } else {
            val err = uploadRes.exceptionOrNull()?.message
                ?: if (isRu()) "Ошибка отправки на Vercel" else "Vercel upload failed"
            _uiState.update { cur ->
                cur.copy(
                    status = if (wasLive) BroadcastStatus.LIVE else BroadcastStatus.ERROR,
                    statusMessage = err,
                    telemetry = cur.telemetry.copy(
                        lastUploadResult = "ERR: $err",
                        requestsThisSession = cur.telemetry.requestsThisSession + 1
                    )
                )
            }
        }
    }

    fun stopBroadcast() {
        slideshowJob?.cancel()
        slideshowJob = null
        timerJob?.cancel()
        timerJob = null
        BroadcastForegroundService.stop(app)

        val settings = _uiState.value.settings
        val normalized = vercelClient.normalizeUrl(settings.baseUrl)
        viewModelScope.launch {
            if (normalized != null) {
                vercelClient.deleteRoom(normalized, settings.roomId)
            }
        }

        _uiState.update { cur ->
            cur.copy(
                status = BroadcastStatus.STANDBY,
                statusMessage = null,
                telemetry = SlideshowTelemetry(
                    nextFrameInSec = cur.settings.intervalSeconds,
                    requestsThisSession = cur.telemetry.requestsThisSession
                )
            )
        }
    }

    fun buildViewerUrl(): String? {
        val settings = _uiState.value.settings
        val normalized = vercelClient.normalizeUrl(settings.baseUrl) ?: return null
        val room = URLEncoder.encode(settings.roomId, "UTF-8")
        val base = "$normalized/?room=$room"
        val withPin = if (settings.roomPin.isNotBlank()) {
            "$base&pin=${URLEncoder.encode(settings.roomPin, "UTF-8")}"
        } else {
            base
        }
        return if (settings.language == AppLanguage.RU) "$withPin&lang=ru" else withPin
    }

    fun updateLanguage(language: AppLanguage) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(language = language) }
        }
    }

    fun updateThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(themeMode = themeMode) }
        }
    }

    fun updateFastPhotoFps(fps: Int) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(fastPhotoFps = fps.coerceIn(1, 10)) }
        }
    }

    fun updateBaseUrl(url: String) {
        viewModelScope.launch { settingsRepo.updateSettings { it.copy(baseUrl = url) } }
    }

    fun updateProjectName(name: String) {
        viewModelScope.launch { settingsRepo.updateSettings { it.copy(projectName = name) } }
    }

    fun updateVercelToken(token: String) {
        viewModelScope.launch { settingsRepo.updateSettings { it.copy(vercelToken = token) } }
    }

    fun updateRoomId(roomId: String) {
        viewModelScope.launch { settingsRepo.updateSettings { it.copy(roomId = roomId) } }
    }

    fun randomizeRoomId() {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(roomId = SettingsRepository.generateRoomCode()) }
        }
    }

    fun updateRoomPin(pin: String) {
        viewModelScope.launch { settingsRepo.updateSettings { it.copy(roomPin = pin) } }
    }

    fun updateQualityPreset(preset: SlideshowQualityPreset) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(qualityPreset = preset) }
            cameraEngine.updateQualityPreset(preset)
        }
    }

    fun updateIntervalSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 3600)
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(intervalSeconds = clamped) }
            _uiState.update { cur ->
                if (cur.status == BroadcastStatus.STANDBY || cur.status == BroadcastStatus.ERROR) {
                    cur.copy(telemetry = cur.telemetry.copy(nextFrameInSec = clamped))
                } else {
                    cur
                }
            }
        }
    }

    fun updateMirrorFront(mirror: Boolean) {
        viewModelScope.launch { settingsRepo.updateSettings { it.copy(mirrorFrontCamera = mirror) } }
    }

    fun checkVercelApi() {
        viewModelScope.launch {
            _uiState.update { it.copy(healthStatus = VercelHealthStatus.Checking) }
            val settings = _uiState.value.settings
            val result = vercelClient.pingFrameApi(settings.baseUrl, settings.language)
            _uiState.update { it.copy(healthStatus = result) }
        }
    }

    fun deployToFreeVercel() {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            val finalStatus = vercelClient.deployToFreeVercel(
                token = settings.vercelToken,
                projectName = settings.projectName,
                language = settings.language,
                onProgress = { progress ->
                    _uiState.update { it.copy(deployStatus = progress) }
                }
            )
            _uiState.update { it.copy(deployStatus = finalStatus) }
            if (finalStatus is VercelDeployStatus.Ready) {
                settingsRepo.updateSettings { it.copy(baseUrl = finalStatus.deploymentUrl) }
                val health = vercelClient.pingFrameApi(finalStatus.deploymentUrl, settings.language)
                _uiState.update { it.copy(healthStatus = health) }
                showSnackbar(
                    if (settings.language == AppLanguage.RU) {
                        "Сайт развёрнут на Vercel: ${finalStatus.deploymentUrl}"
                    } else {
                        "Deployed to Vercel: ${finalStatus.deploymentUrl}"
                    }
                )
            }
        }
    }

    fun exportVercelZip(uri: Uri) {
        val s = strings()
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                app.contentResolver.openOutputStream(uri)?.use { out ->
                    VercelTemplateGenerator.writeZipArchive(out)
                } ?: throw IllegalStateException("Could not open file for writing")
            }
            withContext(Dispatchers.Main) {
                if (res.isSuccess) {
                    showSnackbar(s.zipSavedToast)
                } else {
                    showSnackbar(res.exceptionOrNull()?.message ?: "ZIP export failed")
                }
            }
        }
    }

    fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
