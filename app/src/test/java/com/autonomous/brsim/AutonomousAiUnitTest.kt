package com.autonomous.brsim

import com.autonomous.brsim.core.ai.AdaptiveLearner
import com.autonomous.brsim.core.ai.GridPathfinder
import com.autonomous.brsim.core.ai.InMemoryPolicyStore
import com.autonomous.brsim.core.ai.PerceptionSystem
import com.autonomous.brsim.core.engine.MatchResult
import com.autonomous.brsim.core.engine.SimulationWorld
import com.autonomous.brsim.core.model.AgentState
import com.autonomous.brsim.core.model.AiPolicyWeights
import com.autonomous.brsim.core.model.BotArchetype
import com.autonomous.brsim.core.model.Combatant
import com.autonomous.brsim.core.model.ItemType
import com.autonomous.brsim.core.model.LootItem
import com.autonomous.brsim.core.model.MatchRecord
import com.autonomous.brsim.core.model.ObstacleKind
import com.autonomous.brsim.core.model.SafeZone
import com.autonomous.brsim.core.model.TerrainObstacle
import com.autonomous.brsim.core.model.Vec2
import com.autonomous.brsim.core.model.WeaponType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AutonomousAiUnitTest {

    @Test
    fun pathfinderRoutesAroundSolidObstacle() {
        val pf = GridPathfinder(worldSize = 600f, gridSize = 20)
        val wall = TerrainObstacle(1, 250f, 150f, 350f, 450f, ObstacleKind.BUILDING)
        pf.rebuildObstacles(listOf(wall), agentRadius = 14f)

        val start = Vec2(120f, 300f)
        val goal = Vec2(480f, 300f)
        val path = pf.findPath(start, goal)

        assertTrue("Path should not be empty", path.isNotEmpty())
        assertEquals(goal.x, path.last().x, 1f)
        assertEquals(goal.y, path.last().y, 1f)
        for (wp in path) {
            assertTrue("Waypoint $wp must stay outside obstacle", !wall.containsPoint(wp.x, wp.y, pad = 2f))
        }
    }

    @Test
    fun adaptiveLearnerIncreasesZoneCautionAfterZoneDeath() {
        val store = InMemoryPolicyStore()
        val learner = AdaptiveLearner(store, Random(42))
        val initialCaution = learner.currentPolicy.zoneCaution

        val (score, _) = learner.evaluateMatchAndLearn(
            placement = 9,
            totalAgents = 12,
            kills = 0,
            damageDealt = 45f,
            damageTaken = 130f,
            zoneDamageTaken = 65f,
            survivalSeconds = 35f,
            accuracyPct = 20f,
            lootCollected = 1,
            zonesSurvived = 0,
            eliminatedByZone = true,
            previousAvgScore = 300f
        )

        assertTrue("Score must be positive", score > 0)
        assertEquals("Generation must increment", 2, learner.generation)
        assertTrue(
            "Zone caution should rise after dying outside the safe zone (before=$initialCaution, after=${learner.currentPolicy.zoneCaution})",
            learner.currentPolicy.zoneCaution > initialCaution
        )
    }

    @Test
    fun adaptiveLearnerPromotesChampionOnNewBestScore() {
        val store = InMemoryPolicyStore()
        val learner = AdaptiveLearner(store, Random(7))

        val (winScore, delta) = learner.evaluateMatchAndLearn(
            placement = 1,
            totalAgents = 12,
            kills = 5,
            damageDealt = 490f,
            damageTaken = 85f,
            zoneDamageTaken = 0f,
            survivalSeconds = 110f,
            accuracyPct = 62f,
            lootCollected = 6,
            zonesSurvived = 3,
            eliminatedByZone = false,
            previousAvgScore = 320f
        )

        assertTrue("Victory reward delta should be positive", delta > 0f)
        assertEquals("Champion score should match new best", winScore, learner.championScore)
    }

    @Test
    fun policyResetRestoresDefaultsAndGenerationOne() {
        val store = InMemoryPolicyStore()
        val learner = AdaptiveLearner(store, Random(99))
        learner.evaluateMatchAndLearn(
            placement = 1, totalAgents = 12, kills = 4, damageDealt = 400f,
            damageTaken = 60f, zoneDamageTaken = 0f, survivalSeconds = 95f,
            accuracyPct = 55f, lootCollected = 5, zonesSurvived = 2,
            eliminatedByZone = false, previousAvgScore = 250f
        )
        assertEquals(2, learner.generation)
        assertTrue(learner.championScore > 0)

        learner.reset()
        assertEquals(1, learner.generation)
        assertEquals(0, learner.championScore)
        assertEquals(AiPolicyWeights(), learner.currentPolicy)
    }

    @Test
    fun heroAiCompletesFullSimulationMatchAutonomously() {
        val world = SimulationWorld(worldSize = 1200f, totalAgents = 12, random = Random(123))
        val policy = AiPolicyWeights()
        world.resetMatch(policy)

        var result: MatchResult? = null
        var ticks = 0
        while (result == null && ticks < 6000) {
            result = world.step(0.033f, policy)
            ticks++
        }

        assertNotNull("Simulation must finish cleanly within max ticks", result)
        assertTrue("Hero AI should move & explore map", world.combatants.first().distanceTraveled > 100f)
        assertTrue("Exploration coverage should increase above 0%", world.heroPerception.explorationCoveragePct() > 5f)
        assertTrue("Hero AI state should be valid", world.heroTelemetry.state != AgentState.IDLE)
        assertTrue("Match event log should record activity", world.events.isNotEmpty())
        assertTrue("Utility scores map should be populated", world.heroTelemetry.utilityScores.isNotEmpty())
    }

    @Test
    fun multiMatchLearningLoopEvolvesPolicyAndTracksRank() {
        val store = InMemoryPolicyStore()
        val learner = AdaptiveLearner(store, Random(2026))
        val world = SimulationWorld(worldSize = 1200f, totalAgents = 12, random = Random(55))
        val history = ArrayList<MatchRecord>()

        repeat(5) { matchIdx ->
            world.resetMatch(learner.currentPolicy)
            var result: MatchResult? = null
            var ticks = 0
            while (result == null && ticks < 6000) {
                result = world.step(0.033f, learner.currentPolicy)
                ticks++
            }
            assertNotNull("Match #${matchIdx + 1} must terminate", result)
            val r = result!!
            val prevAvg = if (history.isNotEmpty()) history.map { it.score }.average().toFloat() else 0f
            val (score, delta) = learner.evaluateMatchAndLearn(
                placement = r.placement,
                totalAgents = r.totalAgents,
                kills = r.kills,
                damageDealt = r.damageDealt,
                damageTaken = r.damageTaken,
                zoneDamageTaken = r.zoneDamageTaken,
                survivalSeconds = r.survivalSeconds,
                accuracyPct = r.accuracyPct,
                lootCollected = r.lootCollected,
                zonesSurvived = r.zonesSurvived,
                eliminatedByZone = r.eliminatedByZone,
                previousAvgScore = prevAvg
            )
            history.add(
                MatchRecord(
                    id = matchIdx.toLong() + 1L,
                    timestampMs = System.currentTimeMillis(),
                    generation = learner.generation - 1,
                    placement = r.placement,
                    totalAgents = r.totalAgents,
                    won = r.won,
                    kills = r.kills,
                    damageDealt = r.damageDealt.toInt(),
                    damageTaken = r.damageTaken.toInt(),
                    zoneDamageTaken = r.zoneDamageTaken.toInt(),
                    survivalSeconds = r.survivalSeconds.toInt(),
                    accuracyPct = r.accuracyPct.toInt(),
                    lootCollected = r.lootCollected,
                    zonesSurvived = r.zonesSurvived,
                    score = score,
                    rewardDelta = delta,
                    eliminatedByZone = r.eliminatedByZone,
                    policySnapshot = learner.currentPolicy.toCompactJson()
                )
            )
            val p = learner.currentPolicy
            assertTrue("Aggression stays bounded", p.aggression in 0.15f..0.98f)
            assertTrue("Zone caution stays bounded", p.zoneCaution in 0.20f..0.99f)
            assertTrue("Heal threshold stays bounded", p.healThreshold in 0.20f..0.80f)
        }

        assertEquals(6, learner.generation)
        assertTrue("Champion score must be positive after 5 matches", learner.championScore > 0)
        val avg = history.map { it.score }.average().toFloat()
        val winRate = (history.count { it.won }.toFloat() / history.size) * 100f
        val (rank, pct) = AdaptiveLearner.computeRank(history, avg, winRate)
        assertTrue("Rank label should not be blank", rank.isNotBlank())
        assertTrue("Performance percent should stay within 5..100", pct in 5..100)
    }

    @Test
    fun weaponEffectivenessSelectsOptimalRangeWeapon() {
        assertTrue(
            "Sniper should outperform Shotgun at long range (360m)",
            WeaponType.SNIPER.effectivenessAt(360f) > WeaponType.SHOTGUN.effectivenessAt(360f)
        )
        assertTrue(
            "Shotgun should outperform Sniper at close range (75m)",
            WeaponType.SHOTGUN.effectivenessAt(75f) > WeaponType.SNIPER.effectivenessAt(75f)
        )
        assertTrue(
            "Assault rifle should outperform Pistol at mid range (210m)",
            WeaponType.RIFLE.effectivenessAt(210f) > WeaponType.PISTOL.effectivenessAt(210f)
        )
    }

    @Test
    fun perceptionDetectsVisibleEnemiesAndPrioritizesNeededLoot() {
        val perception = PerceptionSystem(worldSize = 1200f, gridDim = 12)
        val hero = Combatant(
            id = 0, name = "AI-ALPHA", isHeroAI = true, archetype = BotArchetype.HERO_AI,
            pos = Vec2(400f, 400f), hp = 40f, shield = 10f, medkits = 0,
            primaryWeapon = WeaponType.PISTOL
        )
        val enemy = Combatant(
            id = 1, name = "VIPER-01", isHeroAI = false, archetype = BotArchetype.RUSHER,
            pos = Vec2(580f, 400f), hp = 100f, primaryWeapon = WeaponType.RIFLE
        )
        val medkit = LootItem(1, Vec2(440f, 420f), ItemType.MEDKIT)
        val ammo = LootItem(2, Vec2(620f, 420f), ItemType.AMMO_PACK)
        val zone = SafeZone(Vec2(600f, 600f), 500f, Vec2(600f, 600f), 300f)

        val frame = perception.analyze(
            agent = hero,
            allCombatants = listOf(hero, enemy),
            lootItems = listOf(medkit, ammo),
            obstacles = emptyList(),
            safeZone = zone,
            matchTime = 10f,
            hasLineOfSight = { _, _ -> true }
        )

        assertEquals("Should spot visible enemy", 1, frame.enemies.size)
        assertTrue("Enemy should have clear line of sight", frame.enemies.first().hasLineOfSight)
        assertTrue("Should detect loot items", frame.loot.isNotEmpty())
        assertEquals(
            "Low-HP agent with 0 medkits should rank MEDKIT first",
            ItemType.MEDKIT,
            frame.loot.first().item.type
        )
    }

    @Test
    fun safeZoneShrinksOverTimeAndDetectsOutsideAgents() {
        val world = SimulationWorld(worldSize = 1200f, totalAgents = 12, random = Random(9))
        val policy = AiPolicyWeights()
        world.resetMatch(policy)

        val initialRadius = world.safeZone.currentRadius
        assertFalse("Match starts before first shrink", world.safeZone.isShrinking)

        // Trigger phase 1 shrink cleanly and advance simulation ticks
        world.safeZone.phaseTimer = 0.05f
        repeat(60) {
            if (!world.matchEnded) world.step(0.033f, policy)
        }
        assertTrue("Safe zone radius should shrink once timer expires", world.safeZone.currentRadius < initialRadius)
        assertFalse("Center must be inside safe zone", world.safeZone.isOutside(world.safeZone.center))
        assertTrue(
            "Point beyond current radius must be detected outside",
            world.safeZone.isOutside(Vec2(world.safeZone.center.x + world.safeZone.currentRadius + 50f, world.safeZone.center.y))
        )
    }

    @Test
    fun terrainLineOfSightBlockedByBuilding() {
        val building = TerrainObstacle(1, 100f, 100f, 200f, 200f, ObstacleKind.BUILDING)
        assertTrue(building.intersectsSegment(Vec2(50f, 150f), Vec2(250f, 150f)))
        assertTrue(!building.intersectsSegment(Vec2(50f, 50f), Vec2(250f, 50f)))
    }
}
