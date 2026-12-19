package com.audiobox.player.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicProviderRegistryTest {
    @Test
    fun registryUsesUniqueCanonicalSourceIdentities() {
        val identities = MusicProviderRegistry.providers.map { it.identity }

        assertEquals(identities.size, identities.toSet().size)
        assertEquals(
            setOf(SourceIdentity.LOCAL, SourceIdentity.JELLYFIN, SourceIdentity.YOUTUBE_MUSIC, SourceIdentity.JIOSAAVN),
            identities.toSet()
        )
        assertNull(MusicProviderRegistry.get(SourceIdentity.UNKNOWN))
    }

    @Test
    fun localCapabilitiesReflectExistingAppFlows() {
        val local = requireNotNull(MusicProviderRegistry.get(SourceIdentity.LOCAL))

        assertEquals(ProviderAvailability.AVAILABLE, local.availability)
        assertEquals(ProviderConfigurationSupport.NOT_REQUIRED, local.configurationSupport)
        assertEquals(ProviderImplementationStatus.IMPLEMENTED, local.implementationStatus)
        assertTrue(local.capabilities.search)
        assertTrue(local.capabilities.homeDiscovery)
        assertTrue(local.capabilities.libraryBrowsing)
        assertTrue(local.capabilities.favorites)
        assertTrue(local.capabilities.playlists)
        assertTrue(local.capabilities.albumBrowsing)
        assertTrue(local.capabilities.artistBrowsing)
        assertTrue(local.capabilities.lyrics)
        assertTrue(local.capabilities.playback)
        assertEquals(ProviderAuthenticationRequirement.NOT_REQUIRED, local.capabilities.authentication)
    }

    @Test
    fun jellyfinCapabilitiesAndConfigurationReflectImplementedFlows() {
        val jellyfin = requireNotNull(MusicProviderRegistry.get(SourceIdentity.JELLYFIN))

        assertEquals(ProviderAvailability.OPTIONAL, jellyfin.availability)
        assertEquals(ProviderConfigurationSupport.SUPPORTED, jellyfin.configurationSupport)
        assertEquals(ProviderImplementationStatus.IMPLEMENTED, jellyfin.implementationStatus)
        assertFalse(jellyfin.capabilities.search)
        assertFalse(jellyfin.capabilities.homeDiscovery)
        assertTrue(jellyfin.capabilities.libraryBrowsing)
        assertFalse(jellyfin.capabilities.favorites)
        assertTrue(jellyfin.capabilities.playlists)
        assertTrue(jellyfin.capabilities.albumBrowsing)
        assertTrue(jellyfin.capabilities.artistBrowsing)
        assertTrue(jellyfin.capabilities.lyrics)
        assertTrue(jellyfin.capabilities.playback)
        assertEquals(ProviderAuthenticationRequirement.REQUIRED, jellyfin.capabilities.authentication)
    }

    @Test
    fun futureProvidersAreNotPresentedAsAvailableOrOperational() {
        val youtubeMusic = requireNotNull(MusicProviderRegistry.get(SourceIdentity.YOUTUBE_MUSIC))
        assertEquals(ProviderAvailability.AVAILABLE, youtubeMusic.availability)
        assertEquals(ProviderConfigurationSupport.NOT_REQUIRED, youtubeMusic.configurationSupport)
        assertEquals(ProviderImplementationStatus.PARTIALLY_IMPLEMENTED, youtubeMusic.implementationStatus)
        assertTrue(youtubeMusic.capabilities.search)
        assertTrue(youtubeMusic.capabilities.playback)
        assertEquals(ProviderAuthenticationRequirement.NOT_REQUIRED, youtubeMusic.capabilities.authentication)

        val jiosaavn = requireNotNull(MusicProviderRegistry.get(SourceIdentity.JIOSAAVN))
        assertEquals(ProviderRole.SECONDARY_AUDIO_RESOLVER, jiosaavn.role)
        assertEquals(ProviderAvailability.NOT_AVAILABLE, jiosaavn.availability)
        assertEquals(ProviderImplementationStatus.NOT_IMPLEMENTED, jiosaavn.implementationStatus)
        assertFalse(jiosaavn.capabilities.search)
        assertFalse(jiosaavn.capabilities.playback)
        assertTrue(jiosaavn.plannedCapabilities.audioResolution)
        assertEquals(PlannedAudioResolutionTarget.AAC_256_KBPS, jiosaavn.plannedAudioResolutionTarget)
    }

    @Test
    fun jiosaavnIsNotDeclaredAsAnOperationalCatalogOrProvider() {
        val provider = requireNotNull(MusicProviderRegistry.get(SourceIdentity.JIOSAAVN))
        assertEquals(ProviderAvailability.NOT_AVAILABLE, provider.availability)
        assertEquals(ProviderConfigurationSupport.NOT_SUPPORTED, provider.configurationSupport)
        assertEquals(ProviderImplementationStatus.NOT_IMPLEMENTED, provider.implementationStatus)
        assertFalse(provider.capabilities.playback)
        assertFalse(provider.capabilities.search)
        assertFalse(provider.capabilities.libraryBrowsing)
        assertEquals(ProviderAuthenticationRequirement.UNDETERMINED, provider.capabilities.authentication)
    }

    @Test
    fun youtubeMusicRemainsPrimaryCatalogWithFuturePlaybackCapabilities() {
        val provider = requireNotNull(MusicProviderRegistry.get(SourceIdentity.YOUTUBE_MUSIC))

        assertEquals(ProviderRole.PRIMARY_STREAMING_CATALOG, provider.role)
        assertTrue(provider.plannedCapabilities.search)
        assertTrue(provider.plannedCapabilities.homeDiscovery)
        assertTrue(provider.plannedCapabilities.libraryBrowsing)
        assertTrue(provider.plannedCapabilities.playlists)
        assertTrue(provider.plannedCapabilities.albumBrowsing)
        assertTrue(provider.plannedCapabilities.artistBrowsing)
        assertTrue(provider.plannedCapabilities.playback)
        assertFalse(provider.plannedCapabilities.audioResolution)
    }
}
