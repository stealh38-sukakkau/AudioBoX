package com.audiobox.player.data.youtube

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class YouTubePublicPlaylistTest {
    @Test fun parsesPublicLinksAndRejectsPersonalPlaylists() {
        val id = "PLabcdefgh123456"
        for (url in listOf("https://music.youtube.com/playlist?list=$id&si=abc",
            "https://www.youtube.com/playlist?feature=share&list=$id", "https://youtu.be/abcdefghijk?list=$id", id)) {
            assertEquals(id, YouTubePlaylistUrlParser.parse(url).getOrThrow())
        }
        for (idOnly in listOf("LM", "LL")) {
            val error = YouTubePlaylistUrlParser.parse(idOnly).exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("Public or Unlisted"))
        }
        assertTrue(YouTubePlaylistUrlParser.parse("https://example.org/playlist?list=$id").isFailure)
    }

    @Test fun parsesBrowseMetadataAndDirectVideo() {
        val json = JSONObject("""{"contents":{"musicDetailHeaderRenderer":{"title":{"runs":[{"text":"My list"}]}},"rows":[{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"abcdefghijk"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Song"}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Artist"}]}}}],"fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"3:12"}]}}}],"thumbnail":{"url":"https://example.org/cover.jpg"}}}]}}""")
        val playlist = YouTubePublicPlaylistClient.parse(json)
        assertEquals("My list", playlist.title)
        val song = playlist.songs.single()
        assertEquals("abcdefghijk", song.youtubeVideoId)
        assertEquals("audiobox-youtube://track/abcdefghijk", song.audioUrl)
        assertEquals("Song", song.title)
        assertEquals("Artist", song.artist)
        assertEquals(192000L, song.durationMs)
        assertEquals("https://example.org/cover.jpg", song.artworkUrl)
    }
}
