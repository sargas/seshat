package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class BuildArchiveUseCaseTest {
    private val useCase = BuildArchiveUseCase()

    @Test
    fun `builds reverse-chronological closed months strictly earlier than active month`() {
        val activeMonth = YearMonth.of(2027, 1)
        val oct = YearMonth.of(2026, 10)
        val dec = YearMonth.of(2026, 12)

        val closedMonths =
            useCase.buildClosedMonths(
                activeMonth = activeMonth,
                closedTasks =
                    listOf(
                        testTask(
                            id = "oct-done",
                            activeMonth = oct,
                            loggedDate = oct.atDay(1),
                            status = TaskStatus.DONE,
                        ),
                        testTask(
                            id = "oct-cross",
                            activeMonth = oct,
                            loggedDate = oct.atDay(1),
                            status = TaskStatus.CROSSED_OUT,
                        ),
                        testTask(
                            id = "dec-done-1",
                            activeMonth = dec,
                            loggedDate = dec.atDay(1),
                            status = TaskStatus.DONE,
                        ),
                        testTask(
                            id = "dec-done-2",
                            activeMonth = dec,
                            loggedDate = dec.atDay(1),
                            status = TaskStatus.DONE,
                        ),
                        testTask(
                            id = "dec-mig",
                            activeMonth = dec,
                            loggedDate = dec.atDay(1),
                            status = TaskStatus.MIGRATED,
                        ),
                        testTask(
                            id = "jan-active",
                            activeMonth = activeMonth,
                            loggedDate = activeMonth.atDay(1),
                            status = TaskStatus.OPEN,
                        ),
                    ),
            )

        assertEquals(listOf(dec, oct), closedMonths)
    }

    @Test
    fun `builds read-only archived month detail preserving migrated items and omitting empty dates`() {
        val nov = YearMonth.of(2026, 11)
        val spreadMigrated =
            testTask(
                id = "spread-mig",
                activeMonth = nov,
                status = TaskStatus.MIGRATED,
                loggedDate = LocalDate.of(2026, 10, 4),
                carryoverCount = 1,
            )
        val day5Done =
            testTask(
                id = "day5-done",
                activeMonth = nov,
                status = TaskStatus.DONE,
                loggedDate = LocalDate.of(2026, 11, 5),
                createdAt = Instant.ofEpochMilli(100L),
            )
        val day5Migrated =
            testTask(
                id = "day5-mig",
                activeMonth = nov,
                status = TaskStatus.MIGRATED,
                loggedDate = LocalDate.of(2026, 11, 5),
                createdAt = Instant.ofEpochMilli(200L),
            )
        val day20Crossed =
            testTask(
                id = "day20-cross",
                activeMonth = nov,
                status = TaskStatus.CROSSED_OUT,
                loggedDate = LocalDate.of(2026, 11, 20),
                createdAt = Instant.ofEpochMilli(300L),
            )

        val detail =
            useCase.buildArchivedMonthDetail(
                yearMonth = nov,
                tasks = listOf(day20Crossed, day5Migrated, spreadMigrated, day5Done),
            )

        assertEquals(listOf("spread-mig"), detail.monthlySpread.map { it.id })
        assertEquals(
            listOf(LocalDate.of(2026, 11, 5), LocalDate.of(2026, 11, 20)),
            detail.dailyLogs.map { it.date },
        )
        assertEquals(listOf("day5-done", "day5-mig"), detail.dailyLogs[0].tasks.map { it.id })
        assertEquals(listOf("day20-cross"), detail.dailyLogs[1].tasks.map { it.id })
    }
}
