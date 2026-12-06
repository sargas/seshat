package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class BuildRolloverQueueUseCaseTest {
    private val useCase = BuildRolloverQueueUseCase()
    private val nov2026 = YearMonth.of(2026, 11)
    private val dec2026 = YearMonth.of(2026, 12)

    @Test
    fun `orders prior-month open tasks by carryover desc then loggedDate asc and excludes target month captures`() {
        val spreadTwoMonths =
            task(
                id = "spread-2",
                loggedDate = LocalDate.of(2026, 9, 10),
                carryoverCount = 2,
                createdEpoch = 200L,
            )
        val spreadOneMonthOlder =
            task(
                id = "spread-1-old",
                loggedDate = LocalDate.of(2026, 10, 2),
                carryoverCount = 1,
                createdEpoch = 300L,
            )
        val spreadOneMonthNewer =
            task(
                id = "spread-1-new",
                loggedDate = LocalDate.of(2026, 10, 15),
                carryoverCount = 1,
                createdEpoch = 100L,
            )
        val earlierPriorMonthDaily =
            task(
                id = "oct-open",
                activeMonth = YearMonth.of(2026, 10),
                loggedDate = LocalDate.of(2026, 10, 20),
                carryoverCount = 0,
                createdEpoch = 350L,
            )
        val dailyEarly =
            task(
                id = "daily-early",
                loggedDate = LocalDate.of(2026, 11, 3),
                carryoverCount = 0,
                createdEpoch = 400L,
            )
        val dailyLateFirst =
            task(
                id = "daily-late-1",
                loggedDate = LocalDate.of(2026, 11, 27),
                carryoverCount = 0,
                createdEpoch = 500L,
            )
        val dailyLateSecond =
            task(
                id = "daily-late-2",
                loggedDate = LocalDate.of(2026, 11, 27),
                carryoverCount = 0,
                createdEpoch = 600L,
            )
        val doneTask =
            task(
                id = "done",
                status = TaskStatus.DONE,
                loggedDate = LocalDate.of(2026, 11, 1),
            )
        val crossedTask =
            task(
                id = "crossed",
                status = TaskStatus.CROSSED_OUT,
                loggedDate = LocalDate.of(2026, 11, 2),
            )
        val migratedTask =
            task(
                id = "migrated",
                status = TaskStatus.MIGRATED,
                loggedDate = LocalDate.of(2026, 11, 4),
            )
        val decPreRolloverCapture =
            task(
                id = "dec-capture",
                activeMonth = dec2026,
                loggedDate = LocalDate.of(2026, 12, 1),
            )

        val queue =
            useCase(
                targetMonth = dec2026,
                tasks =
                    listOf(
                        dailyLateSecond,
                        spreadOneMonthNewer,
                        doneTask,
                        dailyEarly,
                        crossedTask,
                        spreadTwoMonths,
                        migratedTask,
                        decPreRolloverCapture,
                        earlierPriorMonthDaily,
                        dailyLateFirst,
                        spreadOneMonthOlder,
                    ),
            )

        assertEquals(
            listOf(
                "spread-2",
                "spread-1-old",
                "spread-1-new",
                "oct-open",
                "daily-early",
                "daily-late-1",
                "daily-late-2",
            ),
            queue.map { it.id },
        )
    }

    @Test
    fun `returns empty queue when all prior-month tasks are resolved and only current-month tasks are open`() {
        val queue =
            useCase(
                targetMonth = dec2026,
                tasks =
                    listOf(
                        task(id = "done", status = TaskStatus.DONE),
                        task(id = "crossed", status = TaskStatus.CROSSED_OUT),
                        task(id = "dec-new", activeMonth = dec2026, loggedDate = LocalDate.of(2026, 12, 1)),
                    ),
            )

        assertTrue(queue.isEmpty())
    }

    private fun task(
        id: String,
        status: TaskStatus = TaskStatus.OPEN,
        activeMonth: YearMonth = nov2026,
        loggedDate: LocalDate = LocalDate.of(2026, 11, 10),
        carryoverCount: Int = 0,
        createdEpoch: Long = 1_000L,
    ) = Task(
        id = id,
        title = "Task $id",
        status = status,
        loggedDate = loggedDate,
        activeMonth = activeMonth,
        carryoverCount = carryoverCount,
        originTaskId = if (carryoverCount > 0) "origin-$id" else null,
        createdAt = Instant.ofEpochMilli(createdEpoch),
    )
}
