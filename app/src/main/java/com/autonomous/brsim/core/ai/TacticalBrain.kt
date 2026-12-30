package com.autonomous.brsim.core.ai

import com.autonomous.brsim.core.model.AgentState
import com.autonomous.brsim.core.model.AiPolicyWeights
import com.autonomous.brsim.core.model.Combatant
import com.autonomous.brsim.core.model.LootItem
import com.autonomous.brsim.core.model.SafeZone
import com.autonomous.brsim.core.model.TerrainObstacle
import com.autonomous.brsim.core.model.Vec2
import com.autonomous.brsim.core.model.WeaponType
import kotlin.math.cos
import kotlin.math.sin

data class AiDecision(
    val state: AgentState,
    val moveDir: Vec2,
    val aimAngle: Float,
    val shouldFire: Boolean,
    val shouldHeal: Boolean,
    val shouldReload: Boolean,
    val shouldThrowGrenade: Boolean,
    val grenadeTarget: Vec2? = null,
    val preferredWeaponSlot: Int,
    val reasoningAr: String,
    val targetPos: Vec2? = null,
    val targetEnemyId: Int? = null,
    val plannedPath: List<Vec2> = emptyList(),
    val utilityScores: Map<AgentState, Float> = emptyMap(),
    val perception: PerceptionFrame? = null
)

/**
 * Autonomous tactical decision engine driven by Utility AI + A* navigation +
 * adaptive policy weights. Works for both the Hero AI and opponent bots.
 */
class TacticalBrain(
    private val pathfinder: GridPathfinder,
    val perception: PerceptionSystem
) {
    private var cachedPath: List<Vec2> = emptyList()
    private var cachedGoal: Vec2? = null
    private var pathTimer: Float = 0f

    fun reset() {
        cachedPath = emptyList()
        cachedGoal = null
        pathTimer = 0f
        perception.resetMemory()
    }

    fun decide(
        agent: Combatant,
        policy: AiPolicyWeights,
        allCombatants: List<Combatant>,
        lootItems: List<LootItem>,
        obstacles: List<TerrainObstacle>,
        safeZone: SafeZone,
        matchTime: Float,
        dt: Float,
        hasLineOfSight: (Vec2, Vec2) -> Boolean
    ): AiDecision {
        perception.recordVisit(agent.pos, dt)
        pathTimer -= dt

        val frame = perception.analyze(
            agent = agent,
            allCombatants = allCombatants,
            lootItems = lootItems,
            obstacles = obstacles,
            safeZone = safeZone,
            matchTime = matchTime,
            hasLineOfSight = hasLineOfSight
        )

        val hpRatio = (agent.hp / agent.maxHp).coerceIn(0f, 1f)
        val totalAmmo = agent.magAmmo + agent.reserveAmmo
        val primaryEnemy = frame.enemies.firstOrNull()
        val enemyLos = primaryEnemy?.hasLineOfSight == true
        val enemyDist = primaryEnemy?.distance ?: Float.POSITIVE_INFINITY

        // Autonomous weapon slot selection based on target distance
        val desiredSlot = chooseBestWeaponSlot(agent, if (primaryEnemy != null) enemyDist else 200f)

        // Compute utility score for each candidate tactical action
        val scores = LinkedHashMap<AgentState, Float>(6)

        val hasUsableWeapon = agent.activeWeapon != WeaponType.PISTOL || totalAmmo > 0
        val engageScore = if (primaryEnemy != null && totalAmmo > 0) {
            val hpAdvantage = (hpRatio - primaryEnemy.combatant.hp / primaryEnemy.combatant.maxHp) * 0.35f
            val weaponEdge = (agent.activeWeapon.tier - primaryEnemy.combatant.activeWeapon.tier) * 0.12f
            val rangeFit = if (enemyDist <= agent.activeWeapon.range * 1.05f) 0.25f else -0.1f
            val losBonus = if (enemyLos) 0.48f else 0.10f
            val lowHpPenalty = if (hpRatio < policy.engagementMinHp) -0.45f else 0f
            val base = (0.38f + policy.aggression * 0.45f + losBonus + hpAdvantage + weaponEdge + rangeFit + lowHpPenalty)
            if (hasUsableWeapon) base.coerceIn(0f, 1.35f) else (base * 0.5f).coerceIn(0f, 1f)
        } else 0f

        val healScore = if (agent.medkits > 0 && hpRatio < policy.healThreshold + 0.18f) {
            val deficit = (1f - hpRatio)
            val safeBoost = if (!enemyLos) 0.36f else -0.15f
            val urgency = if (hpRatio < 0.35f) 0.42f else 0.15f
            val zonePenalty = if (frame.distanceOutsideZone > 40f && hpRatio > 0.25f) -0.35f else 0f
            (deficit * 0.85f + safeBoost + urgency + zonePenalty + (policy.healThreshold - 0.35f) * 0.35f)
                .coerceIn(0f, 1.45f)
        } else 0f

        val coverScore = if (frame.bestCoverPoint != null && (frame.underFireRecently || (enemyLos && hpRatio < 0.58f) || agent.reloadTimer > 0f)) {
            val hitBoost = if (frame.underFireRecently) 0.42f else 0f
            val reloadBoost = if (agent.reloadTimer > 0f) 0.30f else 0f
            val lowHpBoost = (1f - hpRatio) * 0.45f
            (0.22f + policy.coverAffinity * 0.45f + hitBoost + reloadBoost + lowHpBoost).coerceIn(0f, 1.25f)
        } else 0f

        val zoneScore = (frame.zoneUrgency * (0.72f + policy.zoneCaution * 0.58f)).coerceIn(0f, 1.55f)

        val topLoot = frame.loot.firstOrNull()
        val lootScore = if (topLoot != null) {
            val ammoBoost = if (totalAmmo < 10) 0.40f else 0f
            val pistolBoost = if (agent.primaryWeapon == WeaponType.PISTOL) 0.25f else 0f
            (topLoot.utilityScore * (0.65f + policy.lootPriority * 0.55f) + ammoBoost + pistolBoost)
                .coerceIn(0f, 1.22f)
        } else 0f

        val exploreScore = (0.34f + (1f - perception.explorationCoveragePct() / 100f) * 0.24f).coerceIn(0.18f, 0.72f)

        // Slight hysteresis to avoid jittering between actions every single frame
        val hyst = 0.06f
        scores[AgentState.ENGAGE] = engageScore + if (agent.state == AgentState.ENGAGE || agent.state == AgentState.STRAFE_DUEL) hyst else 0f
        scores[AgentState.TAKE_COVER] = coverScore + if (agent.state == AgentState.TAKE_COVER) hyst else 0f
        scores[AgentState.RETREAT_HEAL] = healScore + if (agent.state == AgentState.RETREAT_HEAL) hyst + 0.08f else 0f
        scores[AgentState.ROTATE_ZONE] = zoneScore + if (agent.state == AgentState.ROTATE_ZONE) hyst else 0f
        scores[AgentState.LOOT] = lootScore + if (agent.state == AgentState.LOOT) hyst else 0f
        scores[AgentState.EXPLORE] = exploreScore + if (agent.state == AgentState.EXPLORE) hyst * 0.5f else 0f

        val winningState = scores.maxByOrNull { it.value }?.key ?: AgentState.EXPLORE

        // Execute state-specific steering, aiming, firing, and reasoning
        var targetPos: Vec2? = null
        var moveDir = Vec2.ZERO
        var aimAngle = agent.facingAngle
        var shouldFire = false
        var shouldHeal = false
        var shouldReload = false
        var shouldThrowGrenade = false
        var grenadeTarget: Vec2? = null
        var reasoning = ""
        var finalState = winningState

        val activeWeapon = if (desiredSlot == 1 && agent.secondaryWeapon != null) {
            agent.secondaryWeapon!!
        } else {
            agent.primaryWeapon
        }

        when (winningState) {
            AgentState.RETREAT_HEAL -> {
                shouldHeal = agent.healTimer <= 0f
                if (frame.bestCoverPoint != null && enemyLos) {
                    targetPos = frame.bestCoverPoint
                    moveDir = navigateTo(agent.pos, frame.bestCoverPoint, obstacles)
                    reasoning = "انخفاض الصحة (${(hpRatio * 100).toInt()}%) — انسحاب لغطاء واستخدام إسعاف"
                } else if (frame.distanceOutsideZone > 0f) {
                    targetPos = safeZone.targetCenter
                    moveDir = navigateTo(agent.pos, safeZone.targetCenter, obstacles)
                    reasoning = "استخدام إسعاف أثناء التوجه داخل المنطقة الآمنة"
                } else {
                    moveDir = Vec2.ZERO
                    reasoning = "التعافي بحقيبة إسعاف (${agent.medkits} متبقية) قبل الاشتباك"
                }
            }

            AgentState.ROTATE_ZONE -> {
                targetPos = safeZone.targetCenter
                moveDir = navigateTo(agent.pos, safeZone.targetCenter, obstacles)
                // Opportunistic firing while rotating to safe zone
                if (primaryEnemy != null && enemyLos && enemyDist <= activeWeapon.range) {
                    aimAngle = PerceptionSystem.interceptAimAngle(
                        agent.pos, primaryEnemy.combatant.pos, primaryEnemy.combatant.vel, activeWeapon.projectileSpeed
                    )
                    shouldFire = agent.magAmmo > 0 && agent.reloadTimer <= 0f &&
                        PerceptionSystem.absAngleDiff(aimAngle, agent.facingAngle) < 0.28f
                    reasoning = "الانتقال العاجل للمنطقة الآمنة مع إطلاق نار دفاعي على ${primaryEnemy.combatant.name}"
                } else {
                    aimAngle = if (moveDir.length() > 0.1f) moveDir.angle() else agent.facingAngle
                    reasoning = if (frame.distanceOutsideZone > 0f) {
                        "خارج المنطقة الآمنة! تحرك فوري نحو المركز (المرحلة ${safeZone.phase})"
                    } else {
                        "تموضع مبكر داخل دائرة الزون القادمة لتجنب الكمائن"
                    }
                }
            }

            AgentState.TAKE_COVER -> {
                val cover = frame.bestCoverPoint ?: safeZone.targetCenter
                targetPos = cover
                moveDir = navigateTo(agent.pos, cover, obstacles)
                if (agent.magAmmo < activeWeapon.magSize / 3 && agent.reserveAmmo > 0) {
                    shouldReload = true
                }
                if (primaryEnemy != null) {
                    aimAngle = (primaryEnemy.combatant.pos - agent.pos).angle()
                    reasoning = "الاحتماء خلف عائق لتقليل الضرر وإعادة التمركز ضد ${primaryEnemy.combatant.name}"
                } else {
                    aimAngle = if (moveDir.length() > 0.1f) moveDir.angle() else agent.facingAngle
                    reasoning = "تحت النيران — تحرك تكتيكي نحو أقرب غطاء آمن"
                }
            }

            AgentState.ENGAGE -> {
                val enemy = primaryEnemy
                if (enemy != null) {
                    val toEnemy = (enemy.combatant.pos - agent.pos)
                    val dirToEnemy = toEnemy.normalized()
                    aimAngle = PerceptionSystem.interceptAimAngle(
                        agent.pos, enemy.combatant.pos, enemy.combatant.vel, activeWeapon.projectileSpeed
                    )
                    targetPos = enemy.combatant.pos

                    val idealRange = activeWeapon.idealRange * policy.preferredRangeFactor
                    val radial = when {
                        enemy.distance > idealRange * 1.18f -> 0.65f
                        enemy.distance < idealRange * 0.68f -> -0.60f
                        else -> 0f
                    }
                    // Dynamic strafing during gunfights
                    val perp = Vec2(-dirToEnemy.y, dirToEnemy.x) * agent.strafeDir * policy.strafeIntensity
                    val desired = if (enemyLos) {
                        (dirToEnemy * radial + perp).normalized()
                    } else {
                        navigateTo(agent.pos, enemy.combatant.pos, obstacles)
                    }
                    moveDir = applyAvoidance(agent.pos, desired, obstacles)

                    if (enemyLos && enemy.distance < activeWeapon.range * 1.05f) {
                        finalState = if (enemy.distance < 210f) AgentState.STRAFE_DUEL else AgentState.ENGAGE
                        val aimError = PerceptionSystem.absAngleDiff(aimAngle, agent.facingAngle)
                        shouldFire = agent.magAmmo > 0 && agent.reloadTimer <= 0f && aimError < 0.24f
                        if (agent.magAmmo == 0 && agent.reserveAmmo > 0) shouldReload = true

                        // Tactical grenade throw if enemy is mid-range and healthy
                        if (agent.grenades > 0 && agent.grenadeCooldown <= 0f &&
                            enemy.distance in 115f..290f && enemy.combatant.hp > 40f
                        ) {
                            shouldThrowGrenade = true
                            grenadeTarget = enemy.combatant.pos + enemy.combatant.vel * 0.35f
                        }

                        reasoning = if (finalState == AgentState.STRAFE_DUEL) {
                            "مناورة وقتال قريب مع ${enemy.combatant.name} باستخدام ${activeWeapon.labelAr}"
                        } else {
                            "رصد ${enemy.combatant.name} على مسافة ${enemy.distance.toInt()}م — اشتباك تكتيكي بـ ${activeWeapon.labelAr}"
                        }
                    } else {
                        reasoning = "مطاردة تكتيكية للعدو ${enemy.combatant.name} لكشف خط الرؤية"
                    }
                } else {
                    finalState = AgentState.EXPLORE
                    targetPos = frame.explorationFrontier
                    moveDir = navigateTo(agent.pos, frame.explorationFrontier, obstacles)
                    reasoning = "استكشاف قطاع جديد بحثاً عن الأعداء والموارد"
                }
            }

            AgentState.LOOT -> {
                val loot = topLoot
                if (loot != null) {
                    targetPos = loot.item.pos
                    moveDir = navigateTo(agent.pos, loot.item.pos, obstacles)
                    // Keep defending if an enemy spots us while looting
                    if (primaryEnemy != null && enemyLos && enemyDist < activeWeapon.range * 0.9f) {
                        aimAngle = PerceptionSystem.interceptAimAngle(
                            agent.pos, primaryEnemy.combatant.pos, primaryEnemy.combatant.vel, activeWeapon.projectileSpeed
                        )
                        shouldFire = agent.magAmmo > 0 && agent.reloadTimer <= 0f &&
                            PerceptionSystem.absAngleDiff(aimAngle, agent.facingAngle) < 0.28f
                    } else {
                        aimAngle = if (moveDir.length() > 0.1f) moveDir.angle() else agent.facingAngle
                    }
                    reasoning = "التقاط ${loot.item.type.labelAr} (${loot.distance.toInt()}م) لتعزيز العتاد"
                } else {
                    finalState = AgentState.EXPLORE
                    targetPos = frame.explorationFrontier
                    moveDir = navigateTo(agent.pos, frame.explorationFrontier, obstacles)
                    reasoning = "استكشاف قطاعات غير ممسوحة لجمع الموارد"
                }
            }

            else -> {
                finalState = AgentState.EXPLORE
                targetPos = frame.explorationFrontier
                moveDir = navigateTo(agent.pos, frame.explorationFrontier, obstacles)
                aimAngle = if (moveDir.length() > 0.1f) {
                    moveDir.angle() + sin(matchTime * 1.4f) * 0.22f
                } else agent.facingAngle
                if (agent.magAmmo < activeWeapon.magSize && agent.reserveAmmo > 0 && primaryEnemy == null) {
                    shouldReload = true
                }
                reasoning = "مسح الخريطة واستكشاف قطاع جديد (التغطية ${perception.explorationCoveragePct().toInt()}%)"
            }
        }

        // Fallback reload whenever empty
        if (agent.magAmmo == 0 && agent.reserveAmmo > 0 && agent.reloadTimer <= 0f) {
            shouldReload = true
        }

        return AiDecision(
            state = finalState,
            moveDir = moveDir,
            aimAngle = aimAngle,
            shouldFire = shouldFire,
            shouldHeal = shouldHeal,
            shouldReload = shouldReload,
            shouldThrowGrenade = shouldThrowGrenade,
            grenadeTarget = grenadeTarget,
            preferredWeaponSlot = desiredSlot,
            reasoningAr = reasoning,
            targetPos = targetPos,
            targetEnemyId = primaryEnemy?.combatant?.id,
            plannedPath = cachedPath,
            utilityScores = scores,
            perception = frame
        )
    }

    private fun chooseBestWeaponSlot(agent: Combatant, targetDistance: Float): Int {
        val sec = agent.secondaryWeapon ?: return 0
        val s0 = agent.primaryWeapon.effectivenessAt(targetDistance)
        val s1 = sec.effectivenessAt(targetDistance)
        return if (s1 > s0 * 1.06f) 1 else 0
    }

    private fun navigateTo(start: Vec2, goal: Vec2, obstacles: List<TerrainObstacle>): Vec2 {
        val directDist = start.distanceTo(goal)
        if (directDist < 12f) return Vec2.ZERO

        // Recompute A* path periodically or if goal changed significantly
        val goalMoved = cachedGoal == null || cachedGoal!!.distanceTo(goal) > 48f
        if (pathTimer <= 0f || goalMoved || cachedPath.isEmpty()) {
            cachedGoal = goal
            cachedPath = pathfinder.findPath(start, goal)
            pathTimer = 0.45f
        }

        // Advance past reached waypoints
        var nextWp = goal
        while (cachedPath.isNotEmpty()) {
            val first = cachedPath.first()
            if (start.distanceTo(first) < 28f && cachedPath.size > 1) {
                cachedPath = cachedPath.drop(1)
            } else {
                nextWp = first
                break
            }
        }

        val desired = (nextWp - start).normalized()
        return applyAvoidance(start, desired, obstacles)
    }

    private fun applyAvoidance(pos: Vec2, desired: Vec2, obstacles: List<TerrainObstacle>): Vec2 {
        val avoid = perception.avoidanceVector(pos, obstacles, margin = 42f)
        val combined = desired + avoid * 0.95f
        return if (combined.length() > 1e-4f) combined.normalized() else desired
    }
}
