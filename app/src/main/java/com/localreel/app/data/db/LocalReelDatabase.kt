package com.localreel.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        VideoEntity::class, BookmarkEntity::class, TrashEntity::class,
        VaultEntity::class, PlaybackRuleEntity::class, PlaylistEntity::class, PlaylistEntryEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class LocalReelDatabase : RoomDatabase() {
    abstract fun videoDao(): VideoDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun trashDao(): TrashDao
    abstract fun vaultDao(): VaultDao
    abstract fun playbackRuleDao(): PlaybackRuleDao
    abstract fun playlistDao(): PlaylistDao

    companion object {
        @Volatile private var instance: LocalReelDatabase? = null

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `playback_rules` (" +
                        "`targetKey` TEXT NOT NULL, `targetType` TEXT NOT NULL, " +
                        "`startFromBeginning` INTEGER NOT NULL, `clipStartMs` INTEGER NOT NULL, " +
                        "`clipEndMs` INTEGER NOT NULL, PRIMARY KEY(`targetKey`))"
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `playlist_entries` (" +
                        "`playlistId` INTEGER NOT NULL, `videoPath` TEXT NOT NULL, `position` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`playlistId`, `videoPath`), " +
                        "FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_entries_playlistId_position` ON `playlist_entries` (`playlistId`, `position`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_entries_videoPath` ON `playlist_entries` (`videoPath`)")
            }
        }

        fun get(context: Context): LocalReelDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, LocalReelDatabase::class.java, "localreel.db")
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(MIGRATION_4_5, MIGRATION_5_6)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
    }
}
