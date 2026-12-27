package com.example.camera

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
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
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Strictly photo-only CameraX 1.5.0 engine (zero VideoCapture).
 * Supports real hardware lens switching, 50MP high-resolution capture pixel mode on API 31+,
 * Always On torch, exposure compensation, and tap-to-focus.
 */
class CameraEngine(private val context: Context) {

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var imageCaptureUseCase: ImageCapture? = null
    private val captureExecutor = Executors.newSingleThreadExecutor()

    private val cameraManager: CameraManager?
        get() = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    data class BindTelemetry(
        val minZoomRatio: Float,
        val maxZoomRatio: Float,
        val exposureMin: Int,
        val exposureMax: Int,
        val hasFlash: Boolean,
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

    @OptIn(ExperimentalCamera2Interop::class)
    suspend fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        lens: HardwareLens?,
        isFrontCamera: Boolean,
        resolutionMode: ResolutionMode,
        flashMode: FlashModeOption,
    ): BindTelemetry {
        val provider = initialize()
        provider.unbindAll()

        val displayRotation = context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0

        // 12MP / 25MP. High-resolution sizes are hidden by CameraX unless explicitly allowed.
        val strategy = when (resolutionMode) {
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
                if (resolutionMode == ResolutionMode.MP_12) {
                    ResolutionSelector.PREFER_CAPTURE_RATE_OVER_HIGHER_RESOLUTION
                } else {
                    ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE
                }
            )
            .build()

        val preview = Preview.Builder()
            .setTargetRotation(displayRotation)
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val imageCaptureBuilder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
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

        val imageCapture = imageCaptureBuilder.build()

        val selector = buildCameraSelector(lens, isFrontCamera)

        val camera = try {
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
        // Apply hardware zoom ratio matching the selected physical/logical lens
        val zoomState = camera.cameraInfo.zoomState.value
        val minZoom = zoomState?.minZoomRatio ?: 1f
        val maxZoom = zoomState?.maxZoomRatio ?: 8f
        if (lens != null) {
            camera.cameraControl.setZoomRatio(lens.zoomRatio.coerceIn(minZoom, maxZoom))
        }

        applyTorchState(flashMode, isFrontCamera)

        val expState = camera.cameraInfo.exposureState
        val expRange: Range<Int> = expState.exposureCompensationRange

        return BindTelemetry(
            minZoomRatio = minZoom,
            maxZoomRatio = maxZoom,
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
        return if (lens != null && !lens.isLogicalCamera && lens.physicalCameraId == null) {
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
        camera.cameraControl.setZoomRatio(ratio.coerceIn(minZ, maxZ))
    }

    fun setExposureCompensation(index: Int) {
        val camera = activeCamera ?: return
        val range = camera.cameraInfo.exposureState.exposureCompensationRange
        camera.cameraControl.setExposureCompensationIndex(index.coerceIn(range.lower, range.upper))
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

    suspend fun captureTempPhoto(): File {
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
        captureExecutor.shutdown()
    }
}
