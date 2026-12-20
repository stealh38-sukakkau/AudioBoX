package com.audiobox.player.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueOperationsTest {
    private data class Track(val id: String, val source: String)

    @Test fun radioAppendsAfterPriorityAndBaseWithoutChangingOrder() {
        val existing = listOf("current", "next-1", "next-2", "base-1")
        assertEquals(existing + listOf("radio-1", "radio-2"),
            QueueOperations.appendRadioTail(existing, listOf("radio-1", "radio-2")))
        assertEquals(listOf("current", "next-1", "next-2", "base-1"), existing)
    }

    @Test fun radioCapacityAccountsForAlreadyQueuedSuggestions() {
        assertEquals(10, QueueOperations.remainingRadioCapacity(0))
        assertEquals(3, QueueOperations.remainingRadioCapacity(7))
        assertEquals(0, QueueOperations.remainingRadioCapacity(10))
        assertEquals(0, QueueOperations.remainingRadioCapacity(15))
    }

    @Test
    fun libraryQueueInitializationOnlyAppliesToAnEmptyMediaSession() {
        assertTrue(QueueOperations.shouldInitializeLibraryQueue(0))
        assertFalse(QueueOperations.shouldInitializeLibraryQueue(1))
        assertFalse(QueueOperations.shouldInitializeLibraryQueue(4))
    }

    @Test
    fun playNextInsertsImmediatelyAfterCurrentAndPreservesRemainingOrder() {
        val queue = listOf("current", "later-1", "later-2")

        val result = QueueOperations.insertAfterCurrent(queue, currentIndex = 0, item = "next")

        assertEquals(1, result.index)
        assertEquals(listOf("current", "next", "later-1", "later-2"), result.items)
        assertEquals(queue, listOf("current", "later-1", "later-2"))
    }

    @Test
    fun playNextWithInvalidIndexUsesFrontOfQueueWithoutReorderingExistingItems() {
        val result = QueueOperations.insertAfterCurrent(listOf("first", "second"), currentIndex = -1, item = "next")

        assertEquals(1, result.index)
        assertEquals(listOf("first", "next", "second"), result.items)
    }

    @Test
    fun addToQueueAppendsWithoutMovingExistingItems() {
        val result = QueueOperations.append(listOf("current", "next", "later"), "queued")

        assertEquals(3, result.index)
        assertEquals(listOf("current", "next", "later", "queued"), result.items)
    }

    @Test
    fun priorityInsertionKeepsFifoItemsBeforeTheBaseQueue() {
        assertEquals(1, QueueOperations.priorityInsertionIndex(currentIndex = 0, priorityIndices = emptyList()))
        assertEquals(3, QueueOperations.priorityInsertionIndex(currentIndex = 0, priorityIndices = listOf(1, 2)))
        assertEquals(0, QueueOperations.priorityInsertionIndex(currentIndex = -1, priorityIndices = emptyList()))
        assertEquals(2, QueueOperations.priorityInsertionIndex(currentIndex = -1, priorityIndices = listOf(0, 1)))

        val base = listOf("A", "B", "C", "D")
        val afterX = base.toMutableList().apply { add(1, "X") }
        val afterYIndex = QueueOperations.priorityInsertionIndex(currentIndex = 0, priorityIndices = listOf(1))
        afterX.add(afterYIndex, "Y")
        assertEquals(listOf("A", "X", "Y", "B", "C", "D"), afterX)
    }

    @Test
    fun repeatedPriorityTrackIsNotAddedTwiceButBaseItemsRemainIndependent() {
        val priority = listOf("track-x", "track-y")

        assertEquals(priority, QueueOperations.appendPriorityIfAbsent(priority, "track-y", { it }))
        assertEquals(listOf("track-x", "track-y", "track-z"), QueueOperations.appendPriorityIfAbsent(priority, "track-z", { it }))
    }

    @Test
    fun queueLayersKeepPriorityAheadAndMoveConsumedItemsIntoBaseHistory() {
        data class Entry(val title: String, val priorityId: String? = null)
        val queue = listOf(Entry("X", "x"), Entry("Y", "y"), Entry("B"), Entry("C"))

        val initial = QueueOperations.splitUpcoming(queue, Entry::priorityId, emptySet())
        assertEquals(listOf("X", "Y"), initial.priority.map(Entry::title))
        assertEquals(listOf("B", "C"), initial.base.map(Entry::title))

        val afterXPlayed = QueueOperations.splitUpcoming(queue.drop(1), Entry::priorityId, setOf("x"))
        assertEquals(listOf("Y"), afterXPlayed.priority.map(Entry::title))
        assertEquals(listOf("B", "C"), afterXPlayed.base.map(Entry::title))
    }

    @Test
    fun jellyfinSelectionQueuesAllAvailableJellyfinTracksInCatalogOrder() {
        val local = Track("local-1", "LOCAL")
        val first = Track("jf-1", "JELLYFIN")
        val selected = Track("jf-2", "JELLYFIN")
        val last = Track("jf-3", "JELLYFIN")

        val result = QueueOperations.sourceQueueForSelection(
            candidates = listOf(local, first, selected, last),
            selected = selected,
            idOf = Track::id,
            sourceOf = Track::source
        )

        assertEquals(listOf(first, selected, last), result.items)
        assertEquals(1, result.index)
    }

    @Test
    fun exhaustedJellyfinCatalogKeepsOnlySelectedJellyfinTrackAndNeverFallsBackToLocal() {
        val local = Track("local-1", "LOCAL")
        val selected = Track("jf-only", "JELLYFIN")

        val result = QueueOperations.sourceQueueForSelection(
            candidates = listOf(local),
            selected = selected,
            idOf = Track::id,
            sourceOf = Track::source
        )

        assertEquals(listOf(selected), result.items)
        assertEquals(0, result.index)
    }

    @Test
    fun localSelectionDoesNotCarryTracksFromJellyfinQueue() {
        val selected = Track("local-2", "LOCAL")
        val jellyfin = Track("jf-1", "JELLYFIN")
        val local = Track("local-1", "LOCAL")

        val result = QueueOperations.sourceQueueForSelection(
            candidates = listOf(jellyfin, local, selected),
            selected = selected,
            idOf = Track::id,
            sourceOf = Track::source
        )

        assertEquals(listOf(local, selected), result.items)
        assertEquals(1, result.index)
    }
}
