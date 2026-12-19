package com.audiobox.player.model

import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.graphics.Color
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

data class AlbumColorPalette(
    val primary: Color,
    val secondary: Color,
    val background: Color,
    val onBackground: Color = Color.White
)

object SongMediaItemExtras {
    const val ITUNES_TRACK_ID = "com.audiobox.player.extra.ITUNES_TRACK_ID"
    const val YOUTUBE_VIDEO_ID = "com.audiobox.player.extra.YOUTUBE_VIDEO_ID"
    const val TRACK_DURATION_MS = "com.audiobox.player.extra.TRACK_DURATION_MS"
}

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUrl: String,
    val audioUrl: String,
    val colorPalette: AlbumColorPalette,
    val lyrics: List<LyricLine>,
    val sizeBytes: Long = 0L,
    val mimeType: String = "audio/mpeg",
    val dateAddedSec: Long = 0L,
    val folderPath: String = "",
    val albumId: Long = -1L,
    val source: String = "LOCAL",
    val jellyfinItemId: String? = null,
    val providerChannel: String? = null,
    val filePath: String = "",
    val itunesTrackId: String? = null,
    val youtubeVideoId: String? = null
) {
    /** Typed view of the legacy source field; the stored/source-facing value remains unchanged. */
    val sourceIdentity: SourceIdentity
        get() = SourceIdentity.fromLegacy(source, jellyfinItemId)

    /** Provider ID is kept separate from [id] so existing Local/Jellyfin IDs remain compatible. */
    val trackIdentity: TrackIdentity
        get() = TrackIdentity(
            source = sourceIdentity,
            providerTrackId = when {
                sourceIdentity == SourceIdentity.JELLYFIN -> jellyfinItemId ?: id.removePrefix("jellyfin_")
                sourceIdentity == SourceIdentity.YOUTUBE_MUSIC -> itunesTrackId ?: id
                else -> id
            }
        )

    fun toMediaItem(priorityEntryId: String? = null): MediaItem {
        val identityExtras = Bundle().apply {
            putString(TrackIdentity.EXTRA_SOURCE_IDENTITY, sourceIdentity.name)
            putString(
                TrackIdentity.EXTRA_PROVIDER_TRACK_ID,
                youtubeVideoId ?: trackIdentity.providerTrackId
            )
            itunesTrackId?.let { putString(SongMediaItemExtras.ITUNES_TRACK_ID, it) }
            youtubeVideoId?.let { putString(SongMediaItemExtras.YOUTUBE_VIDEO_ID, it) }
            putLong(SongMediaItemExtras.TRACK_DURATION_MS, durationMs)
            priorityEntryId?.let { putString(TrackIdentity.EXTRA_PRIORITY_ENTRY_ID, it) }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(if (artworkUrl.isNotBlank()) Uri.parse(artworkUrl) else null)
            .setExtras(identityExtras)
            .build()

        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(when {
                youtubeVideoId?.matches(Regex("[A-Za-z0-9_-]{6,20}")) == true ->
                    Uri.parse("audiobox-youtube://track/$youtubeVideoId")
                !itunesTrackId.isNullOrBlank() && (audioUrl.isBlank() || audioUrl.startsWith("audiobox-catalog:") || audioUrl.startsWith("audiobox-itunes:")) ->
                    Uri.parse(CatalogTrackUri.build(itunesTrackId, title, artist, durationMs).toString())
                else -> Uri.parse(audioUrl)
            })
            .setMediaMetadata(metadata)
            .build()
    }
}
