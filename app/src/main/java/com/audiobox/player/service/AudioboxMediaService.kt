package com.audiobox.player.service

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.audiobox.player.data.jellyfin.JellyfinApiClient
import com.audiobox.player.data.jellyfin.JellyfinAuthManager
import com.audiobox.player.data.jellyfin.JellyfinServerUrl
import com.audiobox.player.data.youtube.YouTubeMusicStreamResolver
import com.audiobox.player.data.youtube.ResolvedYouTubeMusicStream
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.audiobox.player.MainActivity
import com.audiobox.player.data.AppCaches
import com.audiobox.player.data.sources.SourceResolver
import com.audiobox.player.data.sources.TrackMatcher
import com.audiobox.player.data.youtube.YouTubeMusicSearchRepository
import com.audiobox.player.model.Song
import com.audiobox.player.model.AlbumColorPalette
import androidx.compose.ui.graphics.Color
import com.audiobox.player.data.sources.StreamChoiceCache
import com.audiobox.player.data.AtmospherePreset
import com.audiobox.player.player.AtmosphereAudioEngine
import androidx.media3.common.Player

/**
 * Service pemutaran audio latar belakang menggunakan AndroidX Media3 MediaSessionService.
 * Menjaga pemutaran musik tetap aktif saat aplikasi diminimalkan atau layar mati,
 * serta secara otomatis menyediakan Media Notification di system tray dan kontrol headset/Bluetooth.
 */
@UnstableApi
class AudioboxMediaService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private lateinit var atmosphere: AtmosphereAudioEngine
    private val atmospherePreferences by lazy { getSharedPreferences("audiobox_preferences", MODE_PRIVATE) }
    private val atmosphereListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == AtmospherePreset.PREFERENCE_KEY) atmosphere.setPreset(AtmospherePreset.fromStored(prefs.getString(key, null)))
    }
    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val catalogChoices = StreamChoiceCache<String>()

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val authManager = JellyfinAuthManager(this)
        val apiClient = JellyfinApiClient(authManager.deviceId)
        val upstream = DefaultDataSource.Factory(this)
        val resolvingDataSource = ResolvingDataSource.Factory(upstream) { dataSpec ->
            val uri = dataSpec.uri
            if (uri.scheme == "audiobox-itunes" || uri.scheme == "audiobox-catalog") {
                val id = uri.lastPathSegment ?: throw IOException("Catalog track unavailable.")
                val title = uri.getQueryParameter("n") ?: uri.getQueryParameter("title").orEmpty()
                val artist = uri.getQueryParameter("a") ?: uri.getQueryParameter("artist").orEmpty()
                val song = Song(id, title, artist, "", (uri.getQueryParameter("d") ?: uri.getQueryParameter("durationMs"))?.toLongOrNull() ?: 0L,
                    "", "", AlbumColorPalette(Color.White, Color.LightGray, Color.Black), emptyList(),
                    source = "YOUTUBE_MUSIC", itunesTrackId = id)
                val future = CompletableFuture<String>()
                serviceScope.launch {
                    try {
                        val videoId = catalogChoices.get(id) ?: run {
                            val candidates = YouTubeMusicSearchRepository().searchAudio(TrackMatcher.buildQuery(artist, title)).getOrThrow()
                            (SourceResolver.resolveVideoId(song, candidates) ?: throw IOException("No matching audio."))
                                .also { catalogChoices.put(id, it) }
                        }
                        future.complete(videoId)
                    } catch (error: Exception) { future.completeExceptionally(error) }
                }
                val videoId = try { future.get(20, TimeUnit.SECONDS) } catch (error: Exception) {
                    throw IOException("Could not find matching audio.", error)
                }
                return@Factory dataSpec.buildUpon().setUri(Uri.parse("audiobox-youtube://track/$videoId")).build()
                    .let { resolvedSpec ->
                        val streamFuture = CompletableFuture<ResolvedYouTubeMusicStream>()
                        serviceScope.launch {
                            try { streamFuture.complete(YouTubeMusicStreamResolver.resolve(this@AudioboxMediaService, videoId)) }
                            catch (error: Exception) { streamFuture.completeExceptionally(error) }
                        }
                        val stream = try { streamFuture.get(20, TimeUnit.SECONDS) } catch (error: Exception) {
                            throw IOException("Could not resolve this audio.", error)
                        }
                        resolvedSpec.buildUpon().setUri(Uri.parse(stream.url)).setHttpRequestHeaders(stream.headers).build()
                    }
            }
            if (uri.scheme == YOUTUBE_MEDIA_SCHEME) {
                val videoId = uri.lastPathSegment?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{6,20}")) }
                    ?: throw IOException("YouTube Music track is unavailable.")
                val stream = try {
                    val future = CompletableFuture<ResolvedYouTubeMusicStream>()
                    serviceScope.launch {
                        try {
                            val resolved = YouTubeMusicStreamResolver.resolve(this@AudioboxMediaService, videoId)
                            future.complete(resolved)
                        } catch (t: Throwable) {
                            future.completeExceptionally(t)
                        }
                    }
                    future.get(20, TimeUnit.SECONDS)
                } catch (error: Exception) {
                    val cause = (error as? ExecutionException)?.cause ?: error
                    throw IOException("Could not resolve this YouTube Music track.", cause)
                }
                return@Factory dataSpec.buildUpon()
                    .setUri(Uri.parse(stream.url))
                    .setHttpRequestHeaders(stream.headers)
                    .build()
            }
            if (uri.scheme != "audiobox-jellyfin") return@Factory dataSpec
            val itemId = uri.lastPathSegment?.takeIf { it.isNotBlank() }
                ?: throw IOException("Jellyfin audio item is unavailable.")
            val session = authManager.getSession()
                ?: throw IOException("Jellyfin session expired. Reconnect to continue playback.")
            val streamUri = android.net.Uri.parse(JellyfinServerUrl.audioStreamUrl(session.serverUrl, itemId))
            dataSpec.buildUpon()
                .setUri(streamUri)
                .setHttpRequestHeaders(apiClient.authorizationHeaders(session.accessToken))
                .build()
        }

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(AppCaches.audioFactory(this, resolvingDataSource)))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        player = exoPlayer
        atmosphere = AtmosphereAudioEngine(exoPlayer)
        atmosphere.setSession(exoPlayer.audioSessionId)
        atmospherePreferences.registerOnSharedPreferenceChangeListener(atmosphereListener)
        atmosphere.setPreset(AtmospherePreset.fromStored(atmospherePreferences.getString(AtmospherePreset.PREFERENCE_KEY, null)))
        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                atmosphere.setSession(audioSessionId)
            }
        })

        val sessionActivityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_NOW_PLAYING, true)
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            sessionActivityIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        atmospherePreferences.unregisterOnSharedPreferenceChangeListener(atmosphereListener)
        if (::atmosphere.isInitialized) atmosphere.release()
        serviceScope.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        player = null
        mediaSession = null
        AppCaches.releaseAudio()
        super.onDestroy()
    }

    private companion object {
        const val YOUTUBE_MEDIA_SCHEME = "audiobox-youtube"
    }
}
