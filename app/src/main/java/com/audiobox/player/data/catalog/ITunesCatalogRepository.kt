package com.audiobox.player.data.catalog

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.audiobox.player.model.Album
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

data class ITunesCatalogTrack(val song: Song, val artistId: Long?)
data class ITunesCatalogAlbum(val album: Album, val artistId: Long?)
data class ITunesHomeCharts(val topSongs: List<ITunesCatalogTrack>, val topAlbums: List<ITunesCatalogAlbum>)
data class ITunesMusicGenre(val id: String?, val name: String) {
    companion object {
        val HOME_GENRES = listOf(
            ITunesMusicGenre(null, "All"), ITunesMusicGenre("14", "Pop"), ITunesMusicGenre("21", "Rock"),
            ITunesMusicGenre("11", "Jazz"), ITunesMusicGenre("18", "Hip-Hop"), ITunesMusicGenre("15", "R&B"),
            ITunesMusicGenre("7", "Electronic"), ITunesMusicGenre("20", "Alternative"), ITunesMusicGenre("22", "Country")
        )
    }
}

data class ITunesArtistDetails(
    val artistId: Long,
    val artistName: String,
    val topSongs: List<Song>,
    val albums: List<Album>,
    val singles: List<Album>
)

data class ITunesAlbumDetails(val album: Album, val tracks: List<Song>)
data class CatalogSearchArtist(val id: Long, val name: String, val artworkUrl: String)
data class CatalogSearchResults(val songs: List<Song> = emptyList(), val artists: List<CatalogSearchArtist> = emptyList(), val albums: List<Album> = emptyList())
data class ITunesHomeCatalogState(val charts: ITunesHomeCharts? = null, val isLoading: Boolean = false, val error: String? = null)
data class ITunesArtistCatalogState(val details: ITunesArtistDetails? = null, val isLoading: Boolean = false, val error: String? = null)

internal data class ITunesHttpResponse(val status: Int, val body: String)
internal fun interface ITunesCatalogTransport { suspend fun get(url: String): ITunesHttpResponse }

/** iTunes catalog data only; this repository never resolves YouTube IDs or streams. */
class ITunesCatalogRepository internal constructor(
    cacheDirectory: File,
    private val transport: ITunesCatalogTransport,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    constructor(context: Context) : this(File(context.cacheDir, "itunes_catalog"), ITunesCatalogHttpTransport())

    private data class CacheEntry(val body: String, val savedAtMs: Long)
    private val memory = ConcurrentHashMap<String, CacheEntry>()
    private val diskCacheDir = cacheDirectory.apply { mkdirs() }

    fun clearCache() {
        memory.clear()
        diskCacheDir.listFiles()?.filter { it.isFile && it.extension == "json" }?.forEach { it.delete() }
    }

    suspend fun searchCatalog(query: String): CatalogSearchResults = withContext(Dispatchers.IO) {
        val normalized = query.trim()
        if (normalized.isEmpty()) return@withContext CatalogSearchResults()
        try {
            val results = listOf("song", "musicArtist", "album").map { entity -> async {
                val url = "$ITUNES_SEARCH_URL?term=${urlEncode(normalized)}&media=music&entity=$entity&limit=20"
                parseSearch(getJson("search:$entity:$normalized", url, CHART_TTL_MS))
            } }.awaitAll()
            CatalogSearchResults(results.flatMap { it.songs }, results.flatMap { it.artists }, results.flatMap { it.albums })
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { throw safeError(error) }
    }

    suspend fun homeCharts(storefront: String = DEFAULT_STOREFRONT): ITunesHomeCharts = withContext(Dispatchers.IO) {
        val store = storefront.trim().ifBlank { DEFAULT_STOREFRONT }
        try {
            val songs = getJson("charts:$store:songs", "$RSS_BASE/$store/music/most-played/10/songs.json", CHART_TTL_MS)
            val albums = getJson("charts:$store:albums", "$RSS_BASE/$store/music/most-played/10/albums.json", CHART_TTL_MS)
            parseCharts(songs, albums)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (store.equals("us", true)) throw safeError(error)
            try {
                val songs = getJson("charts:us:songs", "$RSS_BASE/us/music/most-played/10/songs.json", CHART_TTL_MS)
                val albums = getJson("charts:us:albums", "$RSS_BASE/us/music/most-played/10/albums.json", CHART_TTL_MS)
                parseCharts(songs, albums)
            } catch (fallback: Exception) {
                if (fallback is CancellationException) throw fallback
                throw safeError(fallback)
            }
        }
    }

    suspend fun genreSongs(
        genreId: String,
        storefront: String = DEFAULT_STOREFRONT,
        genreName: String = ITunesMusicGenre.HOME_GENRES.firstOrNull { it.id == genreId }?.name ?: genreId
    ): List<ITunesCatalogTrack> = withContext(Dispatchers.IO) {
        require(genreId.matches(Regex("\\d{1,6}"))) { "Genre is unavailable." }
        val store = storefront.trim().lowercase().takeIf { it.matches(Regex("[a-z]{2}")) } ?: DEFAULT_STOREFRONT
        val primary = runCatching { genreSongsForStore(store, genreId, genreName) }
        primary.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        primary.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        if (store != "us") {
            val fallback = runCatching { genreSongsForStore("us", genreId, genreName) }
            fallback.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            fallback.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
            val error = fallback.exceptionOrNull() ?: primary.exceptionOrNull()
            if (error != null) throw safeError(error as? Exception ?: ITunesCatalogException("Genre unavailable."))
        } else {
            primary.exceptionOrNull()?.let { throw safeError(it as? Exception ?: ITunesCatalogException("Genre unavailable.")) }
        }
        throw ITunesCatalogException("No tracks found for this genre. Check your connection and try again.")
    }

    private suspend fun genreSongsForStore(store: String, genreId: String, genreName: String): List<ITunesCatalogTrack> {
        val rssKey = "genre:$store:$genreId:rss"
        val rssUrl = "$LEGACY_RSS_BASE/$store/rss/topsongs/limit=25/genre=$genreId/json"
        val rss = try { getJson(rssKey, rssUrl, CHART_TTL_MS) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        rss?.let(::parseGenreSongs)?.takeIf { it.isNotEmpty() }?.let { return it }

        val searchKey = "genre:$store:$genreId:search"
        val searchUrl = "$ITUNES_SEARCH_URL?term=${urlEncode(genreName)}&media=music&entity=song&limit=25"
        return parseGenreSongs(getJson(searchKey, searchUrl, CHART_TTL_MS))
    }

    suspend fun artistDetails(artistId: Long): ITunesArtistDetails = withContext(Dispatchers.IO) {
        require(artistId > 0L) { "Artist is unavailable." }
        val artistUrl = "$LOOKUP_URL?id=$artistId&entity=song&limit=25"
        val albumUrl = "$LOOKUP_URL?id=$artistId&entity=album&limit=25"
        try {
            parseArtist(artistId, getJson("artist:$artistId:songs", artistUrl, DETAIL_TTL_MS), getJson("artist:$artistId:albums", albumUrl, DETAIL_TTL_MS))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { throw safeError(error) }
    }

    suspend fun albumDetails(collectionId: Long): ITunesAlbumDetails = withContext(Dispatchers.IO) {
        require(collectionId > 0L) { "Album is unavailable." }
        try {
            parseAlbum(getJson("album:$collectionId", "$LOOKUP_URL?id=$collectionId&entity=song", DETAIL_TTL_MS))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { throw safeError(error) }
    }

    private suspend fun getJson(key: String, url: String, ttlMs: Long): JSONObject {
        val cached = readCache(key)
        val now = clockMs()
        if (cached != null && isFresh(cached.savedAtMs, now, ttlMs)) return JSONObject(cached.body)
        return try {
            val response = transport.get(url)
            if (response.status !in 200..299) throw ITunesCatalogException("Catalog service unavailable.")
            val json = JSONObject(response.body)
            writeCache(key, CacheEntry(response.body, now))
            json
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (cached != null) JSONObject(cached.body) else throw safeError(error)
        }
    }

    private fun readCache(key: String): CacheEntry? {
        memory[key]?.let { return it }
        val file = cacheFile(key)
        if (!file.isFile) return null
        return runCatching {
            val json = JSONObject(file.readText())
            CacheEntry(json.getString("body"), json.getLong("savedAtMs")).also { memory[key] = it }
        }.getOrNull()
    }

    private fun writeCache(key: String, value: CacheEntry) {
        memory[key] = value
        runCatching {
            val file = cacheFile(key)
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(JSONObject().put("body", value.body).put("savedAtMs", value.savedAtMs).toString())
            if (!temp.renameTo(file)) { file.writeText(temp.readText()); temp.delete() }
        }
    }

    private fun cacheFile(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(diskCacheDir, "$digest.json")
    }

    private fun safeError(error: Exception): Exception =
        if (error is ITunesCatalogException) error else ITunesCatalogException("Could not load the music catalog. Check your connection and try again.")

    internal fun isFresh(savedAtMs: Long, nowMs: Long, ttlMs: Long): Boolean =
        savedAtMs > 0 && nowMs >= savedAtMs && nowMs - savedAtMs < ttlMs

    companion object {
        internal fun parseSearch(json: JSONObject): CatalogSearchResults {
            val rows = json.optJSONArray("results")?.toObjects().orEmpty()
            return CatalogSearchResults(
                songs = rows.filter { it.optString("wrapperType") == "track" && it.optString("kind") == "song" }.mapNotNull { it.toSong() }.distinctBy { it.id },
                artists = rows.filter { it.optString("wrapperType") == "artist" }.mapNotNull {
                    val id = it.optLong("artistId").takeIf { value -> value > 0 } ?: return@mapNotNull null
                    val name = it.optString("artistName").takeIf(String::isNotBlank) ?: return@mapNotNull null
                    CatalogSearchArtist(id, name, highResArtwork(it.optString("artworkUrl100")))
                }.distinctBy { it.id },
                albums = rows.filter { it.optString("wrapperType") == "collection" }.mapNotNull { it.toAlbum(it.optString("artistName"), it.optInt("trackCount")) }.distinctBy { it.id }
            )
        }
        const val DEFAULT_STOREFRONT = "id"
        const val CHART_TTL_MS = 6 * 60 * 60 * 1000L
        const val DETAIL_TTL_MS = 24 * 60 * 60 * 1000L
        private const val RSS_BASE = "https://rss.marketingtools.apple.com/api/v2"
        private const val LEGACY_RSS_BASE = "https://itunes.apple.com"
        private const val LOOKUP_URL = "https://itunes.apple.com/lookup"
        private const val ITUNES_SEARCH_URL = "https://itunes.apple.com/search"

        internal fun parseCharts(songsJson: JSONObject, albumsJson: JSONObject): ITunesHomeCharts = ITunesHomeCharts(
            topSongs = parseFeedSongs(songsJson),
            topAlbums = parseFeedAlbums(albumsJson)
        )

        internal fun parseGenreSongs(json: JSONObject): List<ITunesCatalogTrack> {
            val feed = json.optJSONObject("feed")
            val entries = feed?.optJSONArray("entry")
            if (entries != null) return entries.toObjects().mapNotNull(::parseClassicRssEntry)
            return json.optJSONArray("results")?.toObjects()
                ?.mapNotNull { row -> row.toSong()?.let { ITunesCatalogTrack(it, row.optLong("artistId", -1L).takeIf { id -> id > 0L }) } }
                ?: feed?.optJSONArray("results")?.toObjects()
                    ?.mapNotNull { row -> row.toSong()?.let { ITunesCatalogTrack(it, row.optLong("artistId", -1L).takeIf { id -> id > 0L }) } }
                ?: emptyList()
        }

        private fun parseClassicRssEntry(entry: JSONObject): ITunesCatalogTrack? {
            val idNode = entry.optJSONObject("id")
            val trackId = idNode?.optJSONObject("attributes")?.optString("im:id")
                ?.takeIf(String::isNotBlank)
                ?: entry.optString("trackId").takeIf(String::isNotBlank)
                ?: Regex("/id(\\d+)").find(idNode?.optString("label").orEmpty())?.groupValues?.getOrNull(1)
                ?: return null
            val artistNode = entry.optJSONObject("im:artist")
            val artist = artistNode?.optString("label")?.takeIf(String::isNotBlank)
                ?: entry.optString("artistName").takeIf(String::isNotBlank).orEmpty()
            val collectionName = entry.optJSONObject("im:collection")?.optJSONObject("im:name")?.optString("label")
                ?.takeIf(String::isNotBlank) ?: entry.optString("collectionName")
            val title = entry.optJSONObject("im:name")?.optString("label")?.takeIf(String::isNotBlank)
                ?: entry.optString("name").takeIf(String::isNotBlank)
                ?: entry.optJSONObject("title")?.optString("label")?.takeIf(String::isNotBlank)
                ?: entry.optString("title").takeIf(String::isNotBlank)
                ?: return null
            val images = entry.optJSONArray("im:image")
            val artwork = images?.toObjects()?.lastOrNull()?.optString("label")
                ?.takeIf(String::isNotBlank) ?: entry.optString("artworkUrl100")
            val artistAttributes = artistNode?.optJSONObject("attributes")
            val artistId = artistAttributes?.optString("im:id")?.toLongOrNull()
                ?: artistAttributes?.optString("artistId")?.toLongOrNull()
                ?: Regex("/id(\\d+)").find(artistAttributes?.optString("href").orEmpty())?.groupValues?.getOrNull(1)?.toLongOrNull()
            val durationLabel = entry.optJSONObject("im:duration")?.optString("label").orEmpty()
            val durationMs = parseDurationLabelMs(durationLabel)
            val song = Song(
                id = trackId,
                title = title,
                artist = artist,
                album = collectionName.orEmpty(),
                durationMs = durationMs,
                artworkUrl = highResArtwork(artwork.orEmpty()),
                audioUrl = "",
                colorPalette = AlbumColorPalette(Color.White, Color.LightGray, Color(0xFF0A0F1D)),
                lyrics = emptyList(),
                source = SourceIdentity.YOUTUBE_MUSIC.legacyValue,
                mimeType = "audio/*",
                itunesTrackId = trackId
            )
            return ITunesCatalogTrack(song, artistId)
        }

        private fun parseDurationLabelMs(label: String): Long {
            val parts = label.trim().split(':').mapNotNull(String::toLongOrNull)
            if (parts.isEmpty() || parts.size > 3) return 0L
            return parts.fold(0L) { total, part -> total * 60L + part }.coerceAtLeast(0L) * 1_000L
        }

        internal fun parseArtist(artistId: Long, songsJson: JSONObject, albumsJson: JSONObject): ITunesArtistDetails {
            val results = songsJson.optJSONArray("results") ?: JSONArray()
            val artist = (0 until results.length()).mapNotNull(results::optJSONObject).firstOrNull { it.optString("wrapperType") == "artist" }
            val artistName = artist?.optString("artistName")?.takeIf(String::isNotBlank)
                ?: (0 until results.length()).mapNotNull(results::optJSONObject).firstNotNullOfOrNull { it.optString("artistName").takeIf(String::isNotBlank) }.orEmpty()
            val songs = (0 until results.length()).mapNotNull(results::optJSONObject)
                .filter { it.optString("wrapperType") == "track" && it.optString("kind") == "song" }
                .mapNotNull { row -> row.toSong(artistName)?.let { ITunesCatalogTrack(it, row.optLong("artistId", -1L).takeIf { id -> id > 0L }) } }
            val albums = parseLookupAlbums(albumsJson, artistName)
            val singles = albums.filter { it.trackCount in 1..3 }
            return ITunesArtistDetails(artistId, artistName, songs.map { it.song }, albums - singles.toSet(), singles)
        }

        internal fun parseAlbum(json: JSONObject): ITunesAlbumDetails {
            val results = json.optJSONArray("results") ?: JSONArray()
            val rows = (0 until results.length()).mapNotNull(results::optJSONObject)
            val collection = rows.firstOrNull { it.optString("wrapperType") == "collection" }
                ?: rows.firstOrNull { it.has("collectionId") }
                ?: throw ITunesCatalogException("Album details are unavailable.")
            val albumName = collection.optString("collectionName")
            val artistName = collection.optString("artistName")
            val tracks = rows.filter { it.optString("wrapperType") == "track" }.sortedBy { it.optInt("trackNumber", Int.MAX_VALUE) }
                .mapNotNull { it.toSong(albumName = albumName, artistFallback = artistName) }
            val album = collection.toAlbum(artistName, tracks.size) ?: throw ITunesCatalogException("Album details are unavailable.")
            return ITunesAlbumDetails(album, tracks)
        }

        private fun parseFeedSongs(json: JSONObject): List<ITunesCatalogTrack> = json.optJSONObject("feed")?.optJSONArray("results")?.toObjects()
            ?.mapNotNull { row -> row.toSong()?.let { ITunesCatalogTrack(it, row.optLong("artistId", -1L).takeIf { id -> id > 0L }) } } ?: emptyList()

        private fun parseFeedAlbums(json: JSONObject): List<ITunesCatalogAlbum> = json.optJSONObject("feed")?.optJSONArray("results")?.toObjects()
            ?.mapNotNull { row -> row.toAlbum(row.optString("artistName"), row.optInt("trackCount", 0))?.let { ITunesCatalogAlbum(it, row.optLong("artistId", -1L).takeIf { id -> id > 0L }) } } ?: emptyList()

        private fun parseLookupAlbums(json: JSONObject, artist: String): List<Album> = (json.optJSONArray("results") ?: JSONArray()).toObjects()
            .filter { it.optString("wrapperType") == "collection" || it.has("collectionId") }
            .mapNotNull { it.toAlbum(artist, it.optInt("trackCount", 0)) }

        private fun JSONArray.toObjects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)

        private fun JSONObject.toSong(artistFallback: String = "", albumName: String = ""): Song? {
            val trackId = optLong("trackId", optLong("id", -1L)).takeIf { it > 0L }?.toString() ?: return null
            val title = optString("trackName", optString("name")).trim().takeIf(String::isNotBlank) ?: return null
            val artist = optString("artistName").trim().ifBlank { artistFallback }
            val album = albumName.ifBlank { optString("collectionName") }
            val artwork = highResArtwork(optString("artworkUrl100").ifBlank { optString("artworkUrl60") })
            return Song(
                id = trackId, title = title, artist = artist, album = album,
                durationMs = optLong("trackTimeMillis", optLong("durationInMillis", 0L)).coerceAtLeast(0L),
                artworkUrl = artwork, audioUrl = "",
                colorPalette = AlbumColorPalette(Color.White, Color.LightGray, Color(0xFF0A0F1D)),
                lyrics = emptyList(), source = SourceIdentity.YOUTUBE_MUSIC.legacyValue,
                mimeType = "audio/*", itunesTrackId = trackId,
                albumId = optLong("collectionId", -1L)
            )
        }

        private fun JSONObject.toAlbum(artistFallback: String, tracks: Int): Album? {
            val collectionId = optLong("collectionId", optLong("id", -1L)).takeIf { it > 0L }?.toString() ?: return null
            val title = optString("collectionName", optString("name")).trim().takeIf(String::isNotBlank) ?: return null
            val artist = optString("artistName").ifBlank { artistFallback }
            return Album("itunes_album_$collectionId", title, artist, tracks, highResArtwork(optString("artworkUrl100").ifBlank { optString("artworkUrl60") }), artistId = optLong("artistId", -1L).takeIf { it > 0L })
        }

        private fun highResArtwork(url: String): String = url.replace(Regex("\\d{2,4}x\\d{2,4}bb", RegexOption.IGNORE_CASE), "1200x1200bb")

        private fun urlEncode(value: String): String = URLEncoder.encode(value.trim(), Charsets.UTF_8.name())
    }
}

class ITunesCatalogException(message: String) : Exception(message)

private class ITunesCatalogHttpTransport : ITunesCatalogTransport {
    override suspend fun get(url: String): ITunesHttpResponse = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AudioBoX/2.0 (Android)")
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            ITunesHttpResponse(status, body)
        } finally { connection.disconnect() }
    }
}
