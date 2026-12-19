package com.audiobox.player.model

enum class MusicSource(val label: String) {
    LOCAL("On This Device"),
    JELLYFIN("Jellyfin Server")
}

/** Source identity for tracks; future values do not add providers to the Library UI. */
enum class SourceIdentity(val legacyValue: String) {
    LOCAL("LOCAL"),
    JELLYFIN("JELLYFIN"),
    YOUTUBE_MUSIC("YOUTUBE_MUSIC"),
    JIOSAAVN("JIOSAAVN"),
    UNKNOWN("UNKNOWN");

    companion object {
        fun fromLegacy(value: String?, jellyfinItemId: String? = null): SourceIdentity = when {
            !jellyfinItemId.isNullOrBlank() -> JELLYFIN
            value.equals("LOCAL", ignoreCase = true) || value.isNullOrBlank() -> LOCAL
            value.equals("JELLYFIN", ignoreCase = true) -> JELLYFIN
            value.equals("YOUTUBE_MUSIC", ignoreCase = true) -> YOUTUBE_MUSIC
            value.equals("JIOSAAVN", ignoreCase = true) -> JIOSAAVN
            else -> UNKNOWN
        }
    }
}

/** A provider-scoped track key; the provider ID remains untouched. */
data class TrackIdentity(
    val source: SourceIdentity,
    val providerTrackId: String
) {
    /** Length-prefixing keeps this key unambiguous even if IDs contain separators. */
    val stableKey: String
        get() = "${source.name}:${providerTrackId.length}:$providerTrackId"

    companion object {
        const val EXTRA_SOURCE_IDENTITY = "com.audiobox.player.extra.SOURCE_IDENTITY"
        const val EXTRA_PROVIDER_TRACK_ID = "com.audiobox.player.extra.PROVIDER_TRACK_ID"
        const val EXTRA_PRIORITY_ENTRY_ID = "com.audiobox.player.extra.PRIORITY_ENTRY_ID"
    }
}

enum class LibraryTab(val title: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    FOLDERS("Folders"),
    PLAYLISTS("Playlists")
}

enum class SortOrder(val label: String) {
    TITLE_ASC("Title (A-Z)"),
    ARTIST_ASC("Artist (A-Z)"),
    DATE_ADDED_DESC("Recently Added"),
    DURATION_DESC("Longest First")
}

data class Album(
    val id: String,
    val title: String,
    val artist: String,
    val trackCount: Int,
    val artworkUrl: String,
    val songs: List<Song> = emptyList(),
    val releaseYear: Int? = null,
    val artistId: Long? = null
)

data class Artist(
    val name: String,
    val trackCount: Int,
    val albumCount: Int,
    val songs: List<Song> = emptyList()
)

data class MusicFolder(
    val name: String,
    val path: String,
    val trackCount: Int,
    val songs: List<Song> = emptyList()
)

data class JellyfinPlaylist(
    val id: String,
    val name: String,
    val trackCount: Int,
    val artworkUrl: String,
    val songs: List<Song> = emptyList()
)
