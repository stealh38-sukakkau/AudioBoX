package com.audiobox.player.data.sources

import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.model.YouTubeMusicTrackSearchResult

/** Resolves provider IDs without conflating catalog IDs with playable video IDs. */
object SourceResolver {
    private val streamChoices = StreamChoiceCache<YouTubeMusicTrackSearchResult>()

    fun directVideoId(song: Song): String? = if (song.sourceIdentity == SourceIdentity.YOUTUBE_MUSIC) {
        song.youtubeVideoId ?: song.audioUrl.takeIf { it.startsWith("audiobox-youtube://track/") }
            ?.substringAfterLast('/')?.substringBefore('?')?.takeIf(String::isNotBlank)
    } else null

    fun matchExternal(song: Song, candidates: List<YouTubeMusicTrackSearchResult>): YouTubeMusicTrackSearchResult? {
        if (directVideoId(song) != null) return null
        val match = TrackMatcher.bestMatch(song, candidates) ?: return null
        streamChoices.put(match.identity.providerTrackId, match)
        return streamChoices.get(match.identity.providerTrackId) ?: match
    }

    fun resolveVideoId(song: Song, candidates: List<YouTubeMusicTrackSearchResult>): String? =
        directVideoId(song) ?: matchExternal(song, candidates)?.identity?.providerTrackId
}
