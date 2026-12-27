package com.example.model

enum class WatermarkStyle(val label: String) {
    FRAME("Optical Frame"),
    FILM_DATE("Film Date"),
    SIGNATURE("Signature"),
    SCRIPT("Script"),
    HANDWRITTEN("Handwritten"),
    EDITORIAL("Editorial"),
    MINIMAL("Minimal"),
    IMAGE("My Image"),
}

enum class WatermarkPosition(val label: String) { LEFT("Left"), CENTER("Center"), RIGHT("Right") }

data class WatermarkConfig(
    val style: WatermarkStyle = WatermarkStyle.FRAME,
    val name: String = "",
    val showDate: Boolean = true,
    val showTime: Boolean = false,
    val position: WatermarkPosition = WatermarkPosition.RIGHT,
    val scale: Float = 1f,
    /** Changes whenever a new watermark image is imported, so previews refresh. */
    val imageStamp: Long = 0L,
    /** Draw the uploaded image small beside the date and time in the other styles. */
    val showLogo: Boolean = true,
)
