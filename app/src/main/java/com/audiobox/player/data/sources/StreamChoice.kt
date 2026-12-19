package com.audiobox.player.data.sources

data class StreamChoice<T>(val videoId: String, val value: T, val pinnedAtMs: Long)

/** Small insertion-ordered pin cache so repeated selections keep the same YouTube video. */
class StreamChoiceCache<T>(
    private val maxEntries: Int = 64,
    private val ttlMs: Long = 10 * 60 * 1000L,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private val entries = LinkedHashMap<String, StreamChoice<T>>()

    @Synchronized fun get(videoId: String): T? {
        val entry = entries[videoId] ?: return null
        if (clockMs() - entry.pinnedAtMs >= ttlMs) {
            entries.remove(videoId)
            return null
        }
        return entry.value
    }

    @Synchronized fun put(videoId: String, value: T) {
        val now = clockMs()
        entries.entries.removeAll { now - it.value.pinnedAtMs >= ttlMs }
        entries.remove(videoId)
        while (entries.size >= maxEntries) entries.remove(entries.entries.first().key)
        entries[videoId] = StreamChoice(videoId, value, now)
    }

    @Synchronized fun size(): Int = entries.size
}
