package com.audiobox.player.data

import android.content.Context
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import coil.Coil
import java.io.File

enum class CacheCategory { AUDIO, ARTWORK, METADATA, LYRICS }

data class CacheUsage(val audioBytes: Long, val artworkBytes: Long, val metadataBytes: Long, val lyricsBytes: Long) {
    val totalBytes: Long get() = audioBytes + artworkBytes + metadataBytes + lyricsBytes
}

/** Measures and clears only app-owned cache locations; never touches databases or source media. */
class CacheManager(private val context: Context) {
    private val audioDir = File(context.cacheDir, AUDIO_CACHE_DIR)
    private val metadataDir = File(context.cacheDir, METADATA_CACHE_DIR)
    private val lyricsDir = File(context.cacheDir, LYRICS_CACHE_DIR)

    fun usage(): CacheUsage = CacheUsage(
        audioBytes = AppCaches.audioBytes(context),
        artworkBytes = runCatching { Coil.imageLoader(context).diskCache?.size ?: 0L }.getOrDefault(0L),
        metadataBytes = directorySize(metadataDir) + File(context.cacheDir, "audiobox_recommendations.json").length(),
        lyricsBytes = directorySize(lyricsDir)
    )

    fun clear(category: CacheCategory) {
        when (category) {
            CacheCategory.AUDIO -> AppCaches.clearAudio(context)
            CacheCategory.ARTWORK -> runCatching { Coil.imageLoader(context).diskCache?.clear() }
            CacheCategory.METADATA -> {
                clearDirectory(metadataDir)
                File(context.cacheDir, "audiobox_recommendations.json").delete()
            }
            CacheCategory.LYRICS -> clearDirectory(lyricsDir)
        }
    }

    fun clearAll() = CacheCategory.entries.forEach(::clear)

    companion object {
        private const val AUDIO_CACHE_DIR = "audiobox_audio_cache"
        private const val METADATA_CACHE_DIR = "itunes_catalog"
        private const val LYRICS_CACHE_DIR = "lyrics_cache"

        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 MB"
            val mb = bytes / 1_048_576.0
            return if (mb >= 1024.0) "%.1f GB".format(java.util.Locale.ROOT, mb / 1024.0) else "%.0f MB".format(java.util.Locale.ROOT, mb)
        }

        private fun directorySize(file: File): Long = if (!file.exists()) 0L else runCatching {
            if (file.isFile) file.length() else file.walkTopDown().filter(File::isFile).sumOf(File::length)
        }.getOrDefault(0L)

        private fun clearDirectory(directory: File) {
            runCatching { directory.listFiles()?.forEach { it.deleteRecursively() } }
        }

        private fun evictOldest(directory: File?, maxBytes: Long?) {
            if (directory == null || maxBytes == null || !directory.exists()) return
            runCatching {
                val files = directory.walkTopDown().filter(File::isFile).sortedBy(File::lastModified).toList().toMutableList()
                var total = files.sumOf(File::length)
                for (file in files) {
                    if (total <= maxBytes) break
                    val length = file.length()
                    if (file.delete()) total -= length
                }
            }
        }
    }
}

/** Shared byte mapping for Settings and the Media3 LRU evictor. Zero means cache disabled. */
object CacheLimitConfig {
    fun bytesForAudio(limitMb: Int): Long? = if (limitMb == 0) 0L else limitMb.coerceAtLeast(0).toLong() * MIB
    fun bytesForArtwork(limitMb: Int): Long = limitMb.coerceAtLeast(0).toLong() * MIB
    fun audioEvictor(limitMb: Int): LeastRecentlyUsedCacheEvictor? =
        bytesForAudio(limitMb)?.takeIf { it > 0L }?.let(::LeastRecentlyUsedCacheEvictor)

    private const val MIB = 1_048_576L
}
