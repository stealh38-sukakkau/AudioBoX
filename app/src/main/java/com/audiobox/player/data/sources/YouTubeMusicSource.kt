package com.audiobox.player.data.sources

import android.content.Context
import com.audiobox.player.data.youtube.ResolvedYouTubeMusicStream
import com.audiobox.player.data.youtube.YouTubeMusicSearchRepository
import com.audiobox.player.data.youtube.YouTubeMusicStreamResolver
import com.audiobox.player.model.YouTubeMusicTrackSearchResult

class YouTubeMusicSource(
    private val context: Context,
    private val repository: YouTubeMusicSearchRepository = YouTubeMusicSearchRepository()
) : MusicSource {
    override suspend fun search(query: String, limit: Int): List<YouTubeMusicTrackSearchResult> =
        repository.searchAudio(query).getOrThrow().take(limit.coerceAtLeast(0))

    override suspend fun stream(trackId: String): ResolvedYouTubeMusicStream =
        YouTubeMusicStreamResolver.resolve(context.applicationContext, trackId)
}
