package com.cinecam.app

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.hypot
import kotlin.random.Random

data class Filter(
    val name: String,
    val sat: Float = 1f,
    val contrast: Float = 1f,
    val bright: Float = 0f,
    val r: Float = 1f,
    val g: Float = 1f,
    val b: Float = 1f,
    val vignette: Float = 0f,
    val grain: Float = 0f
) {
    fun colorMatrix(): ColorMatrix {
        val cm = ColorMatrix()
        cm.setSaturation(sat)
        val t = (-0.5f * contrast + 0.5f) * 255f + bright * 255f
        val c = ColorMatrix(
            floatArrayOf(
                contrast * r, 0f, 0f, 0f, t,
                0f, contrast * g, 0f, 0f, t,
                0f, 0f, contrast * b, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(c)
        return cm
    }
}

object Filters {
    val list = listOf(
        Filter("Original"),
        Filter("Cinematic", 1.1f, 1.2f, -0.03f, 1.07f, 1.0f, 0.93f, 0.30f, 0.08f),
        Filter("Blockbuster", 1.25f, 1.3f, -0.04f, 1.10f, 1.02f, 0.90f, 0.35f, 0.05f),
        Filter("Anamorphic", 1.05f, 1.2f, -0.02f, 0.92f, 0.98f, 1.15f, 0.30f, 0.06f),
        Filter("Kodak Film", 0.95f, 1.1f, 0.02f, 1.08f, 1.0f, 0.86f, 0.20f, 0.20f),
        Filter("Fuji Film", 1.05f, 1.08f, 0f, 0.95f, 1.05f, 1.02f, 0.15f, 0.18f),
        Filter("Vintage 70s", 0.8f, 0.95f, 0.06f, 1.12f, 1.0f, 0.8f, 0.35f, 0.25f),
        Filter("Noir", 0f, 1.5f, -0.04f, 1f, 1f, 1f, 0.45f, 0.22f),
        Filter("Silver Screen", 0f, 1.15f, 0.04f, 1f, 1f, 1f, 0.25f, 0.15f),
        Filter("Sepia", 0.3f, 1.05f, 0f, 1.2f, 1.0f, 0.75f, 0.30f, 0.10f),
        Filter("Cyberpunk", 1.5f, 1.2f, 0f, 1.1f, 0.85f, 1.3f, 0.30f, 0f),
        Filter("Matrix", 0.6f, 1.25f, 0f, 0.75f, 1.2f, 0.8f, 0.35f, 0.10f),
        Filter("Studio Bright", 1.05f, 1.05f, 0.06f, 1.02f, 1.02f, 1.02f),
        Filter("Studio Pro", 0.95f, 1.1f, 0.03f, 1.03f, 1.0f, 0.98f, 0.10f),
        Filter("Moody", 0.75f, 1.25f, -0.08f, 0.95f, 1.0f, 1.08f, 0.40f),
        Filter("Bleach Bypass", 0.45f, 1.4f, 0f, 1f, 1f, 1f, 0.25f, 0.15f),
        Filter("Sunset", 1.2f, 1.1f, 0.02f, 1.2f, 0.98f, 0.8f, 0.15f),
        Filter("Arctic", 0.9f, 1.1f, 0.03f, 0.88f, 1.0f, 1.2f),
        Filter("Pastel", 0.7f, 0.85f, 0.1f, 1.05f, 1.02f, 1.05f),
        Filter("Polaroid", 0.9f, 0.9f, 0.08f, 1.08f, 1.02f, 0.9f, 0.25f, 0.15f),
        Filter("Horror", 0.5f, 1.35f, -0.1f, 0.85f, 1.05f, 0.85f, 0.50f, 0.20f),
        Filter("Vivid HDR", 1.5f, 1.2f),
        Filter("Dramatic", 0.85f, 1.45f, -0.05f, 1f, 1f, 1f, 0.40f),
        Filter("VHS", 1.2f, 0.9f, 0.04f, 1.05f, 0.95f, 1.05f, 0.20f, 0.35f)
    )
}

object FilterEngine {
    private val noiseCache = HashMap<Int, Bitmap>()

    private fun noise(strength: Float): Bitmap {
        val key = (strength * 100).toInt()
        return noiseCache.getOrPut(key) {
            val s = 256
            val px = IntArray(s * s)
            val rnd = Random(42)
            for (i in px.indices) {
                val v = rnd.nextInt(256)
                px[i] = Color.argb((strength * 110).toInt().coerceIn(0, 255), v, v, v)
            }
            Bitmap.createBitmap(px, s, s, Bitmap.Config.ARGB_8888)
        }
    }

    /** Colour grade + vignette + film grain + optional 2.39:1 scope bars. */
    fun apply(src: Bitmap, f: Filter, bars: Boolean): Bitmap {
        if (f.name == "Original" && !bars) return src
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        p.colorFilter = ColorMatrixColorFilter(f.colorMatrix())
        c.drawBitmap(src, 0f, 0f, p)

        if (f.vignette > 0f) {
            val vp = Paint()
            val radius = hypot(w.toFloat(), h.toFloat()) / 2f
            vp.shader = RadialGradient(
                w / 2f, h / 2f, radius,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb((255 * f.vignette).toInt(), 0, 0, 0)),
                floatArrayOf(0.55f, 1f), Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vp)
        }
        if (f.grain > 0f) {
            val gp = Paint()
            gp.shader = BitmapShader(noise(f.grain), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gp)
        }
        if (bars) {
            val visible = w / 2.39f
            val bh = (h - visible) / 2f
            if (bh > 0f) {
                val bp = Paint().apply { color = Color.BLACK }
                c.drawRect(0f, 0f, w.toFloat(), bh, bp)
                c.drawRect(0f, h - bh, w.toFloat(), h.toFloat(), bp)
            }
        }
        return out
    }

    /** Converts an Android 4x5 ColorMatrix to a column-major 4x4 RGBA matrix (offset folded into alpha column). */
    fun toRgbMatrix(cm: ColorMatrix): FloatArray {
        val a = cm.array
        val m = FloatArray(16)
        for (i in 0..2) {
            for (j in 0..2) m[j * 4 + i] = a[i * 5 + j]
            m[3 * 4 + i] = a[i * 5 + 4] / 255f
        }
        m[3 * 4 + 3] = 1f
        return m
    }
}
