package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.FeedOrdering
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class BuildMonthFeedUseCaseTest {
    private val useCase = BuildMonthFeedUseCase()
    private val nov2026 = YearMonth.of(2026, 11)

    @Test
    fun `feed ordering sorts daily logs newest-first and omits empty days`() {
        val tasks =
            listOf(
                testTask(
                    id = "day20_early",
                    loggedDate = LocalDate.of(2026, 11, 20),
                    activeMonth = nov2026,
                    createdAt = Instant.ofEpochSecond(100),
                ),
                testTask(
                    id = "day20_late",
                    loggedDate = LocalDate.of(2026, 11, 20),
                    activeMonth = nov2026,
                    createdAt = Instant.ofEpochSecond(200),
                ),
                testTask(
                    id = "day27_first",
                    loggedDate = LocalDate.of(2026, 11, 27),
                    activeMonth = nov2026,
                    createdAt = Instant.ofEpochSecond(300),
                ),
                testTask(
                    id = "day27_second",
                    loggedDate = LocalDate.of(2026, 11, 27),
                    activeMonth = nov2026,
                    createdAt = Instant.ofEpochSecond(400),
                ),
            )

        val feed = useCase(nov2026, tasks, FeedOrdering.NEWEST_FIRST)

        assertEquals(
            listOf(LocalDate.of(2026, 11, 27), LocalDate.of(2026, 11, 20)),
            feed.dailyLogs.map { it.date },
        )
        assertEquals(listOf("day27_second", "day27_first"), feed.dailyLogs[0].tasks.map { it.id })
        assertEquals(listOf("day20_late", "day20_early"), feed.dailyLogs[1].tasks.map { it.id })
        assertTrue(feed.monthlySpread.isEmpty())
    }

    @Test
    fun `reflection ordering sorts daily logs oldest-first and monthly spread by carryover desc then loggedDate asc`() {
        val tasks =
            listOf(
                testTask(
                    id = "spread_1mo_later",
                    loggedDate = LocalDate.of(2026, 10, 15),
                    activeMonth = nov2026,
                    carryoverCount = 1,
                    createdAt = Instant.ofEpochSecond(10),
                ),
                testTask(
                    id = "spread_1mo_earlier",
                    loggedDate = LocalDate.of(2026, 10, 3),
                    activeMonth = nov2026,
                    carryoverCount = 1,
                    createdAt = Instant.ofEpochSecond(20),
                ),
                testTask(
                    id = "spread_3mo",
                    loggedDate = LocalDate.of(2026, 8, 12),
                    activeMonth = nov2026,
                    carryoverCount = 3,
                    createdAt = Instant.ofEpochSecond(30),
                ),
                testTask(
                    id = "day27_first",
                    loggedDate = LocalDate.of(2026, 11, 27),
                    activeMonth = nov2026,
                    createdAt = Instant.ofEpochSecond(300),
                ),
                testTask(
                    id = "day27_second",
                    loggedDate = LocalDate.of(2026, 11, 27),
                    activeMonth = nov2026,
                    createdAt = Instant.ofEpochSecond(400),
                ),
                testTask(
                    id = "day22_only",
                    loggedDate = LocalDate.of(2026, 11, 22),
                    activeMonth = nov2026,
                    createdAt = Instant.ofEpochSecond(150),
                ),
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
        assertEquals(listOf("day27_first", "day27_second"), feed.dailyLogs[1].tasks.map { it.id })
    }

    @Test
    fun `excludes migrated and prior-month tasks while including newer-month tasks in rolling window`() {
        val tasks =
            listOf(
                testTask(
                    id = "open_daily",
                    loggedDate = LocalDate.of(2026, 11, 27),
                    activeMonth = nov2026,
                    status = TaskStatus.OPEN,
                    createdAt = Instant.ofEpochSecond(100),
                ),
                testTask(
                    id = "done_daily",
                    loggedDate = LocalDate.of(2026, 11, 27),
                    activeMonth = nov2026,
                    status = TaskStatus.DONE,
                    createdAt = Instant.ofEpochSecond(101),
                ),
                testTask(
                    id = "crossed_daily",
                    loggedDate = LocalDate.of(2026, 11, 27),
                    activeMonth = nov2026,
                    status = TaskStatus.CROSSED_OUT,
                    createdAt = Instant.ofEpochSecond(102),
                ),
                testTask(
                    id = "migrated_row",
                    loggedDate = LocalDate.of(2026, 11, 1),
                    activeMonth = nov2026,
                    status = TaskStatus.MIGRATED,
                    createdAt = Instant.ofEpochSecond(103),
                ),
                testTask(
                    id = "open_spread",
                    loggedDate = LocalDate.of(2026, 10, 4),
                    activeMonth = nov2026,
                    carryoverCount = 1,
                    createdAt = Instant.ofEpochSecond(104),
                ),
                testTask(
                    id = "prior_month",
                    loggedDate = LocalDate.of(2026, 10, 29),
                    activeMonth = YearMonth.of(2026, 10),
                    createdAt = Instant.ofEpochSecond(105),
                ),
                testTask(
                    id = "newer_month_capture",
                    loggedDate = LocalDate.of(2026, 12, 1),
                    activeMonth = YearMonth.of(2026, 12),
                    createdAt = Instant.ofEpochSecond(106),
                ),
            )

        val feed = useCase(nov2026, tasks, FeedOrdering.NEWEST_FIRST)

        assertEquals(
            listOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 11, 27)),
            feed.dailyLogs.map { it.date },
        )
        assertEquals(listOf("newer_month_capture"), feed.dailyLogs[0].tasks.map { it.id })
        assertEquals(3, feed.dailyLogs[1].tasks.size)
        assertEquals(1, feed.monthlySpread.size)
    }
}
