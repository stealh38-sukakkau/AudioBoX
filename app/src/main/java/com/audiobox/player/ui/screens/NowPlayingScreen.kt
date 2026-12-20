package com.audiobox.player.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode as AnimationRepeatMode
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.audiobox.player.model.BitPerfectStatus
import com.audiobox.player.model.AudioStreamInfo
import com.audiobox.player.model.LyricsDisplayMode
import com.audiobox.player.model.NowPlayingUiState
import com.audiobox.player.model.Song
import com.audiobox.player.model.QueueDisplayItem
import com.audiobox.player.ui.components.AudioOutputSheet
import com.audiobox.player.data.AtmospherePreset
import com.audiobox.player.ui.components.LyricsView
import com.audiobox.player.ui.components.QueueSheet
import com.audiobox.player.ui.components.SongProgressBar
import com.audiobox.player.ui.components.jellyfinArtworkRequest
import com.audiobox.player.ui.theme.LocalAppThemeState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun NowPlayingScreen(
    state: NowPlayingUiState,
    onlineFavorite: Boolean? = null,
    dynamicColors: Boolean = true,
    atmospherePreset: AtmospherePreset = AtmospherePreset.OFF,
    onAtmospherePreset: (AtmospherePreset) -> Unit = {},
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeek: (Float) -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onLyricClick: (Long) -> Unit,
    onLyricsModeChange: (LyricsDisplayMode) -> Unit,
    onToggleBitPerfect: (Boolean) -> Unit,
    onToggleFavorite: () -> Unit,
    onQueueItemClick: (QueueDisplayItem) -> Unit,
    onMoveQueueItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveQueueItem: (index: Int) -> Unit,
    onRetryLyrics: () -> Unit,
    onCollapse: () -> Unit,
    onArtistClick: (String) -> Unit = {},
    onStartRadio: () -> Unit = {},
    isStartingRadio: Boolean = false,
    modifier: Modifier = Modifier
) {
    val song = state.currentSong ?: return
    val themeState = LocalAppThemeState.current
    val isBitPerfect = state.audioOutputState.bitPerfectStatus == BitPerfectStatus.REQUESTED
    val coverRequest = if (song.artworkUrl.isNotBlank()) jellyfinArtworkRequest(song.artworkUrl) else null
    val density = LocalDensity.current
    val animationScope = rememberCoroutineScope()
    var playerOffsetY by remember { mutableFloatStateOf(0f) }
    var playerHeightPx by remember { mutableFloatStateOf(0f) }
    var settleAnimation by remember { mutableStateOf<Job?>(null) }
    var showOutputSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { playerHeightPx = it.height.toFloat() }
            .graphicsLayer {
                val dragProgress = if (playerHeightPx > 0f) {
                    (playerOffsetY / playerHeightPx).coerceIn(0f, 1f)
                } else 0f
                translationY = playerOffsetY
                scaleX = 1f - dragProgress * 0.08f
                scaleY = 1f - dragProgress * 0.08f
                alpha = 1f - dragProgress * 0.12f
                transformOrigin = TransformOrigin(0.5f, 0f)
            }
    ) {
        Box(modifier = Modifier.fillMaxSize().background(themeState.dark))

        if (song.artworkUrl.isNotBlank()) {
            Crossfade(
                targetState = song.artworkUrl,
                animationSpec = tween(420),
                label = "nowPlayingBackdrop"
            ) { artworkUrl ->
                AsyncImage(
                    model = jellyfinArtworkRequest(artworkUrl, decodeSizePx = 512),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(34.dp) else Modifier)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(themeState.dark.copy(alpha = 0.22f))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.32f),
                            Color.Black.copy(alpha = 0.28f),
                            Color.Black.copy(alpha = 0.72f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(onCollapse) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            settleAnimation?.cancel()
                            settleAnimation = null
                        },
                        onVerticalDrag = { change, dragAmount ->
                            playerOffsetY = (playerOffsetY + dragAmount).coerceIn(0f, playerHeightPx)
                            change.consume()
                        },
                        onDragEnd = {
                            val dismissThreshold = minOf(
                                playerHeightPx * 0.45f,
                                maxOf(with(density) { 96.dp.toPx() }, playerHeightPx * 0.22f)
                            )
                            val shouldCollapse = playerOffsetY >= dismissThreshold
                            val targetOffset = if (shouldCollapse) playerHeightPx else 0f
                            settleAnimation = animationScope.launch {
                                animate(
                                    initialValue = playerOffsetY,
                                    targetValue = targetOffset,
                                    animationSpec = tween(
                                        durationMillis = if (shouldCollapse) 180 else 240,
                                        easing = FastOutSlowInEasing
                                    )
                                ) { value, _ -> playerOffsetY = value }
                                if (shouldCollapse) onCollapse()
                            }
                        },
                        onDragCancel = {
                            settleAnimation = animationScope.launch {
                                animate(
                                    initialValue = playerOffsetY,
                                    targetValue = 0f,
                                    animationSpec = tween(180, easing = FastOutSlowInEasing)
                                ) { value, _ -> playerOffsetY = value }
                            }
                        }
                    )
                }
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Collapse Now Playing", tint = Color.White, modifier = Modifier.size(28.dp))
                }

                BoxWithConstraints(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    val compact = maxWidth < 300.dp
                    val audioSummary = remember(song.sourceIdentity, state.audioStreamInfo, compact) {
                        compactAudioSummary(
                            source = when (song.sourceIdentity) {
                                com.audiobox.player.model.SourceIdentity.YOUTUBE_MUSIC -> "YOUTUBE_MUSIC"
                                com.audiobox.player.model.SourceIdentity.JELLYFIN -> "Jellyfin"
                                else -> "Local"
                            },
                            info = state.audioStreamInfo,
                            compact = compact
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.18f))
                            .clickable { showOutputSheet = true }
                            .padding(horizontal = if (compact) 8.dp else 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (state.audioOutputState.isUsbDac) Icons.Rounded.Usb else Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = if (isBitPerfect) Color(0xFF63E6A5) else Color.White,
                            modifier = Modifier.size(if (compact) 13.dp else 15.dp)
                        )
                        Spacer(Modifier.width(if (compact) 4.dp else 6.dp))
                        Text(
                            audioSummary,
                            color = Color.White,
                            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (onlineFavorite ?: state.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (onlineFavorite ?: state.isFavorite) "Remove from favorites" else "Add to favorites",
                        tint = if (onlineFavorite ?: state.isFavorite) themeState.accent else Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            BoxWithConstraints(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                when (state.lyricsMode) {
                    LyricsDisplayMode.COLLAPSED -> {
                        val coverSize = minOf(maxWidth * 0.88f, maxHeight * 0.92f)
                        Box(
                            modifier = Modifier
                                .size(coverSize)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(24.dp))
                                .background(Color.White.copy(alpha = 0.08f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (coverRequest != null) {
                                AsyncImage(
                                    model = coverRequest,
                                    contentDescription = "${song.title} album artwork",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(72.dp))
                            }
                        }
                    }

                    LyricsDisplayMode.FULLSCREEN, LyricsDisplayMode.PANEL -> LyricsView(
                        lyrics = song.lyrics,
                        plainText = state.plainLyricsText,
                        isSynced = state.isLyricsSynced,
                        isLoading = state.isLyricsLoading,
                        error = state.lyricsError,
                        currentLyricIndex = state.currentLyricIndex,
                        onLyricClick = onLyricClick,
                        onRetry = onRetryLyrics,
                        isFullscreen = true
                    )
                }
            }

            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.basicMarquee(
                        iterations = Int.MAX_VALUE,
                        initialDelayMillis = 900,
                        repeatDelayMillis = 1_500,
                        velocity = 32.dp
                    )
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onArtistClick(song.artist) }
                )
            }

            if (state.lyricsMode == LyricsDisplayMode.COLLAPSED) {
                val activeLine = if (state.isLyricsSynced) {
                    song.lyrics.getOrNull(state.currentLyricIndex)
                } else {
                    null
                }
                val lyricText = if (state.isLyricsSynced) {
                    activeLine?.text?.takeIf(String::isNotBlank)
                } else {
                    state.plainLyricsText?.lineSequence()?.firstOrNull(String::isNotBlank)
                }
                val lyricPreview = lyricText?.let { text ->
                    val lineIdentity = activeLine?.let { "${state.currentLyricIndex}:${it.timestampMs}" } ?: "plain:$text"
                    LyricPreviewContent(key = "${song.id}:$lineIdentity", text = text)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = {
                            onLyricsModeChange(LyricsDisplayMode.FULLSCREEN)
                        })
                        .semantics {
                            contentDescription = lyricText?.let { "Open full-screen lyrics: $it" }
                                ?: "Open full-screen lyrics"
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.68f),
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    AnimatedContent(
                        targetState = lyricPreview,
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                        transitionSpec = {
                            if (targetState != null) {
                                (fadeIn(tween(260)) + slideInVertically(
                                    animationSpec = tween(320, easing = FastOutSlowInEasing),
                                    initialOffsetY = { height -> -height / 6 }
                                )) togetherWith fadeOut(tween(150))
                            } else {
                                fadeIn(tween(220)) togetherWith fadeOut(tween(140))
                            }
                        },
                        label = "activeLyricPreview"
                    ) { preview ->
                        if (preview == null) {
                            BreathingLyricDots(color = themeState.accent)
                        } else {
                            Text(
                                text = preview.text,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Column(Modifier.fillMaxWidth()) {
                if (state.isBuffering || state.playbackError != null) {
                    Text(
                        text = state.playbackError ?: "Buffering…",
                        color = if (state.playbackError != null) Color(0xFFFF8A80) else Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                SongProgressBar(
                    accent = song.colorPalette.primary,
                    currentPositionMs = state.currentPositionMs,
                    durationMs = state.durationMs,
                    onSeek = onSeek,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            PlayerTransportControls(
                isPlaying = state.isPlaying,
                isShuffle = state.isShuffle,
                repeatMode = state.repeatMode,
                onPlayPause = onPlayPause,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrevious,
                onToggleShuffle = onToggleShuffle,
                onToggleRepeat = onToggleRepeat
            )

            Row(
                modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    val nextMode = if (state.lyricsMode == LyricsDisplayMode.COLLAPSED) {
                        LyricsDisplayMode.FULLSCREEN
                    } else {
                        LyricsDisplayMode.COLLAPSED
                    }
                    onLyricsModeChange(nextMode)
                }) {
                    Icon(
                        Icons.Rounded.FormatQuote,
                        if (state.lyricsMode == LyricsDisplayMode.COLLAPSED) "Show lyrics" else "Hide lyrics",
                        tint = if (state.lyricsMode == LyricsDisplayMode.COLLAPSED) Color.White.copy(alpha = 0.76f) else themeState.accent,
                        modifier = Modifier.size(28.dp)
                    )
                }
                IconButton(onClick = { showQueueSheet = true }) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }
        }

        if (showOutputSheet) {
            AudioOutputSheet(
                atmospherePreset = atmospherePreset,
                onAtmospherePreset = onAtmospherePreset,
                outputState = state.audioOutputState,
                streamInfo = state.audioStreamInfo,
                onToggleBitPerfect = onToggleBitPerfect,
                onDismiss = { showOutputSheet = false }
            )
        }

        if (showQueueSheet) {
            QueueSheet(
                onStartRadio = onStartRadio,
                isStartingRadio = isStartingRadio,
                currentSong = state.currentSong,
                isPlaying = state.isPlaying,
                priorityQueue = state.priorityQueue,
                basePlaybackQueue = state.basePlaybackQueue,
                onQueueItemClick = { selectedItem ->
                    onQueueItemClick(selectedItem)
                    showQueueSheet = false
                },
                onMoveItem = onMoveQueueItem,
                onRemoveItem = onRemoveQueueItem,
                onDismiss = { showQueueSheet = false }
            )
        }
    }
}

@Composable
private fun PlayerTransportControls(
    isPlaying: Boolean,
    isShuffle: Boolean,
    repeatMode: com.audiobox.player.model.RepeatMode,
    onPlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(88.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onToggleShuffle, modifier = Modifier.size(44.dp)) {
            Icon(
                Icons.Rounded.Shuffle,
                "Shuffle",
                tint = if (isShuffle) LocalAppThemeState.current.accent else Color.White.copy(alpha = 0.62f),
                modifier = Modifier.size(26.dp)
            )
        }
        IconButton(onClick = onSkipPrevious, modifier = Modifier.size(52.dp)) {
            Icon(Icons.Rounded.SkipPrevious, "Previous track", tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(40.dp))
        }
        Box(
            modifier = Modifier
                .size(78.dp)
                .clip(CircleShape)
                .background(Color.White)
                .clickable(onClick = onPlayPause),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (isPlaying) "Pause" else "Play",
                tint = Color(0xFF101719),
                modifier = Modifier.size(44.dp)
            )
        }
        IconButton(onClick = onSkipNext, modifier = Modifier.size(52.dp)) {
            Icon(Icons.Rounded.SkipNext, "Next track", tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(40.dp))
        }
        IconButton(onClick = onToggleRepeat, modifier = Modifier.size(44.dp)) {
            val icon = if (repeatMode == com.audiobox.player.model.RepeatMode.ONE) {
                Icons.Rounded.RepeatOne
            } else {
                Icons.Rounded.Repeat
            }
            Icon(icon, "Repeat", tint = if (repeatMode == com.audiobox.player.model.RepeatMode.OFF) Color.White.copy(alpha = 0.62f) else LocalAppThemeState.current.accent, modifier = Modifier.size(26.dp))
        }
    }
}

private data class LyricPreviewContent(
    val key: String,
    val text: String
)

@Composable
private fun BreathingLyricDots(color: Color) {
    val transition = rememberInfiniteTransition(label = "lyricDots")
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { index ->
            val alpha by transition.animateFloat(
                initialValue = 0.28f,
                targetValue = 0.82f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 900,
                        delayMillis = index * 170,
                        easing = FastOutSlowInEasing
                    ),
                    repeatMode = AnimationRepeatMode.Reverse
                ),
                label = "lyricDot$index"
            )
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = alpha))
            )
        }
    }
}

private fun compactAudioSummary(source: String, info: AudioStreamInfo, compact: Boolean): String =
    com.audiobox.player.model.AudioCapsuleFormatter.format(info)
