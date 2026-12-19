package com.audiobox.player.data.sources

import androidx.compose.ui.graphics.Color
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.model.TrackIdentity
import com.audiobox.player.model.YouTubeMusicTrackSearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMatcherTest {
    @Test fun cleanQueryDoesNotAppendOfficialAudio() {
        assertEquals("Ava Max Sweet but Psycho", TrackMatcher.buildQuery("Ava Max", "Sweet but Psycho"))
    }

    @Test fun normalizesAccentsPunctuationAndTopicSuffix() {
        assertEquals("beyonce halo", TrackMatcher.normalizeTitle("Beyoncé — Halo!"))
        assertTrue(TrackMatcher.sharesArtist("Cigarettes After Sex", "Cigarettes After Sex - Topic"))
    }

    @Test fun rejectsWrongArtistEvenWhenDurationIsCloser() {
        val exactWrongArtist = track("Song", "Other Artist", 100_000)
        val slightlyLongRightArtist = track("Song", "Target Artist - Topic", 102_000)
        assertSame(slightlyLongRightArtist, TrackMatcher.bestMatch(song(), listOf(exactWrongArtist, slightlyLongRightArtist)))
    }

    @Test fun rejectsVersionMismatchUnlessTargetHasSameVersion() {
        for (version in listOf("cover", "slowed", "live")) {
            assertNull(TrackMatcher.bestMatch(song(), listOf(track("Song $version", "Target Artist", 100_000))))
        }
        assertEquals("Song (Live)", TrackMatcher.bestMatch(song("Song (Live)"), listOf(track("Song (Live)", "Target Artist", 100_000)))?.title)
    }

    @Test fun acceptsExactlyThreeSecondDurationBoundary() {
        assertEquals(103_000L, TrackMatcher.bestMatch(song(), listOf(track("Song", "Target Artist", 103_000)))?.durationMs)
        assertNull(TrackMatcher.bestMatch(song(), listOf(track("Song", "Target Artist", 103_001))))
    }

    private fun song(title: String = "Song") = Song("it-1", title, "Target Artist", "", 100_000, "", "", AlbumColorPalette(Color.White, Color.Gray, Color.Black), emptyList(), source = SourceIdentity.YOUTUBE_MUSIC.legacyValue, itunesTrackId = "it-1")
    private fun track(title: String, artist: String, duration: Long) = YouTubeMusicTrackSearchResult(TrackIdentity(SourceIdentity.YOUTUBE_MUSIC, title + artist + duration), title, artist, null, duration, null)
}
