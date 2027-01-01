package com.index.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID

@Database(
    entities = [
        BookEntity::class,
        WatchItemEntity::class,
        FollowedAuthorEntity::class,
        RadarAlertEntity::class,
        AiCacheEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
@TypeConverters(IndexTypeConverters::class)
abstract class IndexDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun watchItemDao(): WatchItemDao
    abstract fun followedAuthorDao(): FollowedAuthorDao
    abstract fun radarAlertDao(): RadarAlertDao
    abstract fun aiCacheDao(): AiCacheDao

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

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val now = System.currentTimeMillis()

                db.execSQL("ALTER TABLE books ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE books ADD COLUMN updatedAtEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE books ADD COLUMN deletedAtEpochMs INTEGER")

                db.execSQL("ALTER TABLE watch_items ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE watch_items ADD COLUMN updatedAtEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE watch_items ADD COLUMN deletedAtEpochMs INTEGER")

                db.execSQL("ALTER TABLE followed_authors ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE followed_authors ADD COLUMN updatedAtEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE followed_authors ADD COLUMN deletedAtEpochMs INTEGER")

                // Backfill books with unique UUIDs and best-known update timestamp.
                db.query("SELECT id, addedAtEpochMs, finishedAtEpochMs, startedAtEpochMs FROM books").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val added = if (cursor.isNull(1)) 0L else cursor.getLong(1)
                        val finished = if (cursor.isNull(2)) 0L else cursor.getLong(2)
                        val started = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                        val updated = maxOf(added, finished, started).takeIf { it > 0L } ?: now
                        db.execSQL(
                            "UPDATE books SET syncId = ?, updatedAtEpochMs = ? WHERE id = ?",
                            arrayOf<Any>(UUID.randomUUID().toString(), updated, id),
                        )
                    }
                }

                // Backfill watch_items with unique UUIDs and best-known update timestamp.
                db.query("SELECT id, addedAtEpochMs, watchedAtEpochMs FROM watch_items").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val added = if (cursor.isNull(1)) 0L else cursor.getLong(1)
                        val watched = if (cursor.isNull(2)) 0L else cursor.getLong(2)
                        val updated = maxOf(added, watched).takeIf { it > 0L } ?: now
                        db.execSQL(
                            "UPDATE watch_items SET syncId = ?, updatedAtEpochMs = ? WHERE id = ?",
                            arrayOf<Any>(UUID.randomUUID().toString(), updated, id),
                        )
                    }
                }

                // Backfill followed_authors with unique UUIDs and best-known update timestamp.
                db.query("SELECT id, lastCheckedAtEpochMs FROM followed_authors").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val checked = if (cursor.isNull(1)) 0L else cursor.getLong(1)
                        val updated = checked.takeIf { it > 0L } ?: now
                        db.execSQL(
                            "UPDATE followed_authors SET syncId = ?, updatedAtEpochMs = ? WHERE id = ?",
                            arrayOf<Any>(UUID.randomUUID().toString(), updated, id),
                        )
                    }
                }

                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_books_syncId` ON `books` (`syncId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_deletedAtEpochMs` ON `books` (`deletedAtEpochMs`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_watch_items_syncId` ON `watch_items` (`syncId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_watch_items_deletedAtEpochMs` ON `watch_items` (`deletedAtEpochMs`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_followed_authors_syncId` ON `followed_authors` (`syncId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_followed_authors_deletedAtEpochMs` ON `followed_authors` (`deletedAtEpochMs`)")
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN completedDatesJson TEXT")
                db.execSQL("ALTER TABLE watch_items ADD COLUMN completedDatesJson TEXT")
                db.execSQL("UPDATE books SET completedDatesJson = '[' || finishedAtEpochMs || ']' WHERE finishedAtEpochMs IS NOT NULL AND finishedAtEpochMs > 0")
                db.execSQL("UPDATE watch_items SET completedDatesJson = '[' || watchedAtEpochMs || ']' WHERE watchedAtEpochMs IS NOT NULL AND watchedAtEpochMs > 0")
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_cache` (
                        `cacheKey` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `itemKey` TEXT,
                        `boundarySignature` TEXT,
                        `payloadJson` TEXT NOT NULL,
                        `model` TEXT NOT NULL,
                        `generatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_cache_kind` ON `ai_cache` (`kind`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_cache_itemKey` ON `ai_cache` (`itemKey`)")
            }
        }

        fun build(context: Context): IndexDatabase = Room.databaseBuilder(
            context.applicationContext,
            IndexDatabase::class.java,
            DB_NAME,
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .build()
    }
}
