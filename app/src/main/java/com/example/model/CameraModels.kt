package com.example.model

import android.net.Uri
import android.util.Size

enum class CameraMode(val label: String) {
    PHOTO("PHOTO"),
    PORTRAIT("PORTRAIT"),
}

enum class AspectRatioOption(val label: String, val subtitle: String, val ratioWidth: Float, val ratioHeight: Float) {
    RATIO_4_3("4:3", "Sensor", 3f, 4f),
    RATIO_3_2("3:2", "35mm", 2f, 3f),
    RATIO_4_5("4:5", "Social", 4f, 5f),
    RATIO_1_1("1:1", "Square", 1f, 1f),
    RATIO_16_9("16:9", "Wide", 9f, 16f),
    RATIO_21_9("21:9", "Cinema", 9f, 21f),
    FULL("FULL", "Display", 0f, 0f),
}

enum class FlashModeOption(val label: String) {
    OFF("OFF"),
    AUTO("AUTO"),
    ON("ON"),
    ALWAYS_ON("TORCH"),
}

enum class ResolutionMode(val label: String, val targetMegapixels: Float) {
    MP_12("12MP", 12.0f),
    MP_25("25MP", 25.0f),
    MAX("MAX", 0f),
}

enum class PhotoProcessingProfile(val label: String, val subtitle: String) {
    NATURAL("Natural", "Balanced tone, minimal sharpening"),
    CRISP_25MP("Crisp 25MP", "Supersampled edge clarity & micro-contrast"),
    VIVID("Vivid", "Rich vibrance & punchy dynamic range"),
    FILM("Film", "Lifted matte shadows & organic warmth"),
}

enum class GridOverlayStyle(val label: String, val subtitle: String) {
    OFF("Off", "Clean"),
    THIRDS("3×3", "Thirds"),
    FOUR_BY_FOUR("4×4", "Square"),
    GOLDEN("Golden", "Phi 1.618"),
    SPIRAL("Spiral", "Fibonacci"),
    TRIANGLE("Triangle", "Diagonal"),
    CROSSHAIR("Center", "Crosshair"),
}

enum class BokehStyle(val label: String, val description: String) {
    NATURAL("Natural", "Smooth circular optical disc"),
    CREAMY("Creamy", "Velvet painterly falloff"),
    SWIRLY("Swirly", "Petzval curved swirl highlights"),
    HEXAGON("Hexagon", "6-blade cinema aperture"),
    ANAMORPHIC("Anamorphic", "Oval horizontal widescreen"),
    STARBURST("Starburst", "Crisp specular star diffraction"),
}

enum class FilterCategory(val label: String) {
    CAMERA("Camera Replicas"),
    CINEMATIC("Cinematic"),
    SMARTPHONE("Smartphone Style"),
    INSTANT_FILM("Instant Film"),
    INSTANT("Instant Classics"),
}

data class CameraFilter(
    val id: String,
    val name: String,
    val category: FilterCategory,
    /** 20-element android.graphics.ColorMatrix array for preview & capture fidelity. */
    val colorMatrix: FloatArray,
    val swatchStartHex: Long,
    val swatchEndHex: Long,
    val grainAmount: Float = 0f,
    val grainSize: Float = 0.25f,
    /** Negative darkens the corners, 0 is off. */
    val vignetteAmount: Float = 0f,
    val vignetteMidpoint: Float = 0.5f,
    val vignetteFeather: Float = 0.5f,
) {
    override fun equals(other: Any?): Boolean = other is CameraFilter && id == other.id
    override fun hashCode(): Int = id.hashCode()
}

data class PortraitConfig(
    val bokehStyle: BokehStyle = BokehStyle.NATURAL,
    val apertureFStop: Float = 2.0f, // f/1.0 (strongest) .. f/16.0 (sharp)
    val focusZoneRadius: Float = 0.28f, // 0.14 .. 0.55
    val edgeFeather: Float = 0.55f, // 0.15 .. 1.0
    val highlightBoost: Float = 0.45f, // 0.0 .. 1.0
    val subjectClarity: Float = 0.30f, // 0.0 .. 1.0
    val vignetteStrength: Float = 0.22f, // 0.0 .. 0.85
)

enum class LensType(val shortName: String) {
    ULTRA_WIDE("UW"),
    WIDE("W"),
    TELEPHOTO("T"),
    FRONT_WIDE("W"),
    FRONT_ULTRA_WIDE("UW"),
}

data class HardwareLens(
    val id: String,
    val physicalCameraId: String?,
    val isFrontFacing: Boolean,
    val lensType: LensType,
    val displayLabel: String, // e.g. "0.6×", "1×", "2×", "3×"
    val zoomRatio: Float, // relative to main 1x lens
    val focalLengthMm: Float,
    val equiv35mm: Int,
    val apertureFStop: Float,
    val sensorMegapixels: Float,
    val maxCaptureSize: Size,
    val supportsHighRes50Mp: Boolean,
    val isLogicalCamera: Boolean,
    val hasHardwareFlash: Boolean,
    /** Set for a separate (non-logical) camera, which must not be digitally zoomed to its ratio. */
    val bindZoomOverride: Float? = null,
) {
    val bindZoomRatio: Float get() = bindZoomOverride ?: zoomRatio
}

data class AuraLightHardwareInfo(
    val isVivoOrIqooDevice: Boolean = false,
    val hasHardwareAuraLight: Boolean = false,
    val hasVariableTorchStrength: Boolean = false,
    val maxTorchStrengthLevel: Int = 1,
    val defaultTorchStrengthLevel: Int = 1,
    val detectedVendorKeys: List<String> = emptyList(),
    val deviceSummary: String = "Standard Flash Hardware",
)

data class AuraLightState(
    val hardwareInfo: AuraLightHardwareInfo = AuraLightHardwareInfo(),
    val isEnabled: Boolean = false,
    val alwaysOn: Boolean = false,
    val brightness: Float = 0.80f, // 0.15 .. 1.0
    val kelvinTemperature: Int = 3600, // 2700K Warm .. 7000K Cool
    val useScreenFillRing: Boolean = false,
)

data class CapturedPhoto(
    val uri: Uri,
    val displayName: String,
    val dateAddedSec: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val megapixelsLabel: String,
    val exifSummary: String,
)

enum class ActivePanel {
    NONE,
    FRAMING,
    FILTERS,
    PORTRAIT,
    AURA_LIGHT,
    SETTINGS,
}

data class CameraUiState(
    val isCameraReady: Boolean = false,
    val isCapturing: Boolean = false,
    val isProcessing: Boolean = false,
    val mode: CameraMode = CameraMode.PHOTO,
    val isFrontCamera: Boolean = false,
    val mirrorFrontPhotos: Boolean = true,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val resolutionMode: ResolutionMode = ResolutionMode.MP_25,
    val processingProfile: PhotoProcessingProfile = PhotoProcessingProfile.CRISP_25MP,
    val flashMode: FlashModeOption = FlashModeOption.OFF,
    val gridStyle: GridOverlayStyle = GridOverlayStyle.THIRDS,
    val guideOrientation: Int = 0, // 0..3 quadrant rotation/flip for Spiral & Triangle guides
    val showHorizonLevel: Boolean = true,
    val addWatermark: Boolean = false,
    val enableShutterHaptics: Boolean = true,
    val exposureCompensationIndex: Int = 0,
    val exposureRangeMin: Int = -6,
    val exposureRangeMax: Int = 6,
    val currentZoomRatio: Float = 1f,
    val minZoomRatio: Float = 1f,
    val maxZoomRatio: Float = 10f,
    val rearLenses: List<HardwareLens> = emptyList(),
    val frontLenses: List<HardwareLens> = emptyList(),
    val activeLens: HardwareLens? = null,
    val selectedCategory: FilterCategory = FilterCategory.CAMERA,
    val selectedFilter: CameraFilter = FilterCatalog.DEFAULT_FILTER,
    val filterIntensity: Float = 1f,
    val palette: ColorPalette = ColorPalette(),
    val portraitConfig: PortraitConfig = PortraitConfig(),
    val focusPointX: Float = 0.5f, // normalized 0..1
    val focusPointY: Float = 0.44f, // normalized 0..1
    val showFocusReticle: Boolean = false,
    val auraLight: AuraLightState = AuraLightState(),
    val activePanel: ActivePanel = ActivePanel.NONE,
    val lastCapturedPhoto: CapturedPhoto? = null,
    val vaultPhotos: List<CapturedPhoto> = emptyList(),
    val showGallery: Boolean = false,
    val selectedGalleryPhoto: CapturedPhoto? = null,
    val statusMessage: String? = null,
    val flashShutterPulse: Long = 0L,
    val rollAngleDegrees: Float = 0f,
) {
    val activeLensesForFacing: List<HardwareLens>
        get() = if (isFrontCamera) frontLenses else rearLenses

    val activeLensSupports50Mp: Boolean
        get() = activeLens?.supportsHighRes50Mp == true || (activeLens?.sensorMegapixels ?: 0f) >= 40f

    val effectiveOutputMpLabel: String
        get() {
            val lens = activeLens ?: return "—"
            return when (resolutionMode) {
                ResolutionMode.MP_12 -> "12 MP"
                ResolutionMode.MP_25 -> {
                    if (lens.supportsHighRes50Mp) "25 MP·SS"
                    else if (lens.sensorMegapixels >= 24f) "25 MP"
                    else "25 MP·HD"
                }
                ResolutionMode.MAX -> "${lens.sensorMegapixels.toInt().coerceAtLeast(1)} MP"
            }
        }
}
