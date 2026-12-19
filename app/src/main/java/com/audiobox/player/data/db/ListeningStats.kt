package com.audiobox.player.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "listening_stats")
data class ListeningStats(
    @PrimaryKey val stableKey: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String,
    val source: String,
    val providerTrackId: String,
    val youtubeVideoId: String? = null,
    val itunesTrackId: String? = null,
    val playCount: Int = 0,
    val completeCount: Int = 0,
    val skipCount: Int = 0,
    val totalListenMs: Long = 0,
    val lastPlayedAtMs: Long = 0
)
