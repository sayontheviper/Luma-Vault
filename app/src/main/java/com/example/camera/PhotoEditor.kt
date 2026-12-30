package com.example.camera

import android.net.Uri
import java.util.concurrent.ConcurrentHashMap
import com.example.model.canFade
import android.graphics.RectF
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Matrix
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.example.data.VaultStore
import com.example.model.CameraFilter
import com.example.model.CapturedPhoto
import com.example.model.FilterCatalog
import com.example.model.Geometry
import com.example.model.WatermarkConfig
import com.example.model.WatermarkStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Everything chosen in the editor. A null watermark adds none. */
data class EditRecipe(
    val values: EditValues = EditValues(),
    val filter: CameraFilter = FilterCatalog.DEFAULT_FILTER,
    val intensity: Float = 1f,
    /** 0 to 100; only the instant and light leak looks can be faded. */
    val fade: Int = 0,
    val watermark: WatermarkConfig? = null,
    val geometry: Geometry = Geometry(),
    val polaroid: Polaroid? = null,
) {
    val canFade get() = filter.canFade
    /** The fade that applies to the chosen filter. */
    val fading get() = if (canFade) fade else 0

    val changesNothing get() = values.isNeutral && watermark == null && polaroid == null && geometry.isUnchanged &&
        (filter.id == FilterCatalog.DEFAULT_FILTER.id || intensity <= 0.01f) && fading == 0
}

/** Loads a saved photo, applies an [EditRecipe] and saves the result as a new photo. */
class PhotoEditor(private val context: Context) {

    /** The photo, upright and mutable, with no more than [maxPixels]. */
    suspend fun load(photo: CapturedPhoto, maxPixels: Long): Bitmap = withContext(Dispatchers.IO) {
        fun open() = context.contentResolver.openInputStream(photo.uri) ?: error("The photo can't be opened")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        val pixels = bounds.outWidth.toLong() * bounds.outHeight
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
            if (pixels > maxPixels) {
                inScaled = true
                inDensity = 10_000
                inTargetDensity = (10_000 * sqrt(maxPixels.toDouble() / pixels)).roundToInt()
            }
        }
        val decoded = open().use { BitmapFactory.decodeStream(it, null, options) } ?: error("The photo can't be read")
        // Scaling while decoding tags the bitmap with a density, and a Canvas would then shrink
        // it again wherever it is drawn (into a frame or a crop). Pixels are all that matter here.
        decoded.density = Bitmap.DENSITY_NONE

        // Photos are saved upright, except an original kept when memory ran short
        val exif = runCatching { open().use { ExifInterface(it) } }.getOrNull()
        val turn = exif?.rotationDegrees ?: 0
        val flip = exif?.isFlipped == true
        if (turn == 0 && !flip) return@withContext decoded
        val matrix = Matrix().apply {
            if (flip) postScale(-1f, 1f)
            postRotate(turn.toFloat())
        }
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            .also { if (it !== decoded) decoded.recycle() }
    }

    /** Turned, mirrored and cropped; the same bitmap if there is nothing to do. */
    private fun shape(source: Bitmap, geometry: Geometry): Bitmap {
        if (geometry.isUnchanged) return source
        val across = geometry.turns % 2 != 0
        val turnedWidth = if (across) source.height else source.width
        val turnedHeight = if (across) source.width else source.height
        val box = geometry.crop
        val left = (box.left * turnedWidth).roundToInt().coerceIn(0, turnedWidth - 1)
        val top = (box.top * turnedHeight).roundToInt().coerceIn(0, turnedHeight - 1)
        val width = (box.width * turnedWidth).roundToInt().coerceIn(1, turnedWidth - left)
        val height = (box.height * turnedHeight).roundToInt().coerceIn(1, turnedHeight - top)
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.translate(-left.toFloat(), -top.toFloat())
        canvas.translate(turnedWidth / 2f, turnedHeight / 2f)
        canvas.rotate(geometry.turns * 90f)
        if (geometry.mirrored) canvas.scale(-1f, 1f)
        val halfWidth = source.width / 2f
        val halfHeight = source.height / 2f
        canvas.drawBitmap(source, null, RectF(-halfWidth, -halfHeight, halfWidth, halfHeight), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /**
     * Applies [recipe] to [source], which may be changed. Cropping and frames make new bitmaps,
     * so use the one returned; [source] is left for the caller to recycle.
     */
    fun render(
        source: Bitmap,
        recipe: EditRecipe,
        photo: CapturedPhoto,
        threads: Int = Int.MAX_VALUE,
    ): Bitmap {
        val shaped = shape(source, recipe.geometry)
        val marked = adjust(shaped, recipe, photo, threads)
        val polaroid = recipe.polaroid
        val framed = if (polaroid != null) PolaroidFrame.add(context, marked, polaroid) else marked
        if (marked !== shaped && marked !== framed) marked.recycle()
        if (shaped !== source && shaped !== framed) shaped.recycle()
        return framed
    }

    /** Sliders, filter and watermark, in place except for the watermark's frame style. */
    private fun adjust(bitmap: Bitmap, recipe: EditRecipe, photo: CapturedPhoto, threads: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        // Only texture, clarity and dehaze look around them; skip the small copy otherwise
        val values = recipe.values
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
        val filter = recipe.filter
        val engine = if (filter.id != FilterCatalog.DEFAULT_FILTER.id && recipe.intensity > 0.01f) {
            PresetLuts.engine(context, filter, width, height, recipe.intensity)
        } else {
            null
        }

        val fade = Fade(recipe.fading)
        if (engine != null || !recipe.values.isNeutral || recipe.fading > 0) {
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
                    engine?.apply(out, top, rows)
                    fade.apply(out, width * rows)
                    synchronized(bitmap) { bitmap.setPixels(out, 0, width, 0, top, width, rows) }
                }
                process
            }
        }

        val config = recipe.watermark ?: return bitmap
        val time = takenAt(photo)
        if (config.style != WatermarkStyle.FRAME) {
            Watermark.draw(context, bitmap, config, time)
            return bitmap
        }
        val mp = String.format(Locale.US, "%.1fMP", width.toLong() * height / 1_000_000f)
        val details = if (recipe.filter.id != FilterCatalog.DEFAULT_FILTER.id) "$mp  ·  ${recipe.filter.name}" else mp
        return Watermark.frame(context, bitmap, config, details, time)
    }

    /**
     * Full-size edit, saved as a new photo, or over the one edited when [overwrite] is set.
     * Returns whether the original was replaced: a photo Android won't let this app change
     * (one left from an earlier install) is saved as a copy instead.
     */
    suspend fun save(photo: CapturedPhoto, recipe: EditRecipe, heic: Boolean, overwrite: Boolean): Boolean =
        withContext(Dispatchers.Default) {
            var bitmap = load(photo, MAX_PIXELS)
            val edited = render(bitmap, recipe, photo)
            if (edited !== bitmap) bitmap.recycle()
            bitmap = edited

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            // A file written over keeps its own format
            val wantHeic = if (overwrite) photo.displayName.endsWith(".heic", ignoreCase = true) else heic
            var file: File? = null
            try {
                if (wantHeic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && HeifEncoder.isSupported) {
                    val target = File.createTempFile("luma_edit_", ".heic", context.cacheDir)
                    runCatching { HeifEncoder.encode(bitmap, target) { copyExif(photo, it) } }
                        .onSuccess { file = target }
                        .onFailure { target.delete() }
                }
                val written = file ?: File.createTempFile("luma_edit_", ".jpg", context.cacheDir).also { jpeg ->
                    file = jpeg
                    jpeg.outputStream().buffered(1 shl 16).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it) }
                    copyExif(photo, jpeg)
                }
                val sameKind = written.extension == "heic" == photo.displayName.endsWith(".heic", ignoreCase = true)
                if (overwrite && sameKind && VaultStore.replace(context, photo.uri, written, bitmap.width, bitmap.height)) {
                    true
                } else {
                    VaultStore.insert(context, written, "LV_${stamp}_edit.${written.extension}", bitmap.width, bitmap.height)
                    false
                }
            } finally {
                file?.delete()
                bitmap.recycle()
            }
        }

    private val taken = ConcurrentHashMap<Uri, Date>()

    /** When the picture was shot, if the file says; otherwise when it joined the vault. */
    private fun takenAt(photo: CapturedPhoto): Date = taken.getOrPut(photo.uri) {
        runCatching {
            val written = context.contentResolver.openInputStream(photo.uri)!!.use {
                ExifInterface(it).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            }
            SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(written!!)!!
        }.getOrDefault(Date(photo.dateAddedSec * 1000))
    }

    /** Keeps the shooting details, so searching by lens still finds the copy. */
    private fun copyExif(photo: CapturedPhoto, target: File) {
        runCatching {
            val from = context.contentResolver.openInputStream(photo.uri)!!.use { ExifInterface(it) }
            val to = ExifInterface(target.absolutePath)
            for (tag in KEPT_TAGS) from.getAttribute(tag)?.let { to.setAttribute(tag, it) }
            to.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            to.saveAttributes()
        }
    }

    private companion object {
        const val SMALL_SIDE = 1440
        const val MAX_PIXELS = 50_000_000L
        val KEPT_TAGS = listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
            ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_USER_COMMENT,
        )
    }
}
