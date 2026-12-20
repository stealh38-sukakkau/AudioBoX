package com.audiobox.player

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import android.app.Activity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.audiobox.player.ui.components.AudioOutputSheet
import com.audiobox.player.ui.components.MiniPlayer
import com.audiobox.player.ui.components.BlurredArtworkBackground
import com.audiobox.player.ui.theme.LocalAppThemeState
import com.audiobox.player.ui.navigation.Screen
import com.audiobox.player.ui.screens.HomeScreen
import com.audiobox.player.ui.screens.AlbumDetailScreen
import com.audiobox.player.ui.screens.ArtistDetailScreen
import com.audiobox.player.ui.screens.LibraryScreen
import com.audiobox.player.ui.screens.NowPlayingScreen
import com.audiobox.player.ui.screens.SearchScreen
import com.audiobox.player.ui.screens.SettingsScreen
import com.audiobox.player.ui.components.JellyfinSettingsSheet
import com.audiobox.player.model.MusicSource
import com.audiobox.player.ui.theme.AudioboxAccent
import com.audiobox.player.ui.theme.DarkBackground
import com.audiobox.player.ui.theme.DarkCardBorder
import com.audiobox.player.ui.theme.DarkSurface
import com.audiobox.player.ui.theme.TextMuted
import com.audiobox.player.ui.theme.TextSecondary
import com.audiobox.player.ui.viewmodel.NowPlayingViewModel
import kotlin.math.abs

@Composable
fun AudioboxApp(
    viewModel: NowPlayingViewModel
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onlineSearch by viewModel.onlineSearch.collectAsStateWithLifecycle()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    // Library scanner StateFlows
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val scanMessage by viewModel.scanMessage.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val selectedSort by viewModel.selectedSort.collectAsStateWithLifecycle()
    val hasPermission by viewModel.hasStoragePermission.collectAsStateWithLifecycle()
    val sortedSongs by viewModel.sortedSongs.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val albumDetail by viewModel.albumDetail.collectAsStateWithLifecycle()
    val homeCatalog by viewModel.homeCatalog.collectAsStateWithLifecycle()
    val artistCatalog by viewModel.artistCatalog.collectAsStateWithLifecycle()
    val musicSource by viewModel.musicSource.collectAsStateWithLifecycle()
    val jfConnection by viewModel.jellyfinConnectionState.collectAsStateWithLifecycle()
    val jfSession by viewModel.jellyfinSession.collectAsStateWithLifecycle()
    val jfSavedServerUrl by viewModel.jellyfinSavedServerUrl.collectAsStateWithLifecycle()
    val jfSavedUsername by viewModel.jellyfinSavedUsername.collectAsStateWithLifecycle()
    val jfSongs by viewModel.jellyfinSongs.collectAsStateWithLifecycle()
    val jfAlbums by viewModel.jellyfinAlbums.collectAsStateWithLifecycle()
    val jfArtists by viewModel.jellyfinArtists.collectAsStateWithLifecycle()
    val jfPlaylists by viewModel.jellyfinPlaylists.collectAsStateWithLifecycle()
    val jfLoading by viewModel.isJellyfinLoading.collectAsStateWithLifecycle()
    val jfError by viewModel.jellyfinErrorMessage.collectAsStateWithLifecycle()
    val appTheme by viewModel.preferences.theme.collectAsStateWithLifecycle()
    val appLanguage by viewModel.preferences.language.collectAsStateWithLifecycle()
    val minSizeMiB by viewModel.preferences.minimumSizeMiB.collectAsStateWithLifecycle()
    val onlineLyrics by viewModel.preferences.onlineLyrics.collectAsStateWithLifecycle()
    val audioCacheLimit by viewModel.preferences.audioCacheLimitMb.collectAsStateWithLifecycle()
    val artworkCacheLimit by viewModel.preferences.artworkCacheLimitMb.collectAsStateWithLifecycle()
    val chartStorefront by viewModel.preferences.chartStorefront.collectAsStateWithLifecycle()
    val autoplayRadio by viewModel.preferences.autoplayRadioEnabled.collectAsStateWithLifecycle()
    val matchTolerance by viewModel.preferences.trackMatchToleranceSec.collectAsStateWithLifecycle()
    val dynamicColors by viewModel.preferences.dynamicColors.collectAsStateWithLifecycle()
    val atmospherePreset by viewModel.preferences.atmospherePreset.collectAsStateWithLifecycle()
    val blurredArtwork by viewModel.preferences.blurredArtwork.collectAsStateWithLifecycle()
    val jellyfinEnabled by viewModel.preferences.jellyfinEnabled.collectAsStateWithLifecycle()
    val localPlaylists by viewModel.preferences.playlists.collectAsStateWithLifecycle()
    val onlineFavorites by viewModel.onlineFavorites.collectAsStateWithLifecycle()
    val onlinePlaylists by viewModel.onlinePlaylists.collectAsStateWithLifecycle()
    val onlineEntries by viewModel.onlineEntries.collectAsStateWithLifecycle()
    val recentlyPlayed by viewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val recommendedForYou by viewModel.recommendedForYou.collectAsStateWithLifecycle()
    val selectedHomeGenre by viewModel.selectedHomeGenre.collectAsStateWithLifecycle()
    val genreCatalogTracks by viewModel.genreCatalogTracks.collectAsStateWithLifecycle()
    val isGenreCatalogLoading by viewModel.isGenreCatalogLoading.collectAsStateWithLifecycle()
    val genreCatalogError by viewModel.genreCatalogError.collectAsStateWithLifecycle()

    var showHomeOutputSheet by remember { mutableStateOf(false) }
    var showJellyfinSettings by remember { mutableStateOf(false) }
    var discoverySearchRequestId by remember { mutableStateOf(0) }
    var discoverySearchQuery by remember { mutableStateOf("") }

    // Permission launcher
    val permissionToRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        viewModel.onPermissionResult(isGranted)
    }

    // Apple Music Inspired 3-tab Bottom Navigation
    val navigationItems = listOf(Screen.Home, Screen.Library, Screen.Search, Screen.Settings)
    val effectiveSongs = sortedSongs.ifEmpty { uiState.queue }
    val density = LocalDensity.current

    fun navigateToTab(screen: Screen) {
        navController.navigate(screen.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openArtist(artistId: Long?, artistName: String) {
        if (artistId != null) {
            navController.navigate(Screen.ArtistDetail.createRoute(artistId, artistName))
        } else {
            viewModel.resolveArtistByName(artistName) { resolvedId, resolvedName ->
                navController.navigate(Screen.ArtistDetail.createRoute(resolvedId, resolvedName))
            }
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.audiobox.player.ui.components.LocalOnlineActions provides com.audiobox.player.ui.components.OnlineActions(
            onlinePlaylists, onlineFavorites.map { it.stableKey }.toSet(), viewModel::toggleOnlineFavorite,
            viewModel::addOnlineToPlaylist, viewModel::createOnlinePlaylist
        )
    ) {
    Box(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(LocalAppThemeState.current.dark))
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                if (navigationItems.any { it.route == currentRoute }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        HorizontalDivider(
                            color = Color.White.copy(alpha = 0.08f),
                            thickness = 0.75.dp
                        )
                        NavigationBar(
                            containerColor = DarkSurface.copy(alpha = 0.95f),
                            tonalElevation = 0.dp
                        ) {
                            navigationItems.forEach { screen ->
                                val selected = currentRoute == screen.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(screen) },
                                    icon = {
                                        Icon(
                                            imageVector = screen.icon,
                                            contentDescription = screen.title
                                        )
                                    },
                                    label = { Text(screen.title) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = AudioboxAccent,
                                        selectedTextColor = AudioboxAccent,
                                        indicatorColor = Color.Transparent,
                                        unselectedIconColor = TextSecondary,
                                        unselectedTextColor = TextSecondary
                                    )
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                BlurredArtworkBackground(uiState.currentSong?.artworkUrl, blurredArtwork, Modifier.fillMaxSize())
                NavHost(
                    navController = navController,
                    startDestination = Screen.Home.route,
                    modifier = Modifier.pointerInput(currentRoute) {
                        var horizontalDrag = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, dragAmount ->
                                horizontalDrag += dragAmount
                                change.consume()
                            },
                            onDragEnd = {
                                val threshold = with(density) { 96.dp.toPx() }
                                val currentIndex = navigationItems.indexOfFirst { it.route == currentRoute }
                                if (abs(horizontalDrag) >= threshold && currentIndex >= 0) {
                                    val nextIndex = if (horizontalDrag < 0f) currentIndex + 1 else currentIndex - 1
                                    navigationItems.getOrNull(nextIndex)?.let(::navigateToTab)
                                }
                                horizontalDrag = 0f
                            },
                            onDragCancel = { horizontalDrag = 0f }
                        )
                    }
                ) {
                    // 1. Apple Music Inspired Home Screen
                    composable(Screen.Home.route) {
                        LaunchedEffect(Unit) { viewModel.loadHomeCatalog() }
                        LaunchedEffect(Unit) { viewModel.refreshRecommendations() }
                        HomeScreen(
                            allSongs = effectiveSongs,
                            favoriteSongIds = uiState.favoriteSongIds,
                            audioOutputState = uiState.audioOutputState,
                            currentSongId = uiState.currentSong?.id,
                            isPlaying = uiState.isPlaying,
                            recentlyPlayedTracks = recentlyPlayed,
                            recommendedSongs = recommendedForYou,
                            selectedGenre = selectedHomeGenre,
                            genreTracks = genreCatalogTracks,
                            isGenreLoading = isGenreCatalogLoading,
                            genreError = genreCatalogError,
                            topSongs = homeCatalog.charts?.topSongs.orEmpty(),
                            topAlbums = homeCatalog.charts?.topAlbums.orEmpty(),
                            isCatalogLoading = homeCatalog.isLoading,
                            catalogError = homeCatalog.error,
                            onArtistClick = ::openArtist,
                            onGenreSelect = viewModel::selectHomeGenre,
                            onRetryGenre = viewModel::retryHomeGenre,
                            onRetryCatalog = { viewModel.loadHomeCatalog(forceRefresh = true) },
                            onSongClick = { viewModel.playSong(it) },
                            onRecentlyPlayedClick = { viewModel.playRecentlyPlayedTrack(it) },
                            onAlbumClick = { album ->
                                viewModel.openAlbumDetail(album)
                                navController.navigate(Screen.AlbumDetail.route)
                            },
                            onOpenAudioSettings = { showHomeOutputSheet = true },
                            onNavigateToLibrary = {
                                navController.navigate(Screen.Library.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        )
                    }

                    // 2. Apple Music Inspired Library Screen
                    composable(Screen.Library.route) {
                        LibraryScreen(
                            onlineFavorites = onlineFavorites, onlinePlaylists = onlinePlaylists, onlineEntries = onlineEntries,
                            onOpenOnlinePlaylist = viewModel::openOnlinePlaylist,
                            onCreateOnlinePlaylist = { viewModel.createOnlinePlaylist(it) },
                            onRemoveOnlineEntry = viewModel::removeOnlineEntry,
                            onDeleteOnlinePlaylist = viewModel::deleteOnlinePlaylist,
                            onImportPlaylist = viewModel::importYouTubePlaylist,
                            onToggleOnlineFavorite = viewModel::toggleOnlineFavorite,
                            onPlayOnlineSongs = viewModel::playOnlineLibrarySongs,
                            onOnlineArtist = ::openArtist,
                            songs = effectiveSongs,
                            albums = albums,
                            artists = artists,
                            folders = folders,
                            musicSource = if (jellyfinEnabled) musicSource else MusicSource.LOCAL,
                            jellyfinConnectionState = jfConnection,
                            jellyfinSession = jfSession,
                            jellyfinSongs = jfSongs,
                            jellyfinAlbums = jfAlbums,
                            jellyfinArtists = jfArtists,
                            jellyfinPlaylists = jfPlaylists,
                            localPlaylists = localPlaylists,
                            isJellyfinLoading = jfLoading,
                            jellyfinError = jfError,
                            currentSongId = uiState.currentSong?.id,
                            isPlaying = uiState.isPlaying,
                            isScanning = isScanning,
                            hasPermission = hasPermission,
                            selectedTab = selectedTab,
                            selectedSort = selectedSort,
                            onTabSelect = { viewModel.selectLibraryTab(it) },
                            onSortSelect = { viewModel.selectSortOrder(it) },
                            onSongClick = { viewModel.playSong(it) },
                            onAlbumClick = { album ->
                                viewModel.openAlbumDetail(album)
                                navController.navigate(Screen.AlbumDetail.route)
                            },
                            onArtistClick = { artist ->
                                openArtist(null, artist.name)
                            },
                            onFolderClick = { folder ->
                                folder.songs.firstOrNull()?.let { viewModel.playSong(it) }
                            },
                            onSelectMusicSource = { source ->
                                if (source == MusicSource.LOCAL) viewModel.selectMusicSource(source)
                                else if (jellyfinEnabled && jfSession != null) viewModel.selectMusicSource(source)
                                else if (jellyfinEnabled) showJellyfinSettings = true
                            },
                            onOpenJellyfinSettings = { showJellyfinSettings = true },
                            onRefreshJellyfin = { viewModel.refreshJellyfinMedia() },
                            onPlaylistClick = { playlist ->
                                if (playlist.songs.isNotEmpty()) viewModel.playJellyfinQueue(playlist.songs)
                            },
                            onLocalPlaylistClick = viewModel::playPlaylist,
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onAddToPlaylist = { id, song -> viewModel.addSongToPlaylist(id, song) },
                            onCreatePlaylist = { name, song -> viewModel.createPlaylist(name, song.id) },
                            onRescan = { viewModel.rescanLocalMedia() },
                            onRequestPermission = {
                                permissionLauncher.launch(permissionToRequest)
                            },
                            onOpenLocalAudio = { uri, fileName ->
                                viewModel.playLocalAudio(uri, fileName)
                            }
                        )
                    }

                    // 3. Apple Music Inspired Search Screen
                    composable(Screen.Search.route) {
                        SearchScreen(
                            catalogResults = onlineSearch.catalogResults,
                            onGenre = viewModel::searchGenre,
                            onArtist = ::openArtist,
                            onAlbum = { album ->
                                viewModel.openAlbumDetail(album)
                                navController.navigate(Screen.AlbumDetail.route)
                            },
                            allSongs = effectiveSongs,
                            jellyfinSongs = jfSongs,
                            itunesResults = onlineSearch.itunesResults,
                            youtubeFallbackResults = onlineSearch.youtubeFallbackTracks,
                            isOnlineLoading = onlineSearch.isLoading,
                            isFindingOnlineAudio = onlineSearch.isFindingAudio,
                            onlineError = onlineSearch.errorMessage,
                            onlinePlaybackMessage = onlineSearch.playbackMessage,
                            onlineDidSearch = onlineSearch.didSearch,
                            showYouTubeFallback = onlineSearch.showYouTubeFallback,
                            discoverySearchRequestId = discoverySearchRequestId,
                            discoverySearchQuery = discoverySearchQuery,
                            onOnlineQueryChanged = viewModel::searchOnline,
                            onItunesTrackClick = viewModel::playItunesSearchResult,
                            onSearchYouTubeFallback = viewModel::searchYouTubeFallback,
                            onYouTubeFallbackTrackClick = viewModel::playYouTubeFallbackTrack,
                            onSongClick = { viewModel.playSong(it) },
                            playlists = localPlaylists,
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onAddToPlaylist = { id, song -> viewModel.addSongToPlaylist(id, song) },
                            onCreatePlaylist = { name, song -> viewModel.createPlaylist(name, song.id) }
                        )
                    }
                    composable(Screen.Settings.route) {
                        SettingsScreen(
                            atmospherePreset = atmospherePreset,
                            onAtmospherePreset = viewModel.preferences::setAtmospherePreset,
                            blurredArtwork = blurredArtwork,
                            onBlurredArtwork = viewModel::setBlurredArtwork,
                            audioCacheLimitMb = audioCacheLimit, artworkCacheLimitMb = artworkCacheLimit,
                            chartStorefront = chartStorefront, autoplayRadioEnabled = autoplayRadio,
                            trackMatchToleranceSec = matchTolerance,
                            onAudioCacheLimit = viewModel::setAudioCacheLimit,
                            onArtworkCacheLimit = viewModel::setArtworkCacheLimit,
                            onChartStorefront = viewModel::setChartStorefront,
                            onAutoplayRadio = viewModel::setAutoplayRadioEnabled,
                            onTrackMatchTolerance = viewModel::setTrackMatchTolerance,
                            onClearRecentlyPlayed = viewModel::clearRecentlyPlayed,
                            onResetRecommendations = viewModel::resetRecommendations,
                            onClearMetadataCache = viewModel::clearMetadataCache,
                            theme = appTheme, language = appLanguage, minimumSizeMiB = minSizeMiB,
                            onlineLyrics = onlineLyrics, dynamicColors = dynamicColors, jellyfinEnabled = jellyfinEnabled,
                            jellyfinStatus = jfConnection.name,
                            jellyfinError = jfError,
                            playlists = localPlaylists, songs = (effectiveSongs + jfSongs).distinctBy { it.id },
                            trackCount = sortedSongs.size, albumCount = albums.size, artistCount = artists.size,
                            totalBytes = sortedSongs.sumOf { it.sizeBytes }, isScanning = isScanning, scanError = scanMessage,
                            onTheme = viewModel::setAppTheme, onLanguage = { language ->
                                viewModel.setAppLanguage(language)
                                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) (context as? Activity)?.recreate()
                            },
                            onMinimumSize = viewModel::setMinimumSizeMiB, onOnlineLyrics = viewModel::setOnlineLyrics,
                            onDynamicColors = viewModel::setDynamicColors,
                            onJellyfinEnabled = { enabled ->
                                viewModel.setJellyfinEnabled(enabled)
                                if (!enabled) {
                                    viewModel.selectMusicSource(MusicSource.LOCAL)
                                } else if (jfSession != null) {
                                    viewModel.selectMusicSource(MusicSource.JELLYFIN)
                                } else {
                                    viewModel.selectMusicSource(MusicSource.LOCAL)
                                    showJellyfinSettings = true
                                }
                            },
                            onRescan = viewModel::rescanLocalMedia,
                            onJellyfinSettings = { showJellyfinSettings = true },
                            onCreatePlaylist = { viewModel.createPlaylist(it) },
                            onRenamePlaylist = viewModel::renamePlaylist,
                            onDeletePlaylist = viewModel::deletePlaylist,
                            onRemoveFromPlaylist = viewModel::removeSongFromPlaylist,
                            onPlayPlaylist = viewModel::playPlaylist,
                            onPlayNow = viewModel::playSong,
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onAddToPlaylist = { id, song -> viewModel.addSongToPlaylist(id, song) },
                            onCreatePlaylistWithSong = { name, song -> viewModel.createPlaylist(name, song.id) },
                            onClearLyricsCache = viewModel::clearLyricsCache
                        )
                    }
                    composable(Screen.AlbumDetail.route) {
                        AlbumDetailScreen(
                            playlists = localPlaylists,
                            favoriteIds = uiState.favoriteSongIds,
                            onLocalFavorite = { song -> viewModel.toggleFavorite(song.id) },
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onAddToPlaylist = { id, song -> viewModel.addSongToPlaylist(id, song) },
                            onCreatePlaylist = { name, song -> viewModel.createPlaylist(name, song.id) },
                            album = albumDetail.album,
                            songs = albumDetail.songs,
                            isLoading = albumDetail.isLoading,
                            error = albumDetail.error,
                            onBack = { navController.popBackStack() },
                            onRetry = viewModel::retryAlbumDetail,
                            onPlayAll = { viewModel.playAlbumDetail() },
                            onShuffle = { viewModel.playAlbumDetail(shuffle = true) },
                            onSongClick = viewModel::playAlbumDetailTrack,
                            onArtistClick = { artistId, artistName ->
                                openArtist(artistId, artistName)
                            }
                        )
                    }
                    composable(
                        route = Screen.ArtistDetail.route,
                        arguments = listOf(navArgument("artistId") { type = NavType.LongType }, navArgument("artistName") { type = NavType.StringType })
                    ) { entry ->
                        val artistId = entry.arguments?.getLong("artistId") ?: 0L
                        LaunchedEffect(artistId) { viewModel.loadArtistCatalog(artistId) }
                        ArtistDetailScreen(
                            playlists = localPlaylists,
                            onPlayNext = { song ->
                                viewModel.playNext(song)
                                android.widget.Toast.makeText(context, "Playing next", android.widget.Toast.LENGTH_SHORT).show()
                            },
                            onAddToQueue = { song ->
                                viewModel.addToQueue(song)
                                android.widget.Toast.makeText(context, "Added to queue", android.widget.Toast.LENGTH_SHORT).show()
                            },
                            onAddToPlaylist = { id, song -> viewModel.addSongToPlaylist(id, song) },
                            onCreatePlaylist = { name, song -> viewModel.createPlaylist(name, song.id) },
                            onGoToAlbum = { song ->
                                if (song.albumId > 0) {
                                    viewModel.openAlbumDetail(com.audiobox.player.model.Album(
                                        id = "itunes_album_${song.albumId}", title = song.album, artist = song.artist,
                                        trackCount = 0, artworkUrl = song.artworkUrl
                                    ))
                                    navController.navigate(Screen.AlbumDetail.route)
                                }
                            },
                            initialArtistName = entry.arguments?.getString("artistName")?.let(android.net.Uri::decode) ?: "Artist",
                            details = artistCatalog.details?.takeIf { it.artistId == artistId },
                            isLoading = artistCatalog.isLoading,
                            error = artistCatalog.error,
                            onBack = { navController.popBackStack() },
                            onRetry = { viewModel.loadArtistCatalog(artistId, forceRefresh = true) },
                            onPlaySongs = viewModel::playItunesCatalogSongs,
                            onSongClick = viewModel::playSong,
                            onAlbumClick = { album ->
                                viewModel.openAlbumDetail(album)
                                navController.navigate(Screen.AlbumDetail.route)
                            }
                        )
                    }
                }

                // Apple Music Floating MiniPlayer Capsule
                AnimatedVisibility(
                    visible = uiState.currentSong != null && !uiState.isNowPlayingExpanded,
                    enter = slideInVertically(initialOffsetY = { it }),
                    exit = slideOutVertically(targetOffsetY = { it }),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                ) {
                    MiniPlayer(
                        song = uiState.currentSong,
                        isPlaying = uiState.isPlaying,
                        progress = uiState.progress,
                        onTogglePlayPause = { viewModel.togglePlayPause() },
                        onSkipNext = { viewModel.skipNext() },
                        onExpand = { viewModel.setNowPlayingExpanded(true) }
                    )
                }
            }
        }

        // Now Playing Layar Penuh Modal
        AnimatedVisibility(
            visible = uiState.isNowPlayingExpanded,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.fillMaxSize()
        ) {
            NowPlayingScreen(
                state = uiState,
                atmospherePreset = atmospherePreset,
                onAtmospherePreset = viewModel.preferences::setAtmospherePreset,
                onlineFavorite = uiState.currentSong?.takeIf { it.sourceIdentity == com.audiobox.player.model.SourceIdentity.YOUTUBE_MUSIC }
                    ?.let { song -> onlineFavorites.any { it.stableKey == song.trackIdentity.stableKey } },
                dynamicColors = dynamicColors,
                onPlayPause = { viewModel.togglePlayPause() },
                onSkipNext = { viewModel.skipNext() },
                onSkipPrevious = { viewModel.skipPrevious() },
                onSeek = { viewModel.seekToProgress(it) },
                onToggleShuffle = { viewModel.toggleShuffle() },
                onToggleRepeat = { viewModel.toggleRepeat() },
                onLyricClick = { viewModel.seekToPosition(it) },
                onLyricsModeChange = { viewModel.setLyricsMode(it) },
                onToggleBitPerfect = { viewModel.setBitPerfectRequested(it) },
                onToggleFavorite = {
                    val song = uiState.currentSong
                    if (song?.sourceIdentity == com.audiobox.player.model.SourceIdentity.YOUTUBE_MUSIC) viewModel.toggleOnlineFavorite(song)
                    else viewModel.toggleFavorite()
                },
                onQueueItemClick = { viewModel.playQueueItem(it.mediaIndex) },
                onMoveQueueItem = { from, to -> viewModel.moveQueueItem(from, to) },
                onRemoveQueueItem = { index -> viewModel.removeQueueItem(index) },
                onRetryLyrics = { viewModel.retryFetchLyrics() },
                onArtistClick = { name -> openArtist(null, name) },
                onStartRadio = viewModel::startRadio,
                isStartingRadio = onlineSearch.isFindingAudio,
                onCollapse = { viewModel.setNowPlayingExpanded(false) }
            )
        }

        // Audio Output Settings Sheet from Home Screen Quick Access
        if (showHomeOutputSheet) {
            AudioOutputSheet(
                atmospherePreset = atmospherePreset,
                onAtmospherePreset = viewModel.preferences::setAtmospherePreset,
                outputState = uiState.audioOutputState,
                streamInfo = uiState.audioStreamInfo,
                onToggleBitPerfect = { viewModel.setBitPerfectRequested(it) },
                onDismiss = { showHomeOutputSheet = false }
            )
        }
        if (showJellyfinSettings) {
            JellyfinSettingsSheet(
                connectionState = jfConnection,
                currentSession = jfSession,
                savedServerUrl = jfSavedServerUrl,
                savedUsername = jfSavedUsername,
                isLoading = jfLoading,
                errorMessage = jfError,
                onConnect = { url, user, password -> viewModel.connectJellyfin(url, user, password) { success, _ ->
                    if (success && jellyfinEnabled) viewModel.selectMusicSource(MusicSource.JELLYFIN)
                } },
                onRefresh = viewModel::refreshJellyfinMedia,
                onDisconnect = viewModel::disconnectJellyfin,
                onDismiss = { showJellyfinSettings = false }
            )
        }
    }
    }
}
