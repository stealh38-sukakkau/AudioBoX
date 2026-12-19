package com.audiobox.player.player

import androidx.compose.ui.graphics.Color
import com.audiobox.player.data.db.ListeningStats
import com.audiobox.player.data.db.RecentlyPlayedTrack
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RecommendationEngineTest {
    @Test fun recentCompletedReplaysRankAboveSkippedAndStaleTracks() {
        val now = 20_000_000_000L
        val recent = stats("recent", "One", "Artist One", now, plays = 8, completes = 7, skips = 0, listened = 1_000_000)
        val skipped = stats("skip", "Two", "Artist Two", now, plays = 7, completes = 0, skips = 6, listened = 20_000)
        val stale = stats("stale", "Three", "Artist Three", now - 30L * 24 * 60 * 60 * 1000, plays = 2, completes = 1, skips = 0, listened = 40_000)

        val ranked = RecommendationScorer.rank(listOf(stale, skipped, recent), now)

        assertEquals(listOf("recent", "stale"), ranked.map { it.stableKey })
    }

    @Test fun seedSelectionPrefersDifferentArtistsAndExcludesPredominantlySkippedTracks() {
        val now = 20_000_000_000L
        val selected = RecommendationScorer.pickDiverseSeeds(listOf(
            stats("a1", "One", "Same Artist", now, 9, 8, 0, 900_000),
            stats("a2", "Two", "same artist", now, 8, 7, 0, 800_000),
            stats("b1", "Three", "Other Artist", now, 5, 4, 0, 500_000),
            stats("skip", "Skipped", "Bad Artist", now, 8, 1, 7, 50_000)
        ), now)

        assertEquals(listOf("a1", "b1"), selected.map { it.stableKey })
    }

    @Test fun recommendationDedupRemovesSeedAndRecentTracks() {
        val now = 20_000_000_000L
        val seed = stats("seed", "Seed Song", "Seed Artist", now, 2, 1, 0, 40_000, youtubeId = "seed01")
        val recent = RecentlyPlayedTrack("recent-key", "YOUTUBE_MUSIC", "recent01", "Old Song", "Old Artist", "", 100_000, "", now, youtubeVideoId = "recent01")
        val songs = listOf(
            song("seed01", "Different Seed Name", "Other"),
            song("new01", "Old Song", "Old Artist"),
            song("new02", "Fresh Song", "Fresh Artist")
        )

        val result = RecommendationScorer.deduplicate(songs, listOf(seed), listOf(recent))

        assertEquals(listOf("new02"), result.map { it.youtubeVideoId })
    }

    @Test fun radioAutostartsForSingleSelectionAndDoesNotReplaceMultiTrackQueue() {
        assertEquals(true, RadioAutoplayPolicy.shouldStartForSingleTrack(singleTrackAction = true, activeQueueSize = 1))
        assertFalse(RadioAutoplayPolicy.shouldStartForSingleTrack(singleTrackAction = false, activeQueueSize = 8))
        assertFalse(RadioAutoplayPolicy.shouldStartForSingleTrack(singleTrackAction = true, activeQueueSize = 8))
    }

    private fun stats(key: String, title: String, artist: String, at: Long, plays: Int, completes: Int, skips: Int, listened: Long, youtubeId: String? = null) =
        ListeningStats(key, title, artist, 180_000, "", "YOUTUBE_MUSIC", youtubeId ?: key, youtubeId, playCount = plays, completeCount = completes, skipCount = skips, totalListenMs = listened, lastPlayedAtMs = at)

    private fun song(id: String, title: String, artist: String) = Song(
        id, title, artist, "", 180_000, "", "audiobox-youtube://track/$id",
        AlbumColorPalette(Color.White, Color.LightGray, Color.Black), emptyList(), source = "YOUTUBE_MUSIC", youtubeVideoId = id
    )
}
