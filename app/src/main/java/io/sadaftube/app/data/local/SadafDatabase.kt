package io.sadaftube.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SubscriptionEntity::class,
        WatchHistoryEntity::class,
        PlaylistEntity::class,
        PlaylistItemEntity::class,
        DownloadEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SadafDatabase : RoomDatabase() {
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        fun create(context: Context): SadafDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                SadafDatabase::class.java,
                "sadaftube.db"
            ).build()
        }
    }
}
