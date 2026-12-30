package com.autonomous.brsim.core.engine

import android.os.Handler
import android.os.Looper
import com.autonomous.brsim.core.ai.AdaptiveLearner
import com.autonomous.brsim.core.ai.PolicyStore
import com.autonomous.brsim.core.model.MatchRecord
import com.autonomous.brsim.core.model.SimulationSnapshot
import com.autonomous.brsim.core.storage.MatchHistoryStore
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Coordinates the autonomous simulation loop on a lightweight background executor
 * and publishes immutable HUD snapshots onto the main thread safely.
 */
class SimulationController(
    policyStore: PolicyStore,
    private val matchStore: MatchHistoryStore,
    private val onSnapshot: (SimulationSnapshot) -> Unit,
    private val onMatchesUpdated: (List<MatchRecord>) -> Unit
) {
    private val world = SimulationWorld()
    private val learner = AdaptiveLearner(policyStore)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val running = AtomicBoolean(false)
    private val disposed = AtomicBoolean(false)

    @Volatile
    private var speedMultiplier: Int = 1

    @Volatile
    private var autoContinue: Boolean = true

    @Volatile
    private var matchNumber: Int = 1

    @Volatile
    private var latestMatchScore: Int = 0

    @Volatile
    private var betweenMatchPauseMs: Long = 0L

    private var cachedRecords: List<MatchRecord> = emptyList()
    private var lastFrameEmitMs: Long = 0L
    private var tickTask: Runnable? = null

    init {
        cachedRecords = matchStore.loadRecent(60)
        matchNumber = (cachedRecords.size + 1)
        latestMatchScore = cachedRecords.firstOrNull()?.score ?: 0
        world.resetMatch(learner.currentPolicy)
    }

    fun getInitialRecords(): List<MatchRecord> = cachedRecords

    fun start() {
        if (disposed.get()) return
        if (running.compareAndSet(false, true)) {
            if (world.matchEnded) {
                world.resetMatch(learner.currentPolicy)
            }
            scheduleNextTick()
            emitSnapshotNow()
        }
    }

    fun stop() {
        running.set(false)
        emitSnapshotNow()
    }

    fun isRunning(): Boolean = running.get()

    fun setSpeedMultiplier(mult: Int) {
        speedMultiplier = mult.coerceIn(1, 8)
        emitSnapshotNow()
    }

    fun getSpeedMultiplier(): Int = speedMultiplier

    fun setAutoContinue(enabled: Boolean) {
        autoContinue = enabled
    }

    fun triggerNewMatch() {
        executor.execute {
            world.resetMatch(learner.currentPolicy)
            betweenMatchPauseMs = 0L
            emitSnapshotInternal()
        }
    }

    fun resetLearning() {
        executor.execute {
            learner.reset()
            world.resetMatch(learner.currentPolicy)
            latestMatchScore = 0
            emitSnapshotInternal()
        }
    }

    fun clearMatchLogs() {
        executor.execute {
            matchStore.clearAll()
            cachedRecords = emptyList()
            matchNumber = 1
            latestMatchScore = 0
            mainHandler.post { onMatchesUpdated(emptyList()) }
            emitSnapshotInternal()
        }
    }

    fun requestSnapshot() {
        executor.execute { emitSnapshotInternal() }
    }

    fun destroy() {
        disposed.set(true)
        running.set(false)
        executor.shutdownNow()
    }

    private fun scheduleNextTick() {
        if (disposed.get() || !running.get()) return
        val task = Runnable {
            if (disposed.get() || !running.get()) return@Runnable
            val startNs = System.nanoTime()

            if (world.matchEnded) {
                betweenMatchPauseMs -= 33L
                if (betweenMatchPauseMs <= 0L) {
                    if (autoContinue) {
                        world.resetMatch(learner.currentPolicy)
                    } else {
                        running.set(false)
                    }
                }
            } else {
                val steps = speedMultiplier.coerceIn(1, 8)
                val fixedDt = 0.033f
                for (s in 0 until steps) {
                    val result = world.step(fixedDt, learner.currentPolicy)
                    if (result != null) {
                        handleMatchComplete(result)
                        betweenMatchPauseMs = if (speedMultiplier >= 4) 450L else 1500L
                        break
                    }
                }
            }

            val nowMs = System.currentTimeMillis()
            if (nowMs - lastFrameEmitMs >= 32L) {
                lastFrameEmitMs = nowMs
                emitSnapshotInternal()
            }

            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            val delayMs = (33L - elapsedMs).coerceAtLeast(6L)
            if (!disposed.get() && running.get()) {
                executor.schedule({ tickTask?.run() }, delayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
        }
        tickTask = task
        executor.execute(task)
    }

    private fun handleMatchComplete(result: MatchResult) {
        val prevAvg = if (cachedRecords.isNotEmpty()) {
            cachedRecords.take(10).map { it.score }.average().toFloat()
        } else 0f

        val preGen = learner.generation
        val policyJson = learner.currentPolicy.toCompactJson()

        val (score, rewardDelta) = learner.evaluateMatchAndLearn(
            placement = result.placement,
            totalAgents = result.totalAgents,
            kills = result.kills,
            damageDealt = result.damageDealt,
            damageTaken = result.damageTaken,
            zoneDamageTaken = result.zoneDamageTaken,
            survivalSeconds = result.survivalSeconds,
            accuracyPct = result.accuracyPct,
            lootCollected = result.lootCollected,
            zonesSurvived = result.zonesSurvived,
            eliminatedByZone = result.eliminatedByZone,
            previousAvgScore = prevAvg
        )

        val record = MatchRecord(
            timestampMs = System.currentTimeMillis(),
            generation = preGen,
            placement = result.placement,
            totalAgents = result.totalAgents,
            won = result.won,
            kills = result.kills,
            damageDealt = result.damageDealt.roundToInt(),
            damageTaken = result.damageTaken.roundToInt(),
            zoneDamageTaken = result.zoneDamageTaken.roundToInt(),
            survivalSeconds = result.survivalSeconds.roundToInt(),
            accuracyPct = result.accuracyPct.roundToInt(),
            lootCollected = result.lootCollected,
            zonesSurvived = result.zonesSurvived,
            score = score,
            rewardDelta = rewardDelta,
            eliminatedByZone = result.eliminatedByZone,
            policySnapshot = policyJson
        )
        matchStore.insertMatch(record)
        cachedRecords = matchStore.loadRecent(60)
        matchNumber = cachedRecords.size + 1
        latestMatchScore = score

        val recordsCopy = cachedRecords
        mainHandler.post { onMatchesUpdated(recordsCopy) }
    }

    private fun emitSnapshotNow() {
        executor.execute { emitSnapshotInternal() }
    }

    private fun emitSnapshotInternal() {
        val total = cachedRecords.size
        val wins = cachedRecords.count { it.won }
        val avgScore = if (total > 0) cachedRecords.take(20).map { it.score }.average().toFloat() else 0f
        val winRate = if (total > 0) (wins.toFloat() / total) * 100f else 0f
        val (rankAr, levelPct) = AdaptiveLearner.computeRank(cachedRecords, avgScore, winRate)

        val snapshot = SimulationSnapshot(
            running = running.get(),
            matchNumber = matchNumber,
            matchTime = world.matchTime,
            speedMultiplier = speedMultiplier,
            aliveCount = world.combatants.count { it.alive },
            totalAgents = world.totalAgents,
            worldSize = world.worldSize,
            obstacles = world.obstacles.toList(),
            landmarks = world.landmarks.toList(),
            loot = world.lootItems.map { it.copy() },
            combatants = world.combatants.map { it.copy() },
            projectiles = world.projectiles.map { it.copy() },
            effects = world.effects.map { it.copy() },
            safeZone = world.safeZone.copy(),
            explorationGrid = world.heroPerception.explorationGrid.copyOf(),
            gridDim = world.heroPerception.gridDim,
            heroTelemetry = world.heroTelemetry.copy(
                plannedPath = world.heroTelemetry.plannedPath.toList(),
                utilityScores = LinkedHashMap(world.heroTelemetry.utilityScores)
            ),
            events = world.events.take(25),
            generation = learner.generation,
            policy = learner.currentPolicy,
            lastLearningNoteAr = learner.lastNoteAr,
            championScore = learner.championScore,
            avgScore = avgScore,
            winRatePct = winRate,
            totalMatches = total,
            performanceRankAr = rankAr,
            performanceLevelPct = levelPct,
            latestMatchScore = latestMatchScore
        )

        mainHandler.post { onSnapshot(snapshot) }
    }
}
