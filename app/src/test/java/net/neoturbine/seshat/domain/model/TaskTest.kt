package net.neoturbine.seshat.domain.model

import org.junit.Assert.assertThrows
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

    private fun task(
        id: String = "task_1",
        title: String = "Example task",
        carryoverCount: Int = 0,
        originTaskId: String? = null,
        sortOrder: Int = 0,
    ) = Task(
        id = id,
        title = title,
        status = TaskStatus.OPEN,
        loggedDate = LocalDate.of(2026, 11, 29),
        activeMonth = YearMonth.of(2026, 11),
        carryoverCount = carryoverCount,
        originTaskId = originTaskId,
        createdAt = Instant.parse("2026-11-29T12:00:00Z"),
        sortOrder = sortOrder,
    )
}
