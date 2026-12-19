package com.audiobox.player.ui.screens

import androidx.compose.foundation.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.audiobox.player.data.UserPreferences
import com.audiobox.player.data.SearchHistoryPolicy
import com.audiobox.player.data.catalog.*
import com.audiobox.player.model.*
import com.audiobox.player.ui.components.formatDuration
import com.audiobox.player.ui.components.TrackContextMenu
import com.audiobox.player.ui.components.jellyfinArtworkRequest
import com.audiobox.player.ui.theme.AudioboxAccent

private enum class SearchFilter(val label: String) { ALL("All"), SONGS("Songs"), ARTISTS("Artists"), ALBUMS("Albums") }

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun SearchScreen(
    allSongs: List<Song>,
    jellyfinSongs: List<Song> = emptyList(),
    itunesResults: List<Song> = emptyList(),
    catalogResults: CatalogSearchResults = CatalogSearchResults(),
    youtubeFallbackResults: List<YouTubeMusicTrackSearchResult> = emptyList(),
    isOnlineLoading: Boolean = false,
    isFindingOnlineAudio: Boolean = false,
    onlineError: String? = null,
    onlinePlaybackMessage: String? = null,
    onlineDidSearch: Boolean = false,
    showYouTubeFallback: Boolean = false,
    discoverySearchRequestId: Int = 0,
    discoverySearchQuery: String = "",
    onOnlineQueryChanged: (String) -> Unit = {},
    onGenre: (ITunesMusicGenre) -> Unit = {},
    onArtist: (Long?, String) -> Unit = { _, _ -> },
    onAlbum: (Album) -> Unit = {},
    onItunesTrackClick: (Song) -> Unit = {},
    onSearchYouTubeFallback: (String) -> Unit = {},
    onYouTubeFallbackTrackClick: (YouTubeMusicTrackSearchResult) -> Unit = {},
    onSongClick: (Song) -> Unit,
    playlists: List<LocalPlaylist> = emptyList(),
    onPlayNext: (Song) -> Unit = {},
    onAddToQueue: (Song) -> Unit = {},
    onAddToPlaylist: (String, Song) -> Unit = { _, _ -> },
    onCreatePlaylist: (String, Song) -> Boolean = { _, _ -> false },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val preferences = remember(context) { UserPreferences(context.applicationContext) }
    var history by remember { mutableStateOf(preferences.searchHistory.value) }
    var query by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf<ITunesMusicGenre?>(null) }
    var filter by remember { mutableStateOf(SearchFilter.ALL) }
    var localSource by remember { mutableStateOf<SourceIdentity?>(null) }
    val focus = LocalFocusManager.current
    fun saveQuery(value: String) { preferences.setSearchHistory(SearchHistoryPolicy.add(history, value)); history = preferences.searchHistory.value }
    fun updateHistory(value: List<String>) { preferences.setSearchHistory(value); history = preferences.searchHistory.value }
    fun changeQuery(value: String) { query = value; genre = null; filter = SearchFilter.ALL }
    LaunchedEffect(discoverySearchRequestId) {
        if (discoverySearchRequestId > 0) { localSource = null; changeQuery(discoverySearchQuery) }
    }
    LaunchedEffect(query, genre, localSource) {
        if (localSource == null && genre != null) onGenre(genre!!)
        else onOnlineQueryChanged(if (localSource == null) query else "")
    }
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(12.dp))
        Text("Search", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(54.dp).clip(CircleShape).background(colors.surfaceContainerHigh).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, "Search", tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query, onValueChange = { localSource = null; changeQuery(it) },
                modifier = Modifier.weight(1f), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { saveQuery(query); focus.clearFocus() }),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(AudioboxAccent),
                decorationBox = { inner -> Box { if (query.isEmpty()) Text("Artists, songs, albums", color = colors.onSurfaceVariant); inner() } }
            )
            if (query.isNotEmpty() || genre != null) IconButton(onClick = { changeQuery(""); focus.clearFocus() }) { Icon(Icons.Rounded.Close, "Clear search") }
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(null to "Online", SourceIdentity.LOCAL to "On Device", SourceIdentity.JELLYFIN to "Jellyfin")) { (source, label) ->
                FilterChip(selected = localSource == source, onClick = { localSource = source; genre = null; filter = SearchFilter.ALL }, label = { Text(label) })
            }
        }
        if (query.isNotBlank() || genre != null) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SearchFilter.entries) { item ->
                    FilterChip(selected = filter == item, onClick = { filter = item }, label = { Text(item.label) })
                }
            }
        }
        if (!onlinePlaybackMessage.isNullOrBlank() && localSource == null) Text(onlinePlaybackMessage, style = MaterialTheme.typography.bodySmall)
        val scrolling = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(scrolling.isScrollInProgress) { if (scrolling.isScrollInProgress) focus.clearFocus() }
        LazyColumn(state = scrolling, contentPadding = PaddingValues(top = 12.dp, bottom = 140.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (query.isBlank() && genre == null && localSource == null) {
                if (history.isNotEmpty()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Recent Searches", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { updateHistory(emptyList()) }) { Text("Clear") }
                        }
                    }
                    items(history, key = { it.lowercase() }) { recent ->
                        Row(Modifier.fillMaxWidth().clickable { changeQuery(recent) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.History, null, tint = colors.onSurfaceVariant)
                            Text(recent, Modifier.weight(1f).padding(start = 12.dp))
                            IconButton(onClick = { updateHistory(SearchHistoryPolicy.remove(history, recent)) }) { Icon(Icons.Rounded.Close, "Remove search") }
                        }
                    }
                }
                item { SearchHeading("Browse Genres") }
                val genres = ITunesMusicGenre.HOME_GENRES.filter { it.name in listOf("Pop", "Rock", "Jazz", "Hip-Hop", "R&B", "Electronic", "Alternative") }
                items(genres.chunked(2)) { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { item ->
                            val tint = genreColors[genres.indexOf(item) % genreColors.size]
                            Box(Modifier.weight(1f).height(94.dp).clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(listOf(tint, tint.copy(alpha = .55f))))
                                .clickable { genre = item; query = item.name; filter = SearchFilter.ALL }
                                .padding(14.dp), contentAlignment = Alignment.BottomStart) {
                                Icon(Icons.Rounded.MusicNote, null, Modifier.align(Alignment.TopEnd).size(26.dp), tint = Color.White.copy(alpha = .65f))
                                Text(if (item.name == "Alternative") "Indie / Alternative" else item.name, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else if (localSource != null) {
                val songs = (if (localSource == SourceIdentity.LOCAL) allSongs else jellyfinSongs).filter {
                    query.isBlank() || listOf(it.title, it.artist, it.album).any { field -> field.contains(query, true) }
                }
                item { SearchHeading("Songs") }
                items(songs, key = { it.trackIdentity.stableKey }) { song ->
                    SearchSongRow(song, playlists, { saveQuery(query); onSongClick(song) }, onPlayNext, onAddToQueue, onAddToPlaylist, onCreatePlaylist)
                }
            } else if (isOnlineLoading || isFindingOnlineAudio) {
                items(6) { SearchSkeleton() }
            } else if (showYouTubeFallback && youtubeFallbackResults.isNotEmpty()) {
                item { SearchHeading("YouTube Music") }
                items(youtubeFallbackResults, key = { it.identity.stableKey }) { track ->
                    itemRow(track.title, track.artist.orEmpty(), track.artworkUrl.orEmpty(), false) { onYouTubeFallbackTrackClick(track) }
                }
            } else if (showYouTubeFallback && !isOnlineLoading) {
                item { Text("No results found on YouTube Music.", color = colors.onSurfaceVariant) }
            } else if (onlineError != null || (onlineDidSearch && catalogResults.songs.isEmpty() && catalogResults.artists.isEmpty() && catalogResults.albums.isEmpty())) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Search, null, Modifier.size(42.dp), tint = colors.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        Text(if (onlineError != null) "Search unavailable" else "No results found", style = MaterialTheme.typography.titleLarge)
                        Text("Try another search or search on YouTube Music.", color = colors.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { saveQuery(query); onSearchYouTubeFallback(query); focus.clearFocus() }) { Text("Search on YouTube Music") }
                    }
                }
            } else {
                val songs = catalogResults.songs
                val artists = catalogResults.artists
                val albums = catalogResults.albums
                val topSong = songs.firstOrNull().takeIf { filter == SearchFilter.ALL || filter == SearchFilter.SONGS }
                val topArtist = artists.firstOrNull().takeIf { filter == SearchFilter.ARTISTS || (filter == SearchFilter.ALL && topSong == null) }
                val topAlbum = albums.firstOrNull().takeIf { filter == SearchFilter.ALBUMS || (filter == SearchFilter.ALL && topSong == null) }
                if (topSong != null || topArtist != null || topAlbum != null) item {
                    SearchHeading("Top Result")
                    val title = topSong?.title ?: topArtist?.name ?: topAlbum!!.title
                    val art = topSong?.artworkUrl ?: topArtist?.artworkUrl ?: topAlbum?.artworkUrl.orEmpty()
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainerHigh)
                        .clickable {
                            saveQuery(query); focus.clearFocus()
                            when { topSong != null -> onItunesTrackClick(topSong); topArtist != null -> onArtist(topArtist.id, topArtist.name); topAlbum != null -> onAlbum(topAlbum) }
                        }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        SearchArt(art, 76, topArtist != null)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (topSong != null) topSong.artist else if (topArtist != null) "Artist" else topAlbum!!.artist, color = colors.onSurfaceVariant, maxLines = 1)
                            Text(if (topSong != null) "SONG" else if (topArtist != null) "ARTIST" else "ALBUM", style = MaterialTheme.typography.labelSmall, color = AudioboxAccent)
                        }
                        if (topSong != null) IconButton(onClick = { saveQuery(query); focus.clearFocus(); onItunesTrackClick(topSong) }, modifier = Modifier.background(AudioboxAccent, CircleShape)) { Icon(Icons.Rounded.PlayArrow, "Play", tint = Color.White) }
                    }
                }
                if ((filter == SearchFilter.ALL || filter == SearchFilter.SONGS) && songs.isNotEmpty()) {
                    item { SearchHeading("Songs") }
                    items(songs, key = { it.trackIdentity.stableKey }) { song ->
                        SearchSongRow(song, playlists, { saveQuery(query); focus.clearFocus(); onItunesTrackClick(song) }, onPlayNext, onAddToQueue, onAddToPlaylist, onCreatePlaylist)
                    }
                }
                if ((filter == SearchFilter.ALL || filter == SearchFilter.ARTISTS) && artists.isNotEmpty()) {
                    item { SearchHeading("Artists") }
                    items(artists, key = { it.id }) { artist ->
                        itemRow(artist.name, "Artist", artist.artworkUrl, true) { saveQuery(query); focus.clearFocus(); onArtist(artist.id, artist.name) }
                    }
                }
                if ((filter == SearchFilter.ALL || filter == SearchFilter.ALBUMS) && albums.isNotEmpty()) {
                    item { SearchHeading("Albums") }
                    items(albums, key = { it.id }) { album ->
                        itemRow(album.title, album.artist, album.artworkUrl, false) { saveQuery(query); focus.clearFocus(); onAlbum(album) }
                    }
                }
                if (onlineDidSearch && ((filter == SearchFilter.SONGS && songs.isEmpty()) || (filter == SearchFilter.ARTISTS && artists.isEmpty()) || (filter == SearchFilter.ALBUMS && albums.isEmpty()))) {
                    item { Text("No results in this category.", color = colors.onSurfaceVariant) }
                }
            }
        }
    }
}

private val genreColors = listOf(Color(0xFFE75B83), Color(0xFFDC664A), Color(0xFF6D73C9), Color(0xFF8C57B8), Color(0xFFBD538A), Color(0xFF337FAF), Color(0xFF508A73))

@Composable private fun SearchHeading(text: String) {
    Text(text, Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

@Composable private fun SearchArt(url: String, size: Int, circle: Boolean, jellyfin: Boolean = false) {
    val shape = if (circle) CircleShape else RoundedCornerShape(10.dp)
    Box(Modifier.size(size.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Icon(if (circle) Icons.Rounded.Person else Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (url.isNotBlank()) AsyncImage(if (jellyfin) jellyfinArtworkRequest(url) else url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable private fun itemRow(title: String, subtitle: String, artwork: String, circle: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        SearchArt(artwork, 50, circle)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable @OptIn(ExperimentalFoundationApi::class)
private fun SearchSongRow(song: Song, playlists: List<LocalPlaylist>, onClick: () -> Unit, onNext: (Song) -> Unit, onQueue: (Song) -> Unit, onPlaylist: (String, Song) -> Unit, onCreate: (String, Song) -> Boolean) {
    var menu by remember(song.trackIdentity.stableKey) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = { menu = true }).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        SearchArt(song.artworkUrl, 50, false, song.sourceIdentity == SourceIdentity.JELLYFIN)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (song.durationMs > 0) Text(formatDuration(song.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Song options") }
            TrackContextMenu(song = song, playlists = playlists, expanded = menu, onExpandedChange = { menu = it }, onPlayNow = { onClick() }, onPlayNext = onNext, onAddToQueue = onQueue, onAddToPlaylist = onPlaylist, onCreatePlaylist = onCreate)
        }
    }
}

@Composable private fun SearchSkeleton() {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(0.45f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(850), androidx.compose.animation.core.RepeatMode.Reverse), label = "opacity")
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(50.dp).clip(RoundedCornerShape(10.dp)).background(base.copy(alpha = alpha)))
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.fillMaxWidth(.65f).height(14.dp).clip(CircleShape).background(base.copy(alpha = alpha)))
            Box(Modifier.fillMaxWidth(.4f).height(11.dp).clip(CircleShape).background(base.copy(alpha = alpha)))
        }
    }
}
