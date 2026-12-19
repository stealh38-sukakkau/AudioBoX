package com.audiobox.player.model

/** Whether this source can currently be selected in the app. */
enum class ProviderAvailability {
    AVAILABLE,
    OPTIONAL,
    NOT_AVAILABLE
}

/** Describes shipped behavior, independently from whether a source is available/configured. */
enum class ProviderImplementationStatus {
    IMPLEMENTED,
    PARTIALLY_IMPLEMENTED,
    NOT_IMPLEMENTED
}

/** Support for setting up a provider; this never implies credentials are stored here. */
enum class ProviderConfigurationSupport {
    NOT_REQUIRED,
    SUPPORTED,
    NOT_SUPPORTED
}

enum class ProviderAuthenticationRequirement {
    NOT_REQUIRED,
    REQUIRED,
    UNDETERMINED
}

/** Architecture role only; this does not imply an unimplemented provider is operational. */
enum class ProviderRole {
    LOCAL_LIBRARY,
    OPTIONAL_REMOTE_CATALOG,
    PRIMARY_STREAMING_CATALOG,
    SECONDARY_AUDIO_RESOLVER
}

enum class PlannedAudioResolutionTarget {
    AAC_256_KBPS
}

/** Only capabilities exposed by current AudioBoX flows are marked true. */
data class ProviderCapabilities(
    val search: Boolean = false,
    val homeDiscovery: Boolean = false,
    val libraryBrowsing: Boolean = false,
    val favorites: Boolean = false,
    val playlists: Boolean = false,
    val albumBrowsing: Boolean = false,
    val artistBrowsing: Boolean = false,
    val lyrics: Boolean = false,
    val playback: Boolean = false,
    val audioResolution: Boolean = false,
    val authentication: ProviderAuthenticationRequirement = ProviderAuthenticationRequirement.UNDETERMINED
)

data class MusicProviderDefinition(
    val identity: SourceIdentity,
    val role: ProviderRole,
    val displayName: String,
    val availability: ProviderAvailability,
    val configurationSupport: ProviderConfigurationSupport,
    val implementationStatus: ProviderImplementationStatus,
    val capabilities: ProviderCapabilities,
    /** Planned-only behavior is kept separate so it cannot be mistaken for shipped capability. */
    val plannedCapabilities: ProviderCapabilities = ProviderCapabilities(),
    val plannedAudioResolutionTarget: PlannedAudioResolutionTarget? = null
)

/**
 * Lightweight provider catalog. SourceIdentity remains the only provider identity type;
 * MusicSource remains the narrower Local/Jellyfin Library selector used by existing UI.
 */
object MusicProviderRegistry {
    val providers: List<MusicProviderDefinition> = listOf(
        MusicProviderDefinition(
            identity = SourceIdentity.LOCAL,
            role = ProviderRole.LOCAL_LIBRARY,
            displayName = "On This Device",
            availability = ProviderAvailability.AVAILABLE,
            configurationSupport = ProviderConfigurationSupport.NOT_REQUIRED,
            implementationStatus = ProviderImplementationStatus.IMPLEMENTED,
            capabilities = ProviderCapabilities(
                search = true,
                homeDiscovery = true,
                libraryBrowsing = true,
                favorites = true,
                playlists = true,
                albumBrowsing = true,
                artistBrowsing = true,
                lyrics = true,
                playback = true,
                authentication = ProviderAuthenticationRequirement.NOT_REQUIRED
            )
        ),
        MusicProviderDefinition(
            identity = SourceIdentity.JELLYFIN,
            role = ProviderRole.OPTIONAL_REMOTE_CATALOG,
            displayName = "Jellyfin Server",
            availability = ProviderAvailability.OPTIONAL,
            configurationSupport = ProviderConfigurationSupport.SUPPORTED,
            implementationStatus = ProviderImplementationStatus.IMPLEMENTED,
            capabilities = ProviderCapabilities(
                libraryBrowsing = true,
                playlists = true,
                albumBrowsing = true,
                artistBrowsing = true,
                lyrics = true,
                playback = true,
                authentication = ProviderAuthenticationRequirement.REQUIRED
            )
        ),
        futureProvider(
            SourceIdentity.YOUTUBE_MUSIC,
            "YouTube Music",
            role = ProviderRole.PRIMARY_STREAMING_CATALOG,
            availability = ProviderAvailability.AVAILABLE,
            configurationSupport = ProviderConfigurationSupport.NOT_REQUIRED,
            implementationStatus = ProviderImplementationStatus.PARTIALLY_IMPLEMENTED,
            capabilities = ProviderCapabilities(
                search = true,
                playback = true,
                authentication = ProviderAuthenticationRequirement.NOT_REQUIRED
            ),
            plannedCapabilities = ProviderCapabilities(
                search = true,
                homeDiscovery = true,
                libraryBrowsing = true,
                playlists = true,
                albumBrowsing = true,
                artistBrowsing = true,
                playback = true
            )
        ),
        futureProvider(
            SourceIdentity.JIOSAAVN,
            "JioSaavn",
            role = ProviderRole.SECONDARY_AUDIO_RESOLVER,
            plannedCapabilities = ProviderCapabilities(audioResolution = true),
            plannedAudioResolutionTarget = PlannedAudioResolutionTarget.AAC_256_KBPS
        )
    )

    private val providersByIdentity: Map<SourceIdentity, MusicProviderDefinition> =
        providers.associateBy(MusicProviderDefinition::identity)

    fun get(identity: SourceIdentity): MusicProviderDefinition? = providersByIdentity[identity]

    private fun futureProvider(
        identity: SourceIdentity,
        displayName: String,
        role: ProviderRole,
        availability: ProviderAvailability = ProviderAvailability.NOT_AVAILABLE,
        configurationSupport: ProviderConfigurationSupport = ProviderConfigurationSupport.NOT_SUPPORTED,
        implementationStatus: ProviderImplementationStatus = ProviderImplementationStatus.NOT_IMPLEMENTED,
        capabilities: ProviderCapabilities = ProviderCapabilities(),
        plannedCapabilities: ProviderCapabilities = ProviderCapabilities(),
        plannedAudioResolutionTarget: PlannedAudioResolutionTarget? = null
    ) = MusicProviderDefinition(
        identity = identity,
        role = role,
        displayName = displayName,
        availability = availability,
        configurationSupport = configurationSupport,
        implementationStatus = implementationStatus,
        capabilities = capabilities,
        plannedCapabilities = plannedCapabilities,
        plannedAudioResolutionTarget = plannedAudioResolutionTarget
    )
}
