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
import com.example.model.BokehStyle
import com.example.model.CameraFilter
import com.example.model.CameraMode
import com.example.model.CapturedPhoto
import com.example.model.ColorPalette
import com.example.model.FilterCatalog
import com.example.model.HardwareLens
import com.example.model.PhotoProcessingProfile
import com.example.model.PortraitConfig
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
 *  - 50MP -> 25MP supersampling (or crisp high-res targeting)
 *  - Tonal curve & processing profiles (Natural / Crisp 25MP / Vivid / Film)
 *  - Fast strip-based unsharp mask sharpening for razor 25MP micro-contrast
 *  - Full Portrait bokeh rendering (6 optical bokeh styles + highlight boost + depth zone)
 *  - Preset lookup table with vignette and grain
 *  - Optional Luma Vault optical watermark strip
 *  - Zero-permission MediaStore saving to DCIM/LumaVault with preserved EXIF tags
 */
class PhotoProcessor(private val context: Context) {

    data class ProcessRequest(
        val rawFile: File,
        val isFrontCamera: Boolean,
        val mirrorFrontPhotos: Boolean,
        val aspectRatio: AspectRatioOption,
        val resolutionMode: ResolutionMode,
        val processingProfile: PhotoProcessingProfile,
        val mode: CameraMode,
        val portraitConfig: PortraitConfig,
        val palette: ColorPalette,
        val focusPointX: Float,
        val focusPointY: Float,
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
            val rawPixels = bounds.outWidth.toLong() * bounds.outHeight.toLong()

            try {
                render(request, rawPixels)
            } catch (_: OutOfMemoryError) {
                saveOriginal(request, bounds.outWidth, bounds.outHeight)
            }
        } finally {
            request.rawFile.delete()
        }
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
            request.copy(filter = FilterCatalog.DEFAULT_FILTER, mode = CameraMode.PHOTO),
        ).copy(note = "original camera file, no effects (not enough memory to edit)")
    }

    private fun render(request: ProcessRequest, rawPixels: Long): CapturedPhoto {
            var note: String? = null
            // 1. Decode with safe memory ceiling
            val decoded = decodeOrientedBitmap(
                file = request.rawFile,
                mirrorHorizontally = request.isFrontCamera && request.mirrorFrontPhotos,
                targetPixels = decodePixels(request),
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

            // 3. Denoise, sharpen and tone at native resolution, before any resampling
            enhance(working, request.processingProfile)

            // 4. Portrait: face retouch, then subject separation
            if (request.mode == CameraMode.PORTRAIT) {
                val faces = FaceRetouch.detect(working)
                val faceScale = max(1f, max(working.width, working.height) / 1280f)
                if (request.portraitConfig.skinSmoothing > 0.01f) {
                    FaceRetouch.apply(working, faces, faceScale, request.portraitConfig.skinSmoothing)
                }
                note = applyPortraitBokeh(
                    output = working,
                    config = request.portraitConfig,
                    faces = faces,
                    faceScale = faceScale,
                    focusX = request.focusPointX,
                    focusY = request.focusPointY,
                )
            }

            // 5. Exact output size: 12MP never enlarges, 25MP is always delivered
            val pixels = working.width.toLong() * working.height
            val target = if (request.resolutionMode == ResolutionMode.MP_12) {
                min(12_000_000L, pixels)
            } else {
                TARGET_PIXELS
            }
            if (abs(pixels - target) > 100_000L || pixels < target) {
                if (rawPixels < target && note == null) {
                    note = "phone gave the app ${String.format(Locale.US, "%.1f", rawPixels / 1_000_000f)}MP, enlarged"
                }
                val resized = resize(working, target)
                working.recycle()
                working = resized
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
                    working.compress(Bitmap.CompressFormat.JPEG, 94, out)
                }
                writeExifMetadata(file, request, finalWidth, finalHeight)
            }
            working.recycle()

            val savedPhoto = saveToMediaStore(processedTemp, fileName, finalWidth, finalHeight, request)
            processedTemp.delete()

            return savedPhoto.copy(note = note)
    }

    /** Enough pixels that the frame still holds the output size after the aspect crop. */
    private fun decodePixels(request: ProcessRequest): Long {
        val output = if (request.resolutionMode == ResolutionMode.MP_12) 12_000_000L else TARGET_PIXELS
        val option = request.aspectRatio
        // Long side over short side of the requested frame
        val ratio = if (option == AspectRatioOption.FULL) {
            request.viewportRatio.takeIf { it > 0.1f }?.let { max(it, 1f / it) } ?: (16f / 9f)
        } else {
            max(option.ratioWidth, option.ratioHeight) / min(option.ratioWidth, option.ratioHeight)
        }
        val kept = min(ratio / (4f / 3f), (4f / 3f) / ratio).coerceIn(0.5f, 1f)
        return (output / kept).toLong()
    }

    private fun decodeOrientedBitmap(file: File, mirrorHorizontally: Boolean, targetPixels: Long): Bitmap {
        val exif = ExifInterface(file.absolutePath)
        val orientation = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)

        // Respect device RAM ceiling while allowing true 25MP (~6000x4200) captures on capable devices
        val maxPixelsAllowed = computeMaxWorkingPixels()
        val rawPixels = bounds.outWidth.toLong() * bounds.outHeight.toLong()
        // Scale while decoding to exactly the pixels needed. Power-of-two sampling would turn
        // a 50MP frame into 12.5MP.
        val wanted = min(targetPixels, maxPixelsAllowed)
        val decodeOpts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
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

    /** Tone curve plus noise-aware sharpening, in place, holding only three rows at a time. */
    private fun enhance(bitmap: Bitmap, profile: PhotoProcessingProfile) {
        val w = bitmap.width
        val h = bitmap.height
        val thumb = Bitmap.createScaledBitmap(bitmap, 256, 256, true)
        val sample = IntArray(256 * 256)
        thumb.getPixels(sample, 0, 256, 0, 0, 256, 256)
        if (thumb !== bitmap) thumb.recycle()
        val curve = ImageEnhance.toneCurve(sample)

        val amount = when (profile) {
            PhotoProcessingProfile.NATURAL -> 0.35f
            PhotoProcessingProfile.CRISP_25MP -> 0.7f
            PhotoProcessingProfile.VIVID -> 0.55f
            PhotoProcessingProfile.FILM -> 0.2f
        }

        fun read(y: Int, into: IntArray) {
            bitmap.getPixels(into, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val c = into[x]
                into[x] = (0xFF shl 24) or (curve[(c shr 16) and 255] shl 16) or
                    (curve[(c shr 8) and 255] shl 8) or curve[c and 255]
            }
        }

        var prev = IntArray(w)
        var cur = IntArray(w)
        var next = IntArray(w)
        val out = IntArray(w)
        read(0, cur)
        cur.copyInto(prev)
        for (y in 0 until h) {
            if (y + 1 < h) read(y + 1, next) else cur.copyInto(next)
            ImageEnhance.sharpenRow(prev, cur, next, out, amount)
            bitmap.setPixels(out, 0, w, 0, y, w, 1)
            val free = prev
            prev = cur
            cur = next
            next = free
        }
    }

    /** Strip-wise bicubic resample to at least [target] pixels, on up to four threads. */
    private fun resize(source: Bitmap, target: Long): Bitmap {
        val (dw, dh) = ImageEnhance.sizeFor(source.width, source.height, target)
        val out = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888)
        val workers = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val stripRows = 48
        var failure: Throwable? = null
        val threads = List(workers) { worker ->
            Thread {
                try {
                    val dst = IntArray(dw * stripRows)
                    var top = worker * stripRows
                    while (top < dh) {
                        val rows = min(stripRows, dh - top)
                        val from = ((top + 0.5f) * source.height / dh - 0.5f).toInt().minus(2)
                            .coerceIn(0, source.height - 1)
                        val to = ((top + rows - 0.5f) * source.height / dh - 0.5f).toInt().plus(3)
                            .coerceIn(0, source.height - 1)
                        val src = IntArray(source.width * (to - from + 1))
                        synchronized(source) {
                            source.getPixels(src, 0, source.width, 0, from, source.width, to - from + 1)
                        }
                        ImageEnhance.resizeRows(src, source.width, source.height, from, dst, dw, dh, top, rows)
                        synchronized(out) { out.setPixels(dst, 0, dw, 0, top, dw, rows) }
                        top += workers * stripRows
                    }
                } catch (t: Throwable) {
                    failure = t
                }
            }.apply { start() }
        }
        threads.forEach { it.join() }
        failure?.let { throw it }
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

        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        val canvas = Canvas(bitmap)
        var top = 0
        while (top < bitmap.height) {
            val rows = min(128, bitmap.height - top)
            val strip = Bitmap.createBitmap(bitmap, 0, top, bitmap.width, rows)
                .let { if (it === bitmap) it.copy(Bitmap.Config.ARGB_8888, false) else it }
            canvas.drawBitmap(strip, 0f, top.toFloat(), paint)
            strip.recycle()
            top += rows
        }

        val filter = request.filter
        if (filter.id != FilterCatalog.DEFAULT_FILTER.id && request.filterIntensity > 0.01f) {
            PresetLuts.applyTo(context, bitmap, filter, request.filterIntensity)
        }
    }

    /** Keeps the detected subject sharp and blurs everything else. */
    private fun applyPortraitBokeh(
        output: Bitmap,
        config: PortraitConfig,
        faces: List<Face>,
        faceScale: Float,
        focusX: Float,
        focusY: Float,
    ): String? {
        val w = output.width
        val h = output.height
        val scale = min(1f, 1536f / max(w, h))
        val sw = (w * scale).roundToInt()
        val sh = (h * scale).roundToInt()
        val small = Bitmap.createScaledBitmap(output, sw, sh, true)
        val pixels = IntArray(sw * sh)
        small.getPixels(pixels, 0, sw, 0, 0, sw, sh)

        val segmented = try {
            SubjectSeparator.segment(context, small)
        } catch (e: Exception) {
            Log.w("PhotoProcessor", "Subject segmentation unavailable", e)
            if (small !== output) small.recycle()
            return "no blur: subject detection failed"
        }
        val mask = segmented.mask
        if (mask.count { it > 0.5f } < mask.size / 100) {
            if (small !== output) small.recycle()
            return "no blur: no subject found"
        }

        // Detection coordinates -> full image -> mask.
        FaceRetouch.protectFaces(mask, sw, sh, faces, faceScale * sw / w)

        val (coefA, coefB) = PortraitMath.edgeCoefficients(pixels, mask, sw, sh, r = 8, eps = 0.0004f)

        // The background is soft anyway, so it is blurred at a smaller size than the edge.
        val bgScale = min(1f, 1280f / max(sw, sh))
        val bw = (sw * bgScale).roundToInt()
        val bh = (sh * bgScale).roundToInt()
        val smaller = Bitmap.createScaledBitmap(small, bw, bh, true)
        val bgSource = IntArray(bw * bh)
        smaller.getPixels(bgSource, 0, bw, 0, 0, bw, bh)
        if (smaller !== small) smaller.recycle()
        if (small !== output) small.recycle()

        val alpha = FloatArray(sw * sh) {
            PortraitMath.shape(coefA[it] * PortraitMath.luminance(pixels[it]) + coefB[it], config.edgeFeather)
        }
        // Widened slightly so subject colour cannot bleed into the blur as a halo.
        val bgAlpha = PortraitMath.resample(alpha, sw, sh, bw, bh)
        val spread = PortraitMath.boxMean(bgAlpha, bw, bh, 3)
        for (i in bgAlpha.indices) bgAlpha[i] = max(bgAlpha[i], min(1f, spread[i] * 2.5f))

        val apertureFactor = ((16f - config.apertureFStop) / 15f).coerceIn(0.08f, 1f)
        val creamy = if (config.bokehStyle == BokehStyle.CREAMY) 1.3f else 1f
        val radius = (max(bw, bh) * 0.018f * apertureFactor * creamy).roundToInt().coerceAtLeast(1)
        val bgPixels = PortraitMath.blurBackground(bgSource, bgAlpha, bw, bh, radius)

        // Aperture-style highlights are drawn on the background only, so they never cover the subject.
        if (config.highlightBoost > 0.04f) {
            val bg = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            bg.setPixels(bgPixels, 0, bw, 0, 0, bw, bh)
            renderSpecularBokehHighlights(
                canvas = Canvas(bg),
                sourceSmall = bg,
                style = config.bokehStyle,
                intensity = config.highlightBoost * apertureFactor,
                focusX = focusX,
                focusY = focusY,
            )
            bg.getPixels(bgPixels, 0, bw, 0, 0, bw, bh)
            bg.recycle()
        }

        val strip = IntArray(w * 64)
        var top = 0
        while (top < h) {
            val rows = min(64, h - top)
            output.getPixels(strip, 0, w, 0, top, w, rows)
            PortraitMath.composite(
                strip, w, h, top, rows, bgPixels, bw, bh, coefA, coefB, sw, sh, config.edgeFeather,
            )
            output.setPixels(strip, 0, w, 0, top, w, rows)
            top += rows
        }

        if (config.vignetteStrength > 0.02f) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * focusX, h * focusY, hypot(w.toFloat(), h.toFloat()) * 0.58f,
                    intArrayOf(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT,
                        Color.argb((config.vignetteStrength * 185f).roundToInt().coerceIn(0, 220), 6, 6, 10),
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            Canvas(output).drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        }
        return if (segmented.basic) "basic portrait model used (large model could not run)" else null
    }

    private fun renderSpecularBokehHighlights(
        canvas: Canvas,
        sourceSmall: Bitmap,
        style: BokehStyle,
        intensity: Float,
        focusX: Float,
        focusY: Float,
    ) {
        val w = sourceSmall.width
        val h = sourceSmall.height
        val step = max(6, min(w, h) / 28)
        val pixels = IntArray(w * h)
        sourceSmall.getPixels(pixels, 0, w, 0, 0, w, h)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }

        val cx = w * focusX
        val cy = h * focusY
        val baseDiscRadius = max(3f, min(w, h) * 0.022f)

        var y = step
        while (y < h - step) {
            var x = step
            while (x < w - step) {
                val c = pixels[y * w + x]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                val distNorm = hypot(x - cx, y - cy) / (min(w, h) * 0.55f)
                if (luma > 205f && distNorm > 0.42f) {
                    val alpha = ((luma - 205f) / 50f * intensity * 92f).roundToInt().coerceIn(8, 120)
                    paint.color = Color.argb(alpha, min(255, r + 15), min(255, g + 15), min(255, b + 15))
                    val rad = baseDiscRadius * (0.7f + 0.65f * distNorm.coerceAtMost(1.4f))

                    when (style) {
                        BokehStyle.NATURAL -> {
                            canvas.drawCircle(x.toFloat(), y.toFloat(), rad, paint)
                        }
                        BokehStyle.CREAMY -> {
                            canvas.drawCircle(x.toFloat(), y.toFloat(), rad * 1.25f, paint)
                        }
                        BokehStyle.HEXAGON -> {
                            drawPolygonBokeh(canvas, x.toFloat(), y.toFloat(), rad * 1.05f, 6, paint)
                        }
                        BokehStyle.ANAMORPHIC -> {
                            val oval = RectF(x - rad * 1.65f, y - rad * 0.62f, x + rad * 1.65f, y + rad * 0.62f)
                            canvas.drawOval(oval, paint)
                        }
                        BokehStyle.SWIRLY -> {
                            val angle = kotlin.math.atan2(y - cy, x - cx) + (Math.PI / 2.0).toFloat()
                            canvas.save()
                            canvas.translate(x.toFloat(), y.toFloat())
                            canvas.rotate(Math.toDegrees(angle.toDouble()).toFloat())
                            val catEye = RectF(-rad * 1.45f, -rad * 0.58f, rad * 1.45f, rad * 0.58f)
                            canvas.drawOval(catEye, paint)
                            canvas.restore()
                        }
                        BokehStyle.STARBURST -> {
                            drawStarburstBokeh(canvas, x.toFloat(), y.toFloat(), rad * 1.45f, paint)
                        }
                    }
                }
                x += step
            }
            y += step
        }
    }

    private fun drawPolygonBokeh(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        sides: Int,
        paint: Paint,
    ) {
        val path = Path()
        for (i in 0 until sides) {
            val angle = (Math.PI * 2.0 * i / sides) - Math.PI / 6.0
            val px = cx + (cos(angle) * radius).toFloat()
            val py = cy + (sin(angle) * radius).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawStarburstBokeh(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        paint: Paint,
    ) {
        val path = Path()
        val points = 6
        for (i in 0 until points * 2) {
            val r = if (i % 2 == 0) radius else radius * 0.28f
            val angle = Math.PI * i / points
            val px = cx + (cos(angle) * r).toFloat()
            val py = cy + (sin(angle) * r).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        canvas.drawPath(path, paint)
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
            if (request.mode == CameraMode.PORTRAIT) append("  ·  ${request.portraitConfig.bokehStyle.label}")
            if (request.filter.id != FilterCatalog.DEFAULT_FILTER.id) append("  ·  ${request.filter.name}")
        }
        val infoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C7A84A")
            textSize = barHeight * 0.25f
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.04f
        }
        // Shrink the details if a long name leaves too little room
        val room = out.width - pad * 3 - brandPaint.measureText(request.watermark.name.trim().ifEmpty { "LUMA VAULT" })
        val needed = infoPaint.measureText(infoText)
        if (needed > room && room > 0) infoPaint.textSize *= room / needed
        canvas.drawText(infoText, out.width - pad, textY, infoPaint)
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
                val fNum = if (request.mode == CameraMode.PORTRAIT) request.portraitConfig.apertureFStop else lens.apertureFStop
                exif.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.2f", fNum))
                exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${(lens.focalLengthMm * 100).roundToInt()}/100")
                exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, lens.equiv35mm.toString())
            }
            val comment = "Mode=${request.mode.label}; Filter=${request.filter.name}; Res=${request.resolutionMode.label}; Profile=${request.processingProfile.label}"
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
            if (request.mode == CameraMode.PORTRAIT) {
                append(" · f/${String.format(Locale.US, "%.1f", request.portraitConfig.apertureFStop)}")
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
        const val TARGET_PIXELS = 25_000_000L
    }
}
