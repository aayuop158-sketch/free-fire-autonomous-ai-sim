package com.autonomous.brsim.core.storage

import android.content.Context
import com.autonomous.brsim.core.ai.PolicyStore
import com.autonomous.brsim.core.model.AiPolicyWeights

class AndroidPolicyStore(context: Context) : PolicyStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadPolicy(): AiPolicyWeights = readWeights("cur")
    override fun savePolicy(policy: AiPolicyWeights) = writeWeights("cur", policy)

    override fun loadChampionPolicy(): AiPolicyWeights = readWeights("champ")
    override fun saveChampionPolicy(policy: AiPolicyWeights) = writeWeights("champ", policy)

    override fun loadGeneration(): Int = prefs.getInt("generation", 1).coerceAtLeast(1)
    override fun saveGeneration(gen: Int) {
        prefs.edit().putInt("generation", gen).apply()
    }

    override fun loadChampionScore(): Int = prefs.getInt("champion_score", 0)
    override fun saveChampionScore(score: Int) {
        prefs.edit().putInt("champion_score", score).apply()
    }

    override fun loadLastNote(): String =
        prefs.getString("last_note", "تهيئة أولية للذكاء المستقل — جاهز للتعلم من نتائج المباريات") ?: ""

    override fun saveLastNote(note: String) {
        prefs.edit().putString("last_note", note).apply()
    }

    override fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun readWeights(prefix: String): AiPolicyWeights {
        val d = AiPolicyWeights()
        return AiPolicyWeights(
            aggression = prefs.getFloat("${prefix}_agg", d.aggression),
            lootPriority = prefs.getFloat("${prefix}_loot", d.lootPriority),
            zoneCaution = prefs.getFloat("${prefix}_zone", d.zoneCaution),
            healThreshold = prefs.getFloat("${prefix}_heal", d.healThreshold),
            coverAffinity = prefs.getFloat("${prefix}_cov", d.coverAffinity),
            strafeIntensity = prefs.getFloat("${prefix}_strf", d.strafeIntensity),
            preferredRangeFactor = prefs.getFloat("${prefix}_rng", d.preferredRangeFactor),
            engagementMinHp = prefs.getFloat("${prefix}_minHp", d.engagementMinHp)
        ).clamped()
    }

    private fun writeWeights(prefix: String, w: AiPolicyWeights) {
        prefs.edit()
            .putFloat("${prefix}_agg", w.aggression)
            .putFloat("${prefix}_loot", w.lootPriority)
            .putFloat("${prefix}_zone", w.zoneCaution)
            .putFloat("${prefix}_heal", w.healThreshold)
            .putFloat("${prefix}_cov", w.coverAffinity)
            .putFloat("${prefix}_strf", w.strafeIntensity)
            .putFloat("${prefix}_rng", w.preferredRangeFactor)
            .putFloat("${prefix}_minHp", w.engagementMinHp)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "autonomous_ai_policy_prefs"
    }
}
