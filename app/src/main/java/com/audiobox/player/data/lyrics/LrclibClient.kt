package com.audiobox.player.data.lyrics

import android.util.Log
import com.audiobox.player.model.LyricsData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Client API untuk LRCLIB (https://lrclib.net).
 * Mendukung GET /api/get dan fallback GET /api/search dengan validasi durasi dan metadata,
 * penanganan rate limiting (HTTP 429 Retry-After), timeout, dan User-Agent kustom.
 */
class LrclibClient internal constructor(private val transport: LrclibTransport) {
    constructor() : this(DefaultLrclibTransport())

    companion object {
        private const val TAG = "LrclibClient"
        private const val BASE_URL = "https://lrclib.net"
        private const val USER_AGENT = "AudioBoX/1.0.0 (https://github.com/audiobox)"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 12_000

        @Volatile
        private var rateLimitedUntilMs: Long = 0L
    }

    suspend fun fetchLyrics(
        trackName: String,
        artistName: String,
        albumName: String? = null,
        durationMs: Long = 0L
    ): LyricsData? = withContext(Dispatchers.IO) {
        val cleanTrackName = cleanTrackTitle(trackName)
        val artistCandidates = artistNameCandidates(artistName)
        val now = System.currentTimeMillis()
        if (now < rateLimitedUntilMs) {
            val waitSec = ((rateLimitedUntilMs - now) / 1000).coerceAtLeast(1)
            JvmSafeLog.w(TAG, "LRCLIB lookup skipped track='$cleanTrackName': rate limited for about $waitSec seconds")
            throw RateLimitedException("Server rate limited. Retry in $waitSec seconds.")
        }

        val durationSec = if (durationMs > 0) (durationMs / 1000).toInt() else null
        if (artistCandidates.isEmpty()) {
            JvmSafeLog.w(TAG, "No artist metadata for track='$cleanTrackName'; LRCLIB lookup skipped")
            return@withContext null
        }

        JvmSafeLog.i(TAG, "Starting LRCLIB lookup track='$cleanTrackName' artists=$artistCandidates durationSec=$durationSec")
        var plainFallback: LyricsData? = null
        for (artist in artistCandidates) {
            val result = tryArtistLookup(cleanTrackName, artist, albumName, durationSec)
            if (result != null) {
                if (LyricsResultPolicy.hasUsableSyncedLyrics(result)) return@withContext result
                if (plainFallback == null) plainFallback = result
            }
        }

        if (plainFallback != null) {
            JvmSafeLog.i(TAG, "LRCLIB using plain lyrics track='$cleanTrackName' artists=$artistCandidates")
            return@withContext plainFallback
        }
        JvmSafeLog.i(TAG, "LRCLIB lookup exhausted with no match track='$cleanTrackName' artists=$artistCandidates")
        return@withContext null
    }

    private fun tryArtistLookup(
        trackName: String,
        artistName: String,
        albumName: String?,
        durationSec: Int?
    ): LyricsData? {
        var plainFallback: LyricsData? = null

        if (durationSec != null) {
            val response = runLoggedStep("GET with duration", trackName, artistName) {
                tryGetLyrics(trackName, artistName, albumName, durationSec)
            }
            response?.lyrics?.let { lyrics ->
                if (LyricsResultPolicy.hasUsableSyncedLyrics(lyrics)) return lyrics
                if (hasPlainLyrics(lyrics)) plainFallback = lyrics
            }
        } else {
            JvmSafeLog.d(TAG, "LRCLIB step='GET with duration' skipped track='$trackName' artist='$artistName': duration unavailable")
        }

        val withoutDuration = runLoggedStep("GET without duration", trackName, artistName) {
            tryGetLyrics(trackName, artistName, albumName, null)
        }
        withoutDuration?.lyrics?.let { lyrics ->
            if (LyricsResultPolicy.hasUsableSyncedLyrics(lyrics)) return lyrics
            if (hasPlainLyrics(lyrics) && plainFallback == null) plainFallback = lyrics
        }

        val search = runLoggedStep("SEARCH", trackName, artistName) {
            trySearchLyrics(trackName, artistName, albumName, durationSec?.toLong()?.times(1_000L) ?: 0L)
        }
        search?.lyrics?.let { lyrics ->
            if (LyricsResultPolicy.hasUsableSyncedLyrics(lyrics)) return lyrics
            if (hasPlainLyrics(lyrics) && plainFallback == null) plainFallback = lyrics
        }

        if (plainFallback != null) {
            JvmSafeLog.i(TAG, "LRCLIB using plain lyrics track='$trackName' artist='$artistName'")
        }
        return plainFallback
    }

    private inline fun <T : LookupResponse> runLoggedStep(
        step: String,
        trackName: String,
        artistName: String,
        request: () -> T
    ): T? = try {
        val response = request()
        when {
            response.statusCode == HttpURLConnection.HTTP_OK && response.lyrics != null -> {
                val quality = if (LyricsResultPolicy.hasUsableSyncedLyrics(response.lyrics)) "synced" else "plain/unsynced"
                JvmSafeLog.i(TAG, "LRCLIB step='$step' status=200 result=$quality track='$trackName' artist='$artistName'")
            }
            response.statusCode == HttpURLConnection.HTTP_NOT_FOUND ->
                JvmSafeLog.d(TAG, "LRCLIB step='$step' status=404 track='$trackName' artist='$artistName'; trying fallback")
            response.statusCode == HttpURLConnection.HTTP_OK ->
                JvmSafeLog.d(TAG, "LRCLIB step='$step' returned no usable lyrics track='$trackName' artist='$artistName'")
            else -> JvmSafeLog.w(TAG, "LRCLIB step='$step' status=${response.statusCode} track='$trackName' artist='$artistName'")
        }
        response
    } catch (error: Exception) {
        JvmSafeLog.w(TAG, "LRCLIB step='$step' failed track='$trackName' artist='$artistName': ${error.message}", error)
        if (error is RateLimitedException || error is CancellationException) throw error
        null
    }

    private fun hasPlainLyrics(data: LyricsData): Boolean = !data.plainText.isNullOrBlank() || data.isInstrumental

    private fun tryGetLyrics(
        trackName: String,
        artistName: String,
        albumName: String?,
        durationSec: Int?,
        preserveMetadata: Boolean = false
    ): LookupResponse {
        val urlString = if (preserveMetadata) {
            buildLrclibUrlRaw(trackName, artistName, albumName, durationSec)
        } else {
            buildLrclibUrl(trackName, artistName, albumName, durationSec)
        }
        val response = transport.get(urlString)
        return when (response.statusCode) {
            200 -> LookupResponse(response.statusCode, parseLyricsJson(JSONObject(response.body)))
            404 -> LookupResponse(response.statusCode, null)
            429 -> {
                handleRateLimit(response.retryAfter)
                throw RateLimitedException("Server rate limited during GET /api/get.")
            }
            else -> LookupResponse(response.statusCode, null)
        }
    }

    /** Fast first pass: one direct GET using the cleaned provider metadata. */
    internal suspend fun fetchInitialLyrics(
        trackName: String,
        artistName: String,
        albumName: String? = null,
        durationMs: Long = 0L,
        preserveMetadata: Boolean = false
    ): LyricsLookupAttempt = withContext(Dispatchers.IO) {
        val cleanTrack = if (preserveMetadata) trackName.trim() else cleanTrackTitle(trackName)
        val cleanArtist = if (preserveMetadata) artistName.trim() else cleanArtistName(artistName)
        val durationSec = durationMs.takeIf { it > 0L }?.div(1000L)?.toInt()
        val response = tryGetLyrics(cleanTrack, cleanArtist, albumName, durationSec, preserveMetadata)
        val attempt = LyricsLookupAttempt(
            lyrics = response.lyrics,
            notFound = response.lyrics?.let {
                LyricsResultPolicy.hasUsableSyncedLyrics(it) || hasPlainLyrics(it)
            } != true
        )
        JvmSafeLog.i(
            TAG,
            "LRCLIB initial GET status=${response.statusCode} track='$cleanTrack' artist='$cleanArtist' durationSec=$durationSec"
        )
        attempt
    }

    /** Fallback after the exact album-aware request: remove album, keep duration, then search. */
    internal suspend fun fetchAfterExactLookup(
        trackName: String,
        artistName: String,
        durationMs: Long
    ): LyricsData? = withContext(Dispatchers.IO) {
        val cleanTrack = cleanTrackTitle(trackName)
        val primaryArtist = cleanArtistName(artistName)
        if (cleanTrack.isBlank() || primaryArtist.isBlank()) return@withContext null
        val durationSec = durationMs.takeIf { it > 0L }?.div(1000L)?.toInt()
        val direct = runLoggedStep("GET without album", cleanTrack, primaryArtist) {
            tryGetLyrics(cleanTrack, primaryArtist, null, durationSec, preserveMetadata = false)
        }
        val syncedDirect = direct?.lyrics?.takeIf(LyricsResultPolicy::hasUsableSyncedLyrics)
        if (syncedDirect != null) return@withContext syncedDirect
        var plainFallback = direct?.lyrics?.takeIf(::hasPlainLyrics)
        for (artist in artistNameCandidates(primaryArtist)) {
            val searched = runLoggedStep("SEARCH", cleanTrack, artist) {
                trySearchLyrics(cleanTrack, artist, albumName = null, durationMs = durationMs)
            }?.lyrics ?: continue
            if (LyricsResultPolicy.hasUsableSyncedLyrics(searched)) return@withContext searched
            if (plainFallback == null && hasPlainLyrics(searched)) plainFallback = searched
        }
        plainFallback
    }

    /** iTunes canonical retry: GET without duration, then SEARCH if the direct lookup misses. */
    suspend fun fetchWithoutDurationThenSearch(
        trackName: String,
        artistName: String,
        albumName: String? = null,
        preserveMetadata: Boolean = false
    ): LyricsData? = withContext(Dispatchers.IO) {
        val cleanTrack = if (preserveMetadata) trackName.trim() else cleanTrackTitle(trackName)
        val cleanArtist = if (preserveMetadata) artistName.trim() else cleanArtistName(artistName)
        val direct = tryGetLyrics(cleanTrack, cleanArtist, albumName, null, preserveMetadata)
        JvmSafeLog.i(TAG, "LRCLIB iTunes retry GET without duration status=${direct.statusCode} track='$cleanTrack' artist='$cleanArtist'")
        if (direct.lyrics?.let(LyricsResultPolicy::hasUsableSyncedLyrics) == true) return@withContext direct.lyrics

        val plainFallback = direct.lyrics?.takeIf(::hasPlainLyrics)
        val search = trySearchLyrics(cleanTrack, cleanArtist, albumName)
        JvmSafeLog.i(TAG, "LRCLIB iTunes retry SEARCH status=${search.statusCode} track='$cleanTrack' artist='$cleanArtist'")
        val searched = search.lyrics
        when {
            searched?.let(LyricsResultPolicy::hasUsableSyncedLyrics) == true -> searched
            plainFallback != null -> plainFallback
            searched != null && hasPlainLyrics(searched) -> searched
            else -> null
        }
    }

    private fun trySearchLyrics(
        trackName: String,
        artistName: String,
        albumName: String?,
        durationMs: Long = 0L
    ): LookupResponse {
        val params = mutableListOf<String>()
        params.add("track_name=${urlEncode(trackName)}")
        params.add("artist_name=${urlEncode(artistName)}")
        if (!albumName.isNullOrBlank()) {
            params.add("album_name=${urlEncode(albumName)}")
        }

        val urlString = "$BASE_URL/api/search?${params.joinToString("&")}"
        val response = transport.get(urlString)
        return when (response.statusCode) {
            200 -> {
                val array = JSONArray(response.body)
                LookupResponse(response.statusCode, findBestMatch(array, trackName, artistName, durationMs))
            }
            404 -> LookupResponse(response.statusCode, null)
            429 -> {
                handleRateLimit(response.retryAfter)
                throw RateLimitedException("Server rate limited during GET /api/search.")
            }
            else -> LookupResponse(response.statusCode, null)
        }    }

    private fun findBestMatch(
        array: JSONArray,
        trackName: String,
        artistName: String,
        durationMs: Long = 0L
    ): LyricsData? {
        if (array.length() == 0) return null

        data class Candidate(val value: JSONObject, val synced: Boolean, val durationDiffMs: Long, val score: Int)
        val candidates = mutableListOf<Candidate>()

        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val candidateTrack = item.optString("trackName").ifBlank { item.optString("name") }
            val candidateArtist = item.optString("artistName")
            val syncedLines = LrcParser.parse(item.optString("syncedLyrics"))
            val hasSynced = syncedLines.any { it.timestampMs >= 0L && it.text.isNotBlank() }
            val hasPlain = item.optString("plainLyrics").isNotBlank()

            if (!hasSynced && !hasPlain) continue

            val trackScore = metadataSimilarity(candidateTrack, trackName)
            val artistScore = metadataSimilarity(candidateArtist, artistName)
            if (trackScore == 0 || artistScore == 0) continue
            val candidateDurationMs = item.optLong("durationMs", -1L).takeIf { it > 0L }
                ?: item.optDouble("duration", -1.0).takeIf { it > 0.0 }?.times(1000.0)?.toLong()
                ?: 0L
            val durationDiff = if (durationMs > 0L && candidateDurationMs > 0L) kotlin.math.abs(candidateDurationMs - durationMs) else Long.MAX_VALUE
            if (durationMs > 0L && candidateDurationMs > 0L && durationDiff > 5_000L) continue
            candidates += Candidate(item, hasSynced, durationDiff, trackScore + artistScore)
        }

        val bestMatch = candidates
            .sortedWith(compareByDescending<Candidate> { it.synced }.thenBy { it.durationDiffMs }.thenByDescending { it.score })
            .firstOrNull()
            ?.value
        if (bestMatch == null) {
            JvmSafeLog.d(TAG, "LRCLIB SEARCH found no close metadata match track='$trackName' artist='$artistName'")
            return null
        }
        JvmSafeLog.i(TAG, "LRCLIB SEARCH selected track='${bestMatch.optString("trackName")}' artist='${bestMatch.optString("artistName")}' for requested track='$trackName' artist='$artistName'")
        return parseLyricsJson(bestMatch)
    }

    private fun metadataSimilarity(candidate: String, requested: String): Int {
        if (candidate.isBlank() || requested.isBlank()) return 0
        if (candidate.equals(requested, ignoreCase = true)) return 4
        if (candidate.contains(requested, ignoreCase = true) || requested.contains(candidate, ignoreCase = true)) return 2
        return 0
    }

    private fun parseLyricsJson(json: JSONObject): LyricsData {
        val syncedRaw = json.optString("syncedLyrics", "")
        val plainRaw = json.optString("plainLyrics", "")
        val isInstrumental = json.optBoolean("instrumental", false)

        val syncedLines = if (syncedRaw.isNotBlank()) {
            LrcParser.parse(syncedRaw)
        } else {
            emptyList()
        }

        val isSynced = syncedLines.isNotEmpty()

        return LyricsData(
            isSynced = isSynced,
            syncedLines = syncedLines,
            plainText = plainRaw.ifBlank { null },
            isInstrumental = isInstrumental,
            source = "LRCLIB"
        )
    }

    private fun handleRateLimit(retryAfterHeader: String?) {
        val retrySeconds = retryAfterHeader?.toLongOrNull() ?: 15L
        rateLimitedUntilMs = System.currentTimeMillis() + (retrySeconds * 1000L)
    }

    private fun urlEncode(value: String): String {
        return URLEncoder.encode(value.trim(), "UTF-8")
    }

    private data class LookupResponse(val statusCode: Int, val lyrics: LyricsData?)
}

class RateLimitedException(message: String) : Exception(message)

internal data class LrclibHttpResponse(val statusCode: Int, val body: String, val retryAfter: String? = null)
internal fun interface LrclibTransport { fun get(url: String): LrclibHttpResponse }

private class DefaultLrclibTransport : LrclibTransport {
    override fun get(url: String): LrclibHttpResponse {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", "AudioBoX/1.0.0 (https://github.com/audiobox)")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            LrclibHttpResponse(status, body, connection.getHeaderField("Retry-After"))
        } finally {
            connection.disconnect()
        }
    }
}

private object JvmSafeLog {
    fun i(tag: String, message: String): Int = runCatching { Log.i(tag, message) }.getOrDefault(0)
    fun d(tag: String, message: String): Int = runCatching { Log.d(tag, message) }.getOrDefault(0)
    fun w(tag: String, message: String): Int = runCatching { Log.w(tag, message) }.getOrDefault(0)
    fun w(tag: String, message: String, error: Throwable): Int = runCatching { Log.w(tag, message, error) }.getOrDefault(0)
}
