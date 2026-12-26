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
    version = 7,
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

        private fun hasColumn(db: SupportSQLiteDatabase, table: String, col: String): Boolean {
            db.query("PRAGMA table_info(`$table`)").use { c ->
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) {
                    if (nameIdx >= 0 && c.getString(nameIdx) == col) return true
                }
            }
            return false
        }

        private fun ensureBaseV4Tables(db: SupportSQLiteDatabase) {
            if (!hasColumn(db, "videos", "lastPositionMs")) db.execSQL("ALTER TABLE `videos` ADD COLUMN `lastPositionMs` INTEGER NOT NULL DEFAULT 0")
            if (!hasColumn(db, "videos", "playCount")) db.execSQL("ALTER TABLE `videos` ADD COLUMN `playCount` INTEGER NOT NULL DEFAULT 0")
            if (!hasColumn(db, "videos", "lastPlayedAt")) db.execSQL("ALTER TABLE `videos` ADD COLUMN `lastPlayedAt` INTEGER NOT NULL DEFAULT 0")
            if (!hasColumn(db, "videos", "rating")) db.execSQL("ALTER TABLE `videos` ADD COLUMN `rating` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_videos_parentPath_lastModified` ON `videos` (`parentPath`, `lastModified`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_videos_rootPath_customOrder` ON `videos` (`rootPath`, `customOrder`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_videos_lastPlayedAt` ON `videos` (`lastPlayedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_videos_rating` ON `videos` (`rating`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `bookmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `videoPath` TEXT NOT NULL, `videoName` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_bookmarks_videoPath` ON `bookmarks` (`videoPath`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `trash_items` (`trashPath` TEXT NOT NULL, `originalPath` TEXT NOT NULL, `originalName` TEXT NOT NULL, `parentPath` TEXT NOT NULL, `rootPath` TEXT NOT NULL, `lastModified` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`trashPath`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `vault_items` (`vaultPath` TEXT NOT NULL, `originalPath` TEXT NOT NULL, `originalName` TEXT NOT NULL, `parentPath` TEXT NOT NULL, `rootPath` TEXT NOT NULL, `lastModified` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `lockedAt` INTEGER NOT NULL, PRIMARY KEY(`vaultPath`))")
        }

        private val MIGRATION_1_4 = object : Migration(1, 4) { override fun migrate(db: SupportSQLiteDatabase) = ensureBaseV4Tables(db) }
        private val MIGRATION_2_4 = object : Migration(2, 4) { override fun migrate(db: SupportSQLiteDatabase) = ensureBaseV4Tables(db) }
        private val MIGRATION_3_4 = object : Migration(3, 4) { override fun migrate(db: SupportSQLiteDatabase) = ensureBaseV4Tables(db) }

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

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("trash_items", "vault_items")) {
                    if (!hasColumn(db, table, "customOrder")) db.execSQL("ALTER TABLE `$table` ADD COLUMN `customOrder` INTEGER NOT NULL DEFAULT 0")
                    if (!hasColumn(db, table, "lastPositionMs")) db.execSQL("ALTER TABLE `$table` ADD COLUMN `lastPositionMs` INTEGER NOT NULL DEFAULT 0")
                    if (!hasColumn(db, table, "playCount")) db.execSQL("ALTER TABLE `$table` ADD COLUMN `playCount` INTEGER NOT NULL DEFAULT 0")
                    if (!hasColumn(db, table, "lastPlayedAt")) db.execSQL("ALTER TABLE `$table` ADD COLUMN `lastPlayedAt` INTEGER NOT NULL DEFAULT 0")
                    if (!hasColumn(db, table, "rating")) db.execSQL("ALTER TABLE `$table` ADD COLUMN `rating` INTEGER NOT NULL DEFAULT 0")
                }
            }
        }

        fun get(context: Context): LocalReelDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, LocalReelDatabase::class.java, "localreel.db")
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addCallback(object : Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            runCatching {
                                db.execSQL("PRAGMA synchronous = NORMAL")
                                db.execSQL("PRAGMA cache_size = -8000")
                            }
                        }
                    })
                    .addMigrations(MIGRATION_1_4, MIGRATION_2_4, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { instance = it }
            }
    }
}
