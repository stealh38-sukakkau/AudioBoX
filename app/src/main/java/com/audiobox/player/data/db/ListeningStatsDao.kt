package com.audiobox.player.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface ListeningStatsDao {
    @Query("SELECT * FROM listening_stats ORDER BY lastPlayedAtMs DESC LIMIT :limit")
    suspend fun recentStats(limit: Int = 100): List<ListeningStats>

    @Query("SELECT * FROM listening_stats WHERE stableKey = :stableKey LIMIT 1")
    suspend fun getByStableKey(stableKey: String): ListeningStats?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(stats: ListeningStats)

    @Query("UPDATE listening_stats SET title=:title, artist=:artist, durationMs=:durationMs, artworkUrl=:artworkUrl, source=:source, providerTrackId=:providerTrackId, youtubeVideoId=:youtubeVideoId, itunesTrackId=:itunesTrackId, playCount=playCount+1, lastPlayedAtMs=:nowMs WHERE stableKey=:stableKey")
    suspend fun incrementPlay(stableKey: String, title: String, artist: String, durationMs: Long, artworkUrl: String, source: String, providerTrackId: String, youtubeVideoId: String?, itunesTrackId: String?, nowMs: Long)

    @Transaction
    suspend fun recordPlay(stats: ListeningStats) {
        insertIfMissing(stats)
        incrementPlay(stats.stableKey, stats.title, stats.artist, stats.durationMs, stats.artworkUrl, stats.source, stats.providerTrackId, stats.youtubeVideoId, stats.itunesTrackId, stats.lastPlayedAtMs)
    }

    @Query("UPDATE listening_stats SET totalListenMs=totalListenMs+:listenMs, completeCount=completeCount+:completeIncrement, skipCount=skipCount+:skipIncrement, lastPlayedAtMs=:nowMs WHERE stableKey=:stableKey")
    suspend fun recordOutcome(stableKey: String, listenMs: Long, completeIncrement: Int, skipIncrement: Int, nowMs: Long)
}
