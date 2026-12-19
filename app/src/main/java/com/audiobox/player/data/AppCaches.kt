package com.audiobox.player.data

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import java.io.File
import okio.Path.Companion.toOkioPath

/** Owns cache handles shared by playback and Settings. */
@UnstableApi
object AppCaches {
    private var audio: SimpleCache? = null
    private var audioLimit = 0
    private var audioEvictor: AdjustableAudioEvictor? = null
    private var artworkLimit = 0

    @Synchronized fun configureArtwork(context: Context, limitMb: Int) {
        if (artworkLimit == limitMb) return
        val app = context.applicationContext
        val old = if (artworkLimit != 0) Coil.imageLoader(app).diskCache else null
        val loader = ImageLoader.Builder(app).diskCache {
            DiskCache.Builder().directory(File(app.cacheDir, "artwork_cache_$limitMb").toOkioPath())
                .maxSizeBytes(CacheLimitConfig.bytesForArtwork(limitMb)).build()
        }.build()
        Coil.setImageLoader(loader)
        old?.clear()
        artworkLimit = limitMb
    }

    @Synchronized fun audioFactory(context: Context, upstream: DataSource.Factory): DataSource.Factory {
        val app = context.applicationContext
        return DataSource.Factory {
            object : DataSource {
                private var delegate: DataSource? = null
                private val listeners = mutableListOf<TransferListener>()
                override fun addTransferListener(transferListener: TransferListener) { listeners += transferListener; delegate?.addTransferListener(transferListener) }
                override fun open(dataSpec: DataSpec): Long {
                    val limit = UserPreferences(app).audioCacheLimitMb.value
                    val source = if (limit > 0 && dataSpec.uri.scheme == "audiobox-youtube") cachedFactory(app, upstream, limit).createDataSource() else upstream.createDataSource()
                    listeners.forEach(source::addTransferListener); delegate = source
                    return source.open(dataSpec)
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int) = requireNotNull(delegate).read(buffer, offset, length)
                override fun getUri() = delegate?.uri
                override fun close() { try { delegate?.close() } finally { delegate = null } }
            }
        }
    }

    @Synchronized private fun cachedFactory(context: Context, upstream: DataSource.Factory, limit: Int): CacheDataSource.Factory {
        val evictor = audioEvictor ?: AdjustableAudioEvictor(limit).also { audioEvictor = it }
        val cache = audio ?: SimpleCache(
            File(context.cacheDir, "audiobox_audio_cache"),
            evictor,
            StandaloneDatabaseProvider(context.applicationContext)
        ).also { audio = it; audioLimit = limit }
        return CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    @Synchronized fun audioBytes(context: Context): Long = audio?.cacheSpace ?: File(context.cacheDir, "audiobox_audio_cache").walkTopDown().filter(File::isFile).sumOf(File::length)

    @Synchronized fun clearAudio(context: Context) {
        val active = audio
        if (active != null) active.keys.toList().forEach(active::removeResource)
        else File(context.cacheDir, "audiobox_audio_cache").deleteRecursively()
    }

    @Synchronized fun applyAudioLimit(context: Context, limitMb: Int) {
        val active = audio ?: return
        val max = CacheLimitConfig.bytesForAudio(limitMb) ?: 0L
        if (limitMb == audioLimit) return
        audioEvictor?.updateLimit(limitMb, active)
        audioLimit = limitMb
        // Keep the open cache valid. Trim by least recently touched spans through Media3.
        val spans = active.keys.flatMap { active.getCachedSpans(it) }.sortedBy { it.lastTouchTimestamp }
        var size = active.cacheSpace
        for (span in spans) {
            if (size <= max) break
            active.removeSpan(span); size -= span.length
        }
    }

    @Synchronized fun releaseAudio() { audio?.release(); audio = null; audioEvictor = null; audioLimit = 0 }
}

/** Replaces the LRU policy while the cache is open, preserving Media3's cache index. */
@UnstableApi
private class AdjustableAudioEvictor(limitMb: Int) : CacheEvictor {
    private var delegate = requireNotNull(CacheLimitConfig.audioEvictor(limitMb))

    @Synchronized fun updateLimit(limitMb: Int, cache: Cache) {
        val next = CacheLimitConfig.audioEvictor(limitMb) ?: return
        cache.keys.flatMap { cache.getCachedSpans(it) }.forEach { next.onSpanAdded(cache, it) }
        delegate = next
    }
    override fun requiresCacheSpanTouches() = true
    @Synchronized override fun onCacheInitialized() = delegate.onCacheInitialized()
    @Synchronized override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) = delegate.onStartFile(cache, key, position, length)
    @Synchronized override fun onSpanAdded(cache: Cache, span: CacheSpan) = delegate.onSpanAdded(cache, span)
    @Synchronized override fun onSpanRemoved(cache: Cache, span: CacheSpan) = delegate.onSpanRemoved(cache, span)
    @Synchronized override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) = delegate.onSpanTouched(cache, oldSpan, newSpan)
}
