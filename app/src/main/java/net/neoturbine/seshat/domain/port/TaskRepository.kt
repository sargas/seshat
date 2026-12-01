package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.flow.Flow
import net.neoturbine.seshat.domain.model.Task
import java.time.LocalDate
import java.time.YearMonth

/**
 * Outbound port for persisting and observing bullet-journal tasks and synced metadata.
 */
interface TaskRepository {
    fun observeActiveYearMonth(): Flow<YearMonth>

    /**
     * Observes the most recent calendar day marked reflected (via Daily Reflection or Monthly
     * Reflection), or `null` if no reflection has been recorded yet.
     */
    fun observeLastDailyReflectionDate(): Flow<LocalDate?>

    /**
     * Records (or clears, for Undo) the most recent calendar day marked reflected.
     */
    suspend fun setLastDailyReflectionDate(date: LocalDate?)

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
     * Atomically applies Monthly Reflection closing updates, carried-over target tasks, advances
     * the persisted active rolling month to [targetMonth], and records [dailyReflectionDate] as
     * covered in a single transaction.
     */
    suspend fun applyRollover(
        targetMonth: YearMonth,
        updatedClosingTasks: List<Task>,
        insertedTargetTasks: List<Task>,
        dailyReflectionDate: LocalDate,
    )

    fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>>

    fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>>

    fun observeTotalTaskCount(): Flow<Int>

    fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int>
}
