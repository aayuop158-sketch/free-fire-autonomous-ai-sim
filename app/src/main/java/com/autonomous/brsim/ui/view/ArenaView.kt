package com.autonomous.brsim.ui.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.autonomous.brsim.core.model.ItemType
import com.autonomous.brsim.core.model.ObstacleKind
import com.autonomous.brsim.core.model.SimulationSnapshot
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hardware-accelerated Cyberpunk tactical arena renderer.
 * Draws terrain, landmarks, safe zone, exploration heatmap, A* AI route,
 * loot items, combatants, vision cone, target lock reticle, projectiles, and VFX.
 */
class ArenaView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var showHeatmap: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var showAiPath: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    private var snapshot: SimulationSnapshot? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#070C17") }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#13253E")
        strokeWidth = 1.2f
    }
    private val buildingFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#14223B") }
    private val buildingStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2F6491")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val crateFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#27203B") }
    private val crateStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7E57C2")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val rockFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B2838") }
    private val rockStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4D6A8A")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val heatPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stormPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#44FF2A85")
        style = Paint.Style.FILL
    }
    private val zoneRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF2A85")
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
    }
    private val targetZonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#AA00F0FF")
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
    }
    private val pathPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC00F0FF")
        style = Paint.Style.STROKE
        strokeWidth = 2.6f
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }
    private val conePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2200F0FF")
        style = Paint.Style.FILL
    }
    private val lootPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lootTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 15f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val landmarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6698BFE0")
        textSize = 18f
        textAlign = Paint.Align.CENTER
    }
    private val agentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val heroGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4400F0FF")
        style = Paint.Style.FILL
    }
    private val hpBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#AA09111D") }
    private val hpPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val projPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vfxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF2A85")
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
    }
    private val hudCornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00F0FF")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val stormPath = Path()
    private val routePath = Path()
    private val conePath = Path()
    private val tempRect = RectF()
    private val hpRect = RectF()

    fun updateSnapshot(newSnapshot: SimulationSnapshot) {
        snapshot = newSnapshot
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val hSize = MeasureSpec.getSize(heightMeasureSpec)
        val targetH = when (hMode) {
            MeasureSpec.EXACTLY -> hSize
            MeasureSpec.AT_MOST -> minOf(w, hSize)
            else -> w
        }
        setMeasuredDimension(w, targetH)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val snap = snapshot ?: run {
            canvas.drawColor(Color.parseColor("#070C17"))
            return
        }

        val viewW = width.toFloat()
        val viewH = height.toFloat()
        val arenaPx = minOf(viewW, viewH) - 12f
        if (arenaPx <= 20f) return

        val ox = (viewW - arenaPx) * 0.5f
        val oy = (viewH - arenaPx) * 0.5f
        val scale = arenaPx / snap.worldSize

        canvas.drawColor(Color.parseColor("#050911"))

        canvas.save()
        canvas.translate(ox, oy)
        canvas.clipRect(0f, 0f, arenaPx, arenaPx)

        // Arena base background
        canvas.drawRect(0f, 0f, arenaPx, arenaPx, bgPaint)

        // Subtle exploration heatmap overlay
        if (showHeatmap) {
            val dim = snap.gridDim
            val cellPx = arenaPx / dim
            for (cy in 0 until dim) {
                for (cx in 0 until dim) {
                    val v = snap.explorationGrid[cy * dim + cx]
                    if (v > 0.06f) {
                        val alpha = (v * 52f).toInt().coerceIn(0, 56)
                        heatPaint.color = Color.argb(alpha, 0, 240, 255)
                        canvas.drawRect(cx * cellPx, cy * cellPx, (cx + 1) * cellPx, (cy + 1) * cellPx, heatPaint)
                    }
                }
            }
        }

        // Tactical grid lines
        val gridCount = 12
        val stepPx = arenaPx / gridCount
        for (i in 0..gridCount) {
            val p = i * stepPx
            canvas.drawLine(p, 0f, p, arenaPx, gridPaint)
            canvas.drawLine(0f, p, arenaPx, p, gridPaint)
        }

        // Landmark Arabic labels
        for (lm in snap.landmarks) {
            canvas.drawText(lm.nameAr, lm.pos.x * scale, lm.pos.y * scale - 18f, landmarkPaint)
        }

        // Terrain obstacles
        for (ob in snap.obstacles) {
            tempRect.set(ob.left * scale, ob.top * scale, ob.right * scale, ob.bottom * scale)
            when (ob.kind) {
                ObstacleKind.BUILDING -> {
                    canvas.drawRoundRect(tempRect, 4f, 4f, buildingFill)
                    canvas.drawRoundRect(tempRect, 4f, 4f, buildingStroke)
                }
                ObstacleKind.WALL -> {
                    canvas.drawRect(tempRect, buildingFill)
                    canvas.drawRect(tempRect, buildingStroke)
                }
                ObstacleKind.CRATE -> {
                    canvas.drawRoundRect(tempRect, 3f, 3f, crateFill)
                    canvas.drawRoundRect(tempRect, 3f, 3f, crateStroke)
                }
                ObstacleKind.ROCK -> {
                    canvas.drawRoundRect(tempRect, 10f, 10f, rockFill)
                    canvas.drawRoundRect(tempRect, 10f, 10f, rockStroke)
                }
            }
        }

        // Loot items
        for (item in snap.loot) {
            if (item.pickedUp) continue
            val lx = item.pos.x * scale
            val ly = item.pos.y * scale
            val col = when (item.type) {
                ItemType.MEDKIT -> Color.parseColor("#00E676")
                ItemType.SHIELD_VEST -> Color.parseColor("#00B0FF")
                ItemType.AMMO_PACK -> Color.parseColor("#FFB800")
                ItemType.GRENADE -> Color.parseColor("#FF6D00")
                ItemType.WEAPON_SNIPER -> Color.parseColor("#FF2A85")
                else -> Color.parseColor("#B388FF")
            }
            lootPaint.color = col
            canvas.drawCircle(lx, ly, 5.2f * (scale / 0.55f).coerceIn(0.8f, 1.35f), lootPaint)
            if (item.type != ItemType.AMMO_PACK) {
                canvas.drawText(item.type.shortCode, lx, ly - 7f, lootTextPaint)
            }
        }

        val hero = snap.combatants.firstOrNull { it.isHeroAI }

        // Hero AI planned A* path & target line
        if (showAiPath && hero != null && hero.alive) {
            val path = snap.heroTelemetry.plannedPath
            if (path.isNotEmpty()) {
                routePath.reset()
                routePath.moveTo(hero.pos.x * scale, hero.pos.y * scale)
                for (wp in path) {
                    routePath.lineTo(wp.x * scale, wp.y * scale)
                }
                canvas.drawPath(routePath, pathPaint)
                val last = path.last()
                canvas.drawCircle(last.x * scale, last.y * scale, 5f, pathPaint)
            }

            // Hero vision / sensor cone
            val coneLen = 210f * scale
            val halfSpread = 0.58f
            val hx = hero.pos.x * scale
            val hy = hero.pos.y * scale
            conePath.reset()
            conePath.moveTo(hx, hy)
            val steps = 8
            for (s in 0..steps) {
                val ang = hero.facingAngle - halfSpread + (halfSpread * 2f * s / steps)
                conePath.lineTo(hx + cos(ang) * coneLen, hy + sin(ang) * coneLen)
            }
            conePath.close()
            canvas.drawPath(conePath, conePaint)
        }

        // Combatants
        val targetEnemyId = snap.heroTelemetry.targetEnemyId
        for (c in snap.combatants) {
            if (!c.alive) continue
            val cx = c.pos.x * scale
            val cy = c.pos.y * scale
            val r = if (c.isHeroAI) 9.5f else 7.6f

            if (c.isHeroAI) {
                canvas.drawCircle(cx, cy, r * 2.1f, heroGlowPaint)
            }

            val bodyColor = when {
                c.hitFlashTimer > 0f -> Color.WHITE
                c.isHeroAI -> Color.parseColor("#00F0FF")
                else -> Color.parseColor("#FF5252")
            }
            agentPaint.color = bodyColor
            canvas.drawCircle(cx, cy, r, agentPaint)

            // Facing barrel indicator
            val dirLen = r + 7f
            agentPaint.strokeWidth = if (c.isHeroAI) 3.2f else 2.2f
            canvas.drawLine(
                cx, cy,
                cx + cos(c.facingAngle) * dirLen,
                cy + sin(c.facingAngle) * dirLen,
                agentPaint
            )

            // Target lock reticle on Hero AI's active enemy
            if (showAiPath && !c.isHeroAI && c.id == targetEnemyId && hero?.alive == true) {
                val rr = r + 7f
                canvas.drawCircle(cx, cy, rr, reticlePaint)
                canvas.drawLine(cx - rr - 4f, cy, cx - rr + 3f, cy, reticlePaint)
                canvas.drawLine(cx + rr - 3f, cy, cx + rr + 4f, cy, reticlePaint)
                canvas.drawLine(cx, cy - rr - 4f, cx, cy - rr + 3f, reticlePaint)
                canvas.drawLine(cx, cy + rr - 3f, cx, cy + rr + 4f, reticlePaint)
            }

            // Compact HP bar above each combatant
            val barW = if (c.isHeroAI) 26f else 18f
            val barH = 3.5f
            val bx = cx - barW * 0.5f
            val by = cy - r - 8f
            hpRect.set(bx, by, bx + barW, by + barH)
            canvas.drawRect(hpRect, hpBgPaint)
            val hpFrac = (c.hp / c.maxHp).coerceIn(0f, 1f)
            hpPaint.color = when {
                c.isHeroAI -> Color.parseColor("#00E676")
                hpFrac > 0.5f -> Color.parseColor("#FFB800")
                else -> Color.parseColor("#FF3D57")
            }
            hpRect.set(bx, by, bx + barW * hpFrac, by + barH)
            canvas.drawRect(hpRect, hpPaint)

            if (c.isHeroAI && c.shield > 0f) {
                val sFrac = (c.shield / c.maxShield).coerceIn(0f, 1f)
                hpPaint.color = Color.parseColor("#00B0FF")
                hpRect.set(bx, by - 3.5f, bx + barW * sFrac, by - 1f)
                canvas.drawRect(hpRect, hpPaint)
            }
        }

        // Projectiles & grenades
        for (p in snap.projectiles) {
            val px = p.pos.x * scale
            val py = p.pos.y * scale
            if (p.isGrenade) {
                projPaint.color = Color.parseColor("#FFB800")
                canvas.drawCircle(px, py, 5.5f, projPaint)
            } else {
                projPaint.color = if (p.isHero) Color.parseColor("#00F0FF") else Color.parseColor("#FFD166")
                projPaint.strokeWidth = if (p.isHero) 2.8f else 2f
                val vNormLen = p.vel.length().coerceAtLeast(1f)
                val tx = px - (p.vel.x / vNormLen) * 11f
                val ty = py - (p.vel.y / vNormLen) * 11f
                canvas.drawLine(tx, ty, px, py, projPaint)
            }
        }

        // Visual effects (explosions, hits, heal rings, loot sparkles)
        for (e in snap.effects) {
            val frac = (e.life / e.maxLife).coerceIn(0f, 1f)
            val ex = e.pos.x * scale
            val ey = e.pos.y * scale
            val rgb = e.colorHex and 0x00FFFFFF
            val alpha = (frac * 210f).toInt().coerceIn(0, 255)
            vfxPaint.color = (alpha shl 24) or rgb
            if (e.isRing) {
                vfxPaint.style = Paint.Style.STROKE
                vfxPaint.strokeWidth = 2.6f * frac + 1f
                canvas.drawCircle(ex, ey, e.radius * scale * (1.15f - frac * 0.45f), vfxPaint)
            } else {
                vfxPaint.style = Paint.Style.FILL
                canvas.drawCircle(ex, ey, e.radius * scale * (0.6f + frac * 0.6f), vfxPaint)
            }
        }

        // Safe Zone storm overlay (outside circle shaded magenta)
        val zcX = snap.safeZone.center.x * scale
        val zcY = snap.safeZone.center.y * scale
        val zr = snap.safeZone.currentRadius * scale
        stormPath.reset()
        stormPath.fillType = Path.FillType.EVEN_ODD
        stormPath.addRect(0f, 0f, arenaPx, arenaPx, Path.Direction.CW)
        stormPath.addCircle(zcX, zcY, zr, Path.Direction.CCW)
        canvas.drawPath(stormPath, stormPaint)

        // Current safe zone ring
        canvas.drawCircle(zcX, zcY, zr, zoneRingPaint)

        // Next target safe zone dashed ring
        canvas.drawCircle(
            snap.safeZone.targetCenter.x * scale,
            snap.safeZone.targetCenter.y * scale,
            snap.safeZone.targetRadius * scale,
            targetZonePaint
        )

        // Cyberpunk corner brackets
        val b = 22f
        canvas.drawLine(4f, 4f, 4f + b, 4f, hudCornerPaint)
        canvas.drawLine(4f, 4f, 4f, 4f + b, hudCornerPaint)
        canvas.drawLine(arenaPx - 4f, 4f, arenaPx - 4f - b, 4f, hudCornerPaint)
        canvas.drawLine(arenaPx - 4f, 4f, arenaPx - 4f, 4f + b, hudCornerPaint)
        canvas.drawLine(4f, arenaPx - 4f, 4f + b, arenaPx - 4f, hudCornerPaint)
        canvas.drawLine(4f, arenaPx - 4f, 4f, arenaPx - 4f - b, hudCornerPaint)
        canvas.drawLine(arenaPx - 4f, arenaPx - 4f, arenaPx - 4f - b, arenaPx - 4f, hudCornerPaint)
        canvas.drawLine(arenaPx - 4f, arenaPx - 4f, arenaPx - 4f, arenaPx - 4f - b, hudCornerPaint)

        canvas.restore()
    }
}
