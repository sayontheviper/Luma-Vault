package com.example.model

/**
 * How the Fibonacci spiral lies, as the person holding the phone sees it: turned in quarter
 * turns, and optionally mirrored so that it curls the other way in the same orientation.
 */
data class SpiralGuide(val turns: Int = 0, val mirrored: Boolean = false) {

    fun turned() = copy(turns = (turns + 1) % 4)

    fun otherWay() = copy(mirrored = !mirrored)

    fun encode() = "$turns,$mirrored"

    companion object {
        fun decode(text: String?): SpiralGuide? {
            val parts = text?.split(',')?.takeIf { it.size == 2 } ?: return null
            val turns = parts[0].toIntOrNull() ?: return null
            return SpiralGuide(turns.coerceIn(0, 3), parts[1] == "true")
        }

        /** The same picture as the single four-way setting of earlier builds. */
        fun fromOldOrientation(orientation: Int) = when (orientation) {
            1 -> SpiralGuide(2, true)
            2 -> SpiralGuide(2, false)
            3 -> SpiralGuide(0, true)
            else -> SpiralGuide()
        }
    }
}
