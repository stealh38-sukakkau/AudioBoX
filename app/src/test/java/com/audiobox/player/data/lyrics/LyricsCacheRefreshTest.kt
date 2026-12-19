package com.audiobox.player.data.lyrics

import androidx.compose.ui.graphics.Color
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.LyricLine
import com.audiobox.player.model.LyricsData
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.model.TrackIdentity
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsCacheRefreshTest {
    @Test
    fun cacheEntryIsFreshUntilSixHourTtlExpires() {
        val checkedAt = 1_000L
        assertTrue(LyricsCachePolicy.isFresh(checkedAt, checkedAt + LyricsCachePolicy.DEFAULT_TTL_MS - 1L))
        assertFalse(LyricsCachePolicy.isFresh(checkedAt, checkedAt + LyricsCachePolicy.DEFAULT_TTL_MS))
        assertFalse(LyricsCachePolicy.isFresh(checkedAt, checkedAt - 1L))
    }

    @Test
    fun freshCacheHitSkipsNetworkLookup() = runBlocking {
        val song = song()
        val store = MemoryLyricsCacheStore()
        val cached = synced("Cached timed line")
        store.put(song.trackIdentity, song.title, song.artist, cached, 1_000L)
        var calls = 0
        val repo = repository(store, now = 1_000L + LyricsCachePolicy.DEFAULT_TTL_MS - 1L) {
            calls++
            plain("Unexpected refresh")
        }

        val result = repo.getLyrics(song)

        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().isSynced)
        assertEquals(0, calls)
    }

    @Test
    fun expiredPlainCacheRefreshesToSyncedLyricsAndThenHitsCache() = runBlocking {
        val song = song()
        val store = MemoryLyricsCacheStore()
        store.put(song.trackIdentity, song.title, song.artist, plain("Cached plain"), 1_000L)
        var now = 1_000L + LyricsCachePolicy.DEFAULT_TTL_MS
        var calls = 0
        val repo = LyricsRepository(store, LyricsSearchSource { _, _, _, _ -> calls++; synced("Fresh timed line") }, { now })

        val refreshed = repo.getLyrics(song)
        val second = repo.getLyrics(song)

        assertTrue(refreshed.getOrThrow().isSynced)
        assertTrue(second.getOrThrow().isSynced)
        assertEquals(1, calls)
    }

    @Test
    fun expiredSyncedCacheIsNeverDowngradedByPlainRefresh() = runBlocking {
        val song = song()
        val store = MemoryLyricsCacheStore()
        store.put(song.trackIdentity, song.title, song.artist, synced("Old timed line"), 1_000L)
        val now = 1_000L + LyricsCachePolicy.DEFAULT_TTL_MS
        val repo = LyricsRepository(store, LyricsSearchSource { _, _, _, _ -> plain("New plain line") }, { now })

        val result = repo.getLyrics(song, forceRefresh = true).getOrThrow()

        assertTrue(result.isSynced)
        assertEquals("Old timed line", result.syncedLines.single().text)
    }

    @Test
    fun plainLyricsRemainFallbackWhenNoSyncedResultExists() = runBlocking {
        val repo = repository(MemoryLyricsCacheStore(), now = 5_000L) { plain("Plain fallback") }

        val result = repo.getLyrics(song())

        assertTrue(result.isSuccess)
        assertFalse(result.getOrThrow().isSynced)
        assertEquals("Plain fallback", result.getOrThrow().plainText)
    }

    @Test
    fun noLyricsResultIsCachedForTtlToAvoidRepeatedLookup() = runBlocking {
        val song = song()
        val store = MemoryLyricsCacheStore()
        var calls = 0
        val repo = LyricsRepository(store, LyricsSearchSource { _, _, _, _ -> calls++; null }, { 10_000L })

        assertTrue(repo.getLyrics(song).isFailure)
        assertTrue(repo.getLyrics(song).isFailure)
        assertEquals(1, calls)
    }

    @Test
    fun forceRefreshRetriesARecentEmptyCacheEntry() = runBlocking {
        val song = song()
        val store = MemoryLyricsCacheStore()
        store.put(song.trackIdentity, song.title, song.artist, LyricsData(isSynced = false), 10_000L)
        var calls = 0
        val repo = LyricsRepository(store, LyricsSearchSource { _, _, _, _ -> calls++; synced("Retry succeeded") }, { 10_001L })

        val result = repo.getLyrics(song, forceRefresh = true)

        assertTrue(result.isSuccess)
        assertEquals("Retry succeeded", result.getOrThrow().syncedLines.single().text)
        assertEquals(1, calls)
    }

    @Test
    fun youtubeTrackKeepsKnownItunesDurationForExactLookup() = runBlocking {
        val song = song(source = SourceIdentity.YOUTUBE_MUSIC).copy(itunesTrackId = "itunes-42", durationMs = 184_000L)
        var receivedDuration = 0L
        val repo = LyricsRepository(MemoryLyricsCacheStore(), LyricsSearchSource { _, _, _, duration ->
            receivedDuration = duration
            synced("Timed result")
        }, { 10_000L })

        val result = repo.getLyrics(song)

        assertTrue(result.isSuccess)
        assertEquals(184_000L, receivedDuration)
    }

    @Test
    fun concurrentRefreshesForSameTrackShareOneLookup() = runBlocking {
        val song = song()
        val store = MemoryLyricsCacheStore()
        var calls = 0
        val repo = LyricsRepository(store, LyricsSearchSource { _, _, _, _ ->
            calls++
            delay(25L)
            synced("One request")
        }, { 20_000L })

        val first = async { repo.getLyrics(song) }
        val second = async { repo.getLyrics(song) }

        assertTrue(first.await().isSuccess)
        assertTrue(second.await().isSuccess)
        assertEquals(1, calls)
    }

    @Test
    fun identicalMetadataFromDifferentSourcesDoesNotReuseOtherTracksLyrics() = runBlocking {
        val local = song(source = SourceIdentity.LOCAL, id = "shared-id")
        val jellyfin = song(source = SourceIdentity.JELLYFIN, id = "shared-id")
        val store = MemoryLyricsCacheStore()
        store.put(local.trackIdentity, local.title, local.artist, plain("Local lyric"), 1_000L)
        val repo = LyricsRepository(store, LyricsSearchSource { _, _, _, _ -> null }, { 1_001L })

        val jellyfinResult = repo.getLyrics(jellyfin)

        assertTrue(jellyfinResult.isFailure)
    }

    private fun repository(
        store: LyricsCacheStore,
        now: Long,
        fetch: suspend () -> LyricsData?
    ) = LyricsRepository(store, LyricsSearchSource { _, _, _, _ -> fetch() }, { now })

    private fun synced(text: String) = LyricsData(
        isSynced = true,
        syncedLines = listOf(LyricLine(1_000L, text)),
        plainText = "Plain version"
    )

    private fun plain(text: String) = LyricsData(isSynced = false, plainText = text)

    private fun song(
        source: SourceIdentity = SourceIdentity.LOCAL,
        id: String = "track-1"
    ) = Song(
        id = id,
        title = "Same title",
        artist = "Same artist",
        album = "Same album",
        durationMs = 180_000L,
        artworkUrl = "",
        audioUrl = "file:///audio",
        colorPalette = AlbumColorPalette(Color.White, Color.LightGray, Color.Black),
        lyrics = emptyList(),
        source = source.legacyValue,
        jellyfinItemId = if (source == SourceIdentity.JELLYFIN) id else null
    )

    private class MemoryLyricsCacheStore : LyricsCacheStore {
        private val records = mutableMapOf<String, LyricsCacheRecord>()

        override fun getFresh(track: TrackIdentity, title: String, artist: String, nowMs: Long): LyricsData? {
            val record = getLatest(track, title, artist) ?: return null
            return record.data.takeIf { LyricsCachePolicy.isFresh(record.checkedAtMs, nowMs) }
        }

        override fun getLatest(track: TrackIdentity, title: String, artist: String): LyricsCacheRecord? =
            records[LyricsCachePolicy.rawKey(track, title, artist)]

        override fun put(
            track: TrackIdentity,
            title: String,
            artist: String,
            data: LyricsData,
            nowMs: Long
        ): LyricsData {
            val key = LyricsCachePolicy.rawKey(track, title, artist)
            val selected = LyricsResultPolicy.prefer(records[key]?.data, data)
            records[key] = LyricsCacheRecord(selected, nowMs)
            return selected
        }

        override fun markChecked(track: TrackIdentity, title: String, artist: String, nowMs: Long) {
            val key = LyricsCachePolicy.rawKey(track, title, artist)
            records[key]?.let { records[key] = it.copy(checkedAtMs = nowMs) }
        }

        override fun clear() = records.clear()
    }
}
