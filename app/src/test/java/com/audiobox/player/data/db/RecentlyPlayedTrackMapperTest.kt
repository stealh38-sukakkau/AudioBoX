package com.audiobox.player.data.db

import androidx.compose.ui.graphics.Color
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentlyPlayedTrackMapperTest {
    @Test fun localAndJellyfinSameProviderIdHaveDifferentPrimaryKeys() {
        val local = song(id = "42", source = SourceIdentity.LOCAL)
        val jellyfin = song(id = "jellyfin_42", source = SourceIdentity.JELLYFIN, jellyfinItemId = "42")

        val localRow = local.toRecentlyPlayedTrack(1L)
        val jellyfinRow = jellyfin.toRecentlyPlayedTrack(2L)

        assertEquals("LOCAL:2:42", localRow.stableKey)
        assertEquals("JELLYFIN:2:42", jellyfinRow.stableKey)
        assertNotEquals(localRow.stableKey, jellyfinRow.stableKey)
        assertEquals(2, listOf(localRow, jellyfinRow).associateBy { it.stableKey }.size)
    }

    @Test fun mapperNeverStoresGoogleVideoOrTokenBearingAudioUrls() {
        val streamSong = song(
            id = "itunes-7", source = SourceIdentity.YOUTUBE_MUSIC,
            audioUrl = "https://r1.googlevideo.com/videoplayback?token=private&expire=123",
            itunesTrackId = "itunes-7", youtubeVideoId = "video-7"
        )
        val localSong = song(
            id = "local-8", source = SourceIdentity.LOCAL,
            audioUrl = "content://media/audio/8?access_token=private"
        )

        val onlineRow = streamSong.toRecentlyPlayedTrack(10L)
        val localRow = localSong.toRecentlyPlayedTrack(11L)
        val persistedFields = listOfNotNull(onlineRow.localAudioUri, onlineRow.youtubeVideoId, onlineRow.itunesTrackId, localRow.localAudioUri).joinToString(" ")

        assertNull(onlineRow.localAudioUri)
        assertNull(localRow.localAudioUri)
        assertFalse(persistedFields.contains("googlevideo.com"))
        assertFalse(persistedFields.contains("private"))
        assertFalse(onlineRow.toString().contains("googlevideo.com"))
        assertFalse(onlineRow.toString().contains("private"))
        assertFalse(localRow.toString().contains("private"))
    }

    @Test fun artworkUrlDoesNotPersistJellyfinAuthQueryParameters() {
        val row = song(
            id = "jellyfin-1", source = SourceIdentity.JELLYFIN, jellyfinItemId = "42",
            artworkUrl = "https://jf.example/Items/42/Images/Primary?api_key=private&width=400"
        ).toRecentlyPlayedTrack(1L)

        assertFalse(row.artworkUrl.contains("private"))
        assertFalse(row.artworkUrl.contains("api_key"))
        assertTrue(row.artworkUrl.contains("width=400"))
    }

    @Test fun roundTripPreservesOnlineIdentityAndMetadataWithoutStreamUrl() {
        val original = song(
            id = "itunes-99", source = SourceIdentity.YOUTUBE_MUSIC,
            album = "After Hours", durationMs = 201_000L,
            artworkUrl = "https://img.example/cover.jpg", audioUrl = "https://media.googlevideo.com/temporary?sig=secret",
            itunesTrackId = "itunes-99", youtubeVideoId = "video-99"
        )

        val stored = original.toRecentlyPlayedTrack(123L)
        val restored = stored.toSong()

        assertEquals("YOUTUBE_MUSIC", stored.source)
        assertEquals("itunes-99", stored.providerTrackId)
        assertEquals("After Hours", restored.album)
        assertEquals(201_000L, restored.durationMs)
        assertEquals("video-99", restored.youtubeVideoId)
        assertEquals("itunes-99", restored.itunesTrackId)
        assertEquals("audiobox-youtube://track/video-99", restored.audioUrl.substringBefore('?'))
        assertTrue(restored.audioUrl.contains("audiobox-youtube://track/video-99"))
        assertFalse(restored.audioUrl.contains("googlevideo.com"))
    }

    @Test fun recentlyPlayedRebuildsStableJellyfinUriAndLocalContentUri() {
        val jellyfin = song(id = "jellyfin_42", source = SourceIdentity.JELLYFIN, jellyfinItemId = "42")
            .toRecentlyPlayedTrack(1L).toSong()
        val local = song(id = "42", source = SourceIdentity.LOCAL, audioUrl = "content://media/audio/42")
            .toRecentlyPlayedTrack(1L).toSong()

        assertEquals("audiobox-jellyfin://audio/42", jellyfin.audioUrl)
        assertEquals("content://media/audio/42", local.audioUrl)
    }

    private fun song(
        id: String,
        source: SourceIdentity,
        jellyfinItemId: String? = null,
        album: String = "Album",
        durationMs: Long = 120_000L,
        artworkUrl: String = "",
        audioUrl: String = "content://media/audio/42",
        itunesTrackId: String? = null,
        youtubeVideoId: String? = null
    ) = Song(
        id = id, title = "Track", artist = "Artist", album = album, durationMs = durationMs,
        artworkUrl = artworkUrl, audioUrl = audioUrl,
        colorPalette = AlbumColorPalette(Color.White, Color.LightGray, Color.Black),
        lyrics = emptyList(), source = source.legacyValue, jellyfinItemId = jellyfinItemId,
        itunesTrackId = itunesTrackId, youtubeVideoId = youtubeVideoId
    )
}
