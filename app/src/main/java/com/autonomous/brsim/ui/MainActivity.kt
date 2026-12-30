package com.autonomous.brsim.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import com.autonomous.brsim.R
import com.autonomous.brsim.core.engine.SimulationController
import com.autonomous.brsim.core.model.AgentState
import com.autonomous.brsim.core.model.MatchRecord
import com.autonomous.brsim.core.model.SimulationSnapshot
import com.autonomous.brsim.core.storage.AndroidPolicyStore
import com.autonomous.brsim.core.storage.MatchDatabase
import com.autonomous.brsim.ui.adapter.MatchLogAdapter
import com.autonomous.brsim.ui.view.ArenaView
import com.autonomous.brsim.ui.view.PerformanceChartView
import com.autonomous.brsim.ui.view.UtilityBarsView
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var controller: SimulationController
    private lateinit var matchAdapter: MatchLogAdapter

    private lateinit var tvGenBadge: TextView
    private lateinit var btnStartAi: Button
    private lateinit var btnStopAi: Button
    private lateinit var btnNewMatch: Button
    private lateinit var tvStatusDot: TextView
    private lateinit var tvAiStatus: TextView
    private lateinit var tvPerfLevelMini: TextView

    private lateinit var tabArena: TextView
    private lateinit var tabPerformance: TextView
    private lateinit var tabLogs: TextView
    private lateinit var panelArena: View
    private lateinit var panelPerformance: View
    private lateinit var panelLogs: View

    private lateinit var tvAlive: TextView
    private lateinit var tvHeroHp: TextView
    private lateinit var tvHeroKills: TextView
    private lateinit var tvZonePhase: TextView
    private lateinit var arenaView: ArenaView
    private lateinit var btnToggleHeat: TextView
    private lateinit var btnTogglePath: TextView
    private lateinit var btnSpeed: TextView
    private lateinit var tvHeroWeapon: TextView
    private lateinit var tvHeroItems: TextView
    private lateinit var tvAiReasoning: TextView
    private lateinit var utilityBarsView: UtilityBarsView

    private lateinit var tvPerfRank: TextView
    private lateinit var tvPerfPct: TextView
    private lateinit var pbPerfLevel: ProgressBar
    private lateinit var tvLearningNote: TextView
    private lateinit var tvKpiWinRate: TextView
    private lateinit var tvKpiAvgScore: TextView
    private lateinit var tvKpiBest: TextView
    private lateinit var perfChart: PerformanceChartView
    private lateinit var tvPolicyWeights: TextView
    private lateinit var btnResetBrain: Button

    private lateinit var tvLiveEvents: TextView
    private lateinit var tvLogHeader: TextView
    private lateinit var btnClearLogs: TextView
    private lateinit var listMatchLogs: ListView
    private lateinit var tvEmptyLogs: TextView

    private var activeTab = 0
    private val speedSteps = intArrayOf(1, 2, 4, 8)
    private var speedIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupAdapterAndController()
        setupListeners()
        selectTab(0)
        controller.requestSnapshot()
    }

    private fun bindViews() {
        tvGenBadge = findViewById(R.id.tvGenBadge)
        btnStartAi = findViewById(R.id.btnStartAi)
        btnStopAi = findViewById(R.id.btnStopAi)
        btnNewMatch = findViewById(R.id.btnNewMatch)
        tvStatusDot = findViewById(R.id.tvStatusDot)
        tvAiStatus = findViewById(R.id.tvAiStatus)
        tvPerfLevelMini = findViewById(R.id.tvPerfLevelMini)

        tabArena = findViewById(R.id.tabArena)
        tabPerformance = findViewById(R.id.tabPerformance)
        tabLogs = findViewById(R.id.tabLogs)
        panelArena = findViewById(R.id.panelArena)
        panelPerformance = findViewById(R.id.panelPerformance)
        panelLogs = findViewById(R.id.panelLogs)

        tvAlive = findViewById(R.id.tvAlive)
        tvHeroHp = findViewById(R.id.tvHeroHp)
        tvHeroKills = findViewById(R.id.tvHeroKills)
        tvZonePhase = findViewById(R.id.tvZonePhase)
        arenaView = findViewById(R.id.arenaView)
        btnToggleHeat = findViewById(R.id.btnToggleHeat)
        btnTogglePath = findViewById(R.id.btnTogglePath)
        btnSpeed = findViewById(R.id.btnSpeed)
        tvHeroWeapon = findViewById(R.id.tvHeroWeapon)
        tvHeroItems = findViewById(R.id.tvHeroItems)
        tvAiReasoning = findViewById(R.id.tvAiReasoning)
        utilityBarsView = findViewById(R.id.utilityBarsView)

        tvPerfRank = findViewById(R.id.tvPerfRank)
        tvPerfPct = findViewById(R.id.tvPerfPct)
        pbPerfLevel = findViewById(R.id.pbPerfLevel)
        tvLearningNote = findViewById(R.id.tvLearningNote)
        tvKpiWinRate = findViewById(R.id.tvKpiWinRate)
        tvKpiAvgScore = findViewById(R.id.tvKpiAvgScore)
        tvKpiBest = findViewById(R.id.tvKpiBest)
        perfChart = findViewById(R.id.perfChart)
        tvPolicyWeights = findViewById(R.id.tvPolicyWeights)
        btnResetBrain = findViewById(R.id.btnResetBrain)

        tvLiveEvents = findViewById(R.id.tvLiveEvents)
        tvLogHeader = findViewById(R.id.tvLogHeader)
        btnClearLogs = findViewById(R.id.btnClearLogs)
        listMatchLogs = findViewById(R.id.listMatchLogs)
        tvEmptyLogs = findViewById(R.id.tvEmptyLogs)
    }

    private fun setupAdapterAndController() {
        matchAdapter = MatchLogAdapter()
        listMatchLogs.adapter = matchAdapter

        val policyStore = AndroidPolicyStore(this)
        val matchDb = MatchDatabase(this)

        controller = SimulationController(
            policyStore = policyStore,
            matchStore = matchDb,
            onSnapshot = ::renderSnapshot,
            onMatchesUpdated = ::renderMatches
        )
        renderMatches(controller.getInitialRecords())
    }

    private fun setupListeners() {
        btnStartAi.setOnClickListener {
            controller.start()
        }

        btnStopAi.setOnClickListener {
            controller.stop()
        }

        btnNewMatch.setOnClickListener {
            controller.triggerNewMatch()
        }

        tabArena.setOnClickListener { selectTab(0) }
        tabPerformance.setOnClickListener { selectTab(1) }
        tabLogs.setOnClickListener { selectTab(2) }

        btnToggleHeat.setOnClickListener {
            arenaView.showHeatmap = !arenaView.showHeatmap
            btnToggleHeat.setBackgroundResource(
                if (arenaView.showHeatmap) R.drawable.bg_chip_active else R.drawable.bg_btn_chip
            )
            btnToggleHeat.setTextColor(
                Color.parseColor(if (arenaView.showHeatmap) "#00F0FF" else "#94B0CE")
            )
        }

        btnTogglePath.setOnClickListener {
            arenaView.showAiPath = !arenaView.showAiPath
            btnTogglePath.setBackgroundResource(
                if (arenaView.showAiPath) R.drawable.bg_chip_active else R.drawable.bg_btn_chip
            )
            btnTogglePath.setTextColor(
                Color.parseColor(if (arenaView.showAiPath) "#00F0FF" else "#94B0CE")
            )
        }

        btnSpeed.setOnClickListener {
            speedIndex = (speedIndex + 1) % speedSteps.size
            val mult = speedSteps[speedIndex]
            controller.setSpeedMultiplier(mult)
            btnSpeed.text = "السرعة: ${mult}x"
        }

        btnResetBrain.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("إعادة ضبط الذكاء الاصطناعي")
                .setMessage("هل تريد إعادة أوزان اتخاذ القرار إلى القيم الافتراضية؟ (سيبقى سجل المباريات محفوظاً)")
                .setPositiveButton("إعادة ضبط") { _, _ -> controller.resetLearning() }
                .setNegativeButton("إلغاء", null)
                .show()
        }

        btnClearLogs.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("مسح سجل المباريات")
                .setMessage("سيتم حذف جميع نتائج المباريات المحفوظة في قاعدة البيانات المحلية.")
                .setPositiveButton("مسح") { _, _ -> controller.clearMatchLogs() }
                .setNegativeButton("إلغاء", null)
                .show()
        }
    }

    private fun selectTab(index: Int) {
        activeTab = index
        panelArena.visibility = if (index == 0) View.VISIBLE else View.GONE
        panelPerformance.visibility = if (index == 1) View.VISIBLE else View.GONE
        panelLogs.visibility = if (index == 2) View.VISIBLE else View.GONE

        styleTab(tabArena, index == 0)
        styleTab(tabPerformance, index == 1)
        styleTab(tabLogs, index == 2)
    }

    private fun styleTab(tab: TextView, active: Boolean) {
        tab.setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_btn_chip)
        tab.setTextColor(Color.parseColor(if (active) "#00F0FF" else "#94B0CE"))
    }

    private fun renderSnapshot(snap: SimulationSnapshot) {
        tvGenBadge.text = "GEN #${snap.generation}"
        tvPerfLevelMini.text = "الأداء: ${snap.performanceLevelPct}%"

        if (snap.running) {
            tvStatusDot.setTextColor(Color.parseColor("#00E676"))
            tvAiStatus.text = "نشط — ${snap.heroTelemetry.state.labelAr}"
            btnStartAi.alpha = 0.65f
            btnStopAi.alpha = 1f
        } else {
            tvStatusDot.setTextColor(Color.parseColor("#FFB800"))
            tvAiStatus.text = getString(R.string.status_ready)
            btnStartAi.alpha = 1f
            btnStopAi.alpha = 0.65f
        }

        val hero = snap.combatants.firstOrNull { it.isHeroAI }

        // Tab 1: Live Arena
        tvAlive.text = "الأحياء: ${snap.aliveCount}/${snap.totalAgents}"
        tvHeroHp.text = "HP: ${hero?.hp?.toInt() ?: 0}"
        tvHeroHp.setTextColor(
            Color.parseColor(
                when {
                    (hero?.hp ?: 0f) > 55f -> "#00E676"
                    (hero?.hp ?: 0f) > 25f -> "#FFB800"
                    else -> "#FF3D57"
                }
            )
        )
        tvHeroKills.text = "إقصاء: ${hero?.killCount ?: 0}"
        val zoneTag = if (snap.safeZone.isShrinking) "يتقلص!" else "${snap.safeZone.phaseTimer.toInt()}ث"
        tvZonePhase.text = "زون ${snap.safeZone.phase} ($zoneTag)"

        if (hero != null) {
            val secLabel = hero.secondaryWeapon?.let { " | +${it.labelAr}" } ?: ""
            tvHeroWeapon.text = "السلاح: ${hero.activeWeapon.labelAr} (${hero.magAmmo}/${hero.reserveAmmo})$secLabel"
            tvHeroItems.text = "درع: ${hero.shield.toInt()} | إسعاف: ${hero.medkits} | قنابل: ${hero.grenades}"
        }
        tvAiReasoning.text = "القرار التكتيكي: ${snap.heroTelemetry.reasoningAr}"

        if (activeTab == 0) {
            arenaView.updateSnapshot(snap)
            utilityBarsView.update(snap.heroTelemetry.utilityScores, snap.heroTelemetry.state)
        }

        // Tab 2: Performance & Adaptive Learning
        tvPerfRank.text = snap.performanceRankAr
        tvPerfPct.text = "${snap.performanceLevelPct}%"
        pbPerfLevel.progress = snap.performanceLevelPct
        tvLearningNote.text = "تحليل التعلم التكيفي: ${snap.lastLearningNoteAr}"
        tvKpiWinRate.text = String.format(Locale.US, "%.0f%%", snap.winRatePct)
        tvKpiAvgScore.text = String.format(Locale.US, "%.0f", snap.avgScore)
        tvKpiBest.text = "${snap.championScore}"

        val p = snap.policy
        tvPolicyWeights.text = buildString {
            appendLine("• المبادرة الهجومية (Aggression): ${pct(p.aggression)}")
            appendLine("• أولوية جمع العتاد (Loot Priority): ${pct(p.lootPriority)}")
            appendLine("• الحذر من المنطقة الآمنة (Zone Caution): ${pct(p.zoneCaution)}")
            appendLine("• عتبة استخدام الإسعاف (Heal Threshold): ${pct(p.healThreshold)}")
            appendLine("• الاعتماد على الغطاء (Cover Affinity): ${pct(p.coverAffinity)}")
            appendLine("• كثافة المناورة القتالية (Strafe): ${pct(p.strafeIntensity)}")
            append("• مدى الاشتباك المفضل (Range Factor): ${pct(p.preferredRangeFactor)}")
        }

        // Tab 3: Live Events Ticker
        if (snap.events.isNotEmpty()) {
            val sb = StringBuilder()
            val showCount = minOf(6, snap.events.size)
            for (i in 0 until showCount) {
                val ev = snap.events[i]
                if (i > 0) sb.append('\n')
                sb.append(String.format(Locale.US, "[%02d:%02d] %s", (ev.matchTime / 60).toInt(), (ev.matchTime % 60).toInt(), ev.messageAr))
            }
            tvLiveEvents.text = sb.toString()
        }
    }

    private fun renderMatches(records: List<MatchRecord>) {
        matchAdapter.submitList(records)
        tvLogHeader.text = "سجل المباريات المحفوظ (${records.size} مباراة)"
        val empty = records.isEmpty()
        tvEmptyLogs.visibility = if (empty) View.VISIBLE else View.GONE
        listMatchLogs.visibility = if (empty) View.GONE else View.VISIBLE

        val chronologicalScores = records.asReversed().map { it.score }
        perfChart.setScores(chronologicalScores)
    }

    private fun pct(value: Float): String = String.format(Locale.US, "%.0f%%", value * 100f)

    override fun onPause() {
        super.onPause()
        // Keep CPU light when app is backgrounded
        if (controller.isRunning()) {
            controller.stop()
        }
    }

    override fun onDestroy() {
        controller.destroy()
        super.onDestroy()
    }
}
