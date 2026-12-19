package com.audiobox.player.data.youtube

import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.model.TrackIdentity
import com.audiobox.player.model.YouTubeMusicTrackSearchResult
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun interface YouTubeMusicSearchSource {
    suspend fun search(query: String): List<YouTubeMusicTrackSearchResult>
}

internal fun interface YouTubeMusicMetadataEnricher {
    suspend fun enrich(query: String, tracks: List<YouTubeMusicTrackSearchResult>): List<YouTubeMusicTrackSearchResult>
}

/** Search-only boundary; it does not resolve streams or create Media3 items. */
class YouTubeMusicSearchRepository internal constructor(
    private val source: YouTubeMusicSearchSource,
    private val metadataEnricher: YouTubeMusicMetadataEnricher = YouTubeMusicMetadataEnricher { _, tracks -> tracks }
) {
    constructor() : this(InnerTubeYouTubeMusicSearchSource(), ITunesYouTubeMusicMetadataEnricher())

    suspend fun search(query: String): Result<List<YouTubeMusicTrackSearchResult>> {
        val normalized = query.trim()
        if (normalized.isEmpty()) return Result.success(emptyList())
        return try {
            Result.success(metadataEnricher.enrich(normalized, source.search(normalized)))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /** Searches YouTube only for a playable audio ID; iTunes remains the metadata source. */
    suspend fun searchAudio(query: String): Result<List<YouTubeMusicTrackSearchResult>> {
        val normalized = query.trim()
        if (normalized.isEmpty()) return Result.success(emptyList())
        return try {
            Result.success(source.search(normalized))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
}

/** iTunes Search API metadata is preferred for clean artist names and high-resolution artwork. */
internal class ITunesYouTubeMusicMetadataEnricher : YouTubeMusicMetadataEnricher {
    override suspend fun enrich(
        query: String,
        tracks: List<YouTubeMusicTrackSearchResult>
    ): List<YouTubeMusicTrackSearchResult> = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) return@withContext tracks
        val requestTerm = query.ifBlank { tracks.first().title }
        val connection = (URL("$ITUNES_SEARCH_URL?term=${java.net.URLEncoder.encode(requestTerm, "UTF-8")}&entity=song&limit=50")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = ITUNES_CONNECT_TIMEOUT_MS
            readTimeout = ITUNES_READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", ITUNES_USER_AGENT)
        }
        val matches = try {
            val status = connection.responseCode
            if (status !in 200..299) return@withContext tracks
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val results = JSONObject(body).optJSONArray("results") ?: JSONArray()
            (0 until results.length()).mapNotNull { index -> results.optJSONObject(index) }
        } catch (_: Exception) {
            return@withContext tracks
        } finally {
            connection.disconnect()
        }

        tracks.map { track ->
            val trackKey = normalizeTitle(track.title)
            val best = matches
                .filter { normalizeTitle(it.optString("trackName")) == trackKey }
                .maxByOrNull { result ->
                    var score = 100
                    val fallbackArtist = cleanArtist(track.artist)
                    if (!fallbackArtist.isNullOrBlank() && result.optString("artistName").equals(fallbackArtist, true)) score += 10
                    score
                }
            if (best == null) track else {
                val artist = cleanArtist(best.optString("artistName"))
                val artwork = best.optString("artworkUrl100").takeIf(String::isNotBlank)?.let(::highResolutionArtwork)
                track.copy(
                    artist = artist ?: track.artist?.let(::cleanArtist),
                    artworkUrl = artwork ?: track.artworkUrl
                )
            }
        }
    }

    private fun normalizeTitle(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]"), "")

    private fun cleanArtist(value: String?): String? {
        val cleaned = value.orEmpty().trim()
            .replace(Regex("\\s*[-–—]\\s*(Topic|VEVO)\\s*$", RegexOption.IGNORE_CASE), "")
            .trim()
        return cleaned.takeIf { it.isNotBlank() && !it.equalsAnyInvalidArtist() }
    }

    private fun String.equalsAnyInvalidArtist(): Boolean = lowercase(Locale.ROOT) in INVALID_ARTISTS

    private fun highResolutionArtwork(url: String): String = url
        .replace(Regex("\\d{2,4}x\\d{2,4}bb", RegexOption.IGNORE_CASE), "1200x1200bb")
        .replace(Regex("\\d{2,4}x\\d{2,4}(?=\\.)", RegexOption.IGNORE_CASE), "1200x1200")

    private companion object {
        const val ITUNES_SEARCH_URL = "https://itunes.apple.com/search"
        const val ITUNES_CONNECT_TIMEOUT_MS = 5_000
        const val ITUNES_READ_TIMEOUT_MS = 7_000
        const val ITUNES_USER_AGENT = "AudioBoX/2.0 (Android)"
        val INVALID_ARTISTS = setOf("song", "lagu", "single", "album", "video", "unknown artist")
    }
}

/**
 * Unauthenticated WEB_REMIX InnerTube search. This is an undocumented YouTube Music web
 * endpoint and its client context/response schema may change without notice.
 */
internal class InnerTubeYouTubeMusicSearchSource : YouTubeMusicSearchSource {
    override suspend fun search(query: String): List<YouTubeMusicTrackSearchResult> = withContext(Dispatchers.IO) {
        val connection = (URL(SEARCH_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Origin", MUSIC_ORIGIN)
            setRequestProperty("User-Agent", USER_AGENT)
        }

        try {
            val request = JSONObject()
                .put("context", JSONObject()
                    .put("client", JSONObject()
                        .put("clientName", CLIENT_NAME)
                        .put("clientVersion", clientVersion())
                        .put("hl", "en")
                        .put("gl", "US")
                    )
                    .put("user", JSONObject())
                )
                .put("query", query)
                .put("params", SONGS_FILTER_PARAMS)
            connection.outputStream.use { output ->
                output.write(request.toString().toByteArray(Charsets.UTF_8))
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw YouTubeMusicSearchException("YouTube Music search failed (HTTP $status).")
            if (responseBody.isBlank()) return@withContext emptyList()
            val root = JSONObject(responseBody)
            YouTubeMusicSearchMapper.parse(toNativeValue(root) as? Map<*, *> ?: emptyMap<Any?, Any?>())
        } finally {
            connection.disconnect()
        }
    }

    private fun clientVersion(): String {
        val date = LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.BASIC_ISO_DATE)
        return "1.$date.01.00"
    }

    private fun toNativeValue(value: Any?): Any? = when (value) {
        is JSONObject -> value.keys().asSequence().associateWith { key -> toNativeValue(value.opt(key)) }
        is JSONArray -> (0 until value.length()).map { index -> toNativeValue(value.opt(index)) }
        JSONObject.NULL -> null
        else -> value
    }

    private companion object {
        const val MUSIC_ORIGIN = "https://music.youtube.com"
        const val SEARCH_URL = "$MUSIC_ORIGIN/youtubei/v1/search?prettyPrint=false"
        const val CLIENT_NAME = "WEB_REMIX"
        const val SONGS_FILTER_PARAMS = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 12_000
    }
}

class YouTubeMusicSearchException(message: String) : Exception(message)

/** Flexible metadata-only mapper for the relevant InnerTube search result rows. */
internal object YouTubeMusicSearchMapper {
    private const val TAG = "YouTubeMusicSearch"

    fun parse(root: Map<*, *>): List<YouTubeMusicTrackSearchResult> {
        val rows = mutableListOf<Map<*, *>>()
        collectRows(root, rows)
        return rows.mapNotNull(::parseTrack).distinctBy { it.identity.stableKey }
    }

    private fun collectRows(value: Any?, output: MutableList<Map<*, *>>) {
        when (value) {
            is Map<*, *> -> {
                val shelf = value["musicShelfRenderer"] as? Map<*, *>
                if (shelf != null) {
                    val heading = shelf["title"].asMap()?.get("runs").asList()
                        .mapNotNull { it.asMap()?.get("text") as? String }
                        .joinToString("")
                    if (heading.equals("Songs", ignoreCase = true)) {
                        collectShelfRows(shelf["contents"], output)
                    }
                    return
                }
                val row = value["musicResponsiveListItemRenderer"] as? Map<*, *>
                if (row != null) {
                    output += row
                } else {
                    value.values.forEach { collectRows(it, output) }
                }
            }
            is List<*> -> value.forEach { collectRows(it, output) }
        }
    }

    private fun collectShelfRows(value: Any?, output: MutableList<Map<*, *>>) {
        when (value) {
            is Map<*, *> -> {
                val row = value["musicResponsiveListItemRenderer"] as? Map<*, *>
                if (row != null) output += row else value.values.forEach { collectShelfRows(it, output) }
            }
            is List<*> -> value.forEach { collectShelfRows(it, output) }
        }
    }

    private fun parseTrack(row: Map<*, *>): YouTubeMusicTrackSearchResult? {
        val flexColumns = row["flexColumns"] as? List<*> ?: return null
        val columns = flexColumns.mapNotNull(::columnRuns)
        val title = columns.firstOrNull()?.joinToString("") { it.text }.orEmpty().trim()
        val videoId = row["playlistItemData"].asMap()?.get("videoId") as? String
            ?: findVideoId(row)
        if (title.isBlank() || videoId.isNullOrBlank()) return null

        val allRuns = columns.drop(1).flatten()
        val fallbackArtist = flexColumns.getOrNull(1)
            ?.let(::columnRuns)
            ?.firstOrNull()
            ?.text
            ?.trim()
            ?.takeUnless(::isGenericArtist)
        val album = allRuns.firstOrNull {
            val id = it.browseId.orEmpty()
            id.startsWith("MPRE") || id.startsWith("OLAK")
        }?.text?.trim()?.takeIf(String::isNotBlank)

        val durationMs = parseDuration(findDuration(row))
        val channel = findChannel(row) ?: fallbackArtist?.takeIf {
            it.contains("- Topic", ignoreCase = true) || it.contains("Official", ignoreCase = true)
        }
        runCatching { Log.i(TAG, "YT raw metadata videoId='$videoId' title='$title' artist='$fallbackArtist' channel='${channel ?: "<not provided>"}' durationMs=$durationMs") }
        return YouTubeMusicTrackSearchResult(
            identity = TrackIdentity(SourceIdentity.YOUTUBE_MUSIC, videoId),
            title = title,
            artist = fallbackArtist,
            album = album,
            durationMs = durationMs,
            artworkUrl = findThumbnail(row),
            channel = channel
        )
    }

    private fun findChannel(value: Any?): String? = when (value) {
        is Map<*, *> -> {
            val channel = value.entries.firstNotNullOfOrNull { (key, raw) ->
                if (key is String && key.lowercase() in setOf("channel", "channelname", "ownertext", "uploader")) {
                    textValue(raw)
                } else null
            }
            channel ?: value.values.firstNotNullOfOrNull(::findChannel)
        }
        is List<*> -> value.firstNotNullOfOrNull(::findChannel)
        else -> null
    }

    private fun textValue(value: Any?): String? = when (value) {
        is String -> value.takeIf(String::isNotBlank)
        is Map<*, *> -> (value["simpleText"] as? String)
            ?: (value["runs"] as? List<*>)
                ?.mapNotNull { (it as? Map<*, *>)?.get("text") as? String }
                ?.joinToString("")
                ?.takeIf(String::isNotBlank)
        else -> null
    }

    private data class TextRun(val text: String, val browseId: String?)

    private fun columnRuns(column: Any?): List<TextRun>? {
        val renderer = column.asMap()?.get("musicResponsiveListItemFlexColumnRenderer").asMap() ?: return null
        val text = renderer["text"].asMap() ?: return null
        val runs = text["runs"] as? List<*> ?: return null
        return runs.mapNotNull { raw ->
            val run = raw.asMap() ?: return@mapNotNull null
            val value = run["text"] as? String ?: return@mapNotNull null
            val browseId = run["navigationEndpoint"].asMap()
                ?.get("browseEndpoint").asMap()
                ?.get("browseId") as? String
            TextRun(value, browseId)
        }
    }

    private fun findVideoId(value: Any?): String? = when (value) {
        is Map<*, *> -> {
            val watch = value["watchEndpoint"].asMap()
            (watch?.get("videoId") as? String)
                ?: value.values.firstNotNullOfOrNull(::findVideoId)
        }
        is List<*> -> value.firstNotNullOfOrNull(::findVideoId)
        else -> null
    }

    private fun findDuration(row: Map<*, *>): String? {
        val fixedColumns = row["fixedColumns"] as? List<*> ?: return null
        return fixedColumns.firstNotNullOfOrNull { raw ->
            val renderer = raw.asMap()?.get("musicResponsiveListItemFixedColumnRenderer").asMap()
            val runs = renderer?.get("text").asMap()?.get("runs") as? List<*>
            runs?.firstNotNullOfOrNull { (it.asMap()?.get("text") as? String) }
        }
    }

    private fun findThumbnail(row: Map<*, *>): String? {
        val found = mutableListOf<String>()
        collectThumbnailUrls(row, found)
        return found.lastOrNull()
    }

    private fun collectThumbnailUrls(value: Any?, output: MutableList<String>) {
        when (value) {
            is Map<*, *> -> {
                if (value["url"] is String && (value["width"] is Number || value["height"] is Number)) {
                    output += value["url"] as String
                }
                value.values.forEach { collectThumbnailUrls(it, output) }
            }
            is List<*> -> value.forEach { collectThumbnailUrls(it, output) }
        }
    }

    private fun parseDuration(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val parts = value.split(':').mapNotNull(String::toLongOrNull)
        if (parts.size !in 2..3 || parts.size != value.count { it == ':' } + 1) return null
        val seconds = if (parts.size == 3) parts[0] * 3_600 + parts[1] * 60 + parts[2]
        else parts[0] * 60 + parts[1]
        return seconds.takeIf { it >= 0 }?.times(1_000L)
    }

    private fun isGenericArtist(value: String): Boolean = value.isBlank() || value.trim().lowercase(Locale.ROOT) in setOf(
        "song", "lagu", "single", "album", "video"
    )

    private fun Any?.asMap(): Map<*, *>? = this as? Map<*, *>
    private fun Any?.asList(): List<*> = this as? List<*> ?: emptyList<Any?>()
}
