package com.audiobox.player.data.youtube

import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.model.TrackIdentity
import com.audiobox.player.model.YouTubeMusicTrackSearchResult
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

internal data class RadioNextResponse(val status: Int, val body: String)
internal fun interface RadioNextTransport { suspend fun post(videoId: String, playlistId: String): RadioNextResponse }

/** Unauthenticated WEB_REMIX related-song lookup. It only returns metadata, never streams. */
class YouTubeMusicRadioClient internal constructor(private val transport: RadioNextTransport) {
    constructor() : this(InnerTubeRadioNextTransport())

    suspend fun related(videoId: String): Result<List<YouTubeMusicTrackSearchResult>> {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{6,20}"))) return Result.failure(RadioUnavailableException())
        return try {
            val response = transport.post(videoId, "RDAMVM$videoId")
            if (response.status !in 200..299) return Result.failure(RadioUnavailableException())
            Result.success(parseResponse(response.body))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.failure(RadioUnavailableException())
        }
    }

    companion object {
        internal fun parseResponse(raw: String): List<YouTubeMusicTrackSearchResult> = runCatching {
            val output = mutableListOf<YouTubeMusicTrackSearchResult>()
            collectRows(JSONObject(raw), output)
            output.distinctBy { it.identity.providerTrackId }
        }.getOrDefault(emptyList())

        private fun collectRows(value: Any?, output: MutableList<YouTubeMusicTrackSearchResult>) {
            when (value) {
                is JSONObject -> {
                    val row = value.optJSONObject("playlistPanelVideoRenderer")
                    if (row != null) {
                        parseTrack(row)?.let(output::add)
                        return
                    }
                    val keys = value.keys()
                    while (keys.hasNext()) collectRows(value.opt(keys.next()), output)
                }
                is JSONArray -> for (index in 0 until value.length()) collectRows(value.opt(index), output)
            }
        }

        private fun parseTrack(row: JSONObject): YouTubeMusicTrackSearchResult? {
            val id = row.optString("videoId").takeIf { it.matches(Regex("[A-Za-z0-9_-]{6,20}")) } ?: return null
            val title = extractText(row.opt("title")).trim().takeIf(String::isNotBlank) ?: return null
            val artist = sequenceOf("longBylineText", "shortBylineText")
                .mapNotNull { key -> extractText(row.opt(key)).substringBefore("•").trim().takeIf(String::isNotBlank) }
                .firstOrNull()
            val duration = sequenceOf("lengthText", "lengthSeconds")
                .mapNotNull { key ->
                    val raw = row.opt(key)
                    if (raw is Number) raw.toLongOrNullSafe() else parseDuration(extractText(raw))
                }.firstOrNull()
            val artwork = findThumbnail(row)
            return YouTubeMusicTrackSearchResult(
                identity = TrackIdentity(SourceIdentity.YOUTUBE_MUSIC, id),
                title = title,
                artist = artist,
                album = null,
                durationMs = duration,
                artworkUrl = artwork
            )
        }

        private fun extractText(value: Any?): String = when (value) {
            is String -> value
            is JSONObject -> value.optString("simpleText").takeIf(String::isNotBlank)
                ?: value.optString("text").takeIf(String::isNotBlank)
                ?: value.optJSONArray("runs")?.let { runs -> (0 until runs.length()).joinToString("") { extractText(runs.opt(it)) } }.orEmpty()
            is JSONArray -> (0 until value.length()).joinToString("") { extractText(value.opt(it)) }
            else -> ""
        }

        private fun findThumbnail(value: Any?): String? {
            val urls = mutableListOf<String>()
            collectUrls(value, urls)
            return urls.lastOrNull()
        }

        private fun collectUrls(value: Any?, output: MutableList<String>) {
            when (value) {
                is JSONObject -> {
                    value.optString("url").takeIf { it.startsWith("https://") }?.let(output::add)
                    val keys = value.keys()
                    while (keys.hasNext()) collectUrls(value.opt(keys.next()), output)
                }
                is JSONArray -> for (index in 0 until value.length()) collectUrls(value.opt(index), output)
            }
        }

        private fun parseDuration(text: String): Long? {
            val parts = text.trim().split(':').mapNotNull(String::toLongOrNull)
            if (parts.isEmpty() || parts.size > 3) return null
            val seconds = parts.fold(0L) { acc, part -> acc * 60 + part }
            return seconds.takeIf { it > 0L }?.times(1_000L)
        }

        private fun Number.toLongOrNullSafe(): Long? = toLong().takeIf { it > 0L }?.times(1_000L)
    }
}

class RadioUnavailableException : Exception("Radio suggestions are temporarily unavailable.")

private class InnerTubeRadioNextTransport : RadioNextTransport {
    override suspend fun post(videoId: String, playlistId: String): RadioNextResponse = withContext(Dispatchers.IO) {
        val connection = (URL(NEXT_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 7_000
            readTimeout = 9_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Origin", MUSIC_ORIGIN)
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val payload = JSONObject()
                .put("context", JSONObject().put("client", JSONObject()
                    .put("clientName", "WEB_REMIX")
                    .put("clientVersion", "1.${LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.BASIC_ISO_DATE)}.01.00")
                    .put("hl", "en").put("gl", "US")))
                .put("videoId", videoId)
                .put("playlistId", playlistId)
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            RadioNextResponse(status, body)
        } finally { connection.disconnect() }
    }

    private companion object {
        const val MUSIC_ORIGIN = "https://music.youtube.com"
        const val NEXT_URL = "$MUSIC_ORIGIN/youtubei/v1/next?prettyPrint=false"
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
