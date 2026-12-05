package com.streakguard.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CheckLogDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: CheckLog)

    @Query("DELETE FROM check_log")
    suspend fun deleteAll()

    @Query("SELECT * FROM check_log ORDER BY checkedAtEpoch DESC LIMIT :limit")
    fun getRecent(limit: Int): Flow<List<CheckLog>>

    @Query(
        "SELECT * FROM check_log WHERE platformId = :platformId AND date = :date " +
            "ORDER BY checkedAtEpoch DESC LIMIT 1"
    )
    suspend fun getForDate(platformId: String, date: String): CheckLog?

    @Query("""
        WITH RECURSIVE streak(day) AS (
            SELECT date FROM check_log
            WHERE platformId = :platformId AND date = :firstDay AND known = 1 AND completed = 1
            UNION ALL
            SELECT log.date FROM check_log AS log
            JOIN streak ON log.date = date(streak.day, '-1 day')
            WHERE log.platformId = :platformId AND log.known = 1 AND log.completed = 1
        )
        SELECT COUNT(*) FROM streak
    """)
    suspend fun completedStreak(platformId: String, firstDay: String): Int

    /** Latest row for a platform across all days (streak fallback). */
    @Query(
        "SELECT * FROM check_log WHERE platformId = :platformId " +
            "ORDER BY checkedAtEpoch DESC LIMIT 1"
    )
    suspend fun getLatest(platformId: String): CheckLog?
}
