package com.audiobox.player.ui.components

import android.util.Log
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.audiobox.player.model.LocalPlaylist
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.data.db.OnlinePlaylistPreview

val LocalOnlineActions = staticCompositionLocalOf<OnlineActions?> { null }
data class OnlineActions(
    val playlists: List<OnlinePlaylistPreview>, val favorites: Set<String>,
    val toggle: (Song) -> Unit, val add: (Long, Song) -> Unit, val create: (String, Song?) -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackContextMenu(
    song: Song,
    playlists: List<LocalPlaylist>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onPlayNow: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (String, Song) -> Unit,
    onCreatePlaylist: (String, Song) -> Boolean,
    onGoToAlbum: ((Song) -> Unit)? = null,
    onGoToArtist: ((Song) -> Unit)? = null,
    showActionFeedback: Boolean = false,
    onLocalFavorite: ((Song) -> Unit)? = null,
    isLocalFavorite: Boolean = false,
    onRemoveFromPlaylist: (() -> Unit)? = null
) {
    val context = LocalContext.current
    fun feedback(message: String) {
        if (showActionFeedback) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
    var showPlaylists by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    val online = LocalOnlineActions.current
    val isOnline = song.sourceIdentity == SourceIdentity.YOUTUBE_MUSIC && online != null
    Box {
        IconButton(onClick = { onExpandedChange(true) }) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "More options for ${song.title}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            DropdownMenuItem(text = { Text("Play Now") }, onClick = { onExpandedChange(false); onPlayNow(song) })
            DropdownMenuItem(text = { Text("Play Next") }, onClick = { onExpandedChange(false); onPlayNext(song); feedback("Playing next") })
            DropdownMenuItem(text = { Text("Add to Queue") }, onClick = {
                onExpandedChange(false)
                Log.d("AudioBoxQueueAdd", "ui_invoked source=${song.sourceIdentity.name}")
                onAddToQueue(song)
                feedback("Added to queue")
            })
            DropdownMenuItem(text = { Text("Add to Playlist") }, onClick = { onExpandedChange(false); showPlaylists = true })
            if (isOnline) DropdownMenuItem(text = { Text(if (song.trackIdentity.stableKey in online!!.favorites) "Remove from Liked Songs" else "Like Song") },
                onClick = { onExpandedChange(false); online!!.toggle(song) })
            if (!isOnline && onLocalFavorite != null) DropdownMenuItem(
                text = { Text(if (isLocalFavorite) "Remove from Favorites" else "Add to Favorites") },
                onClick = { onExpandedChange(false); onLocalFavorite(song) }
            )
            if (onGoToAlbum != null && song.albumId > 0) {
                DropdownMenuItem(text = { Text("Go to Album") }, onClick = { onExpandedChange(false); onGoToAlbum(song) })
            }
            if (onGoToArtist != null && song.artist.isNotBlank()) {
                DropdownMenuItem(text = { Text("Go to Artist") }, onClick = { onExpandedChange(false); onGoToArtist(song) })
            }
            DropdownMenuItem(text = { Text("Track Details") }, onClick = { onExpandedChange(false); showDetails = true })
            if (onRemoveFromPlaylist != null) DropdownMenuItem(text = { Text("Remove from Playlist") },
                onClick = { onExpandedChange(false); onRemoveFromPlaylist() })
        }
    }
    if (showPlaylists && isOnline) ModalBottomSheet(onDismissRequest = { showPlaylists = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text("Add to Online Playlist", Modifier, style = MaterialTheme.typography.titleLarge)
            online!!.playlists.forEach { playlist ->
                TextButton(onClick = { online.add(playlist.id, song); showPlaylists = false }) { Text(playlist.name) }
            }
            TextButton(onClick = { showPlaylists = false; newPlaylistName = ""; showCreate = true }) { Text("+ Create New Playlist") }
        }
    }
    if (showPlaylists && !isOnline) AlertDialog(
        onDismissRequest = { showPlaylists = false },
        title = { Text("Add to playlist") },
        text = { androidx.compose.foundation.layout.Column {
            if (playlists.isEmpty()) Text("No local playlists yet.")
            playlists.forEach { playlist -> TextButton(onClick = { onAddToPlaylist(playlist.id, song); showPlaylists = false }) { Text(playlist.name) } }
            TextButton(onClick = { showPlaylists = false; newPlaylistName = ""; showCreate = true }) { Text("Create playlist and add track") }
        } },
        confirmButton = { TextButton(onClick = { showPlaylists = false }) { Text("Close") } }
    )
    if (showCreate) AlertDialog(
        onDismissRequest = { showCreate = false },
        title = { Text("New playlist") },
        text = { OutlinedTextField(value = newPlaylistName, onValueChange = { newPlaylistName = it }, label = { Text("Name") }, singleLine = true) },
        confirmButton = { TextButton(onClick = {
            if (isOnline) { if (newPlaylistName.isNotBlank()) { online!!.create(newPlaylistName, song); showCreate = false } }
            else if (onCreatePlaylist(newPlaylistName, song)) showCreate = false
        }) { Text("Create") } },
        dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
    )
    if (showDetails) AlertDialog(
        onDismissRequest = { showDetails = false },
        title = { Text(song.title, fontWeight = FontWeight.Bold) },
        text = {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TrackDetailRow("Artist", song.artist.ifBlank { "Unknown" })
                TrackDetailRow("Album", song.album.ifBlank { "Unknown" })
                TrackDetailRow("Duration", if (song.durationMs > 0) formatDuration(song.durationMs) else "Unknown")
                TrackDetailRow("Format", song.mimeType.ifBlank { "Unknown" })
                TrackDetailRow("File size", if (song.sizeBytes > 0) "%.2f MiB".format(song.sizeBytes / 1048576.0) else "Unavailable")
                TrackDetailRow("Source", song.source)
                if (song.folderPath.isNotBlank()) TrackDetailRow("Path", song.folderPath)
            }
        },
        confirmButton = { TextButton(onClick = { showDetails = false }) { Text("Done") } }
    )
}

@Composable
private fun TrackDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}
