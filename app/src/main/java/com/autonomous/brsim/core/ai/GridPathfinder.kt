package com.autonomous.brsim.core.ai

import com.autonomous.brsim.core.model.TerrainObstacle
import com.autonomous.brsim.core.model.Vec2
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Lightweight grid-based A* pathfinder over the simulation arena.
 * Allows autonomous AI agents to navigate cleanly around buildings and cover.
 */
class GridPathfinder(
    private val worldSize: Float,
    private val gridSize: Int = 24
) {
    private val cellSize: Float = worldSize / gridSize
    private val blocked = BooleanArray(gridSize * gridSize)

    fun rebuildObstacles(obstacles: List<TerrainObstacle>, agentRadius: Float = 16f) {
        for (cy in 0 until gridSize) {
            for (cx in 0 until gridSize) {
                val center = cellCenter(cx, cy)
                var isBlocked = false
                for (i in obstacles.indices) {
                    if (obstacles[i].intersectsCircle(center, agentRadius * 0.9f)) {
                        isBlocked = true
                        break
                    }
                }
                blocked[cy * gridSize + cx] = isBlocked
            }
        }
    }

    fun findPath(start: Vec2, goal: Vec2, maxNodes: Int = 180): List<Vec2> {
        val sx = worldToCell(start.x)
        val sy = worldToCell(start.y)
        var gx = worldToCell(goal.x)
        var gy = worldToCell(goal.y)

        if (sx == gx && sy == gy) return listOf(goal)

        // If goal sits inside an obstacle, pick nearest free neighbor.
        if (isBlocked(gx, gy)) {
            val alt = findNearestFreeCell(gx, gy) ?: return listOf(goal)
            gx = alt.first
            gy = alt.second
        }

        val total = gridSize * gridSize
        val gScore = FloatArray(total) { Float.POSITIVE_INFINITY }
        val cameFrom = IntArray(total) { -1 }
        val closed = BooleanArray(total)

        val startIdx = sy * gridSize + sx
        val goalIdx = gy * gridSize + gx
        gScore[startIdx] = 0f

        val open = PriorityQueue<Node>(compareBy { it.f })
        open.add(Node(startIdx, heuristic(sx, sy, gx, gy)))

        var bestIdx = startIdx
        var bestDist = heuristic(sx, sy, gx, gy)
        var expanded = 0

        val dx = intArrayOf(1, -1, 0, 0, 1, -1, 1, -1)
        val dy = intArrayOf(0, 0, 1, -1, 1, 1, -1, -1)
        val stepCost = floatArrayOf(1f, 1f, 1f, 1f, 1.414f, 1.414f, 1.414f, 1.414f)

        while (open.isNotEmpty() && expanded < maxNodes) {
            val current = open.poll() ?: break
            val cIdx = current.idx
            if (closed[cIdx]) continue
            closed[cIdx] = true
            expanded++

            if (cIdx == goalIdx) {
                bestIdx = goalIdx
                break
            }

            val cx = cIdx % gridSize
            val cy = cIdx / gridSize
            val dToGoal = heuristic(cx, cy, gx, gy)
            if (dToGoal < bestDist) {
                bestDist = dToGoal
                bestIdx = cIdx
            }

            for (dir in 0 until 8) {
                val nx = cx + dx[dir]
                val ny = cy + dy[dir]
                if (nx < 0 || ny < 0 || nx >= gridSize || ny >= gridSize) continue
                if (isBlocked(nx, ny)) continue
                // Prevent diagonal corner cutting through solid walls.
                if (dir >= 4 && (isBlocked(cx + dx[dir], cy) || isBlocked(cx, cy + dy[dir]))) continue

                val nIdx = ny * gridSize + nx
                if (closed[nIdx]) continue

                val tentativeG = gScore[cIdx] + stepCost[dir]
                if (tentativeG < gScore[nIdx]) {
                    cameFrom[nIdx] = cIdx
                    gScore[nIdx] = tentativeG
                    val f = tentativeG + heuristic(nx, ny, gx, gy)
                    open.add(Node(nIdx, f))
                }
            }
        }

        val path = ArrayList<Vec2>(16)
        var cur = bestIdx
        while (cur != -1 && cur != startIdx) {
            val cx = cur % gridSize
            val cy = cur / gridSize
            path.add(cellCenter(cx, cy))
            cur = cameFrom[cur]
        }
        path.reverse()
        if (bestIdx == goalIdx && path.isNotEmpty()) {
            path[path.lastIndex] = goal
        } else if (path.isEmpty()) {
            path.add(goal)
        }
        return simplify(path)
    }

    private fun simplify(raw: List<Vec2>): List<Vec2> {
        if (raw.size <= 2) return raw
        val result = ArrayList<Vec2>(raw.size)
        result.add(raw.first())
        for (i in 1 until raw.lastIndex) {
            val prev = result.last()
            val cur = raw[i]
            val next = raw[i + 1]
            val a = (cur - prev).normalized()
            val b = (next - cur).normalized()
            if (a.dot(b) < 0.96f) {
                result.add(cur)
            }
        }
        result.add(raw.last())
        return result
    }

    private fun findNearestFreeCell(gx: Int, gy: Int): Pair<Int, Int>? {
        for (r in 1..4) {
            for (dy in -r..r) {
                for (dx in -r..r) {
                    val nx = gx + dx
                    val ny = gy + dy
                    if (nx in 0 until gridSize && ny in 0 until gridSize && !isBlocked(nx, ny)) {
                        return Pair(nx, ny)
                    }
                }
            }
        }
        return null
    }

    private fun isBlocked(cx: Int, cy: Int): Boolean = blocked[cy * gridSize + cx]

    private fun worldToCell(v: Float): Int = (v / cellSize).toInt().coerceIn(0, gridSize - 1)

    private fun cellCenter(cx: Int, cy: Int): Vec2 = Vec2((cx + 0.5f) * cellSize, (cy + 0.5f) * cellSize)

    private fun heuristic(x1: Int, y1: Int, x2: Int, y2: Int): Float =
        hypot((x2 - x1).toFloat(), (y2 - y1).toFloat()) + abs(x2 - x1) * 0.001f

    private data class Node(val idx: Int, val f: Float)
}
