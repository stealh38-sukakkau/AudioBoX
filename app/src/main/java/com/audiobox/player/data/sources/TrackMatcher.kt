package com.audiobox.player.data.sources

import com.audiobox.player.model.Song
import com.audiobox.player.model.YouTubeMusicTrackSearchResult
import java.text.Normalizer
import java.util.Locale

object TrackMatcher {
    @Volatile var durationToleranceMs: Long = 3_000L
    private val versionPattern = Regex("(?i)\\b(cover|reaction|slowed|sped\\s*up|live|remix|karaoke|instrumental|nightcore|8d|acoustic)\\b")

    fun buildQuery(artist: String, title: String): String = "$artist $title".trim()

    fun normalizeTitle(value: String): String = normalize(value)

    fun normalizeArtist(value: String): String = normalize(value
        .replace(Regex("(?i)\\s*[-–—]\\s*(topic|vevo)\\s*$"), ""))

    fun sharesArtist(targetArtist: String, candidateArtist: String?): Boolean {
        if (candidateArtist.isNullOrBlank()) return false
        val targets = artistParts(targetArtist).map(::normalizeArtist).filter(String::isNotBlank).toSet()
        val candidates = artistParts(candidateArtist).map(::normalizeArtist).filter(String::isNotBlank)
        return candidates.any { it in targets }
    }

    fun bestMatch(target: Song, candidates: List<YouTubeMusicTrackSearchResult>): YouTubeMusicTrackSearchResult? {
        val targetTitle = normalizeTitle(target.title)
        if (targetTitle.isBlank()) return null
        return candidates.mapNotNull { candidate ->
            val candidateTitle = normalizeTitle(candidate.title)
            if (candidateTitle != targetTitle || !sharesArtist(target.artist, candidate.artist)) return@mapNotNull null
            if (hasDisallowedVersion(candidate.title, target.title)) return@mapNotNull null
            val diff = if (target.durationMs > 0 && candidate.durationMs != null) {
                kotlin.math.abs(candidate.durationMs - target.durationMs).takeIf { it <= durationToleranceMs } ?: return@mapNotNull null
            } else Long.MAX_VALUE
            Match(candidate, diff)
        }.minByOrNull { it.durationDiff }?.track
    }

    private fun hasDisallowedVersion(candidateTitle: String, targetTitle: String): Boolean {
        val targetVersions = versionPattern.findAll(targetTitle).map { normalize(it.value) }.toSet()
        return versionPattern.findAll(candidateTitle).any { normalize(it.value) !in targetVersions }
    }

    private fun artistParts(value: String): List<String> = value.split(
        Regex("(?i)\\s*(?:,|&|\\bx\\b|feat\\.?|ft\\.?|featuring)\\s*")
    ).filter(String::isNotBlank)

    private fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("(?i)\\s*[-–—]\\s*(topic|vevo)\\b"), " ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim().replace(Regex("\\s+"), " ")

    private data class Match(val track: YouTubeMusicTrackSearchResult, val durationDiff: Long)
}
