package com.audiobox.player.data.db

import com.audiobox.player.model.*
import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class OnlineLibraryMapperTest {
    @Test fun roundTripStoresOnlyStableMetadata() {
        val song = Song("42", "Title", "Artist", "Album", 1234, "https://example.org/cover.jpg",
            "https://rr.googlevideo.com/audio?token=secret", AlbumColorPalette(Color.White, Color.Gray, Color.Black),
            emptyList(), source = "YOUTUBE_MUSIC", itunesTrackId = "42", youtubeVideoId = "abcdefghijk")
        val favorite = song.toOnlineFavorite(10)
        val entry = favorite.toEntry(1, 0)
        assertEquals(favorite, entry.toFavorite())
        assertEquals("abcdefghijk", entry.toSong().youtubeVideoId)
        assertFalse(entry.toString().contains("googlevideo"))
        assertFalse(entry.toString().contains("secret"))
    }
}
