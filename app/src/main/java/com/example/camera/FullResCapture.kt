package com.example.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.Executor

/**
 * One-shot Camera2 still at 24MP or more, including the sensor's maximum-resolution mode on
 * API 31+. CameraX can't select these sizes, so the caller must unbind CameraX first and rebind afterwards.
 */
object FullResCapture {

    private const val ENOUGH = 24_000_000L
    private const val PREFERRED = 40_000_000L

    /** A large still to take with Camera2: [maxResolutionMode] is the sensor's unbinned mode. */
    data class Target(
        val openId: String,
        val physicalId: String?,
        val size: Size,
        val maxResolutionMode: Boolean,
    )

    fun area(size: Size) = size.width.toLong() * size.height.toLong()

    private fun sizes(map: StreamConfigurationMap?): List<Size> =
        if (map == null) {
            emptyList()
        } else {
            map.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty() +
                map.getHighResolutionOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        }

    /**
     * Null when CameraX can already deliver the large size itself, or when the phone offers
     * apps nothing of 24MP or more for this lens.
     */
    fun targetFor(context: Context, openId: String, physicalId: String?): Target? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return runCatching {
            val manager = context.getSystemService(CameraManager::class.java)
            val chars = manager.getCameraCharacteristics(physicalId ?: openId)
            val standard = sizes(chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP))
            val standardMax = standard.maxOfOrNull(::area) ?: 0L
            if (physicalId == null && standardMax >= ENOUGH) return null
            val unbinned = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                sizes(chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION))
            } else {
                emptyList()
            }
            // The smallest size from 40MP up: a 200MP frame would only waste memory
            val all = (standard + unbinned).filter { area(it) >= ENOUGH }
            val size = all.filter { area(it) >= PREFERRED }.minByOrNull(::area)
                ?: all.maxByOrNull(::area)
                ?: return null
            Target(openId, physicalId, size, maxResolutionMode = size !in standard)
        }.getOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.P)
    @SuppressLint("MissingPermission") // the viewfinder is only shown once CAMERA is granted
    suspend fun capture(
        context: Context,
        target: Target,
        displayRotationDegrees: Int,
        flash: Boolean,
        exposureCompensation: Int,
    ): File {
        val manager = context.getSystemService(CameraManager::class.java)
        val cameraId = target.openId
        val size = target.size
        val chars = manager.getCameraCharacteristics(target.physicalId ?: cameraId)
        val sensor = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val front = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        val jpegRotation = (sensor + (if (front) displayRotationDegrees else 360 - displayRotationDegrees)) % 360

        val thread = HandlerThread("luma-fullres").apply { start() }
        val handler = Handler(thread.looper)
        val executor = Executor { handler.post(it) }
        val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 1)
        val texture = SurfaceTexture(0).apply { setDefaultBufferSize(640, 480) }
        val meter = Surface(texture)
        var device: CameraDevice? = null
        try {
            return withTimeout(12_000) {
                val jpeg = CompletableDeferred<ByteArray>()
                reader.setOnImageAvailableListener({ source ->
                    source.acquireNextImage()?.use { image ->
                        val buffer = image.planes[0].buffer
                        jpeg.complete(ByteArray(buffer.remaining()).also { buffer.get(it) })
                    }
                }, handler)

                val opened = CompletableDeferred<CameraDevice>()
                delay(350) // let CameraX finish closing the camera
                manager.openCamera(cameraId, executor, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        device = camera
                        opened.complete(camera)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        opened.completeExceptionally(IllegalStateException("Camera disconnected"))
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        opened.completeExceptionally(IllegalStateException("Camera error $error"))
                    }
                })
                val camera = opened.await()

                val meterOutput = OutputConfiguration(meter)
                val stillOutput = OutputConfiguration(reader.surface)
                target.physicalId?.let {
                    meterOutput.setPhysicalCameraId(it)
                    stillOutput.setPhysicalCameraId(it)
                }
                if (target.maxResolutionMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    stillOutput.addSensorPixelModeUsed(CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                }
                val configured = CompletableDeferred<CameraCaptureSession>()
                camera.createCaptureSession(
                    SessionConfiguration(
                        SessionConfiguration.SESSION_REGULAR,
                        listOf(meterOutput, stillOutput),
                        executor,
                        object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(session: CameraCaptureSession) {
                                configured.complete(session)
                            }

                            override fun onConfigureFailed(session: CameraCaptureSession) {
                                configured.completeExceptionally(IllegalStateException("Full-res session refused"))
                            }
                        },
                    )
                )
                val session = configured.await()

                // Run a small stream briefly so exposure, focus and white balance settle
                val preview = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(meter)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureCompensation)
                }
                val settled = CompletableDeferred<Unit>()
                var frames = 0
                session.setRepeatingRequest(preview.build(), object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult,
                    ) {
                        val exposure = result.get(CaptureResult.CONTROL_AE_STATE)
                        val focus = result.get(CaptureResult.CONTROL_AF_STATE)
                        val exposed = exposure == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                            exposure == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
                        val focused = focus != CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN &&
                            focus != CaptureResult.CONTROL_AF_STATE_INACTIVE
                        if (++frames >= 6 && exposed && focused) settled.complete(Unit)
                    }
                }, handler)
                withTimeoutOrNull(900) { settled.await() }
                session.stopRepeating()

                val still = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(reader.surface)
                    if (target.maxResolutionMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        set(CaptureRequest.SENSOR_PIXEL_MODE, CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                    }
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureCompensation)
                    set(CaptureRequest.JPEG_ORIENTATION, jpegRotation)
                    set(CaptureRequest.JPEG_QUALITY, 96.toByte())
                    if (flash) {
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH)
                    }
                }
                session.capture(still.build(), null, handler)

                val bytes = jpeg.await()
                File.createTempFile("luma_raw_", ".jpg", context.cacheDir).apply { writeBytes(bytes) }
            }
        } finally {
            device?.close()
            reader.close()
            meter.release()
            texture.release()
            thread.quitSafely()
        }
    }
}
