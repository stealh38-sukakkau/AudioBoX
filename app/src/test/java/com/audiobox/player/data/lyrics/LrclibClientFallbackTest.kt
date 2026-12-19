package com.audiobox.player.data.lyrics

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrclibClientFallbackTest {
    @Test fun exactGetThenNoAlbumGetThenCleanSearchFindsPrimaryArtistMatch() = runBlocking {
        val transport = StubTransport(
            LrclibHttpResponse(404, ""),
            LrclibHttpResponse(404, ""),
            LrclibHttpResponse(200, """[{"trackName":"Song","artistName":"Lead Artist","duration":180,"syncedLyrics":"[00:01.00]Matched line"}]""")
        )
        val client = LrclibClient(transport)

        val exact = client.fetchInitialLyrics("Song [feat. Guest] (Remastered 2022)", "Lead Artist feat. Guest", "Album", 181_000L)
        val fallback = client.fetchAfterExactLookup("Song [feat. Guest] (Remastered 2022)", "Lead Artist feat. Guest", 181_000L)

        assertTrue(exact.notFound)
        assertEquals("Matched line", fallback?.syncedLines?.single()?.text)
        assertTrue(transport.urls[0].contains("artist_name=Lead+Artist&track_name=Song&album_name=Album&duration=181"))
        assertTrue(transport.urls[1].contains("artist_name=Lead+Artist&track_name=Song&duration=181"))
        assertTrue(transport.urls[2].contains("/api/search?track_name=Song&artist_name=Lead+Artist"))
    }

    @Test fun searchPrefersSyncedLyricsAndClosestKnownDurationWithinFiveSeconds() = runBlocking {
        val body = """[
            {"trackName":"Song","artistName":"Artist","duration":181,"plainLyrics":"plain exact"},
            {"trackName":"Song","artistName":"Artist","duration":184,"syncedLyrics":"[00:01.00]Far synced"},
            {"trackName":"Song","artistName":"Artist","duration":180,"syncedLyrics":"[00:01.00]Closest synced"},
            {"trackName":"Song","artistName":"Artist","duration":190,"syncedLyrics":"[00:01.00]Too far"}
        ]"""
        val client = LrclibClient(StubTransport(LrclibHttpResponse(404, ""), LrclibHttpResponse(200, body)))

        val result = client.fetchAfterExactLookup("Song (Single Version)", "Artist", 181_000L)

        assertEquals("Closest synced", result?.syncedLines?.single()?.text)
    }

    private class StubTransport(vararg responses: LrclibHttpResponse) : LrclibTransport {
        val urls = mutableListOf<String>()
        private val pending = ArrayDeque(responses.toList())
        override fun get(url: String): LrclibHttpResponse {
            urls += url
            return pending.removeFirst()
        }
    }
}
