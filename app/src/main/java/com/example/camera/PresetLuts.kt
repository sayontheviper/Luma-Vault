package com.example.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import com.example.model.CameraFilter
import com.example.model.ColorPalette
import com.example.model.FilterCatalog

/** Loads preset lookup tables from assets and applies them to photos and the live preview. */
object PresetLuts {

    fun load(context: Context, filter: CameraFilter): ByteArray =
        context.assets.open("luts/${filter.id}.lut").use { it.readBytes() }

    /** The filter's table at [intensity] with the user's palette applied on top. */
    fun table(context: Context, filter: CameraFilter, intensity: Float, palette: ColorPalette): ByteArray {
        val preset = if (filter.id == FilterCatalog.DEFAULT_FILTER.id) null else load(context, filter)
        return palette.bake(preset, intensity, LutEngine.SIZE)
    }

    /** Renders filter and palette into the mutable [bitmap] in place, using all CPU cores. */
    fun applyTo(context: Context, bitmap: Bitmap, filter: CameraFilter, intensity: Float, palette: ColorPalette) {
        val width = bitmap.width
        val height = bitmap.height
        val engine = LutEngine(
            table(context, filter, intensity, palette), width, height, intensity,
            filter.grainAmount, filter.grainSize,
            filter.vignetteAmount, filter.vignetteMidpoint, filter.vignetteFeather,
            tableMix = 1f,
        )
        val workers = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val stripRows = 64
        var failure: Throwable? = null
        val threads = List(workers) { worker ->
            Thread {
                try {
                    val pixels = IntArray(width * stripRows)
                    var top = worker * stripRows
                    while (top < height) {
                        val rows = minOf(stripRows, height - top)
                        synchronized(bitmap) { bitmap.getPixels(pixels, 0, width, 0, top, width, rows) }
                        engine.apply(pixels, top, rows)
                        synchronized(bitmap) { bitmap.setPixels(pixels, 0, width, 0, top, width, rows) }
                        top += workers * stripRows
                    }
                } catch (t: Throwable) {
                    failure = t
                }
            }.apply { start() }
        }
        threads.forEach { it.join() }
        failure?.let { throw it }
    }

    private const val PREVIEW_SHADER = """
        uniform shader content;
        uniform shader lut;
        uniform float amount;

        half4 main(float2 p) {
            half4 c = content.eval(p);
            float3 s = clamp(float3(c.rgb) / max(float(c.a), 0.001), 0.0, 1.0) * 16.0;
            float b0 = floor(s.b);
            float b1 = min(b0 + 1.0, 16.0);
            float2 uv = s.rg + float2(0.5, 0.5);
            float3 low = float3(lut.eval(uv + float2(b0 * 17.0, 0.0)).rgb);
            float3 high = float3(lut.eval(uv + float2(b1 * 17.0, 0.0)).rgb);
            float3 graded = mix(low, high, s.b - b0) * float(c.a);
            return half4(half3(mix(float3(c.rgb), graded, amount)), c.a);
        }
    """

    /** Exact colour preview of the table on Android 13+. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun previewEffect(table: ByteArray, intensity: Float): RenderEffect {
        val n = LutEngine.SIZE
        val pixels = IntArray(n * n * n)
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            val o = ((b * n + g) * n + r) * 3
            pixels[g * n * n + b * n + r] = Color.rgb(
                table[o].toInt() and 0xFF,
                table[o + 1].toInt() and 0xFF,
                table[o + 2].toInt() and 0xFF,
            )
        }
        val strip = Bitmap.createBitmap(pixels, n * n, n, Bitmap.Config.ARGB_8888)
        val lutShader = BitmapShader(strip, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
        val shader = RuntimeShader(PREVIEW_SHADER)
        shader.setInputBuffer("lut", lutShader)
        shader.setFloatUniform("amount", intensity.coerceIn(0f, 1f))
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }
}
