package com.reelcounter.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [ReelView::class, WatchSession::class, SeenReel::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun reelDao(): ReelDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        /** v1 -> v2: adds seen_reels (per-day video fingerprints). Existing counts are kept. */
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `seen_reels` (" +
                        "`day` TEXT NOT NULL, `app` TEXT NOT NULL, `fingerprint` TEXT NOT NULL, " +
                        "PRIMARY KEY(`day`, `app`, `fingerprint`))"
                )
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "reel_counter.db",
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
    }
}
