package ir.subrunner.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Database(
    entities = [
        SourceEntity::class,
        NodeEntity::class,
        NodeSourceEntity::class,
        NodeStateEntity::class,
        TestResultEntity::class,
        RunEntity::class,
        LogEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
    abstract fun nodeDao(): NodeDao
    abstract fun runDao(): RunDao
    abstract fun logDao(): LogDao
    abstract fun importDao(): ImportDao

    companion object {
        private const val NAME = "subrunner.db"

        /**
         * Explicit migration list. Version 1 is the initial schema; every future schema change
         * must add a migration here (tested in instrumentation tests) instead of destructive
         * fallbacks, so that user PASSED data survives app updates.
         */
        val MIGRATIONS: Array<Migration> = emptyArray()

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
