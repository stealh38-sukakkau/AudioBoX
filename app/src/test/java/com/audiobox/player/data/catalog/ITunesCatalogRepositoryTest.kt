package com.audiobox.player.data.catalog

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking

class ITunesCatalogRepositoryTest {
    @Test fun parsesChartsAndUpgradesArtwork() {
        val songs = JSONObject("""{"feed":{"results":[{"id":1,"name":"Track","artistName":"Artist","artistId":7,"artworkUrl100":"https://img/100x100bb.jpg","durationInMillis":123000}]}}""")
        val albums = JSONObject("""{"feed":{"results":[{"id":2,"name":"Record","artistName":"Artist","artistId":7,"artworkUrl100":"https://img/100x100bb.jpg","trackCount":12}]}}""")
        val charts = ITunesCatalogRepository.parseCharts(songs, albums)
        assertEquals("Track", charts.topSongs.single().song.title)
        assertEquals("7", charts.topSongs.single().artistId.toString())
        assertEquals("https://img/1200x1200bb.jpg", charts.topSongs.single().song.artworkUrl)
        assertEquals("itunes_album_2", charts.topAlbums.single().album.id)
        assertEquals("https://img/1200x1200bb.jpg", charts.topAlbums.single().album.artworkUrl)
    }

    @Test fun parsesArtistAlbumsAndSinglesSeparately() {
        val artist = JSONObject("""{"results":[{"wrapperType":"artist","artistId":7,"artistName":"Artist"},{"wrapperType":"track","kind":"song","trackId":8,"trackName":"Track","artistName":"Artist","artworkUrl100":"https://img/100x100bb.jpg"}]}""")
        val albums = JSONObject("""{"results":[{"wrapperType":"collection","collectionId":1,"collectionName":"LP","artistName":"Artist","trackCount":10,"artworkUrl100":"https://img/100x100bb.jpg"},{"wrapperType":"collection","collectionId":2,"collectionName":"Single","artistName":"Artist","trackCount":1,"artworkUrl100":"https://img/100x100bb.jpg"}]}""")
        val details = ITunesCatalogRepository.parseArtist(7, artist, albums)
        assertEquals("Artist", details.artistName)
        assertEquals(listOf("LP"), details.albums.map { it.title })
        assertEquals(listOf("Single"), details.singles.map { it.title })
        assertEquals("https://img/1200x1200bb.jpg", details.albums.single().artworkUrl)
    }

    @Test fun albumTracklistIsSortedByTrackNumber() {
        val json = JSONObject("""{"results":[{"wrapperType":"collection","collectionId":9,"collectionName":"Record","artistName":"Artist","artistId":7,"artworkUrl100":"https://img/100x100bb.jpg"},{"wrapperType":"track","trackId":12,"trackName":"Second","trackNumber":2,"trackTimeMillis":20000,"artistName":"Artist"},{"wrapperType":"track","trackId":11,"trackName":"First","trackNumber":1,"trackTimeMillis":10000,"artistName":"Artist"}]}""")
        val album = ITunesCatalogRepository.parseAlbum(json)
        assertEquals(listOf("First", "Second"), album.tracks.map { it.title })
        assertEquals("itunes_album_9", album.album.id)
    }

    @Test fun freshResponseSkipsNetworkAndExpired429UsesStaleCache() = runBlocking {
        val cache = Files.createTempDirectory("itunes-cache-").toFile()
        var now = 100L
        var calls = 0
        var throttled = false
        val payload = """{"feed":{"results":[]}}"""
        val repository = ITunesCatalogRepository(cache, ITunesCatalogTransport {
            calls++
            if (throttled) ITunesHttpResponse(429, "private upstream body") else ITunesHttpResponse(200, payload)
        }) { now }

        repository.homeCharts("us")
        assertEquals(2, calls)
        val diskBackedRepository = ITunesCatalogRepository(cache, ITunesCatalogTransport {
            calls++
            ITunesHttpResponse(500, "not surfaced")
        }) { now }
        diskBackedRepository.homeCharts("us")
        assertEquals(2, calls)
        repository.homeCharts("us")
        assertEquals(2, calls)

        now += ITunesCatalogRepository.CHART_TTL_MS
        throttled = true
        val stale = repository.homeCharts("us")
        assertTrue(stale.topSongs.isEmpty())
        assertEquals(4, calls)
    }

    @Test fun parsesGenreFeedResults() {
        val parsed = ITunesCatalogRepository.parseGenreSongs(JSONObject("""{"feed":{"results":[{"id":101,"name":"Pop Track","artistName":"Pop Artist","artistId":9,"artworkUrl100":"https://img/100x100bb.jpg","durationInMillis":210000}]}}"""))
        assertEquals("Pop Track", parsed.single().song.title)
        assertEquals("Pop Artist", parsed.single().song.artist)
        assertEquals("9", parsed.single().artistId.toString())
        assertEquals("https://img/1200x1200bb.jpg", parsed.single().song.artworkUrl)
    }

    @Test fun genreCacheHitsWithoutNetworkAndExpiredCacheFallsBackOnFailure() = runBlocking {
        val cache = Files.createTempDirectory("itunes-genre-cache-").toFile()
        var now = 100L
        var calls = 0
        var status = 200
        val payload = """{"feed":{"results":[{"id":101,"name":"Pop Track","artistName":"Artist"}]}}"""
        val seenUrls = mutableListOf<String>()
        val repository = ITunesCatalogRepository(cache, ITunesCatalogTransport { url ->
            calls++
            seenUrls += url
            ITunesHttpResponse(status, if (status == 200) payload else "upstream failure")
        }) { now }

        assertEquals("Pop Track", repository.genreSongs("14", "us").single().song.title)
        assertEquals("https://itunes.apple.com/us/rss/topsongs/limit=25/genre=14/json", seenUrls.single())
        repository.genreSongs("14", "us")
        assertEquals(1, calls)

        now += ITunesCatalogRepository.CHART_TTL_MS
        status = 429
        val stale = repository.genreSongs("14", "us")
        assertEquals("Pop Track", stale.single().song.title)
        assertEquals(2, calls)
        assertFalse(seenUrls.any { it.contains("upstream failure") })
    }

    @Test fun parsesClassicGenreRssEntryShape() {
        val parsed = ITunesCatalogRepository.parseGenreSongs(JSONObject("""{"feed":{"entry":[{"id":{"label":"https://itunes.apple.com/us/album/track/12345","attributes":{"im:id":"12345"}},"im:name":{"label":"Track Name"},"im:artist":{"label":"Artist Name","attributes":{"href":"https://itunes.apple.com/artist/artist-name/id9876"}},"im:collection":{"im:name":{"label":"Album Name"}},"im:image":[{"label":"https://img/60x60bb.jpg"},{"label":"https://img/100x100bb.jpg"}],"im:duration":{"label":"3:21"}}]}}"""))

        val track = parsed.single()
        assertEquals("12345", track.song.itunesTrackId)
        assertEquals("Track Name", track.song.title)
        assertEquals("Artist Name", track.song.artist)
        assertEquals("Album Name", track.song.album)
        assertEquals(201_000L, track.song.durationMs)
        assertEquals("https://img/1200x1200bb.jpg", track.song.artworkUrl)
        assertEquals(9876L, track.artistId)
        assertTrue(track.song.audioUrl.isBlank())
    }

    @Test fun genreUsesSearchFallbackWhenRssIsEmpty() = runBlocking {
        val cache = Files.createTempDirectory("itunes-genre-search-").toFile()
        val urls = mutableListOf<String>()
        val repository = ITunesCatalogRepository(cache, ITunesCatalogTransport { url ->
            urls += url
            if (url.contains("/rss/topsongs/")) {
                ITunesHttpResponse(200, """{"feed":{"entry":[]}}""")
            } else {
                ITunesHttpResponse(200, """{"results":[{"trackId":501,"trackName":"Search Pop","artistName":"Artist","artistId":3,"artworkUrl100":"https://img/100x100bb.jpg"}]}""")
            }
        }) { 50_000L }

        val songs = repository.genreSongs("14", storefront = "us", genreName = "Pop")

        assertEquals("Search Pop", songs.single().song.title)
        assertEquals(2, urls.size)
        assertEquals("https://itunes.apple.com/us/rss/topsongs/limit=25/genre=14/json", urls[0])
        assertTrue(urls[1].startsWith("https://itunes.apple.com/search?term=Pop&media=music&entity=song&limit=25"))
    }

    @Test fun genreFallsBackFromIdStorefrontToUs() = runBlocking {
        val urls = mutableListOf<String>()
        val rssBody = """{"feed":{"entry":[{"id":{"attributes":{"im:id":"601"}},"im:name":{"label":"US Pop Track"},"im:artist":{"label":"Artist"}}]}}"""
        val repository = ITunesCatalogRepository(Files.createTempDirectory("itunes-store-fallback-").toFile(), ITunesCatalogTransport { url ->
            urls += url
            when {
                url.contains("/id/rss/") -> ITunesHttpResponse(200, """{"feed":{"entry":[]}}""")
                url.contains("/search?") -> ITunesHttpResponse(200, """{"results":[]}""")
                else -> ITunesHttpResponse(200, rssBody)
            }
        }) { 60_000L }

        val tracks = repository.genreSongs("14", genreName = "Pop")

        assertEquals("US Pop Track", tracks.single().song.title)
        assertEquals(3, urls.size)
        assertEquals("https://itunes.apple.com/id/rss/topsongs/limit=25/genre=14/json", urls[0])
        assertEquals("https://itunes.apple.com/us/rss/topsongs/limit=25/genre=14/json", urls[2])
    }
}
