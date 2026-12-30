package net.neoturbine.seshat.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class TaskTest {
    @Test
    fun `accepts task values at Firestore rule boundaries`() {
        task(
            id = "a".repeat(128),
            title = "a".repeat(Task.MAX_TITLE_LENGTH),
            carryoverCount = 1000,
            originTaskId = "origin_task",
            sortOrder = 1_000_000,
        )
    }

    @Test
    fun `rejects invalid document IDs`() {
        assertThrows(IllegalArgumentException::class.java) { task(id = "") }
        assertThrows(IllegalArgumentException::class.java) { task(id = "invalid.id") }
        assertThrows(IllegalArgumentException::class.java) { task(id = "a".repeat(129)) }
    }

    @Test
    fun `rejects blank and oversized titles`() {
        assertThrows(IllegalArgumentException::class.java) { task(title = " \t\n ") }
        assertThrows(IllegalArgumentException::class.java) { task(title = "a".repeat(Task.MAX_TITLE_LENGTH + 1)) }
    }

    @Test
    fun `rejects invalid carryover counts`() {
        assertThrows(IllegalArgumentException::class.java) { task(carryoverCount = -1) }
        assertThrows(IllegalArgumentException::class.java) { task(carryoverCount = 1001, originTaskId = "origin_task") }
    }

    @Test
    fun `requires a valid distinct origin for carried tasks`() {
        assertThrows(IllegalArgumentException::class.java) { task(carryoverCount = 1) }
        assertThrows(IllegalArgumentException::class.java) { task(originTaskId = "origin_task") }
        assertThrows(IllegalArgumentException::class.java) { task(carryoverCount = 1, originTaskId = " ") }
        assertThrows(IllegalArgumentException::class.java) { task(carryoverCount = 1, originTaskId = "invalid.id") }
        assertThrows(IllegalArgumentException::class.java) { task(carryoverCount = 1, originTaskId = "task_1") }
    }

    @Test
    fun `rejects sort orders outside Firestore bounds`() {
        assertThrows(IllegalArgumentException::class.java) { task(sortOrder = -1) }
        assertThrows(IllegalArgumentException::class.java) { task(sortOrder = 1_000_001) }
    }

    @Test
    fun `evaluates active window visibility, prior-open eligibility, and guilt-free carryover target date`() {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val today = LocalDate.of(2026, 12, 1)

        val octOpen = task(activeMonth = YearMonth.of(2026, 10), status = TaskStatus.OPEN)
        val octDone = task(activeMonth = YearMonth.of(2026, 10), status = TaskStatus.DONE)
        val novOpen = task(activeMonth = nov, status = TaskStatus.OPEN, targetDate = LocalDate.of(2026, 11, 30))
        val novMigrated = task(activeMonth = nov, status = TaskStatus.MIGRATED)
        val decOpen = task(activeMonth = dec, status = TaskStatus.OPEN, targetDate = today)
        val futureTarget = task(activeMonth = nov, status = TaskStatus.OPEN, targetDate = LocalDate.of(2026, 12, 15))

        assertFalse(octOpen.isVisibleInActiveWindow(nov))
        assertTrue(novOpen.isVisibleInActiveWindow(nov))
        assertFalse(novMigrated.isVisibleInActiveWindow(nov))
        assertTrue(decOpen.isVisibleInActiveWindow(nov))

        assertTrue(octOpen.isPriorOpenBefore(nov))
        assertFalse(octDone.isPriorOpenBefore(nov))
        assertFalse(novOpen.isPriorOpenBefore(nov))

        assertNull(novOpen.carryoverTargetDate(today))
        assertEquals(today, decOpen.carryoverTargetDate(today))
        assertEquals(LocalDate.of(2026, 12, 15), futureTarget.carryoverTargetDate(today))
    }

    private fun task(
        id: String = "task_1",
        title: String = "Example task",
        status: TaskStatus = TaskStatus.OPEN,
        activeMonth: YearMonth = YearMonth.of(2026, 11),
        targetDate: LocalDate? = null,
        carryoverCount: Int = 0,
        originTaskId: String? = null,
        sortOrder: Int = 0,
    ) = Task(
        id = id,
        title = title,
        status = status,
        loggedDate = LocalDate.of(2026, 11, 29),
        activeMonth = activeMonth,
        targetDate = targetDate,
        carryoverCount = carryoverCount,
        originTaskId = originTaskId,
        createdAt = Instant.parse("2026-11-29T12:00:00Z"),
        sortOrder = sortOrder,
    )
}
