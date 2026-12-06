package net.neoturbine.seshat.testutil

import kotlinx.coroutines.runBlocking
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class FakeTaskRepositoryTest {
    private val task =
        Task(
            id = "task_1",
            title = "Example task",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 30),
            activeMonth = YearMonth.of(2026, 11),
            createdAt = Instant.parse("2026-11-30T12:00:00Z"),
        )

    @Test
    fun `createTask rejects payloads that violate Firestore carryover invariants`() {
        val repository = FakeTaskRepository(initialMonth = task.activeMonth)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.createTask(task.copy(carryoverCount = 1))
            }
        }
    }

    @Test
    fun `updateTask rejects writes to terminal migrated documents`() {
        val migratedTask = task.copy(status = TaskStatus.MIGRATED)
        val repository = FakeTaskRepository(initialMonth = task.activeMonth, initialTasks = listOf(migratedTask))

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.updateTask(migratedTask, migratedTask.copy(title = "Changed task"))
            }
        }
    }

    @Test
    fun `applyRollover rejects inserted carryovers without a valid origin`() {
        val repository = FakeTaskRepository(initialMonth = task.activeMonth)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks = emptyList(),
                    insertedTargetTasks =
                        listOf(
                            task.copy(
                                id = "task_2",
                                carryoverCount = 1,
                                originTaskId = null,
                            ),
                        ),
                    dailyReflectionDate = LocalDate.of(2026, 12, 1),
                )
            }
        }
    }
}
