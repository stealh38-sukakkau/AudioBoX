package com.audiobox.player.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.audiobox.player.data.catalog.ITunesArtistDetails
import com.audiobox.player.model.Album
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import com.audiobox.player.model.LocalPlaylist
import com.audiobox.player.ui.components.TrackContextMenu
import com.audiobox.player.ui.components.DynamicBackground
import com.audiobox.player.ui.components.formatDuration
import com.audiobox.player.ui.theme.AudioboxAccent
import com.audiobox.player.ui.theme.DarkBackground
import com.audiobox.player.ui.theme.DarkSurfaceElevated
import com.audiobox.player.ui.theme.TextMuted
import com.audiobox.player.ui.theme.TextPrimary
import com.audiobox.player.ui.theme.TextSecondary

@Composable
fun ArtistDetailScreen(
    initialArtistName: String = "Artist",
    details: ITunesArtistDetails?,
    isLoading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlaySongs: (List<Song>, Boolean) -> Unit,
    onSongClick: (Song) -> Unit,
    onAlbumClick: (Album) -> Unit,
    modifier: Modifier = Modifier,
    playlists: List<LocalPlaylist> = emptyList(),
    onPlayNext: (Song) -> Unit = {},
    onAddToQueue: (Song) -> Unit = {},
    onAddToPlaylist: (String, Song) -> Unit = { _, _ -> },
    onCreatePlaylist: (String, Song) -> Boolean = { _, _ -> false },
    onGoToAlbum: (Song) -> Unit = {}
) {
    val heroArtwork = details?.albums?.firstOrNull()?.artworkUrl ?: details?.topSongs?.firstOrNull()?.artworkUrl.orEmpty()
    val palette = AlbumColorPalette(Color(0xFF513F72), Color(0xFF263C55), DarkBackground)
    DynamicBackground(palette, modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 120.dp)
        ) {
            item {
                Box(Modifier.fillMaxWidth().height(355.dp)) {
                    if (heroArtwork.isNotBlank()) AsyncImage(heroArtwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(.08f), Color.Black.copy(.82f), DarkBackground))))
                    IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(top = 38.dp, start = 12.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextPrimary)
                    }
                    Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 24.dp, vertical = 20.dp)) {
                        Text("ARTIST", color = AudioboxAccent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text(details?.artistName ?: initialArtistName, color = TextPrimary, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${details?.topSongs?.size ?: 0} top songs · ${(details?.albums?.size ?: 0) + (details?.singles?.size ?: 0)} releases", color = TextSecondary)
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { details?.topSongs?.let { onPlaySongs(it, false) } }, enabled = !isLoading && !details?.topSongs.isNullOrEmpty()) {
                                Icon(Icons.Rounded.PlayArrow, null); Text("Play", Modifier.padding(start = 6.dp))
                            }
                            OutlinedButton(onClick = { details?.topSongs?.let { onPlaySongs(it, true) } }, enabled = !isLoading && !details?.topSongs.isNullOrEmpty()) {
                                Icon(Icons.Rounded.Shuffle, null); Text("Shuffle", Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                }
            }
            when {
                isLoading -> item { CatalogShimmerRow("Loading artist catalog…") }
                error != null -> item {
                    Column(Modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = TextSecondary)
                        Text(error, color = TextSecondary, modifier = Modifier.padding(top = 8.dp))
                        TextButton(onClick = onRetry) { Text("Try again") }
                    }
                }
                details == null || (details.topSongs.isEmpty() && details.albums.isEmpty() && details.singles.isEmpty()) -> item {
                    Text("No catalog releases found for this artist.", color = TextSecondary, modifier = Modifier.padding(28.dp))
                }
                else -> {
                    if (details.topSongs.isNotEmpty()) {
                        item { CatalogSectionTitle("Top Songs") }
                        items(details.topSongs.take(25), key = { "artist_song_${it.id}" }) { song ->
                            Row(Modifier.fillMaxWidth().clickable { onSongClick(song) }.padding(horizontal = 22.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${details.topSongs.indexOf(song) + 1}", color = TextMuted, modifier = Modifier.width(32.dp))
                                AsyncImage(song.artworkUrl, null, Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(song.title, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(song.album, color = TextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                                if (song.durationMs > 0) Text(formatDuration(song.durationMs), color = TextMuted, style = MaterialTheme.typography.labelSmall)
                                var expanded by remember(song.trackIdentity.stableKey) { mutableStateOf(false) }
                                TrackContextMenu(
                                    song = song, playlists = playlists, expanded = expanded,
                                    onExpandedChange = { expanded = it }, onPlayNow = onSongClick,
                                    onPlayNext = onPlayNext, onAddToQueue = onAddToQueue,
                                    onAddToPlaylist = onAddToPlaylist, onCreatePlaylist = onCreatePlaylist,
                                    onGoToAlbum = onGoToAlbum
                                )
                            }
                        }
                    }
                    if (details.albums.isNotEmpty()) item { CatalogAlbumCarousel("Albums", details.albums, onAlbumClick) }
                    if (details.singles.isNotEmpty()) item { CatalogAlbumCarousel("Singles", details.singles, onAlbumClick) }
                }
            }
        }
    }
}

@Composable
internal fun CatalogShimmerRow(label: String) {
    val transition = rememberInfiniteTransition(label = "catalogShimmer")
    val alpha = transition.animateFloat(.18f, .42f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "shimmerAlpha")
    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp)) {
        Text(label, color = TextSecondary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(4) {
                Column {
                    Box(Modifier.size(142.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha.value)))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.width(120.dp).height(14.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha.value)))
                }
            }
        }
    }
}

@Composable
internal fun CatalogAlbumCarousel(title: String, albums: List<Album>, onAlbumClick: (Album) -> Unit) {
    Column(Modifier.padding(vertical = 12.dp)) {
        CatalogSectionTitle(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(albums, key = { it.id }) { album ->
                Column(Modifier.width(142.dp).clickable { onAlbumClick(album) }) {
                    AsyncImage(album.artworkUrl, album.title, Modifier.size(142.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
                    Text(album.title, color = TextPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    Text(album.artist, color = TextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun CatalogSectionTitle(title: String) {
    Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 12.dp))
}
