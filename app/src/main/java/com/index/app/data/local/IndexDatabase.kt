package com.index.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        BookEntity::class,
        WatchItemEntity::class,
        FollowedAuthorEntity::class,
        RadarAlertEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(IndexTypeConverters::class)
abstract class IndexDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun watchItemDao(): WatchItemDao
    abstract fun followedAuthorDao(): FollowedAuthorDao
    abstract fun radarAlertDao(): RadarAlertDao

    companion object {
        const val DB_NAME = "index.db"

        fun build(context: Context): IndexDatabase = Room.databaseBuilder(
            context.applicationContext,
            IndexDatabase::class.java,
            DB_NAME,
        ).build()
    }
}
