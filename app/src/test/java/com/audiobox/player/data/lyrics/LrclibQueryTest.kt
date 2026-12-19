package com.audiobox.player.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LrclibQueryTest {
    @Test
    fun cleansTrackTitleAndFirstArtistFromExample() {
        assertEquals("YUME", cleanTrackTitle("YUME (Official Lyric Video)"))
        assertEquals("Alan Walker", cleanArtistName("Alan Walker feat. Ava Max"))
    }

    @Test
    fun removesReleaseLabelsAndCollaborationSuffixes() {
        assertEquals("Espresso", cleanTrackTitle("Espresso [Sped Up]"))
        assertEquals("APT.", cleanTrackTitle("APT. - Official Video"))
        assertEquals("APT.", cleanTrackTitle("APT. feat. Bruno Mars"))
        assertEquals("Lady Gaga", cleanArtistName("Lady Gaga & Bruno Mars"))
        assertEquals("Alan Walker", cleanArtistName("Alan Walker, Ava Max"))
    }

    @Test
    fun buildsEncodedUrlAndOmitsMissingOptionalParameters() {
        assertEquals(
            "https://lrclib.net/api/get?artist_name=Alan+Walker&track_name=YUME",
            buildLrclibUrl("YUME (Official Lyric Video)", "Alan Walker feat. Ava Max", null, null)
        )
        assertEquals(
            "https://lrclib.net/api/get?artist_name=Lady+Gaga&track_name=Rain+On+Me&album_name=Chromatica&duration=182",
            buildLrclibUrl("Rain On Me", "Lady Gaga & Bruno Mars", "Chromatica", 182)
        )
    }
}
