package com.example.model

/**
 * Looks in the manner of phone "photographic styles": an undertone or a mood, a two-axis pad
 * (colour across, tone up and down) and a strength slider.
 */
enum class ColorStyle(
    val label: String,
    val isMood: Boolean,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 0f,
    val contrast: Float = 0f,
    val lift: Float = 0f,
    val swatch: Long,
) {
    STANDARD("Standard", false, swatch = 0xFFB9B4AE),
    AMBER("Amber", false, temperature = 0.45f, tint = -0.05f, saturation = 0.06f, swatch = 0xFFD99A45),
    GOLD("Gold", false, temperature = 0.30f, tint = -0.18f, saturation = 0.10f, swatch = 0xFFD6B25A),
    ROSE_GOLD("Rose Gold", false, temperature = 0.24f, tint = 0.28f, saturation = 0.04f, swatch = 0xFFD99A86),
    NEUTRAL("Neutral", false, temperature = -0.10f, saturation = -0.12f, contrast = -0.05f, swatch = 0xFF9E9E9E),
    COOL_ROSE("Cool Rose", false, temperature = -0.22f, tint = 0.30f, swatch = 0xFFC58AA8),
    VIBRANT("Vibrant", true, saturation = 0.35f, contrast = 0.20f, swatch = 0xFFE0603F),
    NATURAL("Natural", true, saturation = 0.05f, contrast = 0.12f, swatch = 0xFF7D9B6A),
    LUMINOUS("Luminous", true, saturation = 0.12f, contrast = -0.15f, lift = 14f, swatch = 0xFFF2D7A0),
    DRAMATIC("Dramatic", true, temperature = -0.08f, saturation = -0.20f, contrast = 0.55f, lift = -10f, swatch = 0xFF4A5560),
    QUIET("Quiet", true, saturation = -0.30f, contrast = -0.30f, lift = 8f, swatch = 0xFFA8ADA6),
    COZY("Cozy", true, temperature = 0.35f, saturation = -0.08f, contrast = -0.10f, lift = 4f, swatch = 0xFFB07850),
    ETHEREAL("Ethereal", true, temperature = -0.20f, tint = 0.10f, saturation = -0.15f, contrast = -0.25f, lift = 18f, swatch = 0xFFC3CCE8),
    MUTED_BW("Muted B&W", true, saturation = -1f, contrast = -0.20f, lift = 6f, swatch = 0xFF8A8A8A),
    STARK_BW("Stark B&W", true, saturation = -1f, contrast = 0.55f, lift = -6f, swatch = 0xFF2B2B2B),
}

data class ColorPalette(
    val style: ColorStyle = ColorStyle.STANDARD,
    /** Pad across: -100 muted .. +100 rich. */
    val color: Int = 0,
    /** Pad up and down: -100 deep .. +100 bright. */
    val tone: Int = 0,
    /** How much of the style's own look is used, 0..100. */
    val strength: Int = 100,
) {
    val isNeutral get() = color == 0 && tone == 0 && (style == ColorStyle.STANDARD || strength == 0)

    /** 4x5 colour matrix shared by the live preview and the saved photo. */
    fun matrix(): FloatArray {
        val amount = strength / 100f
        val t = style.temperature * amount
        val m = style.tint * amount // positive = magenta, negative = green
        val gain = floatArrayOf(1f + 0.15f * t + 0.06f * m, 1f - 0.08f * m, 1f - 0.15f * t + 0.06f * m)
        val c = color / 100f
        val s = ((1f + style.saturation * amount) * (1f + c * if (c < 0) 0.7f else 0.45f)).coerceAtLeast(0f)
        val k = 1f + style.contrast * amount * 0.3f - tone / 100f * 0.10f
        val lift = style.lift * amount + tone / 100f * 24f
        val luma = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
        val out = FloatArray(20)
        for (row in 0..2) {
            for (col in 0..2) {
                // A black and white style stays grey whatever the undertone gains are
                val g = if (s == 0f) 1f else gain[col]
                out[row * 5 + col] = k * ((1 - s) * luma[col] + if (row == col) s else 0f) * g
            }
            out[row * 5 + 4] = (1 - k) * 128f + lift
        }
        out[18] = 1f
        return out
    }
}
