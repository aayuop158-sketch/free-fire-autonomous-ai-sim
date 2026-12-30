package com.autonomous.brsim.ui.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.autonomous.brsim.core.model.AgentState

/**
 * Displays real-time Utility AI decision scores as sleek glowing Cyberpunk bars.
 */
class UtilityBarsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var scores: Map<AgentState, Float> = emptyMap()
    private var activeState: AgentState = AgentState.IDLE

    private val entries = listOf(
        AgentState.ENGAGE to "اشتباك",
        AgentState.ROTATE_ZONE to "الزون",
        AgentState.RETREAT_HEAL to "علاج",
        AgentState.TAKE_COVER to "احتماء",
        AgentState.LOOT to "عتاد",
        AgentState.EXPLORE to "استكشاف"
    )

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#182742") }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CFE4FA")
        textSize = 26f
        textAlign = Paint.Align.RIGHT
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00F0FF")
        textSize = 23f
        textAlign = Paint.Align.LEFT
    }
    private val rect = RectF()

    fun update(scores: Map<AgentState, Float>, activeState: AgentState) {
        this.scores = scores
        this.activeState = activeState
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val colCount = 2
        val rowCount = 3
        val colW = w / colCount
        val rowH = h / rowCount

        val normalizedActive = when (activeState) {
            AgentState.STRAFE_DUEL -> AgentState.ENGAGE
            else -> activeState
        }

        for ((idx, pair) in entries.withIndex()) {
            val (state, label) = pair
            val col = idx % colCount
            val row = idx / colCount
            val xStart = col * colW + 14f
            val xEnd = (col + 1) * colW - 14f
            val yCenter = row * rowH + rowH * 0.52f

            val raw = (scores[state] ?: 0f).coerceIn(0f, 1.45f)
            val pct = (raw / 1.45f).coerceIn(0f, 1f)
            val isWinner = state == normalizedActive

            val labelRight = xEnd
            val barRight = labelRight - 96f
            val barLeft = xStart + 58f
            val barH = 12f
            val barTop = yCenter - barH * 0.5f

            labelPaint.color = if (isWinner) Color.parseColor("#00F0FF") else Color.parseColor("#9AB5D1")
            labelPaint.isFakeBoldText = isWinner
            canvas.drawText(label, labelRight, yCenter + 8f, labelPaint)

            if (barRight > barLeft + 20f) {
                rect.set(barLeft, barTop, barRight, barTop + barH)
                canvas.drawRoundRect(rect, 6f, 6f, bgPaint)

                val fillW = (barRight - barLeft) * pct
                if (fillW > 2f) {
                    barPaint.color = when {
                        isWinner -> Color.parseColor("#00F0FF")
                        state == AgentState.ROTATE_ZONE -> Color.parseColor("#FF2A85")
                        state == AgentState.RETREAT_HEAL -> Color.parseColor("#00E676")
                        state == AgentState.ENGAGE -> Color.parseColor("#FFB800")
                        else -> Color.parseColor("#6A7DFF")
                    }
                    rect.set(barRight - fillW, barTop, barRight, barTop + barH)
                    canvas.drawRoundRect(rect, 6f, 6f, barPaint)
                }
            }

            valuePaint.color = if (isWinner) Color.parseColor("#00E676") else Color.parseColor("#7E9BBE")
            canvas.drawText(String.format(java.util.Locale.US, "%.0f%%", pct * 100f), xStart, yCenter + 7f, valuePaint)
        }
    }
}
