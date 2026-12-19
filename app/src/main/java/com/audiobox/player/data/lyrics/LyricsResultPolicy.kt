package com.audiobox.player.data.lyrics

import com.audiobox.player.model.LyricsData
import com.audiobox.player.model.TrackIdentity

/** Selection rules shared by LRCLIB matching, cache writes, and playback-state updates. */
internal object LyricsResultPolicy {
    data class Candidate<T>(
        val value: T,
        val matchScore: Int,
        val hasUsableSyncedLyrics: Boolean,
        val hasPlainLyrics: Boolean
    )

    fun hasUsableSyncedLyrics(data: LyricsData): Boolean =
        data.syncedLines.any { it.timestampMs >= 0L && it.text.isNotBlank() }

    fun normalize(data: LyricsData): LyricsData {
        val hasSynced = hasUsableSyncedLyrics(data)
        return data.copy(
            isSynced = hasSynced,
            syncedLines = if (hasSynced) data.syncedLines else emptyList(),
            plainText = data.plainText?.takeIf(String::isNotBlank)
        )
    }

    /** A less complete refresh can never replace already-selected timed lyrics. */
    fun prefer(existing: LyricsData?, incoming: LyricsData): LyricsData {
        val current = existing?.let(::normalize)
        val next = normalize(incoming)
        if (current != null && hasUsableSyncedLyrics(current) && !hasUsableSyncedLyrics(next)) {
            return current
        }
        return next
    }

    /** Sync quality outranks textual match score; score breaks ties within each quality. */
    fun <T> bestCandidate(candidates: List<Candidate<T>>): T? = candidates
        .filter { it.hasUsableSyncedLyrics || it.hasPlainLyrics }
        .maxWithOrNull(compareBy<Candidate<T>> { it.hasUsableSyncedLyrics }.thenBy { it.matchScore })
        ?.value

    fun belongsToCurrentTrack(result: TrackIdentity, current: TrackIdentity?): Boolean =
        current != null && result == current
}
