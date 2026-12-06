package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class BuildArchiveUseCaseTest {
    private val useCase = BuildArchiveUseCase()

    @Test
    fun `builds reverse-chronological summaries strictly earlier than active month`() {
        val activeMonth = YearMonth.of(2027, 1)
        val oct = YearMonth.of(2026, 10)
        val dec = YearMonth.of(2026, 12)

        val summaries =
            useCase.buildClosedMonthSummaries(
                activeMonth = activeMonth,
                closedTasks =
                    listOf(
                        task("oct-done", oct, TaskStatus.DONE),
                        task("oct-cross", oct, TaskStatus.CROSSED_OUT),
                        task("dec-done-1", dec, TaskStatus.DONE),
                        task("dec-done-2", dec, TaskStatus.DONE),
                        task("dec-mig", dec, TaskStatus.MIGRATED),
                        task("jan-active", activeMonth, TaskStatus.OPEN),
                    ),
            )

        assertEquals(listOf(dec, oct), summaries.map { it.yearMonth })

        val decSummary = summaries[0]
        assertEquals(2, decSummary.doneCount)
        assertEquals(1, decSummary.migratedCount)
        assertEquals(0, decSummary.crossedOutCount)
        assertEquals(3, decSummary.totalCount)

        val octSummary = summaries[1]
        assertEquals(1, octSummary.doneCount)
        assertEquals(0, octSummary.migratedCount)
        assertEquals(1, octSummary.crossedOutCount)
        assertEquals(2, octSummary.totalCount)
    }

    @Test
    fun `builds read-only archived month detail preserving migrated items and omitting empty dates`() {
        val nov = YearMonth.of(2026, 11)
        val spreadMigrated =
            task(
                id = "spread-mig",
                month = nov,
                status = TaskStatus.MIGRATED,
                loggedDate = LocalDate.of(2026, 10, 4),
                carryoverCount = 1,
            )
        val day5Done =
            task(
                id = "day5-done",
                month = nov,
                status = TaskStatus.DONE,
                loggedDate = LocalDate.of(2026, 11, 5),
                createdEpoch = 100L,
            )
        val day5Migrated =
            task(
                id = "day5-mig",
                month = nov,
                status = TaskStatus.MIGRATED,
                loggedDate = LocalDate.of(2026, 11, 5),
                createdEpoch = 200L,
            )
        val day20Crossed =
            task(
                id = "day20-cross",
                month = nov,
                status = TaskStatus.CROSSED_OUT,
                loggedDate = LocalDate.of(2026, 11, 20),
                createdEpoch = 300L,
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
        assertEquals(
            listOf("day5-done", "day5-mig"),
            detail.dailyLogs[0].tasks.map { it.id },
        )
        assertEquals(
            listOf("day20-cross"),
            detail.dailyLogs[1].tasks.map { it.id },
        )
    }

    private fun task(
        id: String,
        month: YearMonth,
        status: TaskStatus,
        loggedDate: LocalDate = month.atDay(1),
        carryoverCount: Int = 0,
        createdEpoch: Long = 100L,
    ) = Task(
        id = id,
        title = "Title $id",
        status = status,
        loggedDate = loggedDate,
        activeMonth = month,
        carryoverCount = carryoverCount,
        originTaskId = if (carryoverCount > 0) "origin-$id" else null,
        createdAt = Instant.ofEpochMilli(createdEpoch),
    )
}
