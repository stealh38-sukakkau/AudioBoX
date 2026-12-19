package com.audiobox.player.data.lyrics

import com.audiobox.player.model.LyricLine
import com.audiobox.player.model.LyricsData
import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.model.TrackIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsResultPolicyTest {
    private val synced = LyricsData(
        isSynced = true,
        syncedLines = listOf(LyricLine(1_000L, "Timed line")),
        plainText = "Plain fallback"
    )
    private val plain = LyricsData(isSynced = false, plainText = "Plain fallback")

    @Test
    fun validSyncedLyricsWinWhenPlainLyricsAreAlsoAvailable() {
        val selected = LyricsResultPolicy.normalize(synced)

        assertTrue(selected.isSynced)
        assertEquals("Timed line", selected.syncedLines.single().text)
        assertEquals("Plain fallback", selected.plainText)
    }

    @Test
    fun onlyPlainLyricsRemainUsableAsFallback() {
        val selected = LyricsResultPolicy.normalize(plain)

        assertFalse(selected.isSynced)
        assertTrue(selected.syncedLines.isEmpty())
        assertEquals("Plain fallback", selected.plainText)
    }

    @Test
    fun missingSyncedLyricsKeepPlainFallback() {
        val selected = LyricsResultPolicy.prefer(null, plain)
        assertEquals("Plain fallback", selected.plainText)
    }

    @Test
    fun malformedSyncedLyricsFallBackToPlainText() {
        val invalid = LyricsData(
            isSynced = true,
            syncedLines = listOf(LyricLine(-1L, "Invalid timestamp"), LyricLine(2_000L, "  ")),
            plainText = "Readable fallback"
        )

        val selected = LyricsResultPolicy.normalize(invalid)

        assertFalse(selected.isSynced)
        assertTrue(selected.syncedLines.isEmpty())
        assertEquals("Readable fallback", selected.plainText)
    }

    @Test
    fun cachedPlainLyricsCanBeUpgradedToSyncedLyrics() {
        val selected = LyricsResultPolicy.prefer(existing = plain, incoming = synced)
        assertTrue(selected.isSynced)
        assertEquals("Timed line", selected.syncedLines.single().text)
    }

    @Test
    fun latePlainResultCannotReplaceSelectedSyncedLyrics() {
        val selected = LyricsResultPolicy.prefer(existing = synced, incoming = plain)
        assertTrue(selected.isSynced)
        assertEquals("Timed line", selected.syncedLines.single().text)
    }

    @Test
    fun syncedCandidateOutranksHigherScoringPlainCandidate() {
        val selected = LyricsResultPolicy.bestCandidate(
            listOf(
                LyricsResultPolicy.Candidate("plain", 100, false, true),
                LyricsResultPolicy.Candidate("synced", 40, true, false)
            )
        )
        assertEquals("synced", selected)
    }

    @Test
    fun resultsAreAcceptedOnlyForTheExactSourceAwareTrack() {
        val local = TrackIdentity(SourceIdentity.LOCAL, "same-id")
        val jellyfin = TrackIdentity(SourceIdentity.JELLYFIN, "same-id")

        assertTrue(LyricsResultPolicy.belongsToCurrentTrack(local, local))
        assertFalse(LyricsResultPolicy.belongsToCurrentTrack(local, jellyfin))
        assertFalse(LyricsResultPolicy.belongsToCurrentTrack(local, null))
    }
}
