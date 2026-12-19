package com.audiobox.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.audiobox.player.data.db.*
import com.audiobox.player.model.Song
import com.audiobox.player.ui.components.TrackContextMenu

@Composable
internal fun OnlineLibraryContent(
    favorites: List<OnlineFavoriteTrack>, playlists: List<OnlinePlaylistPreview>,
    entries: List<OnlinePlaylistEntry>, selected: Long?, onOpen: (Long) -> Unit, onBack: () -> Unit,
    onCreate: (String) -> Unit, onRemove: (Long, String) -> Unit, onUnlike: (Song) -> Unit,
    onPlay: (Song) -> Unit, onPlayAll: (List<Song>, Boolean) -> Unit, onDelete: (Long) -> Unit,
    onImport: (String, (String?, Int) -> Unit) -> Unit,
    onPlayNext: (Song) -> Unit, onAddToQueue: (Song) -> Unit, onArtist: (Long?, String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var importing by remember { mutableStateOf(false) }
    var importUrl by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<OnlinePlaylistPreview?>(null) }
    var showLikes by remember(selected) { mutableStateOf(false) }
    val tracks = if (selected == null) favorites.map { it.toSong() } else entries.filter { it.playlistId == selected }.map { it.toSong() }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (selected == null) {
            item {
                SectionHeader("Liked Songs") {
                    IconButton(onClick = { onPlayAll(favorites.map { it.toSong() }, true) }, enabled = favorites.isNotEmpty()) { Icon(Icons.Rounded.Shuffle, "Shuffle liked songs") }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { showLikes = !showLikes }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LibraryCover(favorites.firstOrNull()?.artworkUrl, true)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("Liked Songs", fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(trackCount(favorites.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onPlayAll(tracks, false) }, enabled = tracks.isNotEmpty(),
                        modifier = Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)) {
                        Icon(Icons.Rounded.PlayArrow, "Play liked songs", tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
            if (favorites.isEmpty()) item { LibraryEmpty("Liked songs will appear here.", true) }
            if (showLikes) {
                items(tracks, key = { it.trackIdentity.stableKey }) { song ->
                    OnlineTrackRow(song, { onPlay(song) }, { onUnlike(song) }, "Unlike",
                        onPlayNext, onAddToQueue, { onArtist(null, it.artist) })
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                SectionHeader("Playlists") {
                    TextButton(onClick = { importUrl = ""; importError = null; importing = true }) { Text("Import Playlist") }
                    TextButton(onClick = { name = ""; creating = true }) { Text("+ New") }
                }
            }
            if (playlists.isEmpty()) item { LibraryEmpty("Create a playlist to organize online tracks.", false) }
            items(playlists, key = { it.id }) { playlist ->
                var menu by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onOpen(playlist.id) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LibraryCover(playlist.artworkUrl, false)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(playlist.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(trackCount(playlist.trackCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Options for ${playlist.name}") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Delete playlist") }, onClick = { menu = false; deleting = playlist })
                        }
                    }
                }
            }
        } else {
            item {
                TextButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null); Text("Back to Online") }
                SectionHeader(playlists.find { it.id == selected }?.name ?: "Playlist") {
                    Row {
                        IconButton(onClick = { onPlayAll(tracks, false) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Rounded.PlayArrow, "Play all") }
                        IconButton(onClick = { onPlayAll(tracks, true) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Rounded.Shuffle, "Shuffle playlist") }
                    }
                }
            }
            if (tracks.isEmpty()) item { LibraryEmpty("This playlist has no tracks yet.", false) }
            items(tracks, key = { it.trackIdentity.stableKey }) { song ->
                OnlineTrackRow(song, { onPlay(song) }, { onRemove(selected, song.trackIdentity.stableKey) }, "Remove",
                    onPlayNext, onAddToQueue, { onArtist(null, it.artist) })
            }
        }
    }
    if (creating) AlertDialog(onDismissRequest = { creating = false }, title = { Text("Create playlist") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Playlist name") }, singleLine = true) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onCreate(name); creating = false }) { Text("Create") } },
        dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel") } })
    if (importing) AlertDialog(onDismissRequest = { if (!busy) importing = false }, title = { Text("Import Playlist") },
        text = {
            Column {
                OutlinedTextField(importUrl, { importUrl = it; importError = null }, label = { Text("YouTube playlist URL") }, singleLine = true, enabled = !busy)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                importError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(enabled = !busy && importUrl.isNotBlank(), onClick = {
            busy = true; importError = null
            onImport(importUrl) { error, count ->
                busy = false
                if (error != null) importError = error else {
                    importing = false
                    android.widget.Toast.makeText(context, "Imported $count songs", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }) { Text("Import") } },
        dismissButton = { TextButton(enabled = !busy, onClick = { importing = false }) { Text("Cancel") } })
    deleting?.let { playlist ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete playlist?") },
            text = { Text("Remove ${playlist.name} from Online Library?") },
            confirmButton = { TextButton(onClick = { onDelete(playlist.id); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}

@Composable private fun SectionHeader(title: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        action()
    }
}

@Composable private fun LibraryCover(url: String?, liked: Boolean) {
    Box(Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center) {
        Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.QueueMusic, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!url.isNullOrBlank()) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable private fun LibraryEmpty(message: String, liked: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.QueueMusic, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(message, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun trackCount(count: Int) = "$count ${if (count == 1) "track" else "tracks"}"

@Composable private fun OnlineTrackRow(
    song: Song, onPlay: () -> Unit, onRemove: () -> Unit, label: String,
    onNext: (Song) -> Unit, onQueue: (Song) -> Unit, onArtist: (Song) -> Unit
) {
    var expanded by remember(song.trackIdentity.stableKey) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        LibraryCover(song.artworkUrl, false)
        Text(song.title + "\n" + song.artist, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        TrackContextMenu(song = song, playlists = emptyList(), expanded = expanded,
            onExpandedChange = { expanded = it }, onPlayNow = { onPlay() }, onPlayNext = onNext,
            onAddToQueue = onQueue, onAddToPlaylist = { _, _ -> }, onCreatePlaylist = { _, _ -> false },
            onGoToArtist = onArtist, onRemoveFromPlaylist = onRemove)
    }
}
