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
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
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
import java.io.File
import java.util.concurrent.Executor

/**
 * One-shot Camera2 still in the sensor's maximum-resolution mode (API 31+). CameraX can't select
 * these sizes, so the caller must unbind CameraX first and rebind afterwards.
 */
object FullResCapture {

    private fun area(size: Size) = size.width.toLong() * size.height.toLong()

    /** The full-resolution JPEG size, or null when the standard mode already offers as much. */
    fun sizeFor(context: Context, cameraId: String): Size? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return runCatching {
            val manager = context.getSystemService(CameraManager::class.java)
            val chars = manager.getCameraCharacteristics(cameraId)
            val full = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
                ?.let { map ->
                    (map.getOutputSizes(ImageFormat.JPEG).orEmpty() +
                        map.getHighResolutionOutputSizes(ImageFormat.JPEG).orEmpty()).maxByOrNull(::area)
                } ?: return null
            val standardMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
            val standard = (standardMap.getOutputSizes(ImageFormat.JPEG).orEmpty() +
                standardMap.getHighResolutionOutputSizes(ImageFormat.JPEG).orEmpty()).maxOfOrNull(::area) ?: 0L
            full.takeIf { area(it) > standard * 6 / 5 }
        }.getOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.S)
    @SuppressLint("MissingPermission") // the viewfinder is only shown once CAMERA is granted
    suspend fun capture(
        context: Context,
        cameraId: String,
        size: Size,
        displayRotationDegrees: Int,
        flash: Boolean,
        exposureCompensation: Int,
    ): File {
        val manager = context.getSystemService(CameraManager::class.java)
        val chars = manager.getCameraCharacteristics(cameraId)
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
            return withTimeout(10_000) {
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

                val stillOutput = OutputConfiguration(reader.surface).apply {
                    addSensorPixelModeUsed(CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                }
                val configured = CompletableDeferred<CameraCaptureSession>()
                camera.createCaptureSession(
                    SessionConfiguration(
                        SessionConfiguration.SESSION_REGULAR,
                        listOf(OutputConfiguration(meter), stillOutput),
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
                session.setRepeatingRequest(preview.build(), null, handler)
                delay(900)
                session.stopRepeating()

                val still = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(reader.surface)
                    set(CaptureRequest.SENSOR_PIXEL_MODE, CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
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
