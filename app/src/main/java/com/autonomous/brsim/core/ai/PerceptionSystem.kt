package com.autonomous.brsim.core.ai

import com.autonomous.brsim.core.model.Combatant
import com.autonomous.brsim.core.model.ItemType
import com.autonomous.brsim.core.model.LootItem
import com.autonomous.brsim.core.model.SafeZone
import com.autonomous.brsim.core.model.TerrainObstacle
import com.autonomous.brsim.core.model.Vec2
import com.autonomous.brsim.core.model.WeaponType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class PerceivedEnemy(
    val combatant: Combatant,
    val distance: Float,
    val hasLineOfSight: Boolean,
    val threatScore: Float
)

data class PerceivedLoot(
    val item: LootItem,
    val distance: Float,
    val utilityScore: Float
)

data class PerceptionFrame(
    val enemies: List<PerceivedEnemy>,
    val loot: List<PerceivedLoot>,
    val zoneUrgency: Float,
    val distanceOutsideZone: Float,
    val distanceToTargetZone: Float,
    val underFireRecently: Boolean,
    val bestCoverPoint: Vec2?,
    val explorationFrontier: Vec2
)

/**
 * Environment analysis, entity recognition, line-of-sight evaluation,
 * cover point discovery, and spatial exploration memory.
 */
class PerceptionSystem(
    private val worldSize: Float,
    val gridDim: Int = 12
) {
    private val cellSize = worldSize / gridDim
    val explorationGrid = FloatArray(gridDim * gridDim)

    fun resetMemory() {
        explorationGrid.fill(0f)
    }

    fun recordVisit(pos: Vec2, dt: Float) {
        val cx = (pos.x / cellSize).toInt().coerceIn(0, gridDim - 1)
        val cy = (pos.y / cellSize).toInt().coerceIn(0, gridDim - 1)
        val idx = cy * gridDim + cx
        explorationGrid[idx] = (explorationGrid[idx] + dt * 0.9f).coerceAtMost(1f)
        // Slight soft reveal to adjacent cells simulating radar/vision range
        val neighbors = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
        for ((dx, dy) in neighbors) {
            val nx = cx + dx
            val ny = cy + dy
            if (nx in 0 until gridDim && ny in 0 until gridDim) {
                val nIdx = ny * gridDim + nx
                explorationGrid[nIdx] = (explorationGrid[nIdx] + dt * 0.22f).coerceAtMost(0.95f)
            }
        }
    }

    fun explorationCoveragePct(): Float {
        var visited = 0
        for (v in explorationGrid) {
            if (v >= 0.2f) visited++
        }
        return (visited.toFloat() / explorationGrid.size.toFloat()) * 100f
    }

    fun analyze(
        agent: Combatant,
        allCombatants: List<Combatant>,
        lootItems: List<LootItem>,
        obstacles: List<TerrainObstacle>,
        safeZone: SafeZone,
        matchTime: Float,
        hasLineOfSight: (Vec2, Vec2) -> Boolean
    ): PerceptionFrame {
        val visionRadius = 460f
        val hearingRadius = 210f

        val enemies = ArrayList<PerceivedEnemy>()
        for (other in allCombatants) {
            if (!other.alive || other.id == agent.id) continue
            val d = agent.pos.distanceTo(other.pos)
            if (d > visionRadius) continue
            val los = hasLineOfSight(agent.pos, other.pos)
            if (!los && d > hearingRadius) continue

            val weaponThreat = other.activeWeapon.tier * 0.18f
            val hpThreat = (other.hp + other.shield * 0.5f) / 150f
            val distFactor = (1f - (d / visionRadius)).coerceIn(0.1f, 1f)
            val losBonus = if (los) 0.45f else 0f
            val threat = distFactor * 0.65f + weaponThreat + hpThreat * 0.2f + losBonus
            enemies.add(PerceivedEnemy(other, d, los, threat))
        }
        enemies.sortByDescending { it.threatScore }

        val perceivedLoot = ArrayList<PerceivedLoot>()
        for (item in lootItems) {
            if (item.pickedUp) continue
            val d = agent.pos.distanceTo(item.pos)
            if (d > 380f) continue
            val util = evaluateLootUtility(agent, item, d)
            if (util > 0.08f) {
                perceivedLoot.add(PerceivedLoot(item, d, util))
            }
        }
        perceivedLoot.sortByDescending { it.utilityScore }

        val distOutside = safeZone.distanceOutside(agent.pos)
        val distToTarget = agent.pos.distanceTo(safeZone.targetCenter) - safeZone.targetRadius
        val urgency = when {
            distOutside > 0f -> (0.78f + (distOutside / 220f).coerceAtMost(0.42f))
            distToTarget > 0f -> {
                val timePressure = if (safeZone.isShrinking) 0.35f else (1f - (safeZone.phaseTimer / 18f).coerceIn(0f, 1f)) * 0.22f
                ((distToTarget / 320f) * 0.52f + timePressure).coerceIn(0f, 0.85f)
            }
            else -> 0f
        }

        val underFire = (matchTime - agent.lastHitTime) < 2.2f
        val primaryThreat = enemies.firstOrNull()?.combatant?.pos ?: agent.lastThreatPos
        val coverPoint = if (primaryThreat != null) {
            findBestCoverPoint(agent.pos, primaryThreat, obstacles, safeZone)
        } else null

        val frontier = pickBestExplorationFrontier(agent, safeZone)

        return PerceptionFrame(
            enemies = enemies,
            loot = perceivedLoot,
            zoneUrgency = urgency,
            distanceOutsideZone = distOutside,
            distanceToTargetZone = distToTarget,
            underFireRecently = underFire,
            bestCoverPoint = coverPoint,
            explorationFrontier = frontier
        )
    }

    private fun evaluateLootUtility(agent: Combatant, item: LootItem, distance: Float): Float {
        val distPenalty = (distance / 380f).coerceIn(0f, 1f)
        val baseNeed = when (item.type) {
            ItemType.MEDKIT -> when {
                agent.medkits >= 4 -> 0.05f
                agent.hp < 60f && agent.medkits == 0 -> 1.15f
                agent.medkits == 0 -> 0.85f
                agent.medkits == 1 -> 0.55f
                else -> 0.28f
            }
            ItemType.SHIELD_VEST -> when {
                agent.shield >= 90f -> 0.04f
                agent.shield < 30f -> 0.92f
                agent.shield < 65f -> 0.60f
                else -> 0.25f
            }
            ItemType.AMMO_PACK -> when {
                agent.reserveAmmo < 18 -> 0.95f
                agent.reserveAmmo < 45 -> 0.52f
                agent.reserveAmmo < 90 -> 0.22f
                else -> 0.05f
            }
            ItemType.GRENADE -> if (agent.grenades < 2) 0.42f else 0.05f
            ItemType.WEAPON_RIFLE,
            ItemType.WEAPON_SMG,
            ItemType.WEAPON_SHOTGUN,
            ItemType.WEAPON_SNIPER -> {
                val cand = item.type.toWeaponType() ?: return 0f
                val bestOwned = maxOf(agent.primaryWeapon.tier, agent.secondaryWeapon?.tier ?: 0)
                when {
                    agent.primaryWeapon == WeaponType.PISTOL -> 1.05f + cand.tier * 0.1f
                    cand.tier > bestOwned -> 0.82f + (cand.tier - bestOwned) * 0.16f
                    agent.secondaryWeapon == null && cand != agent.primaryWeapon -> 0.62f
                    else -> 0.06f
                }
            }
        }
        return (baseNeed - distPenalty * 0.48f).coerceAtLeast(0f)
    }

    private fun findBestCoverPoint(
        agentPos: Vec2,
        threatPos: Vec2,
        obstacles: List<TerrainObstacle>,
        safeZone: SafeZone
    ): Vec2? {
        var bestPos: Vec2? = null
        var bestScore = Float.NEGATIVE_INFINITY

        for (ob in obstacles) {
            val obCenter = Vec2(ob.centerX, ob.centerY)
            val dToAgent = agentPos.distanceTo(obCenter)
            if (dToAgent > 260f) continue

            // Place candidate behind obstacle relative to threat vector
            val awayDir = (obCenter - threatPos).normalized()
            val candidate = Vec2(
                obCenter.x + awayDir.x * (maxOf(ob.width, ob.height) * 0.55f + 26f),
                obCenter.y + awayDir.y * (maxOf(ob.width, ob.height) * 0.55f + 26f)
            ).clampedToWorld(35f, worldSize)

            // Reject candidate if inside obstacle
            if (obstacles.any { it.intersectsCircle(candidate, 17f) }) continue

            val distCost = agentPos.distanceTo(candidate) / 260f
            val shieldGain = if (ob.intersectsSegment(candidate, threatPos)) 1.0f else -0.4f
            val zonePenalty = if (safeZone.distanceOutside(candidate) > 0f) 0.8f else 0f
            val score = shieldGain - distCost * 0.55f - zonePenalty
            if (score > bestScore) {
                bestScore = score
                bestPos = candidate
            }
        }
        return bestPos
    }

    private fun pickBestExplorationFrontier(agent: Combatant, safeZone: SafeZone): Vec2 {
        var bestCenter = safeZone.targetCenter
        var bestScore = Float.NEGATIVE_INFINITY

        for (cy in 0 until gridDim) {
            for (cx in 0 until gridDim) {
                val cellCenter = Vec2((cx + 0.5f) * cellSize, (cy + 0.5f) * cellSize)
                val visited = explorationGrid[cy * gridDim + cx]
                val unvisitedBonus = 1f - visited
                val distToZoneCenter = cellCenter.distanceTo(safeZone.targetCenter)
                val inSafe = distToZoneCenter <= safeZone.targetRadius * 1.15f
                if (!inSafe && distToZoneCenter > safeZone.currentRadius * 0.95f) continue

                val distToAgent = agent.pos.distanceTo(cellCenter)
                val distFactor = when {
                    distToAgent < 70f -> 0.1f // already right here
                    distToAgent < 480f -> 1f - (distToAgent / 600f)
                    else -> 0.2f
                }
                val zoneBias = if (inSafe) 0.35f else -0.45f
                val score = unvisitedBonus * 0.95f + distFactor * 0.45f + zoneBias

                if (score > bestScore) {
                    bestScore = score
                    bestCenter = cellCenter
                }
            }
        }
        return bestCenter
    }

    /** Compute smooth obstacle avoidance push vector for local steering. */
    fun avoidanceVector(pos: Vec2, obstacles: List<TerrainObstacle>, margin: Float = 44f): Vec2 {
        var steerX = 0f
        var steerY = 0f
        for (ob in obstacles) {
            val closestX = pos.x.coerceIn(ob.left, ob.right)
            val closestY = pos.y.coerceIn(ob.top, ob.bottom)
            val dx = pos.x - closestX
            val dy = pos.y - closestY
            val dist = hypot(dx, dy)
            if (dist < margin && dist > 1e-4f) {
                val strength = (margin - dist) / margin
                steerX += (dx / dist) * strength
                steerY += (dy / dist) * strength
            }
        }
        return Vec2(steerX, steerY)
    }

    companion object {
        fun angleDiff(target: Float, current: Float): Float {
            var d = target - current
            while (d > Math.PI) d -= (2.0 * Math.PI).toFloat()
            while (d < -Math.PI) d += (2.0 * Math.PI).toFloat()
            return d
        }

        fun interceptAimAngle(shooterPos: Vec2, targetPos: Vec2, targetVel: Vec2, projSpeed: Float): Float {
            val dist = shooterPos.distanceTo(targetPos)
            val timeToHit = (dist / projSpeed).coerceIn(0f, 0.45f)
            val predicted = Vec2(targetPos.x + targetVel.x * timeToHit * 0.65f, targetPos.y + targetVel.y * timeToHit * 0.65f)
            return (predicted - shooterPos).angle()
        }

        fun rotateVector(v: Vec2, radians: Float): Vec2 {
            val c = cos(radians)
            val s = sin(radians)
            return Vec2(v.x * c - v.y * s, v.x * s + v.y * c)
        }

        fun absAngleDiff(a: Float, b: Float): Float = abs(angleDiff(a, b))
    }
}
