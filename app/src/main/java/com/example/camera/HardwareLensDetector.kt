package com.example.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.util.Size
import com.example.model.HardwareLens
import com.example.model.LensType
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Queries real device Camera2 hardware characteristics to enumerate physical and logical lenses,
 * 35mm-equivalent focal lengths, true sensor megapixels, and 50MP+ high-resolution output streams.
 */
object HardwareLensDetector {

    private const val FULL_FRAME_DIAGONAL_MM = 43.2666f

    data class DetectionResult(
        val rearLenses: List<HardwareLens>,
        val frontLenses: List<HardwareLens>,
    )

    fun detectAllLenses(context: Context): DetectionResult {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return DetectionResult(emptyList(), emptyList())

        val rearCandidates = mutableListOf<HardwareLens>()
        val frontCandidates = mutableListOf<HardwareLens>()
        var rearMainFocal35 = 24
        var frontMainFocal35 = 24

        val cameraIds = try {
            manager.cameraIdList
        } catch (_: Exception) {
            emptyArray()
        }

        val rearLogicalIds = mutableListOf<Pair<String, CameraCharacteristics>>()
        val frontLogicalIds = mutableListOf<Pair<String, CameraCharacteristics>>()

        for (id in cameraIds) {
            val chars = try {
                manager.getCameraCharacteristics(id)
            } catch (_: Exception) {
                continue
            }
            val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
            when (facing) {
                CameraCharacteristics.LENS_FACING_BACK -> rearLogicalIds.add(id to chars)
                CameraCharacteristics.LENS_FACING_FRONT -> frontLogicalIds.add(id to chars)
            }
        }

        // First determine reference "1x" focal length for rear & front
        rearLogicalIds.firstOrNull()?.let { (_, chars) ->
            rearMainFocal35 = computeEquiv35mm(chars).coerceIn(20, 32)
        }
        frontLogicalIds.firstOrNull()?.let { (_, chars) ->
            frontMainFocal35 = computeEquiv35mm(chars).coerceIn(18, 30)
        }

        // Enumerate rear cameras and any physical sub-cameras inside logical multi-cameras
        rearCandidates += buildLensListForFacing(
            manager = manager,
            cameras = rearLogicalIds,
            isFront = false,
            mainEquiv35 = rearMainFocal35,
        )

        // Enumerate front cameras
        frontCandidates += buildLensListForFacing(
            manager = manager,
            cameras = frontLogicalIds,
            isFront = true,
            mainEquiv35 = frontMainFocal35,
        )

        // If the primary rear lens supports smooth logical zoom (e.g. >= 2x), add a crisp 2x portrait/crop
        // optical-equivalent stop if no dedicated ~2x telephoto lens was exposed.
        val finalRear = augmentWithLogicalZoomStops(rearCandidates, isFront = false)
        val finalFront = augmentWithLogicalZoomStops(frontCandidates, isFront = true)

        return DetectionResult(
            rearLenses = finalRear.sortedBy { it.zoomRatio },
            frontLenses = finalFront.sortedBy { it.zoomRatio },
        )
    }

    /** Plain-text dump of what this phone exposes to third-party apps, for troubleshooting lenses. */
    fun cameraReport(context: Context): String = buildString {
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return@buildString
        val listed = runCatching { manager.cameraIdList.toList() }.getOrDefault(emptyList())
        appendLine("Listed cameras: $listed")
        // Some makers leave extra lenses out of the list but still answer for their ids
        val ids = (listed + (0..63).map { it.toString() }).distinct()
        for (id in ids) {
            val c = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_BACK -> "back"
                CameraCharacteristics.LENS_FACING_FRONT -> "front"
                else -> "other"
            }
            val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.joinToString("/")
            val physical = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) c.physicalCameraIds else emptySet()
            val zoom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.toString()
            } else {
                null
            }
            val (size, pixelMp) = findMaxCaptureResolution(c)
            appendLine(
                "id $id${if (id in listed) "" else " (hidden)"}: $facing, ${focal}mm (${computeEquiv35mm(c)}mm eq), " +
                    "zoom $zoom, physical $physical, max JPEG ${size.width}x${size.height}, sensor ${pixelMp.roundToInt()}MP, full-res mode ${FullResCapture.sizeFor(context, id) ?: "not offered"}"
            )
        }
    }

    private fun buildLensListForFacing(
        manager: CameraManager,
        cameras: List<Pair<String, CameraCharacteristics>>,
        isFront: Boolean,
        mainEquiv35: Int,
    ): List<HardwareLens> {
        val result = mutableListOf<HardwareLens>()
        val seenKeys = mutableSetOf<String>()

        for ((logicalId, chars) in cameras) {
            val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
            val isLogical = capabilities.contains(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA
            )
            val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            } else {
                null
            }

            val physicalIds = if (isLogical && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                chars.physicalCameraIds.toList()
            } else {
                emptyList()
            }

            // Always register the main logical/standalone camera
            val mainLens = buildSingleLens(
                id = logicalId,
                physicalId = null,
                chars = chars,
                isFront = isFront,
                mainEquiv35 = mainEquiv35,
                isLogical = isLogical,
                overrideZoomRatio = if (isLogical && zoomRange != null && zoomRange.lower <= 1f) 1f else null,
            )
            val mainKey = "${mainLens.isFrontFacing}_${mainLens.displayLabel}"
            if (seenKeys.add(mainKey)) {
                val separate = logicalId != cameras.first().first
                result.add(if (separate) mainLens.copy(bindZoomOverride = 1f) else mainLens)
            }

            // If logical camera exposes ultra-wide zoom < 0.85 via zoomRatio, add the real hardware stop
            if (!isFront && logicalId == cameras.first().first && zoomRange != null && zoomRange.lower <= 0.75f) {
                val uwRatio = formatZoomStop(zoomRange.lower.coerceAtLeast(0.5f))
                val uwLabel = "${formatRatio(uwRatio)}×"
                val uwKey = "false_$uwLabel"
                if (seenKeys.add(uwKey)) {
                    result.add(
                        mainLens.copy(
                            lensType = LensType.ULTRA_WIDE,
                            displayLabel = uwLabel,
                            zoomRatio = uwRatio,
                            equiv35mm = (mainEquiv35 * uwRatio).roundToInt().coerceAtLeast(12),
                        )
                    )
                }
            }

            // Probe physical sub-cameras (deduplicated by focal length ratio)
            for (physId in physicalIds) {
                val physChars = try {
                    manager.getCameraCharacteristics(physId)
                } catch (_: Exception) {
                    continue
                }
                val physLens = buildSingleLens(
                    id = logicalId,
                    physicalId = physId,
                    chars = physChars,
                    isFront = isFront,
                    mainEquiv35 = mainEquiv35,
                    isLogical = false,
                    overrideZoomRatio = null,
                )
                // Avoid duplicating the main 1x lens
                val alreadyHasSimilar = result.any { kotlin.math.abs(it.zoomRatio - physLens.zoomRatio) < 0.25f }
                if (!alreadyHasSimilar && physLens.zoomRatio in 0.45f..11f) {
                    val key = "${physLens.isFrontFacing}_${physLens.displayLabel}"
                    if (seenKeys.add(key)) {
                        result.add(physLens)
                    }
                }
            }
        }

        // Fallback check: keep at least one lens if hardware returned empty
        return result.ifEmpty {
            cameras.firstOrNull()?.let { (id, chars) ->
                listOf(buildSingleLens(id, null, chars, isFront, mainEquiv35, isLogical = false, overrideZoomRatio = 1f))
            } ?: emptyList()
        }
    }

    private fun buildSingleLens(
        id: String,
        physicalId: String?,
        chars: CameraCharacteristics,
        isFront: Boolean,
        mainEquiv35: Int,
        isLogical: Boolean,
        overrideZoomRatio: Float?,
    ): HardwareLens {
        val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val focalMm = focalLengths?.firstOrNull() ?: 4.8f
        val equiv35 = computeEquiv35mm(chars)
        val rawRatio = overrideZoomRatio ?: (equiv35.toFloat() / mainEquiv35.toFloat()).coerceIn(0.45f, 10f)
        val cleanRatio = formatZoomStop(rawRatio)
        val aperture = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 1.8f

        val (bestSize, pixelArrayMp) = findMaxCaptureResolution(chars)
        val streamMp = (bestSize.width.toLong() * bestSize.height.toLong()) / 1_000_000f
        val effectiveMp = maxOf(streamMp, pixelArrayMp)
        val supports50Mp = effectiveMp >= 38f

        val lensType = when {
            isFront && cleanRatio < 0.85f -> LensType.FRONT_ULTRA_WIDE
            isFront -> LensType.FRONT_WIDE
            cleanRatio < 0.85f -> LensType.ULTRA_WIDE
            cleanRatio >= 1.75f -> LensType.TELEPHOTO
            else -> LensType.WIDE
        }

        val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true

        return HardwareLens(
            id = id,
            physicalCameraId = physicalId,
            isFrontFacing = isFront,
            lensType = lensType,
            displayLabel = "${formatRatio(cleanRatio)}×",
            zoomRatio = cleanRatio,
            focalLengthMm = focalMm,
            equiv35mm = equiv35,
            apertureFStop = aperture,
            sensorMegapixels = effectiveMp,
            maxCaptureSize = bestSize,
            supportsHighRes50Mp = supports50Mp,
            isLogicalCamera = isLogical,
            hasHardwareFlash = hasFlash,
        )
    }

    private fun augmentWithLogicalZoomStops(lenses: List<HardwareLens>, isFront: Boolean): List<HardwareLens> {
        if (lenses.isEmpty() || isFront) return lenses
        val main = lenses.firstOrNull { it.lensType == LensType.WIDE } ?: lenses.first()
        val augmented = lenses.toMutableList()

        // Offer a crisp 2× portrait-ready stop if no dedicated telephoto exists near 2x
        val has2x = augmented.any { it.zoomRatio in 1.75f..2.35f }
        if (!has2x) {
            augmented.add(
                main.copy(
                    lensType = LensType.TELEPHOTO,
                    displayLabel = "2×",
                    zoomRatio = 2.0f,
                    equiv35mm = (main.equiv35mm * 2f).roundToInt(),
                )
            )
        }
        return augmented
    }

    private fun computeEquiv35mm(chars: CameraCharacteristics): Int {
        val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return 24
        val physicalSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return 24
        val sensorDiag = hypot(physicalSize.width, physicalSize.height)
        if (sensorDiag <= 0.1f) return 24
        return (focal * (FULL_FRAME_DIAGONAL_MM / sensorDiag)).roundToInt().coerceIn(10, 240)
    }

    private fun findMaxCaptureResolution(chars: CameraCharacteristics): Pair<Size, Float> {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val candidates = mutableListOf<Size>()

        map?.getOutputSizes(ImageFormat.JPEG)?.let { candidates.addAll(it) }
        map?.getHighResolutionOutputSizes(ImageFormat.JPEG)?.let { candidates.addAll(it) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val maxResMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
            maxResMap?.getOutputSizes(ImageFormat.JPEG)?.let { candidates.addAll(it) }
            maxResMap?.getHighResolutionOutputSizes(ImageFormat.JPEG)?.let { candidates.addAll(it) }
        }

        val pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val pixelArrayMp = if (pixelArray != null) {
            (pixelArray.width.toLong() * pixelArray.height.toLong()) / 1_000_000f
        } else {
            12f
        }

        val bestSize = candidates.maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: pixelArray
            ?: Size(4000, 3000)

        return bestSize to pixelArrayMp
    }

    private fun formatZoomStop(raw: Float): Float = when {
        raw < 0.56f -> 0.5f
        raw < 0.68f -> 0.6f
        raw < 0.85f -> 0.8f
        raw < 1.25f -> 1.0f
        raw < 1.75f -> 1.5f
        raw < 2.4f -> 2.0f
        raw < 3.5f -> 3.0f
        raw < 4.5f -> 4.0f
        raw < 5.6f -> 5.0f
        else -> (raw * 2f).roundToInt() / 2f
    }

    private fun formatRatio(ratio: Float): String {
        return if (ratio % 1f == 0f) {
            ratio.toInt().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", ratio)
        }
    }
}
