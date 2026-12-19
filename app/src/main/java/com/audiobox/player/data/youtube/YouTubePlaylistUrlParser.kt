package com.audiobox.player.data.youtube

import java.net.URI
import java.net.URLDecoder

object YouTubePlaylistUrlParser {
    private val idPattern = Regex("(?:PL|OLAK5uy_|UU|RD|FL)[A-Za-z0-9_-]{8,}")

    fun parse(input: String): Result<String> = runCatching {
        val value = input.trim()
        val id = if (value.contains("://") || value.startsWith("www.") ||
            value.startsWith("youtube.com/") || value.startsWith("music.youtube.com/") || value.startsWith("youtu.be/")) {
            val uri = URI(if (value.contains("://")) value else "https://$value")
            require(uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) { "Enter a YouTube playlist URL." }
            require(uri.host?.lowercase() in setOf("youtube.com", "www.youtube.com", "music.youtube.com", "youtu.be")) { "Enter a YouTube or YouTube Music playlist URL." }
            uri.rawQuery.orEmpty().split('&').firstNotNullOfOrNull { part ->
                val pair = part.split('=', limit = 2)
                if (pair.size == 2 && URLDecoder.decode(pair[0], "UTF-8") == "list") URLDecoder.decode(pair[1], "UTF-8") else null
            } ?: throw IllegalArgumentException("This URL has no playlist ID. Copy the playlist link.")
        } else value
        require(id != "LM" && id != "LL" && id != "VLLM" && id != "VLLL") {
            "Personal playlists cannot be imported. Set the playlist to Public or Unlisted."
        }
        require(idPattern.matches(id)) { "Invalid playlist ID. Use a Public or Unlisted playlist link." }
        id
    }
}
