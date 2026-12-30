package com.autonomous.brsim.ui.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * Cyberpunk glowing sparkline chart displaying AI score progression across matches.
 */
class PerformanceChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var values: List<Int> = emptyList()

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1B2D4A")
        strokeWidth = 1.5f
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00F0FF")
        style = Paint.Style.STROKE
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF2A85")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7D9CBE")
        textSize = 24f
        textAlign = Paint.Align.CENTER
    }
    private val linePath = Path()
    private val fillPath = Path()

    fun setScores(chronologicalScores: List<Int>) {
        values = chronologicalScores.takeLast(24)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val padX = 24f
        val padTop = 26f
        val padBottom = 26f
        val chartW = w - padX * 2f
        val chartH = h - padTop - padBottom

        // Horizontal reference lines
        for (i in 0..3) {
            val y = padTop + chartH * (i / 3f)
            canvas.drawLine(padX, y, w - padX, y, gridPaint)
        }

        if (values.isEmpty()) {
            canvas.drawText("شغّل الذكاء الاصطناعي لعرض منحنى التطور عبر المباريات", w * 0.5f, h * 0.52f, textPaint)
            return
        }

        val maxV = maxOf(values.maxOrNull() ?: 600, 600).toFloat()
        val minV = minOf(values.minOrNull() ?: 0, 0).toFloat()
        val range = (maxV - minV).coerceAtLeast(100f)

        linePath.reset()
        fillPath.reset()

        val n = values.size
        val stepX = if (n > 1) chartW / (n - 1) else 0f

        for (i in values.indices) {
            val x = if (n > 1) padX + i * stepX else w * 0.5f
            val frac = (values[i] - minV) / range
            val y = padTop + chartH * (1f - frac.coerceIn(0f, 1f))
            if (i == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, padTop + chartH)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }

        val lastX = if (n > 1) padX + (n - 1) * stepX else w * 0.5f
        fillPath.lineTo(lastX, padTop + chartH)
        fillPath.close()

        fillPaint.shader = LinearGradient(
            0f, padTop, 0f, padTop + chartH,
            Color.parseColor("#5500F0FF"),
            Color.parseColor("#0000F0FF"),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(linePath, linePaint)

        for (i in values.indices) {
            val x = if (n > 1) padX + i * stepX else w * 0.5f
            val frac = (values[i] - minV) / range
            val y = padTop + chartH * (1f - frac.coerceIn(0f, 1f))
            dotPaint.color = if (i == values.lastIndex) Color.parseColor("#00E676") else Color.parseColor("#FF2A85")
            canvas.drawCircle(x, y, if (i == values.lastIndex) 7f else 4.2f, dotPaint)
        }
    }
}
