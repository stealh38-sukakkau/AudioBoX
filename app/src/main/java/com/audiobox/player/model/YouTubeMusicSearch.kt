package com.audiobox.player.model

/** Metadata-only result. It is intentionally not a Song and has no Media3/playback conversion. */
data class YouTubeMusicTrackSearchResult(
    val identity: TrackIdentity,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long?,
    val artworkUrl: String?,
    val channel: String? = null
) {
    init {
        require(identity.source == SourceIdentity.YOUTUBE_MUSIC)
    }
}

data class YouTubeMusicSearchUiState(
    val query: String = "",
    val tracks: List<YouTubeMusicTrackSearchResult> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val playbackMessage: String? = null
)

data class OnlineSearchUiState(
    val query: String = "",
    val itunesResults: List<Song> = emptyList(),
    val catalogResults: com.audiobox.player.data.catalog.CatalogSearchResults = com.audiobox.player.data.catalog.CatalogSearchResults(),
    val youtubeFallbackTracks: List<YouTubeMusicTrackSearchResult> = emptyList(),
    val isLoading: Boolean = false,
    val isFindingAudio: Boolean = false,
    val showYouTubeFallback: Boolean = false,
    val didSearch: Boolean = false,
    val errorMessage: String? = null,
    val playbackMessage: String? = null
)

/** A user-directed search shortcut; it does not claim to be provider-curated content. */
data class YouTubeMusicDiscoveryShortcut(val label: String, val query: String)
