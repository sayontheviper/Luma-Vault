package com.example.model

import kotlin.math.abs
import kotlin.math.min

/** The part of a picture kept, as fractions of its width and height. */
data class CropBox(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {

    val isWhole get() = left <= 0.001f && top <= 0.001f && right >= 0.999f && bottom >= 0.999f
    val width get() = right - left
    val height get() = bottom - top

    /** Slid by ([dx], [dy]) without leaving the picture. */
    fun moved(dx: Float, dy: Float): CropBox {
        val x = dx.coerceIn(-left, 1f - right)
        val y = dy.coerceIn(-top, 1f - bottom)
        return CropBox(left + x, top + y, right + x, bottom + y)
    }

    /**
     * One corner dragged, the opposite one staying put. [ratio], if given, is the width over the
     * height in these fractions and is kept.
     */
    fun dragged(leftSide: Boolean, topSide: Boolean, dx: Float, dy: Float, ratio: Float? = null): CropBox {
        val anchorX = if (leftSide) right else left
        val anchorY = if (topSide) bottom else top
        val roomX = if (leftSide) anchorX else 1f - anchorX
        val roomY = if (topSide) anchorY else 1f - anchorY
        var w = (width + if (leftSide) -dx else dx).coerceIn(min(MINIMUM, roomX), roomX)
        var h = (height + if (topSide) -dy else dy).coerceIn(min(MINIMUM, roomY), roomY)
        if (ratio != null) {
            // Follow whichever way the finger went further
            if (abs(dx) >= abs(dy) * ratio) h = w / ratio else w = h * ratio
            val fit = min(1f, min(roomX / w, roomY / h))
            w *= fit
            h *= fit
        }
        val x = if (leftSide) anchorX - w else anchorX
        val y = if (topSide) anchorY - h else anchorY
        return CropBox(x, y, x + w, y + h)
    }

    companion object {
        const val MINIMUM = 0.12f

        /** The largest box of [ratio] (in fractions), in the middle. */
        fun centred(ratio: Float): CropBox {
            val w = min(1f, ratio)
            val h = min(1f, 1f / ratio)
            return CropBox((1f - w) / 2f, (1f - h) / 2f, (1f + w) / 2f, (1f + h) / 2f)
        }
    }
}

/**
 * How a photo is turned and cut: mirrored left to right first, then turned [turns] quarter turns
 * clockwise, then cropped. The buttons act on the picture as it is seen.
 */
data class Geometry(val turns: Int = 0, val mirrored: Boolean = false, val crop: CropBox = CropBox()) {

    val isUnchanged get() = turns == 0 && !mirrored && crop.isWhole

    fun rotated() = copy(
        turns = (turns + 1) % 4,
        crop = CropBox(1f - crop.bottom, crop.left, 1f - crop.top, crop.right),
    )

    fun flippedAcross() = Geometry(
        turns = (4 - turns) % 4,
        mirrored = !mirrored,
        crop = CropBox(1f - crop.right, crop.top, 1f - crop.left, crop.bottom),
    )

    fun flippedUpDown() = flippedAcross().rotated().rotated()
}
