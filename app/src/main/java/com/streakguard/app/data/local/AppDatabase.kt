package com.streakguard.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE check_log ADD COLUMN challengeUrl TEXT")
        db.execSQL("ALTER TABLE check_log ADD COLUMN streak INTEGER")
        db.execSQL("ALTER TABLE check_log ADD COLUMN known INTEGER NOT NULL DEFAULT 0")
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE check_log ADD COLUMN difficulty TEXT")
        db.execSQL("ALTER TABLE check_log ADD COLUMN questionNumber TEXT")
    }
}

private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX check_log_migration ON check_log(platformId, date, checkedAtEpoch, id)")
        db.execSQL("""
            DELETE FROM check_log WHERE EXISTS (
                SELECT 1 FROM check_log AS newer
                WHERE newer.platformId = check_log.platformId AND newer.date = check_log.date
                AND (newer.checkedAtEpoch > check_log.checkedAtEpoch
                    OR (newer.checkedAtEpoch = check_log.checkedAtEpoch AND newer.id > check_log.id))
            )
        """.trimIndent())
        db.execSQL("DROP INDEX check_log_migration")
        db.execSQL("CREATE UNIQUE INDEX index_check_log_platformId_date ON check_log(platformId, date)")
    }
}

@Database(entities = [CheckLog::class], version = 4, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {

    abstract fun checkLogDao(): CheckLogDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "streakguard.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build().also { instance = it }
            }
    }
}
