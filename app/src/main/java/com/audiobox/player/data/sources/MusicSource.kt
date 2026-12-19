package com.audiobox.player.data.sources

import com.audiobox.player.data.youtube.ResolvedYouTubeMusicStream
import com.audiobox.player.model.YouTubeMusicTrackSearchResult

/** Search and stream boundary for a playable music provider. */
interface MusicSource {
    suspend fun search(query: String, limit: Int = 20): List<YouTubeMusicTrackSearchResult>
    suspend fun stream(trackId: String): ResolvedYouTubeMusicStream
}
