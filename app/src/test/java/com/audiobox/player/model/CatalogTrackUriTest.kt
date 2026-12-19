package com.audiobox.player.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTrackUriTest {
    @Test fun encodesMetadataForLazyPlayback() {
        val uri = CatalogTrackUri.build("42", "A & B", "Artist / Guest", 1234)
        assertEquals("audiobox-itunes", uri.scheme)
        assertEquals("track", uri.authority)
        assertEquals("/42", uri.path)
        assertEquals("n=A%20%26%20B&a=Artist%20%2F%20Guest&d=1234", uri.rawQuery)
        assertTrue(uri.toString().isNotBlank())
        assertEquals(CatalogTrackUri.Metadata("42", "A & B", "Artist / Guest", 1234), CatalogTrackUri.parse(uri))
    }
}
