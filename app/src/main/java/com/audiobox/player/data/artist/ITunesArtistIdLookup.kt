package com.audiobox.player.data.artist

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Resolves name-only artist links into catalog IDs; details are loaded by ITunesCatalogRepository. */
class ITunesArtistIdLookup {
    private val cachedIds = ConcurrentHashMap<String, Long>()

    suspend fun findArtistId(name: String): Long? = withContext(Dispatchers.IO) {
        val normalized = normalize(name)
        if (normalized.isBlank()) return@withContext null
        cachedIds[normalized]?.let { return@withContext it }
        val url = "$SEARCH_URL?term=${URLEncoder.encode(name.trim(), Charsets.UTF_8.name())}&entity=musicArtist&limit=8"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 7_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AudioBoX/2.0 (Android)")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) return@withContext null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val rows = JSONObject(body).optJSONArray("results") ?: JSONArray()
            val match = (0 until rows.length()).mapNotNull(rows::optJSONObject)
                .filter { it.optString("wrapperType") == "artist" }
                .minByOrNull { row -> if (normalize(row.optString("artistName")) == normalized) 0 else 1 }
                ?: return@withContext null
            match.optLong("artistId", -1L).takeIf { it > 0L }?.also { cachedIds[normalized] = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim().replace(Regex("\\s+"), " ")

    private companion object { const val SEARCH_URL = "https://itunes.apple.com/search" }
}
