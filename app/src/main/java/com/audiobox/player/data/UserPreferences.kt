package com.audiobox.player.data

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.audiobox.player.model.LocalPlaylist
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppThemeChoice { SYSTEM, LIGHT, DARK }
enum class AppLanguageChoice { SYSTEM, INDONESIAN, ENGLISH }
enum class AtmospherePreset(val label: String, val description: String) {
    OFF("Off", "Bypass audio effects"),
    CONCERT_HALL("Concert Hall", "Spacious concert hall ambience"),
    TUBE_AMP("Tube Amp", "Warm tone with gentle dynamics"),
    INTIMATE_STUDIO("Intimate Studio", "Subtle small-room ambience");

    companion object {
        const val PREFERENCE_KEY = "atmosphere_preset"
        fun fromStored(value: String?): AtmospherePreset = entries.firstOrNull { it.name == value } ?: OFF
    }
}

/** Small persistent preference store matching the app's existing SharedPreferences use. */
class UserPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("audiobox_preferences", Context.MODE_PRIVATE)
    private val legacySearchHistory = SearchHistory(context.applicationContext)
    val theme = MutableStateFlow(enumValue(prefs.getString("theme", null), AppThemeChoice.SYSTEM))
    val language = MutableStateFlow(enumValue(prefs.getString("language", null), AppLanguageChoice.SYSTEM))
    val minimumSizeMiB = MutableStateFlow(
        prefs.getInt("minimum_size_mib", AudioFileSizeFilter.DEFAULT_MINIMUM_MIB).coerceAtLeast(0)
    )
    val onlineLyrics = MutableStateFlow(prefs.getBoolean("online_lyrics", true))
    val blurredArtwork = MutableStateFlow(prefs.getBoolean("blurred_artwork", true))
    val dynamicColors = MutableStateFlow(prefs.getBoolean("dynamic_colors", true))
    val atmospherePreset = MutableStateFlow(AtmospherePreset.fromStored(prefs.getString(AtmospherePreset.PREFERENCE_KEY, null)))
    val jellyfinEnabled = MutableStateFlow(prefs.getBoolean("jellyfin_enabled", true))
    val audioCacheLimitMb = MutableStateFlow(prefs.getInt("audio_cache_limit_mb", 512).takeIf { it in AUDIO_CACHE_LIMITS_MB } ?: 512)
    val artworkCacheLimitMb = MutableStateFlow(prefs.getInt("artwork_cache_limit_mb", 200).takeIf { it in ARTWORK_CACHE_LIMITS_MB } ?: 200)
    val chartStorefront = MutableStateFlow(prefs.getString("chart_storefront", "id")?.takeIf { it in STOREFRONTS } ?: "id")
    val autoplayRadioEnabled = MutableStateFlow(prefs.getBoolean("autoplay_radio_enabled", true))
    val trackMatchToleranceSec = MutableStateFlow(prefs.getInt("track_match_tolerance_sec", 3).takeIf { it in MATCH_TOLERANCE_SECONDS } ?: 3)
    val playlists = MutableStateFlow(readPlaylists())
    val searchHistory = MutableStateFlow(readSearchHistory())

    fun setSearchHistory(history: List<String>) {
        val clean = history.asReversed().fold(emptyList<String>()) { acc, query -> SearchHistoryPolicy.add(acc, query) }
        searchHistory.value = clean
        prefs.edit().putString("search_history", JSONArray(clean).toString()).apply()
    }

    private fun readSearchHistory(): List<String> = runCatching {
        val stored = prefs.getString("search_history", null)
        if (stored == null) legacySearchHistory.read().also {
            prefs.edit().putString("search_history", JSONArray(it).toString()).apply()
        } else {
            val array = JSONArray(stored)
            (0 until array.length()).map { array.getString(it) }
        }
    }.getOrDefault(emptyList())

    fun setTheme(value: AppThemeChoice) { theme.value = value; prefs.edit().putString("theme", value.name).apply() }
    fun setLanguage(value: AppLanguageChoice) { language.value = value; prefs.edit().putString("language", value.name).apply() }
    fun setMinimumSizeMiB(value: Int) { minimumSizeMiB.value = value.coerceAtLeast(0); prefs.edit().putInt("minimum_size_mib", minimumSizeMiB.value).apply() }
    fun setOnlineLyrics(value: Boolean) { onlineLyrics.value = value; prefs.edit().putBoolean("online_lyrics", value).apply() }
    fun setBlurredArtwork(value: Boolean) { blurredArtwork.value = value; prefs.edit().putBoolean("blurred_artwork", value).apply() }
    fun setDynamicColors(value: Boolean) { dynamicColors.value = value; prefs.edit().putBoolean("dynamic_colors", value).apply() }
    fun setAtmospherePreset(value: AtmospherePreset) {
        atmospherePreset.value = value
        prefs.edit().putString(AtmospherePreset.PREFERENCE_KEY, value.name).apply()
    }
    fun setJellyfinEnabled(value: Boolean) { jellyfinEnabled.value = value; prefs.edit().putBoolean("jellyfin_enabled", value).apply() }
    fun setAudioCacheLimitMb(value: Int) { require(value in AUDIO_CACHE_LIMITS_MB); audioCacheLimitMb.value = value; prefs.edit().putInt("audio_cache_limit_mb", value).apply() }
    fun setArtworkCacheLimitMb(value: Int) { require(value in ARTWORK_CACHE_LIMITS_MB); artworkCacheLimitMb.value = value; prefs.edit().putInt("artwork_cache_limit_mb", value).apply() }
    fun setChartStorefront(value: String) { require(value in STOREFRONTS); chartStorefront.value = value; prefs.edit().putString("chart_storefront", value).apply() }
    fun setAutoplayRadioEnabled(value: Boolean) { autoplayRadioEnabled.value = value; prefs.edit().putBoolean("autoplay_radio_enabled", value).apply() }
    fun setTrackMatchToleranceSec(value: Int) { require(value in MATCH_TOLERANCE_SECONDS); trackMatchToleranceSec.value = value; prefs.edit().putInt("track_match_tolerance_sec", value).apply() }

    fun createPlaylist(name: String, initialSongId: String? = null): Boolean {
        val current = playlists.value
        val created = LocalPlaylistOperations.create(current, name, java.util.UUID.randomUUID().toString()) ?: return false
        val entry = created.last().let { it.copy(songIds = listOfNotNull(initialSongId)) }
        savePlaylists(created.dropLast(1) + entry)
        return true
    }
    fun renamePlaylist(id: String, name: String): Boolean {
        val renamed = LocalPlaylistOperations.rename(playlists.value, id, name) ?: return false
        savePlaylists(renamed)
        return true
    }
    fun deletePlaylist(id: String) = savePlaylists(LocalPlaylistOperations.delete(playlists.value, id))
    fun addSong(playlistId: String, songId: String) = savePlaylists(
        LocalPlaylistOperations.addSong(playlists.value, playlistId, songId)
    )
    fun removeSong(playlistId: String, songId: String) = savePlaylists(
        LocalPlaylistOperations.removeSong(playlists.value, playlistId, songId)
    )
    fun clearLyricsCache(context: Context) {
        context.cacheDir.resolve("lyrics_cache").listFiles()?.forEach { it.delete() }
    }

    private fun savePlaylists(value: List<LocalPlaylist>) {
        playlists.value = value
        val array = JSONArray()
        value.forEach { playlist -> array.put(JSONObject().put("id", playlist.id).put("name", playlist.name).put("songs", JSONArray(playlist.songIds))) }
        prefs.edit().putString("local_playlists", array.toString()).apply()
    }
    private fun readPlaylists(): List<LocalPlaylist> = runCatching {
        val array = JSONArray(prefs.getString("local_playlists", "[]"))
        (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            val songs = item.optJSONArray("songs") ?: JSONArray()
            LocalPlaylist(item.getString("id"), item.getString("name"), (0 until songs.length()).map(songs::getString))
        }
    }.getOrDefault(emptyList())

    private inline fun <reified T : Enum<T>> enumValue(value: String?, default: T) =
        runCatching { value?.let { enumValueOf<T>(it) } ?: default }.getOrDefault(default)

    companion object {
        val AUDIO_CACHE_LIMITS_MB = setOf(0, 256, 512, 1024, 2048)
        val ARTWORK_CACHE_LIMITS_MB = setOf(100, 200, 300)
        val STOREFRONTS = setOf("id", "us", "jp", "kr")
        val MATCH_TOLERANCE_SECONDS = setOf(2, 3, 5)
    }
}
