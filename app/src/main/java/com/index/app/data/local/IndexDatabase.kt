package com.index.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        WatchItemEntity::class,
        FollowedAuthorEntity::class,
        RadarAlertEntity::class,
    ],
    version = 2,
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

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN currentPage INTEGER")
                db.execSQL("ALTER TABLE books ADD COLUMN startedAtEpochMs INTEGER")
                db.execSQL("ALTER TABLE books ADD COLUMN synopsis TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN genresJson TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN tagsJson TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN libbyAvailabilityMapJson TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN metadataUpdatedAtEpochMs INTEGER")

                db.execSQL("ALTER TABLE watch_items ADD COLUMN overview TEXT")
                db.execSQL("ALTER TABLE watch_items ADD COLUMN genresJson TEXT")
                db.execSQL("ALTER TABLE watch_items ADD COLUMN directorOrCreator TEXT")
                db.execSQL("ALTER TABLE watch_items ADD COLUMN trailerUrl TEXT")
                db.execSQL("ALTER TABLE watch_items ADD COLUMN seasonEpisodeCountsJson TEXT")
                db.execSQL("ALTER TABLE watch_items ADD COLUMN tagsJson TEXT")

                db.execSQL("ALTER TABLE radar_alerts ADD COLUMN targetKind TEXT")
                db.execSQL("ALTER TABLE radar_alerts ADD COLUMN targetItemId INTEGER")
            }
        }

        fun build(context: Context): IndexDatabase = Room.databaseBuilder(
            context.applicationContext,
            IndexDatabase::class.java,
            DB_NAME,
        )
            .addMigrations(MIGRATION_1_2)
            .build()
    }
}
