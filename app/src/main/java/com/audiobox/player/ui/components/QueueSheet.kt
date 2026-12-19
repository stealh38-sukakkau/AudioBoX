package com.audiobox.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.audiobox.player.model.QueueDisplayItem
import com.audiobox.player.model.Song
import com.audiobox.player.ui.theme.AudioboxAccent
import com.audiobox.player.ui.theme.DarkBackground
import com.audiobox.player.ui.theme.DarkCardBorder
import com.audiobox.player.ui.theme.DarkSurfaceElevated
import com.audiobox.player.ui.theme.TextMuted
import com.audiobox.player.ui.theme.TextPrimary
import com.audiobox.player.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    currentSong: Song?,
    isPlaying: Boolean,
    priorityQueue: List<QueueDisplayItem>,
    basePlaybackQueue: List<QueueDisplayItem>,
    onQueueItemClick: (QueueDisplayItem) -> Unit,
    onMoveItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveItem: (index: Int) -> Unit,
    onDismiss: () -> Unit,
    onStartRadio: () -> Unit = {},
    isStartingRadio: Boolean = false
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DarkBackground,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.52f)
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 32.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Playing Next",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "${priorityQueue.size + basePlaybackQueue.size} songs queued",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                }

                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onStartRadio, enabled = !isStartingRadio) {
                    Icon(Icons.Rounded.Radio, null, Modifier.size(18.dp))
                    Text(if (isStartingRadio) "Starting…" else "Radio", Modifier.padding(start = 4.dp))
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Queue",
                        tint = TextSecondary
                    )
                }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Currently Playing Card
            if (currentSong != null) {
                Text(
                    text = "NOW PLAYING",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = AudioboxAccent,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = DarkSurfaceElevated,
                    border = androidx.compose.foundation.BorderStroke(1.dp, AudioboxAccent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QueueSongArtwork(song = currentSong, size = 46)

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp)
                        ) {
                            Text(
                                text = currentSong.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = AudioboxAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = currentSong.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (isPlaying) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Playing",
                                tint = AudioboxAccent,
                                modifier = Modifier
                                    .size(20.dp)
                                    .padding(end = 6.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
            }

            if (priorityQueue.isEmpty() && basePlaybackQueue.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Queue is empty",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    if (priorityQueue.isNotEmpty()) {
                        item(key = "priority_queue_header") {
                            QueueSectionHeading("PRIORITY QUEUE · ADDED TO QUEUE")
                        }
                        itemsIndexed(priorityQueue, key = { _, item -> "priority_${item.stableKey}" }) { index, item ->
                            QueueItemRow(item, priorityQueue, index, onQueueItemClick, onMoveItem, onRemoveItem)
                        }
                    }
                    if (basePlaybackQueue.isNotEmpty()) {
                        item(key = "base_queue_header") {
                            QueueSectionHeading("BASE PLAYBACK QUEUE")
                        }
                        itemsIndexed(basePlaybackQueue, key = { _, item -> "base_${item.stableKey}" }) { index, item ->
                            QueueItemRow(item, basePlaybackQueue, index, onQueueItemClick, onMoveItem, onRemoveItem)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueSectionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = TextSecondary,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun QueueItemRow(
    item: QueueDisplayItem,
    sectionItems: List<QueueDisplayItem>,
    sectionIndex: Int,
    onQueueItemClick: (QueueDisplayItem) -> Unit,
    onMoveItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveItem: (index: Int) -> Unit
) {
    val song = item.song
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DarkSurfaceElevated)
            .border(1.dp, DarkCardBorder, RoundedCornerShape(12.dp))
            .clickable { onQueueItemClick(item) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QueueSongArtwork(song = song, size = 42)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${song.artist} • ${formatDuration(song.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (sectionIndex > 0) {
            IconButton(
                onClick = { onMoveItem(item.mediaIndex, sectionItems[sectionIndex - 1].mediaIndex) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move Up", tint = TextMuted, modifier = Modifier.size(20.dp))
            }
        }
        if (sectionIndex < sectionItems.lastIndex) {
            IconButton(
                onClick = { onMoveItem(item.mediaIndex, sectionItems[sectionIndex + 1].mediaIndex) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move Down", tint = TextMuted, modifier = Modifier.size(20.dp))
            }
        }
        IconButton(onClick = { onRemoveItem(item.mediaIndex) }, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove from Queue", tint = TextMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun QueueSongArtwork(song: Song, size: Int) {
    if (song.artworkUrl.isNotBlank()) {
        AsyncImage(
            model = jellyfinArtworkRequest(song.artworkUrl),
            contentDescription = song.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size.dp)
                .clip(RoundedCornerShape(8.dp))
        )
    } else {
        Box(
            modifier = Modifier
                .size(size.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AudioboxAccent.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = AudioboxAccent,
                modifier = Modifier.size((size * 0.5f).dp)
            )
        }
    }
}
