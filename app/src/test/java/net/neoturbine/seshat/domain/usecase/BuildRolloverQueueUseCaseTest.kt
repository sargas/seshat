package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.testTask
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
            testTask(
                id = "spread-2",
                activeMonth = nov2026,
                loggedDate = LocalDate.of(2026, 9, 10),
                carryoverCount = 2,
                createdAt = Instant.ofEpochMilli(200L),
            )
        val spreadOneMonthOlder =
            testTask(
                id = "spread-1-old",
                activeMonth = nov2026,
                loggedDate = LocalDate.of(2026, 10, 2),
                carryoverCount = 1,
                createdAt = Instant.ofEpochMilli(300L),
            )
        val spreadOneMonthNewer =
            testTask(
                id = "spread-1-new",
                activeMonth = nov2026,
                loggedDate = LocalDate.of(2026, 10, 15),
                carryoverCount = 1,
                createdAt = Instant.ofEpochMilli(100L),
            )
        val earlierPriorMonthDaily =
            testTask(
                id = "oct-open",
                activeMonth = YearMonth.of(2026, 10),
                loggedDate = LocalDate.of(2026, 10, 20),
                createdAt = Instant.ofEpochMilli(350L),
            )
        val dailyEarly =
            testTask(
                id = "daily-early",
                loggedDate = LocalDate.of(2026, 11, 3),
                createdAt = Instant.ofEpochMilli(400L),
            )
        val dailyLateFirst =
            testTask(
                id = "daily-late-1",
                loggedDate = LocalDate.of(2026, 11, 27),
                createdAt = Instant.ofEpochMilli(500L),
            )
        val dailyLateSecond =
            testTask(
                id = "daily-late-2",
                loggedDate = LocalDate.of(2026, 11, 27),
                createdAt = Instant.ofEpochMilli(600L),
            )
        val doneTask = testTask(id = "done", status = TaskStatus.DONE, loggedDate = LocalDate.of(2026, 11, 1))
        val crossedTask =
            testTask(id = "crossed", status = TaskStatus.CROSSED_OUT, loggedDate = LocalDate.of(2026, 11, 2))
        val migratedTask =
            testTask(id = "migrated", status = TaskStatus.MIGRATED, loggedDate = LocalDate.of(2026, 11, 4))
        val decPreRolloverCapture = testTask(id = "dec-capture", loggedDate = LocalDate.of(2026, 12, 1))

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
                        testTask(id = "done", status = TaskStatus.DONE, loggedDate = LocalDate.of(2026, 11, 10)),
                        testTask(
                            id = "crossed",
                            status = TaskStatus.CROSSED_OUT,
                            loggedDate = LocalDate.of(2026, 11, 10),
                        ),
                        testTask(id = "dec-new", loggedDate = LocalDate.of(2026, 12, 1)),
                    ),
            )

        assertTrue(queue.isEmpty())
    }
}
