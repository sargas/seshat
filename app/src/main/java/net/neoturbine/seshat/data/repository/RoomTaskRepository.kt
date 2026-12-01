package net.neoturbine.seshat.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import net.neoturbine.seshat.data.local.JournalMetaEntity
import net.neoturbine.seshat.data.local.TaskDao
import net.neoturbine.seshat.data.local.toDomain
import net.neoturbine.seshat.data.local.toEntity
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException

class RoomTaskRepository(
    private val taskDao: TaskDao,
    private val clockProvider: ClockProvider,
    private val legacyActiveMonthProvider: suspend () -> YearMonth? = { null },
) : TaskRepository {
    override fun observeActiveYearMonth(): Flow<YearMonth> =
        taskDao
            .observeActiveYearMonth()
            .map { raw ->
                if (raw != null) {
                    parseActiveYearMonth(raw)
                } else {
                    resolveAndSeedInitialActiveMonth()
                }
            }.distinctUntilChanged()

    private suspend fun resolveAndSeedInitialActiveMonth(): YearMonth {
        val legacyMonth = legacyActiveMonthProvider()
        if (legacyMonth != null) {
            taskDao.upsertJournalMeta(JournalMetaEntity(activeYearMonth = legacyMonth.toString()))
            return legacyMonth
        }

        val earliestOpenRaw = taskDao.getEarliestOpenTaskMonth()
        if (earliestOpenRaw != null) {
            val earliestOpenMonth = parseActiveYearMonth(earliestOpenRaw)
            taskDao.upsertJournalMeta(JournalMetaEntity(activeYearMonth = earliestOpenMonth.toString()))
            return earliestOpenMonth
        }

        return clockProvider.currentYearMonth()
    }

    private fun parseActiveYearMonth(raw: String): YearMonth =
        try {
            YearMonth.parse(raw)
        } catch (e: DateTimeParseException) {
            throw IllegalStateException("Corrupted journal_meta row: invalid 'active_year_month' column value", e)
        }

    override fun observeLastDailyReflectionDate(): Flow<LocalDate?> =
        taskDao
            .observeLastDailyReflectionDate()
            .map { raw -> raw?.let { parseLastDailyReflectionDate(it) } }
            .distinctUntilChanged()

    override suspend fun setLastDailyReflectionDate(date: LocalDate?) {
        taskDao.setLastDailyReflectionDate(
            date = date?.toString(),
            fallbackActiveMonth = clockProvider.currentYearMonth().toString(),
        )
    }

    private fun parseLastDailyReflectionDate(raw: String): LocalDate =
        try {
            LocalDate.parse(raw)
        } catch (e: DateTimeParseException) {
            throw IllegalStateException(
                "Corrupted journal_meta row: invalid 'last_daily_reflection_date' column value",
                e,
            )
        }

    override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
        taskDao
            .observeActiveMonthTasks(activeMonth.toString())
            .map { entities -> entities.map { it.toDomain() } }

    override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
        taskDao
            .getActiveMonthTasks(activeMonth.toString())
            .map { it.toDomain() }

    override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> =
        taskDao
            .getOpenTasksBeforeMonth(beforeMonth.toString())
            .map { it.toDomain() }

    override suspend fun getTaskById(id: String): Task? = taskDao.getTaskById(id)?.toDomain()

    override suspend fun upsertTask(task: Task) {
        taskDao.upsertTaskAndEnsureActiveMonth(task.toEntity())
    }

    override suspend fun deleteTask(id: String) {
        taskDao.deleteTaskById(id)
    }

    override suspend fun applyRollover(
        targetMonth: YearMonth,
        updatedClosingTasks: List<Task>,
        insertedTargetTasks: List<Task>,
        dailyReflectionDate: LocalDate,
    ) {
        taskDao.applyRollover(
            targetMonth = targetMonth.toString(),
            updatedClosingTasks = updatedClosingTasks.map { it.toEntity() },
            insertedTargetTasks = insertedTargetTasks.map { it.toEntity() },
            dailyReflectionDate = dailyReflectionDate.toString(),
        )
    }

    override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
        taskDao
            .observeClosedMonthsTasks(beforeMonth.toString())
            .map { entities -> entities.map { it.toDomain() } }

    override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
        taskDao
            .observeAllTasksForMonth(yearMonth.toString())
            .map { entities -> entities.map { it.toDomain() } }

    override fun observeTotalTaskCount(): Flow<Int> = taskDao.observeTotalTaskCount()

    override fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int> =
        taskDao.observeArchivedMonthCount(beforeMonth.toString())
}
