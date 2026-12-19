package com.audiobox.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.audiobox.player.data.db.RecentlyPlayedTrack
import com.audiobox.player.data.db.toSong
import com.audiobox.player.data.catalog.ITunesCatalogTrack
import com.audiobox.player.data.catalog.ITunesCatalogAlbum
import com.audiobox.player.data.catalog.ITunesMusicGenre
import com.audiobox.player.ui.components.jellyfinArtworkRequest
import com.audiobox.player.model.Album
import com.audiobox.player.model.AudioOutputState
import com.audiobox.player.model.BitPerfectStatus
import com.audiobox.player.model.Song
import com.audiobox.player.ui.theme.AudioboxAccent
import com.audiobox.player.ui.theme.AudioboxGold
import com.audiobox.player.ui.theme.DarkBackground
import com.audiobox.player.ui.theme.DarkCardBorder
import com.audiobox.player.ui.theme.DarkSurfaceElevated
import com.audiobox.player.ui.theme.TextMuted
import com.audiobox.player.ui.theme.TextPrimary
import com.audiobox.player.ui.theme.TextSecondary

@Composable
fun HomeScreen(
    allSongs: List<Song>,
    favoriteSongIds: Set<String>,
    audioOutputState: AudioOutputState,
    currentSongId: String?,
    isPlaying: Boolean,
    recentlyPlayedTracks: List<RecentlyPlayedTrack> = emptyList(),
    recommendedSongs: List<Song> = emptyList(),
    selectedGenre: ITunesMusicGenre = ITunesMusicGenre.HOME_GENRES.first(),
    genreTracks: List<ITunesCatalogTrack> = emptyList(),
    isGenreLoading: Boolean = false,
    genreError: String? = null,
    topSongs: List<ITunesCatalogTrack> = emptyList(),
    topAlbums: List<ITunesCatalogAlbum> = emptyList(),
    isCatalogLoading: Boolean = false,
    catalogError: String? = null,
    onArtistClick: (Long?, String) -> Unit = { _, _ -> },
    onRetryCatalog: () -> Unit = {},
    onSongClick: (Song) -> Unit,
    onRecentlyPlayedClick: (Song) -> Unit = onSongClick,
    onGenreSelect: (ITunesMusicGenre) -> Unit = {},
    onRetryGenre: () -> Unit = {},
    onAlbumClick: (Album) -> Unit,
    onOpenAudioSettings: () -> Unit,
    onNavigateToLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val recentlyAddedSongs = allSongs.sortedByDescending { it.dateAddedSec }.take(8)
    val lastPlayedTrack = recentlyPlayedTracks.firstOrNull()
    val recentFeaturedSong = lastPlayedTrack?.let { track ->
        allSongs.firstOrNull { it.trackIdentity.stableKey == track.stableKey } ?: track.toSong()
    } ?: recentlyAddedSongs.firstOrNull()

    val selectedGenreSongs = if (selectedGenre.id == null) emptyList() else genreTracks.map { it.song }
    val forYouSongs = if (selectedGenre.id == null) recommendedSongs else selectedGenreSongs
    val featuredSong = forYouSongs.firstOrNull()
        ?: selectedGenreSongs.firstOrNull()
        ?: recentFeaturedSong
        ?: topSongs.firstOrNull()?.song
    val showMoreForYou = remember(selectedGenre) { mutableStateOf(false) }
    val expandedSongs = if (selectedGenre.id == null) recommendedSongs else selectedGenreSongs
    val visibleTopSongs = if (selectedGenre.id == null) topSongs else genreTracks

    val favoriteSongs = allSongs.filter { favoriteSongIds.contains(it.id) }

    val recentSongs = remember(recentlyPlayedTracks, allSongs) {
        recentlyPlayedTracks.take(10).map { track ->
            allSongs.firstOrNull { it.trackIdentity.stableKey == track.stableKey } ?: track.toSong()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground)
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 120.dp)
    ) {
        // ─── Apple Music Header: Listen Now & Audio Output Pill ─────────────
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Listen Now",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "AudioBoX Hi-Fi Player",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                }

                // Quick Audio Output Button
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = DarkSurfaceElevated,
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkCardBorder),
                    modifier = Modifier.clickable { onOpenAudioSettings() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isBitPerfect = audioOutputState.bitPerfectStatus == BitPerfectStatus.REQUESTED
                        Icon(
                            imageVector = if (audioOutputState.isUsbDac) Icons.Rounded.Usb else Icons.Rounded.Tune,
                            contentDescription = "Audio Output",
                            tint = if (isBitPerfect) Color(0xFF00E676) else AudioboxAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (audioOutputState.isUsbDac) "USB DAC" else "Audio Output",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isBitPerfect) Color(0xFF00E676) else TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ITunesMusicGenre.HOME_GENRES, key = { it.id ?: "all" }) { genre ->
                    val selected = genre == selectedGenre
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (selected) AudioboxAccent.copy(alpha = 0.18f) else DarkSurfaceElevated,
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) AudioboxAccent else DarkCardBorder),
                        modifier = Modifier.clickable { onGenreSelect(genre) }
                    ) {
                        Text(
                            text = genre.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) AudioboxAccent else TextPrimary,
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        item {
            MusicForYouSection(
                song = featuredSong,
                songs = expandedSongs,
                expanded = showMoreForYou.value,
                isGenreLoading = isGenreLoading && selectedGenre.id != null,
                genreError = genreError,
                onRetryGenre = onRetryGenre,
                onToggleMore = { showMoreForYou.value = !showMoreForYou.value },
                onSongClick = { song ->
                    if (song.trackIdentity.stableKey == lastPlayedTrack?.stableKey) onRecentlyPlayedClick(song) else onSongClick(song)
                },
                onArtistClick = onArtistClick
            )
        }

        // Personal listening history leads the discovery catalog.
        if (recentSongs.isNotEmpty()) {
            item {
                HomeSectionHeader("Recently Played", "See All", onNavigateToLibrary)
                Spacer(Modifier.height(10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recentSongs.take(8), key = { "recent_top_${it.id}" }) { song ->
            Column(Modifier.width(116.dp).clickable { onRecentlyPlayedClick(song) }) {
                            AsyncImage(model = jellyfinArtworkRequest(song.artworkUrl), contentDescription = song.title,
                                contentScale = ContentScale.Crop, modifier = Modifier.size(116.dp).clip(RoundedCornerShape(13.dp)).background(DarkSurfaceElevated))
                            Text(song.title, color = TextPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
                        Text(song.artist, color = TextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { onArtistClick(null, song.artist) })
                        }
                    }
                }
            }
        }

        val isActiveGenre = selectedGenre.id != null
        if (isGenreLoading && isActiveGenre && genreTracks.isEmpty()) item { CatalogShimmerRow("Top ${selectedGenre.name}") }
        else if (visibleTopSongs.isNotEmpty()) item {
            Spacer(Modifier.height(12.dp))
            HomeSectionHeader(if (isActiveGenre) "Top ${selectedGenre.name}" else "Top Songs", "iTunes", {})
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(visibleTopSongs.take(12), key = { "itunes_song_${it.song.itunesTrackId}" }) { entry ->
                    Column(Modifier.width(148.dp).clickable { onSongClick(entry.song) }) {
                        AsyncImage(entry.song.artworkUrl, entry.song.title, Modifier.size(148.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
                        Text(entry.song.title, color = TextPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                        Text(entry.song.artist, color = TextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable { onArtistClick(entry.artistId, entry.song.artist) })
                    }
                }
            }
        }
        if (isCatalogLoading && topAlbums.isEmpty()) item { CatalogShimmerRow("Top Albums") }
        else if (topAlbums.isNotEmpty()) item {
            Spacer(Modifier.height(18.dp))
            HomeSectionHeader("Top Albums", "iTunes", {})
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(topAlbums.take(12), key = { "itunes_album_${it.album.id}" }) { entry ->
                    Column(Modifier.width(148.dp).clickable { onAlbumClick(entry.album) }) {
                        AsyncImage(entry.album.artworkUrl, entry.album.title, Modifier.size(148.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
                        Text(entry.album.title, color = TextPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                        Text(entry.album.artist, color = TextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { onArtistClick(entry.artistId, entry.album.artist) })
                    }
                }
            }
        }
        if ((catalogError != null && topSongs.isEmpty() && topAlbums.isEmpty() && !isCatalogLoading) || (genreError != null && isActiveGenre)) item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (isActiveGenre) genreError ?: "" else catalogError ?: "", color = TextMuted, modifier = Modifier.weight(1f))
                TextButton(onClick = if (isActiveGenre) onRetryGenre else onRetryCatalog) { Text("Retry") }
            }
        }

        // ─── 4. Favorites Playlist Section (if any songs favorited) ─────────
        if (favoriteSongs.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(24.dp))
                HomeSectionHeader(
                    title = "Favorite Songs",
                    actionText = "${favoriteSongs.size} tracks",
                    onActionClick = {}
                )
                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    favoriteSongs.take(4).forEach { song ->
                        val isCurrent = song.id == currentSongId

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(DarkSurfaceElevated)
                                .border(1.dp, DarkCardBorder, RoundedCornerShape(12.dp))
                                .clickable { onSongClick(song) }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (song.artworkUrl.isNotBlank()) {
                                AsyncImage(
                                    model = jellyfinArtworkRequest(song.artworkUrl),
                                    contentDescription = song.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(AudioboxAccent.copy(alpha = 0.25f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = AudioboxAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isCurrent) AudioboxAccent else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = song.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = "Favorite",
                                tint = AudioboxAccent,
                                modifier = Modifier
                                    .size(20.dp)
                                    .padding(end = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicForYouSection(
    song: Song?,
    songs: List<Song>,
    expanded: Boolean,
    isGenreLoading: Boolean,
    genreError: String?,
    onRetryGenre: () -> Unit,
    onToggleMore: () -> Unit,
    onSongClick: (Song) -> Unit,
    onArtistClick: (Long?, String) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Music for You", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = TextPrimary)
            if (songs.size > 1) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = DarkSurfaceElevated,
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkCardBorder),
                    modifier = Modifier.clickable(onClick = onToggleMore)
                ) {
                    Text(if (expanded) "Less" else "More", color = AudioboxAccent, style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (song != null) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(18.dp)).background(DarkSurfaceElevated)
                    .border(1.dp, DarkCardBorder, RoundedCornerShape(18.dp))
                    .clickable { onSongClick(song) }
            ) {
                if (song.artworkUrl.isNotBlank()) {
                    AsyncImage(model = jellyfinArtworkRequest(song.artworkUrl), contentDescription = song.title,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(205.dp))
                } else {
                    Box(Modifier.fillMaxWidth().height(205.dp).background(Brush.linearGradient(listOf(AudioboxAccent.copy(alpha = 0.42f), Color(0xFF1C1C1E)))))
                }
                Box(Modifier.fillMaxWidth().height(205.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.12f), Color.Black.copy(alpha = 0.9f)))))
                Column(Modifier.fillMaxWidth().height(205.dp).padding(17.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Text("TODAY'S PICK", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AudioboxAccent, letterSpacing = 1.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Text(song.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${song.artist} • ${song.album}", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable { onArtistClick(null, song.artist) })
                        }
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play ${song.title}", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                }
            }
        } else if (isGenreLoading) {
            CatalogShimmerRow("Loading picks")
        }
        if (!genreError.isNullOrBlank()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(genreError, color = TextMuted, modifier = Modifier.weight(1f))
                TextButton(onClick = onRetryGenre) { Text("Retry") }
            }
        }
        if (expanded && songs.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                songs.take(50).forEachIndexed { index, track ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DarkSurfaceElevated)
                            .clickable { onSongClick(track) }.padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${index + 1}", color = TextMuted, modifier = Modifier.width(28.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, color = TextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSectionHeader(
    title: String,
    actionText: String,
    onActionClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

        Text(
            text = actionText,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = AudioboxAccent,
            modifier = Modifier.clickable { onActionClick() }
        )
    }
}
