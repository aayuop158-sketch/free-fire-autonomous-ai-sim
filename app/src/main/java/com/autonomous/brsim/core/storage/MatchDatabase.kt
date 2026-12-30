package com.autonomous.brsim.core.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.autonomous.brsim.core.model.MatchRecord

interface MatchHistoryStore {
    fun insertMatch(record: MatchRecord): Long
    fun loadRecent(limit: Int = 50): List<MatchRecord>
    fun clearAll()
}

class MatchDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION),
    MatchHistoryStore {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_MATCHES (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                generation INTEGER NOT NULL,
                placement INTEGER NOT NULL,
                total_agents INTEGER NOT NULL,
                won INTEGER NOT NULL,
                kills INTEGER NOT NULL,
                damage_dealt INTEGER NOT NULL,
                damage_taken INTEGER NOT NULL,
                zone_damage_taken INTEGER NOT NULL,
                survival_seconds INTEGER NOT NULL,
                accuracy_pct INTEGER NOT NULL,
                loot_collected INTEGER NOT NULL,
                zones_survived INTEGER NOT NULL,
                score INTEGER NOT NULL,
                reward_delta REAL NOT NULL,
                eliminated_by_zone INTEGER NOT NULL,
                policy_snapshot TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_MATCHES")
        onCreate(db)
    }

    @Synchronized
    override fun insertMatch(record: MatchRecord): Long {
        val cv = ContentValues().apply {
            put("timestamp_ms", record.timestampMs)
            put("generation", record.generation)
            put("placement", record.placement)
            put("total_agents", record.totalAgents)
            put("won", if (record.won) 1 else 0)
            put("kills", record.kills)
            put("damage_dealt", record.damageDealt)
            put("damage_taken", record.damageTaken)
            put("zone_damage_taken", record.zoneDamageTaken)
            put("survival_seconds", record.survivalSeconds)
            put("accuracy_pct", record.accuracyPct)
            put("loot_collected", record.lootCollected)
            put("zones_survived", record.zonesSurvived)
            put("score", record.score)
            put("reward_delta", record.rewardDelta)
            put("eliminated_by_zone", if (record.eliminatedByZone) 1 else 0)
            put("policy_snapshot", record.policySnapshot)
        }
        return writableDatabase.insert(TABLE_MATCHES, null, cv)
    }

    @Synchronized
    override fun loadRecent(limit: Int): List<MatchRecord> {
        val out = ArrayList<MatchRecord>()
        val cursor = readableDatabase.rawQuery(
            "SELECT * FROM $TABLE_MATCHES ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())
        )
        cursor.use { c ->
            while (c.moveToNext()) {
                out.add(
                    MatchRecord(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        timestampMs = c.getLong(c.getColumnIndexOrThrow("timestamp_ms")),
                        generation = c.getInt(c.getColumnIndexOrThrow("generation")),
                        placement = c.getInt(c.getColumnIndexOrThrow("placement")),
                        totalAgents = c.getInt(c.getColumnIndexOrThrow("total_agents")),
                        won = c.getInt(c.getColumnIndexOrThrow("won")) == 1,
                        kills = c.getInt(c.getColumnIndexOrThrow("kills")),
                        damageDealt = c.getInt(c.getColumnIndexOrThrow("damage_dealt")),
                        damageTaken = c.getInt(c.getColumnIndexOrThrow("damage_taken")),
                        zoneDamageTaken = c.getInt(c.getColumnIndexOrThrow("zone_damage_taken")),
                        survivalSeconds = c.getInt(c.getColumnIndexOrThrow("survival_seconds")),
                        accuracyPct = c.getInt(c.getColumnIndexOrThrow("accuracy_pct")),
                        lootCollected = c.getInt(c.getColumnIndexOrThrow("loot_collected")),
                        zonesSurvived = c.getInt(c.getColumnIndexOrThrow("zones_survived")),
                        score = c.getInt(c.getColumnIndexOrThrow("score")),
                        rewardDelta = c.getFloat(c.getColumnIndexOrThrow("reward_delta")),
                        eliminatedByZone = c.getInt(c.getColumnIndexOrThrow("eliminated_by_zone")) == 1,
                        policySnapshot = c.getString(c.getColumnIndexOrThrow("policy_snapshot"))
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    override fun clearAll() {
        writableDatabase.delete(TABLE_MATCHES, null, null)
    }

    companion object {
        private const val DB_NAME = "br_autonomous_ai.db"
        private const val DB_VERSION = 1
        private const val TABLE_MATCHES = "match_logs"
    }
}
