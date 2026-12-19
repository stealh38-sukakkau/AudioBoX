package com.audiobox.player.data.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeMusicRadioClientTest {
    @Test fun parsesPlaylistPanelVideoRowsIntoRadioTracks() {
        val response = """{"contents":{"playlistPanelRenderer":{"contents":[{"playlistPanelVideoRenderer":{"videoId":"radio123","title":{"runs":[{"text":"Song A"}]},"longBylineText":{"runs":[{"text":"Artist A"},{"text":" • "},{"text":"Album A"}]},"lengthText":{"runs":[{"text":"3:05"}]},"thumbnail":{"thumbnails":[{"url":"https://img.example/low.jpg"},{"url":"https://img.example/high.jpg"}]}}}]}}}"""

        val track = YouTubeMusicRadioClient.parseResponse(response).single()

        assertEquals("radio123", track.identity.providerTrackId)
        assertEquals("Song A", track.title)
        assertEquals("Artist A", track.artist)
        assertEquals(185_000L, track.durationMs)
        assertEquals("https://img.example/high.jpg", track.artworkUrl)
    }

    @Test fun ignoresRowsWithoutPlayableVideoIdOrTitle() {
        val response = """{"playlistPanelVideoRenderer":{"videoId":"radio123","title":{"runs":[]}}}"""
        assertTrue(YouTubeMusicRadioClient.parseResponse(response).isEmpty())
        assertNull(YouTubeMusicRadioClient.parseResponse("not json").firstOrNull())
    }
}
