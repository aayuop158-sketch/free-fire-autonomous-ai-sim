package com.autonomous.brsim.core.model

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class Vec2(val x: Float = 0f, val y: Float = 0f) {
    operator fun plus(other: Vec2) = Vec2(x + other.x, y + other.y)
    operator fun minus(other: Vec2) = Vec2(x - other.x, y - other.y)
    operator fun times(scalar: Float) = Vec2(x * scalar, y * scalar)

    fun length(): Float = hypot(x, y)

    fun distanceTo(other: Vec2): Float = hypot(x - other.x, y - other.y)

    fun normalized(): Vec2 {
        val len = length()
        return if (len > 1e-5f) Vec2(x / len, y / len) else ZERO
    }

    fun dot(other: Vec2): Float = x * other.x + y * other.y

    fun angle(): Float = atan2(y, x)

    fun clampedToWorld(margin: Float, worldSize: Float): Vec2 = Vec2(
        x.coerceIn(margin, worldSize - margin),
        y.coerceIn(margin, worldSize - margin)
    )

    companion object {
        val ZERO = Vec2(0f, 0f)
        fun fromAngle(radians: Float, magnitude: Float = 1f) =
            Vec2(cos(radians) * magnitude, sin(radians) * magnitude)
    }
}

enum class ObstacleKind {
    BUILDING,
    WALL,
    CRATE,
    ROCK
}

data class TerrainObstacle(
    val id: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val kind: ObstacleKind,
    val label: String? = null
) {
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun containsPoint(x: Float, y: Float, pad: Float = 0f): Boolean {
        return x >= left - pad && x <= right + pad && y >= top - pad && y <= bottom + pad
    }

    fun intersectsCircle(pos: Vec2, radius: Float): Boolean {
        val closestX = pos.x.coerceIn(left, right)
        val closestY = pos.y.coerceIn(top, bottom)
        val dx = pos.x - closestX
        val dy = pos.y - closestY
        return (dx * dx + dy * dy) < (radius * radius)
    }

    /** Push a circular entity cleanly outside this AABB obstacle. */
    fun resolveCircle(pos: Vec2, radius: Float): Vec2 {
        val closestX = pos.x.coerceIn(left, right)
        val closestY = pos.y.coerceIn(top, bottom)
        val dx = pos.x - closestX
        val dy = pos.y - closestY
        val distSq = dx * dx + dy * dy
        if (distSq >= radius * radius) return pos
        val dist = kotlin.math.sqrt(distSq)
        if (dist > 1e-4f) {
            val push = radius - dist
            return Vec2(pos.x + (dx / dist) * push, pos.y + (dy / dist) * push)
        }
        // Center is inside box; push out along minimum penetration axis.
        val dLeft = pos.x - left
        val dRight = right - pos.x
        val dTop = pos.y - top
        val dBottom = bottom - pos.y
        val minD = minOf(dLeft, dRight, dTop, dBottom)
        return when (minD) {
            dLeft -> Vec2(left - radius, pos.y)
            dRight -> Vec2(right + radius, pos.y)
            dTop -> Vec2(pos.x, top - radius)
            else -> Vec2(pos.x, bottom + radius)
        }
    }

    /** Fast slab-method segment-AABB intersection test for line of sight & projectiles. */
    fun intersectsSegment(a: Vec2, b: Vec2): Boolean {
        val dx = b.x - a.x
        val dy = b.y - a.y
        var tMin = 0f
        var tMax = 1f

        if (kotlin.math.abs(dx) < 1e-6f) {
            if (a.x < left || a.x > right) return false
        } else {
            val inv = 1f / dx
            var t1 = (left - a.x) * inv
            var t2 = (right - a.x) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = maxOf(tMin, t1)
            tMax = minOf(tMax, t2)
            if (tMin > tMax) return false
        }

        if (kotlin.math.abs(dy) < 1e-6f) {
            if (a.y < top || a.y > bottom) return false
        } else {
            val inv = 1f / dy
            var t1 = (top - a.y) * inv
            var t2 = (bottom - a.y) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = maxOf(tMin, t1)
            tMax = minOf(tMax, t2)
            if (tMin > tMax) return false
        }

        return true
    }
}

data class Landmark(
    val nameAr: String,
    val pos: Vec2
)

enum class WeaponType(
    val code: String,
    val labelAr: String,
    val tier: Int,
    val damage: Float,
    val fireInterval: Float,
    val range: Float,
    val idealRange: Float,
    val projectileSpeed: Float,
    val spreadRad: Float,
    val magSize: Int,
    val reloadTime: Float
) {
    PISTOL("M19", "مسدس", 1, 13f, 0.42f, 240f, 110f, 520f, 0.085f, 12, 1.3f),
    SHOTGUN("M1887", "شوزن", 2, 34f, 0.72f, 165f, 85f, 560f, 0.14f, 6, 1.6f),
    SMG("MP40", "رشاش خفيف", 2, 11.5f, 0.14f, 245f, 125f, 610f, 0.11f, 28, 1.5f),
    RIFLE("AK-CYBER", "بندقية هجومية", 3, 21f, 0.23f, 360f, 210f, 690f, 0.065f, 26, 1.7f),
    SNIPER("AWM-X", "قناصة", 4, 58f, 1.05f, 520f, 350f, 920f, 0.022f, 5, 2.1f);

    fun effectivenessAt(distance: Float): Float {
        if (distance > range * 1.08f) return 0.1f
        val diff = kotlin.math.abs(distance - idealRange) / range
        val rangeFit = (1f - diff * 0.75f).coerceIn(0.25f, 1f)
        val dps = (damage / fireInterval)
        return (dps * 0.015f + tier * 0.25f) * rangeFit
    }
}

enum class ItemType(val labelAr: String, val shortCode: String) {
    WEAPON_RIFLE("بندقية AK-CYBER", "AR"),
    WEAPON_SMG("رشاش MP40", "SMG"),
    WEAPON_SHOTGUN("شوزن M1887", "SG"),
    WEAPON_SNIPER("قناصة AWM-X", "SR"),
    MEDKIT("حقيبة إسعاف", "MED"),
    SHIELD_VEST("درع حماية", "SHD"),
    AMMO_PACK("ذخيرة", "AMO"),
    GRENADE("قنبلة تكتيكية", "GRN");

    fun toWeaponType(): WeaponType? = when (this) {
        WEAPON_RIFLE -> WeaponType.RIFLE
        WEAPON_SMG -> WeaponType.SMG
        WEAPON_SHOTGUN -> WeaponType.SHOTGUN
        WEAPON_SNIPER -> WeaponType.SNIPER
        else -> null
    }
}

data class LootItem(
    val id: Int,
    val pos: Vec2,
    val type: ItemType,
    var pickedUp: Boolean = false
)

enum class AgentState(val labelAr: String, val code: String) {
    IDLE("في وضع الاستعداد", "IDLE"),
    EXPLORE("استكشاف الخريطة", "EXPLORE"),
    LOOT("جمع العتاد والموارد", "LOOT"),
    ROTATE_ZONE("الانتقال للمنطقة الآمنة", "ZONE"),
    ENGAGE("اشتباك مباشر", "ENGAGE"),
    STRAFE_DUEL("مناورة وقتال", "DUEL"),
    TAKE_COVER("احتماء وتغطية", "COVER"),
    RETREAT_HEAL("انسحاب وعلاج", "HEAL"),
    VICTORY("تحقيق النصر", "WIN"),
    DEAD("تم الإقصاء", "KO")
}

enum class BotArchetype(val labelAr: String) {
    HERO_AI("الذكاء المستقل"),
    RUSHER("مهاجم"),
    SNIPER("قناص"),
    SURVIVOR("ناجٍ تكتيكي"),
    LOOTER("جامع عتاد")
}

data class Combatant(
    val id: Int,
    val name: String,
    val isHeroAI: Boolean,
    val archetype: BotArchetype,
    var pos: Vec2,
    var vel: Vec2 = Vec2.ZERO,
    var facingAngle: Float = 0f,
    var hp: Float = 100f,
    val maxHp: Float = 100f,
    var shield: Float = 25f,
    val maxShield: Float = 100f,
    var primaryWeapon: WeaponType = WeaponType.PISTOL,
    var secondaryWeapon: WeaponType? = null,
    var activeSlot: Int = 0, // 0 = primary, 1 = secondary
    var magAmmo: Int = WeaponType.PISTOL.magSize,
    var reserveAmmo: Int = 42,
    var medkits: Int = 1,
    var grenades: Int = 0,
    var killCount: Int = 0,
    var damageDealt: Float = 0f,
    var damageTaken: Float = 0f,
    var distanceTraveled: Float = 0f,
    var shotsFired: Int = 0,
    var shotsHit: Int = 0,
    var lootCollected: Int = 0,
    var zoneDamageTaken: Float = 0f,
    var state: AgentState = AgentState.IDLE,
    var alive: Boolean = true,
    var fireCooldown: Float = 0f,
    var reloadTimer: Float = 0f,
    var healTimer: Float = 0f,
    var grenadeCooldown: Float = 0f,
    var hitFlashTimer: Float = 0f,
    var strafeDir: Float = 1f,
    var strafeSwitchTimer: Float = 0f,
    var lastThreatPos: Vec2? = null,
    var lastHitTime: Float = -10f,
    var survivalTime: Float = 0f,
    var eliminatedByZone: Boolean = false
) {
    val activeWeapon: WeaponType
        get() = if (activeSlot == 1 && secondaryWeapon != null) secondaryWeapon!! else primaryWeapon

    val accuracyPct: Float
        get() = if (shotsFired > 0) (shotsHit.toFloat() / shotsFired.toFloat()) * 100f else 0f

    val totalEffectiveHp: Float get() = hp + shield * 0.85f
}

data class SafeZone(
    var center: Vec2,
    var currentRadius: Float,
    var targetCenter: Vec2,
    var targetRadius: Float,
    var phase: Int = 1,
    var phaseTimer: Float = 14f,
    var isShrinking: Boolean = false,
    var shrinkSpeed: Float = 22f,
    var dps: Float = 2.8f
) {
    fun distanceOutside(pos: Vec2): Float = pos.distanceTo(center) - currentRadius
    fun isOutside(pos: Vec2): Boolean = distanceOutside(pos) > 0f
}

data class Projectile(
    val id: Int,
    val ownerId: Int,
    var pos: Vec2,
    val vel: Vec2,
    val damage: Float,
    var remainingLife: Float,
    val isHero: Boolean,
    val isGrenade: Boolean = false,
    var targetPos: Vec2? = null
)

data class VisualEffect(
    val pos: Vec2,
    val colorHex: Int,
    var life: Float,
    val maxLife: Float,
    val radius: Float,
    val isRing: Boolean = false,
    val endPos: Vec2? = null
)

enum class EventSeverity {
    INFO, GOOD, WARN, DANGER, AI
}

data class SimulationEvent(
    val id: Long,
    val matchTime: Float,
    val messageAr: String,
    val severity: EventSeverity
)

data class AiPolicyWeights(
    val aggression: Float = 0.52f,
    val lootPriority: Float = 0.62f,
    val zoneCaution: Float = 0.68f,
    val healThreshold: Float = 0.48f,
    val coverAffinity: Float = 0.58f,
    val strafeIntensity: Float = 0.60f,
    val preferredRangeFactor: Float = 0.78f,
    val engagementMinHp: Float = 0.28f
) {
    fun clamped(): AiPolicyWeights = AiPolicyWeights(
        aggression = aggression.coerceIn(0.15f, 0.98f),
        lootPriority = lootPriority.coerceIn(0.15f, 0.98f),
        zoneCaution = zoneCaution.coerceIn(0.20f, 0.99f),
        healThreshold = healThreshold.coerceIn(0.20f, 0.80f),
        coverAffinity = coverAffinity.coerceIn(0.15f, 0.98f),
        strafeIntensity = strafeIntensity.coerceIn(0.15f, 0.99f),
        preferredRangeFactor = preferredRangeFactor.coerceIn(0.35f, 1.0f),
        engagementMinHp = engagementMinHp.coerceIn(0.12f, 0.65f)
    )

    fun toCompactJson(): String {
        return """{"agg":${f(aggression)},"loot":${f(lootPriority)},"zone":${f(zoneCaution)},"heal":${f(healThreshold)},"cov":${f(coverAffinity)},"strf":${f(strafeIntensity)},"rng":${f(preferredRangeFactor)},"minHp":${f(engagementMinHp)}}"""
    }

    private fun f(v: Float): String = String.format(java.util.Locale.US, "%.3f", v)
}

data class MatchRecord(
    val id: Long = 0L,
    val timestampMs: Long,
    val generation: Int,
    val placement: Int,
    val totalAgents: Int,
    val won: Boolean,
    val kills: Int,
    val damageDealt: Int,
    val damageTaken: Int,
    val zoneDamageTaken: Int,
    val survivalSeconds: Int,
    val accuracyPct: Int,
    val lootCollected: Int,
    val zonesSurvived: Int,
    val score: Int,
    val rewardDelta: Float,
    val eliminatedByZone: Boolean,
    val policySnapshot: String
)

data class AiTelemetry(
    val state: AgentState = AgentState.IDLE,
    val reasoningAr: String = "النظام في وضع الاستعداد",
    val targetPos: Vec2? = null,
    val targetEnemyId: Int? = null,
    val plannedPath: List<Vec2> = emptyList(),
    val utilityScores: Map<AgentState, Float> = emptyMap(),
    val explorationPct: Float = 0f,
    val visibleEnemies: Int = 0,
    val visibleLoot: Int = 0,
    val zoneUrgency: Float = 0f
)

data class SimulationSnapshot(
    val running: Boolean,
    val matchNumber: Int,
    val matchTime: Float,
    val speedMultiplier: Int,
    val aliveCount: Int,
    val totalAgents: Int,
    val worldSize: Float,
    val obstacles: List<TerrainObstacle>,
    val landmarks: List<Landmark>,
    val loot: List<LootItem>,
    val combatants: List<Combatant>,
    val projectiles: List<Projectile>,
    val effects: List<VisualEffect>,
    val safeZone: SafeZone,
    val explorationGrid: FloatArray,
    val gridDim: Int,
    val heroTelemetry: AiTelemetry,
    val events: List<SimulationEvent>,
    val generation: Int,
    val policy: AiPolicyWeights,
    val lastLearningNoteAr: String,
    val championScore: Int,
    val avgScore: Float,
    val winRatePct: Float,
    val totalMatches: Int,
    val performanceRankAr: String,
    val performanceLevelPct: Int,
    val latestMatchScore: Int
)
