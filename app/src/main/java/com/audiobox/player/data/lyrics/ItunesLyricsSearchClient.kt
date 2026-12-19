package com.audiobox.player.data.lyrics

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs

/** Resolves canonical LRCLIB metadata from the iTunes Search API after the initial lookup misses. */
internal class ItunesLyricsSearchClient : ItunesLyricsMetadataSource {
    override suspend fun search(title: String, artist: String, durationMs: Long): ItunesLyricsMetadata? =
        withContext(Dispatchers.IO) {
            val term = listOf(artist.trim(), title.trim()).filter(String::isNotBlank).joinToString(" ")
            if (term.isBlank()) return@withContext null

            val url = "$SEARCH_URL?term=${URLEncoder.encode(term, Charsets.UTF_8.name())}&entity=song&limit=3"
            Log.i(TAG, "iTunes lyrics metadata search term='$term' durationMs=$durationMs")
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
            }

            val results = try {
                val status = connection.responseCode
                if (status !in 200..299) {
                    Log.w(TAG, "iTunes lyrics metadata search failed HTTP $status term='$term'")
                    return@withContext null
                }
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                JSONObject(body).optJSONArray("results") ?: JSONArray()
            } finally {
                connection.disconnect()
            }

            val requestedTitle = normalize(title)
            val candidates = (0 until results.length()).mapNotNull { index ->
                val item = results.optJSONObject(index) ?: return@mapNotNull null
                val trackName = item.optString("trackName").trim()
                val artistName = item.optString("artistName").trim()
                if (trackName.isBlank() || artistName.isBlank()) return@mapNotNull null

                val resultDuration = item.optLong("trackTimeMillis", 0L)
                val durationDifference = if (durationMs > 0L && resultDuration > 0L) {
                    abs(durationMs - resultDuration)
                } else {
                    Long.MAX_VALUE
                }
                if (durationMs > 0L && durationDifference >= MAX_DURATION_DIFFERENCE_MS) {
                    return@mapNotNull null
                }

                val similarity = similarity(requestedTitle, normalize(trackName))
                if (similarity < MIN_TITLE_SIMILARITY) return@mapNotNull null
                Candidate(trackName, artistName, durationDifference, similarity)
            }

            val selected = candidates.minWithOrNull(
                compareBy<Candidate> { it.durationDifferenceMs }
                    .thenByDescending { it.titleSimilarity }
            )
            if (selected == null) {
                Log.i(TAG, "iTunes found no song within 5 seconds with a close title term='$term'")
                null
            } else {
                Log.i(TAG, "iTunes selected track='${selected.trackName}' artist='${selected.artistName}' durationDifferenceMs=${selected.durationDifferenceMs}")
                ItunesLyricsMetadata(
                    trackName = cleanTrackTitle(selected.trackName),
                    artistName = cleanArtistName(selected.artistName)
                )
            }
        }

    private fun normalize(value: String): String = value.lowercase(Locale.ROOT)
        .filter { it.isLetterOrDigit() }

    private fun similarity(left: String, right: String): Double {
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val previous = IntArray(right.length + 1) { it }
        val current = IntArray(right.length + 1)
        for (i in left.indices) {
            current[0] = i + 1
            for (j in right.indices) {
                val substitution = previous[j] + if (left[i] == right[j]) 0 else 1
                current[j + 1] = minOf(previous[j + 1] + 1, current[j] + 1, substitution)
            }
            previous.indices.forEach { previous[it] = current[it] }
        }
        return 1.0 - previous[right.length].toDouble() / maxOf(left.length, right.length)
    }

    private data class Candidate(
        val trackName: String,
        val artistName: String,
        val durationDifferenceMs: Long,
        val titleSimilarity: Double
    )

    private companion object {
        const val TAG = "ItunesLyricsSearch"
        const val SEARCH_URL = "https://itunes.apple.com/search"
        const val USER_AGENT = "AudioBoX/2.0 (Android)"
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 7_000
        const val MAX_DURATION_DIFFERENCE_MS = 5_000L
        const val MIN_TITLE_SIMILARITY = 0.55
    }
}
