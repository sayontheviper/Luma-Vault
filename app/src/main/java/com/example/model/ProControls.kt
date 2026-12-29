package com.example.model

/** What the current lens lets an app set by hand. Null or empty means not supported. */
data class ProCapabilities(
    val iso: IntRange? = null,
    val shutterNanos: LongRange? = null,
    /** Closest focus in diopters; 0 for a fixed-focus lens. */
    val minFocusDiopters: Float = 0f,
    /** Android white balance modes the lens offers. */
    val whiteBalanceModes: List<Int> = emptyList(),
    /** Whether any colour temperature can be set, not just the camera's presets. */
    val manualKelvin: Boolean = false,
) {
    val manualExposure get() = iso != null && shutterNanos != null
}

/** Null means automatic. */
data class ProSettings(
    val iso: Int? = null,
    val shutterNanos: Long? = null,
    val focusDiopters: Float? = null,
    val whiteBalanceKelvin: Int? = null,
) {
    /** Setting either ISO or shutter turns automatic exposure off. */
    val manualExposure get() = iso != null || shutterNanos != null
}
