package com.audiobox.player.player

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.audiobox.player.data.db.ListeningStats
import com.audiobox.player.data.db.RecentlyPlayedTrack
import com.audiobox.player.data.sources.TrackMatcher
import com.audiobox.player.data.youtube.YouTubeMusicRadioClient
import com.audiobox.player.data.youtube.YouTubeMusicSearchRepository
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.ln

object RecommendationScorer {
    fun rank(stats: List<ListeningStats>, nowMs: Long): List<ListeningStats> = stats
        .asSequence()
        .filter { it.title.isNotBlank() && it.artist.isNotBlank() }
        .filterNot { it.skipCount >= 2 && it.skipCount > it.completeCount }
        .sortedByDescending { score(it, nowMs) }
        .toList()

    fun score(stat: ListeningStats, nowMs: Long): Double {
        val recent = nowMs - stat.lastPlayedAtMs in 0..SEVEN_DAYS_MS
        val positive = stat.playCount * 2.0 + stat.completeCount * 7.0 + ln(1.0 + stat.totalListenMs.coerceAtLeast(0L))
        val penalty = stat.skipCount * 5.0
        return (positive - penalty + if (recent) 12.0 else 0.0).coerceAtLeast(0.0)
    }

    fun pickDiverseSeeds(stats: List<ListeningStats>, nowMs: Long, maxSeeds: Int = 3): List<ListeningStats> {
        val ranked = rank(stats, nowMs)
        val selected = mutableListOf<ListeningStats>()
        val usedArtists = mutableSetOf<String>()
        for (stat in ranked) {
            if (selected.size >= maxSeeds.coerceIn(0, 3)) break
            val normalized = TrackMatcher.normalizeArtist(stat.artist)
            if (normalized.isNotBlank() && !usedArtists.add(normalized)) continue
            selected += stat
        }
        if (selected.size < 2) return emptyList()
        return selected
    }

    fun deduplicate(
        candidates: List<Song>,
        seeds: List<ListeningStats>,
        recent: List<RecentlyPlayedTrack>,
        limit: Int = 24
    ): List<Song> {
        val ids = mutableSetOf<String>()
        val fingerprints = mutableSetOf<Pair<String, String>>()
        fun add(title: String, artist: String): Pair<String, String> =
            TrackMatcher.normalizeTitle(title) to TrackMatcher.normalizeArtist(artist)
        seeds.forEach { stat ->
            stat.youtubeVideoId?.let(ids::add)
            fingerprints += add(stat.title, stat.artist)
        }
        recent.take(15).forEach { track ->
            track.youtubeVideoId?.let(ids::add)
            fingerprints += add(track.title, track.artist)
        }
        val output = mutableListOf<Song>()
        for (song in candidates) {
            if (output.size >= limit.coerceAtLeast(0)) break
            val videoId = song.youtubeVideoId ?: song.trackIdentity.providerTrackId
            val fingerprint = add(song.title, song.artist)
            if (videoId.isNotBlank() && !ids.add(videoId)) continue
            if (fingerprint.first.isNotBlank() && fingerprint.second.isNotBlank() && !fingerprints.add(fingerprint)) continue
            output += song
        }
        return output
    }

    private const val SEVEN_DAYS_MS = 7L * 24 * 60 * 60 * 1000
}

/** Uses listening history to seed RadioEngine and keeps a small 4-hour cache for Home. */
class RecommendationEngine(
    context: Context,
    private val radioEngine: RadioEngine = RadioEngine(YouTubeMusicRadioClient(), YouTubeMusicSearchRepository()),
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private val cacheFile = File(context.cacheDir, "audiobox_recommendations.json")
    private var memoryCache: Cache? = null

    fun cachedRecommendations(): List<Song> = readCache()?.songs.orEmpty()

    @Synchronized
    fun resetCache() {
        memoryCache = null
        cacheFile.delete()
    }

    suspend fun recommendations(
        stats: List<ListeningStats>,
        recent: List<RecentlyPlayedTrack>
    ): List<Song> {
        val cached = readCache()
        if (cached != null && nowMs() - cached.savedAtMs < CACHE_TTL_MS) return cached.songs
        val seeds = RecommendationScorer.pickDiverseSeeds(stats, nowMs())
        if (seeds.size < 2) return cached?.songs.orEmpty()
        return try {
            val seedSongs = seeds.map(::seedSong)
            val candidates = mutableListOf<Song>()
            for (seed in seedSongs) {
                val related = radioEngine.suggestions(seed, emptyList(), recent).getOrNull().orEmpty()
                candidates += related
            }
            val fresh = RecommendationScorer.deduplicate(candidates, seeds, recent)
            if (fresh.isNotEmpty()) writeCache(fresh)
            fresh.ifEmpty { cached?.songs.orEmpty() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            cached?.songs.orEmpty()
        }
    }

    private fun seedSong(stat: ListeningStats) = Song(
        id = stat.itunesTrackId ?: stat.providerTrackId,
        title = stat.title,
        artist = stat.artist,
        album = "",
        durationMs = stat.durationMs,
        artworkUrl = stat.artworkUrl,
        audioUrl = stat.youtubeVideoId?.let { "audiobox-youtube://track/$it" }.orEmpty(),
        colorPalette = AlbumColorPalette(Color.White, Color.LightGray, Color(0xFF0A0F1D)),
        lyrics = emptyList(),
        source = stat.source,
        itunesTrackId = stat.itunesTrackId,
        youtubeVideoId = stat.youtubeVideoId
    )

    @Synchronized
    private fun readCache(): Cache? {
        memoryCache?.let { return it }
        val parsed = runCatching {
            val json = JSONObject(cacheFile.readText())
            val songs = json.optJSONArray("songs") ?: JSONArray()
            Cache(json.optLong("savedAtMs"), (0 until songs.length()).mapNotNull { index -> songFromJson(songs.optJSONObject(index)) })
        }.getOrNull()
        memoryCache = parsed
        return parsed
    }

    @Synchronized
    private fun writeCache(songs: List<Song>) {
        val json = JSONObject().put("savedAtMs", nowMs()).put("songs", JSONArray().apply {
            songs.forEach { song ->
                put(JSONObject().put("id", song.id).put("title", song.title).put("artist", song.artist)
                    .put("album", song.album).put("durationMs", song.durationMs).put("artworkUrl", song.artworkUrl)
                    .put("source", song.source).put("itunesTrackId", song.itunesTrackId).put("youtubeVideoId", song.youtubeVideoId))
            }
        })
        runCatching { cacheFile.writeText(json.toString()) }
        memoryCache = Cache(nowMs(), songs)
    }

    private fun songFromJson(json: JSONObject?): Song? {
        json ?: return null
        val id = json.optString("id").takeIf(String::isNotBlank) ?: return null
        val youtubeId = json.optString("youtubeVideoId").takeIf(String::isNotBlank)
        val itunesId = json.optString("itunesTrackId").takeIf(String::isNotBlank)
        return Song(id, json.optString("title"), json.optString("artist"), json.optString("album"), json.optLong("durationMs"),
            json.optString("artworkUrl"), youtubeId?.let { "audiobox-youtube://track/$it" }.orEmpty(),
            AlbumColorPalette(Color.White, Color.LightGray, Color(0xFF0A0F1D)), emptyList(),
            source = "YOUTUBE_MUSIC", itunesTrackId = itunesId, youtubeVideoId = youtubeId)
    }

    private data class Cache(val savedAtMs: Long, val songs: List<Song>)

    companion object { const val CACHE_TTL_MS = 4L * 60 * 60 * 1000 }
}
