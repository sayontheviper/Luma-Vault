package com.example.camera

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.util.Log
import android.os.Build
import android.util.Range
import android.util.Size
import android.view.Display
import android.view.Surface
import android.hardware.display.DisplayManager
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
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
import com.example.model.ResolutionMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Strictly photo-only CameraX 1.5.0 engine (zero VideoCapture).
 * Selects physical lenses, hands 24MP+ sensor modes to [FullResCapture], and handles
 * Always On torch, exposure compensation, and tap-to-focus.
 */
class CameraEngine(private val context: Context) {

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var imageCaptureUseCase: ImageCapture? = null
    private val captureExecutor = Executors.newSingleThreadExecutor()
    private val cameraMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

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
    private var fullResTarget: FullResCapture.Target? = null
    private val refusedTargets = mutableSetOf<FullResCapture.Target>()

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

        val displayRotation = context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0

        // 12MP / 25MP. High-resolution sizes are hidden by CameraX unless explicitly allowed.
        val strategy = when (if (physicalId != null) ResolutionMode.MP_12 else resolutionMode) {
            ResolutionMode.MP_12 -> ResolutionStrategy(
                Size(4000, 3000), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
            )
            ResolutionMode.MP_25 -> ResolutionStrategy(
                Size(5792, 4344), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
            )
        }
        val resolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(strategy)
            .setAllowedResolutionMode(
                if (resolutionMode == ResolutionMode.MP_12 || physicalId != null) {
                    ResolutionSelector.PREFER_CAPTURE_RATE_OVER_HIGHER_RESOLUTION
                } else {
                    ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE
                }
            )
            .build()

        val previewBuilder = Preview.Builder()
            .setTargetRotation(displayRotation)
        if (physicalId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Camera2Interop.Extender(previewBuilder)
                .setPhysicalCameraId(physicalId)
                .setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        captureRequest: CaptureRequest,
                        result: TotalCaptureResult,
                    ) {
                        frames?.complete(Unit)
                    }
                })
        }
        val preview = previewBuilder.build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val imageCaptureBuilder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(resolutionSelector)
            .setTargetRotation(displayRotation)
            .setJpegQuality(96)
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

        fullResTarget = if (resolutionMode == ResolutionMode.MP_25 && boundId != null) {
            FullResCapture.targetFor(context, boundId, physicalId)?.takeIf { it !in refusedTargets }
        } else {
            null
        }
        val delivered = fullResTarget?.size ?: imageCapture.resolutionInfo?.resolution
        val megapixels = delivered?.let { FullResCapture.area(it) / 1_000_000f } ?: 0f

        applyTorchState(flashMode, isFrontCamera)

        val expState = camera.cameraInfo.exposureState
        val expRange: Range<Int> = expState.exposureCompensationRange

        return BindTelemetry(
            minZoomRatio = minZoom * zoomBase,
            maxZoomRatio = maxZoom * zoomBase,
            captureMegapixels = megapixels,
            exposureMin = expRange.lower,
            exposureMax = expRange.upper,
            hasFlash = camera.cameraInfo.hasFlashUnit(),
        )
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

    fun setExposureCompensation(index: Int) {
        val camera = activeCamera ?: return
        val range = camera.cameraInfo.exposureState.exposureCompensationRange
        exposureIndex = index.coerceIn(range.lower, range.upper)
        camera.cameraControl.setExposureCompensationIndex(exposureIndex)
    }

    fun tapToFocus(previewView: PreviewView, x: Float, y: Float) {
        val camera = activeCamera ?: return
        val factory = previewView.meteringPointFactory
        val point = factory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB,
        )
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        camera.cameraControl.startFocusAndMetering(action)
    }

    suspend fun captureTempPhoto(): File = cameraMutex.withLock {
        captureFullResolution() ?: captureWithCameraX()
    }

    /** The big-sensor shot, or null to use the normal one. Only at the lens's own 1x. */
    private suspend fun captureFullResolution(): File? = withContext(Dispatchers.Main) {
        val target = fullResTarget
        val request = lastRequest
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || target == null || request == null ||
            abs(cameraZoom - 1f) > 0.05f
        ) {
            return@withContext null
        }
        val rotation = context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val zoom = cameraZoom * zoomBase
        val exposure = exposureIndex
        cameraProvider?.unbindAll()
        val file = try {
            FullResCapture.capture(
                context, target, rotation * 90,
                flash = request.flashMode == FlashModeOption.ON,
                exposureCompensation = exposure,
            )
        } catch (e: Exception) {
            Log.w("CameraEngine", "Full resolution refused", e)
            refusedTargets += target // don't retry on every shot
            delay(600)
            null
        }
        // Restart the viewfinder without holding up processing. This waits for the capture lock,
        // so it runs right after the file is handed over and before any further shot.
        scope.launch {
            cameraMutex.withLock {
                runCatching {
                    bind(lastRequest ?: request)
                    setZoomRatio(zoom)
                    setExposureCompensation(exposure)
                }.onFailure { Log.w("CameraEngine", "Viewfinder restart failed", it) }
            }
        }
        file
    }

    private suspend fun captureWithCameraX(): File {
        val capture = imageCaptureUseCase
            ?: throw IllegalStateException("Camera is not ready yet")

        val displayRotation = context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        capture.targetRotation = displayRotation

        val tempFile = File.createTempFile("luma_raw_", ".jpg", context.cacheDir)
        val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()

        return suspendCancellableCoroutine { cont ->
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
        try {
            activeCamera?.cameraControl?.enableTorch(false)
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
        scope.cancel()
        captureExecutor.shutdown()
    }
}
