package net.neoturbine.seshat.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Single-row metadata table storing the journal's current active rolling month inside Room
 * so Monthly Reflection task updates and advancing `active_year_month` commit in one atomic
 * SQLite transaction.
 */
@Entity(tableName = "journal_meta")
data class JournalMetaEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "active_year_month")
    val activeYearMonth: String,
    @ColumnInfo(name = "last_daily_reflection_date")
    val lastDailyReflectionDate: String? = null,
) {
    companion object {
        const val SINGLETON_ID: Int = 1
    }
}
