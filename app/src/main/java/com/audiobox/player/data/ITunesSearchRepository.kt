package com.audiobox.player.data

import androidx.compose.ui.graphics.Color
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal fun interface ITunesSongSearchSource {
    suspend fun search(query: String): List<Song>
}

/** iTunes is the canonical metadata catalog for Online song search. */
class ITunesSearchRepository internal constructor(
    private val source: ITunesSongSearchSource
) {
    constructor() : this(ITunesSongSearchClient())

    suspend fun search(query: String): Result<List<Song>> {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) return Result.success(emptyList())
        return try {
            Result.success(source.search(normalizedQuery))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
}

private class ITunesSongSearchClient : ITunesSongSearchSource {
    override suspend fun search(query: String): List<Song> = withContext(Dispatchers.IO) {
        val url = "$SEARCH_URL?term=${URLEncoder.encode(query, Charsets.UTF_8.name())}&entity=song&limit=20"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
        }

        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IllegalStateException("iTunes search failed (HTTP $status).")
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val results = JSONObject(body).optJSONArray("results") ?: JSONArray()
            (0 until results.length()).mapNotNull { index ->
                results.optJSONObject(index)?.toSong()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.toSong(): Song? {
        val trackId = optLong("trackId", -1L).takeIf { it > 0L }?.toString() ?: return null
        val title = optString("trackName").trim().takeIf(String::isNotBlank) ?: return null
        val artist = optString("artistName").trim().takeIf(String::isNotBlank) ?: return null
        val album = optString("collectionName").trim()
        val durationMs = optLong("trackTimeMillis", 0L).coerceAtLeast(0L)
        val artwork = optString("artworkUrl100")
            .takeIf(String::isNotBlank)
            ?.replace(ARTWORK_SIZE_REGEX, "600x600bb")
            .orEmpty()

        return Song(
            id = trackId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUrl = artwork,
            audioUrl = "",
            colorPalette = AlbumColorPalette(
                primary = Color.White,
                secondary = Color.LightGray,
                background = Color(0xFF0A0F1D)
            ),
            lyrics = emptyList(),
            source = SourceIdentity.YOUTUBE_MUSIC.legacyValue,
            mimeType = "audio/*",
            itunesTrackId = trackId
        )
    }

    private companion object {
        const val SEARCH_URL = "https://itunes.apple.com/search"
        const val USER_AGENT = "AudioBoX/2.0 (Android)"
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 7_000
        val ARTWORK_SIZE_REGEX = Regex("\\d{2,4}x\\d{2,4}bb", RegexOption.IGNORE_CASE)
    }
}
