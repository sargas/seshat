package net.neoturbine.seshat.data.repository

import net.neoturbine.seshat.data.local.TaskDao
import net.neoturbine.seshat.data.local.toDomain
import net.neoturbine.seshat.data.local.toEntity
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.TaskRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.YearMonth

class RoomTaskRepository(
    private val taskDao: TaskDao
) : TaskRepository {

    override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
        taskDao.observeActiveMonthTasks(activeMonth.toString())
            .map { entities -> entities.map { it.toDomain() } }

    override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
        taskDao.getActiveMonthTasks(activeMonth.toString())
            .map { it.toDomain() }

    override suspend fun getTaskById(id: String): Task? =
        taskDao.getTaskById(id)?.toDomain()

    override suspend fun upsertTask(task: Task) {
        taskDao.upsertTask(task.toEntity())
    }

    override suspend fun deleteTask(id: String) {
        taskDao.deleteTaskById(id)
    }

    override suspend fun applyRollover(
        updatedClosingTasks: List<Task>,
        insertedTargetTasks: List<Task>
    ) {
        taskDao.applyRollover(
            updatedClosingTasks = updatedClosingTasks.map { it.toEntity() },
            insertedTargetTasks = insertedTargetTasks.map { it.toEntity() }
        )
    }

    override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
        taskDao.observeClosedMonthsTasks(beforeMonth.toString())
            .map { entities -> entities.map { it.toDomain() } }

    override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
        taskDao.observeAllTasksForMonth(yearMonth.toString())
            .map { entities -> entities.map { it.toDomain() } }

    override fun observeTotalTaskCount(): Flow<Int> =
        taskDao.observeTotalTaskCount()

    override fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int> =
        taskDao.observeArchivedMonthCount(beforeMonth.toString())
}
