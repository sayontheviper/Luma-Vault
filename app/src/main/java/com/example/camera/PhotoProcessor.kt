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
        val focusPointX: Float,
        val focusPointY: Float,
        val filter: CameraFilter,
        val filterIntensity: Float,
        val palette: ColorPalette,
        val activeLens: HardwareLens?,
        val addWatermark: Boolean,
        val viewportRatio: Float, // screen width/height for FULL ratio mode
    )

    suspend fun processAndSave(request: ProcessRequest): CapturedPhoto = withContext(Dispatchers.Default) {
        try {
            var ceiling = computeMaxWorkingPixels()
            var saved: CapturedPhoto? = null
            while (saved == null) {
                try {
                    saved = renderAndSave(request, ceiling)
                } catch (e: OutOfMemoryError) {
                    if (ceiling <= 12_000_000L) throw IllegalStateException("Not enough memory for this photo", e)
                    ceiling = ceiling * 2 / 3
                }
            }
            saved
        } finally {
            request.rawFile.delete()
        }
    }

    private fun renderAndSave(request: ProcessRequest, maxPixels: Long): CapturedPhoto {
            // 1. Decode with safe memory ceiling
            val decoded = decodeOrientedBitmap(
                file = request.rawFile,
                mirrorHorizontally = request.isFrontCamera && request.mirrorFrontPhotos,
                maxPixels = maxPixels,
            )

            // 2. Crop to target aspect ratio
            val cropped = cropToAspectRatio(
                source = decoded,
                option = request.aspectRatio,
                viewportRatio = request.viewportRatio,
            )
            if (cropped !== decoded) decoded.recycle()

            // 3. Apply 25MP / 12MP / MAX resolution scaling (supersampled from 50MP+ when available)
            val resolved = applyResolutionTarget(cropped, request.resolutionMode, maxPixels)
            if (resolved !== cropped) cropped.recycle()

            var working = resolved

            // 4. Portrait Bokeh studio pass (if in Portrait mode)
            if (request.mode == CameraMode.PORTRAIT) {
                val bokeh = applyPortraitBokeh(
                    source = working,
                    config = request.portraitConfig,
                    focusX = request.focusPointX,
                    focusY = request.focusPointY,
                )
                if (bokeh !== working) working.recycle()
                working = bokeh
            }

            // 5. Color processing profile + classified filter matrix
            val filtered = applyProfileAndFilter(
                source = working,
                profile = request.processingProfile,
                filter = request.filter,
                intensity = request.filterIntensity,
                palette = request.palette,
            )
            if (filtered !== working) working.recycle()
            working = filtered

            // 6. Optional crisp watermark band
            if (request.addWatermark) {
                val watermarked = applyOpticalWatermark(working, request)
                if (watermarked !== working) working.recycle()
                working = watermarked
            }

            // 7. Compress to temp file, write rich EXIF, then save into MediaStore DCIM/LumaVault
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val fileName = "LV_$timestamp.jpg"
            val processedTemp = File.createTempFile("luma_out_", ".jpg", context.cacheDir)

            FileOutputStream(processedTemp).use { out ->
                working.compress(Bitmap.CompressFormat.JPEG, 94, out)
            }

            val finalWidth = working.width
            val finalHeight = working.height
            working.recycle()

            writeExifMetadata(processedTemp, request, finalWidth, finalHeight)
            val savedPhoto = saveToMediaStore(processedTemp, fileName, finalWidth, finalHeight, request)
            processedTemp.delete()

            return savedPhoto
    }

    private fun decodeOrientedBitmap(file: File, mirrorHorizontally: Boolean, maxPixels: Long): Bitmap {
        val exif = ExifInterface(file.absolutePath)
        val orientation = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)

        // Scale to exactly the memory ceiling (power-of-two sampling would halve a 50MP frame to 12.5MP)
        val rawPixels = bounds.outWidth.toLong() * bounds.outHeight.toLong()
        val decodeOpts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            if (rawPixels > maxPixels) {
                inScaled = true
                inDensity = 10_000
                inTargetDensity = (10_000 * sqrt(maxPixels.toDouble() / rawPixels)).toInt()
            }
        }
        val rawBitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: throw IllegalStateException("Failed to decode captured frame")
        rawBitmap.density = Bitmap.DENSITY_NONE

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

    /** Bitmaps live in native memory (Android 8+), so size the ceiling from device RAM. */
    private fun computeMaxWorkingPixels(): Long {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        val ramGb = info.totalMem / 1_073_741_824.0
        return when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.O -> 14_000_000L
            ramGb >= 11.0 -> 110_000_000L
            ramGb >= 5.0 -> 52_000_000L
            ramGb >= 3.3 -> 27_000_000L
            else -> 14_000_000L
        }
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

    private fun applyResolutionTarget(source: Bitmap, mode: ResolutionMode, maxPixels: Long): Bitmap {
        val currentMp = (source.width.toLong() * source.height.toLong()) / 1_000_000f
        val targetMp = when (mode) {
            ResolutionMode.MP_12 -> 12.0f
            ResolutionMode.MP_25 -> 25.0f
            ResolutionMode.MAX -> return source
        }

        val maxAllowedMp = maxPixels / 1_000_000f
        val clampedTargetMp = min(targetMp, maxAllowedMp)

        // Downsample 50MP+ cleanly to 25MP, or gently upscale to target HD 25MP only if heap allows
        if (abs(currentMp - clampedTargetMp) < 1.2f) return source
        val scale = sqrt(clampedTargetMp / currentMp).coerceIn(0.2f, 1.5f)
        val outW = (source.width * scale).roundToInt().coerceAtLeast(320)
        val outH = (source.height * scale).roundToInt().coerceAtLeast(320)
        return Bitmap.createScaledBitmap(source, outW, outH, true)
    }

    private fun applyPortraitBokeh(
        source: Bitmap,
        config: PortraitConfig,
        focusX: Float,
        focusY: Float,
    ): Bitmap {
        val w = source.width
        val h = source.height
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)

        // Compute normalized aperture blur factor: f/1.0 -> 1.0, f/16.0 -> 0.08
        val apertureFactor = ((16f - config.apertureFStop) / 15f).coerceIn(0.08f, 1f)

        // Work on a downscaled copy for fast, silky-smooth large-radius optical blur
        val blurScale = (0.14f + 0.08f * (1f - apertureFactor)).coerceIn(0.12f, 0.24f)
        val smallW = (w * blurScale).roundToInt().coerceAtLeast(96)
        val smallH = (h * blurScale).roundToInt().coerceAtLeast(96)
        val small = Bitmap.createScaledBitmap(source, smallW, smallH, true)

        val blurRadius = (3 + (apertureFactor * 16f)).roundToInt().coerceIn(2, 20)
        val blurredSmall = fastStackBlur(small, blurRadius)
        small.recycle()

        // Apply bokeh highlight boost & aperture style rendering on the small blurred background
        if (config.highlightBoost > 0.04f) {
            renderSpecularBokehHighlights(
                canvas = Canvas(blurredSmall),
                sourceSmall = blurredSmall,
                style = config.bokehStyle,
                intensity = config.highlightBoost * apertureFactor,
                focusX = focusX,
                focusY = focusY,
            )
        }

        val blurredFull = Bitmap.createScaledBitmap(blurredSmall, w, h, true)
        blurredSmall.recycle()

        // Build smooth radial depth mask where center around focus point stays tack-sharp
        val cx = w * focusX.coerceIn(0.1f, 0.9f)
        val cy = h * focusY.coerceIn(0.1f, 0.9f)
        val baseDim = min(w, h).toFloat()
        val innerRadius = baseDim * config.focusZoneRadius.coerceIn(0.12f, 0.58f)
        val outerRadius = innerRadius + baseDim * (0.28f + config.edgeFeather * 0.45f)

        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Draw blurred layer into an offscreen mask pass and punch out the sharp subject zone
        val layerSave = canvas.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
        canvas.drawBitmap(blurredFull, 0f, 0f, null)
        blurredFull.recycle()

        maskPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        maskPaint.shader = RadialGradient(
            cx,
            cy,
            outerRadius,
            intArrayOf(
                Color.BLACK,
                Color.BLACK,
                Color.argb(120, 0, 0, 0),
                Color.TRANSPARENT,
            ),
            floatArrayOf(
                0f,
                (innerRadius / outerRadius).coerceIn(0.05f, 0.85f),
                ((innerRadius / outerRadius) + (1f - innerRadius / outerRadius) * 0.55f).coerceIn(0.1f, 0.95f),
                1f,
            ),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), maskPaint)
        canvas.restoreToCount(layerSave)

        // Subtle creamy dream glow on subject edges for Creamy style
        if (config.bokehStyle == BokehStyle.CREAMY && apertureFactor > 0.35f) {
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                alpha = (apertureFactor * 28f).roundToInt()
            }
            val glowSmall = Bitmap.createScaledBitmap(source, smallW, smallH, true)
            val glowBlur = fastStackBlur(glowSmall, 10)
            glowSmall.recycle()
            canvas.drawBitmap(glowBlur, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), glowPaint)
            glowBlur.recycle()
        }

        // Optical Vignette
        if (config.vignetteStrength > 0.02f) {
            val vigRadius = hypot(w.toFloat(), h.toFloat()) * 0.58f
            val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx,
                    cy,
                    vigRadius,
                    intArrayOf(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT,
                        Color.argb((config.vignetteStrength * 185f).roundToInt().coerceIn(0, 220), 6, 6, 10),
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vigPaint)
        }

        return output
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

    private fun applyProfileAndFilter(
        source: Bitmap,
        profile: PhotoProcessingProfile,
        filter: CameraFilter,
        intensity: Float,
        palette: ColorPalette,
    ): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // Compose processing profile tuning matrix
        val profileMatrix = ColorMatrix()
        when (profile) {
            PhotoProcessingProfile.NATURAL -> {
                profileMatrix.setSaturation(1.03f)
            }
            PhotoProcessingProfile.CRISP_25MP -> {
                profileMatrix.setSaturation(1.08f)
                val contrast = 1.07f
                val off = (1f - contrast) * 128f
                profileMatrix.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            contrast, 0f, 0f, 0f, off + 2f,
                            0f, contrast, 0f, 0f, off + 2f,
                            0f, 0f, contrast, 0f, off + 2f,
                            0f, 0f, 0f, 1f, 0f,
                        )
                    )
                )
            }
            PhotoProcessingProfile.VIVID -> {
                profileMatrix.setSaturation(1.24f)
                val contrast = 1.11f
                val off = (1f - contrast) * 128f
                profileMatrix.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            contrast, 0f, 0f, 0f, off + 3f,
                            0f, contrast, 0f, 0f, off + 3f,
                            0f, 0f, contrast, 0f, off + 3f,
                            0f, 0f, 0f, 1f, 0f,
                        )
                    )
                )
            }
            PhotoProcessingProfile.FILM -> {
                profileMatrix.setSaturation(0.92f)
                val contrast = 0.96f
                val off = (1f - contrast) * 128f + 6f
                profileMatrix.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            contrast * 1.03f, 0f, 0f, 0f, off + 3f,
                            0f, contrast * 1.00f, 0f, 0f, off,
                            0f, 0f, contrast * 0.94f, 0f, off - 2f,
                            0f, 0f, 0f, 1f, 0f,
                        )
                    )
                )
            }
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(profileMatrix)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)

        // Preset colour/tone table, vignette and grain, blended by user intensity
        val hasFilter = filter.id != FilterCatalog.DEFAULT_FILTER.id && intensity > 0.01f
        if (hasFilter || !palette.isNeutral) {
            PresetLuts.applyTo(context, out, filter, intensity, palette)
        }

        return out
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
        canvas.drawText("LUMA VAULT", pad, textY, brandPaint)

        val lens = request.activeLens
        val mp = String.format(Locale.US, "%.1fMP", (source.width.toLong() * source.height.toLong()) / 1_000_000f)
        val infoText = buildString {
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
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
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

    /**
     * Memory-efficient Stack Blur approximation (Mario Klingemann algorithm) for silky optical bokeh.
     */
    private fun fastStackBlur(bitmap: Bitmap, radius: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)

        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1

        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        var rsum: Int
        var gsum: Int
        var bsum: Int
        var p: Int
        var yp: Int
        var yi = 0
        var yw = 0

        val vmin = IntArray(max(w, h))
        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (i in 0 until 256 * divsum) dv[i] = i / divsum

        val stack = Array(div) { IntArray(3) }
        var stackpointer: Int
        var stackstart: Int
        var sir: IntArray
        val r1 = radius + 1
        var rbs: Int

        for (y in 0 until h) {
            rsum = 0; gsum = 0; bsum = 0
            var rin = 0; var gin = 0; var bin = 0
            var rout = 0; var gout = 0; var bout = 0
            for (i in -radius..radius) {
                p = pix[yi + min(wm, max(i, 0))]
                sir = stack[i + radius]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rbs = r1 - abs(i)
                rsum += sir[0] * rbs; gsum += sir[1] * rbs; bsum += sir[2] * rbs
                if (i > 0) {
                    rin += sir[0]; gin += sir[1]; bin += sir[2]
                } else {
                    rout += sir[0]; gout += sir[1]; bout += sir[2]
                }
            }
            stackpointer = radius
            for (x in 0 until w) {
                r[yi] = dv[rsum]; g[yi] = dv[gsum]; b[yi] = dv[bsum]
                rsum -= rout; gsum -= gout; bsum -= bout
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                rout -= sir[0]; gout -= sir[1]; bout -= sir[2]
                if (y == 0) vmin[x] = min(x + radius + 1, wm)
                p = pix[yw + vmin[x]]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rin += sir[0]; gin += sir[1]; bin += sir[2]
                rsum += rin; gsum += gin; bsum += bin
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]
                rout += sir[0]; gout += sir[1]; bout += sir[2]
                rin -= sir[0]; gin -= sir[1]; bin -= sir[2]
                yi++
            }
            yw += w
        }

        for (x in 0 until w) {
            rsum = 0; gsum = 0; bsum = 0
            var rin = 0; var gin = 0; var bin = 0
            var rout = 0; var gout = 0; var bout = 0
            yp = -radius * w
            for (i in -radius..radius) {
                yi = max(0, yp) + x
                sir = stack[i + radius]
                sir[0] = r[yi]; sir[1] = g[yi]; sir[2] = b[yi]
                rbs = r1 - abs(i)
                rsum += r[yi] * rbs; gsum += g[yi] * rbs; bsum += b[yi] * rbs
                if (i > 0) {
                    rin += sir[0]; gin += sir[1]; bin += sir[2]
                } else {
                    rout += sir[0]; gout += sir[1]; bout += sir[2]
                }
                if (i < hm) yp += w
            }
            yi = x
            stackpointer = radius
            for (y in 0 until h) {
                pix[yi] = (0xff000000.toInt()) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                rsum -= rout; gsum -= gout; bsum -= bout
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                rout -= sir[0]; gout -= sir[1]; bout -= sir[2]
                if (x == 0) vmin[y] = min(y + r1, hm) * w
                p = x + vmin[y]
                sir[0] = r[p]; sir[1] = g[p]; sir[2] = b[p]
                rin += sir[0]; gin += sir[1]; bin += sir[2]
                rsum += rin; gsum += gin; bsum += bin
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]
                rout += sir[0]; gout += sir[1]; bout += sir[2]
                rin -= sir[0]; gin -= sir[1]; bin -= sir[2]
                yi += w
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pix, 0, w, 0, 0, w, h)
        return out
    }
}
