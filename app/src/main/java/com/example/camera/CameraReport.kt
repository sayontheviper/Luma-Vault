package com.example.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.camera.lifecycle.ProcessCameraProvider

/**
 * A text listing of the cameras this phone admits to, for working out why a lens is missing.
 * Some phones answer for cameras that they leave off their list, so numbers beyond it are tried too.
 */
object CameraReport {

    private const val HIGHEST_TRIED = 127

    fun build(context: Context): String {
        val manager = context.getSystemService(CameraManager::class.java)
        val listed = runCatching { manager.cameraIdList.toList() }.getOrDefault(emptyList())
        val out = StringBuilder()
        out.appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        out.appendLine("Listed cameras: ${listed.joinToString()}")
        val usable = runCatching {
            val future = ProcessCameraProvider.getInstance(context)
            // Already finished by the time Settings can be opened
            if (future.isDone) future.get().availableCameraInfos.size else null
        }.getOrNull()
        if (usable != null) out.appendLine("Usable by CameraX: $usable")

        for (id in (listed + (0..HIGHEST_TRIED).map { it.toString() }).distinct()) {
            val chars = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            out.appendLine()
            out.appendLine("Camera $id${if (id in listed) "" else " (not listed)"}")
            runCatching { describe(chars, out) }.onFailure { out.appendLine("  unreadable: ${it.message}") }
        }
        return out.toString()
    }

    private fun describe(chars: CameraCharacteristics, out: StringBuilder) {
        val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_BACK -> "rear"
            CameraCharacteristics.LENS_FACING_FRONT -> "front"
            else -> "other"
        }
        val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.joinToString()
        val sensor = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        out.appendLine("  $facing, focal $focal mm, sensor $sensor mm")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            out.appendLine("  zoom ${chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            out.appendLine("  physical cameras: ${chars.physicalCameraIds.joinToString().ifEmpty { "none" }}")
        }
    }
}
