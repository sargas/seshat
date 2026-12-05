package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.FieldValue
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class FirestoreModelsTest {
    private val baseTask =
        Task(
            id = "task-1",
            title = "Draft monthly goals",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 29),
            activeMonth = YearMonth.of(2026, 11),
            targetDate = LocalDate.of(2026, 12, 5),
            carryoverCount = 0,
            originTaskId = null,
            resolvedAt = null,
            createdAt = Instant.ofEpochMilli(1_700_000_000_000L),
            sortOrder = 1,
        )

    @Test
    fun `buildFirestoreTaskUpdateMaps returns empty list when nothing changed`() {
        val updates = buildFirestoreTaskUpdateMaps(baseTask, baseTask.copy())
        assertTrue(updates.isEmpty())
    }

    @Test
    fun `buildFirestoreTaskUpdateMaps emits single Action 1 map when only details change`() {
        val updated =
            baseTask.copy(
                title = "  Refine Q4 goals  ",
                targetDate = null,
                sortOrder = 3,
            )

        val updates = buildFirestoreTaskUpdateMaps(baseTask, updated)

        assertEquals(1, updates.size)
        val detailsMap = updates.single()
        assertEquals("Refine Q4 goals", detailsMap["title"])
        assertEquals(3L, detailsMap["sortOrder"])
        assertEquals(FieldValue.delete(), detailsMap["targetDate"])
        assertEquals(FieldValue.serverTimestamp(), detailsMap["updatedAt"])
        assertFalse(detailsMap.containsKey("status"))
        assertFalse(detailsMap.containsKey("resolvedAtEpochMillis"))
    }

    @Test
    fun `buildFirestoreTaskUpdateMaps emits single Action 2 map when only status changes`() {
        val resolvedAt = Instant.ofEpochMilli(1_700_000_050_000L)
        val updated = baseTask.copy(status = TaskStatus.DONE, resolvedAt = resolvedAt)

        val updates = buildFirestoreTaskUpdateMaps(baseTask, updated)

        assertEquals(1, updates.size)
        val statusMap = updates.single()
        assertEquals(TaskStatus.DONE.name, statusMap["status"])
        assertEquals(resolvedAt.toEpochMilli(), statusMap["resolvedAtEpochMillis"])
        assertEquals(FieldValue.serverTimestamp(), statusMap["updatedAt"])
        assertFalse(statusMap.containsKey("title"))
        assertFalse(statusMap.containsKey("targetDate"))
    }

    @Test
    fun `buildFirestoreTaskUpdateMaps emits Action 1 before Action 2 when both details and status change`() {
        val resolvedAt = Instant.ofEpochMilli(1_700_000_099_000L)
        val updated =
            baseTask.copy(
                title = "Finalized title",
                targetDate = LocalDate.of(2026, 12, 10),
                sortOrder = 5,
                status = TaskStatus.MIGRATED,
                resolvedAt = resolvedAt,
            )

        val updates = buildFirestoreTaskUpdateMaps(baseTask, updated)

        assertEquals(2, updates.size)

        val action1 = updates[0]
        assertEquals(setOf("title", "sortOrder", "targetDate", "updatedAt"), action1.keys)
        assertEquals("Finalized title", action1["title"])
        assertEquals(5L, action1["sortOrder"])
        assertEquals("2026-12-10", action1["targetDate"])

        val action2 = updates[1]
        assertEquals(setOf("status", "resolvedAtEpochMillis", "updatedAt"), action2.keys)
        assertEquals(TaskStatus.MIGRATED.name, action2["status"])
        assertEquals(resolvedAt.toEpochMilli(), action2["resolvedAtEpochMillis"])
    }

    @Test
    fun `buildFirestoreTaskUpdateMaps deletes resolvedAtEpochMillis when reopening resolved task`() {
        val doneTask =
            baseTask.copy(
                status = TaskStatus.DONE,
                resolvedAt = Instant.ofEpochMilli(1_700_000_050_000L),
            )
        val reopened = doneTask.copy(status = TaskStatus.OPEN, resolvedAt = null)

        val updates = buildFirestoreTaskUpdateMaps(doneTask, reopened)

        assertEquals(1, updates.size)
        assertEquals(TaskStatus.OPEN.name, updates.single()["status"])
        assertEquals(FieldValue.delete(), updates.single()["resolvedAtEpochMillis"])
    }

    @Test
    fun `toFirestoreCreateMap serializes valid fresh, resolved, and carried-over tasks`() {
        val freshMap = baseTask.toFirestoreCreateMap()
        assertEquals("Draft monthly goals", freshMap["title"])
        assertEquals(0L, freshMap["carryoverCount"])
        assertFalse(freshMap.containsKey("originTaskId"))
        assertFalse(freshMap.containsKey("id"))

        val doneRestoreMap =
            baseTask
                .copy(
                    status = TaskStatus.DONE,
                    resolvedAt = Instant.ofEpochMilli(1_700_000_050_000L),
                ).toFirestoreCreateMap()
        assertEquals(TaskStatus.DONE.name, doneRestoreMap["status"])

        val carriedMap =
            baseTask
                .copy(
                    id = "task-2",
                    carryoverCount = 1,
                    originTaskId = "task-1",
                ).toFirestoreCreateMap()
        assertEquals(1L, carriedMap["carryoverCount"])
        assertEquals("task-1", carriedMap["originTaskId"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects whitespace-only titles`() {
        baseTask.copy(title = "  \t\n  ").toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects creating tasks directly in MIGRATED status`() {
        baseTask.copy(status = TaskStatus.MIGRATED).toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects carryoverCount greater than zero without originTaskId`() {
        baseTask.copy(carryoverCount = 1, originTaskId = null).toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects carryoverCount zero with originTaskId`() {
        baseTask.copy(carryoverCount = 0, originTaskId = "task-origin").toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects self-referential originTaskId`() {
        baseTask.copy(id = "task-1", carryoverCount = 1, originTaskId = "task-1").toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `buildFirestoreTaskUpdateMaps rejects updating terminal MIGRATED task`() {
        val migrated = baseTask.copy(status = TaskStatus.MIGRATED)
        buildFirestoreTaskUpdateMaps(migrated, migrated.copy(title = "Edited archived task"))
    }
}
