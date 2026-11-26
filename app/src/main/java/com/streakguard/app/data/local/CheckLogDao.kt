package com.streakguard.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CheckLogDao {

    @Insert
    suspend fun insert(log: CheckLog)

    @Query("DELETE FROM check_log")
    suspend fun deleteAll()

    @Query("DELETE FROM check_log WHERE platformId = :platformId")
    suspend fun deleteForPlatform(platformId: String)

    @Query("SELECT * FROM check_log ORDER BY checkedAtEpoch DESC LIMIT :limit")
    fun getRecent(limit: Int): Flow<List<CheckLog>>

    @Query(
        "SELECT * FROM check_log WHERE platformId = :platformId AND date = :date " +
            "ORDER BY checkedAtEpoch DESC LIMIT 1"
    )
    suspend fun getForDate(platformId: String, date: String): CheckLog?

    @Query("SELECT DISTINCT date FROM check_log WHERE platformId = :platformId AND known = 1 AND completed = 1 ORDER BY date DESC")
    suspend fun completedDates(platformId: String): List<String>

    /** Latest row for a platform across all days (streak fallback). */
    @Query(
        "SELECT * FROM check_log WHERE platformId = :platformId " +
            "ORDER BY checkedAtEpoch DESC LIMIT 1"
    )
    suspend fun getLatest(platformId: String): CheckLog?
}
