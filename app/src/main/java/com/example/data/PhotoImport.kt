package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Brings a picture from elsewhere on the phone into the vault as a copy, leaving the original
 * alone. JPEG and HEIC files are copied byte for byte; other kinds are turned into JPEG, which
 * is what the editor can write back.
 */
object PhotoImport {

    private const val MAX_PIXELS = 50_000_000L

    /** The new photo in the vault. Throws if [source] can't be read as a picture. */
    fun copy(context: Context, source: Uri): Uri {
        val resolver = context.contentResolver
        fun open() = resolver.openInputStream(source) ?: error("The photo can't be opened")

        val kind = when (resolver.getType(source)) {
            "image/jpeg" -> "jpg"
            "image/heic", "image/heif" -> "heic"
            else -> null
        }
        val temp = File.createTempFile("luma_import_", ".${kind ?: "jpg"}", context.cacheDir)
        try {
            if (kind != null) {
                open().use { from -> temp.outputStream().use { from.copyTo(it) } }
            } else {
                convert(::open, temp)
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Not a picture this phone can read" }
            val turned = runCatching { ExifInterface(temp.absolutePath).rotationDegrees % 180 != 0 }.getOrDefault(false)

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            return VaultStore.insert(
                context,
                temp,
                "LV_${stamp}_import.${temp.extension}",
                if (turned) bounds.outHeight else bounds.outWidth,
                if (turned) bounds.outWidth else bounds.outHeight,
            )
        } finally {
            temp.delete()
        }
    }

    /** Writes another kind of picture as an upright JPEG, white behind anything see-through. */
    private fun convert(open: () -> java.io.InputStream, target: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        val pixels = bounds.outWidth.toLong() * bounds.outHeight
        val options = BitmapFactory.Options()
        // Very large pictures are halved until they fit in memory
        if (pixels > MAX_PIXELS) options.inSampleSize = max(2, sqrt(pixels.toDouble() / MAX_PIXELS).toInt() + 1)
        val decoded = open().use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("Not a picture this phone can read")
        decoded.density = Bitmap.DENSITY_NONE

        val turn = runCatching { open().use { ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        val upright = if (turn == 0) decoded else {
            val matrix = Matrix().apply { postRotate(turn.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        }
        val flat = Bitmap.createBitmap(upright.width, upright.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(upright, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        target.outputStream().use { flat.compress(Bitmap.CompressFormat.JPEG, 100, it) }
        if (upright !== decoded) upright.recycle()
        decoded.recycle()
        flat.recycle()
    }
}
