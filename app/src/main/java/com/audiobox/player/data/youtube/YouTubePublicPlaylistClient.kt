package com.audiobox.player.data.youtube

import androidx.compose.ui.graphics.Color
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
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

data class PublicPlaylist(val title: String, val artworkUrl: String?, val songs: List<Song>)

class YouTubePublicPlaylistClient {
    suspend fun fetch(id: String): Result<PublicPlaylist> = withContext(Dispatchers.IO) {
        try {
            var page = request(JSONObject().put("browseId", "VL$id"))
            val first = parse(page)
            val songs = first.songs.toMutableList()
            val seen = mutableSetOf<String>()
            var token = continuation(page)
            while (token != null && songs.size < 200 && seen.add(token)) {
                page = request(JSONObject().put("continuation", token))
                songs += parse(page).songs
                token = continuation(page)
            }
            require(songs.isNotEmpty()) { "Playlist unavailable. Check that it is Public or Unlisted." }
            Result.success(first.copy(songs = songs.distinctBy { it.youtubeVideoId }.take(200)))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { Result.failure(IllegalStateException("Could not import playlist. Check its visibility and your connection.")) }
    }

    private fun request(body: JSONObject): JSONObject {
        val connection = (URL("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 7000; readTimeout = 10000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Origin", "https://music.youtube.com")
        }
        return try {
            body.put("context", JSONObject().put("client", JSONObject().put("clientName", "WEB_REMIX")
                .put("clientVersion", "1.${LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.BASIC_ISO_DATE)}.01.00").put("hl", "en")))
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            check(connection.responseCode in 200..299)
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }

    companion object {
        internal fun parse(json: JSONObject): PublicPlaylist {
            val songs = mutableListOf<Song>()
            var title: String? = null
            var artwork: String? = null
            fun text(value: Any?): String = when (value) {
                is String -> value
                is JSONObject -> value.optString("simpleText").ifBlank {
                    value.optJSONArray("runs")?.let { runs -> (0 until runs.length()).joinToString("") { text(runs.opt(it)) } }
                        ?: value.optString("text")
                }
                else -> ""
            }
            fun thumbnail(value: Any?): String? {
                var result: String? = null
                fun visit(node: Any?) {
                    when (node) {
                        is JSONObject -> {
                            node.optString("url").takeIf { it.startsWith("https://") }?.let { result = it }
                            node.keys().forEach { visit(node.opt(it)) }
                        }
                        is JSONArray -> for (i in 0 until node.length()) visit(node.opt(i))
                    }
                }
                visit(value); return result
            }
            fun visit(node: Any?) {
                when (node) {
                    is JSONObject -> {
                        val header = node.optJSONObject("musicDetailHeaderRenderer") ?: node.optJSONObject("musicResponsiveHeaderRenderer")
                            ?: node.optJSONObject("playlistMetadataRenderer")
                        if (header != null) {
                            text(header.opt("title")).takeIf(String::isNotBlank)?.let { title = it }
                            thumbnail(header.opt("thumbnail"))?.let { artwork = it }
                        }
                        val row = node.optJSONObject("musicResponsiveListItemRenderer") ?: node.optJSONObject("playlistVideoRenderer")
                            ?: node.optJSONObject("playlistPanelVideoRenderer")
                        if (row != null) {
                            val videoId = row.optString("videoId").ifBlank {
                                row.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
                            }.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
                            val columns = row.optJSONArray("flexColumns")
                            fun column(i: Int) = columns?.optJSONObject(i)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.opt("text")
                            val name = text(row.opt("title")).ifBlank { text(column(0)) }
                            val artist = text(row.opt("shortBylineText")).ifBlank { text(column(1)).substringBefore(" • ") }
                            val duration = text(row.opt("lengthText")).ifBlank { text(row.opt("fixedColumns").let { it as? JSONArray }?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")?.opt("text")) }
                            val seconds = duration.split(':').mapNotNull(String::toLongOrNull).takeIf { it.isNotEmpty() }?.fold(0L) { a, b -> a * 60 + b } ?: 0L
                            if (videoId != null && name.isNotBlank()) songs += Song(videoId, name, artist, "", seconds * 1000,
                                thumbnail(row.opt("thumbnail")).orEmpty(), "audiobox-youtube://track/$videoId",
                                AlbumColorPalette(Color.White, Color.LightGray, Color.Black), emptyList(),
                                source = "YOUTUBE_MUSIC", youtubeVideoId = videoId)
                            return
                        }
                        node.keys().forEach { visit(node.opt(it)) }
                    }
                    is JSONArray -> for (i in 0 until node.length()) visit(node.opt(i))
                }
            }
            visit(json)
            return PublicPlaylist(title ?: "YouTube Playlist", artwork, songs.distinctBy { it.youtubeVideoId })
        }

        private fun continuation(node: Any?): String? {
            when (node) {
                is JSONObject -> {
                    node.optJSONObject("continuationCommand")?.optString("token")?.takeIf(String::isNotBlank)?.let { return it }
                    node.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf(String::isNotBlank)?.let { return it }
                    node.keys().forEach { continuation(node.opt(it))?.let { token -> return token } }
                }
                is JSONArray -> for (i in 0 until node.length()) continuation(node.opt(i))?.let { return it }
            }
            return null
        }
    }
}
