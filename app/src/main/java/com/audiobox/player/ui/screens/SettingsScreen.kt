package com.audiobox.player.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.ExperimentalFoundationApi
import com.audiobox.player.data.AppLanguageChoice
import com.audiobox.player.data.AppThemeChoice
import com.audiobox.player.data.CacheCategory
import com.audiobox.player.data.CacheManager
import com.audiobox.player.data.CacheUsage
import com.audiobox.player.data.UserPreferences
import com.audiobox.player.model.LocalPlaylist
import com.audiobox.player.model.Song
import com.audiobox.player.ui.components.TrackContextMenu
import com.audiobox.player.ui.theme.AudioboxAccent

@Composable
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
fun SettingsScreen(
    atmospherePreset: com.audiobox.player.data.AtmospherePreset,
    onAtmospherePreset: (com.audiobox.player.data.AtmospherePreset) -> Unit,
    theme: AppThemeChoice,
    language: AppLanguageChoice,
    minimumSizeMiB: Int,
    onlineLyrics: Boolean,
    dynamicColors: Boolean,
    blurredArtwork: Boolean,
    onBlurredArtwork: (Boolean) -> Unit,
    jellyfinEnabled: Boolean,
    jellyfinStatus: String,
    jellyfinError: String?,
    playlists: List<LocalPlaylist>,
    songs: List<Song>,
    trackCount: Int,
    albumCount: Int,
    artistCount: Int,
    totalBytes: Long,
    isScanning: Boolean,
    scanError: String?,
    audioCacheLimitMb: Int = 512,
    artworkCacheLimitMb: Int = 200,
    chartStorefront: String = "id",
    autoplayRadioEnabled: Boolean = true,
    trackMatchToleranceSec: Int = 3,
    onTheme: (AppThemeChoice) -> Unit,
    onLanguage: (AppLanguageChoice) -> Unit,
    onMinimumSize: (Int) -> Unit,
    onOnlineLyrics: (Boolean) -> Unit,
    onDynamicColors: (Boolean) -> Unit,
    onJellyfinEnabled: (Boolean) -> Unit,
    onRescan: () -> Unit,
    onJellyfinSettings: () -> Unit,
    onCreatePlaylist: (String) -> Boolean,
    onRenamePlaylist: (String, String) -> Boolean,
    onDeletePlaylist: (String) -> Unit,
    onRemoveFromPlaylist: (String, Song) -> Unit,
    onPlayPlaylist: (List<Song>) -> Unit,
    onPlayNow: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (String, Song) -> Unit,
    onCreatePlaylistWithSong: (String, Song) -> Boolean,
    onClearLyricsCache: () -> Unit,
    onAudioCacheLimit: (Int) -> Unit = {},
    onArtworkCacheLimit: (Int) -> Unit = {},
    onChartStorefront: (String) -> Unit = {},
    onAutoplayRadio: (Boolean) -> Unit = {},
    onTrackMatchTolerance: (Int) -> Unit = {},
    onClearRecentlyPlayed: () -> Unit = {},
    onResetRecommendations: () -> Unit = {},
    onClearMetadataCache: () -> Unit = {}
) {
    val context = LocalContext.current
    val cacheManager = remember(context) { CacheManager(context.applicationContext) }
    var cacheUsage by remember { mutableStateOf(CacheUsage(0, 0, 0, 0)) }
    var cacheAction by remember { mutableStateOf<String?>(null) }
    var picker by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var playlistDialog by remember { mutableStateOf<String?>(null) }
    var selectedPlaylist by remember { mutableStateOf<LocalPlaylist?>(null) }
    var showAbout by remember { mutableStateOf(false) }
    val installedVersion = remember {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            "${info.versionName} ($code)"
        }.getOrDefault("Unavailable")
    }
    fun refreshCacheSizes() { cacheUsage = runCatching { cacheManager.usage() }.getOrDefault(CacheUsage(0, 0, 0, 0)) }
    LaunchedEffect(Unit) { refreshCacheSizes() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Settings", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold) }

        item {
            SettingsCard("Playback & Radio") {
                Text("Simulated Atmosphere", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                com.audiobox.player.ui.components.AtmosphereOptions(atmospherePreset, onAtmospherePreset)
                CompactSwitch("Autoplay Radio", "Add similar tracks after a single song", autoplayRadioEnabled, onAutoplayRadio)
                SettingActionRow("Match tolerance", "Duration difference allowed when finding audio", "${trackMatchToleranceSec}s ›") { picker = "tolerance" }
                SettingActionRow("Dynamic Now Playing colors", "Tint the player from album artwork", if (dynamicColors) "On ›" else "Off ›") { onDynamicColors(!dynamicColors) }
            }
        }

        item {
            SettingsCard("Storage & Cache") {
                CacheStackBar(cacheUsage)
                Text("Audio ${CacheManager.formatBytes(cacheUsage.audioBytes)}   •   Artwork ${CacheManager.formatBytes(cacheUsage.artworkBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Lyrics ${CacheManager.formatBytes(cacheUsage.lyricsBytes)}   •   Metadata ${CacheManager.formatBytes(cacheUsage.metadataBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
                SettingActionRow("Audio cache limit", "0 MB turns audio cache off", if (audioCacheLimitMb == 0) "Off ›" else "$audioCacheLimitMb MB ›") { picker = "audio" }
                SettingActionRow("Artwork cache limit", "Keep recent cover images on this device", "$artworkCacheLimitMb MB ›") { picker = "artwork" }
                SettingActionRow("Clear audio cache", "Remove cached audio files", CacheManager.formatBytes(cacheUsage.audioBytes) + " ›") { cacheAction = "audio" }
                SettingActionRow("Clear artwork cache", "Remove cached artwork files", CacheManager.formatBytes(cacheUsage.artworkBytes) + " ›") { cacheAction = "artwork" }
                SettingActionRow("Clear metadata cache", "Remove chart and recommendation cache", CacheManager.formatBytes(cacheUsage.metadataBytes) + " ›") { cacheAction = "metadata" }
                SettingActionRow("Clear all caches", "Clear audio, artwork, lyrics, and metadata", CacheManager.formatBytes(cacheUsage.totalBytes) + " ›") { cacheAction = "all" }
            }
        }

        item {
            SettingsCard("Catalog & Sources") {
                SettingActionRow("Chart storefront", "Choose the country used for charts", "${chartStorefront.uppercase()} ›") { picker = "storefront" }
                SettingActionRow("Jellyfin", "Connection: ${jellyfinStatus.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)}", "Manage ›", onJellyfinSettings)
                if (jellyfinError != null) Text(jellyfinError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                CompactSwitch("Include Jellyfin", "Show music from your Jellyfin server", jellyfinEnabled, onJellyfinEnabled)
                SettingActionRow("Local library", "$trackCount tracks • $albumCount albums • $artistCount artists", if (isScanning) "Scanning…" else "Rescan ›", onRescan)
                if (scanError != null) Text(scanError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Text("Indexed size: ${if (totalBytes > 0) "%.2f GiB".format(totalBytes / 1073741824.0) else "Unavailable"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SettingActionRow("Minimum audio size", "Filter small files from the local library", if (minimumSizeMiB == 0) "Off ›" else "$minimumSizeMiB MiB ›") { picker = "minimum" }
            }
        }

        item {
            SettingsCard("Lyrics") {
                CompactSwitch("Online lyrics", "Fetch lyrics from LRCLIB", onlineLyrics, onOnlineLyrics)
                SettingActionRow("Clear lyrics cache", "Remove saved lyric lookups", CacheManager.formatBytes(cacheUsage.lyricsBytes) + " ›") { cacheAction = "lyrics" }
            }
        }

        item {
            SettingsCard("Data & About") {
                SettingActionRow("Clear recently played", "Remove listening history", "Clear ›") { cacheAction = "recent" }
                SettingActionRow("Reset recommendations", "Remove the saved recommendation list", "Reset ›") { cacheAction = "recommendations" }
                SettingActionRow("Theme", "Choose the app appearance", "${theme.name.lowercase().replaceFirstChar(Char::uppercase)} ›") { picker = "theme" }
                CompactSwitch("Blurred Artwork", "Turn off for the Adaptive Color background", blurredArtwork, onBlurredArtwork)
                SettingActionRow("Language", "Choose the app language", when (language) { AppLanguageChoice.SYSTEM -> "System ›"; AppLanguageChoice.INDONESIAN -> "Bahasa Indonesia ›"; AppLanguageChoice.ENGLISH -> "English ›" }) { picker = "language" }
                SettingActionRow("About AudioBoX", "Version $installedVersion", "Details ›") { showAbout = true }
            }
        }

        item {
            SettingsCard("Local Playlists") {
                OutlinedButton(onClick = { text = ""; playlistDialog = "create" }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Add, null); Text("  Create playlist") }
                if (playlists.isEmpty()) Text("Your playlists will appear here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(playlists, key = { it.id }) { playlist ->
            val tracks = playlist.songIds.mapNotNull { id -> songs.find { it.id == id } }
            SettingsCard(playlist.name) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${tracks.size} tracks${if (tracks.size != playlist.songIds.size) " • ${playlist.songIds.size - tracks.size} unavailable" else ""}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = { selectedPlaylist = playlist; text = playlist.name; playlistDialog = "rename" }) { Icon(Icons.Rounded.Edit, "Rename") }
                    IconButton(onClick = { onPlayPlaylist(tracks) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Rounded.PlayArrow, "Play playlist") }
                    IconButton(onClick = { selectedPlaylist = playlist; playlistDialog = "delete" }) { Icon(Icons.Rounded.Delete, "Delete") }
                }
                tracks.forEach { song ->
                    var showTrackMenu by remember(playlist.id, song.id) { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().combinedClickable(onClick = { onPlayNow(song) }, onLongClick = { showTrackMenu = true }), verticalAlignment = Alignment.CenterVertically) {
                        Text("${song.title} • ${song.artist}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        TextButton(onClick = { onRemoveFromPlaylist(playlist.id, song) }) { Text("Remove") }
                        TrackContextMenu(song, playlists, showTrackMenu, { showTrackMenu = it }, onPlayNow, onPlayNext, onAddToQueue, onAddToPlaylist, onCreatePlaylistWithSong)
                    }
                }
            }
        }
    }

    if (picker != null) {
        val key = picker
        val options: List<Pair<String, String>> = when (key) {
            "audio" -> listOf(256 to "256 MB", 512 to "512 MB", 1024 to "1 GB", 2048 to "2 GB", 0 to "Off").map { it.first.toString() to it.second }
            "artwork" -> listOf("100" to "100 MB", "200" to "200 MB", "300" to "300 MB")
            "storefront" -> listOf("id" to "Indonesia" , "us" to "United States", "jp" to "Japan", "kr" to "South Korea")
            "tolerance" -> listOf("2" to "2 seconds", "3" to "3 seconds", "5" to "5 seconds")
            "minimum" -> listOf("0" to "Off", "1" to "1 MiB", "5" to "5 MiB", "10" to "10 MiB", "25" to "25 MiB", "50" to "50 MiB")
            "theme" -> AppThemeChoice.entries.map { it.name to it.name.lowercase().replaceFirstChar(Char::uppercase) }
            "language" -> AppLanguageChoice.entries.map { it.name to when (it) { AppLanguageChoice.SYSTEM -> "System default"; AppLanguageChoice.INDONESIAN -> "Bahasa Indonesia"; AppLanguageChoice.ENGLISH -> "English" } }
            else -> emptyList()
        }
        ModalBottomSheet(onDismissRequest = { picker = null }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                Text(when (key) { "audio" -> "Audio cache limit"; "artwork" -> "Artwork cache limit"; "storefront" -> "Chart storefront"; "tolerance" -> "Track match tolerance"; "minimum" -> "Minimum audio size"; "theme" -> "Theme"; else -> "Language" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                options.forEach { (value, label) ->
                    Text(label, Modifier.fillMaxWidth().clickable {
                        when (key) {
                            "audio" -> onAudioCacheLimit(value.toInt())
                            "artwork" -> onArtworkCacheLimit(value.toInt())
                            "storefront" -> onChartStorefront(value)
                            "tolerance" -> onTrackMatchTolerance(value.toInt())
                            "minimum" -> onMinimumSize(value.toInt())
                            "theme" -> onTheme(AppThemeChoice.valueOf(value))
                            "language" -> onLanguage(AppLanguageChoice.valueOf(value))
                        }
                        picker = null
                    }.padding(vertical = 14.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }

    if (cacheAction != null) {
        val action = cacheAction
        val title = when (action) { "all" -> "Clear all caches?"; "recent" -> "Clear recently played?"; "recommendations" -> "Reset recommendations?"; else -> "Clear ${action} cache?" }
        val message = when (action) {
            "all" -> "Cached audio, artwork, catalog metadata, recommendations, and lyrics will be removed. Your music files and settings stay unchanged."
            "recent" -> "Your recently played list will be removed."
            "recommendations" -> "The saved recommendation list will be removed. It can be rebuilt from listening activity."
            else -> "The selected cache will be removed."
        }
        AlertDialog(onDismissRequest = { cacheAction = null }, title = { Text(title) }, text = { Text(message) },
            confirmButton = { TextButton(onClick = {
                when (action) {
                    "all" -> { cacheManager.clearAll(); onClearLyricsCache(); onClearMetadataCache() }
                    "audio" -> cacheManager.clear(CacheCategory.AUDIO)
                    "artwork" -> cacheManager.clear(CacheCategory.ARTWORK)
                    "metadata" -> { cacheManager.clear(CacheCategory.METADATA); onClearMetadataCache() }
                    "lyrics" -> onClearLyricsCache()
                    "recent" -> onClearRecentlyPlayed()
                    "recommendations" -> onResetRecommendations()
                }
                refreshCacheSizes(); cacheAction = null
            }) { Text("Clear") } }, dismissButton = { TextButton(onClick = { cacheAction = null }) { Text("Cancel") } })
    }
    if (playlistDialog != null) {
        val kind = playlistDialog
        AlertDialog(onDismissRequest = { playlistDialog = null }, title = { Text(when (kind) { "create" -> "Create playlist"; "rename" -> "Rename playlist"; else -> "Delete playlist?" }) },
            text = { if (kind == "delete") Text("The playlist and its references will be removed. Audio files will not be changed.") else OutlinedTextField(text, { text = it }, label = { Text("Playlist name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { when (kind) {
                "create" -> if (onCreatePlaylist(text)) playlistDialog = null
                "rename" -> if (selectedPlaylist?.let { onRenamePlaylist(it.id, text) } == true) playlistDialog = null
                "delete" -> { selectedPlaylist?.let { onDeletePlaylist(it.id) }; playlistDialog = null }
            } }) { Text(if (kind == "delete") "Delete" else "Save") } },
            dismissButton = { TextButton(onClick = { playlistDialog = null }) { Text("Cancel") } })
    }
    if (showAbout) AlertDialog(onDismissRequest = { showAbout = false }, title = { Text("AudioBoX") }, text = { Text("Version $installedVersion\nMusic, organized around you.") }, confirmButton = { TextButton(onClick = { showAbout = false }) { Text("Done") } })
}

@Composable private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = AudioboxAccent, modifier = Modifier.padding(start = 3.dp, bottom = 3.dp))
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 10.dp), content = content, verticalArrangement = Arrangement.spacedBy(2.dp))
    }
}

@Composable private fun SettingActionRow(title: String, subtitle: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Settings, null, Modifier.size(20.dp).padding(end = 2.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun CompactSwitch(title: String, subtitle: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Settings, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Switch(checked, onCheckedChange = onChecked)
    }
}

@Composable private fun CacheStackBar(usage: CacheUsage) {
    val colors = listOf(AudioboxAccent, Color(0xFF62B8A4), Color(0xFF9B8ADE))
    val values = listOf(usage.audioBytes, usage.artworkBytes, usage.lyricsBytes + usage.metadataBytes)
    val sum = values.sum().coerceAtLeast(1L).toFloat()
    Canvas(Modifier.fillMaxWidth().height(7.dp).padding(vertical = 1.dp)) {
        var x = 0f
        values.forEachIndexed { index, value ->
            val width = size.width * value / sum
            if (width > 0f) drawRoundRect(colors[index], topLeft = androidx.compose.ui.geometry.Offset(x, 0f), size = androidx.compose.ui.geometry.Size(width, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
            x += width
        }
        if (values.sum() == 0L) drawRoundRect(Color.Gray.copy(alpha = .3f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
    }
}
