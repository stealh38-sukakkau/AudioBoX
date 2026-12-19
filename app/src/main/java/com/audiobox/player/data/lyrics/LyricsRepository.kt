package com.audiobox.player.data.lyrics

import android.content.Context
import android.util.Log
import com.audiobox.player.model.LyricsData
import com.audiobox.player.model.Song
import com.audiobox.player.model.TrackIdentity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

internal fun interface LyricsSearchSource {
    suspend fun fetch(trackName: String, artistName: String, albumName: String?, durationMs: Long): LyricsData?

    suspend fun fetchInitial(
        trackName: String,
        artistName: String,
        albumName: String?,
        durationMs: Long,
        preserveMetadata: Boolean = false
    ): LyricsLookupAttempt {
        val data = fetch(trackName, artistName, albumName, durationMs)
        return LyricsLookupAttempt(data, notFound = data == null)
    }

    suspend fun fetchAfterItunes(
        trackName: String,
        artistName: String,
        albumName: String?,
        preserveMetadata: Boolean = false
    ): LyricsData? =
        fetch(trackName, artistName, albumName, 0L)

    suspend fun fetchAfterExact(
        trackName: String,
        artistName: String,
        durationMs: Long
    ): LyricsData? = null
}

internal data class LyricsLookupAttempt(val lyrics: LyricsData?, val notFound: Boolean)

internal data class ItunesLyricsMetadata(val trackName: String, val artistName: String)

internal fun interface ItunesLyricsMetadataSource {
    suspend fun search(title: String, artist: String, durationMs: Long): ItunesLyricsMetadata?
}

/** LRCLIB repository with a lazy TTL, source-aware cache keys, and per-track single-flight refresh. */
class LyricsRepository internal constructor(
    private val cache: LyricsCacheStore,
    private val client: LyricsSearchSource,
    private val clockMs: () -> Long,
    private val itunesSource: ItunesLyricsMetadataSource = ItunesLyricsMetadataSource { _, _, _ -> null }
) {
    private companion object {
        const val TAG = "LyricsRepository"
        val itunesMetadataCache = ConcurrentHashMap<String, ItunesLyricsMetadata>()
    }

    constructor(context: Context) : this(
        LyricsCache(context),
        LrclibSearchSource(LrclibClient()),
        System::currentTimeMillis,
        ItunesLyricsSearchClient()
    )

    private val refreshLocks = ConcurrentHashMap<String, Mutex>()

    fun getCachedLyrics(song: Song): LyricsData? {
        val (title, artist) = cleanMetadata(song)
        return cache.getLatest(song.trackIdentity, title, artist)?.data?.let(LyricsResultPolicy::normalize)
    }

    fun clearCache() {
        cache.clear()
        refreshLocks.clear()
        itunesMetadataCache.clear()
    }

    suspend fun getLyrics(song: Song, forceRefresh: Boolean = false): Result<LyricsData> {
        val (title, artist) = cleanMetadata(song)
        val identity = song.trackIdentity
        cache.getFresh(identity, title, artist, clockMs())?.let { fresh ->
            if (!forceRefresh) return resultForCached(fresh)
        }

        val lockKey = LyricsCachePolicy.rawKey(identity, title, artist)
        val mutex = refreshLocks.getOrPut(lockKey) { Mutex() }
        return mutex.withLock {
            val now = clockMs()
            val fresh = cache.getFresh(identity, title, artist, now)
            if (!forceRefresh && fresh != null) return@withLock resultForCached(fresh)

            val stale = cache.getLatest(identity, title, artist)
            try {
                val isYouTubeMusic = song.sourceIdentity == com.audiobox.player.model.SourceIdentity.YOUTUBE_MUSIC
                val lookupDurationMs = if (
                    isYouTubeMusic && song.itunesTrackId.isNullOrBlank() && song.durationMs <= 0L
                ) 0L else song.durationMs
                if (isYouTubeMusic && lookupDurationMs <= 0L) {
                    runCatching { Log.i(TAG, "YT LRCLIB request track='$title' artist='$artist': duration unavailable; omitting duration") }
                }
                val requestArtist = artist
                val firstAttempt = client.fetchInitial(
                    trackName = title,
                    artistName = requestArtist,
                    albumName = song.album.takeIf { it.isNotBlank() && it != "Unknown Album" },
                    durationMs = lookupDurationMs,
                    preserveMetadata = !song.itunesTrackId.isNullOrBlank()
                )
                var response = firstAttempt.lyrics

                if (response == null || !LyricsResultPolicy.hasUsableSyncedLyrics(response)) {
                    val fallback = client.fetchAfterExact(
                        trackName = title,
                        artistName = requestArtist,
                        durationMs = lookupDurationMs
                    )
                    if (fallback != null) response = LyricsResultPolicy.prefer(response, fallback)
                }

                if (!hasLyrics(response) && firstAttempt.notFound && !song.itunesTrackId.isNullOrBlank()) {
                    response = client.fetchAfterItunes(
                        trackName = title,
                        artistName = artist,
                        albumName = song.album.takeIf { it.isNotBlank() && it != "Unknown Album" },
                        preserveMetadata = true
                    )
                } else if (!hasLyrics(response) && firstAttempt.notFound) {
                    val key = itunesCacheKey(song)
                    val canonical = itunesMetadataCache[key] ?: itunesSource.search(
                        title = title,
                        artist = requestArtist,
                        durationMs = song.durationMs
                    )?.also { itunesMetadataCache[key] = it }

                    if (canonical != null) {
                        runCatching { Log.i(TAG, "LRCLIB gagal dengan YT data, retry dengan iTunes data: source=${song.sourceIdentity} title='$title' artist='$requestArtist' -> track='${canonical.trackName}' artist='${canonical.artistName}'") }
                        response = client.fetchAfterItunes(
                            trackName = cleanTrackTitle(canonical.trackName),
                            artistName = cleanArtistName(canonical.artistName),
                            albumName = song.album.takeIf { it.isNotBlank() && it != "Unknown Album" }
                        )
                    } else {
                        runCatching { Log.i(TAG, "iTunes returned no close match for source=${song.sourceIdentity} track='$title' artist='$requestArtist'") }
                    }
                }
                if (response != null) {
                    val selected = cache.put(identity, title, artist, response, clockMs())
                    if (hasLyrics(selected)) Result.success(selected)
                    else Result.failure(noLyricsFound())
                } else if (stale != null && hasLyrics(stale.data)) {
                    cache.markChecked(identity, title, artist, clockMs())
                    Result.success(stale.data)
                } else {
                    cache.put(identity, title, artist, LyricsData(isSynced = false), clockMs())
                    Result.failure(noLyricsFound())
                }
            } catch (error: Exception) {
                if (stale != null && hasLyrics(stale.data)) {
                    cache.markChecked(identity, title, artist, clockMs())
                    Result.success(stale.data)
                } else {
                    Result.failure(mapNetworkError(error))
                }
            }
        }
    }

    private fun resultForCached(data: LyricsData): Result<LyricsData> =
        if (hasLyrics(data)) Result.success(data) else Result.failure(noLyricsFound())

    private fun hasLyrics(data: LyricsData?): Boolean = data != null &&
        (LyricsResultPolicy.hasUsableSyncedLyrics(data) || !data.plainText.isNullOrBlank() || data.isInstrumental)

    private fun cleanMetadata(song: Song): Pair<String, String> {
        if (!song.itunesTrackId.isNullOrBlank()) {
            return song.title to song.artist
        }
        if (song.sourceIdentity == com.audiobox.player.model.SourceIdentity.YOUTUBE_MUSIC) {
            val cleaned = cleanYouTubeLyricsMetadata(song.title, song.artist)
            runCatching { Log.i(
                TAG,
                "YT cleanForLrclib rawTitle='${song.title}' rawArtist='${song.artist}' channel='${song.providerChannel ?: "<not provided>"}' durationMs=${song.durationMs} -> title='${cleaned.title}' artist='${cleaned.artist}'"
            ) }
            return cleaned.title to cleaned.artist
        }

        val title = cleanTrackTitle(
            song.title.replace(Regex("(?i)\\.(mp3|flac|wav|m4a|aac|ogg)$"), "")
        )
        val artist = if (song.artist.isBlank() || song.artist == "<unknown>" || song.artist == "Unknown Artist") {
            ""
        } else {
            cleanArtistName(song.artist)
        }
        return title to artist
    }

    private fun itunesCacheKey(song: Song): String = when (song.sourceIdentity) {
        com.audiobox.player.model.SourceIdentity.YOUTUBE_MUSIC -> "YOUTUBE_MUSIC:${song.trackIdentity.providerTrackId}"
        com.audiobox.player.model.SourceIdentity.LOCAL -> "LOCAL:${song.filePath.ifBlank { song.audioUrl.ifBlank { song.id } }}"
        else -> song.trackIdentity.stableKey
    }

    private fun noLyricsFound() =
        NoSuchElementException("Lirik tidak tersedia")

    private fun mapNetworkError(error: Exception): Exception = when (error) {
        is RateLimitedException -> error
        is UnknownHostException -> IOException("No internet connection. Please check your network and try again.", error)
        is SocketTimeoutException -> IOException("Connection timed out while contacting LRCLIB.", error)
        else -> error
    }

    private class LrclibSearchSource(private val source: LrclibClient) : LyricsSearchSource {
        override suspend fun fetch(trackName: String, artistName: String, albumName: String?, durationMs: Long): LyricsData? =
            source.fetchLyrics(trackName, artistName, albumName, durationMs)

        override suspend fun fetchInitial(
            trackName: String,
            artistName: String,
            albumName: String?,
            durationMs: Long,
            preserveMetadata: Boolean
        ): LyricsLookupAttempt = source.fetchInitialLyrics(trackName, artistName, albumName, durationMs, preserveMetadata)

        override suspend fun fetchAfterItunes(
            trackName: String,
            artistName: String,
            albumName: String?,
            preserveMetadata: Boolean
        ): LyricsData? = source.fetchWithoutDurationThenSearch(trackName, artistName, albumName, preserveMetadata)

        override suspend fun fetchAfterExact(
            trackName: String,
            artistName: String,
            durationMs: Long
        ): LyricsData? = source.fetchAfterExactLookup(trackName, artistName, durationMs)
    }
}
