package com.audiobox.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CacheManagerTest {
    @Test fun formatsCacheSizes() {
        assertEquals("0 MB", CacheManager.formatBytes(0))
        assertEquals("512 MB", CacheManager.formatBytes(512L * 1_048_576))
        assertEquals("1.5 GB", CacheManager.formatBytes(1536L * 1_048_576))
    }

    @Test fun mapsLimitsToBytesAndDisablesAudioCacheAtZero() {
        assertEquals(0L, CacheLimitConfig.bytesForAudio(0)!!)
        assertEquals(512L * 1_048_576, CacheLimitConfig.bytesForAudio(512)!!)
        assertEquals(200L * 1_048_576, CacheLimitConfig.bytesForArtwork(200))
        assertNull(CacheLimitConfig.audioEvictor(0))
        assertNotNull(CacheLimitConfig.audioEvictor(256))
    }
}
