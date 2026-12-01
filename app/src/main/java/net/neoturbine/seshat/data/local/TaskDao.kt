package net.neoturbine.seshat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT active_year_month FROM journal_meta WHERE id = ${JournalMetaEntity.SINGLETON_ID} LIMIT 1")
    fun observeActiveYearMonth(): Flow<String?>

    @Query("SELECT active_year_month FROM journal_meta WHERE id = ${JournalMetaEntity.SINGLETON_ID} LIMIT 1")
    suspend fun getActiveYearMonth(): String?

    @Query("SELECT last_daily_reflection_date FROM journal_meta WHERE id = ${JournalMetaEntity.SINGLETON_ID} LIMIT 1")
    fun observeLastDailyReflectionDate(): Flow<String?>

    @Query("SELECT * FROM journal_meta WHERE id = ${JournalMetaEntity.SINGLETON_ID} LIMIT 1")
    suspend fun getJournalMeta(): JournalMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJournalMeta(meta: JournalMetaEntity)

    @Transaction
    suspend fun setLastDailyReflectionDate(
        date: String?,
        fallbackActiveMonth: String,
    ) {
        val existing = getJournalMeta()
        if (existing != null) {
            upsertJournalMeta(existing.copy(lastDailyReflectionDate = date))
        } else if (date != null) {
            upsertJournalMeta(
                JournalMetaEntity(
                    activeYearMonth = fallbackActiveMonth,
                    lastDailyReflectionDate = date,
                ),
            )
        }
    }

    @Query("SELECT MIN(active_month) FROM tasks WHERE status = 'OPEN'")
    suspend fun getEarliestOpenTaskMonth(): String?

    @Query(
        """
        SELECT * FROM tasks
        WHERE active_month >= :activeMonth AND status != 'MIGRATED'
        ORDER BY logged_date DESC, created_at DESC, sort_order DESC
        """,
    )
    fun observeActiveMonthTasks(activeMonth: String): Flow<List<TaskEntity>>

    @Query(
        """
        SELECT * FROM tasks
        WHERE active_month >= :activeMonth AND status != 'MIGRATED'
        ORDER BY logged_date DESC, created_at DESC, sort_order DESC
        """,
    )
    suspend fun getActiveMonthTasks(activeMonth: String): List<TaskEntity>

    @Query(
        """
        SELECT * FROM tasks
        WHERE active_month < :beforeMonth AND status = 'OPEN'
        ORDER BY logged_date ASC, created_at ASC, sort_order ASC
        """,
    )
    suspend fun getOpenTasksBeforeMonth(beforeMonth: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id LIMIT 1")
    suspend fun getTaskById(id: String): TaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(entity: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTasks(entities: List<TaskEntity>)

    @Transaction
    suspend fun upsertTaskAndEnsureActiveMonth(entity: TaskEntity) {
        upsertTask(entity)
        if (getActiveYearMonth() == null) {
            upsertJournalMeta(JournalMetaEntity(activeYearMonth = entity.activeMonth))
        }
    }

    @Transaction
    suspend fun applyRollover(
        targetMonth: String,
        updatedClosingTasks: List<TaskEntity>,
        insertedTargetTasks: List<TaskEntity>,
        dailyReflectionDate: String,
    ) {
        if (updatedClosingTasks.isNotEmpty()) {
            upsertTasks(updatedClosingTasks)
        }
        if (insertedTargetTasks.isNotEmpty()) {
            upsertTasks(insertedTargetTasks)
        }
        upsertJournalMeta(
            JournalMetaEntity(
                activeYearMonth = targetMonth,
                lastDailyReflectionDate = dailyReflectionDate,
            ),
        )
    }

    @Query(
        """
        SELECT * FROM tasks
        WHERE active_month < :beforeMonth
        ORDER BY active_month DESC, logged_date ASC, created_at ASC, sort_order ASC
        """,
    )
    fun observeClosedMonthsTasks(beforeMonth: String): Flow<List<TaskEntity>>

    @Query(
        """
        SELECT * FROM tasks
        WHERE active_month = :yearMonth
        ORDER BY logged_date ASC, created_at ASC, sort_order ASC
        """,
    )
    fun observeAllTasksForMonth(yearMonth: String): Flow<List<TaskEntity>>

    @Query("SELECT COUNT(*) FROM tasks")
    fun observeTotalTaskCount(): Flow<Int>

    @Query("SELECT COUNT(DISTINCT active_month) FROM tasks WHERE active_month < :beforeMonth")
    fun observeArchivedMonthCount(beforeMonth: String): Flow<Int>

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteTaskById(id: String)
}
