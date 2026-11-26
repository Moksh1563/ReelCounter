package com.reelcounter.app.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Database migration tests.
 *
 * v1 shipped with `exportSchema = false`, so there is no `1.json` for [MigrationTestHelper]
 * to build a v1 database from. Instead [migrate1To2KeepsDataAndMatchesSchema] creates the v1
 * tables by hand (DDL copied from what Room generated for the v1 entities), stamps
 * `user_version = 1`, then opens it through Room with [AppDatabase.MIGRATION_1_2]. Room runs the
 * migration and validates the result against the compiled v2 schema on open, throwing
 * `IllegalStateException("Migration didn't properly handle ...")` on any mismatch.
 *
 * From v2 on, schemas are exported to `app/schemas` and packaged as androidTest assets, so
 * future migrations (2 -> 3, ...) should use [helper] `createDatabase` / `runMigrationsAndValidate`.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        context.deleteDatabase(TEST_DB)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(TEST_DB)
    }

    @Test
    fun migrate1To2KeepsDataAndMatchesSchema() {
        createV1Database()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, TEST_DB)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            // Opening triggers the migration plus Room's v2 schema validation.
            val sqlite = db.openHelper.writableDatabase
            assertEquals(2, sqlite.version)
            assertEquals(1, countRows(sqlite, "reel_views"))
            assertEquals(1, countRows(sqlite, "watch_sessions"))
            assertEquals(0, countRows(sqlite, "seen_reels"))
        } finally {
            db.close()
        }
    }

    @Test
    fun exportedV2SchemaOpensWithRoom() {
        // Built from app/schemas/com.reelcounter.app.data.AppDatabase/2.json.
        helper.createDatabase(TEST_DB, 2).close()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, TEST_DB)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(0, countRows(db.openHelper.writableDatabase, "reel_views"))
        } finally {
            db.close()
        }
    }

    /** Creates [TEST_DB] at user_version 1 with the v1 tables and one row in each. */
    private fun createV1Database() {
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                V1_DDL.forEach { sql -> db.execSQL(sql) }
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(TEST_DB)
            .callback(callback)
            .build()
        val openHelper = FrameworkSQLiteOpenHelperFactory().create(config)
        try {
            val db = openHelper.writableDatabase
            db.execSQL(
                "INSERT INTO reel_views (timestamp, day, hour, app) VALUES (?, ?, ?, ?)",
                arrayOf<Any?>(1_700_000_000_000L, "2023-11-14", 22, "INSTAGRAM"),
            )
            db.execSQL(
                "INSERT INTO watch_sessions (app, startTime, endTime, day, reelCount) VALUES (?, ?, ?, ?, ?)",
                arrayOf<Any?>("INSTAGRAM", 1_700_000_000_000L, 1_700_000_060_000L, "2023-11-14", 1),
            )
        } finally {
            openHelper.close()
        }
    }

    private fun countRows(db: SupportSQLiteDatabase, table: String): Int =
        db.query("SELECT COUNT(*) FROM `$table`").use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    private companion object {
        const val TEST_DB = "migration-test.db"

        /** Room-generated DDL for the v1 entities (ReelView, WatchSession), before seen_reels existed. */
        val V1_DDL = listOf(
            "CREATE TABLE IF NOT EXISTS `reel_views` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`timestamp` INTEGER NOT NULL, `day` TEXT NOT NULL, `hour` INTEGER NOT NULL, `app` TEXT NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_reel_views_day` ON `reel_views` (`day`)",
            "CREATE INDEX IF NOT EXISTS `index_reel_views_app` ON `reel_views` (`app`)",
            "CREATE TABLE IF NOT EXISTS `watch_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`app` TEXT NOT NULL, `startTime` INTEGER NOT NULL, `endTime` INTEGER NOT NULL, " +
                "`day` TEXT NOT NULL, `reelCount` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_watch_sessions_day` ON `watch_sessions` (`day`)",
        )
    }
}
