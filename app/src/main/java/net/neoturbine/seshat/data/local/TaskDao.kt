package net.neoturbine.seshat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query(
        """
        SELECT * FROM tasks
        WHERE active_month = :activeMonth AND status != 'MIGRATED'
        ORDER BY logged_date DESC, created_at DESC, sort_order DESC
        """
    )
    fun observeActiveMonthTasks(activeMonth: String): Flow<List<TaskEntity>>

    @Query(
        """
        SELECT * FROM tasks
        WHERE active_month = :activeMonth AND status != 'MIGRATED'
        ORDER BY logged_date DESC, created_at DESC, sort_order DESC
        """
    )
    suspend fun getActiveMonthTasks(activeMonth: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id LIMIT 1")
    suspend fun getTaskById(id: String): TaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(entity: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTasks(entities: List<TaskEntity>)

    @Transaction
    suspend fun applyRollover(
        updatedClosingTasks: List<TaskEntity>,
        insertedTargetTasks: List<TaskEntity>
    ) {
        if (updatedClosingTasks.isNotEmpty()) {
            upsertTasks(updatedClosingTasks)
        }
        if (insertedTargetTasks.isNotEmpty()) {
            upsertTasks(insertedTargetTasks)
        }
    }

    @Query(
        """
        SELECT * FROM tasks
        WHERE active_month < :beforeMonth
        ORDER BY active_month DESC, logged_date ASC, created_at ASC, sort_order ASC
        """
    )
    fun observeClosedMonthsTasks(beforeMonth: String): Flow<List<TaskEntity>>

    @Query(
        """
        SELECT * FROM tasks
        WHERE active_month = :yearMonth
        ORDER BY logged_date ASC, created_at ASC, sort_order ASC
        """
    )
    fun observeAllTasksForMonth(yearMonth: String): Flow<List<TaskEntity>>

    @Query("SELECT COUNT(*) FROM tasks")
    fun observeTotalTaskCount(): Flow<Int>

    @Query("SELECT COUNT(DISTINCT active_month) FROM tasks WHERE active_month < :beforeMonth")
    fun observeArchivedMonthCount(beforeMonth: String): Flow<Int>

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteTaskById(id: String)
}
