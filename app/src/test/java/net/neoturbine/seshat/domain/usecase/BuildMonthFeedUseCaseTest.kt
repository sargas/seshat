package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.FeedOrdering
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class BuildMonthFeedUseCaseTest {
    private val useCase = BuildMonthFeedUseCase()
    private val nov2026 = YearMonth.of(2026, 11)

    private fun task(
        id: String,
        loggedDate: LocalDate,
        createdEpochSec: Long,
        status: TaskStatus = TaskStatus.OPEN,
        carryoverCount: Int = 0,
        activeMonth: YearMonth = nov2026,
    ) = Task(
        id = id,
        title = "Task $id",
        status = status,
        loggedDate = loggedDate,
        activeMonth = activeMonth,
        carryoverCount = carryoverCount,
        originTaskId = if (carryoverCount > 0) "origin_$id" else null,
        createdAt = Instant.ofEpochSecond(createdEpochSec),
    )

    @Test
    fun `feed ordering sorts daily logs newest-first and omits empty days`() {
        val tasks =
            listOf(
                task("day20_early", LocalDate.of(2026, 11, 20), 100),
                task("day20_late", LocalDate.of(2026, 11, 20), 200),
                task("day27_first", LocalDate.of(2026, 11, 27), 300),
                task("day27_second", LocalDate.of(2026, 11, 27), 400),
            )

        val feed = useCase(nov2026, tasks, FeedOrdering.NEWEST_FIRST)

        assertEquals(
            listOf(LocalDate.of(2026, 11, 27), LocalDate.of(2026, 11, 20)),
            feed.dailyLogs.map { it.date },
        )
        assertEquals(
            listOf("day27_second", "day27_first"),
            feed.dailyLogs[0].tasks.map { it.id },
        )
        assertEquals(
            listOf("day20_late", "day20_early"),
            feed.dailyLogs[1].tasks.map { it.id },
        )
        assertTrue(feed.monthlySpread.isEmpty())
        assertEquals(4, feed.openTaskCount)
    }

    @Test
    fun `reflection ordering sorts daily logs oldest-first and monthly spread by carryover desc then loggedDate asc`() {
        val tasks =
            listOf(
                task("spread_1mo_later", LocalDate.of(2026, 10, 15), 10, carryoverCount = 1),
                task("spread_1mo_earlier", LocalDate.of(2026, 10, 3), 20, carryoverCount = 1),
                task("spread_3mo", LocalDate.of(2026, 8, 12), 30, carryoverCount = 3),
                task("day27_first", LocalDate.of(2026, 11, 27), 300),
                task("day27_second", LocalDate.of(2026, 11, 27), 400),
                task("day22_only", LocalDate.of(2026, 11, 22), 150),
            )

        val feed = useCase(nov2026, tasks, FeedOrdering.OLDEST_FIRST)

        assertEquals(
            listOf("spread_3mo", "spread_1mo_earlier", "spread_1mo_later"),
            feed.monthlySpread.map { it.id },
        )
        assertEquals(
            listOf(LocalDate.of(2026, 11, 22), LocalDate.of(2026, 11, 27)),
            feed.dailyLogs.map { it.date },
        )
        assertEquals(
            listOf("day27_first", "day27_second"),
            feed.dailyLogs[1].tasks.map { it.id },
        )
    }

    @Test
    fun `excludes migrated and prior-month tasks while including newer-month tasks in rolling window`() {
        val tasks =
            listOf(
                task("open_daily", LocalDate.of(2026, 11, 27), 100, status = TaskStatus.OPEN),
                task("done_daily", LocalDate.of(2026, 11, 27), 101, status = TaskStatus.DONE),
                task("crossed_daily", LocalDate.of(2026, 11, 27), 102, status = TaskStatus.CROSSED_OUT),
                task("migrated_row", LocalDate.of(2026, 11, 1), 103, status = TaskStatus.MIGRATED),
                task("open_spread", LocalDate.of(2026, 10, 4), 104, status = TaskStatus.OPEN, carryoverCount = 1),
                task("prior_month", LocalDate.of(2026, 10, 29), 105, activeMonth = YearMonth.of(2026, 10)),
                task("newer_month_capture", LocalDate.of(2026, 12, 1), 106, activeMonth = YearMonth.of(2026, 12)),
            )

        val feed = useCase(nov2026, tasks, FeedOrdering.NEWEST_FIRST)

        assertEquals(3, feed.openTaskCount)
        assertEquals(
            listOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 11, 27)),
            feed.dailyLogs.map { it.date },
        )
        assertEquals(listOf("newer_month_capture"), feed.dailyLogs[0].tasks.map { it.id })
        assertEquals(3, feed.dailyLogs[1].tasks.size)
        assertEquals(1, feed.monthlySpread.size)
    }

    @Test
    fun `hasEntriesOutsideDate ignores empty feeds and same-day entries while matching prior days and spread`() {
        val today = LocalDate.of(2026, 11, 27)
        val emptyFeed = useCase(nov2026, emptyList(), FeedOrdering.OLDEST_FIRST)
        assertFalse(emptyFeed.hasEntriesOutsideDate(today))

        val sameDayOnlyFeed =
            useCase(
                nov2026,
                listOf(task("today_task", today, 100)),
                FeedOrdering.OLDEST_FIRST,
            )
        assertFalse(sameDayOnlyFeed.hasEntriesOutsideDate(today))

        val priorDayFeed =
            useCase(
                nov2026,
                listOf(
                    task("yesterday_task", LocalDate.of(2026, 11, 26), 100),
                    task("today_task", today, 200),
                ),
                FeedOrdering.OLDEST_FIRST,
            )
        assertTrue(priorDayFeed.hasEntriesOutsideDate(today))

        val spreadOnlyFeed =
            useCase(
                nov2026,
                listOf(task("spread_task", LocalDate.of(2026, 10, 15), 100, carryoverCount = 1)),
                FeedOrdering.OLDEST_FIRST,
            )
        assertTrue(spreadOnlyFeed.hasEntriesOutsideDate(today))
    }
}
