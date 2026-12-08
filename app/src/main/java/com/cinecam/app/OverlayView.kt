package com.cinecam.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

class OverlayView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    var grid = false
        set(v) { field = v; invalidate() }
    var bars = false
        set(v) { field = v; invalidate() }

    private val line = Paint().apply { color = Color.argb(140, 255, 255, 255); strokeWidth = 2f }
    private val bar = Paint().apply { color = Color.BLACK }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (grid) {
            for (i in 1..2) {
                canvas.drawLine(w * i / 3, 0f, w * i / 3, h, line)
                canvas.drawLine(0f, h * i / 3, w, h * i / 3, line)
            }
        }
        if (bars) {
            val visible = w / 2.39f
            val bh = (h - visible) / 2f
            if (bh > 0) {
                canvas.drawRect(0f, 0f, w, bh, bar)
                canvas.drawRect(0f, h - bh, w, h, bar)
            }
        }
    }
}
