package com.audiobox.player.model

import java.net.URI
import java.net.URLEncoder

object CatalogTrackUri {
    data class Metadata(val id: String, val title: String, val artist: String, val durationMs: Long)
    fun build(id: String, title: String, artist: String, durationMs: Long): URI {
        require(id.isNotBlank())
        fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        return URI("audiobox-itunes://track/${encode(id)}?n=${encode(title)}&a=${encode(artist)}&d=${durationMs.coerceAtLeast(0)}")
    }

    fun parse(uri: URI): Metadata? = runCatching {
        if (uri.scheme != "audiobox-itunes" || uri.authority != "track") return null
        fun decode(value: String) = java.net.URLDecoder.decode(value, "UTF-8")
        val id = decode(uri.rawPath.removePrefix("/")).takeIf(String::isNotBlank) ?: return null
        val query = uri.rawQuery.orEmpty().split("&").mapNotNull {
            val parts = it.split("=", limit = 2)
            if (parts.size == 2) decode(parts[0]) to decode(parts[1]) else null
        }.toMap()
        Metadata(id, query["n"].orEmpty(), query["a"].orEmpty(), query["d"]?.toLongOrNull()?.coerceAtLeast(0) ?: 0)
    }.getOrNull()
}
