package com.autonomous.brsim.core.engine

import com.autonomous.brsim.core.ai.GridPathfinder
import com.autonomous.brsim.core.ai.PerceptionSystem
import com.autonomous.brsim.core.ai.TacticalBrain
import com.autonomous.brsim.core.model.AgentState
import com.autonomous.brsim.core.model.AiPolicyWeights
import com.autonomous.brsim.core.model.AiTelemetry
import com.autonomous.brsim.core.model.BotArchetype
import com.autonomous.brsim.core.model.Combatant
import com.autonomous.brsim.core.model.EventSeverity
import com.autonomous.brsim.core.model.ItemType
import com.autonomous.brsim.core.model.Landmark
import com.autonomous.brsim.core.model.LootItem
import com.autonomous.brsim.core.model.ObstacleKind
import com.autonomous.brsim.core.model.Projectile
import com.autonomous.brsim.core.model.SafeZone
import com.autonomous.brsim.core.model.SimulationEvent
import com.autonomous.brsim.core.model.TerrainObstacle
import com.autonomous.brsim.core.model.Vec2
import com.autonomous.brsim.core.model.VisualEffect
import com.autonomous.brsim.core.model.WeaponType
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

data class MatchResult(
    val placement: Int,
    val totalAgents: Int,
    val won: Boolean,
    val kills: Int,
    val damageDealt: Float,
    val damageTaken: Float,
    val zoneDamageTaken: Float,
    val survivalSeconds: Float,
    val accuracyPct: Float,
    val lootCollected: Int,
    val zonesSurvived: Int,
    val eliminatedByZone: Boolean
)

/**
 * Self-contained headless Battle Royale simulation arena (1200x1200 units).
 * Completely isolated testbed with zero external game interactions.
 */
class SimulationWorld(
    val worldSize: Float = 1200f,
    val totalAgents: Int = 12,
    private val random: Random = Random(System.currentTimeMillis())
) {
    val pathfinder = GridPathfinder(worldSize, gridSize = 24)
    val heroPerception = PerceptionSystem(worldSize, gridDim = 12)
    val heroBrain = TacticalBrain(pathfinder, heroPerception)

    // Each opponent bot has its own lightweight tactical brain
    private val botBrains = HashMap<Int, TacticalBrain>()

    val obstacles = ArrayList<TerrainObstacle>()
    val landmarks = ArrayList<Landmark>()
    val lootItems = ArrayList<LootItem>()
    val combatants = ArrayList<Combatant>()
    val projectiles = ArrayList<Projectile>()
    val effects = ArrayList<VisualEffect>()
    val events = ArrayList<SimulationEvent>()

    lateinit var safeZone: SafeZone
        private set

    var matchTime: Float = 0f
        private set
    var matchEnded: Boolean = false
        private set
    var heroTelemetry: AiTelemetry = AiTelemetry()
        private set

    private var nextProjectileId = 1
    private var nextEventId = 1L
    private var heroPlacement: Int = totalAgents
    private var zonesSurvived: Int = 0
    private var currentHeroPolicy: AiPolicyWeights = AiPolicyWeights()

    private val botNames = listOf(
        "VIPER-01", "SPECTRE-2", "TITAN-03", "NOVA-04",
        "PHANTOM-5", "KRAKEN-6", "FALCON-7", "ZERO-08",
        "APEX-09", "BLITZ-10", "GHOST-11"
    )

    init {
        resetMatch(AiPolicyWeights())
    }

    fun resetMatch(heroPolicy: AiPolicyWeights) {
        currentHeroPolicy = heroPolicy
        matchTime = 0f
        matchEnded = false
        zonesSurvived = 0
        heroPlacement = totalAgents
        projectiles.clear()
        effects.clear()
        events.clear()
        obstacles.clear()
        landmarks.clear()
        lootItems.clear()
        combatants.clear()
        botBrains.clear()
        heroBrain.reset()

        generateMap()
        pathfinder.rebuildObstacles(obstacles, agentRadius = 15f)
        initSafeZone()
        spawnLoot(34)
        spawnCombatants()

        heroTelemetry = AiTelemetry(
            state = AgentState.IDLE,
            reasoningAr = "بدء المباراة — تحليل الخريطة والعناصر المحيطة"
        )
        pushEvent("انطلقت محاكاة جديدة بمشاركة $totalAgents مقاتل مستقل", EventSeverity.AI)
    }

    private fun generateMap() {
        var obId = 1
        landmarks.add(Landmark("البرج المركزي", Vec2(600f, 600f)))
        landmarks.add(Landmark("المستودع الشمالي", Vec2(580f, 210f)))
        landmarks.add(Landmark("الميناء الشرقي", Vec2(960f, 580f)))
        landmarks.add(Landmark("القلعة الجنوبية", Vec2(590f, 970f)))
        landmarks.add(Landmark("المحطة الغربية", Vec2(230f, 560f)))

        // Central tactical compound (leaving open cross lanes)
        obstacles.add(TerrainObstacle(obId++, 525f, 515f, 575f, 565f, ObstacleKind.BUILDING, "البرج"))
        obstacles.add(TerrainObstacle(obId++, 635f, 515f, 685f, 555f, ObstacleKind.CRATE))
        obstacles.add(TerrainObstacle(obId++, 535f, 635f, 595f, 680f, ObstacleKind.WALL))
        obstacles.add(TerrainObstacle(obId++, 635f, 625f, 690f, 675f, ObstacleKind.BUILDING))

        // North compound
        obstacles.add(TerrainObstacle(obId++, 460f, 165f, 545f, 225f, ObstacleKind.BUILDING))
        obstacles.add(TerrainObstacle(obId++, 625f, 180f, 705f, 235f, ObstacleKind.BUILDING))
        obstacles.add(TerrainObstacle(obId++, 560f, 275f, 615f, 305f, ObstacleKind.CRATE))

        // East compound
        obstacles.add(TerrainObstacle(obId++, 910f, 470f, 980f, 540f, ObstacleKind.BUILDING))
        obstacles.add(TerrainObstacle(obId++, 925f, 625f, 1000f, 685f, ObstacleKind.BUILDING))
        obstacles.add(TerrainObstacle(obId++, 840f, 565f, 875f, 620f, ObstacleKind.WALL))

        // South compound
        obstacles.add(TerrainObstacle(obId++, 485f, 925f, 565f, 995f, ObstacleKind.BUILDING))
        obstacles.add(TerrainObstacle(obId++, 635f, 945f, 710f, 1005f, ObstacleKind.BUILDING))
        obstacles.add(TerrainObstacle(obId++, 575f, 855f, 620f, 890f, ObstacleKind.CRATE))

        // West compound
        obstacles.add(TerrainObstacle(obId++, 175f, 470f, 250f, 545f, ObstacleKind.BUILDING))
        obstacles.add(TerrainObstacle(obId++, 195f, 625f, 265f, 685f, ObstacleKind.BUILDING))
        obstacles.add(TerrainObstacle(obId++, 315f, 550f, 350f, 605f, ObstacleKind.ROCK))

        // Scattered tactical cover rocks/crates in quadrants
        val extraCenters = listOf(
            Vec2(320f, 300f), Vec2(380f, 350f),
            Vec2(850f, 285f), Vec2(910f, 345f),
            Vec2(315f, 850f), Vec2(375f, 790f),
            Vec2(860f, 845f), Vec2(790f, 795f),
            Vec2(430f, 470f), Vec2(765f, 465f),
            Vec2(420f, 725f), Vec2(770f, 705f)
        )
        for ((idx, c) in extraCenters.withIndex()) {
            val jitterX = (random.nextFloat() * 34f - 17f)
            val jitterY = (random.nextFloat() * 34f - 17f)
            val hw = 18f + random.nextFloat() * 14f
            val hh = 18f + random.nextFloat() * 14f
            val kind = if (idx % 2 == 0) ObstacleKind.ROCK else ObstacleKind.CRATE
            obstacles.add(
                TerrainObstacle(
                    obId++,
                    c.x + jitterX - hw,
                    c.y + jitterY - hh,
                    c.x + jitterX + hw,
                    c.y + jitterY + hh,
                    kind
                )
            )
        }
    }

    private fun initSafeZone() {
        val center = Vec2(worldSize * 0.5f, worldSize * 0.5f)
        val firstTarget = Vec2(
            420f + random.nextFloat() * 360f,
            420f + random.nextFloat() * 360f
        )
        safeZone = SafeZone(
            center = center,
            currentRadius = worldSize * 0.62f,
            targetCenter = firstTarget,
            targetRadius = 390f,
            phase = 1,
            phaseTimer = 11f,
            isShrinking = false,
            shrinkSpeed = 26f,
            dps = 3.2f
        )
    }

    private fun spawnLoot(count: Int) {
        val weights = listOf(
            ItemType.WEAPON_RIFLE,
            ItemType.WEAPON_RIFLE,
            ItemType.WEAPON_SMG,
            ItemType.WEAPON_SMG,
            ItemType.WEAPON_SHOTGUN,
            ItemType.WEAPON_SNIPER,
            ItemType.MEDKIT,
            ItemType.MEDKIT,
            ItemType.MEDKIT,
            ItemType.SHIELD_VEST,
            ItemType.SHIELD_VEST,
            ItemType.AMMO_PACK,
            ItemType.AMMO_PACK,
            ItemType.GRENADE
        )
        var id = 1
        repeat(count) {
            val pos = findClearSpawn(margin = 95f, minEntityDist = 0f, pad = 24f)
            val type = weights[random.nextInt(weights.size)]
            lootItems.add(LootItem(id++, pos, type))
        }
    }

    private fun spawnCombatants() {
        // Place agents evenly around a ring with jitter so matches start fair & dynamic
        val startAngleOffset = random.nextFloat() * (2f * Math.PI).toFloat()
        for (i in 0 until totalAgents) {
            val angle = startAngleOffset + (i.toFloat() / totalAgents) * (2f * Math.PI).toFloat()
            val ringRadius = 360f + random.nextFloat() * 145f
            var spawn = Vec2(
                worldSize * 0.5f + cos(angle) * ringRadius,
                worldSize * 0.5f + sin(angle) * ringRadius
            ).clampedToWorld(75f, worldSize)

            // Nudge out of any obstacle
            var tries = 0
            while (tries < 15 && obstacles.any { it.intersectsCircle(spawn, 22f) }) {
                spawn = findClearSpawn(margin = 80f, minEntityDist = 90f, pad = 26f)
                tries++
            }

            if (i == 0) {
                val hero = Combatant(
                    id = 0,
                    name = "AI-ALPHA",
                    isHeroAI = true,
                    archetype = BotArchetype.HERO_AI,
                    pos = spawn,
                    facingAngle = (Vec2(600f, 600f) - spawn).angle(),
                    shield = 30f,
                    medkits = 1,
                    grenades = 1
                )
                combatants.add(hero)
            } else {
                val arch = when (i % 4) {
                    0 -> BotArchetype.RUSHER
                    1 -> BotArchetype.SNIPER
                    2 -> BotArchetype.SURVIVOR
                    else -> BotArchetype.LOOTER
                }
                val bot = Combatant(
                    id = i,
                    name = botNames[(i - 1) % botNames.size],
                    isHeroAI = false,
                    archetype = arch,
                    pos = spawn,
                    facingAngle = (Vec2(600f, 600f) - spawn).angle(),
                    shield = 15f + random.nextInt(25),
                    medkits = 1,
                    grenades = if (random.nextFloat() < 0.35f) 1 else 0
                )
                combatants.add(bot)
                botBrains[bot.id] = TacticalBrain(pathfinder, PerceptionSystem(worldSize, gridDim = 8))
            }
        }
    }

    private fun findClearSpawn(margin: Float, minEntityDist: Float, pad: Float): Vec2 {
        repeat(40) {
            val candidate = Vec2(
                margin + random.nextFloat() * (worldSize - margin * 2f),
                margin + random.nextFloat() * (worldSize - margin * 2f)
            )
            if (obstacles.none { it.intersectsCircle(candidate, pad) } &&
                (minEntityDist <= 0f || combatants.none { it.pos.distanceTo(candidate) < minEntityDist })
            ) {
                return candidate
            }
        }
        return Vec2(worldSize * 0.5f, worldSize * 0.5f)
    }

    fun hasLineOfSight(a: Vec2, b: Vec2): Boolean {
        for (i in obstacles.indices) {
            if (obstacles[i].intersectsSegment(a, b)) return false
        }
        return true
    }

    /** Advance simulation by dt seconds. Returns MatchResult once the match concludes. */
    fun step(dt: Float, heroPolicy: AiPolicyWeights): MatchResult? {
        if (matchEnded) return null
        val clampedDt = dt.coerceIn(0.005f, 0.05f)
        currentHeroPolicy = heroPolicy
        matchTime += clampedDt

        updateSafeZone(clampedDt)
        updateCombatants(clampedDt)
        updateProjectiles(clampedDt)
        updateEffects(clampedDt)

        val alive = combatants.count { it.alive }
        val hero = combatants.firstOrNull { it.isHeroAI }

        if (hero == null || !hero.alive || alive <= 1 || matchTime >= 180f) {
            matchEnded = true
            val won = hero != null && hero.alive && alive <= 1
            if (won && hero != null) {
                heroPlacement = 1
                hero.state = AgentState.VICTORY
                heroTelemetry = heroTelemetry.copy(
                    state = AgentState.VICTORY,
                    reasoningAr = "نصر تكتيكي كامل! بقاء الذكاء المستقل كآخر ناجٍ"
                )
                pushEvent("🏆 فاز الذكاء المستقل AI-ALPHA بالمباراة (${hero.killCount} إقصاء)", EventSeverity.GOOD)
            } else if (hero != null && hero.alive) {
                // Time limit reached: rank by HP + kills
                heroPlacement = 1 + combatants.count { it.alive && !it.isHeroAI && (it.killCount * 40f + it.hp) > (hero.killCount * 40f + hero.hp) }
                pushEvent("انتهى وقت المحاكاة — المركز #$heroPlacement", EventSeverity.INFO)
            }

            return MatchResult(
                placement = heroPlacement,
                totalAgents = totalAgents,
                won = won,
                kills = hero?.killCount ?: 0,
                damageDealt = hero?.damageDealt ?: 0f,
                damageTaken = hero?.damageTaken ?: 0f,
                zoneDamageTaken = hero?.zoneDamageTaken ?: 0f,
                survivalSeconds = hero?.survivalTime ?: matchTime,
                accuracyPct = hero?.accuracyPct ?: 0f,
                lootCollected = hero?.lootCollected ?: 0,
                zonesSurvived = zonesSurvived,
                eliminatedByZone = hero?.eliminatedByZone ?: false
            )
        }

        return null
    }

    private fun updateSafeZone(dt: Float) {
        if (!safeZone.isShrinking) {
            safeZone.phaseTimer -= dt
            if (safeZone.phaseTimer <= 0f) {
                safeZone.isShrinking = true
                pushEvent("⚠ بدأت المنطقة الآمنة بالتقلص — المرحلة ${safeZone.phase}", EventSeverity.WARN)
            }
        } else {
            val dr = safeZone.shrinkSpeed * dt
            val distCenters = safeZone.center.distanceTo(safeZone.targetCenter)
            if (safeZone.currentRadius - dr <= safeZone.targetRadius) {
                safeZone.currentRadius = safeZone.targetRadius
                safeZone.center = safeZone.targetCenter
                safeZone.isShrinking = false
                if (combatants.firstOrNull { it.isHeroAI }?.alive == true) {
                    zonesSurvived++
                }
                if (safeZone.phase < 5) {
                    safeZone.phase++
                    safeZone.targetRadius = when (safeZone.phase) {
                        2 -> 255f
                        3 -> 150f
                        4 -> 75f
                        else -> 25f
                    }
                    val offsetMax = (safeZone.currentRadius - safeZone.targetRadius).coerceAtLeast(10f) * 0.55f
                    val ang = random.nextFloat() * (2f * Math.PI).toFloat()
                    val mag = random.nextFloat() * offsetMax
                    safeZone.targetCenter = Vec2(
                        safeZone.center.x + cos(ang) * mag,
                        safeZone.center.y + sin(ang) * mag
                    ).clampedToWorld(safeZone.targetRadius + 40f, worldSize)
                    safeZone.phaseTimer = 10f
                    safeZone.shrinkSpeed = 20f + safeZone.phase * 4f
                    safeZone.dps = 2.6f + safeZone.phase * 2.1f
                    pushEvent("تم تحديد الدائرة الآمنة القادمة (المرحلة ${safeZone.phase})", EventSeverity.INFO)
                } else {
                    safeZone.phaseTimer = 25f
                }
            } else {
                val frac = (dr / (safeZone.currentRadius - safeZone.targetRadius).coerceAtLeast(1f)).coerceIn(0f, 1f)
                safeZone.currentRadius -= dr
                if (distCenters > 0.5f) {
                    safeZone.center = Vec2(
                        safeZone.center.x + (safeZone.targetCenter.x - safeZone.center.x) * frac,
                        safeZone.center.y + (safeZone.targetCenter.y - safeZone.center.y) * frac
                    )
                }
            }
        }
    }

    private fun updateCombatants(dt: Float) {
        val heroId = 0
        for (c in combatants) {
            if (!c.alive) continue

            c.survivalTime += dt
            c.fireCooldown = (c.fireCooldown - dt).coerceAtLeast(0f)
            c.grenadeCooldown = (c.grenadeCooldown - dt).coerceAtLeast(0f)
            c.hitFlashTimer = (c.hitFlashTimer - dt).coerceAtLeast(0f)
            c.strafeSwitchTimer -= dt
            if (c.strafeSwitchTimer <= 0f) {
                c.strafeDir = if (random.nextBoolean()) 1f else -1f
                c.strafeSwitchTimer = 0.9f + random.nextFloat() * 1.4f
            }

            // Reload completion
            if (c.reloadTimer > 0f) {
                c.reloadTimer -= dt
                if (c.reloadTimer <= 0f) {
                    val needed = c.activeWeapon.magSize - c.magAmmo
                    val load = minOf(needed, c.reserveAmmo)
                    c.magAmmo += load
                    c.reserveAmmo -= load
                    if (c.isHeroAI) {
                        pushEvent("اكتملت إعادة تعبئة ${c.activeWeapon.labelAr}", EventSeverity.INFO)
                    }
                }
            }

            // Safe zone DPS
            if (safeZone.isOutside(c.pos)) {
                val zDmg = safeZone.dps * dt
                c.hp -= zDmg
                c.damageTaken += zDmg
                c.zoneDamageTaken += zDmg
                if (c.hp <= 0f) {
                    c.eliminatedByZone = true
                    eliminateCombatant(c, killer = null, byZone = true)
                    continue
                }
            }

            // Healing channel
            if (c.healTimer > 0f) {
                c.healTimer -= dt
                if (c.healTimer <= 0f && c.medkits > 0) {
                    c.medkits--
                    c.hp = (c.hp + 48f).coerceAtMost(c.maxHp)
                    effects.add(VisualEffect(c.pos, 0xFF00E676.toInt(), 0.55f, 0.55f, 34f, isRing = true))
                    if (c.isHeroAI) {
                        pushEvent("تم العلاج بنجاح (+48 HP)", EventSeverity.GOOD)
                    }
                }
            }

            // Ask AI brain for autonomous decision
            val brain = if (c.isHeroAI) heroBrain else botBrains[c.id] ?: continue
            val policy = if (c.isHeroAI) currentHeroPolicy else archetypePolicy(c.archetype)
            val decision = brain.decide(
                agent = c,
                policy = policy,
                allCombatants = combatants,
                lootItems = lootItems,
                obstacles = obstacles,
                safeZone = safeZone,
                matchTime = matchTime,
                dt = dt,
                hasLineOfSight = ::hasLineOfSight
            )

            // Weapon swap
            if (decision.preferredWeaponSlot != c.activeSlot && c.secondaryWeapon != null) {
                c.activeSlot = decision.preferredWeaponSlot
                c.reloadTimer = 0f
                if (c.magAmmo > c.activeWeapon.magSize) {
                    c.magAmmo = c.activeWeapon.magSize
                }
                if (c.isHeroAI) {
                    pushEvent("تبديل تكتيكي إلى ${c.activeWeapon.labelAr}", EventSeverity.AI)
                }
            }

            c.state = decision.state

            if (decision.shouldHeal && c.healTimer <= 0f && c.medkits > 0 && c.hp < c.maxHp) {
                c.healTimer = 1.9f
            } else if (decision.state == AgentState.ENGAGE || decision.state == AgentState.STRAFE_DUEL) {
                // Cancel healing if actively dueling
                if (c.healTimer > 0f && c.hp > 32f) c.healTimer = 0f
            }

            if (decision.shouldReload && c.reloadTimer <= 0f && c.reserveAmmo > 0 && c.magAmmo < c.activeWeapon.magSize) {
                c.reloadTimer = c.activeWeapon.reloadTime
            }

            // Smooth turn rate for realistic tracking
            val turnRate = if (c.isHeroAI) 7.5f else 5.0f
            val angleDelta = PerceptionSystem.angleDiff(decision.aimAngle, c.facingAngle)
            val maxTurn = turnRate * dt
            c.facingAngle += angleDelta.coerceIn(-maxTurn, maxTurn)

            // Movement speed (slower while healing)
            val baseSpeed = if (c.isHeroAI) 118f else 104f
            val healSlow = if (c.healTimer > 0f) 0.45f else 1.0f
            val speed = baseSpeed * healSlow
            val targetVel = decision.moveDir * speed
            c.vel = Vec2(
                c.vel.x + (targetVel.x - c.vel.x) * (dt * 9f).coerceAtMost(1f),
                c.vel.y + (targetVel.y - c.vel.y) * (dt * 9f).coerceAtMost(1f)
            )
            val prevPos = c.pos
            c.pos = (c.pos + c.vel * dt).clampedToWorld(26f, worldSize)

            // Obstacle collision resolution
            for (ob in obstacles) {
                c.pos = ob.resolveCircle(c.pos, 14f)
            }
            c.distanceTraveled += c.pos.distanceTo(prevPos)

            // Loot pickup
            checkLootPickup(c)

            // Grenade throw
            if (decision.shouldThrowGrenade && decision.grenadeTarget != null && c.grenades > 0 && c.grenadeCooldown <= 0f) {
                c.grenades--
                c.grenadeCooldown = 6.5f
                val target = decision.grenadeTarget
                val dir = (target - c.pos).normalized()
                val dist = c.pos.distanceTo(target).coerceAtMost(300f)
                val flightTime = 0.72f
                projectiles.add(
                    Projectile(
                        id = nextProjectileId++,
                        ownerId = c.id,
                        pos = c.pos + dir * 16f,
                        vel = dir * (dist / flightTime),
                        damage = 54f,
                        remainingLife = flightTime,
                        isHero = c.isHeroAI,
                        isGrenade = true,
                        targetPos = target
                    )
                )
                if (c.isHeroAI) {
                    pushEvent("رمي قنبلة تكتيكية لإرباك العدو", EventSeverity.AI)
                }
            }

            // Weapon fire
            if (decision.shouldFire && c.fireCooldown <= 0f && c.reloadTimer <= 0f && c.magAmmo > 0 && c.healTimer <= 0f) {
                val weapon = c.activeWeapon
                c.magAmmo--
                c.fireCooldown = weapon.fireInterval
                c.shotsFired++
                val spreadMult = if (c.isHeroAI) 0.78f else 1.18f
                val spread = (random.nextFloat() * 2f - 1f) * weapon.spreadRad * spreadMult
                val shotAngle = c.facingAngle + spread
                val dir = Vec2.fromAngle(shotAngle)
                val muzzle = c.pos + dir * 16f

                projectiles.add(
                    Projectile(
                        id = nextProjectileId++,
                        ownerId = c.id,
                        pos = muzzle,
                        vel = dir * weapon.projectileSpeed,
                        damage = weapon.damage,
                        remainingLife = weapon.range / weapon.projectileSpeed,
                        isHero = c.isHeroAI
                    )
                )
                effects.add(
                    VisualEffect(
                        pos = muzzle,
                        colorHex = if (c.isHeroAI) 0xFF00F0FF.toInt() else 0xFFFFB800.toInt(),
                        life = 0.08f,
                        maxLife = 0.08f,
                        radius = 7f
                    )
                )
            }

            // Export Hero AI telemetry snapshot for HUD
            if (c.id == heroId) {
                heroTelemetry = AiTelemetry(
                    state = decision.state,
                    reasoningAr = decision.reasoningAr,
                    targetPos = decision.targetPos,
                    targetEnemyId = decision.targetEnemyId,
                    plannedPath = decision.plannedPath,
                    utilityScores = decision.utilityScores,
                    explorationPct = heroPerception.explorationCoveragePct(),
                    visibleEnemies = decision.perception?.enemies?.size ?: 0,
                    visibleLoot = decision.perception?.loot?.size ?: 0,
                    zoneUrgency = decision.perception?.zoneUrgency ?: 0f
                )
            }
        }
    }

    private fun checkLootPickup(c: Combatant) {
        val pickupRadius = 28f
        for (item in lootItems) {
            if (item.pickedUp) continue
            if (c.pos.distanceTo(item.pos) > pickupRadius) continue

            var picked = false
            when (item.type) {
                ItemType.MEDKIT -> {
                    if (c.medkits < 5) {
                        c.medkits++
                        picked = true
                    }
                }
                ItemType.SHIELD_VEST -> {
                    if (c.shield < c.maxShield) {
                        c.shield = (c.shield + 45f).coerceAtMost(c.maxShield)
                        picked = true
                    }
                }
                ItemType.AMMO_PACK -> {
                    c.reserveAmmo += 32
                    picked = true
                }
                ItemType.GRENADE -> {
                    if (c.grenades < 3) {
                        c.grenades++
                        picked = true
                    }
                }
                ItemType.WEAPON_RIFLE,
                ItemType.WEAPON_SMG,
                ItemType.WEAPON_SHOTGUN,
                ItemType.WEAPON_SNIPER -> {
                    val w = item.type.toWeaponType() ?: continue
                    if (c.primaryWeapon == WeaponType.PISTOL) {
                        c.primaryWeapon = w
                        c.activeSlot = 0
                        c.magAmmo = w.magSize
                        c.reserveAmmo += w.magSize
                        picked = true
                    } else if (c.secondaryWeapon == null && c.primaryWeapon != w) {
                        c.secondaryWeapon = w
                        c.reserveAmmo += w.magSize
                        picked = true
                    } else if (w.tier > c.primaryWeapon.tier) {
                        c.secondaryWeapon = c.primaryWeapon
                        c.primaryWeapon = w
                        c.activeSlot = 0
                        c.magAmmo = w.magSize
                        c.reserveAmmo += w.magSize / 2
                        picked = true
                    }
                }
            }

            if (picked) {
                item.pickedUp = true
                c.lootCollected++
                effects.add(VisualEffect(item.pos, 0xFF00F0FF.toInt(), 0.35f, 0.35f, 22f, isRing = true))
                if (c.isHeroAI) {
                    pushEvent("التقط الذكاء المستقل: ${item.type.labelAr}", EventSeverity.GOOD)
                }
            }
        }
    }

    private fun updateProjectiles(dt: Float) {
        val iter = projectiles.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            val prev = p.pos
            p.pos = p.pos + p.vel * dt
            p.remainingLife -= dt

            if (p.isGrenade) {
                if (p.remainingLife <= 0f) {
                    explodeGrenade(p)
                    iter.remove()
                }
                continue
            }

            // Out of bounds or expired
            if (p.remainingLife <= 0f || p.pos.x < 0f || p.pos.x > worldSize || p.pos.y < 0f || p.pos.y > worldSize) {
                iter.remove()
                continue
            }

            // Obstacle impact
            if (obstacles.any { it.intersectsSegment(prev, p.pos) }) {
                effects.add(VisualEffect(p.pos, 0xFF88A4C7.toInt(), 0.16f, 0.16f, 6f))
                iter.remove()
                continue
            }

            // Combatant impact
            var hit = false
            for (c in combatants) {
                if (!c.alive || c.id == p.ownerId) continue
                if (c.pos.distanceTo(p.pos) <= 16f) {
                    val shooter = combatants.firstOrNull { it.id == p.ownerId }
                    applyDamage(c, p.damage, shooter)
                    hit = true
                    break
                }
            }
            if (hit) iter.remove()
        }
    }

    private fun explodeGrenade(p: Projectile) {
        val radius = 92f
        effects.add(VisualEffect(p.pos, 0xFFFF2A85.toInt(), 0.45f, 0.45f, radius, isRing = true))
        effects.add(VisualEffect(p.pos, 0xFFFFB800.toInt(), 0.25f, 0.25f, 34f))
        val thrower = combatants.firstOrNull { it.id == p.ownerId }
        for (c in combatants) {
            if (!c.alive || c.id == p.ownerId) continue
            val d = c.pos.distanceTo(p.pos)
            if (d <= radius) {
                val falloff = (1f - d / radius).coerceIn(0.25f, 1f)
                applyDamage(c, p.damage * falloff, thrower)
            }
        }
    }

    private fun applyDamage(target: Combatant, rawDamage: Float, attacker: Combatant?) {
        var remaining = rawDamage
        if (target.shield > 0f) {
            val absorbed = minOf(target.shield, remaining * 0.55f)
            target.shield -= absorbed
            remaining -= absorbed * 0.72f
        }
        target.hp -= remaining
        target.damageTaken += rawDamage
        target.hitFlashTimer = 0.14f
        target.lastHitTime = matchTime
        if (attacker != null) {
            target.lastThreatPos = attacker.pos
            attacker.shotsHit++
            attacker.damageDealt += rawDamage
        }

        effects.add(VisualEffect(target.pos, 0xFFFF3D57.toInt(), 0.18f, 0.18f, 12f))

        if (target.hp <= 0f) {
            eliminateCombatant(target, killer = attacker, byZone = false)
        }
    }

    private fun eliminateCombatant(victim: Combatant, killer: Combatant?, byZone: Boolean) {
        if (!victim.alive) return
        val aliveBefore = combatants.count { it.alive }
        victim.alive = false
        victim.hp = 0f
        victim.state = AgentState.DEAD

        if (victim.isHeroAI) {
            heroPlacement = aliveBefore
        }

        // Drop a quick medkit/ammo loot crate on elimination
        lootItems.add(
            LootItem(
                id = 5000 + victim.id * 10,
                pos = victim.pos,
                type = if (random.nextBoolean()) ItemType.MEDKIT else ItemType.SHIELD_VEST
            )
        )

        effects.add(VisualEffect(victim.pos, 0xFFFF2A85.toInt(), 0.65f, 0.65f, 44f, isRing = true))

        if (killer != null) {
            killer.killCount++
            val msg = "${killer.name} أقصى ${victim.name} (${killer.activeWeapon.labelAr})"
            val sev = when {
                killer.isHeroAI -> EventSeverity.GOOD
                victim.isHeroAI -> EventSeverity.DANGER
                else -> EventSeverity.INFO
            }
            pushEvent(msg, sev)
        } else if (byZone) {
            val sev = if (victim.isHeroAI) EventSeverity.DANGER else EventSeverity.WARN
            pushEvent("تم إقصاء ${victim.name} بسبب المنطقة الآمنة", sev)
        }
    }

    private fun updateEffects(dt: Float) {
        val iter = effects.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            e.life -= dt
            if (e.life <= 0f) iter.remove()
        }
    }

    private fun pushEvent(msg: String, severity: EventSeverity) {
        events.add(0, SimulationEvent(nextEventId++, matchTime, msg, severity))
        if (events.size > 36) {
            events.removeAt(events.lastIndex)
        }
    }

    private fun archetypePolicy(archetype: BotArchetype): AiPolicyWeights = when (archetype) {
        BotArchetype.RUSHER -> AiPolicyWeights(aggression = 0.76f, lootPriority = 0.45f, zoneCaution = 0.50f, healThreshold = 0.36f, coverAffinity = 0.38f, strafeIntensity = 0.65f, preferredRangeFactor = 0.60f, engagementMinHp = 0.18f)
        BotArchetype.SNIPER -> AiPolicyWeights(aggression = 0.56f, lootPriority = 0.55f, zoneCaution = 0.72f, healThreshold = 0.52f, coverAffinity = 0.74f, strafeIntensity = 0.40f, preferredRangeFactor = 0.96f, engagementMinHp = 0.34f)
        BotArchetype.SURVIVOR -> AiPolicyWeights(aggression = 0.36f, lootPriority = 0.60f, zoneCaution = 0.85f, healThreshold = 0.62f, coverAffinity = 0.78f, strafeIntensity = 0.52f, preferredRangeFactor = 0.84f, engagementMinHp = 0.40f)
        BotArchetype.LOOTER -> AiPolicyWeights(aggression = 0.42f, lootPriority = 0.88f, zoneCaution = 0.62f, healThreshold = 0.48f, coverAffinity = 0.50f, strafeIntensity = 0.50f, preferredRangeFactor = 0.75f, engagementMinHp = 0.30f)
        BotArchetype.HERO_AI -> currentHeroPolicy
    }
}
