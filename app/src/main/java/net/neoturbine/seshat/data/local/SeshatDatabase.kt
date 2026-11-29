package net.neoturbine.seshat.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [TaskEntity::class, JournalMetaEntity::class],
    version = 2,
    exportSchema = false
)
abstract class SeshatDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao

    companion object {
        const val DATABASE_NAME = "seshat.db"

        /**
         * Non-destructive migration adding the single-row `journal_meta` table so active rolling
         * month state commits atomically alongside Monthly Reflection task updates.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `journal_meta` (
                        `id` INTEGER NOT NULL,
                        `active_year_month` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}
