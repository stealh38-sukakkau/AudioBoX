package com.audiobox.player.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [RecentlyPlayedTrack::class, ListeningStats::class, OnlineFavoriteTrack::class, OnlinePlaylist::class, OnlinePlaylistEntry::class], version = 4, exportSchema = false)
abstract class AudioboxDatabase : RoomDatabase() {
    abstract fun recentlyPlayedDao(): RecentlyPlayedDao
    abstract fun listeningStatsDao(): ListeningStatsDao
    abstract fun onlineLibraryDao(): OnlineLibraryDao

    companion object {
        @Volatile
        private var INSTANCE: AudioboxDatabase? = null

        fun getInstance(context: Context): AudioboxDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AudioboxDatabase::class.java,
                    "audiobox_database"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
