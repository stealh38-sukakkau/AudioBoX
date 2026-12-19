package com.audiobox.player.data.lyrics

import android.content.Context
import com.audiobox.player.model.LyricLine
import com.audiobox.player.model.LyricsData
import com.audiobox.player.model.TrackIdentity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

internal data class LyricsCacheRecord(val data: LyricsData, val checkedAtMs: Long)

internal interface LyricsCacheStore {
    fun getFresh(track: TrackIdentity, title: String, artist: String, nowMs: Long): LyricsData?
    fun getLatest(track: TrackIdentity, title: String, artist: String): LyricsCacheRecord?
    fun put(track: TrackIdentity, title: String, artist: String, data: LyricsData, nowMs: Long): LyricsData
    fun markChecked(track: TrackIdentity, title: String, artist: String, nowMs: Long)
    fun clear()
}

/** Lyrics-only memory/disk cache with lazy six-hour expiration and source-aware keys. */
internal class LyricsCache(context: Context) : LyricsCacheStore {
    private val memoryCache = ConcurrentHashMap<String, LyricsCacheRecord>()
    private val diskCacheDir = File(context.cacheDir, "lyrics_cache").apply {
        if (!exists()) mkdirs()
    }

    override fun getFresh(track: TrackIdentity, title: String, artist: String, nowMs: Long): LyricsData? {
        val record = getRecord(track, title, artist) ?: return null
        return record.data.takeIf { LyricsCachePolicy.isFresh(record.checkedAtMs, nowMs) }
    }

    override fun getLatest(track: TrackIdentity, title: String, artist: String): LyricsCacheRecord? =
        getRecord(track, title, artist)

    @Synchronized
    override fun put(
        track: TrackIdentity,
        title: String,
        artist: String,
        data: LyricsData,
        nowMs: Long
    ): LyricsData {
        val key = generateKey(track, title, artist)
        val previous = memoryCache[key] ?: readDisk(key)
        val selected = LyricsResultPolicy.prefer(previous?.data, data)
        val record = LyricsCacheRecord(selected, nowMs)
        memoryCache[key] = record
        writeDisk(key, record)
        return selected
    }

    @Synchronized
    override fun markChecked(track: TrackIdentity, title: String, artist: String, nowMs: Long) {
        val key = generateKey(track, title, artist)
        val record = memoryCache[key] ?: readDisk(key) ?: return
        val updated = record.copy(checkedAtMs = nowMs)
        memoryCache[key] = updated
        writeDisk(key, updated)
    }

    @Synchronized
    override fun clear() {
        memoryCache.clear()
        try {
            diskCacheDir.listFiles()?.forEach { file ->
                if (file.isFile && file.extension == "json") file.delete()
            }
        } catch (_: Exception) {
            // Cache cleanup is best effort and scoped to this lyrics-only directory.
        }
    }

    @Synchronized
    private fun getRecord(track: TrackIdentity, title: String, artist: String): LyricsCacheRecord? {
        val key = generateKey(track, title, artist)
        memoryCache[key]?.let { return it }
        val diskRecord = readDisk(key) ?: return null
        memoryCache.putIfAbsent(key, diskRecord)
        return memoryCache[key] ?: diskRecord
    }

    private fun writeDisk(key: String, record: LyricsCacheRecord) {
        try {
            val data = record.data
            val json = JSONObject().apply {
                put("checkedAtMs", record.checkedAtMs)
                put("isSynced", data.isSynced)
                put("isInstrumental", data.isInstrumental)
                put("plainText", data.plainText ?: JSONObject.NULL)
                put("source", data.source)
                put("lines", JSONArray().apply {
                    data.syncedLines.forEach { line ->
                        put(JSONObject().put("ts", line.timestampMs).put("txt", line.text))
                    }
                })
            }
            File(diskCacheDir, "$key.json").writeText(json.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
            // Cache persistence must not fail a successful lyrics lookup.
        }
    }

    private fun readDisk(key: String): LyricsCacheRecord? {
        val file = File(diskCacheDir, "$key.json")
        if (!file.exists() || file.length() == 0L) return null
        return try {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val lines = json.optJSONArray("lines") ?: JSONArray()
            val data = LyricsResultPolicy.normalize(
                LyricsData(
                    isSynced = json.optBoolean("isSynced", false),
                    syncedLines = (0 until lines.length()).mapNotNull { index ->
                        val item = lines.optJSONObject(index) ?: return@mapNotNull null
                        LyricLine(item.optLong("ts", -1L), item.optString("txt"))
                    },
                    plainText = json.optString("plainText").takeUnless { it.isBlank() || it == "null" },
                    isInstrumental = json.optBoolean("isInstrumental", false),
                    source = json.optString("source", "LRCLIB (Cache)")
                )
            )
            LyricsCacheRecord(data, json.optLong("checkedAtMs", 0L))
        } catch (_: Exception) {
            file.delete()
            null
        }
    }

    private fun generateKey(track: TrackIdentity, title: String, artist: String): String {
        val raw = LyricsCachePolicy.rawKey(track, title, artist)
        return try {
            MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            raw.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        }
    }
}
