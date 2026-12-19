package com.audiobox.player.data.lyrics

import com.audiobox.player.model.TrackIdentity

internal object LyricsCachePolicy {
    const val DEFAULT_TTL_MS: Long = 6L * 60L * 60L * 1_000L

    fun isFresh(cachedAtMs: Long, nowMs: Long, ttlMs: Long = DEFAULT_TTL_MS): Boolean =
        cachedAtMs > 0L && nowMs >= cachedAtMs && nowMs - cachedAtMs < ttlMs

    fun rawKey(trackIdentity: TrackIdentity, title: String, artist: String): String =
        "${trackIdentity.stableKey}|${title.trim().lowercase()}|${artist.trim().lowercase()}"
}
