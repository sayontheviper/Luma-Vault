package com.example.model

import com.example.camera.ProcessingQueue
import com.example.camera.Scene
import kotlin.math.roundToInt
import android.net.Uri
import android.util.Size

/** Face lighting applied when the photo is taken. */
enum class LightingMode(val label: String, val title: String) {
    OFF("PHOTO", "Photo"),
    NATURAL("NATURAL", "Natural Light"),
    STUDIO("STUDIO", "Studio Light"),
    CONTOUR("CONTOUR", "Contour Light"),
    BEAUTY("BEAUTY", "Beauty"),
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
    MP_12("DEFAULT", 12.5f),
    MP_25("2×", 25.0f),
}

enum class PhotoProcessingProfile(val label: String, val subtitle: String) {
    NATURAL("Natural", "Balanced tone, minimal sharpening"),
    CRISP_25MP("Crisp", "Extra edge clarity & micro-contrast"),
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

enum class FilterCategory(val label: String, val about: String) {
    FAVORITES("★ Favourites", "The filters you have starred, all in one place"),
    CAMERA("Camera Replicas", "Colour in the manner of classic cameras and their film modes"),
    CINEMATIC("Cinematic", "Bold grades inspired by film scenes, for mood and drama"),
    SMARTPHONE("Smartphone Style", "Looks in the manner of flagship phone cameras"),
    INSTANT_FILM("Instant Film", "Snapshot looks: flash, night, daylight and portrait"),
    INSTANT("Instant Classics", "Vintage instant prints: faded, warm, sepia and mono"),
    LIGHT_LEAKS("Light Leaks", "Instant film with coloured light spilling in, by day or night"),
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
    /** Coloured light laid over parts of the picture. */
    val leaks: List<LightLeak> = emptyList(),
) {
    override fun equals(other: Any?): Boolean = other is CameraFilter && id == other.id
    override fun hashCode(): Int = id.hashCode()
}

/** Only the instant and light leak looks can be faded. */
val CameraFilter.canFade: Boolean
    get() = category == FilterCategory.INSTANT || category == FilterCategory.INSTANT_FILM ||
        category == FilterCategory.LIGHT_LEAKS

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
    /** Zoom ratio the camera's own glass already gives, for lenses listed as separate cameras. */
    val opticalBase: Float = 1f,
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
    val note: String? = null,
)

enum class ActivePanel {
    NONE,
    FRAMING,
    FILTERS,
    PALETTE,
    SETTINGS,
}

/** What "Check for updates" is showing. */
data class UpdateState(
    val message: String = "",
    val action: UpdateAction = UpdateAction.CHECK,
    val busy: Boolean = false,
)

enum class UpdateAction(val label: String) {
    CHECK("Check for updates"),
    DOWNLOAD("Download update"),
    INSTALL("Install update"),
}

data class CameraUiState(
    val isCameraReady: Boolean = false,
    val isCapturing: Boolean = false,
    /** Shots still being processed, newest first. */
    val processing: List<ProcessingQueue.Job> = emptyList(),
    /** Focal length of each vault photo, 0 if unrecorded; read when search is first opened. */
    val vaultFocals: Map<android.net.Uri, Int> = emptyMap(),
    /** Thumbnails across the vault grid, as last pinched. */
    val vaultColumns: Int = 5,
    /** Photos are being copied in from the phone. */
    val importing: Boolean = false,
    /** The one just imported, waiting to be opened in the editor. */
    val importedPhoto: CapturedPhoto? = null,
    /** The unfinished shot open in the gallery, if any. */
    val openedJob: Long? = null,
    val lighting: LightingMode = LightingMode.OFF,
    /** How much Beauty mode smooths the skin, 0 to 100. */
    val beautyStrength: Int = 50,
    val hdr: Boolean = false,
    /** The AI Scene switch, and the scene last made out in the viewfinder. */
    val aiScene: Boolean = true,
    val scene: Scene? = null,
    val isFrontCamera: Boolean = false,
    val mirrorFrontPhotos: Boolean = true,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val resolutionMode: ResolutionMode = ResolutionMode.MP_25,
    val processingProfile: PhotoProcessingProfile = PhotoProcessingProfile.CRISP_25MP,
    val flashMode: FlashModeOption = FlashModeOption.OFF,
    val gridStyle: GridOverlayStyle = GridOverlayStyle.THIRDS,
    val guideOrientation: Int = 0, // 0..3, mirrors the Triangle guide
    val spiral: SpiralGuide = SpiralGuide(),
    val showHorizonLevel: Boolean = true,
    val captureMegapixels: Float = 0f,
    val addWatermark: Boolean = false,
    val proMode: Boolean = false,
    val pro: ProSettings = ProSettings(),
    val proCapabilities: ProCapabilities = ProCapabilities(),
    val watermark: WatermarkConfig = WatermarkConfig(),
    val saveHeic: Boolean = false,
    val enableShutterHaptics: Boolean = true,
    val soundsEnabled: Boolean = true,
    val volumeShutter: Boolean = true,
    val burstDetail: Boolean = false,
    /** Lighter on the phone: see DeviceTier. */
    val economyMode: Boolean = false,
    /** Length of the long exposure in progress, if any. */
    val exposingSeconds: Float? = null,
    val update: UpdateState = UpdateState(),
    /** A newer build found on its own, to be offered in a popup. */
    val offeredBuild: Int? = null,
    val offeredVersion: String = "",
    val offeredMegabytes: Long = 0,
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
    val favoriteFilters: Set<String> = emptySet(),
    /** Photos taken or edited with each filter; the usual ones are listed first. */
    val filterUsage: Map<String, Int> = emptyMap(),
    /** What the newer build on offer brings. */
    val updateNotes: List<String> = emptyList(),
    val selectedFilter: CameraFilter = FilterCatalog.DEFAULT_FILTER,
    val filterIntensity: Float = 1f,
    /** 0 to 100, for the looks that can be faded. */
    val filterFade: Int = 0,
    val palette: ColorPalette = ColorPalette(),
    val focusPointX: Float = 0.5f, // normalized 0..1
    val focusPointY: Float = 0.44f, // normalized 0..1
    val showFocusReticle: Boolean = false,
    val activePanel: ActivePanel = ActivePanel.NONE,
    val lastCapturedPhoto: CapturedPhoto? = null,
    val vaultPhotos: List<CapturedPhoto> = emptyList(),
    val showGallery: Boolean = false,
    val selectedGalleryPhoto: CapturedPhoto? = null,
    val statusMessage: String? = null,
    val flashShutterPulse: Long = 0L,
) {
    /** How far the picture is zoomed past the chosen lens, by cropping. */
    val digitalZoom: Float
        get() = activeLens?.let { currentZoomRatio / it.zoomRatio } ?: 1f

    /** AI Scene keeps out of the way of any look or control chosen by hand. */
    val aiApplies: Boolean
        get() = aiScene && !economyMode && !proMode && lighting == LightingMode.OFF &&
            selectedFilter.id == FilterCatalog.DEFAULT_FILTER.id && palette.isNeutral

    val activeScene: Scene? get() = scene.takeIf { aiApplies }

    /** The 35mm-equivalent focal length of what the viewfinder shows now. */
    val focalEquivalent: Int
        get() = activeLens?.let { (it.equiv35mm * digitalZoom).roundToInt() } ?: 0

    /** The zoom ratios that tapping the main lens goes through: the lens itself, 28mm and 35mm. */
    fun mainLensStops(lens: HardwareLens): List<Float> {
        if (lens.isFrontFacing || lens.zoomRatio !in 0.9f..1.1f) return listOf(lens.zoomRatio)
        return listOf(lens.zoomRatio) + listOf(28, 35)
            .filter { it > lens.equiv35mm * 1.03f }
            .map { lens.zoomRatio * it / lens.equiv35mm }
            .filter { it <= maxZoomRatio }
    }

    val activeLensesForFacing: List<HardwareLens>
        get() = if (isFrontCamera) frontLenses else rearLenses

    val activeLensSupports50Mp: Boolean
        get() = activeLens?.supportsHighRes50Mp == true || (activeLens?.sensorMegapixels ?: 0f) >= 40f

    val effectiveOutputMpLabel: String
        get() {
            val lens = activeLens ?: return "—"
            return when (resolutionMode) {
                ResolutionMode.MP_12 -> if (captureMegapixels > 0f) {
                    String.format(java.util.Locale.US, "%.1f MP", captureMegapixels)
                } else {
                    "Default"
                }
                ResolutionMode.MP_25 -> if (captureMegapixels > 0f) {
                    String.format(java.util.Locale.US, "2× %.0f MP", captureMegapixels * 2f)
                } else {
                    "2×"
                }
            }
        }
}
