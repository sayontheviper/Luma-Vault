package com.example.camera

import android.graphics.RectF
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.content.res.ResourcesCompat
import com.example.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

enum class FrameStyle(val label: String, val paper: Int) {
    NORMAL("Normal", 0xFFF7F6F2.toInt()),
    VINTAGE("Vintage", 0xFFEBDDBD.toInt()),
    WRINKLED("Wrinkled", 0xFFF1EEE6.toInt()),
    SPOTS("Spots", 0xFFF2ECDD.toInt()),
}

enum class CaptionFont(val label: String, val font: Int, val size: Float) {
    CAVEAT("Caveat", R.font.wm_caveat, 1.15f),
    DANCING("Dancing", R.font.wm_dancing_script, 1f),
    VIBES("Great Vibes", R.font.wm_great_vibes, 1.15f),
}

enum class CaptionInk(val label: String, val colour: Int) {
    OFF_BLACK("Off black", 0xFF45413D.toInt()),
    MATTE_BLACK("Matte black", 0xFF151515.toInt()),
}

/** A Polaroid-like border round the picture, with a memory written along the bottom. */
data class Polaroid(
    val style: FrameStyle = FrameStyle.NORMAL,
    val caption: String = "",
    val font: CaptionFont = CaptionFont.CAVEAT,
    val ink: CaptionInk = CaptionInk.OFF_BLACK,
    /** Border width, as a multiple of the usual one. */
    val width: Float = 1f,
)

object PolaroidFrame {

    const val MIN_WIDTH = 0.3f
    const val MAX_WIDTH = 2.2f

    /** A new, larger bitmap: paper, its wear, the picture, then the writing. */
    fun add(context: Context, picture: Bitmap, polaroid: Polaroid): Bitmap {
        val short = min(picture.width, picture.height)
        val scale = polaroid.width.coerceIn(MIN_WIDTH, MAX_WIDTH)
        val usual = short * 0.065f
        val side = (usual * scale).roundToInt().coerceAtLeast(4)
        // The foot changes less, so that there is always room to write
        val foot = (short * 0.24f * (0.7f + 0.3f * scale)).roundToInt()
        val width = picture.width + side * 2
        val height = picture.height + side + foot
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(polaroid.style.paper)
        // The same wear every time, so the preview matches the saved photo
        val random = Random(polaroid.style.ordinal + 7)
        when (polaroid.style) {
            FrameStyle.NORMAL -> Unit
            FrameStyle.VINTAGE -> age(canvas, width, height, random)
            FrameStyle.WRINKLED -> wrinkle(canvas, width, height, usual, random)
            FrameStyle.SPOTS -> spot(canvas, width, height, usual, side, foot, random)
        }
        val window = RectF(side.toFloat(), side.toFloat(), (side + picture.width).toFloat(), (side + picture.height).toFloat())
        canvas.drawBitmap(picture, null, window, Paint(Paint.FILTER_BITMAP_FLAG))
        val edge = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, short * 0.002f)
            color = 0x40000000
        }
        canvas.drawRect(side.toFloat(), side.toFloat(), (side + picture.width).toFloat(), (side + picture.height).toFloat(), edge)

        val words = polaroid.caption.trim()
        if (words.isNotEmpty()) {
            val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                typeface = ResourcesCompat.getFont(context, polaroid.font.font)
                color = polaroid.ink.colour
                textAlign = Paint.Align.CENTER
                textSize = foot * 0.42f * polaroid.font.size
            }
            val room = width - side * 4f
            val wide = text.measureText(words)
            if (wide > room) text.textSize *= room / wide
            val metrics = text.fontMetrics
            val middle = side + picture.height + foot / 2f
            canvas.drawText(words, width / 2f, middle - (metrics.ascent + metrics.descent) / 2f, text)
        }
        return out
    }

    private fun blot(canvas: Canvas, x: Float, y: Float, radius: Float, colour: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(x, y, radius, colour, colour and 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(x, y, radius, paint)
    }

    /** Yellowed, browning towards the edges. */
    private fun age(canvas: Canvas, width: Int, height: Int, random: Random) {
        val reach = max(width, height) * 0.72f
        val shade = Paint().apply {
            shader = RadialGradient(
                width / 2f, height / 2f, reach,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, 0x77805A28), floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
        repeat(26) {
            blot(canvas, random.nextFloat() * width, random.nextFloat() * height,
                min(width, height) * (0.05f + random.nextFloat() * 0.12f), 0x22906830)
        }
    }

    /** Creases: each a jagged line with light on one side and shadow on the other. */
    private fun wrinkle(canvas: Canvas, width: Int, height: Int, side: Float, random: Random) {
        repeat(40) {
            blot(canvas, random.nextFloat() * width, random.nextFloat() * height, side * (1f + random.nextFloat() * 2f),
                if (it % 2 == 0) 0x30000000 else 0x60FFFFFF)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        repeat(46) {
            var x = random.nextFloat() * width
            var y = random.nextFloat() * height
            val step = side * (0.4f + random.nextFloat() * 0.6f)
            val dx = (random.nextFloat() - 0.5f) * 2f
            val dy = (random.nextFloat() - 0.5f) * 2f
            val path = Path().apply { moveTo(x, y) }
            repeat(6) {
                x += dx * step + (random.nextFloat() - 0.5f) * step
                y += dy * step + (random.nextFloat() - 0.5f) * step
                path.lineTo(x, y)
            }
            paint.strokeWidth = side * 0.05f
            paint.color = 0x38000000
            canvas.drawPath(path, paint)
            path.offset(side * 0.05f, side * 0.05f)
            paint.color = 0xB0FFFFFF.toInt()
            canvas.drawPath(path, paint)
        }
    }

    /** Brown foxing spots, gathered on the border where they can be seen. */
    private fun spot(canvas: Canvas, width: Int, height: Int, grain: Float, side: Int, foot: Int, random: Random) {
        fun spotAt(x: Float, y: Float) {
            val big = random.nextFloat() < 0.08f
            val radius = grain * (if (big) 0.35f else 0.04f + random.nextFloat() * 0.13f)
            val alpha = 40 + random.nextInt(if (big) 40 else 120)
            blot(canvas, x, y, radius * 1.5f, Color.argb(alpha, 122, 78, 36))
        }
        repeat(90) { spotAt(random.nextFloat() * width, height - random.nextFloat() * foot) }
        repeat(50) { spotAt(random.nextFloat() * width, random.nextFloat() * side) }
        repeat(70) { spotAt(random.nextFloat() * side, random.nextFloat() * height) }
        repeat(70) { spotAt(width - random.nextFloat() * side, random.nextFloat() * height) }
    }
}
