package com.audiobox.player.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RecentlyPlayedDao {

    @Query("SELECT * FROM recently_played_track ORDER BY playedAtMs DESC LIMIT 50")
    suspend fun getRecentlyPlayed(): List<RecentlyPlayedTrack>

    @Query("SELECT * FROM recently_played_track ORDER BY playedAtMs DESC LIMIT 50")
    fun observeRecentlyPlayed(): Flow<List<RecentlyPlayedTrack>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(track: RecentlyPlayedTrack): Long

    @Query("DELETE FROM recently_played_track")
    suspend fun clearAll(): Int

    @Query("DELETE FROM recently_played_track WHERE stableKey NOT IN (SELECT stableKey FROM recently_played_track ORDER BY playedAtMs DESC LIMIT 50)")
    suspend fun trimToMax50(): Int
}
