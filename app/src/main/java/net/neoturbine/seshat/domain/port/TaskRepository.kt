package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.flow.Flow
import net.neoturbine.seshat.domain.model.Task
import java.time.YearMonth

/**
 * Outbound port for persisting and observing bullet-journal tasks and active-month state.
 */
interface TaskRepository {
    fun observeActiveYearMonth(): Flow<YearMonth>

    /**
     * Observes all non-migrated tasks belonging to [activeMonth] or any newer calendar month
     * (`activeMonth >= activeMonth`), keeping pre-rollover captures immediately visible.
     */
    fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>>

    /**
     * Returns all non-migrated tasks belonging to [activeMonth] or any newer calendar month.
     */
    suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task>

    /**
     * Returns all OPEN tasks from months strictly before [beforeMonth] for Monthly Reflection triage.
     */
    suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task>

    suspend fun getTaskById(id: String): Task?
    suspend fun upsertTask(task: Task)
    suspend fun deleteTask(id: String)

    /**
     * Atomically applies Monthly Reflection closing updates, carried-over target tasks, and
     * advances the persisted active rolling month to [targetMonth] in a single transaction.
     */
    suspend fun applyRollover(
        targetMonth: YearMonth,
        updatedClosingTasks: List<Task>,
        insertedTargetTasks: List<Task>
    )

    fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>>
    fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>>
    fun observeTotalTaskCount(): Flow<Int>
    fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int>
}
