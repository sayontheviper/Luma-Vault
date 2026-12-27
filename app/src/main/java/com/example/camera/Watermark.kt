package com.example.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.WatermarkConfig
import com.example.model.WatermarkPosition
import com.example.model.WatermarkStyle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Draws the overlay watermarks; the same code renders saved photos and the settings preview. */
object Watermark {

    private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024

    private fun imageFile(context: Context) = File(context.filesDir, "watermark_image")

    fun hasImage(context: Context) = imageFile(context).exists()

    /** Copies a picked PNG/APNG into app storage. Returns false if it is not a usable image. */
    fun importImage(context: Context, uri: Uri): Boolean = runCatching {
        val temp = File(context.cacheDir, "watermark_import")
        try {
            context.contentResolver.openInputStream(uri)!!.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= MAX_IMAGE_BYTES) { "Image too large" }
                        output.write(buffer, 0, read)
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0)
            temp.copyTo(imageFile(context), overwrite = true)
            true
        } finally {
            temp.delete()
        }
    }.getOrDefault(false)

    /** "27 Dec 2026  ·  17:05", or whichever parts are switched on. */
    fun stamp(config: WatermarkConfig, time: Date): String = listOfNotNull(
        if (config.showDate) SimpleDateFormat("d MMM yyyy", Locale.US).format(time) else null,
        if (config.showTime) SimpleDateFormat("HH:mm", Locale.US).format(time) else null,
    ).joinToString("  ·  ")

    /** Draws an overlay style onto a mutable bitmap. FRAME is handled by the photo processor. */
    fun draw(context: Context, target: Bitmap, config: WatermarkConfig, time: Date = Date()) {
        val canvas = Canvas(target)
        val short = minOf(target.width, target.height).toFloat()
        val unit = short * 0.045f * config.scale
        val margin = short * 0.045f
        val maxWidth = target.width - 2 * margin
        val baseline = target.height - margin
        val name = config.name.trim()
        val date = stamp(config, time)

        fun paint(font: Int, size: Float, color: Int = Color.WHITE, spacing: Float = 0f) =
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                typeface = ResourcesCompat.getFont(context, font) ?: Typeface.DEFAULT
                textSize = size
                this.color = color
                letterSpacing = spacing
                setShadowLayer(size * 0.12f, 0f, size * 0.04f, 0x99000000.toInt())
            }

        fun left(width: Float) = when (config.position) {
            WatermarkPosition.LEFT -> margin
            WatermarkPosition.CENTER -> (target.width - width) / 2f
            WatermarkPosition.RIGHT -> target.width - margin - width
        }

        fun line(text: String, p: Paint, y: Float) {
            val width = p.measureText(text)
            if (width > maxWidth) p.textSize *= maxWidth / width
            canvas.drawText(text, left(p.measureText(text)), y, p)
        }

        // Name on top, date underneath
        fun stacked(namePaint: Paint, datePaint: Paint, gap: Float) {
            var y = baseline
            if (date.isNotEmpty()) {
                line(date, datePaint, y)
                y -= datePaint.textSize + gap
            }
            if (name.isNotEmpty()) line(name, namePaint, y)
        }

        val small = paint(R.font.plus_jakarta_sans, unit * 0.55f, spacing = 0.18f)
        when (config.style) {
            WatermarkStyle.FRAME -> Unit
            WatermarkStyle.FILM_DATE -> {
                val film = paint(R.font.wm_vt323, unit * 1.25f, Color.rgb(255, 150, 40), 0.05f)
                film.setShadowLayer(unit * 0.3f, 0f, 0f, Color.argb(190, 255, 80, 0))
                val text = listOfNotNull(
                    name.ifEmpty { null },
                    if (config.showDate) SimpleDateFormat("''yy MM dd", Locale.US).format(time) else null,
                    if (config.showTime) SimpleDateFormat("HH:mm", Locale.US).format(time) else null,
                ).joinToString("  ")
                line(text, film, baseline)
            }
            WatermarkStyle.SIGNATURE ->
                stacked(paint(R.font.wm_great_vibes, unit * 2.1f), small, unit * 0.35f)
            WatermarkStyle.SCRIPT ->
                stacked(paint(R.font.wm_dancing_script, unit * 1.6f), small, unit * 0.35f)
            WatermarkStyle.HANDWRITTEN ->
                stacked(
                    paint(R.font.wm_caveat, unit * 1.7f),
                    paint(R.font.wm_caveat, unit * 0.9f),
                    unit * 0.1f,
                )
            WatermarkStyle.EDITORIAL -> {
                val title = paint(R.font.wm_playfair_italic, unit * 1.35f)
                val caps = paint(R.font.plus_jakarta_sans, unit * 0.48f, Color.rgb(232, 204, 130), 0.3f)
                stacked(title, caps, unit * 0.65f)
                if (name.isNotEmpty() && date.isNotEmpty()) {
                    val rule = unit * 2.4f
                    val y = baseline - caps.textSize - unit * 0.42f
                    val x = left(rule)
                    canvas.drawRect(x, y, x + rule, y + maxOf(1f, unit * 0.05f), caps)
                }
            }
            WatermarkStyle.MINIMAL -> {
                val text = listOf(name.uppercase(Locale.getDefault()), date)
                    .filter { it.isNotEmpty() }.joinToString("   |   ")
                line(text, paint(R.font.space_grotesk, unit * 0.65f, spacing = 0.22f), baseline)
            }
            WatermarkStyle.IMAGE -> {
                var y = baseline
                if (date.isNotEmpty()) {
                    line(date, small, y)
                    y -= small.textSize + unit * 0.3f
                }
                drawImage(context, canvas, config, short, y, ::left)
            }
        }
    }

    private fun drawImage(
        context: Context,
        canvas: Canvas,
        config: WatermarkConfig,
        short: Float,
        bottom: Float,
        left: (Float) -> Float,
    ) {
        val file = imageFile(context)
        if (!file.exists()) return
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
        // For an APNG this is its first frame, which is what a still photo can hold
        val image = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return
        var width = short * 0.24f * config.scale
        var height = width * image.height / image.width
        val maxHeight = short * 0.35f
        if (height > maxHeight) {
            width *= maxHeight / height
            height = maxHeight
        }
        val x = left(width)
        canvas.drawBitmap(image, null, RectF(x, bottom - height, x + width, bottom), Paint(Paint.FILTER_BITMAP_FLAG))
        image.recycle()
    }
}
