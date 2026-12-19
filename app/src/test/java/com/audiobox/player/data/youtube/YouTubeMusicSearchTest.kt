package com.audiobox.player.data.youtube

import com.audiobox.player.model.SourceIdentity
import com.audiobox.player.model.TrackIdentity
import com.audiobox.player.model.YouTubeMusicTrackSearchResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class YouTubeMusicSearchTest {
    @Test
    fun mapsTrackMetadataAndProviderIdentityAsSearchOnlyResult() {
        val results = YouTubeMusicSearchMapper.parse(responseWithSong())

        val track = results.single()
        assertEquals(SourceIdentity.YOUTUBE_MUSIC, track.identity.source)
        assertEquals("video-123", track.identity.providerTrackId)
        assertEquals("Example Track", track.title)
        assertEquals("Example Artist", track.artist)
        assertEquals("Example Album", track.album)
        assertEquals(220_000L, track.durationMs)
        assertEquals("https://img.youtube.com/thumb.jpg", track.artworkUrl)
    }

    @Test
    fun parserKeepsOnlyRowsWithAProviderTrackIdAndTitle() {
        val response = responseWithSong().toMutableMap()
        response["otherRow"] = mapOf(
            "musicResponsiveListItemRenderer" to mapOf(
                "flexColumns" to listOf(
                    mapOf("musicResponsiveListItemFlexColumnRenderer" to mapOf("text" to mapOf("runs" to listOf(mapOf("text" to "Album only")))))
                )
            )
        )

        assertEquals(listOf("video-123"), YouTubeMusicSearchMapper.parse(response).map { it.identity.providerTrackId })
        assertTrue(YouTubeMusicSearchMapper.parse(emptyMap<String, Any?>()).isEmpty())
    }

    @Test
    fun repositoryReturnsEmptyResultsForBlankQueryWithoutCallingSource() = runBlocking {
        var calls = 0
        val repository = YouTubeMusicSearchRepository(YouTubeMusicSearchSource { calls++; emptyList() })

        val result = repository.search("   ")

        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().isEmpty())
        assertEquals(0, calls)
    }

    @Test
    fun repositoryReportsSearchFailureInsteadOfReturningLocalOrQueueTracks() = runBlocking {
        val repository = YouTubeMusicSearchRepository(YouTubeMusicSearchSource { throw IOException("offline") })

        val result = repository.search("artist title")

        assertTrue(result.isFailure)
        assertNull(result.getOrNull())
    }

    @Test
    fun playbackAdapterCreatesAnInAppYouTubeMusicTrack() {
        val result = YouTubeMusicTrackSearchResult(
            identity = TrackIdentity(SourceIdentity.YOUTUBE_MUSIC, "video-123"),
            title = "Example Track",
            artist = "Example Artist",
            album = null,
            durationMs = 10_000L,
            artworkUrl = null
        )

        val song = result.toAudioBoxSong()
        assertTrue(song.audioUrl.startsWith("audiobox-youtube://track/"))
        assertTrue(song.audioUrl.endsWith("video-123"))
        assertEquals(SourceIdentity.YOUTUBE_MUSIC, result.identity.source)
        assertEquals(SourceIdentity.YOUTUBE_MUSIC.legacyValue, song.source)
    }

    private fun responseWithSong(): Map<String, Any?> = mapOf(
        "contents" to mapOf(
            "tabbedSearchResultsRenderer" to mapOf(
                "tabs" to listOf(
                    mapOf(
                        "tabRenderer" to mapOf(
                            "content" to mapOf(
                                "sectionListRenderer" to mapOf(
                                    "contents" to listOf(
                                        mapOf(
                                            "musicShelfRenderer" to mapOf(
                                                "title" to mapOf("runs" to listOf(mapOf("text" to "Songs"))),
                                                "contents" to listOf(
                                                    mapOf(
                                                        "musicResponsiveListItemRenderer" to mapOf(
                                                            "playlistItemData" to mapOf("videoId" to "video-123"),
                                                            "flexColumns" to listOf(
                                                                mapOf("musicResponsiveListItemFlexColumnRenderer" to mapOf(
                                                                    "text" to mapOf("runs" to listOf(mapOf("text" to "Example Track")))
                                                                )),
                                                                mapOf("musicResponsiveListItemFlexColumnRenderer" to mapOf(
                                                                    "text" to mapOf("runs" to listOf(
                                                                        mapOf("text" to "Example Artist", "navigationEndpoint" to mapOf("browseEndpoint" to mapOf("browseId" to "UCartist"))),
                                                                        mapOf("text" to " • "),
                                                                        mapOf("text" to "Example Album", "navigationEndpoint" to mapOf("browseEndpoint" to mapOf("browseId" to "MPREalbum")))
                                                                    ))
                                                                ))
                                                            ),
                                                            "fixedColumns" to listOf(mapOf(
                                                                "musicResponsiveListItemFixedColumnRenderer" to mapOf(
                                                                    "text" to mapOf("runs" to listOf(mapOf("text" to "3:40")))
                                                                )
                                                            )),
                                                            "thumbnail" to mapOf(
                                                                "musicThumbnailRenderer" to mapOf(
                                                                    "thumbnail" to mapOf("thumbnails" to listOf(
                                                                        mapOf("url" to "https://img.youtube.com/thumb.jpg", "width" to 120, "height" to 120)
                                                                    ))
                                                                )
                                                            )
                                                        )
                                                    )
                                                )
                                            )
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            )
        )
    )
}
