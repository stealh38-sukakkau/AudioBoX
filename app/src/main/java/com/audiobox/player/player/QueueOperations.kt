package com.audiobox.player.player

/** Pure queue ordering helpers used by the active Media3 controller and unit tests. */
internal object QueueOperations {
    data class Insertion<T>(val items: List<T>, val index: Int)
    data class Selection<T>(val items: List<T>, val index: Int)
    data class Layers<T>(val priority: List<T>, val base: List<T>)

    fun shouldInitializeLibraryQueue(mediaItemCount: Int): Boolean = mediaItemCount == 0

    /** Selects a track within its source catalog without carrying items from another source. */
    fun <T, K, S> sourceQueueForSelection(
        candidates: List<T>,
        selected: T,
        idOf: (T) -> K,
        sourceOf: (T) -> S
    ): Selection<T> {
        val selectedId = idOf(selected)
        val sourceItems = candidates.filter { sourceOf(it) == sourceOf(selected) }
        val items = if (sourceItems.any { idOf(it) == selectedId }) sourceItems else listOf(selected)
        return Selection(items, items.indexOfFirst { idOf(it) == selectedId }.coerceAtLeast(0))
    }

    fun <T> insertAfterCurrent(items: List<T>, currentIndex: Int, item: T): Insertion<T> {
        val index = if (items.isEmpty()) 0 else {
            (currentIndex.takeIf { it in items.indices } ?: 0) + 1
        }
        return Insertion(items.toMutableList().apply { add(index, item) }, index)
    }

    fun <T> append(items: List<T>, item: T): Insertion<T> =
        Insertion(items + item, items.size)

    /** Radio additions go at the physical tail, leaving priority entries untouched. */
    fun <T> appendRadioTail(items: List<T>, additions: List<T>): List<T> = items + additions

    fun remainingRadioCapacity(upcomingRadioCount: Int): Int =
        (RadioEngine.MAX_QUEUED_AUTOPLAY - upcomingRadioCount.coerceAtLeast(0)).coerceAtLeast(0)

    /** Keeps a new priority item after the current item and any priority items already waiting. */
    fun priorityInsertionIndex(currentIndex: Int, priorityIndices: List<Int>): Int {
        val firstUpcomingIndex = (currentIndex + 1).coerceAtLeast(0)
        return priorityIndices
            .filter { it >= firstUpcomingIndex }
            .maxOrNull()
            ?.plus(1)
            ?: firstUpcomingIndex
    }

    /** Prevents repeated Add to Queue callbacks from duplicating a pending track. */
    fun <T, K> appendPriorityIfAbsent(items: List<T>, item: T, identityOf: (T) -> K): List<T> =
        if (items.any { identityOf(it) == identityOf(item) }) items else items + item

    fun <T> splitUpcoming(
        items: List<T>,
        priorityIdOf: (T) -> String?,
        consumedPriorityIds: Set<String>
    ): Layers<T> {
        val priority = mutableListOf<T>()
        val base = mutableListOf<T>()
        items.forEach { item ->
            val priorityId = priorityIdOf(item)
            if (priorityId != null && priorityId !in consumedPriorityIds) priority += item else base += item
        }
        return Layers(priority, base)
    }
}
