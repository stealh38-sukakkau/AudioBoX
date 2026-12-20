package com.audiobox.player.player

import com.audiobox.player.data.db.RecentlyPlayedTrack
import com.audiobox.player.data.sources.SourceResolver
import com.audiobox.player.data.sources.TrackMatcher
import com.audiobox.player.data.youtube.YouTubeMusicRadioClient
import com.audiobox.player.data.youtube.YouTubeMusicSearchRepository
import com.audiobox.player.data.youtube.toAudioBoxSong
import com.audiobox.player.model.Song
import com.audiobox.player.model.YouTubeMusicTrackSearchResult

class RadioEngine(
    private val radioClient: YouTubeMusicRadioClient = YouTubeMusicRadioClient(),
    private val searchRepository: YouTubeMusicSearchRepository = YouTubeMusicSearchRepository()
) {
    suspend fun suggestions(
        seed: Song,
        currentQueue: List<Song>,
        recentlyPlayed: List<RecentlyPlayedTrack>
    ): Result<List<Song>> {
        val seedVideoId = SourceResolver.directVideoId(seed) ?: run {
            val candidates = searchRepository.searchAudio(TrackMatcher.buildQuery(seed.artist, seed.title)).getOrElse { return Result.failure(it) }
            SourceResolver.resolveVideoId(seed, candidates) ?: return Result.failure(RadioSeedUnavailableException())
        }
        val related = radioClient.related(seedVideoId).getOrElse { return Result.failure(it) }
        return Result.success(selectSuggestions(seed, seedVideoId, related, currentQueue, recentlyPlayed))
    }

    companion object {
        const val MAX_QUEUED_AUTOPLAY = 10

        fun selectSuggestions(
            seed: Song,
            seedVideoId: String,
            candidates: List<YouTubeMusicTrackSearchResult>,
            currentQueue: List<Song>,
            recentlyPlayed: List<RecentlyPlayedTrack>,
            maxQueued: Int = MAX_QUEUED_AUTOPLAY
        ): List<Song> {
            val videoIds = mutableSetOf(seedVideoId)
            val fingerprints = mutableSetOf(fingerprint(seed.title, seed.artist))

            currentQueue.forEach { song ->
                SourceResolver.directVideoId(song)?.let(videoIds::add)
                song.youtubeVideoId?.let(videoIds::add)
                fingerprints += fingerprint(song.title, song.artist)
            }
            recentlyPlayed.forEach { recent ->
                recent.youtubeVideoId?.let(videoIds::add)
                fingerprints += fingerprint(recent.title, recent.artist)
            }

            val selected = mutableListOf<Song>()
            for (candidate in candidates) {
                if (selected.size >= maxQueued.coerceIn(0, MAX_QUEUED_AUTOPLAY)) break
                val videoId = candidate.identity.providerTrackId
                if (!videoIds.add(videoId)) continue
                val titleArtist = fingerprint(candidate.title, candidate.artist.orEmpty())
                if (titleArtist.first.isNotBlank() && titleArtist.second.isNotBlank() && !fingerprints.add(titleArtist)) continue
                val song = candidate.toAudioBoxSong().copy(youtubeVideoId = videoId)
                selected += song
            }
            return selected
        }

        private fun fingerprint(title: String, artist: String): Pair<String, String> =
            TrackMatcher.normalizeTitle(title) to TrackMatcher.normalizeArtist(artist)
    }
}

class RadioSeedUnavailableException : Exception("Could not find a matching YouTube Music seed for this track.")

object RadioAutoplayPolicy {
    fun shouldStartForSingleTrack(singleTrackAction: Boolean, activeQueueSize: Int): Boolean =
        singleTrackAction && activeQueueSize <= 1
}

object RadioQueuePolicy {
    /** Only returns new tail entries. Recheck against the live queue after the fetch. */
    fun additions(
        existing: List<Song>,
        suggestions: List<Song>,
        upcomingRadioCount: Int,
        recentSeeds: List<Song> = emptyList()
    ): List<Song> {
        val identities = mutableSetOf<String>()
        val videos = mutableSetOf<String>()
        val fingerprints = mutableSetOf<Pair<String, String>>()
        fun remember(song: Song): Boolean {
            val identity = song.trackIdentity.stableKey
            val video = song.youtubeVideoId ?: SourceResolver.directVideoId(song)
            val fingerprint = TrackMatcher.normalizeTitle(song.title) to TrackMatcher.normalizeArtist(song.artist)
            val duplicate = identity in identities || (video != null && video in videos) ||
                (fingerprint.first.isNotBlank() && fingerprint.second.isNotBlank() && fingerprint in fingerprints)
            identities.add(identity)
            if (video != null) videos.add(video)
            if (fingerprint.first.isNotBlank() && fingerprint.second.isNotBlank()) fingerprints.add(fingerprint)
            return !duplicate
        }
        (existing + recentSeeds).forEach { remember(it) }
        val capacity = QueueOperations.remainingRadioCapacity(upcomingRadioCount)
        return suggestions.asSequence().filter { remember(it) }.take(capacity).toList()
    }

    fun isCurrent(requestGeneration: Long, generation: Long, seedKey: String, currentKey: String?): Boolean =
        requestGeneration == generation && seedKey == currentKey
}
