package com.audiobox.player.player

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.compose.ui.graphics.Color
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.common.Tracks
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.audiobox.player.data.db.AudioboxDatabase
import com.audiobox.player.data.db.toRecentlyPlayedTrack
import com.audiobox.player.data.db.ListeningStats

import com.audiobox.player.model.AudioStreamInfo
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.LyricLine
import com.audiobox.player.model.LyricsDisplayMode
import com.audiobox.player.model.NowPlayingUiState
import com.audiobox.player.model.RepeatMode
import com.audiobox.player.model.QueueDisplayItem
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.model.TrackIdentity
import com.audiobox.player.model.SongMediaItemExtras
import com.audiobox.player.model.LyricsData
import com.audiobox.player.data.lyrics.LyricsResultPolicy
import com.audiobox.player.data.youtube.YouTubeMusicStreamResolver
import com.audiobox.player.service.AudioboxMediaService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

private const val QUEUE_ADD_TAG = "AudioBoxQueueAdd"

/**
 * Controller pemutaran Audiobox yang terhubung ke AudioboxMediaService via AndroidX Media3 MediaController.
 * Mengontrol pemutaran audio riil (streaming & lokal), sinkronisasi posisi audio aktual,
 * inspeksi format audio riil (codec, sample rate, bit depth), dan integrasi USB DAC bit-perfect routing.
 */
class AudioboxPlayerController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(NowPlayingUiState())
    val state: StateFlow<NowPlayingUiState> = _state.asStateFlow()

    private val audioOutputManager = AudioOutputManager(context)
    private val database = AudioboxDatabase.getInstance(context)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private var tickerJob: Job? = null
    private var listeningSong: Song? = null
    private var listeningMs = 0L
    private var lastListeningPositionMs = 0L
    private var listeningStatsWriteJob: Job? = null
    private var pendingInitialQueue: List<Song>? = null
    private var pendingInitialSongId: String? = null
    private var pendingPlayWhenControllerReady = false
    private var pendingLibraryQueue: List<Song>? = null
    private val knownSongs = mutableMapOf<String, Song>()
    private var nextQueueAddOperationId = 0L
    private val pendingQueueAddCounts = mutableMapOf<Long, Int>()
    private val consumedPriorityEntryIds = mutableSetOf<String>()
    private var lastCurrentPriorityEntryId: String? = null
    private var lastKnownCurrentIndex = -1
    private val pendingPriorityEntryIdsByIndex = mutableMapOf<Int, String>()
    private var priorityModeHoldActive = false
    private var shuffleSuppressedForPriority = false
    private var repeatOneSuppressedForPriority = false
    private var requestedShuffle = false
    private var requestedRepeatMode = RepeatMode.OFF

    private val playerListener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            val confirmed = pendingQueueAddCounts.filterValues { expected -> timeline.windowCount >= expected }
            confirmed.forEach { (operationId, expectedCount) ->
                Log.i(
                    QUEUE_ADD_TAG,
                    "playlist_confirmed operation=$operationId expectedCount=$expectedCount actualCount=${timeline.windowCount} reason=$reason"
                )
                pendingQueueAddCounts.remove(operationId)
            }
            mediaController?.let { controller ->
                syncUiStateFromPlayer(controller)
                reconcilePriorityPlaybackModes(controller)
                syncUiStateFromPlayer(controller)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startPositionTracker()
            } else {
                stopPositionTracker()
                updatePositionFromPlayer()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
            when (playbackState) {
                Player.STATE_READY -> {
                    _state.update { it.copy(playbackError = null) }
                    updatePositionFromPlayer()
                }
                Player.STATE_ENDED -> {
                    stopPositionTracker()
                    finishListening(skipped = false)
                    lastCurrentPriorityEntryId?.let(consumedPriorityEntryIds::add)
                    lastCurrentPriorityEntryId = null
                    mediaController?.let { reconcilePriorityPlaybackModes(it) }
                    _state.update { it.copy(isPlaying = false, currentPositionMs = it.durationMs, progress = 1f) }
                }
                Player.STATE_BUFFERING, Player.STATE_IDLE -> {
                    // Buffering atau Idle
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (pendingQueueAddCounts.isNotEmpty()) {
                Log.e(
                    QUEUE_ADD_TAG,
                    "player_error_during_queue_add pendingOperations=${pendingQueueAddCounts.keys.joinToString()} errorCode=${error.errorCode} errorName=${error.errorCodeName}"
                )
            }
            val responseCode = generateSequence(error as Throwable?) { it.cause }
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                .firstOrNull()?.responseCode
            val message = when {
                responseCode == 401 -> "Jellyfin session expired. Reconnect to continue."
                responseCode == 404 -> "This Jellyfin track is no longer available."
                responseCode == 403 -> "Jellyfin denied access to this track."
                error.message.orEmpty().contains("session expired", ignoreCase = true) -> "Jellyfin session expired. Reconnect to continue."
                error.message.orEmpty().contains("unavailable", ignoreCase = true) -> "This Jellyfin track is no longer available."
                else -> "Playback failed. Check your network or try this track again."
            }
            _state.update { it.copy(isPlaying = false, isBuffering = false, playbackError = message) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem == null) return
            val controller = mediaController
            val newIndex = controller?.currentMediaItemIndex ?: -1
            val newPriorityEntryId = priorityEntryId(mediaItem)
            val previousPriorityEntryId = lastCurrentPriorityEntryId
            val transitionedBackwards = newIndex >= 0 && lastKnownCurrentIndex >= 0 && newIndex < lastKnownCurrentIndex && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            if (!transitionedBackwards && previousPriorityEntryId != null && previousPriorityEntryId != newPriorityEntryId) {
                consumedPriorityEntryIds.add(previousPriorityEntryId)
            }
            if (!transitionedBackwards && newIndex > lastKnownCurrentIndex && lastKnownCurrentIndex >= 0) {
                for (index in (lastKnownCurrentIndex + 1)..newIndex) {
                    if (index in 0 until (controller?.mediaItemCount ?: 0)) {
                        priorityEntryId(controller!!.getMediaItemAt(index))?.let(consumedPriorityEntryIds::add)
                    }
                }
            }
            lastCurrentPriorityEntryId = newPriorityEntryId?.takeUnless(consumedPriorityEntryIds::contains)
            lastKnownCurrentIndex = newIndex
            finishListening(skipped = reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            val song = controller?.let { songForMediaItem(it, mediaItem) }
                ?: _state.value.queue.firstOrNull { it.trackIdentity == trackIdentity(mediaItem) }
                ?: songFromMediaItem(mediaItem)
            if (song.id.isNotBlank() && song.title.isNotBlank()) {
                scope.launch(Dispatchers.IO) {
                    try {
                        val track = song.toRecentlyPlayedTrack(System.currentTimeMillis())
                        val dao = database.recentlyPlayedDao()
                        dao.insert(track)
                        dao.trimToMax50()
                    } catch (e: Exception) {
                        Log.w("AudioboxPlayerController", "Failed to record recently played track", e)
                    }
                }
                beginListening(song)
            }
            _state.update {
                it.copy(
                    currentSong = song,
                    audioStreamInfo = AudioStreamInfo(),
                    durationMs = song.durationMs,
                    currentPositionMs = 0L,
                    progress = 0f,
                    currentLyricIndex = calculateActiveLyricIndex(song.lyrics, 0L),
                    isFavorite = it.favoriteSongIds.contains(song.id),
                    isLyricsSynced = song.lyrics.isNotEmpty(),
                    isLyricsLoading = false,
                    lyricsError = null,
                    plainLyricsText = null,
                    playbackError = null
                )
            }
            controller?.let {
                syncUiStateFromPlayer(it)
                reconcilePriorityPlaybackModes(it)
                syncUiStateFromPlayer(it)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            _state.value.currentSong
                ?.takeIf { it.sourceIdentity == SourceIdentity.YOUTUBE_MUSIC }
                ?.let { current ->
                    YouTubeMusicStreamResolver.cachedArtist(current.youtubeVideoId ?: current.trackIdentity.providerTrackId)
                        ?.takeIf { it.isNotBlank() && (current.artist.isBlank() || current.artist == "Unknown Artist") }
                        ?.let { artist ->
                            val updated = current.copy(artist = artist)
                            knownSongs[current.trackIdentity.stableKey] = updated
                            _state.update { state ->
                                if (state.currentSong?.trackIdentity == updated.trackIdentity) {
                                    state.copy(currentSong = updated)
                                } else state
                            }
                        }
                }
            for (group in tracks.groups) {
                if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
                    for (i in 0 until group.length) {
                        if (group.isTrackSelected(i)) {
                            val format = group.getTrackFormat(i)
                            val rawMime = format.sampleMimeType ?: ""
                            val codec = com.audiobox.player.model.AudioCapsuleFormatter.codecLabel(rawMime, format.codecs)
                            val sampleRate = format.sampleRate.coerceAtLeast(0)
                            val channelCount = format.channelCount.coerceAtLeast(0)
                            val bitDepth = when (format.pcmEncoding) {
                                C.ENCODING_PCM_16BIT -> "16-bit"
                                C.ENCODING_PCM_24BIT -> "24-bit"
                                C.ENCODING_PCM_32BIT -> "32-bit"
                                C.ENCODING_PCM_FLOAT -> "32-bit float"
                                else -> ""
                            }
                            val reportedBitrate = (if (format.averageBitrate > 0) format.averageBitrate else format.bitrate).coerceAtLeast(0) / 1000
                            val bitrate = if (reportedBitrate > 0) reportedBitrate else {
                                _state.value.currentSong
                                    ?.takeIf { it.sourceIdentity == SourceIdentity.YOUTUBE_MUSIC }
                                    ?.let { YouTubeMusicStreamResolver.cachedBitrateKbps(it.youtubeVideoId ?: it.trackIdentity.providerTrackId) }
                                    ?: 0
                            }

                            val streamInfo = AudioStreamInfo(
                                codecName = codec,
                                sampleRate = sampleRate,
                                bitDepth = bitDepth,
                                channelCount = channelCount,
                                bitrateKbps = bitrate,
                                mimeType = rawMime
                            )

                            _state.update { it.copy(audioStreamInfo = streamInfo) }
                            audioOutputManager.updateStreamInfo(streamInfo)
                            break
                        }
                    }
                }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            updatePositionFromPlayer()
        }
    }

    init {
        initializeMediaController()

        // Amati status audio output (USB DAC / bit-perfect)
        scope.launch(Dispatchers.Main) {
            audioOutputManager.outputState.collect { outputState ->
                _state.update { it.copy(audioOutputState = outputState) }
            }
        }
    }

    private fun initializeMediaController() {
        val sessionToken = SessionToken(context, ComponentName(context, AudioboxMediaService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future

        future.addListener({
            try {
                val controller = future.get()
                mediaController = controller
                controller.addListener(playerListener)

                val explicitQueue = pendingInitialQueue
                if (explicitQueue != null) {
                    val shouldStartPlayback = pendingPlayWhenControllerReady
                    setQueueInternal(
                        controller,
                        explicitQueue,
                        pendingInitialSongId,
                        priorityEntryIdsByIndex = pendingPriorityEntryIdsByIndex.toMap()
                    )
                    pendingInitialQueue = null
                    pendingInitialSongId = null
                    pendingPlayWhenControllerReady = false
                    pendingPriorityEntryIdsByIndex.clear()
                    if (shouldStartPlayback) controller.play()
                } else if (QueueOperations.shouldInitializeLibraryQueue(controller.mediaItemCount)) {
                    pendingLibraryQueue?.takeIf { it.isNotEmpty() }?.let { songs ->
                        setQueueInternal(controller, songs, songs.first().id)
                    }
                }
                pendingLibraryQueue = null
                syncUiStateFromPlayer(controller)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Updates metadata lookup while keeping the MediaSession as the source of playback truth. */
    fun updateSongCatalog(songs: List<Song>) {
        knownSongs.clear()
        songs.forEach { knownSongs[it.trackIdentity.stableKey] = it }
        mediaController?.let { controller ->
            if (controller.mediaItemCount > 0) syncUiStateFromPlayer(controller)
        }
    }

    /** The library may seed playback only when the service-owned player has no queue. */
    fun initializeQueueIfEmpty(songs: List<Song>, catalog: List<Song> = songs) {
        updateSongCatalog(catalog)
        if (songs.isEmpty()) return

        val controller = mediaController
        if (controller == null) {
            pendingLibraryQueue = songs
            return
        }

        if (QueueOperations.shouldInitializeLibraryQueue(controller.mediaItemCount)) {
            setQueueInternal(controller, songs, songs.first().id)
        } else {
            syncUiStateFromPlayer(controller)
        }
    }

    private fun syncUiStateFromPlayer(controller: MediaController) {
        val currentIndex = controller.currentMediaItemIndex
        val playerDuration = controller.duration.takeIf { it > 0L } ?: 0L
        val mediaItems = (0 until controller.mediaItemCount).map { index ->
            val mediaItem = controller.getMediaItemAt(index)
            val song = songForMediaItem(controller, mediaItem)
            if (index == currentIndex && playerDuration > 0L) song.copy(durationMs = playerDuration) else song
        }
        val playerCurrentSong = mediaItems.getOrNull(currentIndex)
        val previousCurrentSong = _state.value.currentSong
        val currentSong = if (
            playerCurrentSong != null && previousCurrentSong?.trackIdentity == playerCurrentSong.trackIdentity
        ) {
            playerCurrentSong.copy(lyrics = previousCurrentSong.lyrics)
        } else {
            playerCurrentSong
        }
        val upcomingIndices = if (controller.shuffleModeEnabled && !hasUnconsumedPriority(controller)) {
            val nextIndex = controller.nextMediaItemIndex
            buildList {
                if (nextIndex in 0 until controller.mediaItemCount && nextIndex != currentIndex) add(nextIndex)
                addAll((0 until controller.mediaItemCount).filter { it != currentIndex && it != nextIndex })
            }
        } else {
            val upcomingStart = (currentIndex + 1).coerceAtLeast(0).coerceAtMost(controller.mediaItemCount)
            (upcomingStart until controller.mediaItemCount).toList()
        }
        val upcomingItems = upcomingIndices.map { index ->
            val mediaItem = controller.getMediaItemAt(index)
            QueueDisplayItem(mediaItems[index], index, priorityEntryId(mediaItem))
        }
        val queueLayers = QueueOperations.splitUpcoming(
            upcomingItems,
            QueueDisplayItem::priorityEntryId,
            consumedPriorityEntryIds
        )
        val position = controller.currentPosition.coerceAtLeast(0L)
        val duration = playerDuration.takeIf { it > 0L } ?: currentSong?.durationMs ?: 0L
        if (!shuffleSuppressedForPriority) requestedShuffle = controller.shuffleModeEnabled
        if (!repeatOneSuppressedForPriority) {
            requestedRepeatMode = when (controller.repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                else -> RepeatMode.OFF
            }
        }
        lastKnownCurrentIndex = currentIndex
        _state.update { state ->
            state.copy(
                queue = mediaItems,
                priorityQueue = queueLayers.priority,
                basePlaybackQueue = queueLayers.base,
                currentSong = currentSong,
                isPlaying = controller.isPlaying,
                currentPositionMs = position,
                durationMs = duration,
                progress = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                isShuffle = requestedShuffle,
                repeatMode = requestedRepeatMode,
                currentLyricIndex = calculateActiveLyricIndex(currentSong?.lyrics, position),
                isFavorite = currentSong?.let { state.favoriteSongIds.contains(it.id) } ?: false,
                isLyricsSynced = currentSong?.lyrics?.isNotEmpty() == true,
                isBuffering = controller.playbackState == Player.STATE_BUFFERING
            )
        }
        if (controller.isPlaying) startPositionTracker() else stopPositionTracker()
    }

    private fun songForMediaItem(controller: MediaController, mediaItem: MediaItem): Song =
        knownSongs[trackIdentity(mediaItem).stableKey] ?: songFromMediaItem(mediaItem)

    private fun trackIdentity(mediaItem: MediaItem): com.audiobox.player.model.TrackIdentity {
        val extras = mediaItem.mediaMetadata.extras
        val source = extras?.getString(TrackIdentity.EXTRA_SOURCE_IDENTITY)
            ?.let { value -> runCatching { SourceIdentity.valueOf(value) }.getOrNull() }
            ?: if (mediaItem.mediaId.startsWith("jellyfin_")) SourceIdentity.JELLYFIN else SourceIdentity.LOCAL
        val providerTrackId = extras?.getString(TrackIdentity.EXTRA_PROVIDER_TRACK_ID)
        val itunesTrackId = extras?.getString(SongMediaItemExtras.ITUNES_TRACK_ID)
        val identityTrackId = itunesTrackId ?: providerTrackId
            ?: if (source == SourceIdentity.JELLYFIN) mediaItem.mediaId.removePrefix("jellyfin_") else mediaItem.mediaId
        return TrackIdentity(source, identityTrackId)
    }

    private fun priorityEntryId(mediaItem: MediaItem): String? =
        mediaItem.mediaMetadata.extras?.getString(TrackIdentity.EXTRA_PRIORITY_ENTRY_ID)

    private fun hasUnconsumedPriority(controller: MediaController): Boolean {
        val startIndex = controller.currentMediaItemIndex.takeIf { it >= 0 } ?: 0
        return (startIndex until controller.mediaItemCount).any { index ->
            priorityEntryId(controller.getMediaItemAt(index))?.let { it !in consumedPriorityEntryIds } == true
        }
    }

    private fun beginPriorityModeHold(controller: MediaController) {
        if (!priorityModeHoldActive) {
            requestedShuffle = controller.shuffleModeEnabled
            requestedRepeatMode = repeatModeFromPlayer(controller.repeatMode)
            priorityModeHoldActive = true
        }
        shuffleSuppressedForPriority = true
        if (controller.shuffleModeEnabled) controller.shuffleModeEnabled = false
        if (requestedRepeatMode == RepeatMode.ONE) {
            repeatOneSuppressedForPriority = true
            if (controller.repeatMode != Player.REPEAT_MODE_OFF) controller.repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    private fun reconcilePriorityPlaybackModes(controller: MediaController) {
        if (hasUnconsumedPriority(controller)) {
            beginPriorityModeHold(controller)
            _state.update { it.copy(isShuffle = requestedShuffle, repeatMode = requestedRepeatMode) }
            return
        }

        if (shuffleSuppressedForPriority) {
            controller.shuffleModeEnabled = requestedShuffle
            shuffleSuppressedForPriority = false
        }

        val currentItem = controller.currentMediaItem
        val currentIsPriority = currentItem?.let { priorityEntryId(it) != null } == true
        if (repeatOneSuppressedForPriority && !currentIsPriority) {
            controller.repeatMode = repeatModeToPlayer(requestedRepeatMode)
            repeatOneSuppressedForPriority = false
        }
        if (!shuffleSuppressedForPriority && !repeatOneSuppressedForPriority) {
            priorityModeHoldActive = false
        }
        _state.update { it.copy(isShuffle = requestedShuffle, repeatMode = requestedRepeatMode) }
    }

    private fun repeatModeFromPlayer(mode: Int): RepeatMode = when (mode) {
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        else -> RepeatMode.OFF
    }

    private fun repeatModeToPlayer(mode: RepeatMode): Int = when (mode) {
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
    }

    private fun songFromMediaItem(mediaItem: MediaItem): Song {
        val metadata = mediaItem.mediaMetadata
        val extras = metadata.extras
        val sourceIdentity = extras?.getString(TrackIdentity.EXTRA_SOURCE_IDENTITY)
            ?.let { value -> runCatching { SourceIdentity.valueOf(value) }.getOrNull() }
            ?: if (mediaItem.mediaId.startsWith("jellyfin_")) SourceIdentity.JELLYFIN else SourceIdentity.LOCAL
        val providerTrackId = extras?.getString(TrackIdentity.EXTRA_PROVIDER_TRACK_ID)
        val itunesTrackId = extras?.getString(SongMediaItemExtras.ITUNES_TRACK_ID)
        val youtubeVideoId = extras?.getString(SongMediaItemExtras.YOUTUBE_VIDEO_ID)
        val isJellyfin = sourceIdentity == SourceIdentity.JELLYFIN
        return Song(
            id = if (sourceIdentity == SourceIdentity.YOUTUBE_MUSIC) {
                itunesTrackId ?: providerTrackId ?: mediaItem.mediaId
            } else {
                mediaItem.mediaId
            },
            title = metadata.title?.toString() ?: "Unknown Track",
            artist = metadata.artist?.toString() ?: "Unknown Artist",
            album = metadata.albumTitle?.toString() ?: "Unknown Album",
            durationMs = extras?.getLong(SongMediaItemExtras.TRACK_DURATION_MS, 0L) ?: 0L,
            artworkUrl = metadata.artworkUri?.toString().orEmpty(),
            audioUrl = mediaItem.localConfiguration?.uri?.toString().orEmpty(),
            colorPalette = AlbumColorPalette(
                primary = Color.White,
                secondary = Color.LightGray,
                background = Color(0xFF0A0F1D)
            ),
            lyrics = emptyList(),
            source = sourceIdentity.legacyValue,
            jellyfinItemId = if (isJellyfin) {
                providerTrackId ?: mediaItem.mediaId.removePrefix("jellyfin_")
            } else null,
            itunesTrackId = itunesTrackId,
            youtubeVideoId = youtubeVideoId
        )
    }

    fun setQueue(songs: List<Song>, initialSongId: String? = null, autoPlay: Boolean = false) {
        if (songs.firstOrNull()?.trackIdentity != _state.value.currentSong?.trackIdentity) finishListening(skipped = true)
        val controller = mediaController
        if (controller == null) {
            resetPriorityQueueState(null)
            pendingPriorityEntryIdsByIndex.clear()
            pendingInitialQueue = songs
            pendingInitialSongId = initialSongId
            pendingPlayWhenControllerReady = autoPlay
            val initialSong = songs.find { it.id == initialSongId } ?: songs.firstOrNull()
            val initialIndex = initialSong?.let { selected -> songs.indexOfFirst { it === selected } } ?: -1
            _state.update {
                it.copy(
                    queue = songs,
                    priorityQueue = emptyList(),
                    basePlaybackQueue = songs.mapIndexedNotNull { index, song ->
                        if (index > initialIndex) QueueDisplayItem(song, index) else null
                    },
                    currentSong = initialSong,
                    durationMs = initialSong?.durationMs ?: 0L,
                    currentLyricIndex = calculateActiveLyricIndex(initialSong?.lyrics, 0L)
                )
            }
            return
        }
        setQueueInternal(controller, songs, initialSongId)
        if (autoPlay) controller.play()
    }

    private fun setQueueInternal(
        controller: MediaController,
        songs: List<Song>,
        initialSongId: String?,
        priorityEntryIdsByIndex: Map<Int, String> = emptyMap()
    ) {
        resetPriorityQueueState(controller)
        pendingPriorityEntryIdsByIndex.clear()
        val targetIndex = if (initialSongId != null) {
            songs.indexOfFirst { it.id == initialSongId }.coerceAtLeast(0)
        } else {
            0
        }
        val initialSong = if (songs.isNotEmpty()) songs[targetIndex] else null

        _state.update {
            it.copy(
                queue = songs,
                currentSong = initialSong,
                durationMs = initialSong?.durationMs ?: 0L,
                currentPositionMs = 0L,
                progress = 0f,
                currentLyricIndex = calculateActiveLyricIndex(initialSong?.lyrics, 0L)
            )
        }

        val mediaItems = songs.mapIndexed { index, song -> song.toMediaItem(priorityEntryIdsByIndex[index]) }
        controller.setMediaItems(mediaItems, targetIndex, 0L)
        controller.prepare()
        syncUiStateFromPlayer(controller)
        reconcilePriorityPlaybackModes(controller)
        syncUiStateFromPlayer(controller)
    }

    private fun resetPriorityQueueState(controller: MediaController? = mediaController) {
        if (controller != null) {
            if (shuffleSuppressedForPriority) controller.shuffleModeEnabled = requestedShuffle
            if (repeatOneSuppressedForPriority) controller.repeatMode = repeatModeToPlayer(requestedRepeatMode)
            requestedShuffle = controller.shuffleModeEnabled
            requestedRepeatMode = repeatModeFromPlayer(controller.repeatMode)
        }
        consumedPriorityEntryIds.clear()
        lastCurrentPriorityEntryId = null
        lastKnownCurrentIndex = -1
        priorityModeHoldActive = false
        shuffleSuppressedForPriority = false
        repeatOneSuppressedForPriority = false
    }

    fun play() {
        mediaController?.play()
    }

    /** Plays the selected queue occurrence without rebuilding either logical queue layer. */
    fun playQueueItem(mediaIndex: Int) {
        val controller = mediaController ?: return
        if (mediaIndex !in 0 until controller.mediaItemCount) return
        if (mediaIndex != controller.currentMediaItemIndex) finishListening(skipped = true)
        controller.seekToDefaultPosition(mediaIndex)
        controller.play()
    }

    fun pause() {
        mediaController?.pause()
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            controller.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        val currentSong = _state.value.currentSong ?: return
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(currentSong.durationMs))
        controller.seekTo(clamped)
        updatePositionFromPlayer()
    }

    fun seekToProgress(progressFraction: Float) {
        val currentSong = _state.value.currentSong ?: return
        val totalDuration = if (_state.value.durationMs > 0L) _state.value.durationMs else currentSong.durationMs
        val targetMs = (totalDuration * progressFraction.coerceIn(0f, 1f)).toLong()
        seekTo(targetMs)
    }

    fun skipNext() {
        val controller = mediaController ?: return
        if (controller.hasNextMediaItem()) {
            finishListening(skipped = true)
            controller.seekToNextMediaItem()
        } else {
            if (_state.value.repeatMode == RepeatMode.ALL && _state.value.queue.isNotEmpty()) {
                finishListening(skipped = true)
                controller.seekTo(0, 0L)
            }
        }
    }

    fun skipPrevious() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3000L) {
            controller.seekTo(0L)
        } else if (controller.hasPreviousMediaItem()) {
            finishListening(skipped = true)
            controller.seekToPreviousMediaItem()
        } else {
            controller.seekTo(0L)
        }
    }

    fun toggleShuffle() {
        val controller = mediaController ?: return
        val hasPriority = hasUnconsumedPriority(controller)
        if (hasPriority && !priorityModeHoldActive) beginPriorityModeHold(controller)
        requestedShuffle = !requestedShuffle
        if (hasPriority || shuffleSuppressedForPriority) {
            shuffleSuppressedForPriority = true
            controller.shuffleModeEnabled = false
        } else {
            shuffleSuppressedForPriority = false
            controller.shuffleModeEnabled = requestedShuffle
        }
        _state.update { it.copy(isShuffle = requestedShuffle) }
    }

    fun toggleRepeat() {
        val controller = mediaController ?: return
        val hasPriority = hasUnconsumedPriority(controller)
        if (hasPriority && !priorityModeHoldActive) beginPriorityModeHold(controller)
        val nextMode = when (requestedRepeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        requestedRepeatMode = nextMode
        if (hasPriority || repeatOneSuppressedForPriority) {
            if (nextMode == RepeatMode.ONE) {
                repeatOneSuppressedForPriority = true
                controller.repeatMode = Player.REPEAT_MODE_OFF
            } else {
                repeatOneSuppressedForPriority = false
                controller.repeatMode = repeatModeToPlayer(nextMode)
            }
        } else {
            repeatOneSuppressedForPriority = false
            controller.repeatMode = repeatModeToPlayer(nextMode)
        }
        _state.update { it.copy(repeatMode = nextMode) }
    }

    fun loadSong(song: Song, autoPlay: Boolean = true) {
        if (song.trackIdentity != _state.value.currentSong?.trackIdentity) finishListening(skipped = true)
        val controller = mediaController
        val currentQueue = _state.value.queue

        val indexInQueue = currentQueue.indexOfFirst { it.id == song.id }
        if (controller == null) {
            val queue = if (indexInQueue != -1) currentQueue else currentQueue + song
            pendingInitialQueue = queue
            pendingInitialSongId = song.id
            pendingPlayWhenControllerReady = autoPlay
            _state.update {
                it.copy(
                    queue = queue,
                    currentSong = song,
                    durationMs = song.durationMs,
                    currentPositionMs = 0L,
                    progress = 0f,
                    currentLyricIndex = calculateActiveLyricIndex(song.lyrics, 0L),
                    isFavorite = it.favoriteSongIds.contains(song.id),
                    isLyricsSynced = song.lyrics.isNotEmpty(),
                    isLyricsLoading = false,
                    lyricsError = null,
                    plainLyricsText = null,
                    playbackError = null
                )
            }
            return
        }

        if (indexInQueue != -1) {
            controller.seekToDefaultPosition(indexInQueue)
        } else {
            val newQueue = currentQueue + song
            _state.update { it.copy(queue = newQueue) }
            controller.addMediaItem(song.toMediaItem())
            controller.seekToDefaultPosition(newQueue.lastIndex)
        }

        _state.update {
            it.copy(
                currentSong = song,
                durationMs = song.durationMs,
                currentPositionMs = 0L,
                progress = 0f,
                currentLyricIndex = calculateActiveLyricIndex(song.lyrics, 0L),
                isFavorite = it.favoriteSongIds.contains(song.id),
                isLyricsSynced = song.lyrics.isNotEmpty(),
                isLyricsLoading = false,
                lyricsError = null,
                plainLyricsText = null,
                playbackError = null
            )
        }

        if (autoPlay) {
            controller.play()
        }
    }

    fun playNext(song: Song) {
        val controller = mediaController
        val current = _state.value.currentSong
        if (current == null) {
            loadSong(song, autoPlay = true)
            return
        }
        val queue = if (controller == null) pendingInitialQueue ?: pendingLibraryQueue ?: _state.value.queue else _state.value.queue
        val reportedIndex = controller?.currentMediaItemIndex ?: queue.indexOfFirst { it.trackIdentity == current.trackIdentity }
        val insertionIndex = (reportedIndex + 1).coerceAtLeast(0)
        val entryId = UUID.randomUUID().toString()
        val updatedQueue = queue.toMutableList().apply { add(insertionIndex.coerceAtMost(size), song) }
        if (controller == null) {
            shiftPendingPriorityIndicesForInsertion(insertionIndex)
            pendingPriorityEntryIdsByIndex[insertionIndex] = entryId
            pendingInitialQueue = updatedQueue
            pendingInitialSongId = current.id
            updatePendingQueueState(updatedQueue, current.id)
        } else {
            beginPriorityModeHold(controller)
            controller.addMediaItem(insertionIndex.coerceAtMost(controller.mediaItemCount), song.toMediaItem(entryId))
            syncUiStateFromPlayer(controller)
        }
    }

    fun setLyricsState(
        trackIdentity: TrackIdentity,
        syncedLines: List<LyricLine>,
        isSynced: Boolean,
        plainText: String?,
        isLoading: Boolean,
        error: String?
    ) {
        val current = _state.value.currentSong ?: return
        if (!LyricsResultPolicy.belongsToCurrentTrack(trackIdentity, current.trackIdentity)) return
        val currentState = _state.value
        val selectedLyrics = LyricsResultPolicy.prefer(
            existing = LyricsData(
                isSynced = currentState.isLyricsSynced,
                syncedLines = current.lyrics,
                plainText = currentState.plainLyricsText
            ),
            incoming = LyricsData(
                isSynced = isSynced,
                syncedLines = syncedLines,
                plainText = plainText
            )
        )
        val updatedSong = current.copy(lyrics = selectedLyrics.syncedLines)
        val activeIndex = calculateActiveLyricIndex(selectedLyrics.syncedLines, currentState.currentPositionMs)
        _state.update {
            it.copy(
                currentSong = updatedSong,
                currentLyricIndex = activeIndex,
                isLyricsSynced = selectedLyrics.isSynced,
                plainLyricsText = selectedLyrics.plainText,
                isLyricsLoading = isLoading && !selectedLyrics.isSynced,
                lyricsError = if (selectedLyrics.isSynced) null else error
            )
        }
    }

    fun addSongAndPlay(song: Song) {
        loadSong(song, autoPlay = true)
        setNowPlayingExpanded(true)
    }

    fun toggleFavorite(songId: String? = null) {
        val targetId = songId ?: _state.value.currentSong?.id ?: return
        val currentFavorites = _state.value.favoriteSongIds.toMutableSet()
        if (currentFavorites.contains(targetId)) {
            currentFavorites.remove(targetId)
        } else {
            currentFavorites.add(targetId)
        }
        val isCurrentFav = _state.value.currentSong?.id?.let { currentFavorites.contains(it) } ?: false
        _state.update {
            it.copy(
                favoriteSongIds = currentFavorites,
                isFavorite = isCurrentFav
            )
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val currentQueue = _state.value.queue.toMutableList()
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices) return
        val item = currentQueue.removeAt(fromIndex)
        currentQueue.add(toIndex, item)
        val controller = mediaController
        if (controller == null) {
            val movedPriorityId = pendingPriorityEntryIdsByIndex.remove(fromIndex)
            val shifted = pendingPriorityEntryIdsByIndex.entries.associate { (index, entryId) ->
                val adjustedIndex = when {
                    fromIndex < toIndex && index in (fromIndex + 1)..toIndex -> index - 1
                    fromIndex > toIndex && index in toIndex until fromIndex -> index + 1
                    else -> index
                }
                adjustedIndex to entryId
            }
            pendingPriorityEntryIdsByIndex.clear()
            pendingPriorityEntryIdsByIndex.putAll(shifted)
            movedPriorityId?.let { pendingPriorityEntryIdsByIndex[toIndex] = it }
            pendingInitialQueue = currentQueue
            updatePendingQueueState(currentQueue, pendingInitialSongId)
        } else {
            controller.moveMediaItem(fromIndex, toIndex)
        }
    }

    fun removeQueueItem(index: Int) {
        val currentQueue = _state.value.queue.toMutableList()
        if (index !in currentQueue.indices) return
        val removedSong = currentQueue.removeAt(index)
        val controller = mediaController
        if (controller == null) {
            val shifted = pendingPriorityEntryIdsByIndex.entries
                .filterNot { it.key == index }
                .associate { (itemIndex, entryId) -> (if (itemIndex > index) itemIndex - 1 else itemIndex) to entryId }
            pendingPriorityEntryIdsByIndex.clear()
            pendingPriorityEntryIdsByIndex.putAll(shifted)
            pendingInitialQueue = currentQueue
        }
        _state.update {
            val nextSong = if (it.currentSong?.id == removedSong.id) {
                currentQueue.firstOrNull()
            } else {
                it.currentSong
            }
            it.copy(
                queue = currentQueue,
                currentSong = nextSong
            )
        }
        if (controller != null) {
            controller.removeMediaItem(index)
        } else {
            updatePendingQueueState(currentQueue, pendingInitialSongId)
        }
    }

    fun addToQueue(song: Song) {
        val operationId = ++nextQueueAddOperationId
        val controller = mediaController
        val currentQueue = if (controller == null) pendingInitialQueue ?: pendingLibraryQueue ?: _state.value.queue else _state.value.queue
        val currentIndex = controller?.currentMediaItemIndex
            ?: _state.value.currentSong?.let { current -> currentQueue.indexOfFirst { it.trackIdentity == current.trackIdentity } }
            ?: -1
        if (controller != null && hasPendingPrioritySong(controller, song) || controller == null &&
            pendingPriorityEntryIdsByIndex.any { (index, _) -> currentQueue.getOrNull(index)?.trackIdentity == song.trackIdentity }) {
            Log.i(QUEUE_ADD_TAG, "duplicate_ignored operation=$operationId source=${song.sourceIdentity.name}")
            return
        }
        val priorityIndices = if (controller != null) {
            (0 until controller.mediaItemCount).filter { index ->
                index > currentIndex && priorityEntryId(controller.getMediaItemAt(index))
                    ?.let { it !in consumedPriorityEntryIds } == true
            }
        } else {
            pendingPriorityEntryIdsByIndex.keys.filter { it > currentIndex }
        }
        val insertionIndex = QueueOperations.priorityInsertionIndex(currentIndex, priorityIndices)
        val entryId = UUID.randomUUID().toString()
        val updatedQueue = currentQueue.toMutableList().apply { add(insertionIndex.coerceAtMost(size), song) }
        Log.d(
            QUEUE_ADD_TAG,
            "priority_insert_requested operation=$operationId source=${song.sourceIdentity.name} stateBefore=${_state.value.queue.size} targetIndex=$insertionIndex controller=${if (controller == null) "disconnected" else "connected"} playerBefore=${controller?.mediaItemCount ?: -1} changeItemsAvailable=${controller?.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) ?: false}"
        )
        if (controller == null) {
            shiftPendingPriorityIndicesForInsertion(insertionIndex)
            pendingPriorityEntryIdsByIndex[insertionIndex] = entryId
            pendingInitialQueue = updatedQueue
            pendingInitialSongId = _state.value.currentSong?.id ?: pendingInitialSongId
            pendingQueueAddCounts[operationId] = updatedQueue.size
            updatePendingQueueState(updatedQueue, pendingInitialSongId)
            Log.w(QUEUE_ADD_TAG, "operation_deferred operation=$operationId reason=controller_disconnected expectedCount=${updatedQueue.size}")
        } else {
            val playerBefore = controller.mediaItemCount
            val expectedCount = playerBefore + 1
            pendingQueueAddCounts[operationId] = expectedCount
            try {
                beginPriorityModeHold(controller)
                controller.addMediaItem(insertionIndex.coerceAtMost(playerBefore), song.toMediaItem(entryId))
                val playerAfter = controller.mediaItemCount
                Log.d(
                    QUEUE_ADD_TAG,
                    "operation_submitted operation=$operationId expectedCount=$expectedCount playerAfter=$playerAfter"
                )
                if (playerAfter >= expectedCount) {
                    pendingQueueAddCounts.remove(operationId)
                    Log.i(QUEUE_ADD_TAG, "playlist_confirmed operation=$operationId expectedCount=$expectedCount actualCount=$playerAfter source=immediate_readback")
                } else {
                    Log.w(QUEUE_ADD_TAG, "playlist_pending operation=$operationId expectedCount=$expectedCount actualCount=$playerAfter")
                }
                syncUiStateFromPlayer(controller)
                reconcilePriorityPlaybackModes(controller)
                syncUiStateFromPlayer(controller)
            } catch (error: RuntimeException) {
                pendingQueueAddCounts.remove(operationId)
                Log.e(QUEUE_ADD_TAG, "operation_failed operation=$operationId errorType=${error.javaClass.simpleName}")
                reconcilePriorityPlaybackModes(controller)
                throw error
            }
        }
    }

    /** Appends radio items after the current queue without marking them as priority tracks. */
    fun appendRadioSuggestions(songs: List<Song>) {
        if (songs.isEmpty()) return
        val controller = mediaController
        val queue = if (controller == null) pendingInitialQueue ?: pendingLibraryQueue ?: _state.value.queue else _state.value.queue
        val knownIds = queue.mapNotNull { it.youtubeVideoId ?: com.audiobox.player.data.sources.SourceResolver.directVideoId(it) }.toMutableSet()
        val additions = songs.filter { song ->
            val videoId = song.youtubeVideoId ?: com.audiobox.player.data.sources.SourceResolver.directVideoId(song)
            videoId == null || knownIds.add(videoId)
        }
        if (additions.isEmpty()) return
        val updatedQueue = RadioQueuePolicy.append(queue, additions)
        if (controller == null) {
            pendingInitialQueue = updatedQueue
            pendingInitialSongId = _state.value.currentSong?.id ?: pendingInitialSongId
            updatePendingQueueState(updatedQueue, pendingInitialSongId)
            return
        }
        controller.addMediaItems(additions.map { it.toMediaItem() })
        syncUiStateFromPlayer(controller)
    }

    private fun hasPendingPrioritySong(controller: MediaController, song: Song): Boolean {
        val startIndex = controller.currentMediaItemIndex.takeIf { it >= 0 } ?: 0
        return (startIndex until controller.mediaItemCount).any { index ->
            val item = controller.getMediaItemAt(index)
            val entryId = priorityEntryId(item)
            entryId != null && entryId !in consumedPriorityEntryIds && trackIdentity(item) == song.trackIdentity
        }
    }

    private fun shiftPendingPriorityIndicesForInsertion(insertIndex: Int) {
        val shifted = pendingPriorityEntryIdsByIndex.entries
            .associate { (index, entryId) -> (if (index >= insertIndex) index + 1 else index) to entryId }
        pendingPriorityEntryIdsByIndex.clear()
        pendingPriorityEntryIdsByIndex.putAll(shifted)
    }

    private fun updatePendingQueueState(songs: List<Song>, currentSongId: String?) {
        val currentIndex = songs.indexOfFirst { it.id == currentSongId }
        val startIndex = (currentIndex + 1).coerceAtLeast(0)
        val priorityItems = pendingPriorityEntryIdsByIndex.entries
            .filter { it.key >= startIndex }
            .sortedBy { it.key }
            .mapNotNull { (index, entryId) -> songs.getOrNull(index)?.let { QueueDisplayItem(it, index, entryId) } }
        val priorityIndices = priorityItems.map { it.mediaIndex }.toSet()
        val baseItems = songs.mapIndexedNotNull { index, song ->
            if (index >= startIndex && index !in priorityIndices) QueueDisplayItem(song, index) else null
        }
        _state.update {
            it.copy(queue = songs, priorityQueue = priorityItems, basePlaybackQueue = baseItems)
        }
    }

    fun setLyricsMode(mode: LyricsDisplayMode) {
        _state.update { it.copy(lyricsMode = mode) }
    }

    fun setNowPlayingExpanded(expanded: Boolean) {
        _state.update { it.copy(isNowPlayingExpanded = expanded) }
    }

    fun setBitPerfectRequested(enabled: Boolean) {
        audioOutputManager.setBitPerfectRequested(enabled)
    }

    private fun startPositionTracker() {
        stopPositionTracker()
        tickerJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                updatePositionFromPlayer()
                delay(200L)
            }
        }
    }

    private fun stopPositionTracker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun updatePositionFromPlayer() {
        val controller = mediaController ?: return
        val currentSong = _state.value.currentSong ?: return

        val playerPosition = controller.currentPosition.coerceAtLeast(0L)
        accumulateListening(playerPosition)
        val playerDuration = controller.duration
        val effectiveDuration = if (playerDuration > 0L) playerDuration else currentSong.durationMs
        val progress = if (effectiveDuration > 0L) {
            (playerPosition.toFloat() / effectiveDuration).coerceIn(0f, 1f)
        } else {
            0f
        }
        val lyricIndex = calculateActiveLyricIndex(currentSong.lyrics, playerPosition)

        _state.update {
            it.copy(
                currentPositionMs = playerPosition,
                durationMs = effectiveDuration,
                progress = progress,
                currentLyricIndex = lyricIndex
            )
        }
    }

    private fun beginListening(song: Song) {
        listeningSong = song
        listeningMs = 0L
        lastListeningPositionMs = 0L
        val safe = song.toRecentlyPlayedTrack(System.currentTimeMillis())
        val stats = ListeningStats(
            stableKey = safe.stableKey,
            title = safe.title,
            artist = safe.artist,
            durationMs = safe.durationMs,
            artworkUrl = safe.artworkUrl,
            source = safe.source,
            providerTrackId = safe.providerTrackId,
            youtubeVideoId = safe.youtubeVideoId,
            itunesTrackId = safe.itunesTrackId,
            lastPlayedAtMs = safe.playedAtMs
        )
        enqueueListeningStats { database.listeningStatsDao().recordPlay(stats) }
    }

    private fun accumulateListening(positionMs: Long) {
        if (listeningSong == null) {
            lastListeningPositionMs = positionMs
            return
        }
        val delta = positionMs - lastListeningPositionMs
        if (delta in 1..1_500) listeningMs += delta
        lastListeningPositionMs = positionMs
    }

    private fun finishListening(skipped: Boolean) {
        val song = listeningSong ?: return
        listeningSong = null
        val duration = song.durationMs
        val qualified = listeningMs >= 30_000L || (duration > 0L && listeningMs * 2L >= duration)
        val earlySkip = skipped && listeningMs < 15_000L
        val stableKey = song.trackIdentity.stableKey
        val listened = listeningMs
        enqueueListeningStats {
            database.listeningStatsDao().recordOutcome(
                stableKey = stableKey,
                listenMs = listened,
                completeIncrement = if (qualified && !earlySkip) 1 else 0,
                skipIncrement = if (earlySkip) 1 else 0,
                nowMs = System.currentTimeMillis()
            )
        }
        listeningMs = 0L
        lastListeningPositionMs = 0L
    }

    private fun calculateActiveLyricIndex(lyrics: List<LyricLine>?, positionMs: Long): Int {
        if (lyrics.isNullOrEmpty()) return -1
        var activeIndex = -1
        for (i in lyrics.indices) {
            if (positionMs >= lyrics[i].timestampMs) {
                activeIndex = i
            } else {
                break
            }
        }
        return activeIndex
    }

    private fun enqueueListeningStats(action: suspend () -> Unit) {
        val previous = listeningStatsWriteJob
        listeningStatsWriteJob = scope.launch(Dispatchers.IO) {
            previous?.join()
            runCatching { action() }
                .onFailure { Log.w("AudioboxPlayerController", "Failed to record listening stats", it) }
        }
    }

    fun release() {
        stopPositionTracker()
        audioOutputManager.release()
        mediaController?.let {
            it.removeListener(playerListener)
            it.release()
        }
        mediaController = null
        controllerFuture?.let {
            MediaController.releaseFuture(it)
        }
        controllerFuture = null
    }
}
