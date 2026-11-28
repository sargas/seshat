package net.neoturbine.seshat.domain.port

import net.neoturbine.seshat.domain.model.Task
import kotlinx.coroutines.flow.Flow
import java.time.YearMonth

/**
 * Outbound port for persisting and observing bullet-journal tasks.
 */
interface TaskRepository {
    fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>>
    suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task>
    suspend fun getTaskById(id: String): Task?
    suspend fun upsertTask(task: Task)
    suspend fun deleteTask(id: String)
    suspend fun applyRollover(
        updatedClosingTasks: List<Task>,
        insertedTargetTasks: List<Task>
    )
    fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>>
    fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>>
    fun observeTotalTaskCount(): Flow<Int>
    fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int>
}
