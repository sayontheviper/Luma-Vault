package com.example.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import com.example.model.AuraLightHardwareInfo

/**
 * Detects Vivo / iQOO Aura Light hardware, multi-level variable torch strength (Android 13+),
 * and Camera2 vendor keys associated with rear/front soft-ring fill lighting.
 */
object AuraLightDetector {

    private val VIVO_BRAND_TOKENS = listOf("vivo", "iqoo")

    private val AURA_VENDOR_KEYWORDS = listOf(
        "aura",
        "softlight",
        "soft_light",
        "filllight",
        "fill_light",
        "ringlight",
        "ring_light",
        "vflash",
        "cct",
        "colortemp",
        "color_temp",
        "torch_strength",
        "flash_temp",
        "led_warm",
    )

    fun detect(context: Context): AuraLightHardwareInfo {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        val model = Build.MODEL.orEmpty()
        val device = Build.DEVICE.orEmpty()

        val isVivoFamily = VIVO_BRAND_TOKENS.any { token ->
            manufacturer.contains(token) || brand.contains(token)
        }

        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val matchedKeys = mutableSetOf<String>()
        var maxTorchStrength = 1
        var defaultTorchStrength = 1
        var hasFlashUnit = false

        if (manager != null) {
            val ids = try {
                manager.cameraIdList
            } catch (_: Exception) {
                emptyArray()
            }

            for (id in ids) {
                val chars = try {
                    manager.getCameraCharacteristics(id)
                } catch (_: Exception) {
                    continue
                }
                if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
                    hasFlashUnit = true
                }

                // Android 13+ (API 33) hardware variable torch strength probing
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val maxLevel = chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
                    val defaultLevel = chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_DEFAULT_LEVEL) ?: 1
                    if (maxLevel > maxTorchStrength) {
                        maxTorchStrength = maxLevel
                        defaultTorchStrength = defaultLevel
                    }
                }

                // Probe Camera2 vendor keys for Aura Light / CCT ring-light descriptors
                val allKeyNames = buildList {
                    try {
                        chars.keys.forEach { add(it.name) }
                    } catch (_: Exception) {
                    }
                    try {
                        chars.availableCaptureRequestKeys.forEach { add(it.name) }
                    } catch (_: Exception) {
                    }
                }

                for (keyName in allKeyNames) {
                    val lower = keyName.lowercase()
                    if (AURA_VENDOR_KEYWORDS.any { lower.contains(it) }) {
                        matchedKeys.add(keyName.substringAfterLast('.'))
                    }
                }
            }
        }

        val hasVariableStrength = maxTorchStrength > 1
        val hasHardwareAura = (isVivoFamily && (matchedKeys.isNotEmpty() || isLikelyVivoAuraModel(model, device))) ||
            matchedKeys.any { it.lowercase().contains("aura") || it.lowercase().contains("ring") }

        val summary = when {
            hasHardwareAura && hasVariableStrength ->
                "Vivo Aura Light + Variable Torch (${maxTorchStrength} lvl)"
            hasHardwareAura ->
                "Vivo Aura Light Detected ($model)"
            hasVariableStrength ->
                "Variable Flash Torch (${maxTorchStrength} levels)"
            hasFlashUnit ->
                "Standard Flash + Screen Aura Ring"
            else ->
                "Screen Aura Fill Ring Active"
        }

        return AuraLightHardwareInfo(
            isVivoOrIqooDevice = isVivoFamily,
            hasHardwareAuraLight = hasHardwareAura,
            hasVariableTorchStrength = hasVariableStrength,
            maxTorchStrengthLevel = maxTorchStrength,
            defaultTorchStrengthLevel = defaultTorchStrength,
            detectedVendorKeys = matchedKeys.toList().sorted().take(8),
            deviceSummary = summary,
        )
    }

    /**
     * Fallback check for Vivo/iQOO Aura Light models where OEM restricts third-party reflection of
     * proprietary CameraCharacteristics keys.
     */
    private fun isLikelyVivoAuraModel(model: String, device: String): Boolean {
        val combined = "$model $device".uppercase()
        val auraModelPrefixes = listOf(
            "V2250", "V2246", "V2303", "V2254", "V2318", "V2327", "V2338",
            "V2348", "V2408", "V2419", "V2425", "V2434", "V29", "V30", "V40",
            "V50", "V27", "X100", "X200", "X90", "S17", "S18", "S19", "T2 PRO",
            "T3 PRO",
        )
        return auraModelPrefixes.any { combined.contains(it) }
    }
}
