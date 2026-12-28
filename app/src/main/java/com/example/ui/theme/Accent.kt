package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** The accent colours to choose from. [bright] is for text and icons, [base] for fills and lines. */
enum class AccentTheme(val label: String, val base: Color, val bright: Color, val deep: Color) {
    GOLD("Gold", Color(0xFFD4AF37), Color(0xFFE8CA68), Color(0xFFA88520)),
    PLATINUM("Platinum", Color(0xFFB8C2D1), Color(0xFFDCE4F0), Color(0xFF8590A2)),
    SAGE("Sage Green", Color(0xFF9DB38A), Color(0xFFBCD1A8), Color(0xFF718660)),
    PEACH("Peach", Color(0xFFF4A987), Color(0xFFFFC6AB), Color(0xFFC77C5B)),
    BABY_BLUE("Baby Blue", Color(0xFF93C6EE), Color(0xFFBBDDF8), Color(0xFF6499C2)),
}

/**
 * The accent in use. It is Compose state, so everything that reads an accent colour, while
 * composing or drawing, is redrawn when it changes.
 */
object Accent {
    var current by mutableStateOf(AccentTheme.GOLD)
}
