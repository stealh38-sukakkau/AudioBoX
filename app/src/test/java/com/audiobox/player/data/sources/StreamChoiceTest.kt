package com.audiobox.player.data.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamChoiceTest {
    @Test fun expiredEntriesAreRemovedBeforeOldestLiveEntryEviction() {
        var now = 0L
        val cache = StreamChoiceCache<String>(maxEntries = 2, ttlMs = 100, clockMs = { now })
        cache.put("old", "old")
        now = 50
        cache.put("new", "new")
        now = 101
        cache.put("third", "third")
        assertNull(cache.get("old"))
        assertEquals("third", cache.get("third"))
        assertEquals("new", cache.get("new"))
        assertEquals(2, cache.size())
    }

    @Test fun fullCacheEvictsOnlyOldestInsteadOfClearingEverything() {
        var now = 0L
        val cache = StreamChoiceCache<String>(maxEntries = 2, ttlMs = 1_000, clockMs = { now })
        cache.put("first", "1")
        now = 1
        cache.put("second", "2")
        now = 2
        cache.put("third", "3")
        assertNull(cache.get("first"))
        assertEquals("2", cache.get("second"))
        assertEquals("3", cache.get("third"))
    }
}
