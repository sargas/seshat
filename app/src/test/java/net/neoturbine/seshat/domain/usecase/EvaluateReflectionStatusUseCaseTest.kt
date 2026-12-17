package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class EvaluateReflectionStatusUseCaseTest {
    private val useCase = EvaluateReflectionStatusUseCase()
    private val november = YearMonth.of(2026, 11)
    private val december = YearMonth.of(2026, 12)

    private fun task(
        id: String = "t1",
        loggedDate: LocalDate = LocalDate.of(2026, 11, 20),
        activeMonth: YearMonth = november,
        status: TaskStatus = TaskStatus.OPEN,
        carryoverCount: Int = 0,
    ): Task =
        Task(
            id = id,
            title = "Sample task $id",
            status = status,
            loggedDate = loggedDate,
            activeMonth = activeMonth,
            carryoverCount = carryoverCount,
            originTaskId = if (carryoverCount > 0) "origin-$id" else null,
            createdAt = Instant.ofEpochMilli(1_000L),
        )

    @Test
    fun `empty journal is clear in both current and next month`() {
        val sameMonth =
            useCase.evaluateDetailed(
                today = LocalDate.of(2026, 11, 27),
                meta = JournalMeta(activeYearMonth = november),
                activeTasks = emptyList(),
                priorOpenTasks = emptyList(),
            )
        assertEquals(ReflectionStatus.CLEAR, sameMonth.status)
        assertNull(sameMonth.pendingRolloverTarget)
        assertFalse(sameMonth.hasLateSyncedPriorOpenTasks)

        val nextMonth =
            useCase.evaluateDetailed(
                today = LocalDate.of(2026, 12, 1),
                meta = JournalMeta(activeYearMonth = november),
                activeTasks = emptyList(),
                priorOpenTasks = emptyList(),
            )
        assertEquals(ReflectionStatus.CLEAR, nextMonth.status)
        assertNull(nextMonth.pendingRolloverTarget)
        assertFalse(nextMonth.hasLateSyncedPriorOpenTasks)
    }

    @Test
    fun `tasks logged only today do not trigger daily or monthly reflection`() {
        val today = LocalDate.of(2026, 11, 27)
        val sameMonthStatus =
            useCase(
                today = today,
                meta = JournalMeta(activeYearMonth = november),
                activeTasks = listOf(task(loggedDate = today, activeMonth = november)),
                priorOpenTasks = emptyList(),
            )
        assertEquals(ReflectionStatus.CLEAR, sameMonthStatus)

        val decFirst = LocalDate.of(2026, 12, 1)
        val nextMonthTodayOnly =
            useCase(
                today = decFirst,
                meta = JournalMeta(activeYearMonth = november),
                activeTasks = listOf(task(loggedDate = decFirst, activeMonth = december)),
                priorOpenTasks = emptyList(),
            )
        assertEquals(ReflectionStatus.CLEAR, nextMonthTodayOnly)
    }

    @Test
    fun `prior-day entries trigger daily reflection until marked reflected today`() {
        val today = LocalDate.of(2026, 11, 27)
        val yesterdayTask = task(loggedDate = LocalDate.of(2026, 11, 26), activeMonth = november)

        assertEquals(
            ReflectionStatus.DAILY_PENDING,
            useCase(
                today = today,
                meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = null),
                activeTasks = listOf(yesterdayTask),
                priorOpenTasks = emptyList(),
            ),
        )

        assertEquals(
            ReflectionStatus.DAILY_PENDING,
            useCase(
                today = today,
                meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = LocalDate.of(2026, 11, 26)),
                activeTasks = listOf(yesterdayTask),
                priorOpenTasks = emptyList(),
            ),
        )

        assertEquals(
            ReflectionStatus.CLEAR,
            useCase(
                today = today,
                meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = today),
                activeTasks = listOf(yesterdayTask),
                priorOpenTasks = emptyList(),
            ),
        )

        // Clock moved backwards after reflecting on a later date remains clear
        assertEquals(
            ReflectionStatus.CLEAR,
            useCase(
                today = today,
                meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = today.plusDays(1)),
                activeTasks = listOf(yesterdayTask),
                priorOpenTasks = emptyList(),
            ),
        )
    }

    @Test
    fun `migrated and out-of-window tasks in activeTasks are ignored defensively`() {
        val today = LocalDate.of(2026, 11, 27)
        val ignoredTasks =
            listOf(
                task(
                    id = "migrated",
                    loggedDate = LocalDate.of(2026, 11, 10),
                    activeMonth = november,
                    status = TaskStatus.MIGRATED,
                ),
                task(
                    id = "prior-in-active-list",
                    loggedDate = LocalDate.of(2026, 10, 15),
                    activeMonth = YearMonth.of(2026, 10),
                    status = TaskStatus.OPEN,
                ),
            )

        assertEquals(
            ReflectionStatus.CLEAR,
            useCase(
                today = today,
                meta = JournalMeta(activeYearMonth = november),
                activeTasks = ignoredTasks,
                priorOpenTasks = emptyList(),
            ),
        )
    }

    @Test
    fun `month rollover triggers monthly pending and takes precedence over daily reflection`() {
        val decFirst = LocalDate.of(2026, 12, 1)
        val novTask = task(loggedDate = LocalDate.of(2026, 11, 28), activeMonth = november)

        val result =
            useCase.evaluateDetailed(
                today = decFirst,
                meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = null),
                activeTasks = listOf(novTask),
                priorOpenTasks = emptyList(),
            )

        assertEquals(ReflectionStatus.MONTHLY_PENDING, result.status)
        assertEquals(december, result.pendingRolloverTarget)
        assertFalse(result.hasLateSyncedPriorOpenTasks)

        // Even if today was somehow already marked reflected, monthly reflection still takes precedence
        val reflectedTodayResult =
            useCase.evaluateDetailed(
                today = decFirst,
                meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = decFirst),
                activeTasks = listOf(novTask),
                priorOpenTasks = emptyList(),
            )
        assertEquals(ReflectionStatus.MONTHLY_PENDING, reflectedTodayResult.status)
        assertEquals(december, reflectedTodayResult.pendingRolloverTarget)
    }

    @Test
    fun `late-synced prior-month open task triggers monthly pending and suppresses daily reflection`() {
        val today = LocalDate.of(2026, 11, 27)
        val oct = YearMonth.of(2026, 10)
        val novYesterday = task(id = "nov-1", loggedDate = LocalDate.of(2026, 11, 20), activeMonth = november)
        val octLate = task(id = "oct-late", loggedDate = LocalDate.of(2026, 10, 29), activeMonth = oct)

        val result =
            useCase.evaluateDetailed(
                today = today,
                meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = null),
                activeTasks = listOf(novYesterday),
                priorOpenTasks = listOf(octLate),
            )

        assertEquals(ReflectionStatus.MONTHLY_PENDING, result.status)
        assertNull(result.pendingRolloverTarget)
        assertTrue(result.hasLateSyncedPriorOpenTasks)
    }

    @Test
    fun `non-open or non-prior tasks in priorOpenTasks are ignored defensively`() {
        val today = LocalDate.of(2026, 11, 27)
        val oct = YearMonth.of(2026, 10)
        val ineligiblePriorTasks =
            listOf(
                task(
                    id = "oct-done",
                    loggedDate = LocalDate.of(2026, 10, 20),
                    activeMonth = oct,
                    status = TaskStatus.DONE,
                ),
                task(
                    id = "oct-crossed",
                    loggedDate = LocalDate.of(2026, 10, 21),
                    activeMonth = oct,
                    status = TaskStatus.CROSSED_OUT,
                ),
                task(
                    id = "oct-migrated",
                    loggedDate = LocalDate.of(2026, 10, 22),
                    activeMonth = oct,
                    status = TaskStatus.MIGRATED,
                ),
                task(
                    id = "nov-open",
                    loggedDate = LocalDate.of(2026, 11, 20),
                    activeMonth = november,
                    status = TaskStatus.OPEN,
                ),
            )

        val result =
            useCase.evaluateDetailed(
                today = today,
                meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = today),
                activeTasks = emptyList(),
                priorOpenTasks = ineligiblePriorTasks,
            )

        assertEquals(ReflectionStatus.CLEAR, result.status)
        assertFalse(result.hasLateSyncedPriorOpenTasks)
    }

    @Test
    fun `clock crossing midnight and month boundary updates reflection status`() {
        val nov30 = LocalDate.of(2026, 11, 30)
        val dec1 = LocalDate.of(2026, 12, 1)
        val nov29Task = task(loggedDate = LocalDate.of(2026, 11, 29), activeMonth = november)
        val reflectedNov29Meta =
            JournalMeta(activeYearMonth = november, lastDailyReflectionDate = LocalDate.of(2026, 11, 29))

        assertEquals(
            ReflectionStatus.CLEAR,
            useCase(
                today = LocalDate.of(2026, 11, 29),
                meta = reflectedNov29Meta,
                activeTasks = listOf(nov29Task),
                priorOpenTasks = emptyList(),
            ),
        )
        assertEquals(
            ReflectionStatus.DAILY_PENDING,
            useCase(
                today = nov30,
                meta = reflectedNov29Meta,
                activeTasks = listOf(nov29Task),
                priorOpenTasks = emptyList(),
            ),
        )
        assertEquals(
            ReflectionStatus.MONTHLY_PENDING,
            useCase(
                today = dec1,
                meta = reflectedNov29Meta,
                activeTasks = listOf(nov29Task),
                priorOpenTasks = emptyList(),
            ),
        )
    }
}
