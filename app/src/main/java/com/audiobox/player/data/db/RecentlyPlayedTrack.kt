package com.audiobox.player.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.compose.ui.graphics.Color
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import java.net.URI
import java.net.URLEncoder

@Entity(tableName = "recently_played_track")
data class RecentlyPlayedTrack(
    @PrimaryKey val stableKey: String,
    val source: String,
    val providerTrackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUrl: String,
    val playedAtMs: Long,
    val localAudioUri: String? = null,
    val youtubeVideoId: String? = null,
    val itunesTrackId: String? = null
)

fun Song.toRecentlyPlayedTrack(nowMs: Long): RecentlyPlayedTrack {
    val identity = trackIdentity
    return RecentlyPlayedTrack(
        stableKey = identity.stableKey,
        source = sourceIdentity.name,
        providerTrackId = identity.providerTrackId,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUrl = safeArtworkUrl(artworkUrl),
        playedAtMs = nowMs,
        localAudioUri = if (sourceIdentity == SourceIdentity.LOCAL) safeLocalAudioUri(audioUrl) else null,
        youtubeVideoId = youtubeVideoId?.takeIf { sourceIdentity == SourceIdentity.YOUTUBE_MUSIC },
        itunesTrackId = itunesTrackId?.takeIf { sourceIdentity == SourceIdentity.YOUTUBE_MUSIC }
    )
}

fun RecentlyPlayedTrack.toSong(): Song {
    val typedSource = SourceIdentity.fromLegacy(source)
    val id = when (typedSource) {
        SourceIdentity.JELLYFIN -> "jellyfin_$providerTrackId"
        SourceIdentity.YOUTUBE_MUSIC -> itunesTrackId ?: providerTrackId
        else -> providerTrackId
    }
    val uri = when (typedSource) {
        SourceIdentity.JELLYFIN -> "audiobox-jellyfin://audio/${encodePathSegment(providerTrackId)}"
        SourceIdentity.YOUTUBE_MUSIC -> youtubeVideoId?.let(::youtubeTrackUri).orEmpty()
        else -> localAudioUri.orEmpty()
    }
    return Song(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUrl = artworkUrl,
        audioUrl = uri,
        colorPalette = AlbumColorPalette(Color.White, Color.LightGray, Color(0xFF0A0F1D)),
        lyrics = emptyList(),
        source = typedSource.legacyValue,
        jellyfinItemId = providerTrackId.takeIf { typedSource == SourceIdentity.JELLYFIN },
        filePath = localAudioUri.orEmpty(),
        itunesTrackId = itunesTrackId,
        youtubeVideoId = youtubeVideoId
    )
}

private fun safeLocalAudioUri(raw: String): String? {
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in setOf("content", "file")) return null
    if (uri.rawUserInfo != null) return null
    val host = uri.host.orEmpty().lowercase()
    if (host == "googlevideo.com" || host.endsWith(".googlevideo.com")) return null
    val sensitiveQuery = Regex("(?i)(^|[&;])[^=]*(access_?token|token|auth|api.?key|signature|credential|secret|(^|[-_])sig(nature)?|expires?)[^=]*=")
    if (sensitiveQuery.containsMatchIn(uri.rawQuery.orEmpty())) return null
    return raw
}

private fun safeArtworkUrl(raw: String): String {
    val uri = runCatching { URI(raw) }.getOrNull() ?: return ""
    if (uri.host.equals("googlevideo.com", true) || uri.host.orEmpty().lowercase().endsWith(".googlevideo.com")) return ""
    if (uri.rawUserInfo != null) return ""
    val query = uri.rawQuery ?: return raw
    val sensitiveName = Regex("(?i)(access_?token|token|auth|api.?key|signature|credential|secret|(^|[-_])sig(nature)?|expires?)")
    val safeParts = query.split('&').filterNot { part -> sensitiveName.containsMatchIn(part.substringBefore('=')) }
    if (safeParts.size == query.split('&').size) return raw
    val oldQuery = "?$query"
    val replacement = safeParts.takeIf { it.isNotEmpty() }?.joinToString("&")?.let { "?$it" }.orEmpty()
    return raw.replace(oldQuery, replacement)
}

private fun youtubeTrackUri(videoId: String): String =
    "audiobox-youtube://track/${encodePathSegment(videoId)}"

private fun encodePathSegment(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
