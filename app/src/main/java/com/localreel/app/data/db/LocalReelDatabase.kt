package com.localreel.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [VideoEntity::class, BookmarkEntity::class, TrashEntity::class, VaultEntity::class, PlaybackRuleEntity::class],
    version = 5,
    exportSchema = false
)
abstract class LocalReelDatabase : RoomDatabase() {
    abstract fun videoDao(): VideoDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun trashDao(): TrashDao
    abstract fun vaultDao(): VaultDao
    abstract fun playbackRuleDao(): PlaybackRuleDao

    companion object {
        @Volatile
        private var instance: LocalReelDatabase? = null

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `playback_rules` (" +
                        "`targetKey` TEXT NOT NULL, " +
                        "`targetType` TEXT NOT NULL, " +
                        "`startFromBeginning` INTEGER NOT NULL, " +
                        "`clipStartMs` INTEGER NOT NULL, " +
                        "`clipEndMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`targetKey`))"
                )
            }
        }

        fun get(context: Context): LocalReelDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalReelDatabase::class.java,
                    "localreel.db"
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(MIGRATION_4_5)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
    }
}
