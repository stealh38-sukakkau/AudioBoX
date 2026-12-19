package com.audiobox.player.data.youtube

import androidx.compose.ui.graphics.Color
import android.util.Log
import com.audiobox.player.data.lyrics.cleanYouTubeLyricsMetadata
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.model.YouTubeMusicTrackSearchResult

internal fun YouTubeMusicTrackSearchResult.toAudioBoxSong(): Song {
    runCatching { Log.i(
        "YouTubeMusicLyrics",
        "Raw YT metadata videoId='${identity.providerTrackId}' title='$title' artist='$artist' channel='${channel ?: "<not provided>"}' durationMs=$durationMs"
    ) }
    val cleaned = cleanYouTubeLyricsMetadata(title, artist.orEmpty())
    runCatching { Log.i(
        "YouTubeMusicLyrics",
        "After cleanForLrclib videoId='${identity.providerTrackId}' title='${cleaned.title}' artist='${cleaned.artist}' channel='${channel ?: "<not provided>"}'"
    ) }
    return Song(
        id = identity.providerTrackId,
        title = title,
        artist = artist.orEmpty(),
        album = album.orEmpty().ifBlank { "YouTube Music" },
        durationMs = durationMs ?: 0L,
        artworkUrl = artworkUrl.orEmpty(),
        audioUrl = "audiobox-youtube://track/${identity.providerTrackId}",
        colorPalette = AlbumColorPalette(
            primary = Color.White,
            secondary = Color.LightGray,
            background = Color(0xFF0A0F1D)
        ),
        lyrics = emptyList(),
        source = SourceIdentity.YOUTUBE_MUSIC.legacyValue,
        mimeType = "audio/*",
        providerChannel = channel
    )
}
