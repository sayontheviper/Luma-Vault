package com.example.camera

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val SMALL_SIDE = 1440

/**
 * Applies [values] to [bitmap] where it lies, strip by strip on several cores. [then] gets each
 * edited strip (its pixels, first row and row count) before it is written back.
 */
internal fun editInStrips(
    bitmap: Bitmap,
    values: EditValues,
    threads: Int = Int.MAX_VALUE,
    then: (out: IntArray, top: Int, rows: Int) -> Unit = { _, _, _ -> },
) {
    val width = bitmap.width
    val height = bitmap.height
    // Only texture, clarity and dehaze look around them; skip the small copy otherwise
    val around = values.texture != 0 || values.clarity != 0 || values.dehaze != 0
    val shrink = min(1f, SMALL_SIDE.toFloat() / max(width, height))
    val smallWidth = if (around) max(1, (width * shrink).roundToInt()) else 1
    val smallHeight = if (around) max(1, (height * shrink).roundToInt()) else 1
    val small = IntArray(smallWidth * smallHeight)
    if (around) {
        val copy = Bitmap.createScaledBitmap(bitmap, smallWidth, smallHeight, true)
        copy.getPixels(small, 0, smallWidth, 0, 0, smallWidth, smallHeight)
        if (copy !== bitmap) copy.recycle()
    }
    val edit = PhotoEdit(values, small, smallWidth, smallHeight, width, height)

    // Strips are edited in place, so the rows either side of each border are kept first
    val stripRows = 64
    val borders = HashMap<Int, IntArray>()
    for (top in stripRows until height step stripRows) {
        for (y in intArrayOf(top - 1, top)) {
            borders[y] = IntArray(width).also { bitmap.getPixels(it, 0, width, 0, y, width, 1) }
        }
    }
    Parallel.strips(height, stripRows, threads) {
        val src = IntArray(width * (stripRows + 2))
        val out = IntArray(width * stripRows)
        val process = { top: Int, rows: Int ->
            synchronized(bitmap) { bitmap.getPixels(src, width, width, 0, top, width, rows) }
            val above = borders[top - 1]
            if (above != null) above.copyInto(src, 0) else src.copyInto(src, 0, width, 2 * width)
            val below = borders[top + rows]
            if (below != null) below.copyInto(src, (rows + 1) * width)
            else src.copyInto(src, (rows + 1) * width, rows * width, (rows + 1) * width)
            edit.apply(src, out, top, rows)
            then(out, top, rows)
            synchronized(bitmap) { bitmap.setPixels(out, 0, width, 0, top, width, rows) }
        }
        process
    }
}
