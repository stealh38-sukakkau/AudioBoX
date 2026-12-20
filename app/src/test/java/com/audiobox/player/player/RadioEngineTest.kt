package com.audiobox.player.player

import androidx.compose.ui.graphics.Color
import com.audiobox.player.data.db.RecentlyPlayedTrack
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.model.TrackIdentity
import com.audiobox.player.model.YouTubeMusicTrackSearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RadioEngineTest {
    @Test fun staleResponseIsRejectedAfterSeedOrGenerationChanges() {
        assertFalse(RadioQueuePolicy.isCurrent(1, 2, "seed", "seed"))
        assertFalse(RadioQueuePolicy.isCurrent(2, 2, "seed", "other"))
        assertFalse(RadioQueuePolicy.isCurrent(2, 2, "seed", null))
    }

    @Test fun liveQueueAndRecentSeedsAreDeduplicatedAndCapacityIsShared() {
        val current = song("current", "Current", "Artist")
        val priority = song("priority", "Priority", "Artist")
        val base = song("base", "Base", "Artist")
        val recent = song("recent", "Beyoncé Halo", "Band - Topic")
        val candidates = listOf(
            current, priority, base, song("other", "Beyonce Halo", "Band"),
            song("new1", "New One", "A"), song("new2", "New Two", "B")
        )
        assertEquals(
            listOf("new1"),
            RadioQueuePolicy.additions(listOf(current, priority, base), candidates, 9, listOf(recent)).map { it.id }
        )
        assertEquals(emptyList<Song>(), RadioQueuePolicy.additions(listOf(current), candidates, 10))
    }

    @Test fun suggestionsDeduplicateAgainstQueueAndRecentByVideoIdAndNormalizedMetadata() {
        val seed = song("seed1", "Seed", "Seed Artist")
        val queueDuplicate = song("queue1", "Already Queued", "Queue Artist")
        val recent = RecentlyPlayedTrack(
            stableKey = "YOUTUBE_MUSIC:7:recent1", source = "YOUTUBE_MUSIC", providerTrackId = "recent1",
            title = "Beyoncé — Halo", artist = "Band - Topic", album = "Album", durationMs = 100_000,
            artworkUrl = "", playedAtMs = 1L, youtubeVideoId = "recent1"
        )
        val candidates = listOf(
            track("queue1", "Different title", "Different artist"),
            track("radio01", "Beyonce Halo", "Band"),
            track("radio02", "Unique Track", "Unique Artist")
        )

        val songs = RadioEngine.selectSuggestions(seed, "seed1", candidates, listOf(seed, queueDuplicate), listOf(recent))

        assertEquals(listOf("radio02"), songs.map { it.youtubeVideoId })
        assertFalse(songs.any { it.title == "Halo" })
    }

    @Test fun queuedRadioSuggestionsAreCappedAtTen() {
        val seed = song("seed01", "Seed", "Seed Artist")
        val candidates = (1..18).map { index -> track("radio${index.toString().padStart(2, '0')}", "Track $index", "Artist $index") }

        val songs = RadioEngine.selectSuggestions(seed, "seed01", candidates, listOf(seed), emptyList())

        assertEquals(10, songs.size)
        assertEquals(10, RadioEngine.MAX_QUEUED_AUTOPLAY)
    }

    private fun track(id: String, title: String, artist: String) = YouTubeMusicTrackSearchResult(
        identity = TrackIdentity(SourceIdentity.YOUTUBE_MUSIC, id), title = title, artist = artist,
        album = null, durationMs = 180_000L, artworkUrl = null
    )

    private fun song(id: String, title: String, artist: String) = Song(
        id = id, title = title, artist = artist, album = "Album", durationMs = 180_000L,
        artworkUrl = "", audioUrl = "audiobox-youtube://track/$id",
        colorPalette = AlbumColorPalette(Color.White, Color.LightGray, Color.Black),
        lyrics = emptyList(), source = SourceIdentity.YOUTUBE_MUSIC.legacyValue, youtubeVideoId = id
    )
}
