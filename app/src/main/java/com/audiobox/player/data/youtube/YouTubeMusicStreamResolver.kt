package com.audiobox.player.data.youtube

import android.content.Context
import android.util.Log
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** A short-lived, in-memory resolution result used by the Media3 service. */
data class ResolvedYouTubeMusicStream(
    val url: String,
    val bitrateKbps: Int,
    val mimeType: String,
    val headers: Map<String, String>,
    val artist: String? = null
)

/** InnerTubeX is the primary resolver; NewPipe is consulted only after its attempts fail. */
object YouTubeMusicStreamResolver {
    private data class Cached(val stream: ResolvedYouTubeMusicStream, val createdAtMs: Long)
    private data class EngineBundle(val http: HttpClient, val extractor: InnerTubeExtractor)

    private val cache = ConcurrentHashMap<String, Cached>()
    private val engineMutex = Mutex()
    @Volatile private var engineBundle: EngineBundle? = null
    @Volatile private var newPipeInitialized = false

    suspend fun resolve(context: Context, videoId: String): ResolvedYouTubeMusicStream = withContext(Dispatchers.IO) {
        require(videoId.matches(Regex("[A-Za-z0-9_-]{6,20}")))
        cache[videoId]?.takeIf { System.currentTimeMillis() - it.createdAtMs < CACHE_TTL_MS }
            ?.let { return@withContext it.stream }

        val innerTubeResult = tryInnerTubeX(context.applicationContext, videoId)
        val resolved = innerTubeResult ?: try {
            resolveWithNewPipe(videoId)
        } catch (fallbackError: Exception) {
            val cause = fallbackError.cause ?: fallbackError
            Log.w(TAG, "NewPipe fallback failed (${cause.javaClass.simpleName})")
            throw IOException("Could not resolve a playable audio format for this YouTube Music track.", fallbackError)
        }

        val now = System.currentTimeMillis()
        cache.entries.removeIf { now - it.value.createdAtMs >= CACHE_TTL_MS }
        if (cache.size >= MAX_CACHE_ENTRIES) {
            cache.entries.minByOrNull { it.value.createdAtMs }?.let { cache.remove(it.key, it.value) }
        }
        cache[videoId] = Cached(resolved, now)
        resolved
    }

    fun cachedBitrateKbps(videoId: String): Int = cache[videoId]
        ?.takeIf { System.currentTimeMillis() - it.createdAtMs < CACHE_TTL_MS }
        ?.stream?.bitrateKbps ?: 0

    fun cachedArtist(videoId: String): String? = cache[videoId]
        ?.takeIf { System.currentTimeMillis() - it.createdAtMs < CACHE_TTL_MS }
        ?.stream?.artist
        ?.trim()
        ?.replace(Regex("\\s*[-–—]\\s*(Topic|VEVO)\\s*$", RegexOption.IGNORE_CASE), "")
        ?.trim()
        ?.takeIf { value -> value.isNotBlank() && value.lowercase() !in INVALID_ARTISTS }

    private suspend fun tryInnerTubeX(context: Context, videoId: String): ResolvedYouTubeMusicStream? {
        val extractor = engine(context).extractor
        val hints = ContentHints(wantVideo = false).withStreamCapabilities(
            allowHls = false,
            allowSabr = false,
            allowBoundedRange = true
        )

        // Match BitChord's primary path: request AAC/MP4 first for ExoPlayer, then
        // ask the same InnerTubeX extractor for its best remaining direct audio format.
        for (quality in listOf(AudioQuality.MP4, AudioQuality.AUTO)) {
            val stream = try {
                extractor.extract(videoId = videoId, hints = hints, audioQuality = quality)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "InnerTubeX ${quality.name} attempt failed (${error.javaClass.simpleName})")
                null
            } ?: continue

            val mimeType = stream.mimeType.orEmpty()
            val url = stream.audioUrl
            if (stream.sabrBootstrap == null && url.startsWith("https://") && isSupportedAudioMime(mimeType)) {
                return ResolvedYouTubeMusicStream(
                    url = url,
                    bitrateKbps = ((stream.bitrate ?: 0) / 1000).coerceAtLeast(0),
                    mimeType = mimeTypeWithCodecs(mimeType, stream.codecs),
                    headers = stream.headers,
                    artist = stream.mediaMetadata?.author?.takeIf(String::isNotBlank)
                )
            }
            Log.w(TAG, "InnerTubeX ${quality.name} returned no supported progressive audio format")
        }
        return null
    }

    private suspend fun engine(context: Context): EngineBundle {
        engineBundle?.let { return it }
        return engineMutex.withLock {
            engineBundle?.let { return@withLock it }

            val http = HttpClient(OkHttp) {
                install(ContentNegotiation) {
                    json(Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true })
                }
                install(HttpTimeout) {
                    requestTimeoutMillis = 30_000
                    connectTimeoutMillis = 15_000
                    socketTimeoutMillis = 20_000
                }
                expectSuccess = false
            }
            val innerTube = InnerTube(http)
            val configStore = RemotePlayerConfigStore(
                httpClient = http,
                repository = AndroidPlayerConfigRepository(context)
            )
            val cipherService = YouTubeCipherService(http, configStore)
            val extractor = InnerTubeExtractor(
                configParser = YtConfigParserImpl(http, innerTube, configStore),
                cipherService = cipherService,
                innerTube = innerTube
            )
            EngineBundle(http, extractor).also { engineBundle = it }
        }
    }

    private fun resolveWithNewPipe(videoId: String): ResolvedYouTubeMusicStream {
        initializeNewPipe()
        val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$videoId")
        extractor.fetchPage()
        val streams = extractor.audioStreams.filter { stream ->
            !stream.content.isNullOrBlank() && stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP
        }
        val selected = selectPlayableAudio(streams)
            ?: throw IOException("No progressive audio format is available.")
        return ResolvedYouTubeMusicStream(
            url = selected.content,
            bitrateKbps = selected.averageBitrate.coerceAtLeast(0),
            mimeType = selected.format?.mimeType.orEmpty(),
            headers = MEDIA_HEADERS
        )
    }

    private fun initializeNewPipe() {
        if (newPipeInitialized) return
        synchronized(this) {
            if (newPipeInitialized) return
            NewPipe.init(AudioBoxDownloader())
            newPipeInitialized = true
        }
    }

    private fun selectPlayableAudio(streams: List<AudioStream>): AudioStream? {
        val aac = streams.filter { it.format == MediaFormat.M4A }
            .maxByOrNull { it.averageBitrate }
        if (aac != null) return aac
        return streams.filter { it.format == MediaFormat.WEBMA_OPUS }
            .maxByOrNull { it.averageBitrate }
            ?: streams.maxByOrNull { it.averageBitrate }
    }

    private class AudioBoxDownloader : Downloader() {
        override fun execute(request: Request): Response {
            val connection = (URL(request.url()).openConnection() as HttpURLConnection).apply {
                requestMethod = request.httpMethod()
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                request.headers().forEach { (name, values) -> values.forEach { setRequestProperty(name, it) } }
                if (request.headers().keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                request.dataToSend()?.let { body ->
                    doOutput = true
                    outputStream.use { it.write(body) }
                }
            }
            try {
                val status = connection.responseCode
                val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                val headers = connection.headerFields.entries
                    .filter { it.key != null }
                    .associate { it.key!! to it.value.orEmpty() }
                return Response(status, connection.responseMessage.orEmpty(), headers, body, connection.url.toString())
            } finally {
                connection.disconnect()
            }
        }
    }

    private class AndroidPlayerConfigRepository(context: Context) : PlayerConfigRepository {
        private val preferences = context.getSharedPreferences("innertubex_player_config", Context.MODE_PRIVATE)

        override val enabled: Boolean = true
        override val sourceUrl: String = PLAYER_CONFIG_URL
        override val defaultSourceUrl: String = PLAYER_CONFIG_URL
        override var cachedJson: String
            get() = preferences.getString("json", "").orEmpty()
            set(value) { preferences.edit().putString("json", value).apply() }
        override var cachedAtMs: Long
            get() = preferences.getLong("cached_at_ms", 0L)
            set(value) { preferences.edit().putLong("cached_at_ms", value).apply() }
        override var cachedSourceUrl: String
            get() = preferences.getString("source_url", "").orEmpty()
            set(value) { preferences.edit().putString("source_url", value).apply() }
        override var cachedEtag: String
            get() = preferences.getString("etag", "").orEmpty()
            set(value) { preferences.edit().putString("etag", value).apply() }
    }

    private fun mimeTypeWithCodecs(mimeType: String, codecs: String?): String =
        codecs?.takeIf { it.isNotBlank() }?.let { "$mimeType; codecs=\"$it\"" } ?: mimeType

    private fun isSupportedAudioMime(mimeType: String): Boolean =
        mimeType.startsWith("audio/mp4", ignoreCase = true) || mimeType.startsWith("audio/webm", ignoreCase = true)

    private val MEDIA_HEADERS = mapOf(
        "User-Agent" to USER_AGENT,
        "Referer" to "https://www.youtube.com/"
    )

    private const val TAG = "AudioBoxYtmResolver"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private const val MAX_CACHE_ENTRIES = 32
    private const val PLAYER_CONFIG_URL = "https://raw.githubusercontent.com/ZemerTeam/zemer-cipher/master/library/src/main/assets/player_configs.json"
    private val INVALID_ARTISTS = setOf("song", "lagu", "single", "album", "video", "unknown artist")
}
