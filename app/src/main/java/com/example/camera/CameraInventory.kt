package com.example.camera

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import com.example.model.CameraFacing
import com.example.model.CameraLensInfo
import java.util.Locale
import kotlin.math.atan
import kotlin.math.roundToInt

class CameraInventory(private val context: Context) {

    fun discoverAllCameras(): List<CameraLensInfo> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return emptyList()

        val seenIds = mutableSetOf<String>()
        val logicalIds = runCatching { manager.cameraIdList }.getOrDefault(emptyArray())

        val logicalInfos = logicalIds.mapNotNull { id ->
            runCatching {
                val chars = manager.getCameraCharacteristics(id)
                if (!isStreamableCamera(chars)) return@mapNotNull null
                seenIds.add(id)
                buildRawCameraDescriptor(
                    cameraId = id,
                    backingCameraId = id,
                    chars = chars,
                    isPhysicalSubCamera = false,
                    parentLogicalId = null,
                    zoomRatio = 1.0f
                )
            }.getOrNull()
        }

        val physicalSubInfos = mutableListOf<RawCameraDescriptor>()
        val physicalIdSet = mutableSetOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            for (logicalId in logicalIds) {
                val chars = runCatching { manager.getCameraCharacteristics(logicalId) }.getOrNull()
                    ?: continue
                val physicalIds = runCatching { chars.physicalCameraIds }.getOrDefault(emptySet())
                physicalIdSet.addAll(physicalIds)
                for (physId in physicalIds) {
                    if (seenIds.contains(physId)) continue
                    runCatching {
                        val physChars = manager.getCameraCharacteristics(physId)
                        if (!isStreamableCamera(physChars)) return@runCatching
                        seenIds.add(physId)
                        physicalSubInfos.add(
                            buildRawCameraDescriptor(
                                cameraId = physId,
                                backingCameraId = logicalId,
                                chars = physChars,
                                isPhysicalSubCamera = true,
                                parentLogicalId = logicalId,
                                zoomRatio = 1.0f
                            )
                        )
                    }
                }
            }
        }

        // Probe hidden OEM/MediaTek/Qualcomm numeric IDs (0..31, 100..102) not listed in cameraIdList
        // (common on Infinix, Tecno, Xiaomi, Oppo, Realme where ultra-wide is ID 2/3/4 or 20/21).
        val hiddenDirectInfos = mutableListOf<RawCameraDescriptor>()
        val probeCandidates = (0..31).toList() + listOf(100, 101, 102)
        for (numericId in probeCandidates) {
            val idStr = numericId.toString()
            if (seenIds.contains(idStr) || physicalIdSet.contains(idStr)) continue
            runCatching {
                val chars = manager.getCameraCharacteristics(idStr)
                if (!isStreamableCamera(chars)) return@runCatching
                seenIds.add(idStr)
                hiddenDirectInfos.add(
                    buildRawCameraDescriptor(
                        cameraId = idStr,
                        backingCameraId = idStr,
                        chars = chars,
                        isPhysicalSubCamera = false,
                        parentLogicalId = null,
                        zoomRatio = 1.0f
                    )
                )
            }
        }

        val allRaw = (logicalInfos + physicalSubInfos + hiddenDirectInfos).toMutableList()

        // Android 11+ Zoom-Ratio Ultra-Wide (0.5x/0.6x): always expose when the primary back camera
        // supports CONTROL_ZOOM_RATIO_RANGE < 0.98f, even if another sensor is hidden or restricted.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val primaryBack = allRaw.firstOrNull {
                it.facing == CameraFacing.BACK && !it.isPhysicalSubCamera
            }
            if (primaryBack != null) {
                runCatching {
                    val chars = manager.getCameraCharacteristics(primaryBack.cameraId)
                    val zoomRange = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                    if (zoomRange != null && zoomRange.lower < 0.98f) {
                        val targetZoom = zoomRange.lower.coerceAtLeast(0.5f)
                        allRaw.add(
                            primaryBack.copy(
                                cameraId = "${primaryBack.cameraId}_uw_zoom",
                                backingCameraId = primaryBack.cameraId,
                                isPhysicalSubCamera = false,
                                parentLogicalId = null,
                                zoomRatio = targetZoom,
                                focalLengthMm = primaryBack.focalLengthMm?.let { it * targetZoom },
                                fovDegrees = primaryBack.fovDegrees?.let { (it / targetZoom).coerceAtMost(130f) }
                            )
                        )
                    }
                }
            }
        }

        val backCameras = allRaw.filter { it.facing == CameraFacing.BACK }
            .sortedWith(
                compareBy<RawCameraDescriptor> { it.isPhysicalSubCamera }
                    .thenBy { if (it.zoomRatio < 0.98f) 1 else 0 }
                    .thenByDescending { it.megapixelsNumeric }
            )
        val frontCameras = allRaw.filter { it.facing == CameraFacing.FRONT }
        val externalCameras = allRaw.filter { it.facing == CameraFacing.EXTERNAL }

        val minNonMacroBackFocal = backCameras
            .filter { it.megapixelsNumeric >= 3.5f && it.zoomRatio >= 0.98f }
            .mapNotNull { it.focalLengthMm }
            .minOrNull()
        val maxNonMacroBackFocal = backCameras
            .filter { it.megapixelsNumeric >= 3.5f && it.zoomRatio >= 0.98f }
            .mapNotNull { it.focalLengthMm }
            .maxOrNull()

        val hasDirectUltraWide = backCameras.any { raw ->
            raw.zoomRatio >= 0.98f && isUltraWideCandidate(raw, minNonMacroBackFocal, maxNonMacroBackFocal)
        }

        val labeledBack = backCameras.mapIndexed { idx, raw ->
            val (nameEn, nameRu, badge) = classifyBackCamera(
                raw = raw,
                index = idx,
                minFocal = minNonMacroBackFocal,
                maxFocal = maxNonMacroBackFocal,
                hasDirectUltraWide = hasDirectUltraWide
            )
            raw.toCameraLensInfo(nameEn, nameRu, badge)
        }
        val labeledFront = frontCameras.mapIndexed { idx, raw ->
            val suffix = if (frontCameras.size > 1) " #${idx + 1}" else ""
            val mpTag = if (raw.megapixelsNumeric >= 1f) " ${raw.megapixelsNumeric.roundToInt()}MP" else ""
            raw.toCameraLensInfo(
                displayNameEn = "Front$suffix$mpTag",
                displayNameRu = "Фронтальная$suffix$mpTag",
                shortBadge = if (idx == 0) "Front" else "Front ${idx + 1}"
            )
        }
        val labeledExternal = externalCameras.mapIndexed { idx, raw ->
            raw.toCameraLensInfo(
                displayNameEn = "External USB #${idx + 1}",
                displayNameRu = "Внешняя USB #${idx + 1}",
                shortBadge = "USB ${idx + 1}"
            )
        }

        val sortedBack = labeledBack.sortedWith(
            compareBy<CameraLensInfo> { if (it.shortBadge == "1x") 0 else 1 }
                .thenBy { if (it.shortBadge.startsWith("0.")) 0 else 1 }
                .thenBy { it.isPhysicalSubCamera }
        )

        return buildList {
            addAll(sortedBack)
            addAll(labeledFront)
            addAll(labeledExternal)
        }
    }

    private fun isStreamableCamera(chars: CameraCharacteristics): Boolean {
        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        val hasBackward = capabilities?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE) == true
        val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val hasJpeg = streamMap?.getOutputSizes(ImageFormat.JPEG)?.isNotEmpty() == true
        val hasPreview = streamMap?.getOutputSizes(SurfaceTexture::class.java)?.isNotEmpty() == true
        if (hasBackward) {
            return hasJpeg || hasPreview
        }
        // Fallback for OEM hidden aux IDs that omit the capability flag but expose full JPEG+Preview streams
        val isDepthOnly = capabilities?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT) == true &&
            capabilities.size == 1
        return !isDepthOnly && hasJpeg && hasPreview
    }

    private fun buildRawCameraDescriptor(
        cameraId: String,
        backingCameraId: String,
        chars: CameraCharacteristics,
        isPhysicalSubCamera: Boolean,
        parentLogicalId: String?,
        zoomRatio: Float
    ): RawCameraDescriptor {
        val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
            CameraMetadata.LENS_FACING_FRONT -> CameraFacing.FRONT
            CameraMetadata.LENS_FACING_EXTERNAL -> CameraFacing.EXTERNAL
            else -> CameraFacing.BACK
        }
        val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val physicalSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val fovDegrees = if (focal != null && focal > 0f && physicalSize != null && physicalSize.width > 0f) {
            val rad = 2.0 * atan((physicalSize.width / (2.0 * focal)).toDouble())
            Math.toDegrees(rad).toFloat()
        } else {
            null
        }
        val pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val width = pixelArray?.width ?: 0
        val height = pixelArray?.height ?: 0
        val mp = (width.toLong() * height.toLong()) / 1_000_000f
        val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN"
        }
        val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true

        return RawCameraDescriptor(
            cameraId = cameraId,
            backingCameraId = backingCameraId,
            facing = facing,
            focalLengthMm = focal,
            fovDegrees = fovDegrees,
            pixelWidth = width,
            pixelHeight = height,
            megapixelsNumeric = mp,
            isPhysicalSubCamera = isPhysicalSubCamera,
            parentLogicalId = parentLogicalId,
            zoomRatio = zoomRatio,
            hardwareLevelLabel = hwLevel,
            hasFlash = hasFlash
        )
    }

    private fun isUltraWideCandidate(
        raw: RawCameraDescriptor,
        minFocal: Float?,
        maxFocal: Float?
    ): Boolean {
        if (raw.megapixelsNumeric in 0.1f..3.49f) return false
        val fov = raw.fovDegrees
        if (fov != null && fov >= 90f) return true
        val focal = raw.focalLengthMm ?: return false
        if (minFocal != null && maxFocal != null && maxFocal - minFocal > 0.6f) {
            if (focal <= minFocal + 0.25f && focal < 3.0f) return true
        }
        return focal < 2.5f && raw.megapixelsNumeric >= 4.0f
    }

    private fun classifyBackCamera(
        raw: RawCameraDescriptor,
        index: Int,
        minFocal: Float?,
        maxFocal: Float?,
        hasDirectUltraWide: Boolean
    ): Triple<String, String, String> {
        val mpText = if (raw.megapixelsNumeric >= 1f) {
            " ${raw.megapixelsNumeric.roundToInt()}MP"
        } else {
            ""
        }

        if (raw.zoomRatio < 0.98f) {
            val zoomBadge = String.format(Locale.US, "%.1fx", raw.zoomRatio)
            val short = if (hasDirectUltraWide) "$zoomBadge Zoom" else zoomBadge
            return Triple(
                "Ultra-Wide ($zoomBadge Zoom)",
                "Сверхширокая ($zoomBadge зум)",
                short
            )
        }

        if (raw.megapixelsNumeric in 0.1f..3.49f) {
            return Triple(
                "Macro / Aux #${raw.cameraId}$mpText",
                "Макро / Доп. #${raw.cameraId}$mpText",
                "Aux ${raw.cameraId}"
            )
        }

        if (isUltraWideCandidate(raw, minFocal, maxFocal)) {
            return Triple("Ultra-Wide$mpText", "Сверхширокая$mpText", "0.6x")
        }

        val fov = raw.fovDegrees
        if (fov != null && fov in 10f..45f && index > 0) {
            return Triple("Telephoto$mpText", "Телеобъектив$mpText", "Tele")
        }

        return when {
            index == 0 -> Triple("Main$mpText", "Основная$mpText", "1x")
            else -> Triple("Rear #${raw.cameraId}$mpText", "Тыловая #${raw.cameraId}$mpText", "Cam ${raw.cameraId}")
        }
    }

    private data class RawCameraDescriptor(
        val cameraId: String,
        val backingCameraId: String,
        val facing: CameraFacing,
        val focalLengthMm: Float?,
        val fovDegrees: Float?,
        val pixelWidth: Int,
        val pixelHeight: Int,
        val megapixelsNumeric: Float,
        val isPhysicalSubCamera: Boolean,
        val parentLogicalId: String?,
        val zoomRatio: Float,
        val hardwareLevelLabel: String,
        val hasFlash: Boolean
    ) {
        fun toCameraLensInfo(displayNameEn: String, displayNameRu: String, shortBadge: String): CameraLensInfo {
            val mpFormatted = if (megapixelsNumeric >= 1f) {
                String.format(Locale.US, "%.1f MP", megapixelsNumeric)
            } else {
                "--"
            }
            val resFormatted = if (pixelWidth > 0 && pixelHeight > 0) {
                "${pixelWidth}×${pixelHeight}"
            } else {
                "--"
            }
            return CameraLensInfo(
                cameraId = cameraId,
                backingCameraId = backingCameraId,
                displayNameEn = displayNameEn,
                displayNameRu = displayNameRu,
                shortBadge = shortBadge,
                facing = facing,
                focalLengthMm = focalLengthMm,
                sensorPixelSize = resFormatted,
                megapixelsEstimate = mpFormatted,
                isPhysicalSubCamera = isPhysicalSubCamera,
                parentLogicalId = parentLogicalId,
                zoomRatio = zoomRatio,
                hardwareLevelLabel = hardwareLevelLabel,
                hasFlash = hasFlash,
                isStreamable = true
            )
        }
    }
}
