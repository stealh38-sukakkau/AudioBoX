package com.audiobox.player.data.lyrics

import java.net.URLEncoder

/** Removes release labels and collaboration metadata that often prevent LRCLIB matches. */
fun cleanTrackTitle(title: String): String {
    var withoutBracketedText = title
    repeat(2) {
        withoutBracketedText = withoutBracketedText
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^\\]]*\\]"), " ")
            .replace(Regex("\\{[^}]*\\}"), " ")
    }

    val withoutSuffix = withoutBracketedText
        .replace(Regex("(?i)\\s+-\\s+.*\\b(official|lyric|video|audio|visualizer)\\b.*$"), "")
        .replace(Regex("(?i)\\b(feat\\.?|ft\\.?|featuring)\\b.*$"), "")
        .replace(Regex("(?:\\||//).*$"), "")

    return withoutSuffix.trim().replace(Regex("\\s{2,}"), " ")
}

/** Keeps the first credited artist, dropping collaboration credits. */
fun cleanArtistName(artist: String): String = artist
    .replace(Regex("(?i)\\s+-\\s+topic\\s*$"), "")
    .split(Regex("(?i)\\s*,\\s*|\\s*&\\s*|\\s+x\\s+|\\s+\\b(?:feat\\.?|ft\\.?|featuring)\\b.*$"))
    .firstOrNull()
    .orEmpty()
    .trim()

internal data class CleanedYouTubeLyricsMetadata(val title: String, val artist: String)

/** Cleans the two common YouTube Music title formats without changing display metadata. */
internal fun cleanYouTubeLyricsMetadata(title: String, artist: String): CleanedYouTubeLyricsMetadata {
    val cleanedArtist = cleanArtistName(artist)
    val separator = title.indexOf(" - ")
    if (separator <= 0 || separator + 3 >= title.length) {
        return CleanedYouTubeLyricsMetadata(cleanTrackTitle(title), cleanedArtist)
    }

    val titleArtist = cleanArtistName(title.substring(0, separator))
    val titlePart = title.substring(separator + 3)
    return if (cleanedArtist.isBlank() || cleanedArtist.equals(titleArtist, ignoreCase = true)) {
        CleanedYouTubeLyricsMetadata(cleanTrackTitle(titlePart), cleanedArtist.ifBlank { titleArtist })
    } else {
        CleanedYouTubeLyricsMetadata(cleanTrackTitle(title), cleanedArtist)
    }
}

internal fun artistNameCandidates(artist: String): List<String> = artist
    .split(Regex("(?i)\\s*,\\s*|\\s*&\\s*|\\s+x\\s+|\\s+feat(?:uring)?\\.?\\s*|\\s+ft\\.?\\s*"))
    .map(::cleanArtistName)
    .filter(String::isNotBlank)
    .distinctBy { it.lowercase() }

/** Builds an encoded LRCLIB direct lookup URL from cleaned track and artist metadata. */
fun buildLrclibUrl(track: String, artist: String, album: String?, durationSec: Int?): String {
    return buildLrclibUrlRaw(cleanTrackTitle(track), cleanArtistName(artist), album, durationSec)
}

internal fun buildLrclibUrlRaw(track: String, artist: String, album: String?, durationSec: Int?): String {
    val params = mutableListOf(
        "artist_name=${urlEncode(artist)}",
        "track_name=${urlEncode(track)}"
    )
    if (!album.isNullOrBlank()) params += "album_name=${urlEncode(album)}"
    if (durationSec != null) params += "duration=$durationSec"
    return "https://lrclib.net/api/get?${params.joinToString("&")}"
}

private fun urlEncode(value: String): String = URLEncoder.encode(value.trim(), Charsets.UTF_8.name())
