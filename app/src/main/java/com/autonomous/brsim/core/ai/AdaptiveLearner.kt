package com.autonomous.brsim.core.ai

import com.autonomous.brsim.core.model.AiPolicyWeights
import com.autonomous.brsim.core.model.MatchRecord
import kotlin.math.roundToInt
import kotlin.random.Random

interface PolicyStore {
    fun loadPolicy(): AiPolicyWeights
    fun savePolicy(policy: AiPolicyWeights)
    fun loadChampionPolicy(): AiPolicyWeights
    fun saveChampionPolicy(policy: AiPolicyWeights)
    fun loadGeneration(): Int
    fun saveGeneration(gen: Int)
    fun loadChampionScore(): Int
    fun saveChampionScore(score: Int)
    fun loadLastNote(): String
    fun saveLastNote(note: String)
    fun clearAll()
}

class InMemoryPolicyStore : PolicyStore {
    private var policy = AiPolicyWeights()
    private var champion = AiPolicyWeights()
    private var gen = 1
    private var champScore = 0
    private var note = "تهيئة أولية للذكاء المستقل — جاهز للتعلم من نتائج المباريات"

    override fun loadPolicy(): AiPolicyWeights = policy
    override fun savePolicy(policy: AiPolicyWeights) { this.policy = policy }
    override fun loadChampionPolicy(): AiPolicyWeights = champion
    override fun saveChampionPolicy(policy: AiPolicyWeights) { this.champion = policy }
    override fun loadGeneration(): Int = gen
    override fun saveGeneration(gen: Int) { this.gen = gen }
    override fun loadChampionScore(): Int = champScore
    override fun saveChampionScore(score: Int) { this.champScore = score }
    override fun loadLastNote(): String = note
    override fun saveLastNote(note: String) { this.note = note }
    override fun clearAll() {
        policy = AiPolicyWeights()
        champion = AiPolicyWeights()
        gen = 1
        champScore = 0
        note = "تمت إعادة ضبط أوزان الذكاء الاصطناعي إلى الإعدادات الافتراضية"
    }
}

/**
 * Post-match adaptive learner:
 * Computes match reward signals, identifies failure/success causes,
 * tunes tactical policy weights using bounded reinforcement + evolutionary exploration,
 * and promotes new champion policies across generations.
 */
class AdaptiveLearner(
    private val store: PolicyStore,
    private val random: Random = Random(System.currentTimeMillis())
) {
    var currentPolicy: AiPolicyWeights = store.loadPolicy()
        private set
    var championPolicy: AiPolicyWeights = store.loadChampionPolicy()
        private set
    var generation: Int = store.loadGeneration().coerceAtLeast(1)
        private set
    var championScore: Int = store.loadChampionScore()
        private set
    var lastNoteAr: String = store.loadLastNote()
        private set

    fun evaluateMatchAndLearn(
        placement: Int,
        totalAgents: Int,
        kills: Int,
        damageDealt: Float,
        damageTaken: Float,
        zoneDamageTaken: Float,
        survivalSeconds: Float,
        accuracyPct: Float,
        lootCollected: Int,
        zonesSurvived: Int,
        eliminatedByZone: Boolean,
        previousAvgScore: Float
    ): Pair<Int, Float> {
        val won = placement == 1
        val placementBonus = ((totalAgents - placement).toFloat() / (totalAgents - 1).coerceAtLeast(1)) * 420f
        val winBonus = if (won) 260f else 0f
        val combatScore = kills * 120f + damageDealt * 0.45f
        val survivalScore = survivalSeconds.coerceAtMost(180f) * 1.4f
        val accuracyScore = accuracyPct.coerceIn(0f, 100f) * 1.2f
        val efficiencyScore = lootCollected * 18f + zonesSurvived * 35f
        val zonePenalty = if (eliminatedByZone) 140f else (zoneDamageTaken * 0.9f)

        val score = (placementBonus + winBonus + combatScore + survivalScore + accuracyScore + efficiencyScore - zonePenalty)
            .coerceAtLeast(25f)
            .roundToInt()

        val baseline = if (previousAvgScore > 1f) previousAvgScore else 380f
        val rewardDelta = ((score - baseline) / baseline).coerceIn(-0.85f, 1.25f)

        // Update champion if this generation achieved a new best score
        if (score > championScore) {
            championScore = score
            championPolicy = currentPolicy
            store.saveChampionScore(championScore)
            store.saveChampionPolicy(championPolicy)
        }

        val reasons = ArrayList<String>(3)
        var agg = currentPolicy.aggression
        var loot = currentPolicy.lootPriority
        var zone = currentPolicy.zoneCaution
        var heal = currentPolicy.healThreshold
        var cover = currentPolicy.coverAffinity
        var strafe = currentPolicy.strafeIntensity
        var rangeF = currentPolicy.preferredRangeFactor
        var minHp = currentPolicy.engagementMinHp

        // Targeted diagnostic adjustments based on match events
        val step = 0.045f
        if (eliminatedByZone || zoneDamageTaken > 28f) {
            zone += step * 1.4f
            loot -= step * 0.4f
            reasons.add("رفع الحذر من المنطقة الآمنة")
        }

        if (placement > totalAgents / 2 && damageTaken > damageDealt * 1.25f) {
            cover += step * 1.1f
            heal += step * 0.9f
            minHp += step * 0.7f
            agg -= step * 0.7f
            reasons.add("زيادة الاعتماد على الغطاء والعلاج المبكر")
        } else if (won || (placement <= 3 && kills >= 2)) {
            // Reinforce winning traits slightly toward current policy
            agg += step * 0.35f
            strafe += step * 0.3f
            reasons.add("تعزيز استراتيجية الفوز والمناورة القتالية")
        } else if (kills == 0 && placement <= totalAgents / 2) {
            agg += step * 0.9f
            rangeF -= step * 0.3f
            reasons.add("رفع المبادرة الهجومية لاقتناص الإقصاءات")
        }

        if (accuracyPct < 30f) {
            strafe += step * 0.5f
            rangeF -= step * 0.45f
            reasons.add("تقليص مسافة الاشتباك لرفع دقة الإصابة")
        }

        if (lootCollected <= 1) {
            loot += step * 1.0f
            reasons.add("تحسين أولوية جمع العتاد مبكراً")
        }

        // If performance dropped significantly below champion, pull softly toward champion weights
        if (rewardDelta < -0.22f && championScore > 0) {
            agg = lerp(agg, championPolicy.aggression, 0.35f)
            loot = lerp(loot, championPolicy.lootPriority, 0.35f)
            zone = lerp(zone, championPolicy.zoneCaution, 0.35f)
            heal = lerp(heal, championPolicy.healThreshold, 0.35f)
            cover = lerp(cover, championPolicy.coverAffinity, 0.35f)
            strafe = lerp(strafe, championPolicy.strafeIntensity, 0.35f)
            rangeF = lerp(rangeF, championPolicy.preferredRangeFactor, 0.35f)
            minHp = lerp(minHp, championPolicy.engagementMinHp, 0.35f)
            reasons.add("تعديل الأوزان نحو أفضل نسخة (البطل)")
        }

        // Small bounded exploration noise to keep discovering better strategies
        val exploreRate = (0.038f / (1f + generation * 0.03f)).coerceAtLeast(0.012f)
        fun noise(): Float = (random.nextFloat() * 2f - 1f) * exploreRate

        currentPolicy = AiPolicyWeights(
            aggression = agg + noise(),
            lootPriority = loot + noise(),
            zoneCaution = zone + noise(),
            healThreshold = heal + noise(),
            coverAffinity = cover + noise(),
            strafeIntensity = strafe + noise(),
            preferredRangeFactor = rangeF + noise(),
            engagementMinHp = minHp + noise()
        ).clamped()

        generation++
        lastNoteAr = if (reasons.isNotEmpty()) {
            "الجيل #$generation: ${reasons.take(2).joinToString(" + ")}"
        } else {
            "الجيل #$generation: استقرار الأداء مع استكشاف تكتيكي دقيق"
        }

        store.savePolicy(currentPolicy)
        store.saveGeneration(generation)
        store.saveLastNote(lastNoteAr)

        return Pair(score, rewardDelta)
    }

    fun reset() {
        store.clearAll()
        currentPolicy = store.loadPolicy()
        championPolicy = store.loadChampionPolicy()
        generation = store.loadGeneration()
        championScore = store.loadChampionScore()
        lastNoteAr = store.loadLastNote()
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        fun computeRank(records: List<MatchRecord>, avgScore: Float, winRate: Float): Pair<String, Int> {
            val levelPct = ((avgScore / 900f) * 70f + (winRate * 0.3f) + (records.size.coerceAtMost(20) * 0.5f))
                .roundToInt()
                .coerceIn(5, 100)
            val rank = when {
                levelPct >= 85 -> "نخبة الذكاء (APEX)"
                levelPct >= 70 -> "محترف تكتيكي (PRO)"
                levelPct >= 52 -> "مقاتل متقدم (ADVANCED)"
                levelPct >= 34 -> "متعلم نشط (LEARNER)"
                else -> "مبتدئ (ROOKIE)"
            }
            return Pair(rank, levelPct)
        }
    }
}
