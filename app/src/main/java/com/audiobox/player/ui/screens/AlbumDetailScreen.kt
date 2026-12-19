package com.audiobox.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.audiobox.player.model.Album
import com.audiobox.player.model.Song
import com.audiobox.player.model.LocalPlaylist
import com.audiobox.player.ui.components.TrackContextMenu
import com.audiobox.player.ui.components.formatDuration
import com.audiobox.player.ui.components.jellyfinArtworkRequest
import com.audiobox.player.ui.theme.AudioboxAccent
import com.audiobox.player.ui.theme.DarkBackground
import com.audiobox.player.ui.theme.DarkSurfaceElevated
import com.audiobox.player.ui.theme.TextMuted
import com.audiobox.player.ui.theme.TextPrimary
import com.audiobox.player.ui.theme.TextSecondary

@Composable
fun AlbumDetailScreen(
    album: Album?,
    songs: List<Song>,
    isLoading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onSongClick: (Song) -> Unit,
    onArtistClick: (Long?, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    playlists: List<LocalPlaylist> = emptyList(),
    onPlayNext: (Song) -> Unit = {},
    onAddToQueue: (Song) -> Unit = {},
    onAddToPlaylist: (String, Song) -> Unit = { _, _ -> },
    onCreatePlaylist: (String, Song) -> Boolean = { _, _ -> false },
    favoriteIds: Set<String> = emptySet(),
    onLocalFavorite: (Song) -> Unit = {}
) {
    Column(modifier = modifier.fillMaxSize().background(DarkBackground)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Text("Album", style = MaterialTheme.typography.titleMedium, color = TextSecondary)
        }

        if (album == null) {
            AlbumDetailMessage("Album is unavailable.", null, modifier = Modifier.weight(1f))
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                AsyncImage(
                    model = jellyfinArtworkRequest(album.artworkUrl),
                    contentDescription = "${album.title} album artwork",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp))
                        .background(DarkSurfaceElevated)
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    album.title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    buildString {
                        append(album.artist.ifBlank { "Unknown Artist" })
                        album.releaseYear?.let { append(" • $it") }
                        if (!isLoading && error == null) append(" • ${songs.size} tracks")
                        else if (album.trackCount > 0) append(" • ${album.trackCount} tracks")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.clickable { onArtistClick(album.artistId, album.artist) }
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onPlayAll, enabled = songs.isNotEmpty() && !isLoading) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Text("Play All", modifier = Modifier.padding(start = 6.dp))
                    }
                    OutlinedButton(onClick = onShuffle, enabled = songs.isNotEmpty() && !isLoading) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = null)
                        Text("Shuffle", modifier = Modifier.padding(start = 6.dp))
                    }
                }
                Spacer(Modifier.height(22.dp))
            }

            when {
                isLoading -> item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = AudioboxAccent)
                        Text("Loading album tracks…", color = TextSecondary, modifier = Modifier.padding(top = 12.dp))
                    }
                }
                error != null -> item {
                    AlbumDetailMessage(error, onRetry)
                }
                songs.isEmpty() -> item {
                    AlbumDetailMessage("No tracks are available in this album.", null)
                }
                else -> itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                    AlbumTrackRow(index = index + 1, song = song, playlists = playlists, onClick = { onSongClick(song) },
                        onPlayNext = onPlayNext, onAddToQueue = onAddToQueue, onAddToPlaylist = onAddToPlaylist,
                        onCreatePlaylist = onCreatePlaylist, favorite = song.id in favoriteIds, onLocalFavorite = onLocalFavorite,
                        onGoToArtist = { track ->
                            val name = track.artist.ifBlank { album.artist }
                            onArtistClick(album.artistId.takeIf { name.equals(album.artist, ignoreCase = true) }, name)
                        })
                }
            }
        }
    }
}

@Composable
private fun AlbumTrackRow(
    index: Int, song: Song, playlists: List<LocalPlaylist>, onClick: () -> Unit,
    onPlayNext: (Song) -> Unit, onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (String, Song) -> Unit, onCreatePlaylist: (String, Song) -> Boolean,
    onGoToArtist: (Song) -> Unit, favorite: Boolean, onLocalFavorite: (Song) -> Unit
) {
    var expanded by remember(song.trackIdentity.stableKey) { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(index.toString(), color = TextMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.size(28.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(song.title, color = TextPrimary, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatDuration(song.durationMs), color = TextMuted, style = MaterialTheme.typography.bodySmall)
        TrackContextMenu(
            song = song, playlists = playlists, expanded = expanded, onExpandedChange = { expanded = it },
            onPlayNow = { onClick() }, onPlayNext = onPlayNext, onAddToQueue = onAddToQueue,
            onAddToPlaylist = onAddToPlaylist, onCreatePlaylist = onCreatePlaylist,
            onGoToArtist = onGoToArtist.takeIf { song.artist.isNotBlank() }, showActionFeedback = true,
            onLocalFavorite = onLocalFavorite, isLocalFavorite = favorite
        )
    }
}

@Composable
private fun AlbumDetailMessage(message: String, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            if (onRetry == null) Icons.Rounded.Album else Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(38.dp)
        )
        Text(message, color = TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
        onRetry?.let { TextButton(onClick = it) { Text("Retry") } }
    }
}
