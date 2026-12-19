package com.audiobox.player.data.db

import androidx.room.*
import androidx.compose.ui.graphics.Color
import com.audiobox.player.model.AlbumColorPalette
import com.audiobox.player.model.Song
import com.audiobox.player.model.SourceIdentity
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "online_favorites")
data class OnlineFavoriteTrack(
    @PrimaryKey val stableKey: String, val title: String, val artist: String, val album: String,
    val durationMs: Long, val artworkUrl: String, val source: String, val providerTrackId: String,
    val youtubeVideoId: String?, val itunesTrackId: String?, val addedAtMs: Long
)

@Entity(tableName = "online_playlists")
data class OnlinePlaylist(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val createdAtMs: Long)

@Entity(tableName = "online_playlist_entries", primaryKeys = ["playlistId", "stableKey"],
    foreignKeys = [ForeignKey(entity = OnlinePlaylist::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("playlistId")])
data class OnlinePlaylistEntry(
    val playlistId: Long, val stableKey: String, val title: String, val artist: String, val album: String,
    val durationMs: Long, val artworkUrl: String, val source: String, val providerTrackId: String,
    val youtubeVideoId: String?, val itunesTrackId: String?, val position: Int, val addedAtMs: Long
)

data class OnlinePlaylistPreview(val id: Long, val name: String, val createdAtMs: Long, val trackCount: Int, val artworkUrl: String?)

fun Song.toOnlineFavorite(now: Long = System.currentTimeMillis()) = OnlineFavoriteTrack(
    trackIdentity.stableKey, title, artist, album, durationMs, artworkUrl.takeIf { it.startsWith("https://") && !it.contains("googlevideo.com") && !it.contains("token=", true) && !it.contains("?") }.orEmpty(),
    source, trackIdentity.providerTrackId, youtubeVideoId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{6,20}")) },
    itunesTrackId?.takeIf { it.matches(Regex("[0-9]+")) }, now
)
fun OnlineFavoriteTrack.toEntry(playlistId: Long, position: Int) = OnlinePlaylistEntry(
    playlistId, stableKey, title, artist, album, durationMs, artworkUrl, source, providerTrackId, youtubeVideoId, itunesTrackId, position, addedAtMs)
fun OnlinePlaylistEntry.toFavorite() = OnlineFavoriteTrack(stableKey, title, artist, album, durationMs, artworkUrl, source, providerTrackId, youtubeVideoId, itunesTrackId, addedAtMs)
fun OnlineFavoriteTrack.toSong(): Song = Song(
    id = itunesTrackId ?: providerTrackId, title = title, artist = artist, album = album, durationMs = durationMs,
    artworkUrl = artworkUrl, audioUrl = "", colorPalette = AlbumColorPalette(Color.White, Color.LightGray, Color.Black),
    lyrics = emptyList(), source = SourceIdentity.YOUTUBE_MUSIC.legacyValue, youtubeVideoId = youtubeVideoId,
    itunesTrackId = itunesTrackId ?: providerTrackId.takeIf { youtubeVideoId == null }
)
fun OnlinePlaylistEntry.toSong() = toFavorite().toSong()

@Dao
interface OnlineLibraryDao {
    @Query("SELECT * FROM online_favorites ORDER BY addedAtMs DESC") fun observeFavorites(): Flow<List<OnlineFavoriteTrack>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putFavorite(track: OnlineFavoriteTrack)
    @Query("DELETE FROM online_favorites WHERE stableKey=:key") suspend fun removeFavorite(key: String)
    @Query("SELECT p.id, p.name, p.createdAtMs, COUNT(e.stableKey) AS trackCount, (SELECT artworkUrl FROM online_playlist_entries WHERE playlistId=p.id ORDER BY position LIMIT 1) AS artworkUrl FROM online_playlists p LEFT JOIN online_playlist_entries e ON p.id=e.playlistId GROUP BY p.id ORDER BY p.createdAtMs DESC")
    fun observePlaylists(): Flow<List<OnlinePlaylistPreview>>
    @Query("SELECT * FROM online_playlist_entries WHERE playlistId=:id ORDER BY position ASC, addedAtMs ASC")
    fun observeEntries(id: Long): Flow<List<OnlinePlaylistEntry>>
    @Insert suspend fun createPlaylist(playlist: OnlinePlaylist): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertEntries(entries: List<OnlinePlaylistEntry>)
    @Transaction suspend fun importPlaylist(name: String, tracks: List<OnlineFavoriteTrack>, now: Long): Long {
        val id = createPlaylist(OnlinePlaylist(name = name, createdAtMs = now))
        insertEntries(tracks.distinctBy { it.stableKey }.mapIndexed { index, track -> track.toEntry(id, index) })
        return id
    }
    @Query("DELETE FROM online_playlists WHERE id=:id") suspend fun deletePlaylist(id: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addEntry(entry: OnlinePlaylistEntry)
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM online_playlist_entries WHERE playlistId=:id") suspend fun nextPosition(id: Long): Int
    @Query("DELETE FROM online_playlist_entries WHERE playlistId=:id AND stableKey=:key") suspend fun removeEntry(id: Long, key: String)
    @Transaction suspend fun addTrack(id: Long, track: OnlineFavoriteTrack) { addEntry(track.toEntry(id, nextPosition(id))) }
}
