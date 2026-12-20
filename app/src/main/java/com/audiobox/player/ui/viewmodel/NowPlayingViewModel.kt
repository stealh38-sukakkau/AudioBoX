package com.audiobox.player.ui.viewmodel

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.audiobox.player.data.MusicRepository
import com.audiobox.player.data.ITunesSearchRepository
import com.audiobox.player.data.artist.ITunesArtistIdLookup
import com.audiobox.player.data.catalog.ITunesCatalogRepository
import com.audiobox.player.data.catalog.ITunesMusicGenre
import com.audiobox.player.data.catalog.ITunesCatalogTrack
import com.audiobox.player.data.catalog.ITunesHomeCatalogState
import com.audiobox.player.data.catalog.ITunesArtistCatalogState
import com.audiobox.player.data.sources.SourceResolver
import com.audiobox.player.data.sources.TrackMatcher
import com.audiobox.player.data.UserPreferences
import com.audiobox.player.data.AppThemeChoice
import com.audiobox.player.data.AppLanguageChoice
import com.audiobox.player.model.Album
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Artist
import com.audiobox.player.model.LibraryTab
import com.audiobox.player.model.LyricsDisplayMode
import com.audiobox.player.model.MusicFolder
import com.audiobox.player.model.NowPlayingUiState
import com.audiobox.player.model.Song
import com.audiobox.player.model.SortOrder
import com.audiobox.player.data.jellyfin.JellyfinConnectionState
import com.audiobox.player.data.jellyfin.JellyfinRepository
import com.audiobox.player.data.jellyfin.JellyfinSession
import com.audiobox.player.model.JellyfinPlaylist
import com.audiobox.player.model.MusicSource
import com.audiobox.player.data.lyrics.LyricsRepository
import com.audiobox.player.data.youtube.YouTubeMusicSearchRepository
import com.audiobox.player.data.youtube.YouTubeMusicRadioClient
import com.audiobox.player.data.youtube.toAudioBoxSong
import com.audiobox.player.data.db.AudioboxDatabase
import com.audiobox.player.data.db.RecentlyPlayedTrack
import com.audiobox.player.data.db.toOnlineFavorite
import com.audiobox.player.model.LyricLine
import com.audiobox.player.model.YouTubeMusicSearchUiState
import com.audiobox.player.model.YouTubeMusicTrackSearchResult
import com.audiobox.player.model.OnlineSearchUiState
import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.player.AudioboxPlayerController
import com.audiobox.player.player.RadioEngine
import com.audiobox.player.player.RadioAutoplayPolicy
import com.audiobox.player.player.RecommendationEngine
import com.audiobox.player.player.QueueOperations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

data class AlbumDetailUiState(
    val album: Album? = null,
    val songs: List<Song> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

class NowPlayingViewModel(
    application: Application,
    private val repository: MusicRepository,
    val preferences: UserPreferences = UserPreferences(application.applicationContext)
) : AndroidViewModel(application) {

    private val _recentlyPlayed = MutableStateFlow<List<RecentlyPlayedTrack>>(emptyList())
    val recentlyPlayed: StateFlow<List<RecentlyPlayedTrack>> = _recentlyPlayed
    private val recentlyPlayedDao = AudioboxDatabase.getInstance(application.applicationContext).recentlyPlayedDao()
    private val listeningStatsDao = AudioboxDatabase.getInstance(application.applicationContext).listeningStatsDao()
    private val onlineDao = AudioboxDatabase.getInstance(application.applicationContext).onlineLibraryDao()
    val onlineFavorites = onlineDao.observeFavorites().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val onlinePlaylists = onlineDao.observePlaylists().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _onlineEntries = MutableStateFlow<List<com.audiobox.player.data.db.OnlinePlaylistEntry>>(emptyList())
    val onlineEntries = _onlineEntries.asStateFlow()
    private var onlineEntriesJob: Job? = null
    fun openOnlinePlaylist(id: Long) {
        onlineEntriesJob?.cancel()
        onlineEntriesJob = viewModelScope.launch { onlineDao.observeEntries(id).collect { _onlineEntries.value = it } }
    }
    fun toggleOnlineFavorite(song: Song) {
        val track = song.toOnlineFavorite()
        viewModelScope.launch {
            if (onlineFavorites.value.any { it.stableKey == track.stableKey }) onlineDao.removeFavorite(track.stableKey)
            else onlineDao.putFavorite(track)
        }
    }
    fun createOnlinePlaylist(name: String, song: Song? = null) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = onlineDao.createPlaylist(com.audiobox.player.data.db.OnlinePlaylist(name = name.trim(), createdAtMs = System.currentTimeMillis()))
            if (song != null) onlineDao.addTrack(id, song.toOnlineFavorite())
        }
    }
    fun addOnlineToPlaylist(id: Long, song: Song) { viewModelScope.launch { onlineDao.addTrack(id, song.toOnlineFavorite()) } }
    fun removeOnlineEntry(id: Long, key: String) { viewModelScope.launch { onlineDao.removeEntry(id, key) } }
    fun deleteOnlinePlaylist(id: Long) { viewModelScope.launch { onlineDao.deletePlaylist(id) } }
    fun importYouTubePlaylist(input: String, onResult: (String?, Int) -> Unit) {
        val parsed = com.audiobox.player.data.youtube.YouTubePlaylistUrlParser.parse(input)
        val id = parsed.getOrElse { onResult(it.message ?: "Invalid playlist URL.", 0); return }
        viewModelScope.launch {
            com.audiobox.player.data.youtube.YouTubePublicPlaylistClient().fetch(id).fold(
                onSuccess = { playlist ->
                    try {
                        val now = System.currentTimeMillis()
                        val tracks = playlist.songs.map { it.toOnlineFavorite(now) }
                        onlineDao.importPlaylist(playlist.title, tracks, now)
                        onResult(null, tracks.size)
                    } catch (_: Exception) { onResult("Could not save the playlist.", 0) }
                },
                onFailure = { onResult(it.message ?: "Could not import playlist.", 0) }
            )
        }
    }
    fun playOnlineLibrarySongs(songs: List<Song>, shuffle: Boolean) {
        if (songs.isEmpty()) return
        cancelAutoRadio()
        val ordered = if (shuffle) songs.shuffled() else songs
        playerController.setQueue(ordered, ordered.first().id, autoPlay = true)
        playerController.setNowPlayingExpanded(true)
    }
    private val recommendationEngine = RecommendationEngine(application.applicationContext, radioEngine = RadioEngine(YouTubeMusicRadioClient(), YouTubeMusicSearchRepository()))
    private val _recommendedForYou = MutableStateFlow(recommendationEngine.cachedRecommendations())
    val recommendedForYou: StateFlow<List<Song>> = _recommendedForYou.asStateFlow()
    private var autoRadioJob: Job? = null
    private var manualRadioJob: Job? = null
    private val recentRadioSeeds = ArrayDeque<Song>()
    private var radioSeedKey: String? = null
    private var autoRadioGeneration = 0L
    private var recommendationJob: Job? = null

    init {
        viewModelScope.launch {
            recentlyPlayedDao.observeRecentlyPlayed().collect { _recentlyPlayed.value = it }
        }
    }

    private val playerController = AudioboxPlayerController(
        context = application.applicationContext,
        scope = viewModelScope
    )
    val uiState: StateFlow<NowPlayingUiState> = playerController.state

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()
    private val _scanMessage = MutableStateFlow<String?>(null)
    val scanMessage: StateFlow<String?> = _scanMessage.asStateFlow()

    private val _selectedTab = MutableStateFlow(LibraryTab.SONGS)
    val selectedTab: StateFlow<LibraryTab> = _selectedTab.asStateFlow()

    private val _selectedSort = MutableStateFlow(SortOrder.TITLE_ASC)
    val selectedSort: StateFlow<SortOrder> = _selectedSort.asStateFlow()

    private val _hasStoragePermission = MutableStateFlow(checkPermission())
    val hasStoragePermission: StateFlow<Boolean> = _hasStoragePermission.asStateFlow()

    private val _albums = MutableStateFlow<List<Album>>(emptyList())
    val albums: StateFlow<List<Album>> = _albums.asStateFlow()

    private val _artists = MutableStateFlow<List<Artist>>(emptyList())
    val artists: StateFlow<List<Artist>> = _artists.asStateFlow()

    private val _folders = MutableStateFlow<List<MusicFolder>>(emptyList())
    val folders: StateFlow<List<MusicFolder>> = _folders.asStateFlow()

    private val _albumDetail = MutableStateFlow(AlbumDetailUiState())
    val albumDetail: StateFlow<AlbumDetailUiState> = _albumDetail.asStateFlow()
    private var albumDetailJob: Job? = null

    private val _sortedSongs = MutableStateFlow<List<Song>>(emptyList())
    val sortedSongs: StateFlow<List<Song>> = _sortedSongs.asStateFlow()

    private var contentObserver: ContentObserver? = null
    private var debounceJob: Job? = null
    private var localSongCatalog: List<Song> = emptyList()

    private val lyricsRepository = LyricsRepository(application.applicationContext)
    private val itunesCatalogRepository = ITunesCatalogRepository(application.applicationContext)
    private val _homeCatalog = MutableStateFlow(ITunesHomeCatalogState())
    val homeCatalog: StateFlow<ITunesHomeCatalogState> = _homeCatalog.asStateFlow()
    private val _selectedHomeGenre = MutableStateFlow(ITunesMusicGenre.HOME_GENRES.first())
    val selectedHomeGenre: StateFlow<ITunesMusicGenre> = _selectedHomeGenre.asStateFlow()
    private val _genreCatalogTracks = MutableStateFlow<List<ITunesCatalogTrack>>(emptyList())
    val genreCatalogTracks: StateFlow<List<ITunesCatalogTrack>> = _genreCatalogTracks.asStateFlow()
    private val _isGenreCatalogLoading = MutableStateFlow(false)
    val isGenreCatalogLoading: StateFlow<Boolean> = _isGenreCatalogLoading.asStateFlow()
    private val _genreCatalogError = MutableStateFlow<String?>(null)
    val genreCatalogError: StateFlow<String?> = _genreCatalogError.asStateFlow()
    private var genreCatalogJob: Job? = null
    private val _artistCatalog = MutableStateFlow(ITunesArtistCatalogState())
    val artistCatalog: StateFlow<ITunesArtistCatalogState> = _artistCatalog.asStateFlow()
    private var catalogJob: Job? = null
    private var lyricsFetchJob: Job? = null
    private var lastFetchedTrackKey: String? = null
    private var playbackExpiryHandled = false
    private val youtubeMusicSearchRepository = YouTubeMusicSearchRepository()
    private val radioEngine = RadioEngine(YouTubeMusicRadioClient(), youtubeMusicSearchRepository)
    private val artistIdLookup = ITunesArtistIdLookup()
    private val itunesSearchRepository = ITunesSearchRepository()
    private val _onlineSearch = MutableStateFlow(OnlineSearchUiState())
    val onlineSearch: StateFlow<OnlineSearchUiState> = _onlineSearch.asStateFlow()
    private val _youtubeMusicSearch = MutableStateFlow(YouTubeMusicSearchUiState())
    val youtubeMusicSearch: StateFlow<YouTubeMusicSearchUiState> = _youtubeMusicSearch.asStateFlow()
    private var youtubeSearchJob: Job? = null
    private var youtubeSearchGeneration = 0L

    // Sumber Koleksi Musik: Lokal vs Jellyfin Server
    private val _musicSource = MutableStateFlow(MusicSource.LOCAL)
    val musicSource: StateFlow<MusicSource> = _musicSource.asStateFlow()

    // Integrasi Jellyfin
    private val jellyfinRepository = JellyfinRepository(application.applicationContext, viewModelScope)
    val jellyfinConnectionState: StateFlow<JellyfinConnectionState> = jellyfinRepository.connectionState
    val jellyfinSession: StateFlow<JellyfinSession?> = jellyfinRepository.session
    val jellyfinSavedServerUrl: StateFlow<String> = jellyfinRepository.savedServerUrl
    val jellyfinSavedUsername: StateFlow<String> = jellyfinRepository.savedUsername
    val jellyfinSongs: StateFlow<List<Song>> = jellyfinRepository.songs
    val jellyfinAlbums: StateFlow<List<Album>> = jellyfinRepository.albums
    val jellyfinArtists: StateFlow<List<Artist>> = jellyfinRepository.artists
    val jellyfinPlaylists: StateFlow<List<JellyfinPlaylist>> = jellyfinRepository.playlists
    val isJellyfinLoading: StateFlow<Boolean> = jellyfinRepository.isLoading
    val jellyfinErrorMessage: StateFlow<String?> = jellyfinRepository.errorMessage

    init {
        viewModelScope.launch {
            jellyfinSession.collect { session ->
                if (session == null) _musicSource.value = MusicSource.LOCAL
            }
        }

        // Amati antrean lagu dan perbarui kategori
        viewModelScope.launch {
            repository.getAllSongs().collect { songs ->
                localSongCatalog = songs
                updateCategoriesAndSorted(songs, _selectedSort.value)
                playerController.updateSongCatalog(songs + jellyfinSongs.value)
            }
        }

        viewModelScope.launch {
            jellyfinSongs.collect { songs ->
                playerController.updateSongCatalog(localSongCatalog + songs)
            }
        }

        // Amati perubahan lagu untuk otomatis memuat lirik via LRCLIB
        viewModelScope.launch {
            uiState.collect { state ->
                if (state.playbackError == null) playbackExpiryHandled = false
                if (!playbackExpiryHandled && state.playbackError?.contains("session expired", ignoreCase = true) == true) {
                    playbackExpiryHandled = true
                    jellyfinRepository.markSessionExpired()
                }
                val song = state.currentSong
                val trackKey = song?.trackIdentity?.stableKey
                if (radioSeedKey != null && trackKey != radioSeedKey) cancelAutoRadio()
                if (song != null && trackKey != lastFetchedTrackKey) {
                    lastFetchedTrackKey = trackKey
                    fetchLyricsForSong(song, forceRefresh = false)
                }
            }
        }

        // Pindai otomatis jika izin sudah ada
        if (_hasStoragePermission.value) {
            rescanLocalMedia()
        }

        // Pasang ContentObserver untuk deteksi perubahan MediaStore otomatis
        contentObserver = repository.registerObserver {
            debounceJob?.cancel()
            debounceJob = viewModelScope.launch(Dispatchers.IO) {
                delay(1200L) // Debounce 1.2 detik saat banyak file dimodifikasi
                rescanLocalMedia()
            }
        }
    }

    private fun checkPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(
            getApplication(),
            permission
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun onPermissionResult(isGranted: Boolean) {
        _hasStoragePermission.value = isGranted
        if (isGranted) {
            rescanLocalMedia()
        }
    }

    fun rescanLocalMedia() {
        if (!_hasStoragePermission.value) {
            _scanMessage.value = "Grant audio access in Library before scanning."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _isScanning.value = true
            _scanMessage.value = null
            try {
                val updated = repository.refreshLocalMedia()
                updateCategoriesAndSorted(updated, _selectedSort.value)
                _scanMessage.value = "Scan complete: ${updated.size} indexed tracks."
            } catch (e: Exception) {
                _scanMessage.value = e.localizedMessage ?: "Could not scan local music."
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun selectLibraryTab(tab: LibraryTab) {
        _selectedTab.value = tab
    }

    fun selectSortOrder(order: SortOrder) {
        _selectedSort.value = order
        val currentSongs = uiState.value.queue
        updateCategoriesAndSorted(currentSongs, order)
    }

    private fun updateCategoriesAndSorted(songs: List<Song>, sortOrder: SortOrder) {
        _sortedSongs.value = repository.sortSongs(songs, sortOrder)
        _albums.value = repository.getAlbums()
        _artists.value = repository.getArtists()
        _folders.value = repository.getFolders()
    }

    fun playSong(song: Song) {
        cancelAutoRadio()
        if (song.sourceIdentity == SourceIdentity.YOUTUBE_MUSIC && (!song.itunesTrackId.isNullOrBlank() || !song.youtubeVideoId.isNullOrBlank())) {
            playerController.setQueue(listOf(song), song.id, autoPlay = true)
            playerController.setNowPlayingExpanded(true)
            startAutoRadio(song)
            return
        }
        if (!song.itunesTrackId.isNullOrBlank() && song.audioUrl.isBlank()) {
            playItunesSearchResult(song)
            return
        }
        if (song.source == "JELLYFIN") {
            playJellyfinSelection(jellyfinSongs.value, song)
        } else {
            playSourceSelection(sortedSongs.value, song)
        }
    }

    fun playRecentlyPlayedTrack(song: Song) {
        cancelAutoRadio()
        if (song.sourceIdentity == SourceIdentity.YOUTUBE_MUSIC && song.youtubeVideoId.isNullOrBlank() && !song.itunesTrackId.isNullOrBlank()) {
            playItunesSearchResult(song)
            return
        }
        playerController.setQueue(listOf(song), song.id, autoPlay = true)
        playerController.setNowPlayingExpanded(true)
        startAutoRadio(song)
    }

    fun playJellyfinAlbum(album: Album) {
        val existingSongs = album.songs
        if (existingSongs.isNotEmpty()) {
            playJellyfinQueue(existingSongs)
            return
        }

        viewModelScope.launch {
            jellyfinRepository.fetchAlbumSongs(album.id).onSuccess { albumSongs ->
                if (albumSongs.isNotEmpty()) playJellyfinQueue(albumSongs)
            }
        }
    }

    fun openAlbumDetail(album: Album) {
        albumDetailJob?.cancel()
        if (album.id.startsWith("jellyfin_album_")) {
            _albumDetail.value = AlbumDetailUiState(album = album, isLoading = true)
            albumDetailJob = viewModelScope.launch {
                jellyfinRepository.fetchAlbumSongs(album.id)
                    .onSuccess { songs ->
                        _albumDetail.value = AlbumDetailUiState(
                            album = album.copy(trackCount = songs.size, songs = songs),
                            songs = songs
                        )
                    }
                    .onFailure { error ->
                        _albumDetail.value = AlbumDetailUiState(
                            album = album,
                            error = error.localizedMessage ?: "Could not load tracks for this Jellyfin album."
                        )
                    }
            }
        } else if (album.id.startsWith("itunes_album_")) {
            _albumDetail.value = AlbumDetailUiState(album = album, isLoading = true)
            albumDetailJob = viewModelScope.launch {
                runCatching { itunesCatalogRepository.albumDetails(album.id.removePrefix("itunes_album_").toLong()) }
                    .onSuccess { details -> _albumDetail.value = AlbumDetailUiState(details.album, details.tracks) }
                    .onFailure { error -> _albumDetail.value = AlbumDetailUiState(album, error = error.message ?: "Could not load this album.") }
            }
        } else {
            _albumDetail.value = AlbumDetailUiState(
                album = album.copy(trackCount = album.songs.size),
                songs = album.songs
            )
        }
    }

    fun loadHomeCatalog(forceRefresh: Boolean = false) {
        if (!forceRefresh && (_homeCatalog.value.charts != null || _homeCatalog.value.isLoading)) return
        catalogJob?.cancel()
        _homeCatalog.value = _homeCatalog.value.copy(isLoading = true, error = null)
        catalogJob = viewModelScope.launch {
            runCatching { itunesCatalogRepository.homeCharts(preferences.chartStorefront.value) }
                .onSuccess { _homeCatalog.value = ITunesHomeCatalogState(charts = it, isLoading = false) }
                .onFailure { _homeCatalog.value = _homeCatalog.value.copy(isLoading = false, error = it.message ?: "Catalog unavailable.") }
        }
    }

    fun selectHomeGenre(genre: ITunesMusicGenre) {
        if (_selectedHomeGenre.value == genre) return
        _selectedHomeGenre.value = genre
        genreCatalogJob?.cancel()
        _genreCatalogError.value = null
        if (genre.id == null) {
            _genreCatalogTracks.value = emptyList()
            _isGenreCatalogLoading.value = false
            return
        }
        _genreCatalogTracks.value = emptyList()
        loadGenreTracks(genre)
    }

    fun retryHomeGenre() {
        val genre = _selectedHomeGenre.value
        if (genre.id == null) return
        loadGenreTracks(genre)
    }

    private fun loadGenreTracks(genre: ITunesMusicGenre) {
        val genreId = genre.id ?: return
        genreCatalogJob?.cancel()
        _genreCatalogError.value = null
        _isGenreCatalogLoading.value = true
        genreCatalogJob = viewModelScope.launch {
            runCatching { itunesCatalogRepository.genreSongs(genreId, preferences.chartStorefront.value, genre.name) }
                .onSuccess { _genreCatalogTracks.value = it }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    _genreCatalogError.value = "Could not load ${genre.name} right now."
                }
            _isGenreCatalogLoading.value = false
        }
    }

    fun loadArtistCatalog(artistId: Long, forceRefresh: Boolean = false) {
        val current = _artistCatalog.value
        if (!forceRefresh && current.details?.artistId == artistId) return
        catalogJob?.cancel()
        _artistCatalog.value = ITunesArtistCatalogState(isLoading = true)
        catalogJob = viewModelScope.launch {
            runCatching { itunesCatalogRepository.artistDetails(artistId) }
                .onSuccess { _artistCatalog.value = ITunesArtistCatalogState(details = it, isLoading = false) }
                .onFailure { _artistCatalog.value = ITunesArtistCatalogState(isLoading = false, error = it.message ?: "Artist catalog unavailable.") }
        }
    }

    fun resolveArtistByName(name: String, onResolved: (Long, String) -> Unit) {
        if (name.isBlank()) return
        viewModelScope.launch {
            artistIdLookup.findArtistId(name)?.let { onResolved(it, name.trim()) }
        }
    }

    fun startRadio() {
        val seed = uiState.value.currentSong ?: return
        cancelAutoRadio()
        radioSeedKey = seed.trackIdentity.stableKey
        val generation = ++autoRadioGeneration
        _onlineSearch.update { it.copy(isFindingAudio = true, errorMessage = null, playbackMessage = null) }
        manualRadioJob = viewModelScope.launch {
            val result = radioEngine.suggestions(seed, uiState.value.queue, _recentlyPlayed.value)
            if (!com.audiobox.player.player.RadioQueuePolicy.isCurrent(
                    generation, autoRadioGeneration, seed.trackIdentity.stableKey,
                    uiState.value.currentSong?.trackIdentity?.stableKey
                )) return@launch
            val suggestions = result.getOrNull().orEmpty()
            if (suggestions.isEmpty()) {
                _onlineSearch.update {
                    it.copy(isFindingAudio = false, errorMessage = null, playbackMessage = "Radio suggestions are temporarily unavailable.")
                }
                return@launch
            }
            appendRadioForSeed(seed, suggestions)
            _onlineSearch.update {
                it.copy(isFindingAudio = false, playbackMessage = "Radio added ${suggestions.size} tracks to your queue.")
            }
        }
    }

    private fun startAutoRadio(seed: Song) {
        cancelAutoRadio()
        if (!preferences.autoplayRadioEnabled.value) return
        radioSeedKey = seed.trackIdentity.stableKey
        val generation = ++autoRadioGeneration
        autoRadioJob = viewModelScope.launch {
            val initialKey = seed.trackIdentity.stableKey
            val recentSnapshot = _recentlyPlayed.value
            val result = radioEngine.suggestions(seed, uiState.value.queue, recentSnapshot)
            if (!com.audiobox.player.player.RadioQueuePolicy.isCurrent(
                    generation, autoRadioGeneration, initialKey, uiState.value.currentSong?.trackIdentity?.stableKey
                )) return@launch
            result.getOrNull()?.let { appendRadioForSeed(seed, it) }
        }
    }

    private fun appendRadioForSeed(seed: Song, songs: List<Song>) {
        playerController.appendRadioSuggestions(songs, recentRadioSeeds.toList())
        recentRadioSeeds.removeAll { it.trackIdentity == seed.trackIdentity }
        recentRadioSeeds.addLast(seed)
        while (recentRadioSeeds.size > 15) recentRadioSeeds.removeFirst()
    }

    private fun cancelAutoRadio() {
        autoRadioJob?.cancel()
        autoRadioJob = null
        if (manualRadioJob != null) _onlineSearch.update { it.copy(isFindingAudio = false) }
        manualRadioJob?.cancel()
        manualRadioJob = null
        radioSeedKey = null
        autoRadioGeneration++
    }

    fun refreshRecommendations() {
        recommendationJob?.cancel()
        recommendationJob = viewModelScope.launch {
            runCatching {
                recommendationEngine.recommendations(listeningStatsDao.recentStats(), _recentlyPlayed.value)
            }.onSuccess { _recommendedForYou.value = it }
        }
    }

    fun retryAlbumDetail() {
        _albumDetail.value.album?.let(::openAlbumDetail)
    }

    fun playAlbumDetail(shuffle: Boolean = false) {
        cancelAutoRadio()
        val songs = _albumDetail.value.songs
        if (songs.isEmpty()) return
        if (songs.all { !it.itunesTrackId.isNullOrBlank() }) {
            playItunesCatalogSongs(songs, shuffle)
            return
        }
        val orderedSongs = if (shuffle) songs.shuffled() else songs
        playSourceSelection(orderedSongs, orderedSongs.first())
    }

    fun playAlbumDetailTrack(song: Song) {
        cancelAutoRadio()
        if (!song.itunesTrackId.isNullOrBlank()) {
            playItunesSearchResult(song, autoRadio = false)
            return
        }
        val songs = _albumDetail.value.songs
        if (songs.any { it.id == song.id }) playSourceSelection(songs, song)
    }

    fun playLocalAudio(uri: Uri, fileName: String) {
        val cleanTitle = fileName.substringBeforeLast(".")
        val localSong = Song(
            id = "local_${System.currentTimeMillis()}",
            title = cleanTitle,
            artist = "Local Device Audio",
            album = "On Device",
            durationMs = 0L,
            artworkUrl = "",
            audioUrl = uri.toString(),
            colorPalette = AlbumColorPalette(
                primary = Color(0xFF3B82F6),
                secondary = Color(0xFF8B5CF6),
                background = Color(0xFF0A0F1D)
            ),
            lyrics = emptyList()
        )
        playerController.addSongAndPlay(localSong)
    }

    fun togglePlayPause() = playerController.togglePlayPause()
    fun skipNext() { cancelAutoRadio(); playerController.skipNext() }
    fun skipPrevious() { cancelAutoRadio(); playerController.skipPrevious() }
    fun playQueueItem(mediaIndex: Int) { cancelAutoRadio(); playerController.playQueueItem(mediaIndex) }
    fun seekToProgress(progress: Float) = playerController.seekToProgress(progress)
    fun seekToPosition(positionMs: Long) = playerController.seekTo(positionMs)
    fun toggleShuffle() = playerController.toggleShuffle()
    fun toggleRepeat() = playerController.toggleRepeat()
    fun setLyricsMode(mode: LyricsDisplayMode) = playerController.setLyricsMode(mode)
    fun setNowPlayingExpanded(expanded: Boolean) = playerController.setNowPlayingExpanded(expanded)
    fun setBitPerfectRequested(enabled: Boolean) = playerController.setBitPerfectRequested(enabled)
    fun toggleFavorite(songId: String? = null) = playerController.toggleFavorite(songId)
    fun moveQueueItem(fromIndex: Int, toIndex: Int) = playerController.moveQueueItem(fromIndex, toIndex)
    fun removeQueueItem(index: Int) = playerController.removeQueueItem(index)
    fun addToQueue(song: Song) {
        Log.d("AudioBoxQueueAdd", "viewmodel_received source=${song.sourceIdentity.name}")
        playerController.addToQueue(song)
    }
    fun playNext(song: Song) = playerController.playNext(song)
    fun setMinimumSizeMiB(value: Int) {
        preferences.setMinimumSizeMiB(value)
        rescanLocalMedia()
    }
    fun setAppTheme(value: AppThemeChoice) = preferences.setTheme(value)
    fun setAppLanguage(value: AppLanguageChoice) {
        preferences.setLanguage(value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val tags = when (value) {
                AppLanguageChoice.SYSTEM -> ""
                AppLanguageChoice.INDONESIAN -> "id"
                AppLanguageChoice.ENGLISH -> "en"
            }
            getApplication<Application>().getSystemService(android.app.LocaleManager::class.java)
                ?.applicationLocales = android.os.LocaleList.forLanguageTags(tags)
        }
    }
    fun setOnlineLyrics(enabled: Boolean) {
        preferences.setOnlineLyrics(enabled)
        if (!enabled) uiState.value.currentSong?.let { fetchLyricsForSong(it, forceRefresh = false) }
    }
    fun setBlurredArtwork(enabled: Boolean) = preferences.setBlurredArtwork(enabled)
    fun setDynamicColors(enabled: Boolean) = preferences.setDynamicColors(enabled)
    fun setJellyfinEnabled(enabled: Boolean) = preferences.setJellyfinEnabled(enabled)
    fun createPlaylist(name: String, songId: String? = null) = preferences.createPlaylist(name, songId)
    fun renamePlaylist(id: String, name: String) = preferences.renamePlaylist(id, name)
    fun deletePlaylist(id: String) = preferences.deletePlaylist(id)
    fun addSongToPlaylist(playlistId: String, song: Song) = preferences.addSong(playlistId, song.id)
    fun removeSongFromPlaylist(playlistId: String, song: Song) = preferences.removeSong(playlistId, song.id)
    fun clearLyricsCache() = lyricsRepository.clearCache()
    fun clearRecentlyPlayed() { viewModelScope.launch { recentlyPlayedDao.clearAll() } }
    fun clearMetadataCache() {
        itunesCatalogRepository.clearCache()
        resetRecommendations()
    }
    fun resetRecommendations() {
        recommendationJob?.cancel()
        recommendationEngine.resetCache()
        _recommendedForYou.value = emptyList()
    }
    fun setChartStorefront(value: String) {
        preferences.setChartStorefront(value)
        _homeCatalog.value = ITunesHomeCatalogState()
        loadHomeCatalog(forceRefresh = true)
        if (_selectedHomeGenre.value.id != null) retryHomeGenre()
    }
    fun setAutoplayRadioEnabled(value: Boolean) {
        preferences.setAutoplayRadioEnabled(value)
        if (!value) cancelAutoRadio()
    }
    fun setAudioCacheLimit(value: Int) {
        preferences.setAudioCacheLimitMb(value)
        com.audiobox.player.data.AppCaches.applyAudioLimit(getApplication(), value)
    }
    fun setArtworkCacheLimit(value: Int) {
        preferences.setArtworkCacheLimitMb(value)
        com.audiobox.player.data.AppCaches.configureArtwork(getApplication(), value)
    }
    fun setTrackMatchTolerance(value: Int) {
        preferences.setTrackMatchToleranceSec(value)
        TrackMatcher.durationToleranceMs = value * 1000L
    }

    fun searchOnline(query: String) {
        youtubeSearchJob?.cancel()
        val generation = ++youtubeSearchGeneration
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) {
            _onlineSearch.value = OnlineSearchUiState()
            return
        }

        _onlineSearch.value = OnlineSearchUiState(query = normalizedQuery, isLoading = true)
        youtubeSearchJob = viewModelScope.launch {
            delay(350L)
            val result = try {
                Result.success(itunesCatalogRepository.searchCatalog(normalizedQuery))
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { Result.failure(error) }
            if (generation != youtubeSearchGeneration) return@launch
            result.onSuccess { tracks ->
                _onlineSearch.value = OnlineSearchUiState(
                    query = normalizedQuery,
                    itunesResults = tracks.songs,
                    catalogResults = tracks,
                    isLoading = false,
                    didSearch = true
                )
            }.onFailure { error ->
                _onlineSearch.value = OnlineSearchUiState(
                    query = normalizedQuery,
                    didSearch = true,
                    errorMessage = error.message ?: "Pencarian iTunes gagal."
                )
            }
        }
    }

    fun searchGenre(genre: ITunesMusicGenre) {
        youtubeSearchJob?.cancel()
        val generation = ++youtubeSearchGeneration
        val id = genre.id ?: return
        _onlineSearch.value = OnlineSearchUiState(query = genre.name, isLoading = true)
        youtubeSearchJob = viewModelScope.launch {
            try {
                val songs = itunesCatalogRepository.genreSongs(id, preferences.chartStorefront.value, genre.name).map { it.song }
                if (generation == youtubeSearchGeneration) _onlineSearch.value = OnlineSearchUiState(
                    query = genre.name, itunesResults = songs,
                    catalogResults = com.audiobox.player.data.catalog.CatalogSearchResults(songs = songs), didSearch = true
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (generation == youtubeSearchGeneration) _onlineSearch.value = OnlineSearchUiState(query = genre.name, didSearch = true, errorMessage = "Genre unavailable. Try again.")
            }
        }
    }

    fun searchYouTubeFallback(query: String) {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) return
        youtubeSearchJob?.cancel()
        val generation = ++youtubeSearchGeneration
        _onlineSearch.update {
            it.copy(
                showYouTubeFallback = true,
                isLoading = true,
                isFindingAudio = false,
                youtubeFallbackTracks = emptyList(),
                errorMessage = null
            )
        }
        youtubeSearchJob = viewModelScope.launch {
            val result = youtubeMusicSearchRepository.searchAudio(normalizedQuery)
            if (generation != youtubeSearchGeneration) return@launch
            result.onSuccess { tracks ->
                _onlineSearch.update {
                    it.copy(
                        showYouTubeFallback = true,
                        isLoading = false,
                        didSearch = true,
                        youtubeFallbackTracks = tracks.filter(::isAllowedYoutubeFallback)
                    )
                }
            }.onFailure { error ->
                _onlineSearch.update {
                    it.copy(isLoading = false, errorMessage = error.message ?: "Pencarian YouTube gagal.")
                }
            }
        }
    }

    fun playItunesSearchResult(song: Song, autoRadio: Boolean = true) {
        cancelAutoRadio()
        youtubeSearchJob?.cancel()
        val generation = ++youtubeSearchGeneration
        val query = TrackMatcher.buildQuery(song.artist, song.title)
        _onlineSearch.update {
            it.copy(isFindingAudio = true, errorMessage = null, playbackMessage = "Mencari audio YouTube untuk ${song.title}…")
        }
        youtubeSearchJob = viewModelScope.launch {
            val result = youtubeMusicSearchRepository.searchAudio(query)
            if (generation != youtubeSearchGeneration) return@launch
            val candidates = result.getOrNull().orEmpty()
            val audio = SourceResolver.matchExternal(song, candidates)
            val videoId = SourceResolver.resolveVideoId(song, candidates)
            if (audio == null || videoId == null) {
                _onlineSearch.update {
                    it.copy(isFindingAudio = false, errorMessage = "Tidak ditemukan audio YouTube yang cocok.", playbackMessage = null)
                }
                return@launch
            }

            val itunesTrackId = song.itunesTrackId ?: song.id
            val playableSong = song.copy(
                id = itunesTrackId,
                audioUrl = Uri.Builder()
                    .scheme("audiobox-youtube")
                    .authority("track")
                    .appendPath(videoId)
                    .appendQueryParameter("title", song.title)
                    .appendQueryParameter("artist", song.artist)
                    .appendQueryParameter("durationMs", song.durationMs.toString())
                    .appendQueryParameter("isVideo", "false")
                    .build().toString(),
                source = SourceIdentity.YOUTUBE_MUSIC.legacyValue,
                providerChannel = audio.channel,
                itunesTrackId = itunesTrackId,
                youtubeVideoId = videoId
            )
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { com.audiobox.player.data.youtube.YouTubeMusicStreamResolver.resolve(getApplication(), videoId) }
            }
            playerController.setQueue(listOf(playableSong), playableSong.id, autoPlay = true)
            playerController.setNowPlayingExpanded(true)
            if (autoRadio) startAutoRadio(playableSong)
            _onlineSearch.update { it.copy(isFindingAudio = false, playbackMessage = "Playing in AudioBoX") }
        }
    }

    fun playItunesCatalogSongs(songs: List<Song>, shuffle: Boolean = false) {
        cancelAutoRadio()
        val selected = if (shuffle) songs.shuffled() else songs
        if (selected.isEmpty()) return
        youtubeSearchJob?.cancel()
        val generation = ++youtubeSearchGeneration
        _onlineSearch.update { it.copy(isFindingAudio = true, errorMessage = null) }
        youtubeSearchJob = viewModelScope.launch {
            val playable = mutableListOf<Song>()
            for (song in selected) {
                val candidates = youtubeMusicSearchRepository.searchAudio(TrackMatcher.buildQuery(song.artist, song.title)).getOrNull().orEmpty()
                val match = SourceResolver.matchExternal(song, candidates) ?: continue
                val videoId = SourceResolver.resolveVideoId(song, candidates) ?: continue
                val uri = Uri.Builder().scheme("audiobox-youtube").authority("track").appendPath(videoId)
                    .appendQueryParameter("title", song.title).appendQueryParameter("artist", song.artist)
                    .appendQueryParameter("durationMs", song.durationMs.toString()).appendQueryParameter("isVideo", "false").build().toString()
                playable += song.copy(
                    id = song.itunesTrackId ?: song.id,
                    audioUrl = uri,
                    source = SourceIdentity.YOUTUBE_MUSIC.legacyValue,
                    youtubeVideoId = videoId
                )
            }
            if (generation != youtubeSearchGeneration) return@launch
            if (playable.isEmpty()) {
                _onlineSearch.update { it.copy(isFindingAudio = false, errorMessage = "Tidak ditemukan audio YouTube yang cocok.") }
                return@launch
            }
            playerController.setQueue(playable, playable.first().id, autoPlay = true)
            playerController.setNowPlayingExpanded(true)
            _onlineSearch.update { it.copy(isFindingAudio = false, playbackMessage = "Playing in AudioBoX") }
        }
    }

    fun playYouTubeFallbackTrack(track: YouTubeMusicTrackSearchResult) {
        playYouTubeMusicTrack(track)
    }

    private fun isAllowedYoutubeFallback(track: YouTubeMusicTrackSearchResult): Boolean {
        val banned = Regex("(?i)\\b(cover|reaction|slowed|sped\\s*up|live)\\b")
        return !banned.containsMatchIn(track.title)
    }

    private fun playYouTubeMusicTrack(track: YouTubeMusicTrackSearchResult) {
        val song = track.toAudioBoxSong()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                com.audiobox.player.data.youtube.YouTubeMusicStreamResolver.resolve(
                    getApplication(),
                    track.identity.providerTrackId
                )
            }
        }
        playerController.setQueue(listOf(song), song.id, autoPlay = true)
        playerController.setNowPlayingExpanded(true)
        startAutoRadio(song)
        _onlineSearch.update { it.copy(playbackMessage = "Playing in AudioBoX") }
    }

    fun retryFetchLyrics() {
        val song = uiState.value.currentSong ?: return
        fetchLyricsForSong(song, forceRefresh = true)
    }

    private fun fetchLyricsForSong(song: Song, forceRefresh: Boolean) {
        lyricsFetchJob?.cancel()

        if (!preferences.onlineLyrics.value && song.lyrics.isEmpty()) {
            val cached = lyricsRepository.getCachedLyrics(song)
            playerController.setLyricsState(
                trackIdentity = song.trackIdentity,
                syncedLines = cached?.syncedLines.orEmpty(),
                isSynced = cached?.isSynced == true,
                plainText = cached?.plainText,
                isLoading = false,
                error = null
            )
            return
        }

        // Jika lagu sudah memiliki lirik bawaan dan bukan refresh paksa, gunakan langsung
        if (song.lyrics.isNotEmpty() && !forceRefresh) {
            playerController.setLyricsState(
                trackIdentity = song.trackIdentity,
                syncedLines = song.lyrics,
                isSynced = true,
                plainText = null,
                isLoading = false,
                error = null
            )
            return
        }

        lyricsFetchJob = viewModelScope.launch(Dispatchers.IO) {
            playerController.setLyricsState(
                trackIdentity = song.trackIdentity,
                syncedLines = uiState.value.currentSong
                    ?.takeIf { it.trackIdentity == song.trackIdentity }
                    ?.lyrics.orEmpty(),
                isSynced = false,
                plainText = uiState.value.plainLyricsText,
                isLoading = true,
                error = null
            )

            val result = lyricsRepository.getLyrics(song, forceRefresh = forceRefresh)
            result.onSuccess { data ->
                playerController.setLyricsState(
                    trackIdentity = song.trackIdentity,
                    syncedLines = data.syncedLines,
                    isSynced = data.isSynced,
                    plainText = data.plainText,
                    isLoading = false,
                    error = null
                )
            }.onFailure { exception ->
                playerController.setLyricsState(
                    trackIdentity = song.trackIdentity,
                    syncedLines = emptyList(),
                    isSynced = false,
                    plainText = null,
                    isLoading = false,
                    error = exception.message ?: "Lirik tidak tersedia"
                )
            }
        }
    }

    // Jellyfin Actions
    fun selectMusicSource(source: MusicSource) {
        _musicSource.value = source
    }

    fun connectJellyfin(
        serverUrl: String,
        username: String,
        password: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            val result = jellyfinRepository.connect(serverUrl, username, password)
            result.onSuccess {
                onComplete(true, null)
            }.onFailure { error ->
                onComplete(false, error.message ?: "Koneksi gagal")
            }
        }
    }

    fun disconnectJellyfin() {
        viewModelScope.launch {
            jellyfinRepository.disconnect()
            _musicSource.value = MusicSource.LOCAL
        }
    }

    fun refreshJellyfinMedia() {
        viewModelScope.launch {
            jellyfinRepository.refreshAll()
        }
    }

    fun clearJellyfinError() {
        jellyfinRepository.clearError()
    }

    fun playJellyfinQueue(songs: List<Song>, startSongId: String? = null) {
        cancelAutoRadio()
        val selected = if (startSongId == null) {
            songs.firstOrNull()
        } else {
            songs.firstOrNull { it.id == startSongId }
        } ?: return
        playJellyfinSelection(songs, selected)
    }

    private fun playJellyfinSelection(candidates: List<Song>, selected: Song) {
        if (selected.source != "JELLYFIN") return
        playSourceSelection(candidates, selected)
    }

    private fun playSourceSelection(candidates: List<Song>, selected: Song) {
        val selection = QueueOperations.sourceQueueForSelection(
            candidates = candidates,
            selected = selected,
            idOf = { it.id },
            sourceOf = { it.source }
        )
        playerController.setQueue(selection.items, selection.items[selection.index].id, autoPlay = true)
        playerController.setNowPlayingExpanded(true)
        if (RadioAutoplayPolicy.shouldStartForSingleTrack(selection.items.size == 1, selection.items.size)) startAutoRadio(selected)
    }
    fun playPlaylist(songs: List<Song>) {
        cancelAutoRadio()
        if (songs.isNotEmpty()) {
            playerController.setQueue(songs, songs.first().id, autoPlay = true)
            playerController.setNowPlayingExpanded(true)
        }
    }

    override fun onCleared() {
        super.onCleared()
        lyricsFetchJob?.cancel()
        youtubeSearchJob?.cancel()
        autoRadioJob?.cancel()
        recommendationJob?.cancel()
        genreCatalogJob?.cancel()
        contentObserver?.let { repository.unregisterObserver(it) }
        playerController.release()
    }
}
