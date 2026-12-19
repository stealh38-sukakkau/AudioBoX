package com.audiobox.player.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SourceIdentityTest {
    @Test
    fun legacyLocalAndJellyfinValuesMapToTypedSources() {
        assertEquals(SourceIdentity.LOCAL, SourceIdentity.fromLegacy("LOCAL"))
        assertEquals(SourceIdentity.JELLYFIN, SourceIdentity.fromLegacy("JELLYFIN"))
        assertEquals(SourceIdentity.JELLYFIN, SourceIdentity.fromLegacy(null, "server-item-42"))
    }

    @Test
    fun futureProviderIdentitiesAreRepresentableWithoutCreatingProviders() {
        assertEquals(SourceIdentity.YOUTUBE_MUSIC, SourceIdentity.fromLegacy("YOUTUBE_MUSIC"))
        assertEquals(SourceIdentity.JIOSAAVN, SourceIdentity.fromLegacy("JIOSAAVN"))
        assertEquals(SourceIdentity.UNKNOWN, SourceIdentity.fromLegacy("UNRECOGNIZED"))
    }

    @Test
    fun sameProviderTrackIdFromDifferentSourcesHasDifferentIdentity() {
        val local = TrackIdentity(SourceIdentity.LOCAL, "42")
        val jellyfin = TrackIdentity(SourceIdentity.JELLYFIN, "42")

        assertNotEquals(local, jellyfin)
        assertNotEquals(local.stableKey, jellyfin.stableKey)
    }

    @Test
    fun stableKeyIsUnambiguousWhenProviderIdContainsSeparators() {
        val first = TrackIdentity(SourceIdentity.LOCAL, "a:b")
        val second = TrackIdentity(SourceIdentity.LOCAL, "a")

        assertNotEquals(first.stableKey, second.stableKey)
        assertEquals("LOCAL:3:a:b", first.stableKey)
    }
}
