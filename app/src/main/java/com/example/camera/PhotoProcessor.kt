package com.example.camera

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.google.mlkit.vision.face.Face
import com.example.model.AspectRatioOption
import com.example.model.CameraFilter
import com.example.model.CapturedPhoto
import com.example.model.ColorPalette
import com.example.model.FilterCatalog
import com.example.model.LightingMode
import com.example.model.HardwareLens
import com.example.model.PhotoProcessingProfile
import com.example.model.ResolutionMode
import com.example.model.WatermarkConfig
import com.example.model.WatermarkStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.FutureTask
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Multi-stage high-quality photo processing engine for Luma Vault.
 * Handles:
 *  - EXIF orientation + front-camera Mirror / Normal toggle
 *  - Exact aspect ratio cropping
 *  - Default camera frame, or a 2x enlargement of it
 *  - Tonal curve & processing profiles (Natural / Crisp / Vivid / Film)
 *  - Fast strip-based unsharp mask sharpening for micro-contrast
 *  - Natural, studio and contour face lighting
 *  - Preset lookup table with vignette and grain
 *  - Optional Luma Vault optical watermark strip
 *  - Zero-permission MediaStore saving to DCIM/LumaVault with preserved EXIF tags
 */
class PhotoProcessor(private val context: Context) {

    data class ProcessRequest(
        val rawFile: File,
        /** Further frames of the same scene, merged for detail in the 2x option. */
        val burstFiles: List<File> = emptyList(),
        /** Merge the frames into twice the megapixels, not at the camera's own size. */
        val mergeToDouble: Boolean = false,
        /** Crop factor beyond the lens in use: above 1 the camera has enlarged the picture. */
        val digitalZoom: Float = 1f,
        val isFrontCamera: Boolean,
        val mirrorFrontPhotos: Boolean,
        val aspectRatio: AspectRatioOption,
        val resolutionMode: ResolutionMode,
        val processingProfile: PhotoProcessingProfile,
        val lighting: LightingMode,
        val manualExposure: Boolean = false,
        val palette: ColorPalette,
        val filter: CameraFilter,
        val filterIntensity: Float,
        val activeLens: HardwareLens?,
        val addWatermark: Boolean,
        val watermark: WatermarkConfig = WatermarkConfig(),
        val saveHeic: Boolean,
        val viewportRatio: Float, // screen width/height for FULL ratio mode
    )

    suspend fun processAndSave(request: ProcessRequest): CapturedPhoto = withContext(Dispatchers.Default) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(request.rawFile.absolutePath, bounds)

            try {
                render(request)
            } catch (_: OutOfMemoryError) {
                saveOriginal(request, bounds.outWidth, bounds.outHeight)
            }
        } finally {
            request.rawFile.delete()
            request.burstFiles.forEach { it.delete() }
        }
    }

    /**
     * A small, blurred first look at the shot, to show while the real photo is worked on.
     * Null if it can't be made; the photo itself is not affected.
     */
    fun preview(request: ProcessRequest): Bitmap? = try {
        val decoded = decodeOrientedBitmap(
            request.rawFile, request.isFrontCamera && request.mirrorFrontPhotos, 120_000L,
        )
        val cropped = cropToAspectRatio(decoded, request.aspectRatio, request.viewportRatio)
        // Shrinking far down and back up again softens everything evenly
        val tiny = Bitmap.createScaledBitmap(cropped, max(1, cropped.width / 12), max(1, cropped.height / 12), true)
        Bitmap.createScaledBitmap(tiny, cropped.width, cropped.height, true)
    } catch (e: Exception) {
        Log.w("PhotoProcessor", "No preview", e)
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun saveOriginal(request: ProcessRequest, width: Int, height: Int): CapturedPhoto {
        val name = "LV_${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())}.jpg"
        // EXIF orientation from the camera is left as is; no pixels are touched.
        val rotated = ExifInterface(request.rawFile.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL,
        ) in ExifInterface.ORIENTATION_TRANSPOSE..ExifInterface.ORIENTATION_ROTATE_270
        return saveToMediaStore(
            request.rawFile, name,
            if (rotated) height else width, if (rotated) width else height,
            request.copy(filter = FilterCatalog.DEFAULT_FILTER, lighting = LightingMode.OFF),
        ).copy(note = "original camera file, no effects (not enough memory to edit)")
    }

    private fun render(request: ProcessRequest): CapturedPhoto {
            var note: String? = null
            // Further burst frames are decoded alongside the first
            val extra = if (request.burstFiles.isNotEmpty()) {
                FutureTask { decodeBurst(request) }.also { Thread(it).start() }
            } else {
                null
            }
            // 1. Decode with safe memory ceiling
            val decoded = decodeOrientedBitmap(
                file = request.rawFile,
                mirrorHorizontally = request.isFrontCamera && request.mirrorFrontPhotos,
                // The camera's own frame as delivered
                targetPixels = Long.MAX_VALUE / 200,
            )

            // 2. Crop to target aspect ratio
            val cropped = cropToAspectRatio(
                source = decoded,
                option = request.aspectRatio,
                viewportRatio = request.viewportRatio,
            )
            if (cropped !== decoded) decoded.recycle()

            var working = if (cropped.isMutable) {
                cropped
            } else {
                cropped.copy(Bitmap.Config.ARGB_8888, true).also { cropped.recycle() }
            }

            // Several frames are merged straight into the 2x size; one frame is enlarged later
            var merged = false
            var cleaned = false
            if (extra != null) {
                val result = mergeBurst(working, extra.get(), request.mergeToDouble)
                if (result != null) {
                    working.recycle()
                    working = result
                    merged = request.mergeToDouble
                    cleaned = true
                } else {
                    note = "not enough memory to merge the burst, enlarged one frame"
                }
            }

            // Faces are searched on a small copy while the full photo is being sharpened
            var faceCopy: Bitmap? = null
            var search: FutureTask<List<Face>>? = null
            if (request.lighting != LightingMode.OFF) {
                val shrink = min(1f, 1280f / max(working.width, working.height))
                var small = Bitmap.createScaledBitmap(
                    working, (working.width * shrink).roundToInt(), (working.height * shrink).roundToInt(), true,
                )
                if (small === working) small = working.copy(Bitmap.Config.ARGB_8888, false)
                faceCopy = small
                search = FutureTask { FaceRetouch.detect(small) }.also { Thread(it).start() }
            }

            // 3. Denoise, sharpen and tone at native resolution, before any resampling
            enhance(working, request, cleaned)

            // 4. Face lighting
            if (search != null && faceCopy != null) {
                val faces = search.get()
                val faceScale = max(working.width, working.height).toFloat() / max(faceCopy.width, faceCopy.height)
                faceCopy.recycle()
                FaceLighting.apply(working, faces, faceScale, request.lighting)
                if (faces.isEmpty() && request.lighting != LightingMode.NATURAL) {
                    note = "no face found, ${request.lighting.title} not applied"
                }
            }

            // 5. The 2x option enlarges the camera's own frame to twice the megapixels
            if (request.resolutionMode == ResolutionMode.MP_25 && !merged) {
                val pixels = working.width.toLong() * working.height
                val target = min(pixels * 2, MAX_OUTPUT_PIXELS)
                if (target > pixels + 100_000L) {
                    val resized = resize(working, target)
                    working.recycle()
                    working = resized
                }
            }

            // 6a. Colour: your palette first, then the selected filter (same order as the preview)
            applyPaletteAndFilter(working, request)

            // 6. Optional crisp watermark band
            if (request.addWatermark && request.watermark.style != WatermarkStyle.FRAME) {
                if (!working.isMutable) {
                    working = working.copy(Bitmap.Config.ARGB_8888, true).also { working.recycle() }
                }
                Watermark.draw(context, working, request.watermark)
            } else if (request.addWatermark) {
                val watermarked = applyOpticalWatermark(working, request)
                if (watermarked !== working) working.recycle()
                working = watermarked
            }

            // 7. Compress to temp file, write rich EXIF, then save into MediaStore DCIM/LumaVault
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val finalWidth = working.width
            val finalHeight = working.height

            var heic: File? = null
            if (request.saveHeic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && HeifEncoder.isSupported) {
                val target = File.createTempFile("luma_out_", ".heic", context.cacheDir)
                try {
                    HeifEncoder.encode(working, target) { writeExifMetadata(it, request, finalWidth, finalHeight) }
                    heic = target
                } catch (e: Exception) {
                    Log.w("PhotoProcessor", "HEIC encoding failed, saving JPEG", e)
                    target.delete()
                    note = listOfNotNull(note, "HEIC failed, saved JPEG").joinToString(" · ")
                }
            }

            val fileName = if (heic != null) "LV_$timestamp.heic" else "LV_$timestamp.jpg"
            val processedTemp = heic ?: File.createTempFile("luma_out_", ".jpg", context.cacheDir).also { file ->
                FileOutputStream(file).use { out ->
                    working.compress(Bitmap.CompressFormat.JPEG, 100, out)
                }
                writeExifMetadata(file, request, finalWidth, finalHeight)
            }
            working.recycle()

            val savedPhoto = saveToMediaStore(processedTemp, fileName, finalWidth, finalHeight, request)
            processedTemp.delete()

            return savedPhoto.copy(note = note)
    }

    private fun decodeOrientedBitmap(file: File, mirrorHorizontally: Boolean, targetPixels: Long): Bitmap {
        val exif = ExifInterface(file.absolutePath)
        val orientation = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)

        // Respect the device RAM ceiling
        val maxPixelsAllowed = computeMaxWorkingPixels()
        val rawPixels = bounds.outWidth.toLong() * bounds.outHeight.toLong()
        // Scale while decoding to exactly the pixels needed. Power-of-two sampling would turn
        // a 50MP frame into 12.5MP.
        val wanted = min(targetPixels, maxPixelsAllowed)
        val decodeOpts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
            if (rawPixels > wanted * 105 / 100) {
                inScaled = true
                inDensity = 10_000
                inTargetDensity = (10_000 * sqrt(wanted.toDouble() / rawPixels)).roundToInt()
            }
        }
        val rawBitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: throw IllegalStateException("Failed to decode captured frame")

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f); matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f); matrix.postScale(-1f, 1f)
            }
        }

        if (mirrorHorizontally) {
            matrix.postScale(-1f, 1f)
        }

        if (matrix.isIdentity) return rawBitmap
        val rotated = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
        if (rotated !== rawBitmap) rawBitmap.recycle()
        return rotated
    }

    /** Editing needs about 12 bytes per pixel at peak. Bitmaps live in native memory from API 26. */
    private fun computeMaxWorkingPixels(): Long {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return Runtime.getRuntime().maxMemory() / 16L
        }
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        val spare = (info.availMem - info.threshold).coerceAtLeast(0L)
        // Never sample below 26MP on modern Android; a real shortage is caught as OutOfMemoryError.
        return (spare / 2 / 12).coerceIn(34_000_000L, 64_000_000L)
    }

    private fun cropToAspectRatio(
        source: Bitmap,
        option: AspectRatioOption,
        viewportRatio: Float,
    ): Bitmap {
        val w = source.width
        val h = source.height
        val isPortrait = h >= w

        val targetRatio = when (option) {
            AspectRatioOption.RATIO_4_3 -> if (isPortrait) 3f / 4f else 4f / 3f
            AspectRatioOption.RATIO_3_2 -> if (isPortrait) 2f / 3f else 3f / 2f
            AspectRatioOption.RATIO_4_5 -> if (isPortrait) 4f / 5f else 5f / 4f
            AspectRatioOption.RATIO_16_9 -> if (isPortrait) 9f / 16f else 16f / 9f
            AspectRatioOption.RATIO_21_9 -> if (isPortrait) 9f / 21f else 21f / 9f
            AspectRatioOption.RATIO_1_1 -> 1f
            AspectRatioOption.FULL -> if (viewportRatio > 0.1f) {
                if (isPortrait) min(viewportRatio, 1f / viewportRatio) else max(viewportRatio, 1f / viewportRatio)
            } else {
                w.toFloat() / h.toFloat()
            }
        }

        val currentRatio = w.toFloat() / h.toFloat()
        if (abs(currentRatio - targetRatio) < 0.01f) return source

        val cropW: Int
        val cropH: Int
        if (currentRatio > targetRatio) {
            cropH = h
            cropW = (h * targetRatio).roundToInt().coerceIn(1, w)
        } else {
            cropW = w
            cropH = (w / targetRatio).roundToInt().coerceIn(1, h)
        }
        val x = (w - cropW) / 2
        val y = (h - cropH) / 2
        return Bitmap.createBitmap(source, x, y, cropW, cropH)
    }

    private class BitmapFrame(private val bitmap: Bitmap) : SuperRes.Frame {
        override val width get() = bitmap.width
        override val height get() = bitmap.height
        override fun read(dst: IntArray, top: Int, rows: Int) =
            bitmap.getPixels(dst, 0, width, 0, top, width, rows)
    }

    /** The later burst frames, turned and cropped like the first; empty if memory ran out. */
    private fun decodeBurst(request: ProcessRequest): List<Bitmap> {
        val frames = ArrayList<Bitmap>()
        try {
            for (file in request.burstFiles) {
                val decoded = decodeOrientedBitmap(
                    file, request.isFrontCamera && request.mirrorFrontPhotos, Long.MAX_VALUE / 200,
                )
                val cropped = cropToAspectRatio(decoded, request.aspectRatio, request.viewportRatio)
                if (cropped !== decoded) decoded.recycle()
                frames.add(cropped)
            }
        } catch (_: OutOfMemoryError) {
            frames.forEach { it.recycle() }
            frames.clear()
        }
        return frames
    }

    /** The reference and the other burst frames merged, or null. */
    private fun mergeBurst(reference: Bitmap, extra: List<Bitmap>, double: Boolean): Bitmap? {
        var out: Bitmap? = null
        try {
            val others = extra.filter { it.width == reference.width && it.height == reference.height }
            if (others.isEmpty()) return null
            val pixels = reference.width.toLong() * reference.height
            val (width, height) = ImageEnhance.sizeFor(
                reference.width, reference.height, if (double) min(pixels * 2, MAX_OUTPUT_PIXELS) else pixels,
            )
            val target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            out = target
            SuperRes.merge((listOf(reference) + others).map { BitmapFrame(it) }, width, height) { rows, top, count ->
                synchronized(target) { target.setPixels(rows, 0, width, 0, top, width, count) }
            }
            return target
        } catch (_: OutOfMemoryError) {
            out?.recycle()
            return null
        } finally {
            extra.forEach { it.recycle() }
        }
    }

    /** Tone curve plus noise-aware sharpening, in place, holding only three rows at a time. */
    private fun enhance(bitmap: Bitmap, request: ProcessRequest, cleaned: Boolean) {
        val profile = request.processingProfile
        val keepExposure = request.manualExposure
        val w = bitmap.width
        val h = bitmap.height
        val thumb = Bitmap.createScaledBitmap(bitmap, 256, 256, true)
        val sample = IntArray(256 * 256)
        thumb.getPixels(sample, 0, 256, 0, 0, 256, 256)
        if (thumb !== bitmap) thumb.recycle()
        // An exposure chosen by hand is left as shot: no auto brightening
        val curve = if (keepExposure) IntArray(256) { it } else ImageEnhance.toneCurve(sample)

        val full = when (profile) {
            PhotoProcessingProfile.NATURAL -> 0.35f
            PhotoProcessingProfile.CRISP_25MP -> 0.7f
            PhotoProcessingProfile.VIVID -> 0.55f
            PhotoProcessingProfile.FILM -> 0.2f
        }
        // A cropped picture has already been enlarged, and strong sharpening only roughens it:
        // go gently, and hardly at all once frames have been merged
        // Far in (about 1.8x and beyond) the picture is soft enough that a little more helps
        val far = request.digitalZoom >= 1.8f
        val amount = when {
            request.digitalZoom < 1.08f -> full
            cleaned && !request.mergeToDouble -> if (far) 0.35f else 0f
            far && !cleaned -> min(full * 2, 0.7f)
            else -> min(full, 0.35f)
        }

        // Strips are edited in place, so the rows on each strip border are saved before any
        // thread starts: a neighbour must see them as they were.
        val stripRows = 64
        val borders = HashMap<Int, IntArray>()
        for (top in stripRows until h step stripRows) {
            for (y in intArrayOf(top - 1, top)) {
                borders[y] = IntArray(w).also { bitmap.getPixels(it, 0, w, 0, y, w, 1) }
            }
        }

        Parallel.strips(h, stripRows) {
            val src = IntArray(w * (stripRows + 2))
            val dst = IntArray(w * stripRows)
            val lumas = Array(3) { IntArray(w) }
            val process = { top: Int, rows: Int ->
                synchronized(bitmap) { bitmap.getPixels(src, w, w, 0, top, w, rows) }
                // Row 0 of src is the row above the strip, row rows+1 the row below
                val above = borders[top - 1]
                if (above != null) above.copyInto(src, 0) else src.copyInto(src, 0, w, 2 * w)
                val below = borders[top + rows]
                if (below != null) below.copyInto(src, (rows + 1) * w)
                else src.copyInto(src, (rows + 1) * w, rows * w, (rows + 1) * w)

                for (i in 0 until w * (rows + 2)) {
                    val c = src[i]
                    src[i] = (0xFF shl 24) or (curve[(c shr 16) and 255] shl 16) or
                        (curve[(c shr 8) and 255] shl 8) or curve[c and 255]
                }
                var (prev, cur, next) = Triple(lumas[0], lumas[1], lumas[2])
                ImageEnhance.lumaRow(src, 0, prev)
                ImageEnhance.lumaRow(src, w, cur)
                for (row in 0 until rows) {
                    ImageEnhance.lumaRow(src, (row + 2) * w, next)
                    ImageEnhance.sharpenRow(prev, cur, next, src, (row + 1) * w, dst, row * w, amount)
                    val free = prev
                    prev = cur
                    cur = next
                    next = free
                }
                synchronized(bitmap) { bitmap.setPixels(dst, 0, w, 0, top, w, rows) }
            }
            process
        }
    }

    /** Strip-wise bicubic resample to at least [target] pixels, on up to four threads. */
    private fun resize(source: Bitmap, target: Long): Bitmap {
        val (dw, dh) = ImageEnhance.sizeFor(source.width, source.height, target)
        val out = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888)
        val stripRows = 48
        val plan = ImageEnhance.resizePlan(source.width, dw)
        Parallel.strips(dh, stripRows) {
            val dst = IntArray(dw * stripRows)
            val src = IntArray(source.width * (stripRows + 8))
            val workspace = ImageEnhance.resizeWorkspace(plan)
            val process = { top: Int, rows: Int ->
                val from = ((top + 0.5f) * source.height / dh - 0.5f).toInt().minus(2)
                    .coerceIn(0, source.height - 1)
                val to = ((top + rows - 0.5f) * source.height / dh - 0.5f).toInt().plus(3)
                    .coerceIn(0, source.height - 1)
                synchronized(source) {
                    source.getPixels(src, 0, source.width, 0, from, source.width, to - from + 1)
                }
                ImageEnhance.resizeRows(
                    src, source.width, source.height, from, dst, dw, dh, top, rows, plan, workspace,
                )
                synchronized(out) { out.setPixels(dst, 0, dw, 0, top, dw, rows) }
            }
            process
        }
        return out
    }

    /** Profile and palette colour matrices, then the preset table, all in place. */
    private fun applyPaletteAndFilter(bitmap: Bitmap, request: ProcessRequest) {
        val matrix = ColorMatrix(request.palette.matrix())
        val (saturation, contrast, warmth) = when (request.processingProfile) {
            PhotoProcessingProfile.NATURAL -> Triple(1.0f, 1.0f, 0f)
            PhotoProcessingProfile.CRISP_25MP -> Triple(1.05f, 1.04f, 0f)
            PhotoProcessingProfile.VIVID -> Triple(1.2f, 1.08f, 0f)
            PhotoProcessingProfile.FILM -> Triple(0.92f, 0.96f, 3f)
        }
        val profile = ColorMatrix().apply { setSaturation(saturation) }
        val offset = (1f - contrast) * 128f
        profile.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, offset + warmth,
                    0f, contrast, 0f, 0f, offset,
                    0f, 0f, contrast, 0f, offset - warmth,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
        )
        matrix.preConcat(profile)

        val identity = ColorMatrix().array
        val changesColour = matrix.array.indices.any { abs(matrix.array[it] - identity[it]) > 0.0001f }
        val m = matrix.array
        val filter = request.filter
        val engine = if (filter.id != FilterCatalog.DEFAULT_FILTER.id && request.filterIntensity > 0.01f) {
            PresetLuts.engine(context, filter, bitmap.width, bitmap.height, request.filterIntensity)
        } else {
            null
        }
        if (!changesColour && engine == null) return

        val width = bitmap.width
        val stripRows = 64
        Parallel.strips(bitmap.height, stripRows) {
            val pixels = IntArray(width * stripRows)
            val process = { top: Int, rows: Int ->
                synchronized(bitmap) { bitmap.getPixels(pixels, 0, width, 0, top, width, rows) }
                if (changesColour) applyMatrix(pixels, width * rows, m)
                engine?.apply(pixels, top, rows)
                synchronized(bitmap) { bitmap.setPixels(pixels, 0, width, 0, top, width, rows) }
            }
            process
        }
    }

    private fun applyMatrix(pixels: IntArray, count: Int, m: FloatArray) {
        for (i in 0 until count) {
            val c = pixels[i]
            val r = ((c shr 16) and 255).toFloat()
            val g = ((c shr 8) and 255).toFloat()
            val b = (c and 255).toFloat()
            pixels[i] = (c and (0xFF shl 24)) or
                ((m[0] * r + m[1] * g + m[2] * b + m[4] + 0.5f).toInt().coerceIn(0, 255) shl 16) or
                ((m[5] * r + m[6] * g + m[7] * b + m[9] + 0.5f).toInt().coerceIn(0, 255) shl 8) or
                (m[10] * r + m[11] * g + m[12] * b + m[14] + 0.5f).toInt().coerceIn(0, 255)
        }
    }

    private fun applyOpticalWatermark(source: Bitmap, request: ProcessRequest): Bitmap {
        val barHeight = (min(source.width, source.height) * 0.078f).roundToInt().coerceAtLeast(72)
        val out = Bitmap.createBitmap(source.width, source.height + barHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.parseColor("#0B0B0F"))
        canvas.drawBitmap(source, 0f, 0f, null)

        val pad = barHeight * 0.5f
        val textY = source.height + barHeight * 0.61f

        // Subtle gold aperture line accent
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D4AF37")
            strokeWidth = max(2f, barHeight * 0.025f)
        }
        canvas.drawLine(pad, source.height.toFloat(), out.width - pad, source.height.toFloat(), accentPaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F6F6F9")
            textSize = barHeight * 0.34f
            isFakeBoldText = true
            letterSpacing = 0.08f
        }
        canvas.drawText(request.watermark.name.trim().ifEmpty { "LUMA VAULT" }, pad, textY, brandPaint)

        val lens = request.activeLens
        val mp = String.format(Locale.US, "%.1fMP", (source.width.toLong() * source.height.toLong()) / 1_000_000f)
        val stamp = Watermark.stamp(request.watermark, Date())
        val infoText = buildString {
            if (stamp.isNotEmpty()) append("$stamp  ·  ")
            if (lens != null) append("${lens.equiv35mm}mm  f/${String.format(Locale.US, "%.1f", lens.apertureFStop)}  ")
            append(mp)
            if (request.lighting != LightingMode.OFF) append("  ·  ${request.lighting.title}")
            if (request.filter.id != FilterCatalog.DEFAULT_FILTER.id) append("  ·  ${request.filter.name}")
        }
        val infoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C7A84A")
            textSize = barHeight * 0.25f
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.04f
        }
        // Shrink the details if a long name leaves too little room
        val logo = if (request.watermark.showLogo) Watermark.loadImage(context) else null
        val logoHeight = barHeight * 0.5f
        val logoSpace = if (logo != null) Watermark.logoWidth(logo, logoHeight) + pad * 0.4f else 0f
        val room = out.width - pad * 3 - logoSpace -
            brandPaint.measureText(request.watermark.name.trim().ifEmpty { "LUMA VAULT" })
        val needed = infoPaint.measureText(infoText)
        if (needed > room && room > 0) infoPaint.textSize *= room / needed
        canvas.drawText(infoText, out.width - pad, textY, infoPaint)
        if (logo != null) {
            // Just before the date and time, which lead the right-hand text
            val x = out.width - pad - infoPaint.measureText(infoText) - logoSpace
            Watermark.drawLogo(canvas, logo, x, textY - infoPaint.textSize * 0.33f, logoHeight)
            logo.recycle()
        }
        return out
    }

    private fun writeExifMetadata(file: File, request: ProcessRequest, width: Int, height: Int) {
        try {
            val exif = ExifInterface(file.absolutePath)
            val dateFormat = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
            val now = dateFormat.format(Date())
            exif.setAttribute(ExifInterface.TAG_DATETIME, now)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, now)
            exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
            exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
            exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Luma Vault Camera")
            exif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, width.toString())
            exif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, height.toString())
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            request.activeLens?.let { lens ->
                val fNum = lens.apertureFStop
                exif.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.2f", fNum))
                exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${(lens.focalLengthMm * 100).roundToInt()}/100")
                exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, lens.equiv35mm.toString())
            }
            val comment = "Light=${request.lighting.title}; Filter=${request.filter.name}; Res=${request.resolutionMode.label}; Profile=${request.processingProfile.label}"
            exif.setAttribute(ExifInterface.TAG_USER_COMMENT, comment)
            exif.saveAttributes()
        } catch (_: Exception) {
        }
    }

    private fun saveToMediaStore(
        tempFile: File,
        fileName: String,
        width: Int,
        height: Int,
        request: ProcessRequest,
    ): CapturedPhoto {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, if (fileName.endsWith(".heic")) "image/heic" else "image/jpeg")
            put(MediaStore.Images.Media.WIDTH, width)
            put(MediaStore.Images.Media.HEIGHT, height)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/LumaVault")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val uri: Uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("Could not create MediaStore entry")

        resolver.openOutputStream(uri)?.use { out ->
            tempFile.inputStream().use { input ->
                input.copyTo(out)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val done = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, done, null, null)
        }

        val mpValue = (width.toLong() * height.toLong()) / 1_000_000f
        val mpLabel = String.format(Locale.US, "%.1f MP", mpValue)
        val exifSummary = buildString {
            request.activeLens?.let { append("${it.equiv35mm}mm · ") }
            append(mpLabel)
            if (request.lighting != LightingMode.OFF) {
                append(" · ${request.lighting.title}")
            }
            if (request.filter.id != FilterCatalog.DEFAULT_FILTER.id) {
                append(" · ${request.filter.name}")
            }
        }

        return CapturedPhoto(
            uri = uri,
            displayName = fileName,
            dateAddedSec = System.currentTimeMillis() / 1000L,
            width = width,
            height = height,
            sizeBytes = tempFile.length(),
            megapixelsLabel = mpLabel,
            exifSummary = exifSummary,
        )
    }

    private companion object {
        const val MAX_OUTPUT_PIXELS = 50_000_000L
    }
}
