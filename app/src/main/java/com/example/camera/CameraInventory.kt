package com.example.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import com.example.model.CameraFacing
import com.example.model.CameraLensInfo
import java.util.Locale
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
                if (!isBackwardCompatible(chars)) return@mapNotNull null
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            for (logicalId in logicalIds) {
                val chars = runCatching { manager.getCameraCharacteristics(logicalId) }.getOrNull()
                    ?: continue
                val physicalIds = runCatching { chars.physicalCameraIds }.getOrDefault(emptySet())
                for (physId in physicalIds) {
                    if (seenIds.contains(physId)) continue
                    runCatching {
                        val physChars = manager.getCameraCharacteristics(physId)
                        if (!isBackwardCompatible(physChars)) return@runCatching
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

        val allRaw = (logicalInfos + physicalSubInfos).toMutableList()

        // Android 11+ fallback: if OEM hides ultra-wide behind CONTROL_ZOOM_RATIO_RANGE (< 1.0f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val hasStandaloneUw = allRaw.any {
                it.facing == CameraFacing.BACK && (it.focalLengthMm ?: 99f) < 2.8f
            }
            val primaryBack = allRaw.firstOrNull { it.facing == CameraFacing.BACK && !it.isPhysicalSubCamera }
            if (!hasStandaloneUw && primaryBack != null) {
                runCatching {
                    val chars = manager.getCameraCharacteristics(primaryBack.cameraId)
                    val zoomRange = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                    if (zoomRange != null && zoomRange.lower < 0.95f) {
                        allRaw.add(
                            primaryBack.copy(
                                cameraId = "${primaryBack.cameraId}_uw_zoom",
                                backingCameraId = primaryBack.cameraId,
                                isPhysicalSubCamera = false,
                                parentLogicalId = null,
                                zoomRatio = zoomRange.lower,
                                focalLengthMm = primaryBack.focalLengthMm?.let { it * zoomRange.lower }
                            )
                        )
                    }
                }
            }
        }

        val backCameras = allRaw.filter { it.facing == CameraFacing.BACK }
            .sortedWith(compareBy<RawCameraDescriptor> { it.isPhysicalSubCamera }.thenByDescending { it.megapixelsNumeric })
        val frontCameras = allRaw.filter { it.facing == CameraFacing.FRONT }
        val externalCameras = allRaw.filter { it.facing == CameraFacing.EXTERNAL }

        val minBackFocal = backCameras.mapNotNull { it.focalLengthMm }.minOrNull()
        val maxBackFocal = backCameras.mapNotNull { it.focalLengthMm }.maxOrNull()

        val labeledBack = backCameras.mapIndexed { idx, raw ->
            val (nameEn, nameRu, badge) = classifyBackCamera(raw, idx, backCameras.size, minBackFocal, maxBackFocal)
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
            compareBy<CameraLensInfo> { it.isPhysicalSubCamera }
                .thenBy { if (it.shortBadge == "1x") 0 else 1 }
        )

        return buildList {
            addAll(sortedBack)
            addAll(labeledFront)
            addAll(labeledExternal)
        }
    }

    private fun isBackwardCompatible(chars: CameraCharacteristics): Boolean {
        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?: return false
        return capabilities.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE)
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

    private fun classifyBackCamera(
        raw: RawCameraDescriptor,
        index: Int,
        totalBack: Int,
        minFocal: Float?,
        maxFocal: Float?
    ): Triple<String, String, String> {
        val mpText = if (raw.megapixelsNumeric >= 1f) {
            " ${raw.megapixelsNumeric.roundToInt()}MP"
        } else {
            ""
        }

        if (raw.zoomRatio < 0.95f) {
            val zoomBadge = String.format(Locale.US, "%.1fx", raw.zoomRatio)
            return Triple("Ultra-Wide ($zoomBadge)", "Сверхширокая ($zoomBadge)", zoomBadge)
        }

        val focal = raw.focalLengthMm
        if (totalBack > 1 && focal != null && minFocal != null && maxFocal != null && maxFocal - minFocal > 0.6f) {
            if (focal <= minFocal + 0.15f && focal < 2.8f) {
                return Triple("Ultra-Wide 120°$mpText", "Сверхширокая 120°$mpText", "0.6x")
            }
            if (focal >= maxFocal - 0.15f && raw.megapixelsNumeric < 5f && index > 0) {
                return Triple("Macro / Aux$mpText", "Макро / Доп.$mpText", "Aux")
            }
        }

        return when {
            index == 0 -> Triple("Main$mpText", "Основная$mpText", "1x")
            raw.megapixelsNumeric < 3f -> Triple("Aux Sensor #${raw.cameraId}$mpText", "Доп. сенсор #${raw.cameraId}$mpText", "Aux ${raw.cameraId}")
            else -> Triple("Rear #${raw.cameraId}$mpText", "Тыловая #${raw.cameraId}$mpText", "Cam ${raw.cameraId}")
        }
    }

    private data class RawCameraDescriptor(
        val cameraId: String,
        val backingCameraId: String,
        val facing: CameraFacing,
        val focalLengthMm: Float?,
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
