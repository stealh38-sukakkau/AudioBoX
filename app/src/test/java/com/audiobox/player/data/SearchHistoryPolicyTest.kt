package com.audiobox.player.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryPolicyTest {
    @Test fun blankQueriesAreIgnoredAndClearIsEmpty() {
        assertEquals(listOf("Jazz"), SearchHistoryPolicy.add(listOf("Jazz"), "  "))
        assertEquals(emptyList<String>(), SearchHistoryPolicy.remove(listOf("Jazz"), "JAZZ"))
    }
    @Test fun recentQueriesMoveToFrontWithoutDuplicates() {
        assertEquals(listOf("Pop", "Jazz"), SearchHistoryPolicy.add(listOf("Jazz", "pop"), " Pop "))
    }
    @Test fun removesQueriesAndLimitsHistory() {
        val history = (1..12).map(Int::toString)
        assertEquals(12, SearchHistoryPolicy.add(history, "new").size)
        assertEquals(listOf("Jazz"), SearchHistoryPolicy.remove(listOf("Pop", "Jazz"), "pop"))
    }
}
