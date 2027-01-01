package com.example.camera

import kotlin.math.roundToInt
import kotlin.math.abs
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.ColorSpaceTransform
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.util.Log
import android.os.Build
import android.util.Range
import android.util.Size
import android.view.Display
import android.view.OrientationEventListener
import android.view.Surface
import android.hardware.display.DisplayManager
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.model.FlashModeOption
import com.example.model.HardwareLens
import com.example.model.ProCapabilities
import com.example.model.ProSettings
import com.example.model.ResolutionMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Strictly photo-only CameraX 1.5.0 engine (zero VideoCapture).
 * Selects physical lenses, applies Pro manual controls, and handles
 * Always On torch, exposure compensation, and tap-to-focus.
 */
class CameraEngine(private val context: Context) {
    // Read each time, as it can be changed in Settings
    private val economy get() = DeviceTier.economy(context)
    private var meteredTransform: ColorSpaceTransform? = null
    private var calibration: Pair<Kelvin.Calibration?, Kelvin.Calibration?> = null to null

    private companion object {
        const val PREVIEW_MAX_EXPOSURE_NANOS = 66_666_666L // 1/15 s
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var imageCaptureUseCase: ImageCapture? = null
    private val captureExecutor = Executors.newSingleThreadExecutor()
    private val cameraMutex = Mutex()

    private data class BindRequest(
        val owner: LifecycleOwner,
        val previewView: PreviewView,
        val lens: HardwareLens?,
        val isFrontCamera: Boolean,
        val resolutionMode: ResolutionMode,
        val flashMode: FlashModeOption,
    )

    private var lastRequest: BindRequest? = null
    private var zoomBase = 1f
    private var cameraZoom = 1f
    private var exposureIndex = 0
    private var proSettings = ProSettings()
    private var proCapabilities = ProCapabilities()
    // What automatic exposure last chose, to start manual control from
    @Volatile private var meteredIso: Int? = null
    @Volatile private var meteredShutter: Long? = null
    // While a long exposure is being taken the manual settings must not change under it
    private var takingLongExposure = false

    // How the phone is being held. The screen stays portrait, so this comes from the motion sensor
    // and works even with auto-rotate switched off.
    @Volatile private var heldRotation: Int? = null
    private val turn = MutableStateFlow(0f)
    /** Degrees to turn the on-screen controls; keeps counting so that they take the short way. */
    val controlTurn = turn.asStateFlow()
    private val orientationListener = object : OrientationEventListener(context) {
        override fun onOrientationChanged(degrees: Int) {
            if (degrees == ORIENTATION_UNKNOWN) return // lying flat: keep the last answer
            val quarter = ((degrees + 45) / 90) % 4
            val offCentre = kotlin.math.abs((degrees - quarter * 90 + 540) % 360 - 180)
            // Near the diagonal, stay as before rather than flicker
            if (heldRotation != null && offCentre > 35) return
            heldRotation = when (quarter) {
                1 -> Surface.ROTATION_270
                2 -> Surface.ROTATION_180
                3 -> Surface.ROTATION_90
                else -> Surface.ROTATION_0
            }
            val upright = when (heldRotation) {
                Surface.ROTATION_90 -> 90f
                Surface.ROTATION_180 -> 180f
                Surface.ROTATION_270 -> -90f
                else -> 0f
            }
            turn.value += (((upright - turn.value) % 360f) + 540f) % 360f - 180f
        }
    }

    fun setOrientationTracking(on: Boolean) {
        if (on && orientationListener.canDetectOrientation()) orientationListener.enable()
        else orientationListener.disable()
    }

    private fun photoRotation(): Int = heldRotation
        ?: context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
        ?: Surface.ROTATION_0

    private val cameraManager: CameraManager?
        get() = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    data class BindTelemetry(
        val minZoomRatio: Float,
        val maxZoomRatio: Float,
        val exposureMin: Int,
        val exposureMax: Int,
        val hasFlash: Boolean,
        /** Size of the frames the app will receive from this lens. */
        val captureMegapixels: Float = 0f,
        /** The phone would not stream from the chosen physical lens, so zoom is used instead. */
        val physicalLensRefused: Boolean = false,
        val pro: ProCapabilities = ProCapabilities(),
    )

    suspend fun initialize(): ProcessCameraProvider {
        cameraProvider?.let { return it }
        return suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    val provider = future.get()
                    cameraProvider = provider
                    cont.resume(provider)
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                }
            }, ContextCompat.getMainExecutor(context))
        }
    }

    suspend fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        lens: HardwareLens?,
        isFrontCamera: Boolean,
        resolutionMode: ResolutionMode,
        flashMode: FlashModeOption,
    ): BindTelemetry = cameraMutex.withLock {
        val request = BindRequest(lifecycleOwner, previewView, lens, isFrontCamera, resolutionMode, flashMode)
        lastRequest = request
        exposureIndex = 0
        bind(request)
    }

    private suspend fun bind(request: BindRequest): BindTelemetry {
        val wantsPhysical = request.lens?.physicalCameraId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        if (wantsPhysical) {
            val frames = CompletableDeferred<Unit>()
            val bound = try {
                bindUseCases(request, request.lens?.physicalCameraId, frames)
            } catch (e: Exception) {
                Log.w("CameraEngine", "Physical lens refused", e)
                null
            }
            // A refused stream often fails only later, without an exception: wait for a real frame
            if (bound != null && withTimeoutOrNull(2500) { frames.await() } != null) return bound
            return bindUseCases(request, null, null).copy(physicalLensRefused = true)
        }
        return bindUseCases(request, null, null)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private suspend fun bindUseCases(
        request: BindRequest,
        physicalId: String?,
        frames: CompletableDeferred<Unit>?,
    ): BindTelemetry {
        val lifecycleOwner = request.owner
        val previewView = request.previewView
        val lens = request.lens
        val isFrontCamera = request.isFrontCamera
        val resolutionMode = request.resolutionMode
        val flashMode = request.flashMode

        val provider = initialize()
        provider.unbindAll()
        meteredTransform = null // belongs to the lens that was open

        val displayRotation = context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0

        // Always the camera's default size; the 2x option enlarges it afterwards
        val resolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(Size(4000, 3000), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
            )
            .build()

        val previewBuilder = Preview.Builder()
            // The same 4:3 shape as the photo, so nothing appears in one that wasn't in the other
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .build()
            )
            .setTargetRotation(displayRotation)
        val previewExtender = Camera2Interop.Extender(previewBuilder)
        if (physicalId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            previewExtender.setPhysicalCameraId(physicalId)
        }
        previewExtender.setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                captureRequest: CaptureRequest,
                result: TotalCaptureResult,
            ) {
                frames?.complete(Unit)
                // The camera's own colour matrix, kept for setting white balance by hand
                if (result.get(CaptureResult.CONTROL_AWB_MODE) != CaptureRequest.CONTROL_AWB_MODE_OFF) {
                    result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)?.let {
                        val first = meteredTransform == null
                        meteredTransform = it
                        // A temperature chosen before the camera had reported is applied now
                        if (first && proSettings.whiteBalanceKelvin != null) {
                            ContextCompat.getMainExecutor(context).execute { applyProSettings() }
                        }
                    }
                }
                if (result.get(CaptureResult.CONTROL_AE_MODE) != CaptureRequest.CONTROL_AE_MODE_OFF) {
                    result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { meteredIso = it }
                    result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { meteredShutter = it }
                }
            }
        })
        if (physicalId == null) smoothestPreviewRate(lens)?.let {
            previewExtender.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it)
        }
        val preview = previewBuilder.build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val imageCaptureBuilder = ImageCapture.Builder()
            // Takes the frame straight away instead of waiting for the camera to settle first
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(resolutionSelector)
            .setTargetRotation(displayRotation)
            .setJpegQuality(100)
            .setFlashMode(toCameraXFlashMode(flashMode))

        // Apply optical quality defaults
        Camera2Interop.Extender(imageCaptureBuilder).apply {
            setCaptureRequestOption(
                CaptureRequest.EDGE_MODE,
                CaptureRequest.EDGE_MODE_HIGH_QUALITY,
            )
            setCaptureRequestOption(
                CaptureRequest.NOISE_REDUCTION_MODE,
                CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY,
            )
            setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY,
            )
        }

        if (physicalId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Camera2Interop.Extender(imageCaptureBuilder).setPhysicalCameraId(physicalId)
        }

        val imageCapture = imageCaptureBuilder.build()

        val selector = buildCameraSelector(lens, isFrontCamera)

        val camera = if (physicalId != null) {
            // No silent fallback here: bind() handles a refusal
            provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
        } else try {
            provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
        } catch (_: Exception) {
            // Fallback to default facing selector if specific cameraId binding isn't allowed
            val fallback = if (isFrontCamera) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }
            provider.bindToLifecycle(lifecycleOwner, fallback, preview, imageCapture)
        }

        activeCamera = camera
        previewUseCase = preview
        imageCaptureUseCase = imageCapture
        // The selected lens already magnifies by zoomBase; only the rest is digital zoom
        val boundId = runCatching { Camera2CameraInfo.from(camera.cameraInfo).cameraId }.getOrNull()
        zoomBase = when {
            lens == null -> 1f
            physicalId != null -> lens.zoomRatio
            lens.physicalCameraId == null && boundId == lens.id -> lens.opticalBase
            else -> 1f
        }
        val zoomState = camera.cameraInfo.zoomState.value
        val minZoom = zoomState?.minZoomRatio ?: 1f
        val maxZoom = zoomState?.maxZoomRatio ?: 8f
        cameraZoom = ((lens?.zoomRatio ?: 1f) / zoomBase).coerceIn(minZoom, maxZoom)
        camera.cameraControl.setZoomRatio(cameraZoom)

        val megapixels = imageCapture.resolutionInfo?.resolution
            ?.let { it.width.toLong() * it.height / 1_000_000f } ?: 0f

        proCapabilities = readProCapabilities(physicalId ?: boundId)
        applyProSettings()

        applyTorchState(flashMode, isFrontCamera)

        val expState = camera.cameraInfo.exposureState
        val expRange: Range<Int> = expState.exposureCompensationRange

        return BindTelemetry(
            minZoomRatio = minZoom * zoomBase,
            maxZoomRatio = maxZoom * zoomBase,
            captureMegapixels = megapixels,
            pro = proCapabilities,
            exposureMin = expRange.lower,
            exposureMax = expRange.upper,
            hasFlash = camera.cameraInfo.hasFlashUnit(),
        )
    }

    /**
     * 60 frames a second where the camera offers it, choosing the range that may slow down the
     * most in dim light so that the picture doesn't darken.
     */
    private fun smoothestPreviewRate(lens: HardwareLens?): Range<Int>? {
        val id = lens?.id ?: return null
        return runCatching {
            val ranges = cameraManager?.getCameraCharacteristics(id)
                ?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            if (economy) {
                // An even 30, which shows each frame for exactly two refreshes of a 60 Hz screen
                ranges?.filter { it.upper == 30 && it.lower <= 24 }?.maxByOrNull { it.lower }
            } else {
                ranges?.filter { it.upper == 60 }?.minByOrNull { it.lower }
            }
        }.getOrNull()
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildCameraSelector(lens: HardwareLens?, isFrontCamera: Boolean): CameraSelector {
        val targetFacing = if (isFrontCamera) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        return if (lens != null && (lens.physicalCameraId != null || !lens.isLogicalCamera)) {
            CameraSelector.Builder()
                .requireLensFacing(targetFacing)
                .addCameraFilter { infos ->
                    val exact = infos.filter { info ->
                        try {
                            Camera2CameraInfo.from(info).cameraId == lens.id
                        } catch (_: Exception) {
                            false
                        }
                    }
                    exact.ifEmpty { infos }
                }
                .build()
        } else {
            CameraSelector.Builder().requireLensFacing(targetFacing).build()
        }
    }

    fun setFlashMode(mode: FlashModeOption, isFrontCamera: Boolean) {
        lastRequest = lastRequest?.copy(flashMode = mode)
        imageCaptureUseCase?.flashMode = toCameraXFlashMode(mode)
        applyTorchState(mode, isFrontCamera)
    }

    private fun applyTorchState(flashMode: FlashModeOption, isFrontCamera: Boolean) {
        val camera = activeCamera ?: return
        if (!camera.cameraInfo.hasFlashUnit()) return
        camera.cameraControl.enableTorch(!isFrontCamera && flashMode == FlashModeOption.ALWAYS_ON)
    }

    fun setZoomRatio(ratio: Float) {
        val camera = activeCamera ?: return
        val zoomState = camera.cameraInfo.zoomState.value
        val minZ = zoomState?.minZoomRatio ?: 1f
        val maxZ = zoomState?.maxZoomRatio ?: 8f
        cameraZoom = (ratio / zoomBase).coerceIn(minZ, maxZ)
        camera.cameraControl.setZoomRatio(cameraZoom)
    }

    /** The sensor's colour calibration under its first or second reference light, if it says. */
    private fun readCalibration(chars: CameraCharacteristics, which: Int): Kelvin.Calibration? = runCatching {
        val light: Int? = if (which == 1) {
            chars.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1)
        } else {
            chars.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2)?.toInt()
        }
        val colour = chars.get(
            if (which == 1) CameraCharacteristics.SENSOR_COLOR_TRANSFORM1 else CameraCharacteristics.SENSOR_COLOR_TRANSFORM2
        )!!
        val unit = chars.get(
            if (which == 1) CameraCharacteristics.SENSOR_CALIBRATION_TRANSFORM1 else CameraCharacteristics.SENSOR_CALIBRATION_TRANSFORM2
        )
        val temperature = when (light) {
            17, 3 -> 2856 // standard light A, tungsten
            23 -> 5000 // D50
            20, 1, 4 -> 5500 // D55, daylight, flash
            21 -> 6504 // D65
            22 -> 7500 // D75
            2, 14 -> 4200 // fluorescent
            else -> return@runCatching null
        }
        fun ColorSpaceTransform.at(row: Int, column: Int) = getElement(column, row).toDouble()
        // Per-unit calibration applied after the reference matrix
        val matrix = DoubleArray(9) { i ->
            val row = i / 3
            val column = i % 3
            if (unit == null) colour.at(row, column)
            else (0..2).sumOf { unit.at(row, it) * colour.at(it, column) }
        }
        Kelvin.Calibration(temperature, matrix)
    }.getOrNull()

    private fun readProCapabilities(cameraId: String?): ProCapabilities {
        val chars = cameraId?.let { id -> runCatching { cameraManager?.getCameraCharacteristics(id) }.getOrNull() }
            ?: return ProCapabilities()
        val manualSensor = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
        val iso = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val time = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val canFocus = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
            ?.contains(CameraCharacteristics.CONTROL_AF_MODE_OFF) == true
        calibration = readCalibration(chars, 1) to readCalibration(chars, 2)
        val manualColour = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING) == true &&
            chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)
                ?.contains(CameraCharacteristics.CONTROL_AWB_MODE_OFF) == true
        return ProCapabilities(
            manualKelvin = manualColour,
            iso = if (manualSensor && iso != null) iso.lower..iso.upper else null,
            shutterNanos = if (manualSensor && time != null) time.lower..time.upper else null,
            minFocusDiopters = if (canFocus) {
                chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
            } else {
                0f
            },
            whiteBalanceModes = chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)
                ?.filter { it != CameraCharacteristics.CONTROL_AWB_MODE_OFF }.orEmpty(),
        )
    }

    fun setProSettings(settings: ProSettings) {
        proSettings = settings
        if (!takingLongExposure) applyProSettings()
    }

    /** Shutter time of the next photo when it is too slow for the viewfinder, otherwise null. */
    fun longExposureNanos(): Long? {
        val range = proCapabilities.shutterNanos ?: return null
        if (!proSettings.manualExposure || !proCapabilities.manualExposure) return null
        return (proSettings.shutterNanos ?: meteredShutter)
            ?.coerceIn(range.first, range.last)
            ?.takeIf { it > PREVIEW_MAX_EXPOSURE_NANOS }
    }

    /**
     * Unsupported or automatic values are left out. The viewfinder cannot run slower than
     * [PREVIEW_MAX_EXPOSURE_NANOS] without stalling, so unless [fullExposure] is set a slow
     * shutter is shortened and ISO raised to keep about the same brightness.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun applyProSettings(fullExposure: Boolean = false) {
        val camera = activeCamera ?: return
        val caps = proCapabilities
        val settings = proSettings
        val options = CaptureRequestOptions.Builder()
        val isoRange = caps.iso
        val timeRange = caps.shutterNanos
        if (settings.manualExposure && isoRange != null && timeRange != null) {
            val iso = (settings.iso ?: meteredIso ?: 100).coerceIn(isoRange.first, isoRange.last)
            val time = (settings.shutterNanos ?: meteredShutter ?: 16_666_666L)
                .coerceIn(timeRange.first, timeRange.last)
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            val shownTime = if (fullExposure) time
            else time.coerceAtMost(maxOf(PREVIEW_MAX_EXPOSURE_NANOS, timeRange.first))
            val shownIso = (iso * (time.toDouble() / shownTime))
                .coerceAtMost(isoRange.last.toDouble()).toInt()
            options.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, shownIso)
            options.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, shownTime)
        }
        val focus = settings.focusDiopters
        if (focus != null && caps.minFocusDiopters > 0f) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            options.setCaptureRequestOption(
                CaptureRequest.LENS_FOCUS_DISTANCE, focus.coerceIn(0f, caps.minFocusDiopters),
            )
        }
        settings.whiteBalanceKelvin?.let { kelvin ->
            val transform = meteredTransform
            if (caps.manualKelvin && transform != null) {
                val gains = Kelvin.gains(kelvin, calibration.first, calibration.second)
                options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
                options.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX,
                )
                options.setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_TRANSFORM, transform)
                options.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_GAINS, RggbChannelVector(gains[0], gains[1], gains[1], gains[2]),
                )
            } else {
                caps.whiteBalanceModes.filter { presetKelvin(it) != null }
                    .minByOrNull { abs(presetKelvin(it)!! - kelvin) }
                    ?.let { options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, it) }
            }
        }
        Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(options.build())
    }

    fun setExposureCompensation(index: Int) {
        val camera = activeCamera ?: return
        val range = camera.cameraInfo.exposureState.exposureCompensationRange
        exposureIndex = index.coerceIn(range.lower, range.upper)
        camera.cameraControl.setExposureCompensationIndex(exposureIndex)
    }

    fun tapToFocus(previewView: PreviewView, x: Float, y: Float, onFocused: () -> Unit) {
        val camera = activeCamera ?: return
        val factory = previewView.meteringPointFactory
        val point = factory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB,
        )
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        val focusing = camera.cameraControl.startFocusAndMetering(action)
        focusing.addListener(
            {
                // Cancelled by a newer tap, or a lens that can't focus: stay quiet
                if (runCatching { focusing.get().isFocusSuccessful }.getOrDefault(false)) onFocused()
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    suspend fun captureTempPhoto(): File = cameraMutex.withLock {
        val rotation = photoRotation()
        val exposure = longExposureNanos() ?: return@withLock captureWithCameraX(rotation)
        takingLongExposure = true
        try {
            applyProSettings(fullExposure = true)
            // Frames already queued can each take as long as the photo itself
            withTimeoutOrNull(exposure / 1_000_000L * 8 + 15_000L) { captureWithCameraX(rotation) }
                ?: throw IllegalStateException("The camera didn't finish the long exposure")
        } finally {
            takingLongExposure = false
            applyProSettings()
        }
    }

    /** [count] frames in quick succession. If a later one fails, the earlier ones are still used. */
    suspend fun captureBurst(count: Int): List<File> = cameraMutex.withLock {
        val rotation = photoRotation()
        val files = mutableListOf(captureWithCameraX(rotation))
        for (i in 1 until count) {
            files += try {
                captureWithCameraX(rotation)
            } catch (e: CancellationException) {
                files.forEach { it.delete() }
                throw e
            } catch (e: Exception) {
                Log.w("CameraEngine", "Burst frame failed", e)
                break
            }
        }
        files
    }

    /**
     * A normally exposed frame, then a darker and a brighter one for HDR. Only the first comes back
     * if the lens can't change its exposure.
     */
    suspend fun captureBracket(): List<File> = cameraMutex.withLock {
        val rotation = photoRotation()
        val camera = activeCamera ?: throw IllegalStateException("Camera is not ready yet")
        val exposure = camera.cameraInfo.exposureState
        val range = exposure.exposureCompensationRange
        val step = exposure.exposureCompensationStep.toFloat()
        val others = if (exposure.isExposureCompensationSupported && step > 0f) {
            HDR_STOPS.map { (exposureIndex + (it / step).roundToInt()).coerceIn(range.lower, range.upper) }
                .filter { it != exposureIndex }
        } else {
            emptyList()
        }
        val files = mutableListOf(captureWithCameraX(rotation))
        try {
            for (index in others) {
                // Returns once the camera has settled on the new exposure
                withTimeoutOrNull(1500) { expose(camera, index) }
                files += captureWithCameraX(rotation)
            }
        } catch (e: CancellationException) {
            files.forEach { it.delete() }
            throw e
        } catch (e: Exception) {
            Log.w("CameraEngine", "HDR frame failed", e)
        } finally {
            camera.cameraControl.setExposureCompensationIndex(exposureIndex)
        }
        files
    }

    private suspend fun expose(camera: Camera, index: Int): Unit = suspendCancellableCoroutine { cont ->
        val done = camera.cameraControl.setExposureCompensationIndex(index)
        done.addListener({ cont.resume(Unit) }, ContextCompat.getMainExecutor(context))
    }

    private suspend fun captureWithCameraX(rotation: Int): File {
        val capture = imageCaptureUseCase
            ?: throw IllegalStateException("Camera is not ready yet")

        capture.targetRotation = rotation

        val tempFile = File.createTempFile("luma_raw_", ".jpg", context.cacheDir)
        val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()

        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { tempFile.delete() }
            capture.takePicture(
                outputOptions,
                captureExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        cont.resume(tempFile)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        tempFile.delete()
                        cont.resumeWithException(exception)
                    }
                },
            )
        }
    }

    private fun toCameraXFlashMode(option: FlashModeOption): Int = when (option) {
        FlashModeOption.OFF -> ImageCapture.FLASH_MODE_OFF
        FlashModeOption.AUTO -> ImageCapture.FLASH_MODE_AUTO
        FlashModeOption.ON -> ImageCapture.FLASH_MODE_ON
        FlashModeOption.ALWAYS_ON -> ImageCapture.FLASH_MODE_OFF // Torch stays continuously lit
    }

    fun release() {
        orientationListener.disable()
        try {
            activeCamera?.cameraControl?.enableTorch(false)
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
        captureExecutor.shutdown()
    }
}

/** How far below and above the metered exposure the HDR frames are taken. */
private val HDR_STOPS = listOf(-2f, 1.5f)

/** The colour temperature a camera's white balance preset is meant for. */
fun presetKelvin(mode: Int): Int? = when (mode) {
    CameraCharacteristics.CONTROL_AWB_MODE_INCANDESCENT -> 2850
    CameraCharacteristics.CONTROL_AWB_MODE_WARM_FLUORESCENT -> 3000
    CameraCharacteristics.CONTROL_AWB_MODE_FLUORESCENT -> 4200
    CameraCharacteristics.CONTROL_AWB_MODE_DAYLIGHT -> 5500
    CameraCharacteristics.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> 6500
    CameraCharacteristics.CONTROL_AWB_MODE_SHADE -> 7500
    CameraCharacteristics.CONTROL_AWB_MODE_TWILIGHT -> 12000
    else -> null
}
