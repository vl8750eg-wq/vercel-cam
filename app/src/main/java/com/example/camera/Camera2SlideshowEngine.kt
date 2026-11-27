package com.example.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import com.example.model.CameraFacing
import com.example.model.CameraLensInfo
import com.example.model.SlideshowQualityPreset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

data class CapturedJpegFrame(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    val lens: CameraLensInfo
)

class Camera2SlideshowEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cameraMutex = Mutex()
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    private val cameraThread = HandlerThread("VercelCamCamera2").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var attachedTextureView: TextureView? = null

    private var currentLens: CameraLensInfo? = null
    private var currentPreset: SlideshowQualityPreset = SlideshowQualityPreset.HD_720
    private var torchEnabled: Boolean = false
    private var mirrorFront: Boolean = true
    private var previewSize: Size = Size(1280, 720)
    private var captureSize: Size = Size(1280, 720)
    private var supportedAfMode: Int = CameraMetadata.CONTROL_AF_MODE_OFF
    private var supportedAeMode: Int = CameraMetadata.CONTROL_AE_MODE_ON
    private var cachedJpegOrientation: Int = 90

    private var pendingCaptureDeferred: CompletableDeferred<Result<CapturedJpegFrame>>? = null

    private val _activeLens = MutableStateFlow<CameraLensInfo?>(null)
    val activeLens: StateFlow<CameraLensInfo?> = _activeLens.asStateFlow()

    private val _cameraError = MutableStateFlow<String?>(null)
    val cameraError: StateFlow<String?> = _cameraError.asStateFlow()

    fun attachTextureView(textureView: TextureView) {
        if (attachedTextureView === textureView) {
            if (textureView.isAvailable && previewSurface == null && currentLens != null) {
                recreateSessionWithTexture(textureView)
            }
            return
        }

        attachedTextureView = textureView
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                configurePreviewTransform(textureView, width, height)
                recreateSessionWithTexture(textureView)
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                configurePreviewTransform(textureView, width, height)
            }

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                previewSurface?.release()
                previewSurface = null
                attachedTextureView = null
                if (cameraDevice != null) {
                    scope.launch {
                        cameraMutex.withLock {
                            rebuildSessionOnly()
                        }
                    }
                }
                return true
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }

        if (textureView.isAvailable) {
            configurePreviewTransform(textureView, textureView.width, textureView.height)
            recreateSessionWithTexture(textureView)
        }
    }

    fun detachTextureView() {
        attachedTextureView?.surfaceTextureListener = null
        attachedTextureView = null
        previewSurface?.release()
        previewSurface = null
        if (cameraDevice != null) {
            scope.launch {
                cameraMutex.withLock {
                    rebuildSessionOnly()
                }
            }
        }
    }

    suspend fun openCamera(
        lens: CameraLensInfo,
        preset: SlideshowQualityPreset,
        mirrorFrontCamera: Boolean
    ): Result<Unit> = cameraMutex.withLock {
        currentPreset = preset
        mirrorFront = mirrorFrontCamera

        if (cameraDevice != null && currentLens?.cameraId == lens.cameraId) {
            return Result.success(Unit)
        }

        // Optimization: if switching between zoom ratio variants on the exact same backing camera
        if (cameraDevice != null &&
            currentLens != null &&
            currentLens?.backingCameraId == lens.backingCameraId &&
            !lens.isPhysicalSubCamera &&
            currentLens?.isPhysicalSubCamera == false
        ) {
            currentLens = lens
            _activeLens.value = lens
            if (updateRepeatingPreview()) {
                return Result.success(Unit)
            }
        }

        closeCameraInternal()
        return openCameraInternal(lens, preset)
    }

    suspend fun closeForVideoMode() = cameraMutex.withLock {
        closeCameraInternal()
    }

    suspend fun updateQualityPreset(preset: SlideshowQualityPreset): Result<Unit> = cameraMutex.withLock {
        currentPreset = preset
        val lens = currentLens ?: return Result.success(Unit)
        if (cameraDevice == null) return Result.success(Unit)
        closeCameraInternal()
        return openCameraInternal(lens, preset)
    }

    fun setMirrorFront(mirror: Boolean) {
        mirrorFront = mirror
        attachedTextureView?.let { tv ->
            if (tv.isAvailable) {
                configurePreviewTransform(tv, tv.width, tv.height)
            }
        }
    }

    suspend fun setTorchEnabled(enabled: Boolean): Result<Boolean> = cameraMutex.withLock {
        val lens = currentLens ?: return Result.failure(IllegalStateException("Camera is not open"))
        if (!lens.hasFlash || lens.facing == CameraFacing.FRONT) {
            torchEnabled = false
            return Result.failure(IllegalStateException("Flash is unavailable on this lens"))
        }
        torchEnabled = enabled
        val ok = updateRepeatingPreview()
        if (ok) Result.success(enabled) else Result.failure(IllegalStateException("Failed to toggle flash"))
    }

    suspend fun captureJpegFrame(preferPreviewTemplate: Boolean = false): Result<CapturedJpegFrame> {
        val lens = currentLens ?: return Result.failure(IllegalStateException("Camera is not active"))
        val device = cameraDevice ?: return Result.failure(IllegalStateException("Camera is not open"))
        val session = captureSession ?: return Result.failure(IllegalStateException("Capture session not ready"))
        val reader = imageReader ?: return Result.failure(IllegalStateException("JPEG buffer not ready"))

        val deferred = CompletableDeferred<Result<CapturedJpegFrame>>()
        pendingCaptureDeferred?.cancel()
        pendingCaptureDeferred = deferred

        val jpegOrientation = cachedJpegOrientation
        val primaryTemplate = if (preferPreviewTemplate) {
            CameraDevice.TEMPLATE_PREVIEW
        } else {
            CameraDevice.TEMPLATE_STILL_CAPTURE
        }

        val captureResult = runCatching {
            val builder = device.createCaptureRequest(primaryTemplate).apply {
                addTarget(reader.surface)
                applyCommonControls(this, lens)
                set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                set(CaptureRequest.JPEG_QUALITY, currentPreset.jpegQuality.toByte())
            }
            session.capture(builder.build(), null, cameraHandler)
        }

        if (captureResult.isFailure) {
            val fallbackTemplate = if (primaryTemplate == CameraDevice.TEMPLATE_PREVIEW) {
                CameraDevice.TEMPLATE_STILL_CAPTURE
            } else {
                CameraDevice.TEMPLATE_PREVIEW
            }
            val fallbackRes = runCatching {
                val builder = device.createCaptureRequest(fallbackTemplate).apply {
                    addTarget(reader.surface)
                    applyCommonControls(this, lens)
                    set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                    set(CaptureRequest.JPEG_QUALITY, currentPreset.jpegQuality.toByte())
                }
                session.capture(builder.build(), null, cameraHandler)
            }
            if (fallbackRes.isFailure) {
                pendingCaptureDeferred = null
                return Result.failure(
                    fallbackRes.exceptionOrNull() ?: IllegalStateException("Capture request failed")
                )
            }
        }

        return withTimeoutOrNull(4500L) {
            deferred.await()
        } ?: Result.failure(IllegalStateException("JPEG frame timeout on camera #${lens.cameraId}"))
    }

    fun releaseAll() {
        scope.launch {
            cameraMutex.withLock {
                closeCameraInternal()
            }
            cameraThread.quitSafely()
        }
    }

    private fun recreateSessionWithTexture(textureView: TextureView) {
        scope.launch {
            cameraMutex.withLock {
                if (cameraDevice == null) return@withLock
                val st = textureView.surfaceTexture ?: return@withLock
                st.setDefaultBufferSize(previewSize.width, previewSize.height)
                previewSurface?.release()
                previewSurface = Surface(st)
                rebuildSessionOnly()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun openCameraInternal(
        lens: CameraLensInfo,
        preset: SlideshowQualityPreset
    ): Result<Unit> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return Result.failure(IllegalStateException("CameraManager unavailable"))

        val deviceToOpen = lens.backingCameraId
        val charIdForCapabilities = if (lens.zoomRatio != 1.0f) lens.backingCameraId else lens.cameraId

        val chars = runCatching { manager.getCameraCharacteristics(charIdForCapabilities) }.getOrElse {
            return Result.failure(IllegalStateException("Camera #${lens.cameraId} unavailable"))
        }

        supportedAfMode = chooseSupportedAfMode(chars)
        supportedAeMode = chooseSupportedAeMode(chars)
        cachedJpegOrientation = computeJpegOrientation(chars, getDisplayRotation())

        val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val jpegSizes = streamMap?.getOutputSizes(ImageFormat.JPEG).orEmpty()
        val previewSizes = streamMap?.getOutputSizes(SurfaceTexture::class.java).orEmpty()

        captureSize = chooseBestJpegSize(jpegSizes, preset.maxWidth)
        previewSize = chooseMatchingPreviewSize(previewSizes, captureSize)

        imageReader?.close()
        imageReader = ImageReader.newInstance(
            captureSize.width,
            captureSize.height,
            ImageFormat.JPEG,
            2
        ).apply {
            setOnImageAvailableListener({ reader ->
                val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    val active = currentLens ?: lens
                    pendingCaptureDeferred?.complete(
                        Result.success(
                            CapturedJpegFrame(
                                bytes = bytes,
                                width = image.width,
                                height = image.height,
                                lens = active
                            )
                        )
                    )
                } catch (t: Throwable) {
                    pendingCaptureDeferred?.complete(Result.failure(t))
                } finally {
                    image.close()
                    pendingCaptureDeferred = null
                }
            }, cameraHandler)
        }

        val opened = CompletableDeferred<Result<CameraDevice>>()
        runCatching {
            manager.openCamera(
                deviceToOpen,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (!opened.isCompleted) opened.complete(Result.success(camera))
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        if (!opened.isCompleted) {
                            opened.complete(Result.failure(IllegalStateException("Camera disconnected")))
                        }
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        val msg = "Camera2 error (#${lens.cameraId}): code $error"
                        _cameraError.value = msg
                        if (!opened.isCompleted) {
                            opened.complete(Result.failure(IllegalStateException(msg)))
                        }
                    }
                },
                cameraHandler
            )
        }.onFailure {
            return Result.failure(it)
        }

        val deviceRes = withTimeoutOrNull(5000L) { opened.await() }
            ?: return Result.failure(IllegalStateException("Timeout opening camera #${lens.cameraId}"))

        if (deviceRes.isFailure) {
            return Result.failure(deviceRes.exceptionOrNull()!!)
        }

        cameraDevice = deviceRes.getOrThrow()
        currentLens = lens
        torchEnabled = false
        _activeLens.value = lens
        _cameraError.value = null

        attachedTextureView?.let { tv ->
            if (tv.isAvailable) {
                val st = tv.surfaceTexture
                if (st != null) {
                    st.setDefaultBufferSize(previewSize.width, previewSize.height)
                    previewSurface?.release()
                    previewSurface = Surface(st)
                }
                scope.launch {
                    configurePreviewTransform(tv, tv.width, tv.height)
                }
            }
        }

        val sessionOk = rebuildSessionOnly()
        return if (sessionOk) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("CaptureSession failed for camera #${lens.cameraId}"))
        }
    }

    private suspend fun rebuildSessionOnly(): Boolean {
        val device = cameraDevice ?: return false
        val readerSurface = imageReader?.surface ?: return false
        val lens = currentLens ?: return false
        val physicalIdForOutput = if (lens.isPhysicalSubCamera && lens.parentLogicalId != null) {
            lens.cameraId
        } else {
            null
        }

        runCatching { captureSession?.close() }
        captureSession = null

        val surfaces = buildList {
            previewSurface?.takeIf { it.isValid }?.let { add(it) }
            add(readerSurface)
        }

        val sessionReady = CompletableDeferred<CameraCaptureSession?>()
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (!sessionReady.isCompleted) sessionReady.complete(session)
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                if (!sessionReady.isCompleted) sessionReady.complete(null)
            }
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val configs = surfaces.map { surface ->
                    OutputConfiguration(surface).apply {
                        if (physicalIdForOutput != null) {
                            setPhysicalCameraId(physicalIdForOutput)
                        }
                    }
                }
                device.createCaptureSession(
                    SessionConfiguration(
                        SessionConfiguration.SESSION_REGULAR,
                        configs,
                        cameraExecutor,
                        callback
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                device.createCaptureSession(surfaces, callback, cameraHandler)
            }
        }.onFailure {
            return false
        }

        val session = withTimeoutOrNull(4500L) { sessionReady.await() } ?: return false
        captureSession = session
        return updateRepeatingPreview()
    }

    private fun updateRepeatingPreview(): Boolean {
        val device = cameraDevice ?: return false
        val session = captureSession ?: return false
        val pSurface = previewSurface?.takeIf { it.isValid } ?: return true
        val lens = currentLens ?: return false

        return runCatching {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(pSurface)
                applyCommonControls(this, lens)
            }
            session.setRepeatingRequest(builder.build(), null, cameraHandler)
            true
        }.getOrDefault(false)
    }

    private fun applyCommonControls(builder: CaptureRequest.Builder, lens: CameraLensInfo) {
        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        builder.set(CaptureRequest.CONTROL_AF_MODE, supportedAfMode)
        builder.set(CaptureRequest.CONTROL_AE_MODE, supportedAeMode)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && lens.zoomRatio != 1.0f) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, lens.zoomRatio)
        }

        if (torchEnabled && lens.hasFlash && lens.facing != CameraFacing.FRONT) {
            builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_TORCH)
        } else {
            builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF)
        }
    }

    private fun chooseSupportedAfMode(chars: CameraCharacteristics): Int {
        val modes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: return CameraMetadata.CONTROL_AF_MODE_OFF
        return when {
            modes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE) ->
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            modes.contains(CameraMetadata.CONTROL_AF_MODE_AUTO) ->
                CameraMetadata.CONTROL_AF_MODE_AUTO
            else -> CameraMetadata.CONTROL_AF_MODE_OFF
        }
    }

    private fun chooseSupportedAeMode(chars: CameraCharacteristics): Int {
        val modes = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES) ?: return CameraMetadata.CONTROL_AE_MODE_ON
        return if (modes.contains(CameraMetadata.CONTROL_AE_MODE_ON)) {
            CameraMetadata.CONTROL_AE_MODE_ON
        } else {
            modes.firstOrNull() ?: CameraMetadata.CONTROL_AE_MODE_ON
        }
    }

    private fun closeCameraInternal() {
        pendingCaptureDeferred?.cancel()
        pendingCaptureDeferred = null
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        torchEnabled = false
    }

    private fun chooseBestJpegSize(sizes: Array<out Size>, maxWidth: Int): Size {
        if (sizes.isEmpty()) return Size(1280, 720)
        val withinCap = sizes
            .filter { it.width <= maxWidth }
            .sortedByDescending { it.width.toLong() * it.height.toLong() }
        if (withinCap.isNotEmpty()) {
            val wide = withinCap.firstOrNull {
                val ratio = it.width.toFloat() / it.height.toFloat()
                ratio in 1.6f..1.85f && it.width >= 640
            }
            return wide ?: withinCap.first()
        }
        return sizes.minByOrNull { it.width.toLong() * it.height.toLong() } ?: Size(1280, 720)
    }

    private fun chooseMatchingPreviewSize(sizes: Array<out Size>, targetCapture: Size): Size {
        if (sizes.isEmpty()) return Size(1280, 720)
        val targetRatio = targetCapture.width.toFloat() / targetCapture.height.coerceAtLeast(1).toFloat()
        val reasonable = sizes.filter { it.width <= 1920 && it.height <= 1080 }.ifEmpty { sizes.toList() }
        return reasonable.minByOrNull { size ->
            val ratio = size.width.toFloat() / size.height.coerceAtLeast(1).toFloat()
            val ratioDiff = abs(ratio - targetRatio)
            ratioDiff * 1000f - (size.width / 100f)
        } ?: Size(1280, 720)
    }

    private fun configurePreviewTransform(textureView: TextureView, viewWidth: Int, viewHeight: Int) {
        if (viewWidth == 0 || viewHeight == 0) return
        val rotation = getDisplayRotation()
        val matrix = Matrix()
        val viewRect = RectF(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
        val bufferRect = RectF(0f, 0f, previewSize.height.toFloat(), previewSize.width.toFloat())
        val centerX = viewRect.centerX()
        val centerY = viewRect.centerY()

        if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
            bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY())
            matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
            val scale = max(
                viewHeight.toFloat() / previewSize.height,
                viewWidth.toFloat() / previewSize.width
            )
            matrix.postScale(scale, scale, centerX, centerY)
            matrix.postRotate((90 * (rotation - 2)).toFloat(), centerX, centerY)
        } else {
            val previewRatio = previewSize.height.toFloat() / previewSize.width.toFloat()
            val viewRatio = viewWidth.toFloat() / viewHeight.toFloat()
            var scaleX = 1f
            var scaleY = 1f
            if (viewRatio > previewRatio) {
                scaleY = viewRatio / previewRatio
            } else {
                scaleX = previewRatio / viewRatio
            }
            if (currentLens?.facing == CameraFacing.FRONT && mirrorFront) {
                scaleX = -scaleX
            }
            matrix.setScale(scaleX, scaleY, centerX, centerY)
            if (rotation == Surface.ROTATION_180) {
                matrix.postRotate(180f, centerX, centerY)
            }
        }
        textureView.setTransform(matrix)
    }

    private fun getDisplayRotation(): Int {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        return wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
    }

    private fun computeJpegOrientation(chars: CameraCharacteristics?, displayRotation: Int): Int {
        val sensor = chars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val facing = chars?.get(CameraCharacteristics.LENS_FACING) ?: CameraMetadata.LENS_FACING_BACK
        val deviceDegrees = when (displayRotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (facing == CameraMetadata.LENS_FACING_FRONT) {
            (sensor + deviceDegrees) % 360
        } else {
            (sensor - deviceDegrees + 360) % 360
        }
    }
}
